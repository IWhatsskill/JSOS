package com.jsos.core.openclaw

import kotlinx.coroutines.async
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicLong
import kotlin.random.Random
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ApprovalsTest {
    private lateinit var gateway: FakeGateway
    private lateinit var scope: CoroutineScope
    private lateinit var client: OpenClawClient
    private lateinit var approvals: Approvals
    private val later = System.currentTimeMillis() + 600_000
    private val sent = CopyOnWriteArrayList<Pair<String, JsonObject?>>()

    @BeforeEach
    fun setUp() {
        gateway = FakeGateway()
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        client =
            OpenClawClient(
                identity = DeviceIdentity.fromSeed(ByteArray(32) { it.toByte() }, InMemoryIdentityStore()),
                scope = scope,
                backoff = ReconnectBackoff(baseMs = 20, maxMs = 40, random = Random(1)),
                requestTimeoutMs = 3_000,
            )
        approvals = Approvals(client, scope)
    }

    @AfterEach
    fun tearDown() {
        client.close()
        scope.cancel()
        gateway.close()
    }

    /** The gateway's answers for the methods Approvals uses; each call is recorded in [sent]. */
    private fun answering(
        exec: List<JsonObject> = emptyList(),
        systemAgent: List<JsonObject> = emptyList(),
        plugin: List<JsonObject> = emptyList(),
        questions: List<JsonObject> = emptyList(),
        resolve: FakeGateway.PluginAnswer = FakeGateway.PluginAnswer.Ok(buildJsonObject { put("ok", true) }),
    ) {
        fun recorded(
            method: String,
            answer: FakeGateway.PluginAnswer,
        ): (JsonObject?) -> FakeGateway.PluginAnswer =
            { params ->
                sent += method to params
                answer
            }
        gateway.pluginMethods =
            mapOf(
                Methods.EXEC_APPROVAL_LIST to
                    recorded(
                        Methods.EXEC_APPROVAL_LIST,
                        FakeGateway.PluginAnswer.Items(exec),
                    ),
                Methods.SYSTEM_AGENT_APPROVAL_LIST to
                    recorded(Methods.SYSTEM_AGENT_APPROVAL_LIST, FakeGateway.PluginAnswer.Items(systemAgent)),
                Methods.PLUGIN_APPROVAL_LIST to
                    recorded(Methods.PLUGIN_APPROVAL_LIST, FakeGateway.PluginAnswer.Items(plugin)),
                Methods.QUESTION_LIST to
                    recorded(
                        Methods.QUESTION_LIST,
                        FakeGateway.PluginAnswer.Ok(
                            buildJsonObject { putJsonArray("questions") { questions.forEach { add(it) } } },
                        ),
                    ),
                Methods.EXEC_APPROVAL_RESOLVE to recorded(Methods.EXEC_APPROVAL_RESOLVE, resolve),
                Methods.APPROVAL_RESOLVE to recorded(Methods.APPROVAL_RESOLVE, resolve),
                Methods.PLUGIN_APPROVAL_RESOLVE to recorded(Methods.PLUGIN_APPROVAL_RESOLVE, resolve),
                Methods.QUESTION_RESOLVE to recorded(Methods.QUESTION_RESOLVE, resolve),
            )
    }

    private fun connect() {
        approvals.start()
        client.connect(gateway.start())
    }

    private suspend fun <T> StateFlow<List<T>>.awaitSize(size: Int): List<T> =
        withTimeout(5_000) {
            first {
                it.size ==
                    size
            }
        }

    private fun exec(
        id: String,
        preview: String? = "ls -la",
        expiresAtMs: Long = later,
        allowed: List<String>? = listOf("allow-once", "allow-always", "deny"),
    ) = buildJsonObject {
        put("approvalKind", "exec")
        put("id", id)
        put("createdAtMs", 1L)
        put("expiresAtMs", expiresAtMs)
        putJsonObject("request") {
            put("command", "ls -la /root")
            preview?.let { put("commandPreview", it) }
            put("cwd", "/work/demo")
            put("host", "gateway")
            put("agentId", "review")
            put("warningText", "Runs on the gateway")
            allowed?.let { putJsonArray("allowedDecisions") { it.forEach(::add) } }
        }
    }

    private fun systemAgent(id: String) =
        buildJsonObject {
            put("id", id)
            put("expiresAtMs", later)
            putJsonObject("request") {
                put("title", "Change the model")
                put("description", "Switch the default model")
                put("command", "config.set model")
                putJsonArray("allowedDecisions") {
                    add("allow-once")
                    add("deny")
                }
            }
        }

    private fun plugin(id: String) =
        buildJsonObject {
            put("id", id)
            put("expiresAtMs", later)
            putJsonObject("request") {
                put("pluginId", "mail")
                put("title", "Send an email")
                put("description", "To the team")
                put("detail", "Subject: hello")
                put("severity", "warning")
            }
        }

    private fun question(
        id: String,
        expiresAtMs: Long = later,
    ) = buildJsonObject {
        put("id", id)
        put("status", "pending")
        put("expiresAtMs", expiresAtMs)
        put("agentId", "review")
        putJsonArray("questions") {
            add(
                buildJsonObject {
                    put("questionId", "color")
                    put("header", "Colour")
                    put("question", "Which colour?")
                    putJsonArray("options") {
                        add(buildJsonObject { put("label", "Green") })
                        add(
                            buildJsonObject {
                                put("label", "Blue")
                                put("description", "Like the sky")
                            },
                        )
                    }
                    put("isOther", true)
                },
            )
            add(
                buildJsonObject {
                    put("questionId", "note")
                    put("header", "A note for the header that is far too long")
                    put("question", "Anything else?")
                },
            )
        }
    }

    @Test
    fun `what waits is loaded on connect from the bare-array lists and the question list`() =
        runBlocking<Unit> {
            answering(
                exec = listOf(exec("e1")),
                systemAgent = listOf(systemAgent("s1")),
                plugin = listOf(plugin("plugin:p1")),
                questions = listOf(question("q1")),
            )
            connect()

            val loaded = approvals.approvals.awaitSize(3)
            val execCard = loaded.single { it.kind == ApprovalKind.EXEC }
            // The command, not the gateway preview, is the text the user must authorize.
            assertEquals("ls -la /root", execCard.command)
            assertEquals("/work/demo", execCard.cwd)
            assertEquals("gateway", execCard.host)
            assertEquals("review", execCard.agentId)
            assertEquals("Runs on the gateway", execCard.warning)
            assertEquals(listOf("allow-once", "allow-always", "deny"), execCard.decisions)

            val agentCard = loaded.single { it.kind == ApprovalKind.SYSTEM_AGENT }
            assertEquals("Change the model", agentCard.title)
            assertEquals("config.set model", agentCard.command)

            val pluginCard = loaded.single { it.kind == ApprovalKind.PLUGIN }
            assertEquals("Send an email", pluginCard.title)
            assertEquals("Subject: hello", pluginCard.detail)
            assertEquals("WARNING", pluginCard.warning)
            // No list from the plugin: the gateway's defaults.
            assertEquals(listOf("allow-once", "allow-always", "deny"), pluginCard.decisions)

            val asked = approvals.questions.awaitSize(1).single()
            assertEquals(listOf("color", "note"), asked.questions.map { it.questionId })
            assertEquals("Colour", asked.questions[0].header)
            // 2.x: a header is at most twelve characters.
            assertEquals("A note for t", asked.questions[1].header)
            // No options: only one's own words answer it.
            assertTrue(asked.questions[1].isOther)
            assertEquals("Like the sky", asked.questions[0].options[1].description)
        }

    @Test
    fun `events add and resolve approvals and questions`() =
        runBlocking<Unit> {
            answering()
            connect()
            withTimeout(5_000) { while (sent.none { it.first == Methods.QUESTION_LIST }) delay(10) }

            gateway.pushEvent(Events.EXEC_APPROVAL_REQUESTED, exec("e1"))
            gateway.pushEvent(Events.PLUGIN_APPROVAL_REQUESTED, plugin("plugin:p1"))
            gateway.pushEvent(Events.SYSTEM_AGENT_APPROVAL_REQUESTED, systemAgent("s1"))
            assertEquals(listOf("e1", "plugin:p1", "s1"), approvals.approvals.awaitSize(3).map { it.id })

            gateway.pushEvent(Events.PLUGIN_APPROVAL_RESOLVED, buildJsonObject { put("id", "plugin:p1") })
            assertEquals(listOf("e1", "s1"), approvals.approvals.awaitSize(2).map { it.id })

            gateway.pushEvent(Events.QUESTION_REQUESTED, question("q1"))
            approvals.questions.awaitSize(1)
            gateway.pushEvent(
                Events.QUESTION_RESOLVED,
                buildJsonObject {
                    put("id", "q1")
                    put("status", "expired")
                },
            )
            approvals.questions.awaitSize(0)
        }

    @Test
    fun `each kind is answered with its own method, the system agent's with exactly id, kind and decision`() =
        runBlocking<Unit> {
            answering(
                exec = listOf(exec("e1")),
                systemAgent = listOf(systemAgent("s1")),
                plugin = listOf(plugin("plugin:p1")),
            )
            connect()
            approvals.approvals.awaitSize(3)

            assertNull(approvals.decide("e1", ApprovalDecisions.ALLOW_ONCE))
            assertNull(approvals.decide("s1", ApprovalDecisions.DENY))
            assertNull(approvals.decide("plugin:p1", ApprovalDecisions.ALLOW_ONCE))
            approvals.approvals.awaitSize(0)

            val execCall = sent.single { it.first == Methods.EXEC_APPROVAL_RESOLVE }.second!!
            assertEquals(
                JsonObject(mapOf("id" to JsonPrimitive("e1"), "decision" to JsonPrimitive("allow-once"))),
                execCall,
            )
            val agentCall = sent.single { it.first == Methods.APPROVAL_RESOLVE }.second!!
            assertEquals(
                JsonObject(
                    mapOf(
                        "id" to JsonPrimitive("s1"),
                        "kind" to JsonPrimitive("system-agent"),
                        "decision" to JsonPrimitive("deny"),
                    ),
                ),
                agentCall,
            )
            val pluginCall = sent.single { it.first == Methods.PLUGIN_APPROVAL_RESOLVE }.second!!
            assertEquals("plugin:p1", pluginCall.string("id"))
        }

    @Test
    fun `nothing goes out for a decision not offered, and a refusal comes back as the gateway's words`() =
        runBlocking<Unit> {
            answering(
                exec = listOf(exec("e1", allowed = listOf("deny")), exec("e2", preview = null).let(::withoutCommand)),
                resolve = FakeGateway.PluginAnswer.Fail("APPROVAL_ALREADY_RESOLVED", "Already resolved"),
            )
            connect()
            val loaded = approvals.approvals.awaitSize(2)
            // 2.x: a command nobody can read is only ever denied.
            assertEquals(listOf("deny"), loaded.single { it.id == "e2" }.decisions)

            assertEquals("Not offered for this one", approvals.decide("e1", ApprovalDecisions.ALLOW_ONCE))
            assertEquals("No longer waiting", approvals.decide("gone", ApprovalDecisions.DENY))
            assertTrue(sent.none { it.first == Methods.EXEC_APPROVAL_RESOLVE })

            assertEquals("Already resolved", approvals.decide("e1", ApprovalDecisions.DENY))
            // A refused answer leaves the card, so the wearer sees why and can try again.
            assertEquals(2, approvals.approvals.value.size)
        }

    @Test
    fun oversizedCommandCannotBeApprovedEvenWithAShortPreview() = runBlocking<Unit> {
        val entry = exec("huge", preview = "x".repeat(1601))
        answering(exec = listOf(entry))
        connect()
        val card = approvals.approvals.awaitSize(1).single()
        assertEquals(listOf("deny"), card.decisions)
        assertTrue(card.warning.orEmpty().contains("truncated"))
    }

    @Test
    fun fullReviewWinsAtMostOnceAndOnlyAfterDisplay() = runBlocking<Unit> {
        val long = "echo " + "x".repeat(2200)
        val record = exec("phone")
        val request = JsonObject(record["request"]!!.jsonObject + mapOf(
            "command" to JsonPrimitive(long),
            "description" to JsonPrimitive("d".repeat(500)),
            "detail" to JsonPrimitive("x".repeat(501)),
        ))
        answering(exec = listOf(JsonObject(record + ("request" to request))))
        connect()
        val card = approvals.approvals.awaitSize(1).single()
        assertTrue(card.commandTruncated && card.descriptionTruncated && card.detailTruncated)
        assertEquals(long, card.review?.command)
        assertTrue(approvals.decide(card.id, ApprovalDecisions.ALLOW_ONCE) != null)
        assertTrue(approvals.decideShown(card, ApprovalDecisions.ALLOW_ONCE, false) != null)
        assertTrue(approvals.decideShown(card.copy(), ApprovalDecisions.ALLOW_ONCE, true) != null)
        val first = async { approvals.decideShown(card, ApprovalDecisions.ALLOW_ONCE, true) }
        val second = async { approvals.decideShown(card, ApprovalDecisions.DENY, false) }
        assertEquals(1, listOf(first.await(), second.await()).count { it == null })
        assertEquals(1, sent.count { it.first == Methods.EXEC_APPROVAL_RESOLVE })
        approvals.approvals.awaitSize(0)
    }

    @Test
    fun expirationWhileReviewingCannotCommit() = runBlocking<Unit> {
        var time = 10L
        approvals = Approvals(client, scope, clock = { time })
        answering(exec = listOf(exec("short", preview = "x".repeat(1700), expiresAtMs = 100L)))
        connect()
        val card = approvals.approvals.awaitSize(1).single()
        time = 101L
        assertTrue(approvals.decideShown(card, ApprovalDecisions.ALLOW_ONCE, true) != null)
        approvals.approvals.awaitSize(0)
        assertTrue(sent.none { it.first == Methods.EXEC_APPROVAL_RESOLVE })
    }

    private fun withoutCommand(record: JsonObject): JsonObject =
        JsonObject(
            record + ("request" to JsonObject(record["request"]!!.jsonObject.filterKeys { it != "command" })),
        )

    @Test
    fun `a question is answered whole, in the gateway's nesting, or cancelled`() =
        runBlocking<Unit> {
            answering(questions = listOf(question("q1"), question("q2")))
            connect()
            approvals.questions.awaitSize(2)

            // Every item needs an answer; the first takes one label or own words.
            assertEquals("Answer every question", approvals.answer("q1", mapOf("color" to listOf("Green"))))
            assertEquals(
                "Answer every question",
                approvals.answer("q1", mapOf("color" to listOf("Green", "Blue"), "note" to listOf("x"))),
            )
            assertTrue(sent.none { it.first == Methods.QUESTION_RESOLVE })

            assertNull(approvals.answer("q1", mapOf("color" to listOf("Blue"), "note" to listOf("  Bring cake  "))))
            val call = sent.single { it.first == Methods.QUESTION_RESOLVE }.second!!
            assertEquals("q1", call.string("id"))
            assertEquals("jsos-hud", call.string("resolvedBy"))
            val answers = call.objectOrNull("answers").objectOrNull("answers")!!
            assertEquals(listOf("Blue"), answers["color"]!!.jsonArray.map { (it as JsonPrimitive).content })
            assertEquals(listOf("Bring cake"), answers["note"]!!.jsonArray.map { (it as JsonPrimitive).content })
            assertEquals(listOf("q2"), approvals.questions.awaitSize(1).map { it.id })

            assertNull(approvals.cancel("q2"))
            val cancel = sent.last { it.first == Methods.QUESTION_RESOLVE }.second!!
            assertEquals(true, (cancel["cancel"] as JsonPrimitive).content.toBoolean())
            approvals.questions.awaitSize(0)
        }

    @Test
    fun `what runs out goes at its time, and everything goes with the link`() =
        runBlocking<Unit> {
            // A clock of its own: a slow machine must not let them run out before they are seen.
            val now = AtomicLong(System.currentTimeMillis())
            approvals = Approvals(client, scope, clock = { now.get() })
            val soon = now.get() + 400
            answering(
                exec = listOf(exec("e1", expiresAtMs = soon), exec("e2")),
                questions = listOf(question("q1", soon)),
            )
            connect()
            approvals.approvals.awaitSize(2)
            approvals.questions.awaitSize(1)

            now.addAndGet(1_000)
            assertEquals(listOf("e2"), approvals.approvals.awaitSize(1).map { it.id })
            approvals.questions.awaitSize(0)

            client.disconnect()
            approvals.approvals.awaitSize(0)
        }
}

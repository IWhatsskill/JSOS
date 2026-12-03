package com.jsos.core.openclaw

import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ChatWorkDataTest {
    private fun obj(text: String) = GatewayFrames.json.parseToJsonElement(text).jsonObject
    private fun array(text: String) = GatewayFrames.json.parseToJsonElement(text).jsonArray

    @Test
    fun twoCallsWithTheSameToolKeepTheirOwnResultAndOwner() {
        val rows = array(
            """[
            {"role":"user","content":"first"},
            {"role":"assistant","__openclaw":{"runId":"r"},"content":[{"type":"toolCall","id":"a","name":"session_status"},{"type":"toolCall","id":"b","name":"session_status"}]},
            {"role":"toolResult","toolCallId":"b","content":[{"type":"text","text":"second result"}]},
            {"role":"toolResult","toolCallId":"a","content":[{"type":"text","text":"first result"}]},
            {"role":"assistant","__openclaw":{"id":"final","runId":"r"},"content":"done"},
            {"role":"user","content":"again"},
            {"role":"assistant","content":"done"}
            ]""",
        )
        val canonical = array("""[{"messageId":"final","items":[{"kind":"tool","phase":"end","itemId":"e","toolCallId":"a","title":"Session Status"}]}]""")
        val mapped = historicalToolOwners(rows, canonical)
        assertEquals(setOf(4), mapped.keys)
        val calls = mapped.getValue(4)
        assertEquals(listOf("a", "b"), calls.map { it.callId })
        assertEquals(listOf("first result", "second result"), calls.map { it.output })
        assertTrue(calls.all { it.phase == "result" })
    }

    @Test
    fun historyRejectsMismatchedRunAndUnownedToolOutput() {
        val rows = array(
            """[
            {"role":"assistant","runId":"older","content":[{"type":"toolCall","id":"x","name":"exec"}]},
            {"role":"assistant","runId":"other","content":"unrelated"},
            {"role":"user","content":"next"},
            {"role":"toolResult","toolCallId":"x","content":"old"},
            {"role":"assistant","content":"reply"}
            ]""",
        )
        assertTrue(historicalToolOwners(rows).isEmpty())
    }

    @Test
    fun duplicateLiveUpdatesDoNotCountAgainOrCrossOwners() {
        val start = obj("""{"phase":"start","name":"exec","toolCallId":"x","args":{"command":"git status"}}""")
        val end = obj("""{"phase":"result","name":"exec","toolCallId":"x","result":"clean","isError":false}""")
        val active = mergeLiveTool(null, "gw", "one", "run", start)
        val finished = mergeLiveTool(active, "gw", "one", "run", end)
        val repeated = mergeLiveTool(finished, "gw", "one", "run", end)
        assertEquals(1, repeated?.calls?.size)
        assertEquals("git status", repeated?.calls?.single()?.input)
        assertEquals("clean", repeated?.calls?.single()?.output)
        val another = mergeLiveTool(repeated, "gw", "two", "run", start)
        assertNull(another?.calls?.single()?.output)
    }

    @Test
    fun diffChecksSessionAndPreservesRenamedPathAndOriginalLineNumber() {
        val raw = obj("""{"sessionKey":"one","files":[{"path":"new.kt","oldPath":"old.kt","status":"R","additions":1,"deletions":1}],"additions":1,"deletions":1}""")
        assertFailsWith<IllegalArgumentException> { parseSessionDiff(raw, "two") }
        val snapshot = parseSessionDiff(raw, "one")
        val file = snapshot.files.single()
        val lines = diffLines("@@ -12,2 +4,2 @@ section\n same\n-old\n+new\n\\ No newline at end of file")
        assertEquals(13, lines[2].oldLine)
        assertNull(lines[2].newLine)
        assertEquals(5, lines[3].newLine)
        assertTrue(diffChatReference(file, lines[2], true)!!.startsWith("old.kt:13"))
        assertTrue(diffChatReference(file, lines[3], false)!!.startsWith("new.kt:5"))
        assertNull(diffChatReference(file, lines[2], false))
        assertFalse(snapshot.truncated)
    }

    @Test
    fun missingCountsNeverBecomeZeroAndCanonicalHiddenActivityStaysHidden() {
        val snapshot = parseSessionDiff(obj("""{"sessionKey":"x","files":[],"unavailableReason":"not-a-repository"}"""), "x")
        assertNull(snapshot.additions)
        assertEquals("not-a-repository", snapshot.unavailableReason)
        val rows = array("""[{"role":"assistant","__openclaw":{"id":"a"},"content":"ok"}]""")
        val activities = array("""[{"messageId":"a","items":[{"itemId":"tool","kind":"tool","phase":"end","title":"Internal","suppressChannelProgress":true}]}]""")
        assertTrue(historicalToolOwners(rows, activities).isEmpty())
    }
    @Test
    fun rangeSelectionStaysInsideItsHunkAndUsesOnlyTheChosenSide() {
        val file = SessionDiffFile("new.kt", "old.kt", "renamed", null, null, false, false, null)
        val rows = diffLines("@@ -4,3 +9,3 @@\n keep\n-old\n+new\n tail\n@@ -30 +90 @@\n far")
        val after = diffExcerpt(file, rows, 1, 4, before = false)!!
        assertEquals("keep\nnew\ntail", after.text)
        assertTrue(after.reference.startsWith("new.kt:9-11"))
        assertTrue(diffExcerpt(file, rows, 4, 1, before = true)!!.reference.startsWith("old.kt:4-6"))
        assertNull(diffExcerpt(file, rows, 1, 6, before = false))
        assertNull(diffExcerpt(file, rows, 2, 4, before = false))
    }
}

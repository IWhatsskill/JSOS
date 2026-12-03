package com.jsos.core.openclaw

import kotlinx.serialization.json.JsonObject

data class SessionDiffFile(
    val path: String,
    val oldPath: String?,
    val status: String?,
    val additions: Int?,
    val deletions: Int?,
    val binary: Boolean,
    val truncated: Boolean,
    val patch: String?,
)

data class SessionDiffSnapshot(
    val sessionKey: String,
    val branch: String?,
    val additions: Int?,
    val deletions: Int?,
    val truncated: Boolean,
    val unavailableReason: String?,
    val files: List<SessionDiffFile>,
)

fun parseSessionDiff(payload: JsonObject, expected: String): SessionDiffSnapshot {
    require(expected.isNotBlank() && payload.string("sessionKey") == expected) { "Die Antwort gehört zu einer anderen Sitzung." }
    val raw = requireNotNull(payload.arrayOrNull("files")) { "Die Antwort enthält keine Dateiliste." }
    val files = raw.map { element ->
        val file = requireNotNull(element as? JsonObject) { "Ungültiger Dateieintrag." }
        SessionDiffFile(
            requireNotNull(file.string("path")) { "Dateipfad fehlt." },
            file.string("oldPath"), file.string("status"), file.int("additions"), file.int("deletions"),
            file.boolean("binary"), file.boolean("truncated"), file.string("patch"),
        )
    }
    return SessionDiffSnapshot(
        expected, payload.string("branch"), payload.int("additions"), payload.int("deletions"),
        payload.boolean("truncated"), payload.string("unavailableReason"), files,
    )
}

data class DiffPatchLine(val prefix: Char, val text: String, val oldLine: Int?, val newLine: Int?)

private val hunkHeader = Regex("^@@ -(\\d+)(?:,\\d+)? \\+(\\d+)(?:,\\d+)? @@.*$")

fun diffLines(patch: String): List<DiffPatchLine> = buildList {
    var old = 0
    var fresh = 0
    var inside = false
    for (line in patch.lineSequence()) {
        val header = hunkHeader.matchEntire(line)
        if (header != null) {
            val a = header.groupValues[1].toIntOrNull()
            val b = header.groupValues[2].toIntOrNull()
            inside = a != null && b != null
            old = a ?: 0
            fresh = b ?: 0
            add(DiffPatchLine('@', line, null, null))
        } else if (inside && line.isNotEmpty()) {
            when (val prefix = line.first()) {
                ' ' -> add(DiffPatchLine(prefix, line.drop(1), old++, fresh++))
                '+' -> add(DiffPatchLine(prefix, line.drop(1), null, fresh++))
                '-' -> add(DiffPatchLine(prefix, line.drop(1), old++, null))
                '\\' -> add(DiffPatchLine(prefix, line, null, null))
                else -> inside = false
            }
        }
    }
}

data class DiffExcerpt(val text: String, val reference: String, val first: Int, val last: Int)

fun diffExcerpt(file: SessionDiffFile, lines: List<DiffPatchLine>, from: Int, to: Int, before: Boolean): DiffExcerpt? {
    fun number(line: DiffPatchLine?): Int? = if (before) line?.oldLine else line?.newLine
    if (number(lines.getOrNull(from)) == null || number(lines.getOrNull(to)) == null) return null
    val slice = lines.subList(minOf(from, to), maxOf(from, to) + 1)
    if (slice.any { it.prefix == '@' }) return null
    val selected = slice.filter { number(it) != null }
    val first = number(selected.first()) ?: return null
    val last = number(selected.last()) ?: return null
    if (last - first + 1 != selected.size) return null
    val code = selected.joinToString("\n") { it.text }
    val path = if (before) file.oldPath ?: file.path else file.path
    val fence = "`".repeat(maxOf(3, (Regex("`+").findAll(code).maxOfOrNull { it.value.length } ?: 0) + 1))
    val range = if (first == last) "$first" else "$first-$last"
    val side = if (before) "Vorher" else "Nachher"
    return DiffExcerpt(code, "$path:$range ($side · Uncommitted)\n$fence\n$code\n$fence", first, last)
}

fun diffChatReference(file: SessionDiffFile, line: DiffPatchLine, before: Boolean): String? =
    diffExcerpt(file, listOf(line), 0, 0, before)?.reference

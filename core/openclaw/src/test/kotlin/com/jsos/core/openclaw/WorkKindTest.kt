package com.jsos.core.openclaw

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

class WorkKindTest {
    @Test fun onlyPlainReadCommandsReportLookups() {
        assertEquals(WorkKind.SEARCH, classifyWork("exec", "/usr/bin/rg -n foo"))
        assertEquals(WorkKind.SEARCH, classifyWork("web_search"))
        assertEquals(WorkKind.READ, classifyWork("exec", "cat notes"))
        assertEquals(WorkKind.READ, classifyWork("exec", "sed -n '2,5p' file"))
        assertEquals(WorkKind.WORK, classifyWork("exec", "cat x; next"))
        assertEquals(WorkKind.WORK, classifyWork("exec", "rg foo | cat"))
        assertEquals(WorkKind.WORK, classifyWork("apply_patch"))
        assertEquals(WorkKind.WAIT, classifyWork("ask_user"))
        assertEquals(WorkKind.ANALYZE, classifyWork("verify"))
        assertEquals(WorkKind.THINK, classifyWork(null))
    }
}

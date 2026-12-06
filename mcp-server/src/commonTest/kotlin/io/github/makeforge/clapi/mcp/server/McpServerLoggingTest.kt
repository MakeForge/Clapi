package io.github.makeforge.clapi.mcp.server

import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class McpServerLoggingTest {

    @Test
    fun summarizeArgumentsExposesSafeKeysAndRedactsSensitiveOrUnknownValues() {
        val args = buildJsonObject {
            put("idOrPath", "Users API/Create User")
            put("method", "POST")
            put("value", "super-secret-api-key-987654")
            put("token", "ghp_verySecretTokenValue")
            put("headers", """{"Authorization":"Bearer top-secret"}""")
            put("body", """{"password":"my-password"}""")
            put("customField", "arbitrary-unallowlisted-value")
        }

        val summary = McpServerLogging.summarizeArguments(args)

        assertTrue(summary.contains("""idOrPath="Users API/Create User""""))
        assertTrue(summary.contains("""method="POST""""))
        assertTrue(summary.contains("value=<redacted>"))
        assertTrue(summary.contains("token=<redacted>"))
        assertTrue(summary.contains("headers=<redacted>"))
        assertTrue(summary.contains("body=<redacted>"))
        assertTrue(summary.contains("customField=<redacted>"))

        assertFalse(summary.contains("super-secret-api-key-987654"))
        assertFalse(summary.contains("ghp_verySecretTokenValue"))
        assertFalse(summary.contains("top-secret"))
        assertFalse(summary.contains("my-password"))
        assertFalse(summary.contains("arbitrary-unallowlisted-value"))
    }

    @Test
    fun sanitizeSummaryStripsNewlinesAndTruncatesLongStrings() {
        val raw = "Line1\r\nLine2\n" + "x".repeat(400)
        val sanitized = McpServerLogging.sanitizeSummary(raw, maxLength = 50)

        assertFalse(sanitized.contains('\n'))
        assertFalse(sanitized.contains('\r'))
        assertEquals(50, sanitized.length)
        assertTrue(sanitized.endsWith("…"))
    }

    @Test
    fun shortSessionIdTruncatesToEightCharsAndHandlesBlank() {
        assertEquals("12345678", McpServerLogging.shortSessionId("12345678-90ab-cdef-1234-567890abcdef"))
        assertEquals("-", McpServerLogging.shortSessionId(""))
        assertEquals("-", McpServerLogging.shortSessionId(null))
    }
}

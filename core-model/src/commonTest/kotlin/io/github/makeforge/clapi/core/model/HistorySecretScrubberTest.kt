// Modified by MakeForge (2026)
package io.github.makeforge.clapi.core.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class HistorySecretScrubberTest {

    @Test
    fun masksSensitiveHeadersAndPreservesAuthScheme() {
        assertEquals(
            "Bearer ********",
            HistorySecretScrubber.maskHeaderValue("Authorization", "Bearer super-secret-jwt"),
        )
        assertEquals(
            "Basic ********",
            HistorySecretScrubber.maskHeaderValue("Proxy-Authorization", "Basic dXNlcjpwYXNz"),
        )
        assertEquals(
            "********",
            HistorySecretScrubber.maskHeaderValue("X-API-Key", "my-api-key-123"),
        )
        assertEquals(
            "application/json",
            HistorySecretScrubber.maskHeaderValue("Content-Type", "application/json"),
        )
        assertEquals(
            "********",
            HistorySecretScrubber.maskHeaderValue("X-Custom-Secret", "raw-value", isSecretFlagged = true),
        )
    }

    @Test
    fun scrubsRawUrlEncodedAndBasicAuthSecretsAcrossSnapshots() {
        val rawSecret = "my secret/token+123"
        val request = HistoryRequestSnapshot(
            url = "https://api.example.com/items?api_key=my+secret%2Ftoken%2B123&other=ok",
            rawUrlTemplate = "{{baseUrl}}/items?api_key={{apiKey}}",
            headers = listOf(
                HistoryKeyValue("Authorization", "Bearer $rawSecret"),
                HistoryKeyValue("X-Trace", "trace-$rawSecret"),
                HistoryKeyValue("X-Basic-Echo", "dXNlcjpzdXBlcnBhc3M="),
            ),
            queryParams = listOf(
                HistoryKeyValue("token", rawSecret),
            ),
            bodyText = """{"secret":"$rawSecret"}""",
        )
        val response = HistoryResponseSnapshot(
            statusCode = 200,
            statusText = "OK",
            headers = listOf(
                HistoryKeyValue("Set-Cookie", "session=$rawSecret"),
                HistoryKeyValue("X-Echo", "echo:$rawSecret"),
            ),
            bodyText = """{"echo":"$rawSecret","basic":"dXNlcjpzdXBlcnBhc3M="}""",
            assertions = listOf(HistoryAssertionResult("contains $rawSecret", true, "saw $rawSecret")),
            scriptLogs = listOf("logged $rawSecret"),
            scriptError = "failed with $rawSecret",
        )

        val cleanReq = HistorySecretScrubber.sanitizeRequestSnapshot(
            snapshot = request,
            knownSecrets = listOf(rawSecret, "ab"), // "ab" < MIN_SCRUB_SECRET_LENGTH ignored
            basicAuthPairs = listOf("user" to "superpass"),
        )
        val cleanResp = HistorySecretScrubber.sanitizeResponseSnapshot(
            snapshot = response,
            knownSecrets = listOf(rawSecret),
            basicAuthPairs = listOf("user" to "superpass"),
        )

        assertFalse(cleanReq.url.contains(rawSecret))
        assertFalse(cleanReq.url.contains("my+secret%2Ftoken%2B123"))
        assertTrue(cleanReq.url.contains(HistorySecretScrubber.REDACTED_SECRET_PLACEHOLDER))
        assertEquals("Bearer ********", cleanReq.headers[0].value)
        assertTrue(cleanReq.headers[0].secret)
        assertEquals("trace-[REDACTED_SECRET]", cleanReq.headers[1].value)
        assertEquals("[REDACTED_SECRET]", cleanReq.headers[2].value)
        assertEquals("[REDACTED_SECRET]", cleanReq.queryParams[0].value)
        assertFalse(cleanReq.bodyText!!.contains(rawSecret))

        assertEquals("********", cleanResp.headers[0].value)
        assertEquals("echo:[REDACTED_SECRET]", cleanResp.headers[1].value)
        assertFalse(cleanResp.bodyText!!.contains(rawSecret))
        assertFalse(cleanResp.bodyText!!.contains("dXNlcjpzdXBlcnBhc3M="))
        assertFalse(cleanResp.assertions[0].name.contains(rawSecret))
        assertFalse(cleanResp.assertions[0].message!!.contains(rawSecret))
        assertFalse(cleanResp.scriptLogs[0].contains(rawSecret))
        assertFalse(cleanResp.scriptError!!.contains(rawSecret))
    }
}

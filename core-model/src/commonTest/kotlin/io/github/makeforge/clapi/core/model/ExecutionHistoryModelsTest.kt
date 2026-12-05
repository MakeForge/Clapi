// Modified by MakeForge (2026)
package io.github.makeforge.clapi.core.model

import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ExecutionHistoryModelsTest {

    private val json = Json {
        encodeDefaults = true
        ignoreUnknownKeys = true
        explicitNulls = false
    }

    @Test
    fun retentionPolicyClampsOutOfRangeValues() {
        val tooLow = HistoryRetentionPolicy(
            captureResponseBodies = false,
            maxGlobalEntries = 1,
            maxEntriesPerRequest = 0,
            maxBodyBytes = 100,
            maxMemoryBytes = 1024L,
            maxDiskBytes = 1024L,
        ).clamped()
        assertFalse(tooLow.captureResponseBodies)
        assertEquals(HistoryRetentionPolicy.MIN_GLOBAL_ENTRIES, tooLow.maxGlobalEntries)
        assertEquals(HistoryRetentionPolicy.MIN_ENTRIES_PER_REQUEST, tooLow.maxEntriesPerRequest)
        assertEquals(HistoryRetentionPolicy.MIN_BODY_BYTES, tooLow.maxBodyBytes)
        assertEquals(HistoryRetentionPolicy.MIN_MEMORY_BYTES, tooLow.maxMemoryBytes)
        assertEquals(HistoryRetentionPolicy.MIN_DISK_BYTES, tooLow.maxDiskBytes)

        val tooHigh = HistoryRetentionPolicy(
            maxGlobalEntries = 100_000,
            maxEntriesPerRequest = 50_000,
            maxBodyBytes = 100_000_000,
            maxMemoryBytes = 10_000_000_000L,
            maxDiskBytes = 100_000_000_000L,
        ).clamped()
        assertEquals(HistoryRetentionPolicy.MAX_GLOBAL_ENTRIES, tooHigh.maxGlobalEntries)
        assertEquals(HistoryRetentionPolicy.MAX_ENTRIES_PER_REQUEST, tooHigh.maxEntriesPerRequest)
        assertEquals(HistoryRetentionPolicy.MAX_BODY_BYTES, tooHigh.maxBodyBytes)
        assertEquals(HistoryRetentionPolicy.MAX_MEMORY_BYTES, tooHigh.maxMemoryBytes)
        assertEquals(HistoryRetentionPolicy.MAX_DISK_BYTES, tooHigh.maxDiskBytes)
    }

    @Test
    fun indexAndPayloadRoundTripSerialization() {
        val entry = ExecutionHistoryIndexEntry(
            executionId = "exec-1",
            originRequestId = "req-1",
            isAdHoc = false,
            collectionId = "col-1",
            collectionName = "Demo",
            folderPath = listOf("Users"),
            slashPath = "Demo/Users/List",
            source = HistoryExecutionSource.MCP,
            kind = RequestKind.HTTP,
            method = HttpMethodType.GET,
            name = "List",
            sanitizedUrl = "https://api.example.com/users",
            executedAtEpochMs = 1_700_000_000_000L,
            statusCode = 200,
            statusText = "OK",
            outcome = historyOutcomeForHttpStatus(200),
            durationMs = 45L,
            responseSizeBytes = 128L,
            contentType = "application/json",
            assertionTotal = 2,
            assertionPassed = 2,
            hasPayload = true,
            diskBytes = 512L,
        )
        val doc = ExecutionHistoryIndexDocument(entries = listOf(entry))
        val encoded = json.encodeToString(ExecutionHistoryIndexDocument.serializer(), doc)
        val decoded = json.decodeFromString(ExecutionHistoryIndexDocument.serializer(), encoded)
        assertEquals(doc, decoded)

        val payload = ExecutionHistoryPayload(
            executionId = "exec-1",
            request = HistoryRequestSnapshot(
                url = "https://api.example.com/users",
                rawUrlTemplate = "{{baseUrl}}/users",
                method = HttpMethodType.GET,
                headers = listOf(HistoryKeyValue("Accept", "application/json")),
                authType = AuthType.BEARER,
                authSummary = "Bearer (masked)",
            ),
            response = HistoryResponseSnapshot(
                statusCode = 200,
                statusText = "OK",
                bodyText = """[{"id":1}]""",
                bodyOriginalBytes = 10L,
                metrics = ResponseMetrics(statusCode = 200, responseTimeMs = 45L, responseSizeBytes = 10L),
                assertions = listOf(HistoryAssertionResult("status is 200", true)),
            ),
        )
        val payloadJson = json.encodeToString(ExecutionHistoryPayload.serializer(), payload)
        val decodedPayload = json.decodeFromString(ExecutionHistoryPayload.serializer(), payloadJson)
        assertEquals(payload, decodedPayload)
        assertTrue(historyOutcomeForHttpStatus(404) == HistoryOutcome.CLIENT_ERROR)
        assertTrue(historyOutcomeForHttpStatus(503) == HistoryOutcome.SERVER_ERROR)
        assertTrue(historyOutcomeForHttpStatus(null) == HistoryOutcome.NETWORK_ERROR)
    }
}

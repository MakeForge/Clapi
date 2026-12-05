// Modified by MakeForge (2026)
package io.github.makeforge.clapi.core.storage.history

import io.github.makeforge.clapi.core.model.AuthType
import io.github.makeforge.clapi.core.model.BodyType
import io.github.makeforge.clapi.core.model.ExecutionHistoryIndexEntry
import io.github.makeforge.clapi.core.model.ExecutionHistoryPayload
import io.github.makeforge.clapi.core.model.HistoryExecutionSource
import io.github.makeforge.clapi.core.model.HistoryKeyValue
import io.github.makeforge.clapi.core.model.HistoryOutcome
import io.github.makeforge.clapi.core.model.HistoryQueryFilter
import io.github.makeforge.clapi.core.model.HistoryRequestSnapshot
import io.github.makeforge.clapi.core.model.HistoryResponseSnapshot
import io.github.makeforge.clapi.core.model.HistoryRetentionPolicy
import io.github.makeforge.clapi.core.model.HistorySecretScrubber
import io.github.makeforge.clapi.core.model.HttpMethodType
import io.github.makeforge.clapi.core.model.RequestKind
import io.github.makeforge.clapi.core.model.ResponseMetrics
import io.github.makeforge.clapi.core.storage.opencollection.deleteDirectoryRecursively
import io.github.makeforge.clapi.core.storage.opencollection.writeTextFile
import kotlinx.coroutines.test.runTest
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ExecutionHistoryStoreTest {

    private fun sampleEntry(
        id: String,
        reqId: String? = "req-1",
        ts: Long = 1_700_000_000_000L,
        status: Int? = 200,
        body: String? = """{"ok":true}""",
        contentType: String? = "application/json",
        source: HistoryExecutionSource = HistoryExecutionSource.UI,
    ): Pair<ExecutionHistoryIndexEntry, ExecutionHistoryPayload> {
        val index = ExecutionHistoryIndexEntry(
            executionId = id,
            originRequestId = reqId,
            isAdHoc = reqId == null,
            collectionId = if (reqId != null) "col-1" else null,
            collectionName = if (reqId != null) "Demo" else null,
            slashPath = if (reqId != null) "Demo/Request" else null,
            source = source,
            kind = RequestKind.HTTP,
            method = HttpMethodType.GET,
            name = "Request $id",
            sanitizedUrl = "https://api.example.com/$id",
            executedAtEpochMs = ts,
            statusCode = status,
            statusText = if (status == 200) "OK" else "Error",
            outcome = if (status == 200) HistoryOutcome.SUCCESS else HistoryOutcome.SERVER_ERROR,
            durationMs = 42L,
            responseSizeBytes = body?.encodeToByteArray()?.size?.toLong() ?: 0L,
            contentType = contentType,
            hasPayload = true,
        )
        val payload = ExecutionHistoryPayload(
            executionId = id,
            request = HistoryRequestSnapshot(
                url = index.sanitizedUrl,
                method = HttpMethodType.GET,
                authType = AuthType.NONE,
                bodyType = BodyType.NONE,
            ),
            response = HistoryResponseSnapshot(
                statusCode = status,
                statusText = index.statusText,
                contentType = contentType,
                bodyText = body,
                bodyOriginalBytes = body?.encodeToByteArray()?.size?.toLong() ?: 0L,
                metrics = ResponseMetrics(statusCode = status ?: 0, responseTimeMs = 42L, responseSizeBytes = body?.length?.toLong() ?: 0L),
            ),
        )
        return index to payload
    }

    @Test
    fun enforcesPerRequestAndGlobalFifoCaps() = runTest {
        val store = DefaultExecutionHistoryStore(
            baseDirectory = null,
            initialPolicy = HistoryRetentionPolicy(
                maxGlobalEntries = 60,
                maxEntriesPerRequest = 10,
            ),
        )
        store.initialize()

        // Record 15 runs for req-A -> only newest 10 retained
        for (i in 1..15) {
            val (idx, payload) = sampleEntry("a-$i", reqId = "req-A", ts = 1000L + i)
            store.record(idx, payload)
        }
        val reqAList = store.listForRequest("req-A")
        assertEquals(10, reqAList.size)
        assertEquals("a-15", reqAList.first().executionId)
        assertEquals("a-6", reqAList.last().executionId)

        // Record 65 more across distinct requests -> global cap 60 enforced FIFO
        for (i in 1..65) {
            val (idx, payload) = sampleEntry("g-$i", reqId = "req-G-$i", ts = 2000L + i)
            store.record(idx, payload)
        }
        val page = store.list(HistoryQueryFilter(limit = 100))
        assertEquals(60, page.totalCount)
        assertEquals("g-65", page.entries.first().executionId)
        assertEquals("g-6", page.entries.last().executionId)
    }

    @Test
    fun truncatesOversizedTextAndExcludesBinaryResponses() = runTest {
        val store = DefaultExecutionHistoryStore(
            baseDirectory = null,
            initialPolicy = HistoryRetentionPolicy(maxBodyBytes = 16_384),
        )
        store.initialize()

        // Multi-byte UTF-8 text > 16 KB
        val hugeText = "é".repeat(20_000) // 40,000 UTF-8 bytes
        val (idx1, pay1) = sampleEntry("big-text", body = hugeText)
        val recorded1 = store.record(idx1, pay1)
        assertTrue(recorded1.payloadTruncated)
        assertFalse(recorded1.responseBinary)
        assertEquals(40_000L, recorded1.responseSizeBytes)

        val detail1 = store.getDetail("big-text")
        assertNotNull(detail1?.payload)
        assertTrue(detail1!!.payload!!.response.bodyTruncated)
        assertTrue(detail1.payload!!.response.bodyText!!.encodeToByteArray().size <= 16_384)
        assertEquals(40_000L, detail1.payload!!.response.bodyOriginalBytes)

        // Binary MIME type excluded
        val (idx2, pay2) = sampleEntry("bin-img", body = "rawpngbytes", contentType = "image/png")
        val recorded2 = store.record(idx2, pay2)
        assertTrue(recorded2.responseBinary)
        val detail2 = store.getDetail("bin-img")
        assertNull(detail2!!.payload!!.response.bodyText)
        assertTrue(detail2.payload!!.response.binary)

        // Null-byte heuristic excluded even with text/plain
        val (idx3, pay3) = sampleEntry("bin-null", body = "abc\u0000def", contentType = "text/plain")
        val recorded3 = store.record(idx3, pay3)
        assertTrue(recorded3.responseBinary)
        assertNull(store.getDetail("bin-null")!!.payload!!.response.bodyText)
    }

    @Test
    fun enforcesMemoryAndDiskBudgetsUnder1000ExecutionsAndPersistsLazilyAcrossRestarts() = runTest {
        val tempDir = Files.createTempDirectory("clapi-history-test-").toFile()
        try {
            val policy = HistoryRetentionPolicy(
                maxGlobalEntries = 500,
                maxEntriesPerRequest = 50,
                maxBodyBytes = 65_536,
                maxMemoryBytes = 5_242_880L, // 5 MB
                maxDiskBytes = 10_485_600L,  // 10 MB
            )
            val store1 = DefaultExecutionHistoryStore(tempDir.absolutePath, policy)
            store1.initialize()

            val bigBody = "x".repeat(120_000) // exceeds 64KB cap -> truncated to 64KB
            for (i in 1..1_000) {
                val (idx, pay) = sampleEntry(
                    id = "run-$i",
                    reqId = "req-${i % 25}",
                    ts = 10_000L + i,
                    body = bigBody,
                )
                store1.record(idx, pay)
            }

            val statsAfterBurst = store1.stats()
            assertTrue(statsAfterBurst.entryCount <= 500)
            assertTrue(
                statsAfterBurst.estimatedMemoryBytes <= policy.maxMemoryBytes,
                "RAM ${statsAfterBurst.estimatedMemoryBytes} exceeded budget ${policy.maxMemoryBytes}",
            )
            assertTrue(
                statsAfterBurst.diskBytes <= policy.maxDiskBytes,
                "Disk ${statsAfterBurst.diskBytes} exceeded budget ${policy.maxDiskBytes}",
            )

            // Verify fast index query latency (< 200ms)
            val startNanos = System.nanoTime()
            val listResult = store1.list(HistoryQueryFilter(query = "run-", limit = 50))
            val elapsedMs = (System.nanoTime() - startNanos) / 1_000_000L
            assertTrue(listResult.entries.isNotEmpty())
            assertTrue(elapsedMs < 200L, "list() took ${elapsedMs}ms")

            // Restart into a brand new store instance: index loads lazily (0 cached payloads initially)
            val store2 = DefaultExecutionHistoryStore(tempDir.absolutePath, policy)
            val loadReport = store2.initialize()
            assertEquals(statsAfterBurst.entryCount, loadReport.loadedCount)
            assertEquals(0, store2.stats().cachedPayloadCount)

            // Lazy-load newest entry from disk
            val newestId = listResult.entries.first().executionId
            val lazyDetail = store2.getDetail(newestId)
            assertNotNull(lazyDetail?.payload)
            assertEquals(65_536, lazyDetail!!.payload!!.response.bodyText!!.encodeToByteArray().size)
            assertEquals(1, store2.stats().cachedPayloadCount)
        } finally {
            deleteDirectoryRecursively(tempDir.absolutePath)
        }
    }

    @Test
    fun recoversGracefullyFromCorruptIndexAndCorruptPayload() = runTest {
        val tempDir = Files.createTempDirectory("clapi-history-corrupt-").toFile()
        try {
            val idxPath = "${tempDir.absolutePath}/history/history-index.json"
            writeTextFile(idxPath, "{not valid json!!!")

            val store = DefaultExecutionHistoryStore(tempDir.absolutePath)
            val report = store.initialize()
            assertTrue(report.recoveredFromCorruption)
            assertEquals(0, report.loadedCount)

            // Record valid entry, then corrupt its payload file
            val (idx, pay) = sampleEntry("corrupt-entry")
            store.record(idx, pay)
            val storeReload = DefaultExecutionHistoryStore(tempDir.absolutePath)
            storeReload.initialize()
            writeTextFile("${tempDir.absolutePath}/history/entries/corrupt-entry.json", "<<<corrupt>>>")

            val detail = storeReload.getDetail("corrupt-entry")
            assertNotNull(detail)
            assertNull(detail.payload)
            assertNotNull(detail.payloadUnavailableReason)
        } finally {
            deleteDirectoryRecursively(tempDir.absolutePath)
        }
    }

    @Test
    fun capturesZeroRawSecretsOnDiskWhenSanitized() = runTest {
        val tempDir = Files.createTempDirectory("clapi-history-secrets-").toFile()
        try {
            val secret = "super-secret-prod-token-999"
            val store = DefaultExecutionHistoryStore(tempDir.absolutePath)
            store.initialize()

            val rawReq = HistoryRequestSnapshot(
                url = "https://api.example.com/data?key=$secret",
                headers = listOf(HistoryKeyValue("Authorization", "Bearer $secret")),
                bodyText = """{"token":"$secret"}""",
            )
            val rawResp = HistoryResponseSnapshot(
                statusCode = 200,
                statusText = "OK",
                bodyText = """{"echo":"$secret"}""",
            )
            val cleanReq = HistorySecretScrubber.sanitizeRequestSnapshot(rawReq, listOf(secret))
            val cleanResp = HistorySecretScrubber.sanitizeResponseSnapshot(rawResp, listOf(secret))
            val idx = ExecutionHistoryIndexEntry(
                executionId = "sec-1",
                name = "Secret Req",
                sanitizedUrl = cleanReq.url,
                executedAtEpochMs = 1_700_000_000_000L,
                statusCode = 200,
                statusText = "OK",
                hasPayload = true,
            )
            store.record(idx, ExecutionHistoryPayload(executionId = "sec-1", request = cleanReq, response = cleanResp))

            val persistedIndex = tempDir.resolve("history/history-index.json").readText()
            val persistedPayload = tempDir.resolve("history/entries/sec-1.json").readText()
            assertFalse(persistedIndex.contains(secret))
            assertFalse(persistedPayload.contains(secret))
            assertTrue(persistedPayload.contains("Bearer ********"))
            assertTrue(persistedPayload.contains("[REDACTED_SECRET]"))
        } finally {
            deleteDirectoryRecursively(tempDir.absolutePath)
        }
    }
}

// Modified by MakeForge (2026)
package io.github.makeforge.clapi.core.storage.history

import io.github.makeforge.clapi.core.model.ExecutionHistoryDetail
import io.github.makeforge.clapi.core.model.ExecutionHistoryIndexDocument
import io.github.makeforge.clapi.core.model.ExecutionHistoryIndexEntry
import io.github.makeforge.clapi.core.model.ExecutionHistoryPayload
import io.github.makeforge.clapi.core.model.HistoryLoadReport
import io.github.makeforge.clapi.core.model.HistoryPage
import io.github.makeforge.clapi.core.model.HistoryQueryFilter
import io.github.makeforge.clapi.core.model.HistoryRetentionPolicy
import io.github.makeforge.clapi.core.model.HistoryStorageStats
import io.github.makeforge.clapi.core.storage.opencollection.deleteDirectoryRecursively
import io.github.makeforge.clapi.core.storage.opencollection.deleteFile
import io.github.makeforge.clapi.core.storage.opencollection.fileExists
import io.github.makeforge.clapi.core.storage.opencollection.listFilesInDirectory
import io.github.makeforge.clapi.core.storage.opencollection.readTextFile
import io.github.makeforge.clapi.core.storage.opencollection.writeTextFileAtomic
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json

/**
 * Canonical bounded local persistence & lazy LRU cache store for request execution history.
 *
 * Shared by the Desktop UI (`AppState`), Embedded MCP (`AppStateWorkspaceBackend`),
 * and Headless CLI MCP (`HeadlessWorkspaceBackend`).
 */
interface ExecutionHistoryStore {
    val policy: HistoryRetentionPolicy

    suspend fun initialize(legacyEntries: List<ExecutionHistoryIndexEntry> = emptyList()): HistoryLoadReport

    suspend fun record(
        indexEntry: ExecutionHistoryIndexEntry,
        payload: ExecutionHistoryPayload?,
    ): ExecutionHistoryIndexEntry

    suspend fun list(filter: HistoryQueryFilter = HistoryQueryFilter()): HistoryPage

    suspend fun listForRequest(requestId: String): List<ExecutionHistoryIndexEntry>

    suspend fun getDetail(executionId: String): ExecutionHistoryDetail?

    suspend fun deleteEntry(executionId: String): Boolean

    suspend fun clearForRequest(requestId: String): Int

    suspend fun clearAll()

    suspend fun updatePolicy(newPolicy: HistoryRetentionPolicy)

    suspend fun stats(): HistoryStorageStats
}

/**
 * Split-storage implementation under `<baseDirectory>/history/`:
 * - `history-index.json` (lightweight metadata loaded once on startup)
 * - `entries/<executionId>.json` (lazy per-entry sanitized payloads)
 *
 * When [baseDirectory] is `null`, operates strictly in memory (enforcing all caps identically)
 * for deterministic unit testing.
 */
class DefaultExecutionHistoryStore(
    private val baseDirectory: String? = null,
    initialPolicy: HistoryRetentionPolicy = HistoryRetentionPolicy(),
) : ExecutionHistoryStore {

    private val mutex = Mutex()
    private val json = Json {
        prettyPrint = false
        encodeDefaults = true
        ignoreUnknownKeys = true
        explicitNulls = false
    }

    @Volatile
    private var activePolicy: HistoryRetentionPolicy = initialPolicy.clamped()

    override val policy: HistoryRetentionPolicy
        get() = activePolicy

    /** Ordered newest-first. */
    private val indexEntries = mutableListOf<ExecutionHistoryIndexEntry>()

    /** Bounded in-memory LRU payload cache: executionId -> (payload, estimatedRamBytes). */
    private val payloadCache = LinkedHashMap<String, CachedPayload>(64, 0.75f, true)
    private var cachedPayloadBytes: Long = 0L
    private var estimatedIndexBytes: Long = 0L

    private data class CachedPayload(
        val payload: ExecutionHistoryPayload,
        val estimatedBytes: Long,
    )

    override suspend fun initialize(legacyEntries: List<ExecutionHistoryIndexEntry>): HistoryLoadReport =
        mutex.withLock {
            indexEntries.clear()
            payloadCache.clear()
            cachedPayloadBytes = 0L
            estimatedIndexBytes = 0L

            val idxPath = indexFilePath()
            if (idxPath == null) {
                if (legacyEntries.isNotEmpty()) {
                    val sorted = legacyEntries.sortedByDescending { it.executedAtEpochMs }
                    sorted.forEach { addIndexEntryInternal(it) }
                    enforceCapsLocked(persistIndex = false)
                    return@withLock HistoryLoadReport(
                        loadedCount = indexEntries.size,
                        migratedLegacyCount = indexEntries.size,
                    )
                }
                return@withLock HistoryLoadReport()
            }

            if (fileExists(idxPath)) {
                return@withLock try {
                    val raw = readTextFile(idxPath)
                    val doc = json.decodeFromString(ExecutionHistoryIndexDocument.serializer(), raw)
                    val sorted = doc.entries.sortedByDescending { it.executedAtEpochMs }
                    sorted.forEach { addIndexEntryInternal(it) }
                    val evicted = enforceCapsLocked(persistIndex = false)
                    if (evicted) {
                        persistIndexLocked()
                    }
                    HistoryLoadReport(loadedCount = indexEntries.size)
                } catch (e: Exception) {
                    indexEntries.clear()
                    estimatedIndexBytes = 0L
                    runCatching { persistIndexLocked() }
                    HistoryLoadReport(
                        loadedCount = 0,
                        recoveredFromCorruption = true,
                        warningMessage = "Recovered from corrupted history index: ${e.message}",
                    )
                }
            }

            if (legacyEntries.isNotEmpty()) {
                val sorted = legacyEntries.sortedByDescending { it.executedAtEpochMs }
                sorted.forEach { addIndexEntryInternal(it.copy(hasPayload = false, diskBytes = 0L)) }
                enforceCapsLocked(persistIndex = false)
                runCatching { persistIndexLocked() }
                return@withLock HistoryLoadReport(
                    loadedCount = indexEntries.size,
                    migratedLegacyCount = indexEntries.size,
                )
            }

            HistoryLoadReport()
        }

    override suspend fun record(
        indexEntry: ExecutionHistoryIndexEntry,
        payload: ExecutionHistoryPayload?,
    ): ExecutionHistoryIndexEntry = mutex.withLock {
        val currentPolicy = activePolicy

        val boundedPayload = payload?.let { rawPayload ->
            val reqBody = HistoryBodyProcessor.boundRequestBody(
                bodyText = rawPayload.request.bodyText,
                maxBodyBytes = currentPolicy.maxBodyBytes,
                originalBytesOverride = rawPayload.request.bodyOriginalBytes,
            )
            val respBody = HistoryBodyProcessor.boundResponseBody(
                bodyText = rawPayload.response.bodyText,
                contentType = rawPayload.response.contentType ?: indexEntry.contentType,
                captureResponseBodies = currentPolicy.captureResponseBodies,
                maxBodyBytes = currentPolicy.maxBodyBytes,
                originalBytesOverride = maxOf(rawPayload.response.bodyOriginalBytes, indexEntry.responseSizeBytes),
            )
            rawPayload.copy(
                executionId = indexEntry.executionId,
                request = rawPayload.request.copy(
                    bodyText = reqBody.bodyText,
                    bodyOriginalBytes = reqBody.originalBytes,
                    bodyTruncated = reqBody.truncated,
                ),
                response = rawPayload.response.copy(
                    bodyText = respBody.bodyText,
                    bodyOriginalBytes = respBody.originalBytes,
                    bodyTruncated = respBody.truncated,
                    binary = respBody.binary,
                    scriptLogs = HistoryBodyProcessor.capScriptLogs(rawPayload.response.scriptLogs),
                ),
            )
        }

        var diskBytes = 0L
        var hasPayload = boundedPayload != null
        if (boundedPayload != null) {
            val serialized = json.encodeToString(ExecutionHistoryPayload.serializer(), boundedPayload)
            val serializedBytes = serialized.encodeToByteArray().size.toLong()
            val entryPath = entryFilePath(indexEntry.executionId)
            if (entryPath != null) {
                try {
                    writeTextFileAtomic(entryPath, serialized)
                    diskBytes = serializedBytes
                } catch (_: Exception) {
                    hasPayload = false
                    diskBytes = 0L
                }
            } else {
                diskBytes = serializedBytes
            }
        }

        val finalEntry = indexEntry.copy(
            hasPayload = hasPayload,
            payloadTruncated = boundedPayload != null &&
                (boundedPayload.request.bodyTruncated || boundedPayload.response.bodyTruncated),
            responseBinary = boundedPayload?.response?.binary ?: indexEntry.responseBinary,
            responseSizeBytes = boundedPayload?.response?.bodyOriginalBytes ?: indexEntry.responseSizeBytes,
            diskBytes = diskBytes,
        )

        // Insert in newest-first order (normally at index 0)
        removeExistingIndexEntryLocked(finalEntry.executionId)
        val insertIdx = indexEntries.indexOfFirst { it.executedAtEpochMs <= finalEntry.executedAtEpochMs }
            .let { if (it < 0) indexEntries.size else it }
        indexEntries.add(insertIdx, finalEntry)
        estimatedIndexBytes += estimateIndexEntryBytes(finalEntry)

        if (boundedPayload != null && hasPayload) {
            cachePayloadLocked(finalEntry.executionId, boundedPayload)
        }

        enforceCapsLocked(persistIndex = true)
        finalEntry
    }

    override suspend fun list(filter: HistoryQueryFilter): HistoryPage = mutex.withLock {
        val matching = indexEntries.filter { entry -> matchesFilter(entry, filter) }
        val safeOffset = filter.offset.coerceAtLeast(0)
        val safeLimit = filter.limit.coerceAtLeast(1)
        val sliced = if (safeOffset >= matching.size) {
            emptyList()
        } else {
            matching.subList(safeOffset, minOf(matching.size, safeOffset + safeLimit)).toList()
        }
        HistoryPage(totalCount = matching.size, entries = sliced)
    }

    override suspend fun listForRequest(requestId: String): List<ExecutionHistoryIndexEntry> = mutex.withLock {
        if (requestId.isBlank()) return@withLock emptyList()
        indexEntries.filter { it.originRequestId == requestId }
    }

    override suspend fun getDetail(executionId: String): ExecutionHistoryDetail? = mutex.withLock {
        val entry = indexEntries.firstOrNull { it.executionId == executionId } ?: return@withLock null
        if (!entry.hasPayload) {
            return@withLock ExecutionHistoryDetail(
                index = entry,
                payload = null,
                payloadUnavailableReason = "Snapshot payload was not captured for this history entry.",
            )
        }

        // Check in-memory LRU cache first
        payloadCache[executionId]?.let { cached ->
            return@withLock ExecutionHistoryDetail(index = entry, payload = cached.payload)
        }

        // Lazy-load from disk
        val entryPath = entryFilePath(executionId)
        if (entryPath == null) {
            return@withLock ExecutionHistoryDetail(
                index = entry,
                payload = null,
                payloadUnavailableReason = "Snapshot payload was evicted from in-memory cache.",
            )
        }
        if (!fileExists(entryPath)) {
            return@withLock ExecutionHistoryDetail(
                index = entry,
                payload = null,
                payloadUnavailableReason = "Persisted snapshot file is missing from local storage.",
            )
        }

        return@withLock try {
            val raw = readTextFile(entryPath)
            val payload = json.decodeFromString(ExecutionHistoryPayload.serializer(), raw)
            cachePayloadLocked(executionId, payload)
            evictRamCacheLocked()
            ExecutionHistoryDetail(index = entry, payload = payload)
        } catch (e: Exception) {
            ExecutionHistoryDetail(
                index = entry,
                payload = null,
                payloadUnavailableReason = "Snapshot payload could not be read: ${e.message}",
            )
        }
    }

    override suspend fun deleteEntry(executionId: String): Boolean = mutex.withLock {
        val removed = removeExistingIndexEntryLocked(executionId)
        if (!removed) return@withLock false
        removeFromCacheLocked(executionId)
        deleteEntryFileLocked(executionId)
        runCatching { persistIndexLocked() }
        true
    }

    override suspend fun clearForRequest(requestId: String): Int = mutex.withLock {
        if (requestId.isBlank()) return@withLock 0
        val targets = indexEntries.filter { it.originRequestId == requestId }.map { it.executionId }
        if (targets.isEmpty()) return@withLock 0
        val targetSet = targets.toSet()
        indexEntries.removeAll { it.executionId in targetSet }
        recomputeIndexBytesLocked()
        targets.forEach { id ->
            removeFromCacheLocked(id)
            deleteEntryFileLocked(id)
        }
        runCatching { persistIndexLocked() }
        targets.size
    }

    override suspend fun clearAll() {
        mutex.withLock {
            indexEntries.clear()
            payloadCache.clear()
            cachedPayloadBytes = 0L
            estimatedIndexBytes = 0L
            historyDirPath()?.let { dir ->
                runCatching { deleteDirectoryRecursively("$dir/$ENTRIES_SUBDIR") }
                runCatching { persistIndexLocked() }
            }
        }
    }

    override suspend fun updatePolicy(newPolicy: HistoryRetentionPolicy) {
        mutex.withLock {
            activePolicy = newPolicy.clamped()
            enforceCapsLocked(persistIndex = true)
        }
    }

    override suspend fun stats(): HistoryStorageStats = mutex.withLock {
        HistoryStorageStats(
            entryCount = indexEntries.size,
            cachedPayloadCount = payloadCache.size,
            estimatedMemoryBytes = estimatedIndexBytes + cachedPayloadBytes,
            diskBytes = indexEntries.sumOf { it.diskBytes },
        )
    }

    // ── Internal helpers (must hold mutex) ──────────────────────

    private fun enforceCapsLocked(persistIndex: Boolean): Boolean {
        val p = activePolicy
        var changed = false

        // 1. Per-request FIFO cap (keep newest maxEntriesPerRequest per non-null originRequestId)
        val countsByRequest = mutableMapOf<String, Int>()
        val perRequestEvict = mutableSetOf<String>()
        for (entry in indexEntries) {
            val reqId = entry.originRequestId ?: continue
            val seen = countsByRequest.getOrDefault(reqId, 0) + 1
            countsByRequest[reqId] = seen
            if (seen > p.maxEntriesPerRequest) {
                perRequestEvict.add(entry.executionId)
            }
        }
        if (perRequestEvict.isNotEmpty()) {
            evictEntriesLocked(perRequestEvict)
            changed = true
        }

        // 2. Global FIFO cap
        if (indexEntries.size > p.maxGlobalEntries) {
            val toEvict = indexEntries.subList(p.maxGlobalEntries, indexEntries.size).map { it.executionId }.toSet()
            evictEntriesLocked(toEvict)
            changed = true
        }

        // 3. Disk FIFO cap
        var totalDisk = indexEntries.sumOf { it.diskBytes }
        if (totalDisk > p.maxDiskBytes) {
            val diskEvict = mutableSetOf<String>()
            for (i in indexEntries.lastIndex downTo 0) {
                if (totalDisk <= p.maxDiskBytes) break
                val entry = indexEntries[i]
                if (entry.diskBytes > 0L) {
                    diskEvict.add(entry.executionId)
                    totalDisk -= entry.diskBytes
                }
            }
            if (diskEvict.isNotEmpty()) {
                evictEntriesLocked(diskEvict)
                changed = true
            }
        }

        // 4. Resident memory LRU cap (evict heavy payloads from RAM while keeping lightweight index)
        evictRamCacheLocked()

        if (persistIndex) {
            runCatching { persistIndexLocked() }
        }
        return changed
    }

    private fun evictEntriesLocked(executionIds: Set<String>) {
        if (executionIds.isEmpty()) return
        indexEntries.removeAll { it.executionId in executionIds }
        recomputeIndexBytesLocked()
        executionIds.forEach { id ->
            removeFromCacheLocked(id)
            deleteEntryFileLocked(id)
        }
    }

    private fun evictRamCacheLocked() {
        val budget = activePolicy.maxMemoryBytes
        val iterator = payloadCache.entries.iterator()
        while (estimatedIndexBytes + cachedPayloadBytes > budget && iterator.hasNext()) {
            val oldest = iterator.next()
            cachedPayloadBytes = (cachedPayloadBytes - oldest.value.estimatedBytes).coerceAtLeast(0L)
            iterator.remove()
        }
    }

    private fun cachePayloadLocked(executionId: String, payload: ExecutionHistoryPayload) {
        val bytes = estimatePayloadBytes(payload)
        removeFromCacheLocked(executionId)
        val remainingBudget = (activePolicy.maxMemoryBytes - estimatedIndexBytes).coerceAtLeast(0L)
        if (bytes > remainingBudget) {
            // Payload alone exceeds remaining RAM budget; keep on disk for lazy load without caching
            return
        }
        payloadCache[executionId] = CachedPayload(payload, bytes)
        cachedPayloadBytes += bytes
        evictRamCacheLocked()
    }

    private fun removeFromCacheLocked(executionId: String) {
        payloadCache.remove(executionId)?.let { removed ->
            cachedPayloadBytes = (cachedPayloadBytes - removed.estimatedBytes).coerceAtLeast(0L)
        }
    }

    private fun addIndexEntryInternal(entry: ExecutionHistoryIndexEntry) {
        indexEntries.add(entry)
        estimatedIndexBytes += estimateIndexEntryBytes(entry)
    }

    private fun removeExistingIndexEntryLocked(executionId: String): Boolean {
        val idx = indexEntries.indexOfFirst { it.executionId == executionId }
        if (idx < 0) return false
        val removed = indexEntries.removeAt(idx)
        estimatedIndexBytes = (estimatedIndexBytes - estimateIndexEntryBytes(removed)).coerceAtLeast(0L)
        return true
    }

    private fun recomputeIndexBytesLocked() {
        estimatedIndexBytes = indexEntries.sumOf { estimateIndexEntryBytes(it) }
    }

    private fun matchesFilter(entry: ExecutionHistoryIndexEntry, filter: HistoryQueryFilter): Boolean {
        filter.collectionIdOrName?.takeIf { it.isNotBlank() }?.let { col ->
            val matchesCol = entry.collectionId.equals(col, ignoreCase = true) ||
                entry.collectionName.equals(col, ignoreCase = true)
            if (!matchesCol) return false
        }
        filter.requestIdOrPath?.takeIf { it.isNotBlank() }?.let { req ->
            val matchesReq = entry.originRequestId == req ||
                entry.slashPath.equals(req, ignoreCase = true)
            if (!matchesReq) return false
        }
        filter.kind?.let { if (entry.kind != it) return false }
        filter.method?.let { if (entry.method != it) return false }
        filter.outcome?.let { if (entry.outcome != it) return false }
        filter.outcomes?.takeIf { it.isNotEmpty() }?.let { if (entry.outcome !in it) return false }
        filter.statusCode?.let { if (entry.statusCode != it) return false }
        filter.source?.let { if (entry.source != it) return false }
        filter.sinceEpochMs?.let { if (entry.executedAtEpochMs < it) return false }
        filter.untilEpochMs?.let { if (entry.executedAtEpochMs > it) return false }
        filter.query?.trim()?.takeIf { it.isNotEmpty() }?.let { q ->
            val match = entry.name.contains(q, ignoreCase = true) ||
                entry.sanitizedUrl.contains(q, ignoreCase = true) ||
                entry.slashPath?.contains(q, ignoreCase = true) == true ||
                entry.operationLabel?.contains(q, ignoreCase = true) == true
            if (!match) return false
        }
        return true
    }

    private fun persistIndexLocked() {
        val path = indexFilePath() ?: return
        val doc = ExecutionHistoryIndexDocument(entries = indexEntries.toList())
        val raw = json.encodeToString(ExecutionHistoryIndexDocument.serializer(), doc)
        writeTextFileAtomic(path, raw)
    }

    private fun deleteEntryFileLocked(executionId: String) {
        entryFilePath(executionId)?.let { path ->
            runCatching {
                if (fileExists(path)) deleteFile(path)
            }
        }
    }

    private fun historyDirPath(): String? = baseDirectory?.let { "$it/$HISTORY_SUBDIR" }
    private fun indexFilePath(): String? = historyDirPath()?.let { "$it/$INDEX_FILENAME" }
    private fun entryFilePath(executionId: String): String? =
        historyDirPath()?.let { "$it/$ENTRIES_SUBDIR/${sanitizeFilename(executionId)}.json" }

    private fun sanitizeFilename(id: String): String =
        id.replace(Regex("[^A-Za-z0-9._-]"), "_")

    private fun estimateIndexEntryBytes(entry: ExecutionHistoryIndexEntry): Long {
        val chars = entry.executionId.length +
            (entry.originRequestId?.length ?: 0) +
            (entry.collectionId?.length ?: 0) +
            (entry.collectionName?.length ?: 0) +
            entry.folderPath.sumOf { it.length } +
            (entry.slashPath?.length ?: 0) +
            (entry.operationLabel?.length ?: 0) +
            entry.name.length +
            entry.sanitizedUrl.length +
            entry.statusText.length +
            (entry.contentType?.length ?: 0)
        return 256L + chars * 2L
    }

    private fun estimatePayloadBytes(payload: ExecutionHistoryPayload): Long {
        val req = payload.request
        val resp = payload.response
        val reqChars = req.url.length +
            (req.rawUrlTemplate?.length ?: 0) +
            (req.authSummary?.length ?: 0) +
            (req.bodyText?.length ?: 0) +
            req.queryParams.sumOf { it.key.length + it.value.length + it.description.length } +
            req.headers.sumOf { it.key.length + it.value.length + it.description.length } +
            req.protocolExtras.entries.sumOf { it.key.length + it.value.length }
        val respChars = resp.statusText.length +
            (resp.errorMessage?.length ?: 0) +
            (resp.contentType?.length ?: 0) +
            (resp.bodyText?.length ?: 0) +
            resp.headers.sumOf { it.key.length + it.value.length + it.description.length } +
            resp.assertions.sumOf { it.name.length + (it.message?.length ?: 0) } +
            resp.scriptLogs.sumOf { it.length } +
            (resp.scriptError?.length ?: 0)
        return 512L + (reqChars + respChars) * 2L
    }

    companion object {
        const val HISTORY_SUBDIR = "history"
        const val INDEX_FILENAME = "history-index.json"
        const val ENTRIES_SUBDIR = "entries"
    }
}

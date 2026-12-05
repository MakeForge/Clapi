// Modified by MakeForge (2026)
package io.github.makeforge.clapi.core.model

import kotlinx.serialization.Serializable

/** Indicates how a recorded request execution was triggered. */
@Serializable
enum class HistoryExecutionSource {
    UI,
    TEST_SUITE,
    MCP,
}

/** Normalized execution outcome category used for UI badges and filtering. */
@Serializable
enum class HistoryOutcome {
    SUCCESS,
    REDIRECT,
    CLIENT_ERROR,
    SERVER_ERROR,
    NETWORK_ERROR,
    CANCELLED,
}

/**
 * Lightweight metadata record persisted in `history-index.json` and kept resident in memory
 * for fast sidebar rendering, search/filtering, and per-request response history dropdowns.
 */
@Serializable
data class ExecutionHistoryIndexEntry(
    val executionId: String,
    val originRequestId: String? = null,
    val isAdHoc: Boolean = false,
    val collectionId: String? = null,
    val collectionName: String? = null,
    val folderPath: List<String> = emptyList(),
    val slashPath: String? = null,
    val source: HistoryExecutionSource = HistoryExecutionSource.UI,
    val kind: RequestKind = RequestKind.HTTP,
    val method: HttpMethodType = HttpMethodType.GET,
    val operationLabel: String? = null,
    val name: String,
    val sanitizedUrl: String,
    val executedAtEpochMs: Long,
    val statusCode: Int? = null,
    val statusText: String = "",
    val outcome: HistoryOutcome = HistoryOutcome.SUCCESS,
    val durationMs: Long = 0L,
    val responseSizeBytes: Long = 0L,
    val contentType: String? = null,
    val assertionTotal: Int = 0,
    val assertionPassed: Int = 0,
    val hasPayload: Boolean = false,
    val payloadTruncated: Boolean = false,
    val responseBinary: Boolean = false,
    val diskBytes: Long = 0L,
)

/** Sanitized key-value row captured in history snapshots (headers or query parameters). */
@Serializable
data class HistoryKeyValue(
    val key: String,
    val value: String,
    val enabled: Boolean = true,
    val secret: Boolean = false,
    val description: String = "",
)

/** Serializable assertion summary captured in history without depending on `:core-scripting`. */
@Serializable
data class HistoryAssertionResult(
    val name: String,
    val passed: Boolean,
    val message: String? = null,
)

/** Immutable, sanitized capture of the outgoing request parameters at execution time. */
@Serializable
data class HistoryRequestSnapshot(
    val url: String,
    val rawUrlTemplate: String? = null,
    val method: HttpMethodType = HttpMethodType.GET,
    val kind: RequestKind = RequestKind.HTTP,
    val queryParams: List<HistoryKeyValue> = emptyList(),
    val headers: List<HistoryKeyValue> = emptyList(),
    val authType: AuthType = AuthType.NONE,
    val authSummary: String? = null,
    val bodyType: BodyType = BodyType.NONE,
    val bodyText: String? = null,
    val bodyOriginalBytes: Long = 0L,
    val bodyTruncated: Boolean = false,
    val protocolExtras: Map<String, String> = emptyMap(),
)

/** Immutable, sanitized capture of the received response or transport error. */
@Serializable
data class HistoryResponseSnapshot(
    val statusCode: Int? = null,
    val statusText: String = "",
    val errorMessage: String? = null,
    val headers: List<HistoryKeyValue> = emptyList(),
    val contentType: String? = null,
    val bodyText: String? = null,
    val bodyOriginalBytes: Long = 0L,
    val bodyTruncated: Boolean = false,
    val binary: Boolean = false,
    val metrics: ResponseMetrics = ResponseMetrics(statusCode = 0, responseTimeMs = 0L, responseSizeBytes = 0L),
    val assertions: List<HistoryAssertionResult> = emptyList(),
    val scriptLogs: List<String> = emptyList(),
    val scriptError: String? = null,
)

/** On-disk per-execution payload file (`entries/<executionId>.json`). */
@Serializable
data class ExecutionHistoryPayload(
    val schemaVersion: Int = CURRENT_SCHEMA_VERSION,
    val executionId: String,
    val request: HistoryRequestSnapshot,
    val response: HistoryResponseSnapshot,
) {
    companion object {
        const val CURRENT_SCHEMA_VERSION: Int = 1
    }
}

/** Combined index + lazily loaded payload detail returned for History Snapshot tabs and MCP inspection. */
@Serializable
data class ExecutionHistoryDetail(
    val index: ExecutionHistoryIndexEntry,
    val payload: ExecutionHistoryPayload? = null,
    val payloadUnavailableReason: String? = null,
)

/** On-disk lightweight index document (`history-index.json`). */
@Serializable
data class ExecutionHistoryIndexDocument(
    val schemaVersion: Int = CURRENT_SCHEMA_VERSION,
    val entries: List<ExecutionHistoryIndexEntry> = emptyList(),
) {
    companion object {
        const val CURRENT_SCHEMA_VERSION: Int = 1
    }
}

/** Deterministic retention and resource governance bounds for execution history. */
@Serializable
data class HistoryRetentionPolicy(
    val captureResponseBodies: Boolean = DEFAULT_CAPTURE_RESPONSE_BODIES,
    val maxGlobalEntries: Int = DEFAULT_MAX_GLOBAL_ENTRIES,
    val maxEntriesPerRequest: Int = DEFAULT_MAX_ENTRIES_PER_REQUEST,
    val maxBodyBytes: Int = DEFAULT_MAX_BODY_BYTES,
    val maxMemoryBytes: Long = DEFAULT_MAX_MEMORY_BYTES,
    val maxDiskBytes: Long = DEFAULT_MAX_DISK_BYTES,
) {
    fun clamped(): HistoryRetentionPolicy = copy(
        maxGlobalEntries = maxGlobalEntries.coerceIn(MIN_GLOBAL_ENTRIES, MAX_GLOBAL_ENTRIES),
        maxEntriesPerRequest = maxEntriesPerRequest.coerceIn(MIN_ENTRIES_PER_REQUEST, MAX_ENTRIES_PER_REQUEST),
        maxBodyBytes = maxBodyBytes.coerceIn(MIN_BODY_BYTES, MAX_BODY_BYTES),
        maxMemoryBytes = maxMemoryBytes.coerceIn(MIN_MEMORY_BYTES, MAX_MEMORY_BYTES),
        maxDiskBytes = maxDiskBytes.coerceIn(MIN_DISK_BYTES, MAX_DISK_BYTES),
    )

    companion object {
        const val DEFAULT_CAPTURE_RESPONSE_BODIES: Boolean = true
        const val DEFAULT_MAX_GLOBAL_ENTRIES: Int = 500
        const val MIN_GLOBAL_ENTRIES: Int = 50
        const val MAX_GLOBAL_ENTRIES: Int = 5_000

        const val DEFAULT_MAX_ENTRIES_PER_REQUEST: Int = 50
        const val MIN_ENTRIES_PER_REQUEST: Int = 5
        const val MAX_ENTRIES_PER_REQUEST: Int = 500

        const val DEFAULT_MAX_BODY_BYTES: Int = 262_144 // 256 KB
        const val MIN_BODY_BYTES: Int = 16_384          // 16 KB
        const val MAX_BODY_BYTES: Int = 4_194_304       // 4 MB

        const val DEFAULT_MAX_MEMORY_BYTES: Long = 26_214_400L // 25 MB
        const val MIN_MEMORY_BYTES: Long = 5_242_880L          // 5 MB
        const val MAX_MEMORY_BYTES: Long = 268_435_456L        // 256 MB

        const val DEFAULT_MAX_DISK_BYTES: Long = 104_857_600L  // 100 MB
        const val MIN_DISK_BYTES: Long = 10_485_600L           // 10 MB
        const val MAX_DISK_BYTES: Long = 1_073_741_824L        // 1 GB

        const val MAX_SCRIPT_LOG_LINES: Int = 200
    }
}

/** Shared filter criteria for UI History filtering and MCP `clapi_list_history`. */
@Serializable
data class HistoryQueryFilter(
    val collectionIdOrName: String? = null,
    val requestIdOrPath: String? = null,
    val kind: RequestKind? = null,
    val method: HttpMethodType? = null,
    val outcome: HistoryOutcome? = null,
    val outcomes: Set<HistoryOutcome>? = null,
    val statusCode: Int? = null,
    val source: HistoryExecutionSource? = null,
    val query: String? = null,
    val sinceEpochMs: Long? = null,
    val untilEpochMs: Long? = null,
    val limit: Int = 25,
    val offset: Int = 0,
)

/** Startup load & migration report returned by `ExecutionHistoryStore.initialize`. */
@Serializable
data class HistoryLoadReport(
    val loadedCount: Int = 0,
    val migratedLegacyCount: Int = 0,
    val recoveredFromCorruption: Boolean = false,
    val warningMessage: String? = null,
)

/** Paginated index slice returned by `ExecutionHistoryStore.list`. */
@Serializable
data class HistoryPage(
    val totalCount: Int,
    val entries: List<ExecutionHistoryIndexEntry>,
)

/** Live memory and disk footprint snapshot for diagnostics and Settings UI. */
@Serializable
data class HistoryStorageStats(
    val entryCount: Int = 0,
    val cachedPayloadCount: Int = 0,
    val estimatedMemoryBytes: Long = 0L,
    val diskBytes: Long = 0L,
)

/** Maps an HTTP status code to a normalized [HistoryOutcome]. */
fun historyOutcomeForHttpStatus(statusCode: Int?): HistoryOutcome = when {
    statusCode == null || statusCode <= 0 -> HistoryOutcome.NETWORK_ERROR
    statusCode in 200..299 -> HistoryOutcome.SUCCESS
    statusCode in 300..399 -> HistoryOutcome.REDIRECT
    statusCode in 400..499 -> HistoryOutcome.CLIENT_ERROR
    else -> HistoryOutcome.SERVER_ERROR
}

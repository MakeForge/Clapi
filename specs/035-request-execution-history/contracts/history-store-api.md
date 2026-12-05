# Contract: ExecutionHistoryStore & Backend APIs

**Feature**: `035-request-execution-history`  
**Modules**: `:core-storage`, `:mcp-server`

---

## 1. `ExecutionHistoryStore` (`:core-storage`)

Canonical bounded persistence + lazy LRU cache engine shared by desktop UI (`AppState`), embedded MCP (`AppStateWorkspaceBackend`), and headless CLI MCP (`HeadlessWorkspaceBackend`).

```kotlin
interface ExecutionHistoryStore {
    /** Current active retention bounds. */
    val policy: HistoryRetentionPolicy

    /** Loads the lightweight index from disk (migrating legacy history if needed). Safe against corrupt files. */
    suspend fun initialize(legacyEntries: List<ExecutionHistoryIndexEntry> = emptyList()): HistoryLoadReport

    /** Records an immutable sanitized execution snapshot, enforcing all caps and eviction rules atomically. */
    suspend fun record(
        indexEntry: ExecutionHistoryIndexEntry,
        payload: ExecutionHistoryPayload?,
    ): ExecutionHistoryIndexEntry

    /** Returns newest-first matching lightweight index entries without loading payload files from disk. */
    suspend fun list(filter: HistoryQueryFilter = HistoryQueryFilter()): HistoryPage

    /** Returns all retained index entries for a specific request ID (newest-first). */
    suspend fun listForRequest(requestId: String): List<ExecutionHistoryIndexEntry>

    /** Lazily loads full detail (from LRU RAM cache or disk) while respecting maxMemoryBytes. */
    suspend fun getDetail(executionId: String): ExecutionHistoryDetail?

    /** Removes a single execution from index, RAM cache, and disk. Returns true if removed. */
    suspend fun deleteEntry(executionId: String): Boolean

    /** Removes all executions associated with a specific request ID. Returns number removed. */
    suspend fun clearForRequest(requestId: String): Int

    /** Removes all execution entries from index, RAM cache, and disk. */
    suspend fun clearAll()

    /** Updates retention policy and immediately applies any stricter caps to index, RAM cache, and disk. */
    suspend fun updatePolicy(newPolicy: HistoryRetentionPolicy)

    /** Snapshot of current resource usage for diagnostics/settings display and verification tests. */
    suspend fun stats(): HistoryStorageStats
}
```

### Supporting Return Types
- `HistoryLoadReport(loadedCount: Int, migratedLegacyCount: Int, recoveredFromCorruption: Boolean, warningMessage: String? = null)`
- `HistoryPage(totalCount: Int, entries: List<ExecutionHistoryIndexEntry>)`
- `HistoryStorageStats(entryCount: Int, cachedPayloadCount: Int, estimatedMemoryBytes: Long, diskBytes: Long)`

### Determinism & Safety Guarantees
1. **Body Bounding**: `record()` deterministically truncates `request.bodyText` and `response.bodyText` to `policy.maxBodyBytes` UTF-8 bytes, sets `bodyTruncated = true` and preserves `bodyOriginalBytes`. Binary response payloads always drop `bodyText` (`binary = true`). If `policy.captureResponseBodies == false`, `response.bodyText` is omitted (`null`).
2. **Eviction Order**:
   - Step 1: Per-request FIFO eviction (`originRequestId != null`, keep newest `maxEntriesPerRequest`).
   - Step 2: Global FIFO eviction (keep newest `maxGlobalEntries`).
   - Step 3: Disk FIFO eviction (remove oldest persisted entries until `totalDiskBytes <= maxDiskBytes`).
   - Step 4: RAM LRU eviction (evict least-recently-used payloads from RAM cache until `estimatedIndexBytes + cachedPayloadBytes <= maxMemoryBytes`).
3. **Thread Safety**: All index/cache/disk mutations execute under a single `Mutex`; disk writes use temp-file + atomic replace where supported to prevent partial JSON writes.
4. **In-Memory Test Mode**: When `baseDirectory == null`, `ExecutionHistoryStore` runs purely in memory (enforcing all entry, body, and memory bounds identically) for fast deterministic unit tests.

---

## 2. `McpWorkspaceBackend` Additions (`:mcp-server`)

Add two read-only methods to `McpWorkspaceBackend`:

```kotlin
suspend fun listHistory(input: ListHistoryInput = ListHistoryInput()): HistoryListResultDto
suspend fun inspectHistory(input: InspectHistoryInput): HistoryInspectResultDto
```

Both `AppStateWorkspaceBackend` and `HeadlessWorkspaceBackend` implement these methods delegating to `ExecutionHistoryStore`, resolving collection/request filters via `NodeLookupResolver` (so both UUIDs and slash paths work seamlessly), and applying defensive `SecretSanitizer` + `JsonPathInspector` + UTF-8 byte budgeting.

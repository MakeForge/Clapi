# Data Model: Request Execution History

**Feature**: `035-request-execution-history`  
**Date**: 2026-12-05

## 1. Core Domain Models (`:core-model`)

All persisted and cross-module history models live in `core-model/src/commonMain/kotlin/io/github/makeforge/clapi/core/model/ExecutionHistoryModels.kt` and are `@Serializable` via `kotlinx.serialization`.

### `HistoryExecutionSource` (enum)
Indicates how the execution was triggered:
- `UI` — Manual execution from the desktop workspace
- `TEST_SUITE` — Automated collection/folder test runner execution
- `MCP` — Execution invoked via the Clapi MCP server

### `HistoryOutcome` (enum)
Coarse outcome category for filtering and status badges:
- `SUCCESS` — HTTP 2xx, gRPC `OK`, GraphQL 2xx without transport error, RabbitMQ publish/RPC success
- `REDIRECT` — HTTP 3xx
- `CLIENT_ERROR` — HTTP 4xx
- `SERVER_ERROR` — HTTP 5xx or non-OK gRPC status
- `NETWORK_ERROR` — Transport failure (DNS, timeout, connection refused, TLS error)
- `CANCELLED` — User-aborted execution

### `ExecutionHistoryIndexEntry`
Lightweight metadata record stored in `history-index.json` and kept resident in memory for instant sidebar rendering, filtering, and per-request dropdowns (~350–500 bytes per entry).

| Field | Type | Required | Description / Validation |
|---|---|---|---|
| `executionId` | `String` (UUID) | Yes | Unique immutable identifier for this single execution |
| `originRequestId` | `String?` | No | Stable UUID of the originating saved request (or ephemeral tab ID for unsaved runs) |
| `isAdHoc` | `Boolean` | Yes | `true` if executed from an unsaved tab not belonging to any collection |
| `collectionId` | `String?` | No | Originating collection UUID, if saved |
| `collectionName` | `String?` | No | Point-in-time collection name for display when deleted |
| `folderPath` | `List<String>` | Yes | Point-in-time folder path segments (default empty) |
| `slashPath` | `String?` | No | Point-in-time `Collection/Folder/Request` path (null for ad-hoc) |
| `source` | `HistoryExecutionSource` | Yes | `UI`, `TEST_SUITE`, or `MCP` |
| `kind` | `RequestKind` | Yes | `HTTP`, `GRAPHQL`, `GRPC`, `RABBITMQ`, `WEBSOCKET`, `MCP` |
| `method` | `HttpMethodType` | Yes | HTTP method (or `POST` for GraphQL/gRPC, `GET` for WS fallback) |
| `operationLabel` | `String?` | No | Protocol-specific operation label (e.g., gRPC method name, GraphQL operationName, RabbitMQ mode/routingKey) |
| `name` | `String` | Yes | Point-in-time display name |
| `sanitizedUrl` | `String` | Yes | Resolved URL/endpoint with all known secrets scrubbed |
| `executedAtEpochMs` | `Long` | Yes | Epoch millis when execution completed/failed |
| `statusCode` | `Int?` | No | HTTP status code or gRPC status code (`null` on network/cancel error) |
| `statusText` | `String` | Yes | Status text (e.g., `"OK"`, `"Not Found"`) or short error summary |
| `outcome` | `HistoryOutcome` | Yes | Normalized outcome bucket for filtering & UI badges |
| `durationMs` | `Long` | Yes | Total elapsed execution duration in milliseconds (`>= 0`) |
| `responseSizeBytes` | `Long` | Yes | Original un-truncated response byte size (`>= 0`) |
| `contentType` | `String?` | No | Response MIME content type |
| `assertionTotal` | `Int` | Yes | Total post-request assertions evaluated |
| `assertionPassed` | `Int` | Yes | Count of passing assertions |
| `hasPayload` | `Boolean` | Yes | `true` if a full payload file exists on disk (false for migrated legacy rows or body-disabled metadata entries) |
| `payloadTruncated` | `Boolean` | Yes | `true` if either request or response body was truncated to `maxBodyBytes` |
| `responseBinary` | `Boolean` | Yes | `true` if response body was excluded due to binary content |
| `diskBytes` | `Long` | Yes | Exact serialized byte size of `entries/<executionId>.json` (`0` if `hasPayload == false`) |

### `HistoryKeyValue`
Sanitized key-value entry used for headers and query parameters:
- `key: String`
- `value: String` (already masked/scrubbed)
- `enabled: Boolean = true`
- `secret: Boolean = false`
- `description: String = ""`

### `HistoryAssertionResult`
Serializable assertion summary (kept in `:core-model` with zero dependency on `:core-scripting`):
- `name: String` (scrubbed)
- `passed: Boolean`
- `message: String? = null` (scrubbed)

### `HistoryRequestSnapshot`
Immutable, sanitized capture of the outgoing request parameters:
- `url: String` (sanitized resolved URL/endpoint)
- `rawUrlTemplate: String? = null` (pre-interpolation URL template with `{{vars}}` for safe restore without baking resolved values)
- `method: HttpMethodType`
- `kind: RequestKind`
- `queryParams: List<HistoryKeyValue> = emptyList()`
- `headers: List<HistoryKeyValue> = emptyList()`
- `authType: AuthType = AuthType.NONE` (auth scheme indicator only; raw credentials never stored)
- `authSummary: String? = null` (non-secret summary, e.g., `"Bearer (masked)"`, `"Basic (alice)"`, `"API Key (header: X-API-Key)"`)
- `bodyType: BodyType = BodyType.NONE`
- `bodyText: String? = null` (bounded to `maxBodyBytes`, scrubbed)
- `bodyOriginalBytes: Long = 0L`
- `bodyTruncated: Boolean = false`
- `protocolExtras: Map<String, String> = emptyMap()` (protocol-specific sanitized fields: e.g., GraphQL `operationName`/`variablesJson`, gRPC `protoFilePath`/`grpcMethod`, RabbitMQ `exchange`/`queue`/`routingKey`/`mode`)

### `HistoryResponseSnapshot`
Immutable, sanitized capture of the response or transport error:
- `statusCode: Int? = null`
- `statusText: String = ""`
- `errorMessage: String? = null` (scrubbed error message if transport/script failure occurred)
- `headers: List<HistoryKeyValue> = emptyList()`
- `contentType: String? = null`
- `bodyText: String? = null` (`null` when `binary == true`, body capture disabled, or transport error)
- `bodyOriginalBytes: Long = 0L`
- `bodyTruncated: Boolean = false`
- `binary: Boolean = false`
- `metrics: ResponseMetrics = ResponseMetrics()`
- `assertions: List<HistoryAssertionResult> = emptyList()`
- `scriptLogs: List<String> = emptyList()` (bounded to 200 lines, scrubbed)
- `scriptError: String? = null` (scrubbed)

### `ExecutionHistoryPayload`
On-disk payload file schema (`<storageBaseDir>/history/entries/<executionId>.json`):
- `schemaVersion: Int = 1`
- `executionId: String`
- `request: HistoryRequestSnapshot`
- `response: HistoryResponseSnapshot`

### `ExecutionHistoryDetail`
Combined view returned when loading an entry for a History Snapshot tab or MCP `clapi_inspect_history`:
- `index: ExecutionHistoryIndexEntry`
- `payload: ExecutionHistoryPayload?` (`null` if `hasPayload == false` or payload was unavailable/corrupted)
- `payloadUnavailableReason: String? = null`

### `HistoryRetentionPolicy`
Configuration & hard safety guardrails persisted in `AppSettings` / `SettingsRepository`:

| Field | Default | Min | Max | Description |
|---|---|---|---|---|
| `captureResponseBodies` | `true` | — | — | Toggle to disable storing response body text while keeping metadata |
| `maxGlobalEntries` | `500` | `50` | `5_000` | Maximum total history entries retained |
| `maxEntriesPerRequest` | `50` | `5` | `500` | Maximum entries retained per `originRequestId` |
| `maxBodyBytes` | `262_144` (256 KB) | `16_384` (16 KB) | `4_194_304` (4 MB) | Max UTF-8 bytes stored per request body and per response body |
| `maxMemoryBytes` | `26_214_400` (25 MB) | `5_242_880` (5 MB) | `268_435_456` (256 MB) | Hard RAM ceiling for index + LRU payload cache |
| `maxDiskBytes` | `104_857_600` (100 MB) | `10_485_600` (10 MB) | `1_073_741_824` (1 GB) | Hard local storage ceiling for `history/` directory |

### `ExecutionHistoryIndexDocument`
On-disk index wrapper (`<storageBaseDir>/history/history-index.json`):
- `schemaVersion: Int = 1`
- `entries: List<ExecutionHistoryIndexEntry> = emptyList()` (ordered newest-first)

### `HistoryQueryFilter`
Filter criteria shared by UI search/filter and MCP `clapi_list_history`:
- `collectionIdOrName: String? = null`
- `requestIdOrPath: String? = null`
- `kind: RequestKind? = null`
- `method: HttpMethodType? = null`
- `outcome: HistoryOutcome? = null`
- `statusCode: Int? = null`
- `source: HistoryExecutionSource? = null`
- `query: String? = null` (case-insensitive substring match on `name`, `sanitizedUrl`, `slashPath`, `operationLabel`)
- `sinceEpochMs: Long? = null`
- `untilEpochMs: Long? = null`
- `limit: Int = 25` (clamped `1..100` for MCP)
- `offset: Int = 0`

## 2. Relationships & State Transitions

```text
Execution (UI / Test Suite / MCP)
   │
   ▼  SecretSanitizer / HistorySecretScrubber (capture-time redaction)
   ▼  Payload Bounding (truncate > maxBodyBytes, exclude binary)
   ▼
ExecutionHistoryStore.record(entry, payload)
   ├─► Persist entries/<executionId>.json (if capture enabled & baseDir != null)
   ├─► Enforce per-request cap (FIFO evict oldest for originRequestId)
   ├─► Enforce global cap (FIFO evict oldest globally)
   ├─► Enforce disk cap (FIFO evict oldest persisted entries until <= maxDiskBytes)
   ├─► Insert into in-memory LRU cache & evict LRU payloads until <= maxMemoryBytes
   └─► Atomically persist history-index.json
```

### Snapshot Tab Lifecycle
1. **Open**: User clicks history entry (sidebar or response dropdown) → `AppState.openHistoryExecution(executionId)` checks for an existing tab with `isHistorySnapshotTab && historyExecutionId == executionId`.
   - If found → focus that tab.
   - If not found → create detached `RequestTabState(id = "history-$executionId", isHistorySnapshotTab = true, historyExecutionId = executionId, ...)` and load `ExecutionHistoryDetail` asynchronously via `ExecutionHistoryStore.getDetail(executionId)`.
2. **Inspect**: User views captured request parameters and response tabs in read-only mode; live request tabs remain untouched.
3. **Explicit Transitions**:
   - **Restore to Request**: Copies non-secret request fields (preferring `rawUrlTemplate` when present, skipping masked auth/secret header placeholders so existing credentials are not overwritten with `"********"`) into the live tab; if live tab `isDirty`, prompts confirmation and supports undo snackbar.
   - **Save as New Request**: Opens Save-to-Collection picker and creates a new `CollectionNode` from the snapshot.
   - **Re-send**: Opens a detached ad-hoc tab populated from the snapshot (without altering the saved request's draft) and triggers execution.
   - **Delete**: Deletes `executionId` from `ExecutionHistoryStore` (removing index row, LRU entry, and disk file) and closes the snapshot tab.

## 3. Validation & Invariants

- **Immutability**: Once recorded, an `ExecutionHistoryIndexEntry` and its `ExecutionHistoryPayload` are never mutated in place.
- **No Raw Secrets**: Every persisted string field passes through secret scrubbing; sensitive headers are always masked; raw auth passwords/tokens are never stored in `HistoryRequestSnapshot`.
- **Bounded Memory**: `estimatedIndexBytes + cachedPayloadBytes <= policy.maxMemoryBytes` always holds after every `record()`, `getDetail()`, and `updatePolicy()` call (for any single payload ≤ `maxBodyBytes`, guaranteed `<= maxMemoryBytes`).
- **Bounded Disk**: `entries.sumOf { it.diskBytes } <= policy.maxDiskBytes` always holds after every `record()` and `updatePolicy()` call.
- **Corruption Recovery**: Malformed `history-index.json` falls back to empty index + diagnostic warning without failing app startup; malformed or missing `entries/<id>.json` returns `ExecutionHistoryDetail(index, payload = null, payloadUnavailableReason = ...)`.

# Phase 0 Research: Request Execution History

**Feature**: `035-request-execution-history`  
**Date**: 2026-12-05

## 1. Storage Architecture (Lightweight Index + Lazy Per-Entry Payloads)

- **Decision**: Persist execution history under `<storageBaseDir>/history/` using a split layout:
  1. `history-index.json` — lightweight metadata index loaded once on startup into memory (`ExecutionHistoryIndexEntry`, ~300–500 bytes each; ~200 KB for 500 entries).
  2. `entries/<executionId>.json` — individual sanitized request/response snapshot payloads (`ExecutionHistoryPayload`), written asynchronously on capture and loaded lazily on demand into a bounded in-memory LRU cache.
  3. Place the models (`ExecutionHistoryModels.kt`) in `:core-model` and the storage engine (`ExecutionHistoryStore.kt`) in `:core-storage` so both `:ui-shared` (desktop app + embedded MCP) and `:mcp-server` (headless CLI `--mcp` mode) share one canonical implementation.
- **Rationale**:
  - Satisfies Q2 (local persistence across restarts with lazy loading) while keeping startup fast and resident memory strictly bounded.
  - Reading/writing a single entry is O(1) file I/O instead of rewriting a multi-megabyte JSON file on every Send.
  - Fault isolation: a corrupted payload file degrades only that single entry (`payloadUnavailable = true`) instead of breaking workspace startup or losing all history.
  - Uses Clapi's existing KMP file I/O and `kotlinx.serialization` stack with zero new third-party dependencies or native drivers.
- **Alternatives considered**:
  - Extending `private-state.json` with full response bodies: Rejected because `private-state.json` is rewritten wholesale on workspace mutations and merged by `HeadlessWorkspaceBackend`; multi-MB payloads would cause UI stutters and high memory usage.
  - Embedded SQLite database: Rejected because it introduces native driver complexity across macOS/Linux/Windows jpackage distributions without clear benefit at a 500-entry / 100 MB cap.

## 2. Deterministic Memory & Disk Budget Enforcement

- **Decision**: Enforce four deterministic guardrails inside `ExecutionHistoryStore` synchronized via a coroutine `Mutex`:
  1. **Per-body size cap & binary exclusion**: Request body and response body are each capped at `maxBodyBytes` (default `262_144` bytes / 256 KB UTF-8, configurable `16 KB..4 MB`). Oversized text is deterministically truncated on UTF-8 code-point boundaries with `truncated = true` and `originalBytes` preserved. Binary responses (detected by MIME type such as `image/*`, `audio/*`, `video/*`, `application/pdf`, `application/octet-stream`, `application/zip`, or null-byte check) store `binary = true` and `bodyText = null`.
  2. **Per-request & global entry caps**: Retain at most `maxEntriesPerRequest` (default `50`, configurable `5..500`) entries per `originRequestId`, and at most `maxGlobalEntries` (default `500`, configurable `50..5000`) entries globally, evicting oldest entries (FIFO) and deleting their payload files.
  3. **Resident memory budget (`maxMemoryBytes`, default 25 MB, configurable `5 MB..256 MB`)**: Track approximate in-memory byte footprint of the metadata index plus all cached `ExecutionHistoryPayload` entries in a `LinkedHashMap`-backed LRU cache. Before caching a newly captured or lazily loaded payload, evict least-recently-used payloads from RAM until `indexBytes + cachedPayloadBytes <= maxMemoryBytes`. Evicting from RAM never deletes the persisted disk file—it simply reverts to lazy-load state.
  4. **Local disk storage budget (`maxDiskBytes`, default 100 MB, configurable `10 MB..1024 MB`)**: Track `diskBytes` per entry (serialized payload size); when adding a new entry exceeds `maxDiskBytes`, evict the oldest entries from both disk and index until within budget.
- **Rationale**: Guarantees bounded RAM and disk even during 1,000+ rapid test-suite executions or 50 MB responses, while keeping sidebar and response-dropdown reads O(n) over tiny in-memory index objects (<200 ms).
- **Alternatives considered**:
  - Soft/WeakReference caching: Rejected because JVM GC behavior is non-deterministic and violates explicit bounded memory guarantees.
  - Dropping metadata when RAM fills: Rejected because evicting heavy payloads from the LRU cache while preserving tiny index rows keeps the full timeline browsable.

## 3. Zero-Exfiltration Secret Sanitization Pipeline

- **Decision**: Sanitize every execution snapshot **at capture time** (before entering RAM or disk) and **defensively on MCP read**:
  - Reuse Clapi's `SecretSanitizer` rules: mask sensitive headers (`Authorization`, `Proxy-Authorization`, `X-API-Key`, `API-Key`, `Token`, `Cookie`, `Set-Cookie`, `X-Auth-Token`, plus any user-flagged `secret = true` headers) preserving scheme prefixes (`Bearer ********`).
  - Never persist raw auth credentials (`AuthBasic.password`, `AuthBearer.token`, `AuthApiKey.value`, `AuthOAuth2` secrets/tokens)—store only sanitized auth type/metadata.
  - Collect all active secret variable values (environment, collection, folder, request, global, external secret managers) and scrub them (including URL-encoded and Base64 `user:pass` variants for secrets ≥ 4 chars) from resolved URLs, query parameters, non-sensitive headers, request bodies, response headers, response bodies, assertion messages, script logs, and error messages using `[REDACTED_SECRET]`.
  - Extract the core string/header scrubbing helper into `:core-model` (`HistorySecretScrubber` / shared utility) or invoke `SecretSanitizer` from `:ui-shared` and `:mcp-server` so there is one single source of truth for redaction rules.
- **Rationale**: Prevents secrets from ever being written to `~/.clapi/storage/history/` in plaintext and ensures UI History Snapshot tabs and MCP tools uphold the exact same zero-exfiltration invariant.
- **Alternatives considered**:
  - Sanitizing only in MCP responses: Rejected because plaintext secrets would still be persisted to local history files on disk.

## 4. Dedicated Read-Only History Snapshot Tab Architecture

- **Decision**: Represent History Snapshot tabs on `RequestTabState` with dedicated immutable metadata (`isHistorySnapshotTab: Boolean = false`, `historyExecutionId: String? = null`, `historySnapshot: ExecutionHistoryDetail? = null`, `historySnapshotLoading: Boolean = false`, `historySnapshotError: String? = null`) while preserving the entry's `kind` (`HTTP`, `GRAPHQL`, `GRPC`, `RABBITMQ`, `WEBSOCKET`) and `method` for tab badge rendering:
  - `MainScreen.kt` checks `if (tab.isHistorySnapshotTab)` before live protocol editors and renders a dedicated read-only `HistorySnapshotView` composable.
  - `AppState.openHistoryExecution(executionId)` checks if a History Snapshot tab for `executionId` is already open; if so, focuses it instead of opening a duplicate tab; otherwise creates a detached snapshot tab and lazily loads its payload via `ExecutionHistoryStore.getDetail(executionId)`.
  - `HistorySnapshotView` displays a prominent read-only banner (`History Snapshot · <timestamp> · <source>`) with explicit action buttons:
    - **Restore to Request**: Copies the captured request fields (method, URL, params, headers, body, protocol config; preserving existing secret/auth credentials without replacing secrets with masks) into the originating live tab (with confirmation dialog if the live tab has unsaved edits, or undo snackbar). Disabled/hidden with tooltip when originating request no longer exists, where **Save as New Request** is primary.
    - **Save as New Request**: Opens collection/folder save flow to create a new saved collection request from the snapshot.
    - **Re-send**: Creates or focuses a detached ad-hoc tab populated from the snapshot and executes it without overwriting the originating saved request's draft.
    - **Delete**: Removes the entry from history and closes the snapshot tab.
  - `TabsRepository` skips persisting `isHistorySnapshotTab` tabs across restarts so stale snapshot tabs don't clutter restored sessions.
  - `AppStateWorkspaceBackend` excludes `isHistorySnapshotTab` when matching live request tabs for MCP updates.
- **Rationale**: Satisfies Q1 (Option A) cleanly with zero risk of overwriting unsaved live edits and minimal disruption to existing `RequestTabState` tab bar, drag-and-drop, and keyboard navigation code.
- **Alternatives considered**:
  - Introducing a sealed `WorkspaceTab` hierarchy replacing `RequestTabState`: Rejected due to large refactor surface across 30+ UI components and test suites with no user-facing gain.

## 5. Per-Request Response History Dropdown & Global Sidebar History

- **Decision**:
  - **Response Pane History Dropdown**: Create `ResponseHistoryDropdownButton` using existing `Res.drawable.ic_history` placed immediately to the left of `ResponseMoreActionsButton` (`...`) in both `EmptyResponseHeader` and `ResponseStatusBar` in `ResponseViewer.kt` (covering HTTP, GraphQL, gRPC, and MCP), and also in `RabbitMqRpcReplyPane` / `RabbitMqTimelinePane` headers. The button shows a badge or tooltip with the count of retained executions for the current request (`originRequestId` or tab `id`), opens a newest-first dropdown showing status/error pill, relative/clock timestamp, duration, and byte size, plus an empty state and "Clear request history" action.
  - **Global Sidebar History Panel**: Upgrade `SidebarHistorySection.kt` and `SidebarHistoryRow.kt` to group entries chronologically by calendar date (`Today`, `Yesterday`, `YYYY-MM-DD`), show status code / error chip alongside method badge and timestamp, support inline filtering (text query + protocol/method + status outcome chips), and provide row context menu actions (`Open Snapshot`, `Save to Collection` for ad-hoc runs, `Go to Collection` for saved runs, `Remove from History`) plus a section-level `Clear History` action.
- **Rationale**: Matches Postman's global chronological timeline and Insomnia's contextual per-request dropdown simultaneously, while keeping `EmptyResponseHeader` populated so users can inspect previous runs even right after opening a request tab before hitting Send.

## 6. Legacy History Migration & Cross-Mode Compatibility

- **Decision**:
  - On first initialization of `ExecutionHistoryStore` when `history-index.json` does not exist, import any legacy `PrivateWorkspaceState.history` items from `private-state.json` as lightweight metadata-only entries (`hasPayload = false`, `source = HistoryExecutionSource.UI`) so upgrading users don't lose their existing history list.
  - Stop writing new `history` rows into `private-state.json` (keeping the field deserializable for backward compatibility).
  - Wire `ExecutionHistoryStore` into both `AppState` / `AppStateWorkspaceBackend` (Desktop UI + Embedded MCP) and `HeadlessWorkspaceBackend` (CLI `--mcp` mode) using the same `<storageBaseDir>/history/` directory.
- **Rationale**: Seamless upgrade path and identical MCP history behavior across both Desktop Embedded MCP and Headless CLI MCP modes.

## 7. MCP Server History Read Interface

- **Decision**: Add a new `HistoryTools` provider in `:mcp-server` registered in `ClapiMcpServer.allTools()` and `handleToolCall()`, plus two read-only MCP resources in `McpResourceRegistry`:
  - Tool `clapi_list_history`: Filterable, paginated newest-first list of execution summaries (`collection`, `requestId`, `kind`, `method`, `statusCategory`, `statusCode`, `source`, `query`, `sinceEpochMs`, `untilEpochMs`, `limit` default 25 max 100, `offset` default 0).
  - Tool `clapi_inspect_history`: Full sanitized inspection of a single `executionId`, supporting `jsonPath`, `byteOffset`, and `maxBodyLength` (default 4096, clamped `256..65536`) reusing `JsonPathInspector` and existing UTF-8 byte budgeting patterns from `clapi_inspect_response`.
  - Resources: `clapi://history` (recent 25 summaries) and `clapi://history/{executionId}` (sanitized snapshot preview).
  - Also enrich `ExecutionResultDto` returned by `clapi_execute_request` with optional `executionId: String?` so MCP agents can immediately reference or re-inspect the exact run in history!
- **Rationale**: Directly mirrors existing MCP tool conventions (`clapi_list_tree`, `clapi_inspect_response`), enforces zero-exfiltration and token-budgeting, and avoids breaking any existing MCP tool contracts.

## 8. Documentation Scope Assessment (`docs/`)

- **Decision**: Update and extend the VitePress documentation site (`docs/`):
  - Add `docs/organization/workspace/execution-history.md` and register it under `Organization > Workspace` in `docs/.vitepress/config.mts`.
  - Update `docs/request-types/http/response-viewer.md` with the per-request response history dropdown and read-only History Snapshot tabs.
  - Update `docs/automation/mcp-server.md` with `clapi_list_history`, `clapi_inspect_history`, and `clapi://history` resources.
  - Update `docs/settings/settings.md` with the History Retention Policy settings in the Data settings tab.
- **Rationale**: Execution History is a major user-facing subsystem spanning workspace UI, response inspection, settings, and MCP tools, directly fitting the existing `docs/` taxonomy (and explicitly requested by the user).

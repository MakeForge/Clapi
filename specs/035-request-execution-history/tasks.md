# Tasks: Request Execution History

**Input**: Design documents from `/specs/035-request-execution-history/`

**Prerequisites**: `plan.md`, `spec.md`, `research.md`, `data-model.md`, `contracts/history-store-api.md`, `contracts/mcp-history-tools.md`, `contracts/ui-history-components.md`, `quickstart.md`

**Tests**: Targeted unit, storage-governance, MCP-contract/security, and Compose Desktop UI tests are included for each critical boundary (memory/disk eviction, secret sanitization, MCP history read APIs, and non-destructive UI inspection).

**Organization**: Tasks are grouped by user story to enable independent implementation and testing of each story.

## Format: `[ID] [P?] [Story] Description`

- **[P]**: Can run in parallel (different files, no dependencies on incomplete tasks)
- **[Story]**: Which user story this task belongs to (`[US1]`–`[US5]`)
- Exact repository-relative file paths are included in every task description.

---

## Phase 1: Setup (Shared Infrastructure)

**Purpose**: Low-level KMP file primitives and localization strings needed across storage and UI phases.

- [ ] T001 Extend KMP storage file helpers with directory listing, file size lookup, recursive directory delete, and atomic text file write (`listFilesInDirectory`, `fileSizeBytes`, `deleteDirectoryRecursively`, `writeTextFileAtomic`) in `core-storage/src/commonMain/kotlin/io/github/makeforge/clapi/core/storage/opencollection/CollectionStorageDriver.kt` and desktop actuals in `core-storage/src/desktopMain/kotlin/io/github/makeforge/clapi/core/storage/opencollection/CollectionStorageDriver.desktop.kt`
- [ ] T002 [P] Add localization keys for execution history (date groups, status/method filter labels, response history dropdown tooltips/empty state, History Snapshot tab banner/actions, truncation/binary notices, and Data settings retention fields) in `ui-shared/src/commonMain/resources/i18n/en.json`, `ui-shared/src/commonMain/resources/i18n/es.json`, `ui-shared/src/commonMain/resources/i18n/fr.json`, `ui-shared/src/commonMain/resources/i18n/de.json`, and string accessors in `ui-shared/src/commonMain/kotlin/io/github/makeforge/clapi/ui/shared/i18n/Strings.kt`

---

## Phase 2: Foundational (Blocking Prerequisites)

**Purpose**: Core serializable data models, shared zero-exfiltration secret scrubbing, bounded lazy persistence store, and app-state wiring that ALL user stories depend on.

**⚠️ CRITICAL**: No user story work can begin until this phase is complete.

- [ ] T003 [P] Create `@Serializable` execution history models (`HistoryExecutionSource` [`UI`, `TEST_SUITE`, `MCP`], `HistoryOutcome` [`SUCCESS`, `REDIRECT`, `CLIENT_ERROR`, `SERVER_ERROR`, `NETWORK_ERROR`, `CANCELLED`], `ExecutionHistoryIndexEntry`, `HistoryKeyValue`, `HistoryAssertionResult`, `HistoryRequestSnapshot`, `HistoryResponseSnapshot`, `ExecutionHistoryPayload` [`schemaVersion = 1`], `ExecutionHistoryDetail`, `ExecutionHistoryIndexDocument` [`schemaVersion = 1`], `HistoryQueryFilter`, `HistoryRetentionPolicy` [defaults: `captureResponseBodies = true`, `maxGlobalEntries = 500` clamped `50..5_000`, `maxEntriesPerRequest = 50` clamped `5..500`, `maxBodyBytes = 262_144` clamped `16_384..4_194_304`, `maxMemoryBytes = 26_214_400` clamped `5_242_880..268_435_456`, `maxDiskBytes = 104_857_600` clamped `10_485_600..1_073_741_824`], `HistoryLoadReport`, `HistoryPage`, `HistoryStorageStats`) in `core-model/src/commonMain/kotlin/io/github/makeforge/clapi/core/model/ExecutionHistoryModels.kt` and unit tests for serialization and retention-policy clamping in `core-model/src/commonTest/kotlin/io/github/makeforge/clapi/core/model/ExecutionHistoryModelsTest.kt`
- [ ] T004 [P] Create shared zero-exfiltration scrubber `HistorySecretScrubber` (masking sensitive headers `authorization`, `proxy-authorization`, `x-api-key`, `api-key`, `token`, `cookie`, `set-cookie`, `x-auth-token` and secret-flagged headers while preserving scheme prefixes like `Bearer ********`, expanding known secret values `>= 4` chars with URL-encoded and Base64 `user:pass` variants, and replacing matches with `[REDACTED_SECRET]` across URLs, query params, headers, bodies, assertions, script logs, and errors) in `core-model/src/commonMain/kotlin/io/github/makeforge/clapi/core/model/HistorySecretScrubber.kt`, unit tests in `core-model/src/commonTest/kotlin/io/github/makeforge/clapi/core/model/HistorySecretScrubberTest.kt`, and align `mcp-server/src/commonMain/kotlin/io/github/makeforge/clapi/mcp/server/security/SecretSanitizer.kt` to share the same rules
- [ ] T005 [P] Implement `HistoryBodyProcessor` (deterministic UTF-8 code-point truncation to `maxBodyBytes` preserving `bodyOriginalBytes` and setting `bodyTruncated = true`, binary detection via MIME types `image/*`, `audio/*`, `video/*`, `application/pdf`, `application/octet-stream`, `application/zip` and null-byte check setting `binary = true` and `bodyText = null`, and capping `scriptLogs` to 200 lines) in `core-storage/src/commonMain/kotlin/io/github/makeforge/clapi/core/storage/history/HistoryBodyProcessor.kt`
- [ ] T006 Implement `ExecutionHistoryStore` and `DefaultExecutionHistoryStore` (`Mutex`-guarded `<storageBaseDir>/history/history-index.json` + lazy `entries/<executionId>.json` persistence, `LinkedHashMap` LRU RAM cache, FIFO per-request / global / disk eviction, LRU RAM cache eviction preserving index metadata, corrupt index/payload recovery without failing startup, and pure in-memory mode when `baseDirectory == null`) in `core-storage/src/commonMain/kotlin/io/github/makeforge/clapi/core/storage/history/ExecutionHistoryStore.kt` (depends on T001, T003, T005)
- [ ] T007 Create `HistoryCaptureHelper` to collect active secret values across global, environment, collection, folder, request, and external-secret scopes and build capture-time sanitized `ExecutionHistoryIndexEntry` + `ExecutionHistoryPayload` snapshots (including `rawUrlTemplate`, auth summary without raw credentials, metrics, assertions, and error/cancel outcomes) in `ui-shared/src/commonMain/kotlin/io/github/makeforge/clapi/ui/shared/components/executor/HistoryCaptureHelper.kt` (depends on T003, T004, T005)
- [ ] T008 Wire `ExecutionHistoryStore` into `AppState` (replacing deduplicated `recordHistory` with chronological `recordExecutionHistory`, exposing observable `executionHistoryEntries`, `historyEntriesForRequest(requestId)`, `deleteExecutionHistoryEntry(executionId)`, `clearRequestHistory(requestId)`, and `clearHistory()`) in `ui-shared/src/commonMain/kotlin/io/github/makeforge/clapi/ui/shared/state/AppState.kt`, and initialize `ExecutionHistoryStore` on startup using the loaded `AppSettings.toHistoryRetentionPolicy()` plus one-time legacy `PrivateWorkspaceState.history` migration (`hasPayload = false`) in `ui-shared/src/commonMain/kotlin/io/github/makeforge/clapi/ui/shared/persistence/WorkspaceRepository.kt` and `ui-shared/src/commonMain/kotlin/io/github/makeforge/clapi/ui/shared/persistence/PrivateStateRepository.kt` (depends on T006, T007)

**Checkpoint**: Foundation ready — `ExecutionHistoryStore`, secret scrubbing, body bounding, and `AppState` wiring are complete; user story phases can now proceed.

---

## Phase 3: User Story 1 - Chronological Global Execution History (Priority: P1) 🎯 MVP

**Goal**: Record every individual execution (saved, unsaved/ad-hoc, UI, test suite, and MCP) chronologically and present a Postman-style date-grouped, searchable, filterable History panel in the sidebar.

**Independent Test**: Execute the same saved request 3 times and 1 unsaved ad-hoc request (plus a failing network request); verify 4 distinct newest-first entries appear under Today with method/protocol badge, status outcome pill, and timestamp; filter by search text/status/method; save the ad-hoc entry to a collection; delete an entry with undo and clear history.

### Implementation for User Story 1

- [ ] T009 [P] [US1] Wire full chronological execution capture (saved requests, unsaved/ad-hoc requests, transport/timeout errors, and user cancellations, accepting `source: HistoryExecutionSource = HistoryExecutionSource.UI` so UI collection/folder test runs tag `HistoryExecutionSource.TEST_SUITE`) using `HistoryCaptureHelper` in `ui-shared/src/commonMain/kotlin/io/github/makeforge/clapi/ui/shared/components/executor/RequestExecutor.kt`
- [ ] T010 [P] [US1] Wire full chronological execution capture for GraphQL, gRPC, RabbitMQ (publish/RPC), and WebSocket connection metadata in `ui-shared/src/commonMain/kotlin/io/github/makeforge/clapi/ui/shared/components/executor/GraphQlRequestExecutor.kt`, `ui-shared/src/commonMain/kotlin/io/github/makeforge/clapi/ui/shared/components/executor/GrpcRequestExecutor.kt`, `ui-shared/src/commonMain/kotlin/io/github/makeforge/clapi/ui/shared/components/executor/RabbitMqExecutor.kt`, and `ui-shared/src/commonMain/kotlin/io/github/makeforge/clapi/ui/shared/components/executor/WebSocketRequestExecutor.kt`
- [ ] T011 [P] [US1] Record MCP-triggered (`HistoryExecutionSource.MCP`) and test-suite (`HistoryExecutionSource.TEST_SUITE`) executions with full sanitized snapshots into `ExecutionHistoryStore` in `ui-shared/src/commonMain/kotlin/io/github/makeforge/clapi/ui/shared/mcp/server/AppStateWorkspaceBackend.kt` and `mcp-server/src/commonMain/kotlin/io/github/makeforge/clapi/mcp/server/backend/HeadlessWorkspaceBackend.kt`
- [ ] T012 [US1] Upgrade `SidebarHistorySection` with reverse-chronological date group headers (`Today`, `Yesterday`, `YYYY-MM-DD` with `testTag("history-date-group-<label>")`), entry count badge, inline filter bar (`testTag("sidebar-history-filters")`) for text search + outcome (`All`, `2xx`, `4xx/5xx`, `Errors`) + method/protocol filters, and confirmed `Clear History` action (`testTag("sidebar-history-clear")`) in `ui-shared/src/commonMain/kotlin/io/github/makeforge/clapi/ui/shared/components/sidebar/SidebarHistorySection.kt`
- [ ] T013 [US1] Upgrade `SidebarHistoryRow` to render method/protocol badge, display name or sanitized URL, outcome-colored status pill (`200`/`404`/`ERR`), non-UI source badge (`MCP`/`Suite`), execution timestamp, `testTag("history-row-<executionId>")`, and context menu actions (`Open Snapshot`, `Save to Collection` for ad-hoc/deleted requests, `Go to Collection`, `Remove from History` with undo snackbar) in `ui-shared/src/commonMain/kotlin/io/github/makeforge/clapi/ui/shared/components/sidebar/SidebarHistoryRow.kt` and `ui-shared/src/commonMain/kotlin/io/github/makeforge/clapi/ui/shared/state/UndoableWorkspaceActions.kt`

**Checkpoint**: User Story 1 is functional and independently testable — every execution is captured chronologically and browsable/filterable in the global sidebar History.

---

## Phase 4: User Story 2 - Per-Request Response History Dropdown (Priority: P1)

**Goal**: Place a history icon right next to the response pane overflow ("...") actions (collapse, detach, etc.) that opens a dropdown of all retained previous executions for that specific request.

**Independent Test**: Execute a single request 4 times with different responses/statuses, click `response-history-button` adjacent to `response-more-options-button` (`...`), verify all 4 entries appear newest-first with status, timestamp, duration, and size, verify empty state on an unexecuted request, and verify clearing that request's history.

### Implementation for User Story 2

- [ ] T014 [P] [US2] Create reusable `ResponseHistoryDropdownButton` composable (using `Res.drawable.ic_history`, 28 dp icon button, tooltip with retained count, `testTag("response-history-button")`, `testTag("response-history-menu")`, scrollable newest-first list up to ~360 dp showing outcome-colored status pill, timestamp, duration, byte size, optional source badge, `testTag("response-history-item-<executionId>")`, `testTag("response-history-empty")` empty state, and `testTag("response-history-clear")` per-request clear action) in `ui-shared/src/commonMain/kotlin/io/github/makeforge/clapi/ui/shared/components/history/ResponseHistoryDropdown.kt`
- [ ] T015 [US2] Integrate `ResponseHistoryDropdownButton` directly to the left of `ResponseMoreActionsButton` (`...`) in both `EmptyResponseHeader` and `ResponseStatusBar` (hidden when `tab.isHistorySnapshotTab` is true) in `ui-shared/src/commonMain/kotlin/io/github/makeforge/clapi/ui/shared/components/ResponseViewer.kt` (depends on T014)
- [ ] T016 [P] [US2] Integrate `ResponseHistoryDropdownButton` into RabbitMQ reply and timeline pane headers in `ui-shared/src/commonMain/kotlin/io/github/makeforge/clapi/ui/shared/components/rabbitmq/RabbitMqRpcReplyPane.kt` and `ui-shared/src/commonMain/kotlin/io/github/makeforge/clapi/ui/shared/components/rabbitmq/RabbitMqTimelinePane.kt` (depends on T014)

**Checkpoint**: User Story 2 is functional and independently testable — every request's response pane exposes contextual per-request execution history right next to `...`.

---

## Phase 5: User Story 3 - Safe Inspection Without Overwriting Live Request Settings (Priority: P1)

**Goal**: Open any clicked historical execution (from sidebar History or response history dropdown) in a dedicated, clearly badged, read-only **History Snapshot tab** detached from the live request tab so unsaved and saved edits are never overwritten, while supporting explicit Restore, Save as New, Re-send, and Delete actions.

**Independent Test**: Edit an open request tab without saving (dirty state), click an earlier execution in the response history dropdown and in sidebar History, verify a read-only History Snapshot tab opens (deduplicated if clicked twice), verify live tab unsaved edits remain 100% untouched, test **Restore to Request** (confirmation when dirty + preserves existing secret credentials), **Save as New Request**, **Re-send**, and deleted-request resilience.

### Implementation for User Story 3

- [ ] T017 [US3] Add detached snapshot state fields (`isHistorySnapshotTab: Boolean = false`, `historyExecutionId: String? = null`, `historySnapshotDetail: ExecutionHistoryDetail? = null`, `historySnapshotLoading: Boolean = false`, `historySnapshotError: String? = null`) to `RequestTabState` in `ui-shared/src/commonMain/kotlin/io/github/makeforge/clapi/ui/shared/state/RequestTabState.kt`, skip persisting snapshot tabs in `ui-shared/src/commonMain/kotlin/io/github/makeforge/clapi/ui/shared/persistence/TabsRepository.kt`, and exclude snapshot tabs from live-tab matching in `ui-shared/src/commonMain/kotlin/io/github/makeforge/clapi/ui/shared/mcp/server/AppStateWorkspaceBackend.kt` (sequence after T011 on `AppStateWorkspaceBackend.kt`)
- [ ] T018 [US3] Implement `openHistoryExecution(executionId)` (deduplicating open snapshot tabs by `historyExecutionId`, lazily loading `ExecutionHistoryDetail` off the UI thread), `restoreHistorySnapshotToRequest(detail)` (preferring `rawUrlTemplate`, never replacing existing secrets/auth with `"********"`, prompting confirmation if target live tab is dirty, supporting undo), `saveHistorySnapshotAsNewRequest(detail)`, and `resendHistorySnapshot(detail)` (detached ad-hoc execution) in `ui-shared/src/commonMain/kotlin/io/github/makeforge/clapi/ui/shared/state/AppState.kt` (depends on T017)
- [ ] T019 [US3] Create dedicated read-only `HistorySnapshotView` composable (`testTag("history-snapshot-banner")` showing `"History Snapshot"`, timestamp, source, status, duration, truncation/binary indicators; action buttons `testTag("history-snapshot-restore")`, `testTag("history-snapshot-save-new")`, `testTag("history-snapshot-resend")`, `testTag("history-snapshot-delete")`; split view honoring `responseLayout` with read-only Sent Request Inspector and read-only Response Inspector including Pretty/Raw/Preview body, headers, metrics, assertions, script logs/errors, and unavailable-payload fallback) in `ui-shared/src/commonMain/kotlin/io/github/makeforge/clapi/ui/shared/components/history/HistorySnapshotView.kt` (depends on T017, T018)
- [ ] T020 [US3] Dispatch `HistorySnapshotView` in `ui-shared/src/commonMain/kotlin/io/github/makeforge/clapi/ui/shared/MainScreen.kt` when `tab.isHistorySnapshotTab == true`, and render history icon badge (`Res.drawable.ic_history`) + non-dirty `testTag("tab-history-<executionId>")` tab styling in `ui-shared/src/commonMain/kotlin/io/github/makeforge/clapi/ui/shared/components/RequestTabsBar.kt` (depends on T019)

**Checkpoint**: User Story 3 is functional and independently testable — clicking any historical execution safely opens a read-only detached History Snapshot tab with zero risk of overwriting live request settings.

---

## Phase 6: User Story 4 - Bounded Memory and Storage Governance (Priority: P2)

**Goal**: Expose user-configurable history retention bounds (within safe min/max guardrails) and live RAM/disk usage visibility in Settings → Data, and rigorously verify deterministic memory/disk/body/binary eviction and restart persistence.

**Independent Test**: Adjust limits in Settings → Data, execute 1,000 consecutive requests including >5 MB JSON and binary payloads, verify resident memory stays `<= maxMemoryBytes` (default 25 MB), disk usage stays `<= maxDiskBytes` (default 100 MB), bodies truncate cleanly at `maxBodyBytes` (default 256 KB), binary payloads exclude raw bytes, restarts preserve history with lazy loading, and Clear History reclaims resources immediately.

### Implementation for User Story 4

- [ ] T021 [P] [US4] Add observable `HistoryRetentionPolicy` settings fields (`historyCaptureResponseBodies`, `historyMaxGlobalEntries` [`50..5_000`], `historyMaxEntriesPerRequest` [`5..500`], `historyMaxBodyKb` [`16..4_096`], `historyMaxMemoryMb` [`5..256`], `historyMaxDiskMb` [`10..1_024`]) and `toHistoryRetentionPolicy()` helper in `ui-shared/src/commonMain/kotlin/io/github/makeforge/clapi/ui/shared/state/AppSettings.kt`, persist/load them with clamping in `ui-shared/src/commonMain/kotlin/io/github/makeforge/clapi/ui/shared/persistence/SettingsRepository.kt`, and ensure startup passes the loaded policy into `ExecutionHistoryStore.updatePolicy(...)` in `ui-shared/src/commonMain/kotlin/io/github/makeforge/clapi/ui/shared/persistence/WorkspaceRepository.kt`
- [ ] T022 [US4] Add Request Execution History retention controls (`testTag("setting-history-capture-bodies")` toggle, clamped numeric fields for max total entries, max entries per request, max body size KB, max memory budget MB, max local disk storage MB calling `ExecutionHistoryStore.updatePolicy(...)`, live footprint summary line from `ExecutionHistoryStore.stats()`, and updated `Clear History` action that clears store + closes open History Snapshot tabs) in `ui-shared/src/commonMain/kotlin/io/github/makeforge/clapi/ui/shared/components/dialogs/settings/DataSettingsPane.kt` (depends on T021)
- [ ] T023 [P] [US4] Write unit and stress tests for `DefaultExecutionHistoryStore`, `HistoryBodyProcessor`, and `HistorySecretScrubber` covering per-request FIFO (50), global FIFO (500), 1,000-entry stress within 25 MB RAM / 100 MB disk bounds, 256 KB UTF-8 body truncation, binary MIME & null-byte exclusion, restart persistence with lazy on-demand payload loading, corrupt index/payload recovery, and capture-time secret redaction in `core-storage/src/commonTest/kotlin/io/github/makeforge/clapi/core/storage/history/ExecutionHistoryStoreTest.kt`

**Checkpoint**: User Story 4 is verified — memory, disk, per-body, and binary bounds are strictly enforced, configurable, and tested under 1,000-execution load.

---

## Phase 7: User Story 5 - MCP Server History Read Access (Priority: P2)

**Goal**: Expose read-only MCP history listing and inspection tools (`clapi_list_history`, `clapi_inspect_history`) and resources (`clapi://history`, `clapi://history/{executionId}`) across both Desktop Embedded MCP and Headless CLI MCP modes with strict zero-exfiltration redaction and response-body budgeting.

**Independent Test**: Execute requests containing secrets via UI and MCP, call `clapi_list_history` with filters (`collection`, `requestId`, `kind`, `method`, `statusCategory`, `statusCode`, `source`, `query`, `sinceEpochMs`, `untilEpochMs`, `limit`, `offset`), call `clapi_inspect_history` with `executionId`, `jsonPath`, `byteOffset`, and `maxBodyLength`, read `clapi://history` and `clapi://history/{executionId}`, and verify accurate results, structured not-found errors, and zero secret leakage.

### Implementation for User Story 5

- [ ] T024 [P] [US5] Add MCP history DTOs (`ListHistoryInput`, `InspectHistoryInput`, `HistorySummaryDto`, `HistoryListResultDto`, `HistoryRequestSnapshotDto`, `HistoryResponseSnapshotDto`, `HistoryInspectResultDto`), `listHistory`/`inspectHistory` methods on `McpWorkspaceBackend`, and optional nullable `executionId: String? = null` on `ExecutionResultDto` in `mcp-server/src/commonMain/kotlin/io/github/makeforge/clapi/mcp/server/backend/McpWorkspaceBackend.kt`
- [ ] T025 [P] [US5] Implement `HistoryTools` MCP tool provider (`clapi_list_history` with `limit` default `25` clamped `1..100` and all filter parameters from `contracts/mcp-history-tools.md`; `clapi_inspect_history` with required `executionId`, optional `jsonPath`, `byteOffset` default `0`, `maxBodyLength` default `4096` clamped `256..65536`, and structured not-found/invalid errors) in `mcp-server/src/commonMain/kotlin/io/github/makeforge/clapi/mcp/server/tools/HistoryTools.kt` and register it in `mcp-server/src/commonMain/kotlin/io/github/makeforge/clapi/mcp/server/ClapiMcpServer.kt` (depends on T024)
- [ ] T026 [P] [US5] Register read-only static resource `clapi://history` (recent 25 summaries) and template resource `clapi://history/{executionId}` (default `maxBodyLength = 4096`, throwing `NodeNotFoundException` on unknown IDs) in `mcp-server/src/commonMain/kotlin/io/github/makeforge/clapi/mcp/server/resources/McpResourceRegistry.kt` (depends on T024)
- [ ] T027 [US5] Implement `listHistory` and `inspectHistory` (supporting UUID/slash-path collection and request resolution via `NodeLookupResolver`, defensive `SecretSanitizer` scrubbing, `JsonPathInspector` extraction, and UTF-8 byte budgeting) and populate `ExecutionResultDto.executionId` in `mcp-server/src/commonMain/kotlin/io/github/makeforge/clapi/mcp/server/backend/HeadlessWorkspaceBackend.kt` and `ui-shared/src/commonMain/kotlin/io/github/makeforge/clapi/ui/shared/mcp/server/AppStateWorkspaceBackend.kt` (depends on T011, T024)
- [ ] T028 [US5] Add unit and protocol tests for `clapi_list_history`, `clapi_inspect_history`, `clapi://history`, `clapi://history/{executionId}`, filter combinations, JSONPath + byteOffset pagination, unknown/evicted ID errors, and zero-exfiltration secret redaction in `mcp-server/src/commonTest/kotlin/io/github/makeforge/clapi/mcp/server/HistoryToolsTest.kt` (depends on T025, T026, T027)

**Checkpoint**: User Story 5 is verified — MCP clients can list, filter, and inspect sanitized execution history across both Embedded Desktop and Headless CLI modes.

---

## Phase 8: Polish, Verification & Documentation

**Purpose**: End-to-end Compose UI tests, warranted user-facing documentation updates in `docs/`, full quickstart validation, and `CHANGELOG.md` update.

- [ ] T029 [P] Add Compose Desktop UI tests verifying chronological date-grouped sidebar History + filters, per-request response history dropdown adjacent to `...` (empty & populated states), read-only History Snapshot tab deduplication, non-overwriting dirty live tab inspection + restore confirmation, and Settings → Data retention controls in `ui-desktop/src/desktopTest/kotlin/io/github/makeforge/clapi/ui/desktop/ExecutionHistoryUiTest.kt`, and update affected legacy history assertions in `ui-desktop/src/desktopTest/kotlin/io/github/makeforge/clapi/ui/desktop/HistoryValidationUiTest.kt`
- [ ] T030 [P] Create dedicated Execution History documentation page covering global chronological history, per-request response history dropdown, read-only History Snapshot tabs (Restore, Save as New, Re-send), memory/disk retention limits, and secret redaction in `docs/organization/workspace/execution-history.md`, and register `/organization/workspace/execution-history` in both `nav` and `sidebar` under `Organization > Workspace` in `docs/.vitepress/config.mts`
- [ ] T031 [P] Update `docs/request-types/http/response-viewer.md` (response pane history dropdown button next to `...` and History Snapshot tabs), `docs/automation/mcp-server.md` (`clapi_list_history`, `clapi_inspect_history`, `clapi://history`, `clapi://history/{executionId}`, and `ExecutionResultDto.executionId`), and `docs/settings/settings.md` (Request Execution History retention bounds & memory/disk caps in Data settings)
- [ ] T032 Run full validation commands from `specs/035-request-execution-history/quickstart.md` (`./gradlew :core-model:desktopTest :core-storage:desktopTest :mcp-server:desktopTest :ui-desktop:desktopTest` and `cd docs && npm run docs:build`) and fix any failures or warnings
- [ ] T033 Update `CHANGELOG.md` (adding a concise entry under `### New Features`, promoting or inserting a new SemVer `MINOR` `## [X.Y.Z] - TBD` section if needed) and keep `appVersion` synchronized in `gradle.properties` per the Changelog & Versioning Policy in `AGENTS.md`

---

## Dependencies & Execution Order

### Phase Dependencies

- **Phase 1 (Setup)**: No dependencies — starts immediately (`T001`, `T002` can run in parallel).
- **Phase 2 (Foundational)**: Depends on Phase 1 (`T003`, `T004`, `T005` parallel → `T006` → `T007` → `T008`). **BLOCKS all user stories**.
- **Phase 3 (US1 — Global History, P1)**: Depends on Phase 2.
- **Phase 4 (US2 — Response Dropdown, P1)**: Depends on Phase 2 (can run in parallel with US1 once Phase 2 finishes).
- **Phase 5 (US3 — History Snapshot Tab, P1)**: Depends on Phase 2 (wires into click targets from US1/US2, independently testable via `AppState.openHistoryExecution`).
- **Phase 6 (US4 — Bounded Memory/Disk Settings & Stress Tests, P2)**: Depends on Phase 2 (`T023` can run immediately after `T006`; `T021`–`T022` parallel with US1–US3).
- **Phase 7 (US5 — MCP History Read Tools, P2)**: Depends on Phase 2 + `T011` (MCP capture in backends).
- **Phase 8 (Polish & Docs)**: Depends on Phases 3–7 (`T030` and `T031` docs tasks can run in parallel with `T029` UI tests before `T032` final validation and `T033` changelog).

### Parallel Opportunities

```bash
# Phase 2 parallel model & processing foundation:
T003: core-model/.../ExecutionHistoryModels.kt
T004: core-model/.../HistorySecretScrubber.kt + mcp-server/.../SecretSanitizer.kt
T005: core-storage/.../HistoryBodyProcessor.kt

# Phase 3 (US1) parallel executor capture wiring:
T009: ui-shared/.../executor/RequestExecutor.kt
T010: ui-shared/.../executor/{GraphQl,Grpc,RabbitMq,WebSocket}RequestExecutor.kt
T011: AppStateWorkspaceBackend.kt + HeadlessWorkspaceBackend.kt

# Phase 7 (US5) parallel MCP schema & registry definitions:
T024: McpWorkspaceBackend.kt (DTOs + interface)
T025: HistoryTools.kt + ClapiMcpServer.kt
T026: McpResourceRegistry.kt

# Phase 8 parallel UI tests & documentation updates:
T029: ui-desktop/.../ExecutionHistoryUiTest.kt
T030: docs/organization/workspace/execution-history.md + docs/.vitepress/config.mts
T031: docs/{request-types/http/response-viewer,automation/mcp-server,settings/settings}.md
```

---

## Implementation Strategy

### MVP First (P1 Core Experience: Phases 1–5)

1. Complete **Phase 1 (Setup)** + **Phase 2 (Foundational)** → Bounded lazy `ExecutionHistoryStore`, secret scrubber, and `AppState` wiring ready.
2. Complete **Phase 3 (US1)** → Postman-style chronological sidebar History capturing every execution.
3. Complete **Phase 4 (US2)** + **Phase 5 (US3)** → Per-request response history dropdown adjacent to `...` opening detached read-only History Snapshot tabs without overwriting live edits.
4. **STOP & VALIDATE**: Test all three P1 stories end-to-end before proceeding.

### Full Delivery (P2 Governance, MCP & Docs: Phases 6–8)

5. Complete **Phase 6 (US4)** → Configurable retention bounds in Settings → Data + 1,000-entry memory/disk stress tests.
6. Complete **Phase 7 (US5)** → Read-only `clapi_list_history`, `clapi_inspect_history`, and `clapi://history` MCP resources + zero-exfiltration tests.
7. Complete **Phase 8 (Polish & Docs)** → Desktop UI test suite, VitePress docs additions/updates, full quickstart verification, and `CHANGELOG.md` update.

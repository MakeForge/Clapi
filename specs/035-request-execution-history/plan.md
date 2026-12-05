# Implementation Plan: Request Execution History

**Branch**: `035-request-execution-history` | **Date**: 2026-12-05 | **Spec**: [spec.md](spec.md)

**Input**: Feature specification from `/specs/035-request-execution-history/spec.md`

## Summary

Upgrade Clapi's current MRU-only history list into a full Postman + Insomnia style **Request Execution History** subsystem across the Desktop UI, local persistence, and MCP server:
1. **Bounded Local Persistence with Lazy Loading (`:core-model`, `:core-storage`)**: Split history storage under `<storageBaseDir>/history/` into a lightweight resident metadata index (`history-index.json`) plus lazily loaded per-execution sanitized payload files (`entries/<executionId>.json`) behind a `Mutex`-guarded `ExecutionHistoryStore` with deterministic per-body truncation (default 256 KB), binary body exclusion, per-request cap (default 50), global entry cap (default 500), hard resident memory LRU budget (default 25 MB), and hard local disk cap (default 100 MB).
2. **Non-Destructive Inspection & Contextual Access (`:ui-shared`, `:ui-desktop`)**:
   - Chronological date-grouped, searchable/filterable global sidebar History recording every execution (saved and ad-hoc, across UI, test suite, and MCP).
   - Reusable `ResponseHistoryDropdownButton` placed directly adjacent to the response pane overflow menu (`...` for collapse/detach) across response viewers.
   - Dedicated, clearly badged read-only **History Snapshot tabs** detached from live request tabs so unsaved/saved live edits are never overwritten, with explicit **Restore to Request**, **Save as New Request**, **Re-send**, and **Delete** actions.
   - Configurable retention controls and live footprint indicator in **Settings → Data**.
3. **Zero-Exfiltration MCP Read Capabilities (`:mcp-server`, `:ui-shared`)**: Add read-only `clapi_list_history` and `clapi_inspect_history` tools plus `clapi://history` and `clapi://history/{executionId}` resources across both `AppStateWorkspaceBackend` and `HeadlessWorkspaceBackend`, enforcing capture-time and read-time secret scrubbing.
4. **Documentation (`docs/`)**: Add dedicated Execution History guide and update Response Viewer, MCP Server, and Settings documentation pages.

## Technical Context

**Language/Version**: Kotlin 2.4.10 (Kotlin Multiplatform targeting Desktop JVM)

**Primary Dependencies**: Compose Multiplatform 1.13.0, Ktor 3.6.1, kotlinx.coroutines 1.10.2, kotlinx.serialization 1.8.1, kotlinx-datetime 0.6.2, Koin 4.0.2

**Storage**: Local file-based JSON storage under `<storageBaseDir>/history/` (`history-index.json` + lazy `entries/<executionId>.json`), strictly local and excluded from Git sync; retention policy settings stored via `SettingsRepository` / `PlatformStorage`

**Testing**: `kotlin.test`, `kotlinx.coroutines.test`, Compose Desktop UI Test (`:ui-desktop:desktopTest`), MCP protocol/tool unit & integration tests (`:mcp-server:desktopTest`), storage & eviction unit tests (`:core-storage:desktopTest`)

**Target Platform**: Desktop JVM (Linux, macOS, Windows) + Headless CLI `--mcp` Stdio / Embedded HTTP MCP Server

**Project Type**: Multi-module Kotlin Multiplatform Desktop Application & Embedded/Headless MCP Server

**Performance Goals**: Sidebar History and per-request response dropdown open/render in `< 200 ms` even with 500 retained entries; startup reads only the lightweight metadata index (`~200 KB`); payload loading is lazy and off the UI thread

**Constraints**: Hard resident memory cap (default 25 MB), hard local disk cap (default 100 MB), per-body truncation cap (default 256 KB), binary body exclusion, zero-exfiltration secret redaction before disk write and before MCP output, zero mutation of live request tabs when viewing snapshots

**Scale/Scope**: Default 500 global executions / 50 per request (configurable up to 5,000 / 500), spanning HTTP, GraphQL, gRPC, RabbitMQ, MCP, and WebSocket connection metadata

## Constitution Check

*GATE: Must pass before Phase 0 research. Re-check after Phase 1 design.*

`.specify/memory/constitution.md` currently contains the unpopulated template placeholders, so project governance falls back to repository standards in `DEVELOPMENT.md`, `.github/copilot-instructions.md`, and `AGENTS.md`:
- **Module Boundary Hygiene**: PASS — Shared `@Serializable` models in `:core-model`, bounded store in `:core-storage`, MCP tools/resources in `:mcp-server`, Compose UI in `:ui-shared`. No circular dependencies and no new third-party dependencies.
- **Zero-Exfiltration Security**: PASS — Capture-time and read-time secret scrubbing using `SecretSanitizer` rules; raw secrets never persisted in `history/` and never returned by MCP tools.
- **Testability**: PASS — `ExecutionHistoryStore` supports pure in-memory mode (`baseDirectory = null`) and temp-directory mode for deterministic unit, eviction, persistence, corruption-recovery, MCP, and Compose UI tests.
- **Changelog & Documentation Policy**: PASS — `CHANGELOG.md` / `gradle.properties` updated on implementation per `AGENTS.md`, and `docs/` pages planned explicitly below.

*Post-Design Re-Check (after Phase 1)*: All gates remain **PASS**. Data model, storage contracts, MCP schemas, and UI component boundaries introduce zero violations.

## Project Structure

### Documentation (this feature)

```text
specs/035-request-execution-history/
├── plan.md                              # This file (/speckit-plan output)
├── research.md                          # Phase 0 architecture & tradeoff decisions
├── data-model.md                        # Phase 1 entities, retention bounds & lifecycles
├── quickstart.md                        # Phase 1 end-to-end validation guide
├── contracts/
│   ├── history-store-api.md             # ExecutionHistoryStore & McpWorkspaceBackend contracts
│   ├── mcp-history-tools.md             # clapi_list_history, clapi_inspect_history & resources
│   └── ui-history-components.md         # Response dropdown, Snapshot tab, Sidebar & Settings UI
└── tasks.md                             # Phase 2 output (/speckit-tasks — not created here)
```

### Source Code (repository root)

```text
core-model/src/commonMain/kotlin/io/github/makeforge/clapi/core/model/
├── ExecutionHistoryModels.kt            # New: IndexEntry, Request/ResponseSnapshot, Payload, RetentionPolicy, QueryFilter
└── HistorySecretScrubber.kt             # New: Shared zero-exfiltration header/text scrubbing primitives

core-storage/src/commonMain/kotlin/io/github/makeforge/clapi/core/storage/
├── history/
│   ├── ExecutionHistoryStore.kt         # New: Interface + DefaultExecutionHistoryStore (index + lazy LRU + FIFO caps)
│   └── HistoryBodyProcessor.kt          # New: UTF-8 code-point truncation & binary payload detection
└── opencollection/
    └── CollectionStorageDriver.kt       # Extend: KMP directory listing / atomic file move helpers for history/

core-storage/src/desktopMain/kotlin/io/github/makeforge/clapi/core/storage/opencollection/
└── CollectionStorageDriver.desktop.kt   # Extend: Desktop actuals for directory listing & atomic file replace

mcp-server/src/commonMain/kotlin/io/github/makeforge/clapi/mcp/server/
├── ClapiMcpServer.kt                    # Register HistoryTools provider
├── backend/
│   ├── McpWorkspaceBackend.kt           # Add listHistory/inspectHistory DTOs & methods + ExecutionResultDto.executionId
│   └── HeadlessWorkspaceBackend.kt      # Wire ExecutionHistoryStore for capture & MCP history reads
├── resources/
│   └── McpResourceRegistry.kt           # Add clapi://history and clapi://history/{executionId}
├── security/
│   └── SecretSanitizer.kt               # Delegate/align with shared HistorySecretScrubber rules
└── tools/
    └── HistoryTools.kt                  # New: clapi_list_history & clapi_inspect_history tool definitions & handlers

ui-shared/src/commonMain/kotlin/io/github/makeforge/clapi/ui/shared/
├── MainScreen.kt                        # Render HistorySnapshotView when tab.isHistorySnapshotTab == true
├── components/
│   ├── ResponseViewer.kt                # Add ResponseHistoryDropdownButton next to ResponseMoreActionsButton ("...")
│   ├── RequestTabsBar.kt                # Render history badge & clean label for History Snapshot tabs
│   ├── history/
│   │   ├── ResponseHistoryDropdown.kt   # New: Reusable per-request history icon & dropdown menu
│   │   └── HistorySnapshotView.kt       # New: Detached read-only request+response snapshot viewer + action bar
│   ├── rabbitmq/
│   │   ├── RabbitMqRpcReplyPane.kt      # Wire ResponseHistoryDropdownButton in reply pane header
│   │   └── RabbitMqTimelinePane.kt      # Wire ResponseHistoryDropdownButton in timeline header
│   ├── sidebar/
│   │   ├── SidebarHistorySection.kt     # Upgrade: Date grouping, inline status/method filters, count & Clear action
│   │   └── SidebarHistoryRow.kt         # Upgrade: Status badge, ad-hoc Save to Collection, open snapshot tab
│   ├── executor/
│   │   ├── RequestExecutor.kt           # Capture sanitized ExecutionHistoryIndexEntry + Payload on success/error/cancel
│   │   ├── GraphQlRequestExecutor.kt    # Capture sanitized ExecutionHistoryIndexEntry + Payload
│   │   ├── GrpcRequestExecutor.kt       # Capture sanitized ExecutionHistoryIndexEntry + Payload
│   │   ├── RabbitMqExecutor.kt          # Capture sanitized ExecutionHistoryIndexEntry + Payload
│   │   ├── WebSocketRequestExecutor.kt  # Capture bounded WebSocket session connection metadata
│   │   └── HistoryCaptureHelper.kt      # New: Shared capture + secret collection + sanitization bridge
│   └── dialogs/settings/
│       └── DataSettingsPane.kt          # Add History Retention Policy controls & live memory/disk footprint display
├── i18n/
│   └── Strings.kt                       # Add execution history i18n string accessors (+ resources/i18n/{en,es,fr,de}.json)
├── mcp/server/
│   └── AppStateWorkspaceBackend.kt      # Implement listHistory/inspectHistory & skip snapshot tabs for live-tab updates
├── persistence/
│   ├── PrivateStateRepository.kt        # Legacy one-time history migration support
│   ├── SettingsRepository.kt            # Persist/load HistoryRetentionPolicy fields
│   ├── TabsRepository.kt                # Exclude ephemeral History Snapshot tabs from saved live tabs
│   └── WorkspaceRepository.kt           # Initialize ExecutionHistoryStore with persisted policy & migrate legacy history
└── state/
    ├── AppSettings.kt                   # Add HistoryRetentionPolicy observable settings fields
    ├── AppState.kt                      # Wire ExecutionHistoryStore, openHistoryExecution, restore/resend/save/clear actions
    ├── RequestTabState.kt               # Add isHistorySnapshotTab, historyExecutionId, historySnapshot state fields
    └── UndoableWorkspaceActions.kt      # Extend undo snackbar support for execution history entry removal

core-model/src/commonTest/kotlin/.../ExecutionHistoryModelsTest.kt      # New: Serialization, bounds clamping & secret scrubber tests
core-storage/src/commonTest/kotlin/.../ExecutionHistoryStoreTest.kt     # New: Caps, FIFO/LRU, truncation, binary, disk, recovery
mcp-server/src/commonTest/kotlin/.../HistoryToolsTest.kt                # New: Filtering, pagination, JSONPath, zero-exfiltration
ui-desktop/src/desktopTest/kotlin/.../ExecutionHistoryUiTest.kt         # New: Dropdown, Snapshot tab, non-overwrite, settings UI

docs/
├── .vitepress/config.mts                # Register Execution History under Organization > Workspace (nav & sidebar)
├── organization/workspace/execution-history.md  # New: Full user guide for Execution History & Retention Bounds
├── request-types/http/response-viewer.md        # Update: Per-request history dropdown & History Snapshot tabs
├── automation/mcp-server.md                     # Update: clapi_list_history, clapi_inspect_history & resources
└── settings/settings.md                         # Update: History retention limits & memory/disk budget settings
```

**Structure Decision**: Reuse Clapi's existing multi-module KMP layout (`:core-model` → `:core-storage` → `:mcp-server` → `:ui-shared` → `:ui-desktop`) with zero new Gradle modules. Placing the history models in `:core-model` and `ExecutionHistoryStore` in `:core-storage` guarantees a single canonical bounded engine shared by Desktop UI, Embedded MCP, and Headless CLI MCP.

### Documentation Impact (`docs/`)

- **Impact**: Add + Update
- **Pages**:
  - **Add**: `docs/organization/workspace/execution-history.md` — Dedicated guide explaining chronological global History, per-request response history dropdowns, read-only History Snapshot tabs (Restore, Save as New, Re-send), memory/disk retention limits, and zero-exfiltration secret redaction.
  - **Update**: `docs/.vitepress/config.mts` — Register `/organization/workspace/execution-history` in both `nav` and `sidebar` under `Organization > Workspace`.
  - **Update**: `docs/request-types/http/response-viewer.md` — Document the response pane history icon next to the overflow menu (`...`) and opening read-only History Snapshot tabs.
  - **Update**: `docs/automation/mcp-server.md` — Document `clapi_list_history`, `clapi_inspect_history`, `clapi://history`, `clapi://history/{executionId}`, and the `executionId` field returned by `clapi_execute_request`.
  - **Update**: `docs/settings/settings.md` — Document the Request Execution History retention controls (body capture toggle, global/per-request caps, body size cap, resident memory budget, local storage cap, and Clear History).

## Complexity Tracking

No constitution or architectural violations require justification.

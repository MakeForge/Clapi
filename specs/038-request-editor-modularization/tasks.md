---

description: "Actionable, dependency-ordered task list for Request Tab State & Editor Modularization"
---

# Tasks: Request Tab State & Editor Modularization

**Input**: Design documents from `/specs/038-request-editor-modularization/`  
**Prerequisites**: [plan.md](./plan.md), [spec.md](./spec.md), [research.md](./research.md), [data-model.md](./data-model.md), [contracts/tab-state-contract.md](./contracts/tab-state-contract.md), [contracts/shared-editor-components-contract.md](./contracts/shared-editor-components-contract.md), [quickstart.md](./quickstart.md)

**Tests**: Included where explicitly required by [spec.md](./spec.md) (`SC-008`) and [plan.md](./plan.md) (`TabPayloadIsolationAndDirtyTest.kt`, `TabsRepositoryRabbitMqTest.kt`, `SharedEditorComponentsUiTest.kt`).

**Organization**: Tasks are grouped by user story in priority order (`US1` P1 → `US2` P1 → `US3` P2 → `US4` P3) so each increment is independently testable.

## Format: `[ID] [P?] [Story] Description`

- **[P]**: Can run in parallel (different files, no dependencies on incomplete sibling tasks)
- **[Story]**: User story mapping (`[US1]`, `[US2]`, `[US3]`, `[US4]`) — omitted in Setup, Foundational, and Polish phases
- All Gradle commands must use `rtk gradlew ...` per `.github/copilot-instructions.md`

---

## Phase 1: Setup (Shared Infrastructure)

**Purpose**: Establish baseline verification, package structure, and shared enum primitives.

- [X] T001 Verify clean baseline compilation and tests via `rtk gradlew :ui-shared:desktopTest :ui-desktop:desktopTest` against `ui-shared/build.gradle.kts` and `ui-desktop/build.gradle.kts`
- [X] T002 [P] Create target subpackage directories `state/tab/`, `components/editor/`, `components/auth/`, `components/body/`, `components/grpc/`, and `components/requestbar/` under `ui-shared/src/commonMain/kotlin/io/github/makeforge/clapi/ui/shared/`
- [X] T003 [P] Add `FolderEditorTab` enum (`VARIABLES`, `HEADERS`, `AUTH`, `PRE_REQUEST`, `TESTS`) and `MessagePayloadFormat` enum (`TEXT`, `JSON`, `XML`, `BINARY`) in `ui-shared/src/commonMain/kotlin/io/github/makeforge/clapi/ui/shared/state/Enums.kt`

---

## Phase 2: Foundational (Blocking Prerequisites)

**Purpose**: Create the sealed `TabPayload` contract, capability interfaces, reusable capability state slices, and all 10 concrete per-type payloads before wiring them into `RequestTabState` and the UI.

**⚠️ CRITICAL**: No user story work can begin until this phase is complete.

- [X] T004 Define `sealed interface TabPayload` (`snapshotTag`, `requestKind`, `dirtySnapshot(lightweight: Boolean = false): String`, `estimatedPayloadBytes(): Int`, `dispose()`) and capability interfaces (`HasUrl`, `HasHeaders`, `HasParams`, `HasVariables`, `HasAuth`, `HasScripts`, `HasResponse`, `HasMessageVariants`) in `ui-shared/src/commonMain/kotlin/io/github/makeforge/clapi/ui/shared/state/tab/TabPayload.kt`
- [X] T005 [P] Implement composable capability state slices (`AuthState` with all 23 Basic/Bearer/API-Key/OAuth2 fields and `dirtySnapshot()`, `ScriptsState`, `HttpBodyState` with `bodyViewModelCache` + `dispose()`, `MessageVariantsState` with `deleteVariant` no-op when `variants.size <= 1` and `renameVariant` trimming/ignoring blank titles, `HttpResponseState` with `MAX_STREAM_CHUNKS = 5_000`, and `RetryConfigState`) in `ui-shared/src/commonMain/kotlin/io/github/makeforge/clapi/ui/shared/state/tab/CapabilityStates.kt`
- [X] T006 [P] Implement `HttpTabPayload` (composing `HttpBodyState`, `AuthState`, `ScriptsState`, `HttpResponseState`, `RetryConfigState`, and owning `syncSystemHeaders()` exclusively for `Content-Type`, `Accept`, and `User-Agent`) in `ui-shared/src/commonMain/kotlin/io/github/makeforge/clapi/ui/shared/state/tab/HttpTabPayload.kt`
- [X] T007 [P] Implement `GrpcTabPayload` (proto paths, git sync flag, `grpcMethod`, `grpcMethodType`, runtime `availableMethods`/`protoLoadError`/`isProtoLoading`, `metadata`, `messageBody` with single cached JSON `EditorViewModel` disposed in `dispose()`, `selectedTab: GrpcEditorTab`, `AuthState`, `ScriptsState`, `HttpResponseState`) in `ui-shared/src/commonMain/kotlin/io/github/makeforge/clapi/ui/shared/state/tab/GrpcTabPayload.kt`
- [X] T008 [P] Implement `GraphQlTabPayload` (default URL `"https://"`, `httpMethod`, `headers`, `params`, `query`, `variables`, `variants` with `effectiveQuery`/`effectiveVariables`, execution settings, `docs`, `selectedTab: GraphQLEditorTab`, `AuthState`, `ScriptsState`, `HttpResponseState`) in `ui-shared/src/commonMain/kotlin/io/github/makeforge/clapi/ui/shared/state/tab/GraphQlTabPayload.kt`
- [X] T009 [P] Implement `WebSocketTabPayload` and `WebSocketRuntimeState` (default URL `"ws://"`, `headers`, `variables`, `timeout`, `keepAliveInterval`, `docs`, `selectedTab: WebSocketEditorTab`, `MessageVariantsState`, `AuthState`, `ScriptsState`, `connectionState`, and bounded `logMessages` capped at `MAX_WEBSOCKET_LOGS = 1_000`) in `ui-shared/src/commonMain/kotlin/io/github/makeforge/clapi/ui/shared/state/tab/WebSocketTabPayload.kt`
- [X] T010 [P] Implement `RabbitMqTabPayload` and `RabbitMqRuntimeState` (`mode`, `setMode(newMode)` transitioning `selectedTab` from `MESSAGE`/`HEADERS` to `AMQP` when switching to `SUBSCRIBE`, `connection`, `exchange`, `queue`, `routingKey`, `replyQueue`, `properties`, `settings`, `headers` with zero default HTTP headers, `docs`, `MessageVariantsState`, `AuthState`, `ScriptsState`, full `dirtySnapshot(lightweight)` covering every RabbitMQ field, and `dispose()` releasing `activeSession`) in `ui-shared/src/commonMain/kotlin/io/github/makeforge/clapi/ui/shared/state/tab/RabbitMqTabPayload.kt`
- [X] T011 [P] Implement `McpTabPayload` (`url`, `urlUndoStack`, `params`, `mcpConfig`, `AuthState`, `HttpResponseState`, `mcpClientFingerprint()` included in `dirtySnapshot()`) in `ui-shared/src/commonMain/kotlin/io/github/makeforge/clapi/ui/shared/state/tab/McpTabPayload.kt`
- [X] T012 [P] Implement `FolderTabPayload` (using `selectedTab: FolderEditorTab = FolderEditorTab.VARIABLES`, `variables`, `headers`, `AuthState`, `ScriptsState`) and `CollectionTabPayload` (`summary`, `version`, `storageType`, `gitRemoteUrl`, `gitBranch`, runtime `storageError`/`isSavingStorage`, `protoFiles`, `importPaths`, `variables`, `headers`, `snapshotProvider`, `selectedTab: CollectionEditorTab`, `AuthState`, `ScriptsState`) in `ui-shared/src/commonMain/kotlin/io/github/makeforge/clapi/ui/shared/state/tab/FolderAndCollectionPayloads.kt`
- [X] T013 [P] Implement `MockServerTabPayload` (`mockServerId`, `protocol`, `yamlDraft`, `revisionSynced`, `saveAction`) and `HistorySnapshotTabPayload` (`executionId`, `detail`, `isLoading`, `error`, `executedAtEpochMs`) in `ui-shared/src/commonMain/kotlin/io/github/makeforge/clapi/ui/shared/state/tab/WorkspaceSpecialPayloads.kt`

**Checkpoint**: All 10 `TabPayload` types and 5 capability slices exist and compile independently.

---

## Phase 3: User Story 1 - Reliable Editing, Unsaved-Change Tracking & Scrolling Across All Request Types (Priority: P1) 🎯 MVP

**Goal**: Fix RabbitMQ dirty tracking and session persistence, eliminate HTTP system header leakage onto RabbitMQ/MCP/non-HTTP tabs, resolve the RabbitMQ Headers & Properties nested-scroll crash hazard, eliminate composition-pass state mutations in `FolderEditor` and `RabbitMqConnectionBar`, and add missing desktop scrollbars across RabbitMQ panes.

**Independent Test**: Run `TabsRepositoryRabbitMqTest` and `SharedEditorComponentsUiTest`; verify every RabbitMQ edit marks dirty and reverts cleanly, RabbitMQ tabs round-trip across `TabsRepository.save()`/`load()`, non-HTTP tabs start with 0 HTTP system headers, RabbitMQ Headers & Props scrolls safely with 15+ custom headers, and all RabbitMQ scrollable panes show desktop scrollbars.

### Tests for User Story 1

- [X] T014 [P] [US1] Write unit tests covering RabbitMQ dirty tracking across every AMQP field (and revert-to-clean + `> 100_000` bytes lightweight snapshot), zero default HTTP headers on RabbitMQ/MCP/non-HTTP tabs, and `TabsRepository` round-trip persistence for RabbitMQ and legacy `snapshotFormat = 2` JSON snapshots in `ui-shared/src/commonTest/kotlin/io/github/makeforge/clapi/ui/shared/persistence/TabsRepositoryRabbitMqTest.kt`
- [X] T015 [P] [US1] Write Compose Desktop UI tests verifying `RabbitMqHeadersPropsTab` renders and scrolls without nested-scroll crash with 15+ custom headers and desktop scrollbars are present across RabbitMQ panes in `ui-desktop/src/desktopTest/kotlin/io/github/makeforge/clapi/ui/desktop/components/SharedEditorComponentsUiTest.kt`

### Implementation for User Story 1

- [X] T016 [US1] Refactor `RequestTabState` into a thin universal shell holding `var payload: TabPayload`, delegating `currentSnapshotForDirtyTracking()` (`"$name#${payload.snapshotTag}#${payload.dirtySnapshot(lightweight)}"` with `lightweight = payload.estimatedPayloadBytes() > 100_000`), `reanchorSavedSnapshotAfterRename()`, `dispose()`, and companion typed factories (`http`, `grpc`, `graphQl`, `webSocket`, `rabbitMq`, `mcp`, `folder`, `collection`, `mockServer`, `historySnapshot`) in `ui-shared/src/commonMain/kotlin/io/github/makeforge/clapi/ui/shared/state/RequestTabState.kt`
- [X] T017 [US1] Refactor `TabsRepository.buildSnapshot()` and `TabsRepository.load()` to switch exhaustively on `tab.payload`, preserving all existing `snapshotFormat = 2` JSON keys while adding `"rabbitMq"` and `"authOAuth2"` persistence in `ui-shared/src/commonMain/kotlin/io/github/makeforge/clapi/ui/shared/persistence/TabsRepository.kt`
- [X] T018 [US1] Fix nested unbounded vertical scroll hazard in `RabbitMqHeadersPropsTab` by replacing the outer `verticalScroll` wrapping `KeyValueEditor` with a `VerticalSplitPane` (top scrollable AMQP Basic Properties with `PlatformColumnVerticalScrollbar`, bottom `KeyValueEditor`) in `ui-shared/src/commonMain/kotlin/io/github/makeforge/clapi/ui/shared/components/rabbitmq/RabbitMqHeadersPropsTab.kt`
- [X] T019 [P] [US1] Fix composition-pass backwards write in `RabbitMqConnectionBar` by synchronizing `urlText` from `tab.rabbitMqConnection` inside `LaunchedEffect(displayUrl)` instead of mutating `urlText` during composition in `ui-shared/src/commonMain/kotlin/io/github/makeforge/clapi/ui/shared/components/rabbitmq/RabbitMqConnectionBar.kt`
- [X] T020 [P] [US1] Fix composition-pass backwards write in `FolderEditor` by binding directly to `FolderTabPayload.selectedTab: FolderEditorTab` and remove the redundant `tab.recomputeDirty()` call in `ui-shared/src/commonMain/kotlin/io/github/makeforge/clapi/ui/shared/components/FolderEditor.kt`
- [X] T021 [P] [US1] Add visible desktop scrollbars (`PlatformColumnVerticalScrollbar` / `PlatformLazyVerticalScrollbar` with `padding(end = 12.dp)`) to `RabbitMqAmqpTab.kt`, `RabbitMqRpcReplyPane.kt`, `RabbitMqTimelinePane.kt`, and `RabbitMqSettingsTab` inside `ui-shared/src/commonMain/kotlin/io/github/makeforge/clapi/ui/shared/components/rabbitmq/` and `ui-shared/src/commonMain/kotlin/io/github/makeforge/clapi/ui/shared/components/RabbitMqRequestEditor.kt`
- [X] T022 [US1] Add `modifier: Modifier = Modifier` as first optional parameter applied to root `Column` in `ui-shared/src/commonMain/kotlin/io/github/makeforge/clapi/ui/shared/components/KeyValueEditor.kt`

**Checkpoint**: User Story 1 fixes are complete and independently verifiable (after migrating callers in US2 so the project compiles cleanly, or alongside transitional accessors).

---

## Phase 4: User Story 2 - Isolated, Type-Specific Tab State Architecture (Priority: P1)

**Goal**: Complete full migration of workspace state, persistence mapping, request executors, editors, and test suites onto typed `TabPayload` subtypes and reusable capability slices—removing all legacy flat protocol properties from `RequestTabState`.

**Independent Test**: Run `TabPayloadIsolationAndDirtyTest`, `:ui-shared:desktopTest`, `:ui-desktop:desktopTest`, and `:qa-tests:jvmTest`; confirm zero flat protocol properties remain on `RequestTabState`, RabbitMQ operates strictly on `MessageVariantsState` (zero `webSocket*` coupling), and every `when (tab.payload)` switch is compiler-exhaustive.

### Tests for User Story 2

- [X] T023 [P] [US2] Write unit tests verifying per-type `TabPayload` allocation isolation across all 10 tab types, `AuthState`/`HttpBodyState`/`MessageVariantsState` capability slice behavior (including variant delete/clamp/rename rules and `dispose()` cleanup), and RabbitMQ independence from WebSocket state in `ui-shared/src/commonTest/kotlin/io/github/makeforge/clapi/ui/shared/state/TabPayloadIsolationAndDirtyTest.kt`

### Implementation for User Story 2

- [X] T024 [US2] Migrate `AppState` and `AppStateExamples` to construct tabs via typed `RequestTabState` factories, read shared capabilities via `HasAuth`/`HasHeaders`/`HasParams`/`HasVariables`/`HasUrl`/`HasResponse`, and delegate tab cleanup to `tab.dispose()` in `ui-shared/src/commonMain/kotlin/io/github/makeforge/clapi/ui/shared/state/AppState.kt` and `ui-shared/src/commonMain/kotlin/io/github/makeforge/clapi/ui/shared/state/AppStateExamples.kt`
- [X] T025 [US2] Migrate OpenCollection mapping to construct and serialize typed `TabPayload` subtypes and `MessageVariantsState` (decoupling RabbitMQ from WebSocket variant fields) in `ui-shared/src/commonMain/kotlin/io/github/makeforge/clapi/ui/shared/persistence/OpenCollectionModelMapping.kt`
- [X] T026 [US2] Migrate all request executors and helpers (`RequestExecutor.kt`, `RequestExecutionPipeline.kt`, `RequestPayloadBuilder.kt`, `RequestSaver.kt`, `RequestVariableResolution.kt`, `RequestCommandExporter.kt`, `HistoryCaptureHelper.kt`, `GrpcRequestExecutor.kt`, `GraphQlRequestExecutor.kt`, `WebSocketRequestExecutor.kt`, `RabbitMqExecutor.kt`) to switch exhaustively on `tab.payload` and capability slices in `ui-shared/src/commonMain/kotlin/io/github/makeforge/clapi/ui/shared/components/executor/`
- [X] T027 [P] [US2] Migrate `AuthEditor.kt` to accept `auth: AuthState` (plus inheritance context) and `BodyEditor.kt` to accept `body: HttpBodyState` + `onBodyTypeChanged` instead of reading flat protocol fields on `RequestTabState` in `ui-shared/src/commonMain/kotlin/io/github/makeforge/clapi/ui/shared/components/AuthEditor.kt` and `ui-shared/src/commonMain/kotlin/io/github/makeforge/clapi/ui/shared/components/BodyEditor.kt`
- [X] T028 [P] [US2] Migrate `ResponseViewer.kt`, `RequestTabsBar.kt`, `VariableHighlight.kt`, `variable/VariableEditorPopup.kt`, `sidebar/`, `history/HistorySnapshotView.kt`, `mockserver/MockServerEditor.kt`, and `collectioneditor/` to read typed `TabPayload`s and capability interfaces in `ui-shared/src/commonMain/kotlin/io/github/makeforge/clapi/ui/shared/components/`
- [X] T029 [P] [US2] Migrate embedded MCP workspace backend to typed `TabPayload`s in `ui-shared/src/commonMain/kotlin/io/github/makeforge/clapi/ui/shared/mcp/server/AppStateWorkspaceBackend.kt`
- [X] T030 [US2] Migrate all existing tests and previews in `ui-shared/src/commonTest/`, `ui-desktop/src/desktopTest/`, and `qa-tests/src/jvmTest/` to typed `RequestTabState` factories/payloads, remove any temporary flat compatibility fields from `RequestTabState.kt`, and verify `rtk gradlew :ui-shared:desktopTest :ui-desktop:desktopTest :qa-tests:jvmTest` passes

**Checkpoint**: User Stories 1 & 2 complete. Every tab allocates only its own payload and capability slices; all dirty tracking, persistence, and execution paths are compiler-exhaustive.

---

## Phase 5: User Story 3 - Unified, Reusable Editor Controls Across All Request Types (Priority: P2)

**Goal**: Build the 8 shared desktop editor building blocks in `components/editor/` and migrate HTTP, Folder, Collection, gRPC, GraphQL, WebSocket, RabbitMQ, and MCP editors plus `MainScreen` to reuse them—eliminating all 7 duplicated sub-tab bars, duplicated address/action bars, duplicated script/docs/variant panes, and split tab dispatch.

**Independent Test**: Open every editor type in `ui-desktop` UI tests and `runDev`; verify unified `36.dp` scrollable sub-tab bar with hover and horizontal scrollbar, resolved-URL preview popup across HTTP/gRPC/GraphQL/WebSocket/RabbitMQ, unified draggable `RenameVariantDialog` with Escape/Save hotkeys, consistent `DualScriptEditorPane` with variable autocomplete, unified `RequestDocsPane`, and single exhaustive `WorkspaceTabContent` dispatch.

### Shared Building Blocks (`components/editor/`)

- [X] T031 [P] [US3] Implement generic `EditorSubTabBar<T>` (`EditorSubTabItem<T>`, `36.dp` height, horizontal scroll + mouse-wheel scroll + `PlatformHorizontalScrollbar`, `LaunchedEffect(selectedTab)` auto-scroll, hover highlight, `handPointerHover()`, optional icon & badgeCount, 2dp active indicator, 1dp bottom border) in `ui-shared/src/commonMain/kotlin/io/github/makeforge/clapi/ui/shared/components/editor/EditorSubTabBar.kt`
- [X] T032 [P] [US3] Implement `RequestUrlField` (variable-aware `VariableAwareTextField` container + on-demand Resolved URL Preview eye button & `Popup` with copy/close, `modifier: Modifier = Modifier`) in `ui-shared/src/commonMain/kotlin/io/github/makeforge/clapi/ui/shared/components/editor/RequestUrlField.kt`
- [X] T033 [P] [US3] Implement `SendStopButton`, `SaveButton` (with `modifier: Modifier = Modifier`), `ConnectionActionButton`, and `ConnectionStatusPill` (`ConnectionPillStatus`) in `ui-shared/src/commonMain/kotlin/io/github/makeforge/clapi/ui/shared/components/editor/EditorActionControls.kt`
- [X] T034 [P] [US3] Implement `DualScriptEditorPane` (dual Pre-request/Post-request switcher and single-phase mode, consistently passing `showCursorPosition` and `availableVariables = getAvailableVariables(state, tab)`) in `ui-shared/src/commonMain/kotlin/io/github/makeforge/clapi/ui/shared/components/editor/DualScriptEditorPane.kt`
- [X] T035 [P] [US3] Implement `MessageVariantStrip` (`VariantChipItem`, horizontal scroll, hover/pointer cursors, caller `testTagPrefix`) and relocate draggable `RenameVariantDialog` (Escape to cancel, Save hotkey to confirm) into `ui-shared/src/commonMain/kotlin/io/github/makeforge/clapi/ui/shared/components/editor/MessageVariantStrip.kt`
- [X] T036 [P] [US3] Implement protocol-agnostic `PayloadMessagePane` accepting `MessageVariantsState`, `testTagPrefix`, and optional send button config (replacing `WebSocketMessagePane`) in `ui-shared/src/commonMain/kotlin/io/github/makeforge/clapi/ui/shared/components/editor/PayloadMessagePane.kt`
- [X] T037 [P] [US3] Implement unified `RequestDocsPane` (`CodeEditor`-backed Markdown docs editor with `modifier: Modifier = Modifier` and `testTagPrefix`) in `ui-shared/src/commonMain/kotlin/io/github/makeforge/clapi/ui/shared/components/editor/RequestDocsPane.kt`
- [X] T038 [P] [US3] Implement shared `CompactCodeField`, `LabeledCodeField`, `LabeledCheckbox`, and `CompactDropdownField` (with `modifier: Modifier = Modifier` and `handPointerHover()`) in `ui-shared/src/commonMain/kotlin/io/github/makeforge/clapi/ui/shared/components/editor/EditorFormControls.kt`

### Unified Workspace Dispatch & Editor Adoption

- [X] T039 [US3] Implement `WorkspaceTabContent` (single exhaustive `when (val p = tab.payload)` across all 10 tab types) and `WorkspaceSplitLayout` (responsive `HorizontalSplitPane`/`VerticalSplitPane` + `CollapsedResponseStrip`) in `ui-shared/src/commonMain/kotlin/io/github/makeforge/clapi/ui/shared/components/editor/WorkspaceTabContent.kt`, and update `ui-shared/src/commonMain/kotlin/io/github/makeforge/clapi/ui/shared/MainScreen.kt` to delegate active tab rendering to `WorkspaceTabContent`
- [X] T040 [P] [US3] Refactor `RequestEditor.kt` (removing dead `RequestKind.WEBSOCKET` branch, delegating sub-tabs to `EditorSubTabBar`, removing duplicate `EditorTabBar`) and `FolderEditor.kt` (using `EditorSubTabBar`) in `ui-shared/src/commonMain/kotlin/io/github/makeforge/clapi/ui/shared/components/RequestEditor.kt` and `ui-shared/src/commonMain/kotlin/io/github/makeforge/clapi/ui/shared/components/FolderEditor.kt`
- [X] T041 [P] [US3] Refactor `CollectionEditor.kt` to use `EditorSubTabBar` and observe `CollectionTabPayload.selectedTab` directly (removing shadowed `remember` state and redundant `recomputeDirty()`) in `ui-shared/src/commonMain/kotlin/io/github/makeforge/clapi/ui/shared/components/CollectionEditor.kt`
- [X] T042 [P] [US3] Refactor `GrpcRequestEditor.kt` to reuse `EditorSubTabBar`, `RequestUrlField`, `SendStopButton`, `SaveButton`, and `DualScriptEditorPane` (removing duplicated `GrpcSendButton`, `GrpcSaveButton`, `GrpcEditorTabBar`, and `GrpcScriptsTabContent`) in `ui-shared/src/commonMain/kotlin/io/github/makeforge/clapi/ui/shared/components/GrpcRequestEditor.kt`
- [X] T043 [P] [US3] Refactor `GraphQLRequestEditor.kt` and `graphql/GraphQLAddressBar.kt` to reuse `EditorSubTabBar`, `RequestUrlField`, `SendStopButton`, `SaveButton`, `MessageVariantStrip`, `RenameVariantDialog`, `DualScriptEditorPane`, `RequestDocsPane`, and `LabeledCodeField` (removing inline non-draggable rename dialog and duplicated controls) in `ui-shared/src/commonMain/kotlin/io/github/makeforge/clapi/ui/shared/components/GraphQLRequestEditor.kt` and `ui-shared/src/commonMain/kotlin/io/github/makeforge/clapi/ui/shared/components/graphql/GraphQLAddressBar.kt`
- [X] T044 [P] [US3] Refactor `WebSocketRequestEditor.kt` and `components/websocket/WebSocketAddressBar.kt` to reuse `EditorSubTabBar`, `RequestUrlField`, `ConnectionStatusPill`, `ConnectionActionButton`, `SaveButton`, `PayloadMessagePane(testTagPrefix = "websocket")`, `DualScriptEditorPane`, `RequestDocsPane`, `LabeledCodeField`, and `WorkspaceSplitLayout`, removing obsolete `ui-shared/src/commonMain/kotlin/io/github/makeforge/clapi/ui/shared/components/websocket/WebSocketMessagePane.kt`
- [X] T045 [P] [US3] Refactor `RabbitMqRequestEditor.kt` and `components/rabbitmq/` (`RabbitMqConnectionBar.kt`, `RabbitMqAmqpTab.kt`, `RabbitMqHeadersPropsTab.kt`) to reuse `EditorSubTabBar`, `RequestUrlField`, `ConnectionStatusPill`, `ConnectionActionButton`, `SaveButton`, `PayloadMessagePane(testTagPrefix = "rabbitmq")`, `DualScriptEditorPane`, `RequestDocsPane`, `EditorFormControls`, and `WorkspaceSplitLayout` in `ui-shared/src/commonMain/kotlin/io/github/makeforge/clapi/ui/shared/components/RabbitMqRequestEditor.kt` and `ui-shared/src/commonMain/kotlin/io/github/makeforge/clapi/ui/shared/components/rabbitmq/`
- [X] T046 [P] [US3] Add `modifier: Modifier = Modifier` to `McpPanel` and replace `McpSectionTabBar` with `EditorSubTabBar` in `ui-shared/src/commonMain/kotlin/io/github/makeforge/clapi/ui/shared/components/mcp/McpPanel.kt` and `ui-shared/src/commonMain/kotlin/io/github/makeforge/clapi/ui/shared/components/mcp/McpCommonComponents.kt`

**Checkpoint**: User Story 3 complete. All 7 sub-tab bars, 5 address bars, 4 script panes, 3 docs panes, and 2 variant dialogs are consolidated into `components/editor/`.

---

## Phase 6: User Story 4 - Focused Editor Modules & Desktop Ergonomics Compliance (Priority: P3)

**Goal**: Decompose all 5 oversized single-file editors into focused feature subpackages, separate request-resolution/export logic from UI files, eliminate timeline list-copying overhead, complete `handPointerHover()` and `modifier` hygiene, and localize all user-facing strings across all 4 locales.

**Independent Test**: Verify all 5 previously monolithic editors are split into focused subpackage files, 0 network-resolution functions remain in UI editor files, `I18nCompletenessTest` passes across `en`/`de`/`es`/`fr`, timeline filtering uses `derivedStateOf`, and `SharedEditorComponentsUiTest` passes all shared-component UI assertions.

### Module Splits & Logic Separation

- [X] T047 [P] [US4] Split `GrpcRequestEditor.kt` into `components/grpc/GrpcRequestEditor.kt`, `GrpcRequestBar.kt`, and `GrpcMessageEditor.kt`, and move `resolveGrpcCallRequest` and `resolveGrpcIncludePaths` to `ui-shared/src/commonMain/kotlin/io/github/makeforge/clapi/ui/shared/components/executor/GrpcRequestExecutor.kt`
- [X] T048 [P] [US4] Split `GraphQLRequestEditor.kt` into `components/graphql/GraphQLRequestEditor.kt`, `GraphQLBodyPane.kt`, and `GraphQLSettingsPane.kt` in `ui-shared/src/commonMain/kotlin/io/github/makeforge/clapi/ui/shared/components/graphql/`
- [X] T049 [P] [US4] Split `AuthEditor.kt` into `components/auth/AuthEditor.kt`, `OAuth2EditorSection.kt`, `AuthInheritPanel.kt`, and `AuthFormFields.kt` in `ui-shared/src/commonMain/kotlin/io/github/makeforge/clapi/ui/shared/components/auth/`
- [X] T050 [P] [US4] Split `BodyEditor.kt` into `components/body/BodyEditor.kt`, `RawBodyEditor.kt`, `FormDataBodyEditor.kt`, and `BinaryBodyEditor.kt` in `ui-shared/src/commonMain/kotlin/io/github/makeforge/clapi/ui/shared/components/body/`
- [X] T051 [P] [US4] Split `RequestBar.kt` into `components/requestbar/RequestBar.kt`, `RetryConfigDialog.kt`, and `CopyFormatButton.kt`, extract URL query sync helpers (`syncParamsFromUrl`, `syncUrlFromParams`, `splitRequestUrl`, `joinRequestUrl`, `parseQueryPairs`, `encodeOrderedQuery`) into `ui-shared/src/commonMain/kotlin/io/github/makeforge/clapi/ui/shared/state/UrlQuerySync.kt`, and move `buildCopyFormats` into `ui-shared/src/commonMain/kotlin/io/github/makeforge/clapi/ui/shared/components/executor/RequestCommandExporter.kt`
- [X] T052 [P] [US4] Extract `RabbitMqSettingsTab.kt` into `components/rabbitmq/` and `WebSocketSettingsPane.kt` into `components/websocket/`, and move `RabbitMqRequestEditor.kt` and `WebSocketRequestEditor.kt` into their feature subpackages (`components/rabbitmq/` and `components/websocket/`) updating `WorkspaceTabContent.kt`

### Performance, Ergonomics, Localization & UI Verification

- [X] T053 [P] [US4] Replace `remember(messages.toList(), filter)` with `derivedStateOf` reactive filtering in `ui-shared/src/commonMain/kotlin/io/github/makeforge/clapi/ui/shared/components/websocket/WebSocketTimelinePane.kt` and `ui-shared/src/commonMain/kotlin/io/github/makeforge/clapi/ui/shared/components/rabbitmq/RabbitMqTimelinePane.kt`
- [X] T054 [P] [US4] Audit and ensure `modifier: Modifier = Modifier` first-optional-param hygiene, `handPointerHover()`, and hover states on all interactive controls across `components/editor/`, `components/grpc/`, `components/graphql/`, `components/websocket/`, `components/rabbitmq/`, `components/auth/`, `components/body/`, `components/requestbar/`, `FolderEditor.kt`, and `CollectionEditor.kt`
- [X] T055 [US4] Replace hardcoded user-facing strings in all refactored editors with `Strings` lookups and add matching keys across `ui-shared/src/commonMain/resources/i18n/en.json`, `de.json`, `es.json`, and `fr.json` (verified by `I18nCompletenessTest`)
- [X] T056 [US4] Expand `ui-desktop/src/desktopTest/kotlin/io/github/makeforge/clapi/ui/desktop/components/SharedEditorComponentsUiTest.kt` to verify `EditorSubTabBar` overflow/scrolling, `RequestUrlField` resolved-URL preview across protocols, `RenameVariantDialog` Escape/Save hotkeys, and RabbitMQ `"rabbitmq-*"` message editor tags

**Checkpoint**: All 4 user stories are complete, modular, ergonomic, localized, and verified.

---

## Phase 7: Polish & Cross-Cutting Concerns

**Purpose**: Architecture documentation update, full verification & screenshot regression checks, and release changelog compliance.

- [X] T057 [P] Update the `RequestTabState` bullet under `## State Management` in `docs/settings/architecture.md` to reflect `TabPayload` and reusable capability slices (per `plan.md` Documentation Impact)
- [X] T058 Run full automated test and Roborazzi screenshot verification suites via `rtk gradlew :core-storage:allTests :ui-shared:desktopTest :ui-desktop:desktopTest :qa-tests:jvmTest :ui-desktop:verifyRoborazziDesktop` (recording updated golden baselines only for intentional scrollbar/tab-bar visual improvements in `ui-desktop/src/desktopTest/snapshots/`)
- [ ] T059 Execute end-to-end manual verification scenarios from `specs/038-request-editor-modularization/quickstart.md` via `rtk gradlew :ui-desktop:runDev` across all 10 tab types
- [X] T060 Update `CHANGELOG.md` (and `gradle.properties` `appVersion` if the topmost section is already released/tagged `v*`) with concise entries under `### New Features` / `### Fixes` per the Changelog & Versioning Policy in `AGENTS.md`

---

## Dependencies & Execution Order

### Phase Dependencies

- **Phase 1 (Setup)**: No dependencies — starts immediately.
- **Phase 2 (Foundational)**: Depends on Phase 1 (`T002`, `T003`) — BLOCKS all user stories.
- **Phase 3 (US1 — P1 MVP)** & **Phase 4 (US2 — P1)**: Depend on Phase 2; `T016`/`T017` (US1) establish the `RequestTabState` shell and `TabsRepository`, and US2 (`T024`–`T030`) completes caller migration so the entire codebase compiles without legacy flat properties.
- **Phase 5 (US3 — P2)**: Depends on US1 & US2 completion (`T030`) so shared components bind directly to clean capability slices (`AuthState`, `ScriptsState`, `MessageVariantsState`, typed `TabPayload`).
- **Phase 6 (US4 — P3)**: Depends on US3 (`T039`–`T046`) so file splits happen cleanly after duplicate code has already been extracted into `components/editor/`.
- **Phase 7 (Polish)**: Depends on all desired user stories being complete.

### Parallel Opportunities

- **Phase 2**: `T005` through `T013` (all 9 capability/payload files) can run in parallel once `T004` defines `TabPayload` and the capability interfaces.
- **Phase 3 (US1)**: `T014`, `T015` (tests) and `T019`, `T020`, `T021` (independent UI bug/scrollbar fixes) can run in parallel.
- **Phase 4 (US2)**: `T023`, `T027`, `T028`, `T029` operate on distinct files and can run in parallel once `T024` updates `AppState`.
- **Phase 5 (US3)**: All 8 shared building blocks (`T031`–`T038`) can be built in parallel, and then all 7 protocol editor adoption tasks (`T040`–`T046`) can run in parallel after `T039`.
- **Phase 6 (US4)**: All 6 file-split tasks (`T047`–`T052`) plus `T053` and `T054` target separate packages and can run in parallel.

### Parallel Example: User Story 3 (Shared Building Blocks)

```bash
# Build all 8 shared components in parallel (distinct files in components/editor/):
T031 EditorSubTabBar.kt
T032 RequestUrlField.kt
T033 EditorActionControls.kt
T034 DualScriptEditorPane.kt
T035 MessageVariantStrip.kt
T036 PayloadMessagePane.kt
T037 RequestDocsPane.kt
T038 EditorFormControls.kt

# After T039 (WorkspaceTabContent), migrate all protocol editors in parallel:
T040 RequestEditor.kt & FolderEditor.kt
T041 CollectionEditor.kt
T042 GrpcRequestEditor.kt
T043 GraphQLRequestEditor.kt & GraphQLAddressBar.kt
T044 WebSocketRequestEditor.kt & websocket/*
T045 RabbitMqRequestEditor.kt & rabbitmq/*
T046 McpPanel.kt & McpCommonComponents.kt
```

---

## Implementation Strategy

### MVP First (Phase 1 → Phase 2 → Phase 3 + Phase 4)
1. Complete Setup (`T001`–`T003`) and Foundational `state/tab/` payloads (`T004`–`T013`).
2. Complete **US1 + US2** (`T014`–`T030`): fixes all high-severity bugs (RabbitMQ dirty tracking, persistence, HTTP header leakage, nested-scroll crash, backwards writes, missing scrollbars) and replaces the god `RequestTabState` with isolated `TabPayload`s + capability slices.
3. **STOP & VALIDATE**: Run `:ui-shared:desktopTest`, `:ui-desktop:desktopTest`, and `:qa-tests:jvmTest`.

### Incremental Delivery
1. **Increment 1 (US1 + US2)**: State isolation + correctness fixes → compile & test green.
2. **Increment 2 (US3)**: Shared `components/editor/` building blocks + unified `WorkspaceTabContent` dispatch → compile & test green.
3. **Increment 3 (US4 + Polish)**: Split oversized editor files, optimize timeline `derivedStateOf`, finish hover/i18n polish, update `docs/settings/architecture.md`, run Roborazzi & `quickstart.md`, update `CHANGELOG.md`.

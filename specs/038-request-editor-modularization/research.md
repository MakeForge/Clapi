# Research & Architectural Decisions: Request Tab State & Editor Modularization

**Feature**: `038-request-editor-modularization`  
**Date**: 2026-12-06

## 1. Per-Tab State Decomposition Pattern

- **Decision**: Refactor `RequestTabState` into a **thin universal shell** holding tab chrome/lifecycle metadata (`id`, `name`, `requestRef`, `collectionId`, `collectionName`, `folderPath`, `isDirty`, `persistenceRevision`, `lastSavedTimestamp`, `savedSnapshot`, `currentJob`) plus a single `var payload: TabPayload` (`sealed interface TabPayload` with 10 concrete per-type implementations) composed from 5 reusable capability state slices (`AuthState`, `ScriptsState`, `HttpBodyState`, `MessageVariantsState`, `HttpResponseState`). Expose capability marker interfaces (`HasUrl`, `HasHeaders`, `HasParams`, `HasVariables`, `HasAuth`, `HasScripts`, `HasResponse`, `HasMessageVariants`) on the payload subtypes that support them.
- **Rationale**:
  - `RequestTabState` is referenced ~215 times across `ui-shared`, `ui-desktop`, and `qa-tests` (272 constructor call sites), and `AppState.openTabs` is a single `SnapshotStateList<RequestTabState>`. Keeping `RequestTabState` as the uniform list item shell preserves `AppState` tab management (reordering, closing, active index, sidebar sync, undoable rename) while completely eliminating flat protocol fields and wasted per-tab allocations.
  - A `sealed interface TabPayload` gives **compiler-enforced exhaustiveness** in `when (val p = tab.payload)` across `MainScreen`/`WorkspaceTabContent`, `TabsRepository`, `RequestExecutor`, `OpenCollectionModelMapping`, `dirtySnapshot()`, and `dispose()`. Adding a future protocol becomes a compile-time checklist instead of a source of silent omissions (like the current RabbitMQ dirty-tracking and `TabsRepository` bugs).
  - Capability slices (`AuthState`, `HttpBodyState`, `MessageVariantsState`, `ScriptsState`, `HttpResponseState`) allow shared editors (`AuthEditor`, `BodyEditor`, `PayloadMessagePane`, `DualScriptEditorPane`, `ResponseViewer`) to take narrow, cohesive state holders instead of the god `RequestTabState`.
- **Alternatives considered**:
  - *Sealed hierarchy replacing `RequestTabState` directly (`sealed class WorkspaceTab`)*: Clean conceptually, but forces rewriting every generic tab-bar/sidebar/tab-index API in `AppState` and breaks the ~272 constructor call sites simultaneously without offering additional safety over `RequestTabState(payload: TabPayload)`.
  - *Keep flat fields and just add RabbitMQ to `currentSnapshot()`*: Fixes the immediate RabbitMQ bug, but leaves ~100+ mostly-unused fields on every tab, preserves cross-protocol field hijacking (RabbitMQ on `webSocket*`), and guarantees the next protocol will repeat the exact same omissions.

## 2. Reusable Capability Slices & Cross-Protocol Ownership

- **Decision**: Extract 5 focused, Compose-observable state classes in `ui-shared/src/commonMain/kotlin/io/github/makeforge/clapi/ui/shared/state/tab/`:
  1. `AuthState` — replaces the 23 flat `auth*` and `authOAuth2*` properties; owns `dirtySnapshot()`.
  2. `ScriptsState` — `preRequestScript`, `testScript`, `scriptInjectedVarKeys`; owns `dirtySnapshot()`.
  3. `HttpBodyState` — `bodyType`, `lastRawSubtype`, `bodyContents`, `formRows`, `urlencodedRows`, and per-tab `bodyViewModelCache` (`getOrCreateBodyViewModel`, `dispose()`).
  4. `MessageVariantsState` — protocol-agnostic `variants: SnapshotStateList<MessageVariantItem>`, `activeVariantIndex`, `outgoingPayload`, `messageFormat`, `effectiveMessage`, `effectiveFormat`. Used by both `WebSocketTabPayload` and `RabbitMqTabPayload` (replacing RabbitMQ's reuse of `webSocket*` fields).
  5. `HttpResponseState` — `response`, `responseTab`, `isLoading`, `lastError`, `streamChunks`, `liveStreamText`, `testResults`, `appendStreamChunk()`. Used by `HttpTabPayload`, `GrpcTabPayload`, `GraphQlTabPayload`, and `McpTabPayload` (response panel display).
- **Rationale**: Each capability is independently unit-testable, reused by composition without inheritance bloat, and cleanly decoupled from unrelated protocols. `McpSessionState` already models MCP's live session externally in `AppState`; `RabbitMqRuntimeState` (connection status, error, delivered messages, timeline filter, last publish/RPC results, active subscription session) and `WebSocketRuntimeState` (connection state, log messages) live as focused runtime sub-objects inside their respective payloads and are excluded from `dirtySnapshot()`.
- **Alternatives considered**:
  - *Keep `webSocketMessageVariants` shared by name*: Confusing, violates domain boundaries, and leaks `"websocket-*"` test tags into RabbitMQ UI.

## 3. Dirty Tracking & Large-Payload (> 100 KB) Snapshot Strategy

- **Decision**: Replace the monolithic 100-line `RequestTabState.currentSnapshot()` and lossy `LARGE` fallback with polymorphic `TabPayload.dirtySnapshot(lightweightLargeMode: Boolean): String` plus `TabPayload.estimatedPayloadBytes(): Int`.
  - `RequestTabState.currentSnapshotForDirtyTracking()` constructs `"${name}#${payload.snapshotTag}#${payload.dirtySnapshot(lightweight)}"` where `lightweight = payload.estimatedPayloadBytes() > 100_000`.
  - In `lightweight` mode, each payload replaces only large text/binary blobs (e.g., `bodyContents`, `effectiveGraphQlQuery`, `grpcMessageBody`, `messageVariants` payload strings) with length+hash fingerprints while **still including all protocol metadata fields** (AMQP exchange/queue/routing key, gRPC proto/method, GraphQL settings, auth type, headers count).
  - `reanchorSavedSnapshotAfterRename(oldName)` continues to work identically because the leading `name#` prefix format is preserved across all payloads (including `CollectionTabPayload`).
- **Rationale**: Eliminates O(all-protocols) string serialization on every keystroke, fixes the RabbitMQ dirty-tracking bug permanently, and fixes the existing `LARGE` fallback bug where non-HTTP edits were ignored on large tabs.
- **Alternatives considered**:
  - *Only bump `persistenceRevision` and set `isDirty = true` unconditionally*: Breaks revert-to-saved-state detection (undoing an edit should clear the dirty dot, which existing unit tests verify).

## 4. Backward-Compatible Persistence (`TabsRepository`)

- **Decision**: Preserve all existing `snapshotFormat = 2` JSON keys in `TabsRepository.buildSnapshot()` and `TabsRepository.load()` while dispatching serialization/deserialization exhaustively on `tab.payload` (`when (val p = tab.payload)`):
  - Existing HTTP, gRPC, GraphQL, WebSocket, MCP, Folder, Collection, and Mock Server JSON keys remain 100% unchanged so existing user `clapi.tabs` data loads without migration errors.
  - Add a `"rabbitMq"` nested JSON object for `RabbitMqTabPayload` (mode, connection, exchange, queue, routingKey, replyQueue, properties, settings, docs, message variants) and persist OAuth2 auth configuration fields inside `"authOAuth2"` (excluding transient tokens/errors unless desired, matching OpenCollection mapping).
  - `TabsRepository.load()` constructs the exact `TabPayload` subtype from `(savedMockServerId, savedKind)` so restored tabs immediately have isolated state.
- **Rationale**: Zero breaking changes for existing users upgrading Clapi, while fixing RabbitMQ tab restoration across restarts.
- **Alternatives considered**:
  - *Bump to a brand-new incompatible JSON schema v3*: Unnecessary risk and requires maintaining a separate legacy migration parser.

## 5. Unified Shared Editor Components (`components/editor/`)

- **Decision**: Create `ui-shared/src/commonMain/kotlin/io/github/makeforge/clapi/ui/shared/components/editor/` containing 8 reusable, stateless-first desktop building blocks (all following `create-compose-ui-kmp-desktop` standards: `modifier: Modifier = Modifier` first optional param, desktop scrollbars, `handPointerHover()`, hover states, `Strings` localization, caller-configurable `testTag`s):
  1. `EditorSubTabBar<T>` — Replaces all 7 sub-tab bars (HTTP/Folder, Collection, gRPC, GraphQL, WebSocket, RabbitMQ, MCP). Uses `horizontalScroll` + mouse-wheel scroll + `PlatformHorizontalScrollbar` + `LaunchedEffect(selectedTab)` auto-scroll-into-view + hover highlight + `handPointerHover()` + optional icon & count badge + bottom 1dp divider. Standardized height (`36.dp`).
  2. `RequestUrlField` — Shared `VariableAwareTextField` container + integrated Resolved URL Preview eye-icon & `Popup` (extracted from `RequestBar.kt`), reusable in HTTP, gRPC, GraphQL, WebSocket, and RabbitMQ bars.
  3. `PrimaryActionButton` / `SendStopButton` / `SaveActionButton` / `ConnectionStatusPill` — Replaces duplicated `GrpcSendButton`, `GrpcSaveButton`, GraphQL inline Send/Stop, WebSocket/RabbitMQ status pills and Connect/Publish/Subscribe buttons.
  4. `DualScriptEditorPane` — Replaces duplicated `GrpcScriptsTabContent`, `GraphQLScriptsPane`, and RabbitMQ's stacked scripts split; supports both dual-phase (Pre-request / Post-request) and single-phase (WebSocket Handshake / RabbitMQ On-Message) modes, consistently wiring `availableVariables` and `showCursorPosition`.
  5. `MessageVariantStrip` + `RenameVariantDialog` + `PayloadMessagePane` — Replaces `WebSocketMessagePane`'s inline strip, RabbitMQ's direct import of `WebSocketMessagePane`, and GraphQL's duplicated variant strip + inferior non-draggable inline `Dialog`. Accepts `testTagPrefix` so WebSocket uses `"websocket-*"`, RabbitMQ uses `"rabbitmq-*"`, and GraphQL uses `"graphql-*"`.
  6. `RequestDocsPane` — Replaces `WebSocketDocsPane`, `GraphQLDocsPane`, and `RabbitMqDocsTab`'s bare `BasicTextField` with a single `CodeEditor`-backed Markdown editor.
  7. `EditorFormControls` (`LabeledCodeField`, `CompactCodeField`, `LabeledCheckbox`, `CompactDropdownField`) — Replaces duplicated form fields across RabbitMQ, GraphQL settings, and WebSocket settings.
  8. `WorkspaceTabContent` + `WorkspaceSplitLayout` — Single exhaustive `when (val p = tab.payload)` dispatch composable called by `MainScreen.kt`, eliminating the split dispatch between `MainScreen.kt` and `RequestEditor.kt` and removing the dead `RequestKind.WEBSOCKET` branch in `RequestEditor.kt`. Shares responsive `HorizontalSplitPane`/`VerticalSplitPane` + `CollapsedResponseStrip` logic consistently.
- **Rationale**: Eliminates ~1,200+ lines of duplicated UI, enforces consistent desktop ergonomics across every protocol, and guarantees existing UI test tags remain intact via explicit `testTag` parameters.
- **Alternatives considered**:
  - *Keep Material `ScrollableTabRow`*: Material 3's `ScrollableTabRow` lacks desktop horizontal scrollbar integration, mouse-wheel scrolling, and fine-grained hover styling; HTTP's custom `EditorTabBar` already solved all three.

## 6. Fixing RabbitMQ Nested Scrolling, Backwards Writes & Timeline Performance

- **Decision**:
  - **RabbitMQ Headers & Properties (`RabbitMqHeadersPropsTab`)**: Replace the outer `Column(verticalScroll)` wrapping `KeyValueEditor` (which embeds a `LazyColumn` and triggers Compose's infinite-height vertical scroll crash) with a `VerticalSplitPane` (top pane: scrollable AMQP Basic Properties with `PlatformColumnVerticalScrollbar`; bottom pane: `KeyValueEditor` with its own `LazyColumn` + `PlatformLazyVerticalScrollbar`).
  - **Backwards writes**:
    - `FolderEditor.kt`: Remove `if (tab.selectedEditorTab !in availableTabs) tab.selectedEditorTab = ...` during composition; compute `effectiveTab` purely during composition and normalize via `LaunchedEffect(tab.id, tab.selectedEditorTab)` (or store a dedicated `FolderEditorTab` enum on `FolderTabPayload` so invalid tabs are unrepresentable by construction!). **Preferred**: Dedicated `FolderEditorTab` enum on `FolderTabPayload` makes invalid tab states impossible at compile time!
    - `RabbitMqConnectionBar.kt`: Replace `if (parseAmqpUrlIntoConfig(...) != ...) urlText = displayUrl` during composition with `LaunchedEffect(displayUrl)` (comparing parsed config before updating `urlText` so user typing isn't clobbered).
  - **Missing scrollbars**: Wrap all scrollable columns/lists in `RabbitMqAmqpTab`, `RabbitMqHeadersPropsTab`, `RabbitMqSettingsTab`, `RabbitMqRpcReplyPane`, and `RabbitMqTimelinePane` with `Box` + `PlatformColumnVerticalScrollbar` / `PlatformLazyVerticalScrollbar` and `padding(end = 12.dp)`.
  - **Timeline filtering performance**: Replace `remember(messages.toList(), filter)` in `WebSocketTimelinePane` and `RabbitMqTimelinePane` with `remember(messages, filterProvider) { derivedStateOf { ... } }` reading the `SnapshotStateList` directly inside `derivedStateOf` so filtering only recomputes when list mutations or filter text actually change, without allocating a full list copy on every composition.
- **Rationale**: Eliminates runtime crash risks, eliminates composition-phase state mutations, and adheres strictly to `create-compose-ui-kmp-desktop`.

## 7. Localization Completeness & Roborazzi / UI Test Compatibility

- **Decision**:
  - Add any newly extracted/localized strings to all four translation bundles (`ui-shared/src/commonMain/resources/i18n/en.json`, `de.json`, `es.json`, `fr.json`) so `I18nCompletenessTest` passes unconditionally.
  - Preserve existing `testTag` values used by `ui-desktop` E2E/UI tests (e.g., `"editor-tab-*"`, `"grpc-tab-*"`, `"graphql-tab-*"`, `"websocket-tab-*"`, `"rabbitmq-tab-*"`, `"collection-tab-*"`, `"send-button"`, `"stop-button"`, `"save-button"`, `"url-input"`, `"graphql-url-input"`, `"websocket-url-input"`, `"rabbitmq-host-input"`), while correcting RabbitMQ's message editor tags from `"websocket-*"` to `"rabbitmq-*"`.
  - After UI layout harmonization (e.g., unified sub-tab bar and RabbitMQ scrollbars), run `:ui-desktop:verifyRoborazziDesktop` and refresh baselines via `:ui-desktop:recordRoborazziDesktop` only where intentional visual fixes (scrollbars, unified tab bar) change screenshots.
- **Rationale**: Keeps the entire automated test suite green throughout incremental migration.

## 8. File & Subpackage Splitting Plan

- **Decision**: Align all oversized editors with the existing feature-subpackage convention (`components/websocket/`, `components/rabbitmq/`, `components/mcp/`, `components/sidebar/`, `components/collectioneditor/`):
  - `components/editor/` — new shared editor building blocks (8 focused files).
  - `components/grpc/` — split `GrpcRequestEditor.kt` (921 lines) into `GrpcRequestEditor.kt`, `GrpcRequestBar.kt`, `GrpcMessageEditor.kt`; move `resolveGrpcCallRequest` & `resolveGrpcIncludePaths` to `components/executor/GrpcRequestExecutor.kt`.
  - `components/graphql/` — split `GraphQLRequestEditor.kt` (832 lines) into existing `components/graphql/` (`GraphQLRequestEditor.kt`, `GraphQLAddressBar.kt`, `GraphQLBodyPane.kt`, `GraphQLSettingsPane.kt`).
  - `components/auth/` — split `AuthEditor.kt` (778 lines) into `AuthEditor.kt`, `OAuth2EditorSection.kt`, `AuthInheritPanel.kt`, `AuthFormFields.kt`.
  - `components/body/` — split `BodyEditor.kt` (863 lines) into `BodyEditor.kt`, `RawBodyEditor.kt`, `FormDataBodyEditor.kt`, `BinaryBodyEditor.kt`.
  - `components/requestbar/` (or `components/http/`) — split `RequestBar.kt` (640 lines) into `RequestBar.kt`, `RetryConfigDialog.kt`, `CopyFormatButton.kt` (URL preview moves to `components/editor/RequestUrlField.kt`); move URL query sync helpers (`syncParamsFromUrl`, `syncUrlFromParams`, etc.) and `buildCopyFormats` out of `RequestEditor.kt` into `components/executor/` or `state/UrlQuerySync.kt`.
  - Keep thin top-level re-exports/forwarding functions in `io.github.makeforge.clapi.ui.shared.components` ONLY if needed temporarily during migration, or update imports cleanly across `ui-shared` and `ui-desktop` (following the pattern already used by `SettingsDialog.kt` and `McpPanel.kt`).
- **Rationale**: Keeps every UI file focused (< 350 lines), readable, and consistent across all protocols while strictly enforcing UI vs. execution separation.

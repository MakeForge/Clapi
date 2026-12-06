# Contract: Shared Desktop Editor Components (`ui.shared.components.editor`)

**Feature**: `038-request-editor-modularization`  
**Package**: `io.github.makeforge.clapi.ui.shared.components.editor`

All public composables in this package MUST satisfy Clapi's `create-compose-ui-kmp-desktop` rules:
- `modifier: Modifier = Modifier` is the **first optional parameter**, applied directly to the root container.
- All scrollable areas pair with `PlatformColumnVerticalScrollbar`, `PlatformLazyVerticalScrollbar`, or `PlatformHorizontalScrollbar`.
- All interactive elements apply `handPointerHover()` (no redundant `.hoverable` on Material `IconButton`).
- All visible labels/tooltips/placeholders come from `Strings` (present in `en`, `de`, `es`, `fr`).
- Zero state mutations directly inside composition passes.

---

## 1. `EditorSubTabBar<T>`

Unified horizontal sub-tab bar replacing all 7 existing implementations (HTTP, Folder, Collection, gRPC, GraphQL, WebSocket, RabbitMQ, MCP).

```kotlin
data class EditorSubTabItem<T>(
    val id: T,
    val label: String,
    val testTag: String,
    val icon: DrawableResource? = null,
    val badgeCount: Int? = null,
)

@Composable
fun <T> EditorSubTabBar(
    tabs: List<EditorSubTabItem<T>>,
    selectedTab: T,
    onTabSelected: (T) -> Unit,
    modifier: Modifier = Modifier,
    barTestTag: String = "editor-tab-bar",
    rowTestTag: String = "editor-tab-row",
    scrollbarTestTag: String = "editor-tabs-scrollbar",
)
```

**Guarantees**:
- Uniform `36.dp` height, 2dp `ClapiColors.Primary` bottom indicator on selected tab, 1dp `ClapiColors.Border` bottom divider.
- Horizontal scrolling with mouse-wheel delta translation, `PlatformHorizontalScrollbar`, and `LaunchedEffect(selectedTab)` auto-scroll into viewport.
- Hover background (`ClapiColors.HoverOverlay`) and `handPointerHover()` on every tab item.

---

## 2. `RequestUrlField`

Shared variable-aware address input with optional on-demand Resolved URL Preview popup.

```kotlin
@Composable
fun RequestUrlField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    state: AppState?,
    tab: RequestTabState?,
    undoStack: ArrayDeque<String>?,
    modifier: Modifier = Modifier,
    inputTestTag: String = "url-input",
    showResolvedPreview: Boolean = true,
)
```

**Guarantees**:
- Highlights `{{variable}}` tokens via `VariableAwareTextField`.
- Eye-icon toggle opens the `Resolved URL Preview` popup (`preview-resolved-url-btn`, `preview-resolved-url-popup`) with `SelectionContainer` + copy & close actions, available across HTTP, gRPC, GraphQL, WebSocket, and RabbitMQ.

---

## 3. Action & Connection Controls

```kotlin
@Composable
fun SendStopButton(
    isLoading: Boolean,
    onSend: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
    sendLabel: String = Strings.send,
    accentColor: Color = ClapiColors.Primary,
    sendTestTag: String = "send-button",
    stopTestTag: String = "stop-button",
)

@Composable
fun ConnectionActionButton(
    label: String,
    icon: DrawableResource,
    accentColor: Color,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    testTag: String? = null,
)

enum class ConnectionPillStatus { CONNECTED, CONNECTING, DISCONNECTING, DISCONNECTED, ERROR }

@Composable
fun ConnectionStatusPill(
    status: ConnectionPillStatus,
    modifier: Modifier = Modifier,
    testTag: String? = null,
)
```

- `SaveButton` (moved to `components/editor/` and given `modifier: Modifier = Modifier`) is reused by HTTP, gRPC, GraphQL, WebSocket, and RabbitMQ.

---

## 4. `DualScriptEditorPane`

Unified script sub-tab for gRPC, GraphQL, WebSocket, and RabbitMQ.

```kotlin
@Composable
fun DualScriptEditorPane(
    scripts: ScriptsState,
    state: AppState,
    tab: RequestTabState,
    onDirty: () -> Unit,
    modifier: Modifier = Modifier,
    singlePhaseTitle: String? = null,
    singlePhaseUsesTestScript: Boolean = false,
    testTagPrefix: String = "script",
)
```

**Guarantees**:
- When `singlePhaseTitle == null`, renders segmented Pre-request / Post-request switcher (gRPC, GraphQL, RabbitMQ Publish/RPC).
- When `singlePhaseTitle != null`, renders single `ScriptEditor` (WebSocket Handshake, RabbitMQ Subscribe On-Message).
- Always passes `showCursorPosition = state.settings.showEditorPositionIndicator` and `availableVariables = getAvailableVariables(state, tab)`.

---

## 5. `MessageVariantStrip`, `RenameVariantDialog`, and `PayloadMessagePane`

```kotlin
data class VariantChipItem(val title: String)

@Composable
fun MessageVariantStrip(
    variants: List<VariantChipItem>,
    activeIndex: Int,
    onSelect: (Int) -> Unit,
    onAdd: () -> Unit,
    onRenameRequest: (Int) -> Unit,
    onDelete: (Int) -> Unit,
    testTagPrefix: String,
    modifier: Modifier = Modifier,
    showEmptyDefaultChip: Boolean = false,
)

@Composable
fun PayloadMessagePane(
    variantsState: MessageVariantsState,
    onDirty: () -> Unit,
    testTagPrefix: String,
    modifier: Modifier = Modifier,
    showSendButton: Boolean = false,
    sendEnabled: Boolean = false,
    onSend: () -> Unit = {},
)
```

- `RenameVariantDialog` moves from `components/websocket/` to `components/editor/` and is reused by GraphQL, WebSocket, and RabbitMQ (draggable, Escape to dismiss, Save hotkey to confirm).
- `PayloadMessagePane` replaces `WebSocketMessagePane` (with `"websocket"` prefix for WebSocket and `"rabbitmq"` prefix for RabbitMQ).

---

## 6. `RequestDocsPane` & `EditorFormControls`

```kotlin
@Composable
fun RequestDocsPane(
    docs: String,
    onDocsChange: (String) -> Unit,
    placeholder: String,
    testTagPrefix: String,
    modifier: Modifier = Modifier,
)

@Composable
fun CompactCodeField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    testTag: String? = null,
)

@Composable
fun LabeledCodeField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    testTag: String? = null,
)

@Composable
fun LabeledCheckbox(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    testTag: String? = null,
)
```

---

## 7. `WorkspaceTabContent` & `WorkspaceSplitLayout`

Single exhaustive routing entry point called from `MainScreen.kt`:

```kotlin
@Composable
fun WorkspaceTabContent(
    tab: RequestTabState,
    state: AppState,
    onSend: () -> Unit,
    onCancel: () -> Unit,
    onSave: () -> Unit,
    modifier: Modifier = Modifier,
)

@Composable
fun WorkspaceSplitLayout(
    state: AppState,
    first: @Composable () -> Unit,
    second: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    allowCollapseAndDetach: Boolean = true,
    splitFractionOverride: Float? = null,
    onSplitFractionOverrideChanged: ((Float) -> Unit)? = null,
)
```

**Guarantees**:
- Exhaustive `when (val payload = tab.payload)` covers all 10 `TabPayload` subtypes in one place.
- Removes the dead `RequestKind.WEBSOCKET` dispatch from `RequestEditor.kt`.
- Consistently respects `state.settings.responseLayout` (`RIGHT` vs `BOTTOM`) and collapse/detach state.

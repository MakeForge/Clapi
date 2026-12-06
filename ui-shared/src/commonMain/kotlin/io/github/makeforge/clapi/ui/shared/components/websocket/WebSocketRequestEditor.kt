package io.github.makeforge.clapi.ui.shared.components.websocket

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import io.github.makeforge.clapi.core.network.ConnectionState
import io.github.makeforge.clapi.core.network.websocket.WebSocketClientManager
import io.github.makeforge.clapi.ui.shared.components.AuthEditor
import io.github.makeforge.clapi.ui.shared.components.KeyValueEditor
import io.github.makeforge.clapi.ui.shared.components.editor.DualScriptEditorPane
import io.github.makeforge.clapi.ui.shared.components.editor.EditorSubTabBar
import io.github.makeforge.clapi.ui.shared.components.editor.EditorSubTabItem
import io.github.makeforge.clapi.ui.shared.components.editor.PayloadMessagePane
import io.github.makeforge.clapi.ui.shared.components.editor.RequestDocsPane
import io.github.makeforge.clapi.ui.shared.components.editor.WorkspaceSplitLayout
import io.github.makeforge.clapi.ui.shared.components.executor.connectWebSocketTab
import io.github.makeforge.clapi.ui.shared.components.executor.disconnectWebSocketTab
import io.github.makeforge.clapi.ui.shared.components.executor.sendWebSocketMessage
import io.github.makeforge.clapi.ui.shared.i18n.Strings
import io.github.makeforge.clapi.ui.shared.shortcuts.onSaveHotkey
import io.github.makeforge.clapi.ui.shared.state.AppState
import io.github.makeforge.clapi.ui.shared.state.RequestTabState
import io.github.makeforge.clapi.ui.shared.state.WebSocketEditorTab
import io.github.makeforge.clapi.ui.shared.state.tab.WebSocketTabPayload
import io.github.makeforge.clapi.ui.shared.theme.ClapiColors
import kotlinx.coroutines.launch
import kotlinx.serialization.ExperimentalSerializationApi

/**
 * Focused WebSocket request editor reusing shared `components/editor/` building blocks.
 */
@OptIn(ExperimentalSerializationApi::class)
@Composable
fun WebSocketRequestEditor(
    tab: RequestTabState,
    state: AppState,
    onSave: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val ws = tab.webSocketPayload ?: return
    val scope = rememberCoroutineScope()
    val markDirty = { tab.markDirty() }
    var splitFraction by remember(tab.id) { mutableFloatStateOf(0.55f) }

    LaunchedEffect(tab.id) {
        launch {
            WebSocketClientManager.default.connectionState(tab.id).collect { connState ->
                ws.runtime.connectionState = connState
            }
        }
        launch {
            WebSocketClientManager.default.messages(tab.id).collect { msg ->
                ws.runtime.appendLogMessage(msg)
            }
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(ClapiColors.Background)
            .onSaveHotkey { onSave() }
            .testTag("websocket-request-editor"),
    ) {
        WebSocketAddressBar(
            tab = tab,
            state = state,
            onUrlChanged = { newUrl ->
                ws.url = newUrl
                markDirty()
            },
            onConnect = { connectWebSocketTab(scope, state, tab) },
            onDisconnect = { disconnectWebSocketTab(tab) },
            onSave = onSave,
        )

        WorkspaceSplitLayout(
            state = state,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            allowCollapseAndDetach = false,
            hairline = true,
            splitFractionOverride = splitFraction,
            onSplitFractionOverrideChanged = { splitFraction = it },
            first = {
                WebSocketLeftPane(
                    tab = tab,
                    ws = ws,
                    state = state,
                    markDirty = markDirty,
                    onSend = { sendWebSocketMessage(scope, state, tab) },
                )
            },
            second = {
                WebSocketTimelinePane(
                    messages = ws.runtime.logMessages,
                    onClear = { ws.runtime.logMessages.clear() },
                )
            },
        )
    }
}

@OptIn(ExperimentalSerializationApi::class)
@Composable
private fun WebSocketLeftPane(
    tab: RequestTabState,
    ws: WebSocketTabPayload,
    state: AppState,
    markDirty: () -> Unit,
    onSend: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxSize()) {
        EditorSubTabBar(
            tabs = WebSocketEditorTab.entries.map { editorTab ->
                EditorSubTabItem(
                    id = editorTab,
                    label = editorTab.label,
                    testTag = "websocket-tab-${editorTab.name.lowercase()}",
                    badgeCount = when (editorTab) {
                        WebSocketEditorTab.HEADERS -> ws.headers.count { it.key.isNotBlank() }
                        WebSocketEditorTab.VARIABLES -> ws.variables.count { it.key.isNotBlank() }
                        WebSocketEditorTab.MESSAGE -> ws.messageVariants.variants.size.takeIf { it > 0 }
                        else -> null
                    },
                )
            },
            selectedTab = ws.selectedTab,
            onTabSelected = { ws.selectedTab = it },
            barTestTag = "websocket-editor-tabs",
            rowTestTag = "websocket-editor-tab-row",
            scrollbarTestTag = "websocket-editor-tabs-scrollbar",
        )

        Box(modifier = Modifier.weight(1f).fillMaxWidth().padding(8.dp)) {
            when (ws.selectedTab) {
                WebSocketEditorTab.MESSAGE -> PayloadMessagePane(
                    variantsState = ws.messageVariants,
                    onDirty = markDirty,
                    testTagPrefix = "websocket",
                    showSendButton = true,
                    sendEnabled = ws.runtime.connectionState == ConnectionState.CONNECTED,
                    showCursorPosition = state.settings.showEditorPositionIndicator,
                    onSend = onSend,
                )
                WebSocketEditorTab.HEADERS -> KeyValueEditor(
                    entries = ws.headers,
                    tag = "headers",
                    state = state,
                    tab = tab,
                    onDirty = markDirty,
                )
                WebSocketEditorTab.AUTH -> AuthEditor(
                    tab = tab,
                    state = state,
                    onDirty = markDirty,
                )
                WebSocketEditorTab.SETTINGS -> WebSocketSettingsPane(
                    ws = ws,
                    markDirty = markDirty,
                )
                WebSocketEditorTab.SCRIPTS -> DualScriptEditorPane(
                    scripts = ws.scripts,
                    state = state,
                    tab = tab,
                    onDirty = markDirty,
                    singlePhaseTitle = Strings.t("websocket_handshake_script"),
                )
                WebSocketEditorTab.VARIABLES -> KeyValueEditor(
                    entries = ws.variables,
                    tag = "variables",
                    state = state,
                    tab = tab,
                    onDirty = markDirty,
                )
                WebSocketEditorTab.DOCS -> RequestDocsPane(
                    docs = ws.docs,
                    onDocsChange = { ws.docs = it; markDirty() },
                    placeholder = Strings.t("websocket_docs_placeholder"),
                    testTagPrefix = "websocket-docs-editor",
                )
            }
        }
    }
}

package io.github.makeforge.clapi.ui.shared.components.editor

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import io.github.makeforge.clapi.ui.shared.components.CollapsedResponseStrip
import io.github.makeforge.clapi.ui.shared.components.CollectionEditor
import io.github.makeforge.clapi.ui.shared.components.FolderEditor
import io.github.makeforge.clapi.ui.shared.components.GraphQLRequestEditor
import io.github.makeforge.clapi.ui.shared.components.GrpcRequestEditor
import io.github.makeforge.clapi.ui.shared.components.HorizontalSplitPane
import io.github.makeforge.clapi.ui.shared.components.McpPanel
import io.github.makeforge.clapi.ui.shared.components.McpWorkspaceResponse
import io.github.makeforge.clapi.ui.shared.components.RabbitMqRequestEditor
import io.github.makeforge.clapi.ui.shared.components.RequestEditor
import io.github.makeforge.clapi.ui.shared.components.ResponseViewer
import io.github.makeforge.clapi.ui.shared.components.VerticalSplitPane
import io.github.makeforge.clapi.ui.shared.components.WebSocketRequestEditor
import io.github.makeforge.clapi.ui.shared.components.history.HistorySnapshotView
import io.github.makeforge.clapi.ui.shared.components.mockserver.MockServerEditor
import io.github.makeforge.clapi.ui.shared.state.AppState
import io.github.makeforge.clapi.ui.shared.state.RequestTabState
import io.github.makeforge.clapi.ui.shared.state.ResponseLayout
import io.github.makeforge.clapi.ui.shared.state.tab.CollectionTabPayload
import io.github.makeforge.clapi.ui.shared.state.tab.FolderTabPayload
import io.github.makeforge.clapi.ui.shared.state.tab.GraphQlTabPayload
import io.github.makeforge.clapi.ui.shared.state.tab.GrpcTabPayload
import io.github.makeforge.clapi.ui.shared.state.tab.HistorySnapshotTabPayload
import io.github.makeforge.clapi.ui.shared.state.tab.HttpTabPayload
import io.github.makeforge.clapi.ui.shared.state.tab.McpTabPayload
import io.github.makeforge.clapi.ui.shared.state.tab.MockServerTabPayload
import io.github.makeforge.clapi.ui.shared.state.tab.RabbitMqTabPayload
import io.github.makeforge.clapi.ui.shared.state.tab.WebSocketTabPayload

/**
 * Single exhaustive workspace tab router covering all 10 [io.github.makeforge.clapi.ui.shared.state.tab.TabPayload]
 * subtypes in one place. Eliminates split/dead dispatch between MainScreen and RequestEditor.
 */
@Composable
fun WorkspaceTabContent(
    tab: RequestTabState,
    state: AppState,
    onSend: () -> Unit,
    onCancel: () -> Unit,
    onSave: () -> Unit,
    modifier: Modifier = Modifier,
) {
    when (tab.payload) {
        is HistorySnapshotTabPayload -> key(tab.id) {
            HistorySnapshotView(
                tab = tab,
                state = state,
                modifier = modifier.fillMaxSize(),
            )
        }
        is MockServerTabPayload -> key(tab.id) {
            MockServerEditor(
                tab = tab,
                state = state,
                modifier = modifier.fillMaxSize(),
            )
        }
        is FolderTabPayload -> key(tab.id) {
            FolderEditor(
                tab = tab,
                state = state,
                onSave = onSave,
                modifier = modifier.fillMaxSize(),
            )
        }
        is CollectionTabPayload -> key(tab.id) {
            CollectionEditor(
                tab = tab,
                state = state,
                onSave = onSave,
                modifier = modifier.fillMaxSize(),
            )
        }
        is WebSocketTabPayload -> key(tab.id) {
            WebSocketRequestEditor(
                tab = tab,
                state = state,
                onSave = onSave,
                modifier = modifier.fillMaxSize(),
            )
        }
        is RabbitMqTabPayload -> key(tab.id) {
            RabbitMqRequestEditor(
                tab = tab,
                state = state,
                onSave = onSave,
                modifier = modifier.fillMaxSize(),
            )
        }
        is McpTabPayload -> WorkspaceSplitLayout(
            state = state,
            modifier = modifier.fillMaxSize().testTag("mcp-workspace"),
            first = { McpPanel(state, tab) },
            second = { McpWorkspaceResponse(state, tab) },
        )
        is GrpcTabPayload -> WorkspaceSplitLayout(
            state = state,
            modifier = modifier.fillMaxSize(),
            rightTestTag = "response-layout-right",
            bottomTestTag = "response-layout-bottom",
            first = {
                key(tab.id) {
                    GrpcRequestEditor(
                        tab = tab,
                        state = state,
                        onSend = onSend,
                        onCancel = onCancel,
                        onSave = onSave,
                    )
                }
            },
            second = {
                key(tab.id) {
                    ResponseViewer(
                        tab = tab,
                        showCursorPosition = state.settings.showEditorPositionIndicator,
                        state = state,
                    )
                }
            },
        )
        is GraphQlTabPayload -> WorkspaceSplitLayout(
            state = state,
            modifier = modifier.fillMaxSize(),
            rightTestTag = "response-layout-right",
            bottomTestTag = "response-layout-bottom",
            first = {
                key(tab.id) {
                    GraphQLRequestEditor(
                        tab = tab,
                        state = state,
                        onSend = onSend,
                        onCancel = onCancel,
                        onSave = onSave,
                    )
                }
            },
            second = {
                key(tab.id) {
                    ResponseViewer(
                        tab = tab,
                        showCursorPosition = state.settings.showEditorPositionIndicator,
                        state = state,
                    )
                }
            },
        )
        is HttpTabPayload -> WorkspaceSplitLayout(
            state = state,
            modifier = modifier.fillMaxSize(),
            rightTestTag = "response-layout-right",
            bottomTestTag = "response-layout-bottom",
            first = {
                key(tab.id) {
                    RequestEditor(
                        tab = tab,
                        state = state,
                        onSend = onSend,
                        onCancel = onCancel,
                        onSave = onSave,
                    )
                }
            },
            second = {
                key(tab.id) {
                    ResponseViewer(
                        tab = tab,
                        showCursorPosition = state.settings.showEditorPositionIndicator,
                        state = state,
                    )
                }
            },
        )
    }
}

/**
 * Shared responsive split-pane host honoring [AppState.settings.responseLayout] (RIGHT vs BOTTOM)
 * and optional collapsed/detached response panel handling.
 */
@Composable
fun WorkspaceSplitLayout(
    state: AppState,
    first: @Composable () -> Unit,
    second: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    allowCollapseAndDetach: Boolean = true,
    hairline: Boolean = false,
    splitFractionOverride: Float? = null,
    onSplitFractionOverrideChanged: ((Float) -> Unit)? = null,
    rightTestTag: String? = null,
    bottomTestTag: String? = null,
) {
    if (allowCollapseAndDetach && (state.isResponseCollapsed || state.isResponseDetached)) {
        Row(modifier = modifier.fillMaxSize()) {
            Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                first()
            }
            if (state.isResponseCollapsed) {
                CollapsedResponseStrip(
                    onExpand = { state.expandResponse() },
                    modifier = Modifier.fillMaxHeight(),
                )
            }
        }
    } else if (state.settings.responseLayout == ResponseLayout.RIGHT) {
        HorizontalSplitPane(
            modifier = modifier
                .fillMaxSize()
                .let { if (rightTestTag != null) it.testTag(rightTestTag) else it },
            splitFraction = splitFractionOverride ?: state.requestResponseSplit,
            onSplitChanged = onSplitFractionOverrideChanged ?: { state.requestResponseSplit = it },
            hairline = hairline,
            first = first,
            second = second,
        )
    } else {
        VerticalSplitPane(
            modifier = modifier
                .fillMaxSize()
                .let { if (bottomTestTag != null) it.testTag(bottomTestTag) else it },
            splitFraction = splitFractionOverride ?: state.mainVerticalSplit,
            onSplitChanged = onSplitFractionOverrideChanged ?: { state.mainVerticalSplit = it },
            first = first,
            second = second,
        )
    }
}

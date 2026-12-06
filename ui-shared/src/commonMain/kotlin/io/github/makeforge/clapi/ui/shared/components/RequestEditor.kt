// Modified by MakeForge (2026)
package io.github.makeforge.clapi.ui.shared.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import io.github.makeforge.clapi.ui.shared.components.editor.EditorSubTabBar
import io.github.makeforge.clapi.ui.shared.components.editor.EditorSubTabItem
import io.github.makeforge.clapi.ui.shared.components.executor.buildCopyFormats
import io.github.makeforge.clapi.ui.shared.generated.resources.Res
import io.github.makeforge.clapi.ui.shared.generated.resources.ic_check_circle
import io.github.makeforge.clapi.ui.shared.generated.resources.ic_code
import io.github.makeforge.clapi.ui.shared.generated.resources.ic_lock
import io.github.makeforge.clapi.ui.shared.generated.resources.ic_play_arrow
import io.github.makeforge.clapi.ui.shared.i18n.Strings
import io.github.makeforge.clapi.ui.shared.shortcuts.onSaveHotkey
import io.github.makeforge.clapi.ui.shared.state.AppState
import io.github.makeforge.clapi.ui.shared.state.MutableKeyValue
import io.github.makeforge.clapi.ui.shared.state.RequestEditorTab
import io.github.makeforge.clapi.ui.shared.state.RequestTabState
import io.github.makeforge.clapi.ui.shared.state.syncParamsFromUrl
import io.github.makeforge.clapi.ui.shared.state.syncUrlFromParams
import io.github.makeforge.clapi.ui.shared.theme.ClapiColors
import kotlinx.serialization.ExperimentalSerializationApi

/**
 * Focused HTTP request editor composable.
 * Non-HTTP protocols are routed directly by [io.github.makeforge.clapi.ui.shared.components.editor.WorkspaceTabContent].
 */
@OptIn(ExperimentalSerializationApi::class)
@Composable
fun RequestEditor(
    tab: RequestTabState,
    state: AppState,
    onSend: () -> Unit,
    onSave: () -> Unit,
    modifier: Modifier = Modifier,
    onCancel: () -> Unit = {},
) {
    val http = tab.httpPayload ?: return
    val markDirty = { tab.markDirty() }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(ClapiColors.Background)
            .onSaveHotkey { onSave() }
            .testTag("request-editor"),
    ) {
        RequestBar(
            method = http.method,
            onMethodChanged = { http.method = it; markDirty() },
            url = http.url,
            onUrlChanged = { newUrl ->
                http.url = newUrl
                syncParamsFromUrl(tab, newUrl)
                markDirty()
            },
            isLoading = http.responseState.isLoading,
            onSend = onSend,
            onCancel = onCancel,
            onSave = onSave,
            copyFormats = buildCopyFormats(tab, state),
            retryEnabled = http.retry.enabled,
            retryCount = http.retry.count,
            retryDelayMs = http.retry.delayMs,
            onRetryEnabledChanged = { http.retry.enabled = it; markDirty() },
            onRetryCountChanged = { http.retry.count = it; markDirty() },
            onRetryDelayChanged = { http.retry.delayMs = it; markDirty() },
            state = state,
            tab = tab,
            urlUndoStack = http.urlUndoStack,
        )

        EditorTabBar(
            selectedTab = http.selectedTab,
            onTabSelected = { http.selectedTab = it },
            paramCount = http.params.size,
            headerCount = http.headers.size,
        )

        Box(modifier = Modifier.weight(1f).fillMaxWidth().padding(1.dp)) {
            when (http.selectedTab) {
                RequestEditorTab.PARAMS -> KeyValueEditor(http.params, "param", state = state, tab = tab) {
                    syncUrlFromParams(tab)
                    markDirty()
                }
                RequestEditorTab.HEADERS -> KeyValueEditor(http.headers, "header", state = state, tab = tab) { markDirty() }
                RequestEditorTab.BODY -> BodyEditor(
                    body = http.body,
                    tab = tab,
                    state = state,
                    onBodyTypeChanged = { http.syncSystemHeaders() },
                ) { markDirty() }
                RequestEditorTab.AUTH -> AuthEditor(
                    auth = http.auth,
                    tab = tab,
                    state = state,
                ) { markDirty() }
                RequestEditorTab.PRE_REQUEST -> ScriptEditor(
                    script = http.scripts.preRequestScript,
                    onScriptChanged = { http.scripts.preRequestScript = it; markDirty() },
                    title = Strings.t("pre_request_script"),
                    showCursorPosition = state.settings.showEditorPositionIndicator,
                    availableVariables = getAvailableVariables(state, tab),
                )
                RequestEditorTab.TESTS -> ScriptEditor(
                    script = http.scripts.testScript,
                    onScriptChanged = { http.scripts.testScript = it; markDirty() },
                    title = Strings.t("post_request_script"),
                    showCursorPosition = state.settings.showEditorPositionIndicator,
                    availableVariables = getAvailableVariables(state, tab),
                )
                RequestEditorTab.VARIABLES -> Unit
            }
        }
    }
}

// ── Thin EditorTabBar adapter over unified EditorSubTabBar ──────────────

private val defaultRequestEditorTabs = listOf(
    RequestEditorTab.PARAMS,
    RequestEditorTab.HEADERS,
    RequestEditorTab.BODY,
    RequestEditorTab.AUTH,
    RequestEditorTab.PRE_REQUEST,
    RequestEditorTab.TESTS,
)

@Composable
internal fun EditorTabBar(
    selectedTab: RequestEditorTab,
    onTabSelected: (RequestEditorTab) -> Unit,
    modifier: Modifier = Modifier,
    paramCount: Int = 0,
    headerCount: Int = 0,
    variableCount: Int = 0,
    availableTabs: List<RequestEditorTab> = defaultRequestEditorTabs,
) {
    val items = availableTabs.map { tab ->
        val label = when (tab) {
            RequestEditorTab.PARAMS -> Strings.params
            RequestEditorTab.VARIABLES -> Strings.variables
            RequestEditorTab.HEADERS -> Strings.headers
            RequestEditorTab.BODY -> Strings.body
            RequestEditorTab.AUTH -> Strings.auth
            RequestEditorTab.PRE_REQUEST -> Strings.preRequest
            RequestEditorTab.TESTS -> Strings.tests
        }
        val icon = when (tab) {
            RequestEditorTab.BODY -> Res.drawable.ic_code
            RequestEditorTab.AUTH -> Res.drawable.ic_lock
            RequestEditorTab.PRE_REQUEST -> Res.drawable.ic_play_arrow
            RequestEditorTab.TESTS -> Res.drawable.ic_check_circle
            else -> null
        }
        val count = when (tab) {
            RequestEditorTab.PARAMS -> paramCount
            RequestEditorTab.VARIABLES -> variableCount
            RequestEditorTab.HEADERS -> headerCount
            else -> null
        }
        EditorSubTabItem(
            id = tab,
            label = label,
            testTag = "editor-tab-${tab.name.lowercase()}",
            icon = icon,
            badgeCount = count,
        )
    }

    EditorSubTabBar(
        tabs = items,
        selectedTab = selectedTab,
        onTabSelected = onTabSelected,
        modifier = modifier,
    )
}

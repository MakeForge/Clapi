// Modified by MakeForge (2026)
package io.github.makeforge.clapi.ui.shared.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import io.github.makeforge.clapi.core.model.HttpMethodType
import io.github.makeforge.clapi.ui.shared.components.editor.EditorSaveButton
import io.github.makeforge.clapi.ui.shared.components.requestbar.RequestBar as DelegateRequestBar
import io.github.makeforge.clapi.ui.shared.state.AppState
import io.github.makeforge.clapi.ui.shared.state.RequestTabState

data class CopyFormatOption(
    val label: String,
    val available: Boolean,
    val reason: String? = null,
    val action: () -> Unit,
)

@Composable
fun RequestBar(
    method: HttpMethodType,
    onMethodChanged: (HttpMethodType) -> Unit,
    url: String,
    onUrlChanged: (String) -> Unit,
    isLoading: Boolean,
    onSend: () -> Unit,
    onSave: () -> Unit,
    retryEnabled: Boolean,
    retryCount: Int,
    retryDelayMs: Long,
    onRetryEnabledChanged: (Boolean) -> Unit,
    onRetryCountChanged: (Int) -> Unit,
    onRetryDelayChanged: (Long) -> Unit,
    modifier: Modifier = Modifier,
    onCancel: () -> Unit = {},
    copyFormats: List<CopyFormatOption> = emptyList(),
    state: AppState? = null,
    tab: RequestTabState? = state?.activeTab,
    urlUndoStack: ArrayDeque<String>? = null,
) {
    DelegateRequestBar(
        method = method,
        onMethodChanged = onMethodChanged,
        url = url,
        onUrlChanged = onUrlChanged,
        isLoading = isLoading,
        onSend = onSend,
        onSave = onSave,
        retryEnabled = retryEnabled,
        retryCount = retryCount,
        retryDelayMs = retryDelayMs,
        onRetryEnabledChanged = onRetryEnabledChanged,
        onRetryCountChanged = onRetryCountChanged,
        onRetryDelayChanged = onRetryDelayChanged,
        modifier = modifier,
        onCancel = onCancel,
        copyFormats = copyFormats,
        state = state,
        tab = tab,
        urlUndoStack = urlUndoStack,
    )
}

@Composable
internal fun SaveButton(
    isLoading: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    EditorSaveButton(isLoading = isLoading, onClick = onClick, modifier = modifier)
}

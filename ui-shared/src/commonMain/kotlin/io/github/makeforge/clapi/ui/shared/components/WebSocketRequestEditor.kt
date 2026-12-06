package io.github.makeforge.clapi.ui.shared.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import io.github.makeforge.clapi.core.model.opencollection.WebSocketMessageType
import io.github.makeforge.clapi.ui.shared.components.websocket.WebSocketRequestEditor as DelegateWebSocketRequestEditor
import io.github.makeforge.clapi.ui.shared.state.AppState
import io.github.makeforge.clapi.ui.shared.state.RequestTabState

fun WebSocketMessageType.toSyntaxLanguage(): SyntaxLanguage = when (this) {
    WebSocketMessageType.JSON -> SyntaxLanguage.JSON
    WebSocketMessageType.XML -> SyntaxLanguage.XML
    WebSocketMessageType.TEXT, WebSocketMessageType.BINARY -> SyntaxLanguage.PLAIN
}

@Composable
fun WebSocketRequestEditor(
    tab: RequestTabState,
    state: AppState,
    onSave: () -> Unit,
    modifier: Modifier = Modifier,
) {
    DelegateWebSocketRequestEditor(
        tab = tab,
        state = state,
        onSave = onSave,
        modifier = modifier,
    )
}

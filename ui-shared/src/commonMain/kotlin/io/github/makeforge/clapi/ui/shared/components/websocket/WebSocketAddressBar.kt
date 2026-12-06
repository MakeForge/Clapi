package io.github.makeforge.clapi.ui.shared.components.websocket

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.makeforge.clapi.core.network.ConnectionState
import io.github.makeforge.clapi.ui.shared.components.DocsHelpButton
import io.github.makeforge.clapi.ui.shared.components.WebSocketBadge
import io.github.makeforge.clapi.ui.shared.components.editor.ConnectionActionButton
import io.github.makeforge.clapi.ui.shared.components.editor.ConnectionPillStatus
import io.github.makeforge.clapi.ui.shared.components.editor.ConnectionStatusPill
import io.github.makeforge.clapi.ui.shared.components.editor.EditorSaveButton
import io.github.makeforge.clapi.ui.shared.components.editor.RequestUrlField
import io.github.makeforge.clapi.ui.shared.generated.resources.Res
import io.github.makeforge.clapi.ui.shared.generated.resources.ic_play_arrow
import io.github.makeforge.clapi.ui.shared.generated.resources.ic_stop
import io.github.makeforge.clapi.ui.shared.i18n.Strings
import io.github.makeforge.clapi.ui.shared.platform.DocsLinks
import io.github.makeforge.clapi.ui.shared.state.AppState
import io.github.makeforge.clapi.ui.shared.state.RequestTabState
import io.github.makeforge.clapi.ui.shared.theme.ClapiColors

@Composable
internal fun WebSocketAddressBar(
    tab: RequestTabState,
    state: AppState,
    onUrlChanged: (String) -> Unit,
    onConnect: () -> Unit,
    onDisconnect: () -> Unit,
    onSave: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val ws = tab.webSocketPayload ?: return
    val connState = ws.runtime.connectionState

    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(ClapiColors.Surface)
            .border(width = 1.dp, color = ClapiColors.Border)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        WebSocketBadge()

        RequestUrlField(
            value = ws.url,
            onValueChange = onUrlChanged,
            placeholder = "ws:// or wss:// URL…",
            state = state,
            tab = tab,
            undoStack = ws.urlUndoStack,
            modifier = Modifier.weight(1f),
            inputTestTag = "websocket-url-input",
        )

        ConnectionStatusPill(
            status = when (connState) {
                ConnectionState.CONNECTED -> ConnectionPillStatus.CONNECTED
                ConnectionState.CONNECTING -> ConnectionPillStatus.CONNECTING
                ConnectionState.DISCONNECTED -> ConnectionPillStatus.DISCONNECTED
                ConnectionState.ERROR -> ConnectionPillStatus.ERROR
            },
        )

        val isConnectedOrConnecting = connState == ConnectionState.CONNECTED || connState == ConnectionState.CONNECTING
        if (isConnectedOrConnecting) {
            ConnectionActionButton(
                label = Strings.t("websocket_disconnect"),
                icon = Res.drawable.ic_stop,
                accentColor = ClapiColors.Error,
                enabled = true,
                onClick = onDisconnect,
                testTag = "websocket-disconnect-button",
            )
        } else {
            ConnectionActionButton(
                label = Strings.t("websocket_connect"),
                icon = Res.drawable.ic_play_arrow,
                accentColor = ClapiColors.MethodWebSocket,
                enabled = true,
                onClick = onConnect,
                testTag = "websocket-connect-button",
            )
        }

        EditorSaveButton(isLoading = false, onClick = onSave)

        DocsHelpButton(
            url = DocsLinks.websocket,
            tooltip = "WebSocket documentation",
            tag = "websocket-docs-button",
            size = 32.dp,
        )
    }
}

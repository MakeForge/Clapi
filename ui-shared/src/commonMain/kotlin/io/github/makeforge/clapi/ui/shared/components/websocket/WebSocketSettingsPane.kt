package io.github.makeforge.clapi.ui.shared.components.websocket

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.makeforge.clapi.ui.shared.components.editor.LabeledCodeField
import io.github.makeforge.clapi.ui.shared.platform.PlatformColumnVerticalScrollbar
import io.github.makeforge.clapi.ui.shared.state.tab.WebSocketTabPayload
import io.github.makeforge.clapi.ui.shared.theme.ClapiColors

@Composable
internal fun WebSocketSettingsPane(
    ws: WebSocketTabPayload,
    markDirty: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scrollState = rememberScrollState()
    Box(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(scrollState)
                .padding(start = 16.dp, top = 16.dp, bottom = 16.dp, end = 20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(
                text = "WebSocket Connection Settings",
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                color = ClapiColors.OnSurface,
            )

            LabeledCodeField(
                label = "Connection Timeout (ms or 'inherit')",
                value = ws.timeout ?: "inherit",
                onValueChange = { ws.timeout = it; markDirty() },
                modifier = Modifier.fillMaxWidth(0.5f),
                fieldTestTag = "websocket-settings-timeout",
            )

            LabeledCodeField(
                label = "Keep-Alive Ping Interval (ms or 'inherit')",
                value = ws.keepAliveInterval ?: "inherit",
                onValueChange = { ws.keepAliveInterval = it; markDirty() },
                modifier = Modifier.fillMaxWidth(0.5f),
                fieldTestTag = "websocket-settings-keepalive",
            )
        }
        PlatformColumnVerticalScrollbar(
            scrollState = scrollState,
            modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight(),
            testTag = "websocket-settings-scrollbar",
        )
    }
}

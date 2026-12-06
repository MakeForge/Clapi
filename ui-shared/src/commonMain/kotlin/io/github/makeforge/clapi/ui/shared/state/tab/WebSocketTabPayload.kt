package io.github.makeforge.clapi.ui.shared.state.tab

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.makeforge.clapi.core.model.RequestKind
import io.github.makeforge.clapi.core.model.WebSocketLogMessage
import io.github.makeforge.clapi.core.network.ConnectionState
import io.github.makeforge.clapi.ui.shared.state.MutableKeyValue
import io.github.makeforge.clapi.ui.shared.state.WebSocketEditorTab

/**
 * Ephemeral live runtime state for an open WebSocket tab (excluded from dirty tracking).
 */
class WebSocketRuntimeState {
    var connectionState by mutableStateOf(ConnectionState.DISCONNECTED)
    val logMessages = mutableStateListOf<WebSocketLogMessage>()

    fun appendLogMessage(message: WebSocketLogMessage) {
        if (logMessages.size >= MAX_WEBSOCKET_LOGS) {
            logMessages.removeRange(0, logMessages.size - MAX_WEBSOCKET_LOGS + 1)
        }
        logMessages.add(message)
    }

    companion object {
        const val MAX_WEBSOCKET_LOGS = 1_000
    }
}

/**
 * Exclusive per-tab state for WebSocket requests (`RequestKind.WEBSOCKET`).
 */
class WebSocketTabPayload(
    url: String = "ws://",
) : TabPayload, HasUrl, HasHeaders, HasVariables, HasAuth, HasScripts, HasMessageVariants {

    override val snapshotTag: String = "WEBSOCKET"
    override val requestKind: RequestKind = RequestKind.WEBSOCKET

    override var url by mutableStateOf(url.ifBlank { "ws://" })
    override val urlUndoStack: ArrayDeque<String> = ArrayDeque(32)

    var selectedTab by mutableStateOf(WebSocketEditorTab.MESSAGE)
    var timeout by mutableStateOf<String?>("inherit")
    var keepAliveInterval by mutableStateOf<String?>("inherit")
    var docs by mutableStateOf("")

    override val headers = mutableStateListOf<MutableKeyValue>()
    override val variables = mutableStateListOf<MutableKeyValue>()
    override val auth = AuthState()
    override val scripts = ScriptsState()
    override val messageVariants = MessageVariantsState()

    val runtime = WebSocketRuntimeState()

    override fun estimatedPayloadBytes(): Int =
        messageVariants.estimatedBytes() + docs.length + scripts.estimatedBytes()

    override fun dirtySnapshot(lightweight: Boolean): String = listOf(
        url,
        timeout.orEmpty(),
        keepAliveInterval.orEmpty(),
        fingerprintText(docs, lightweight),
        messageVariants.dirtySnapshot(lightweight),
        snapshotHeaders(headers),
        snapshotKeyValues(variables),
        auth.dirtySnapshot(),
        scripts.dirtySnapshot(lightweight),
    ).joinToString("#")
}

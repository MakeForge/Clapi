package io.github.makeforge.clapi.ui.shared.components.rabbitmq

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.makeforge.clapi.core.model.RabbitMqConnectionStatus
import io.github.makeforge.clapi.core.model.opencollection.RabbitMqConnectionConfig
import io.github.makeforge.clapi.core.model.opencollection.RabbitMqOperationMode
import io.github.makeforge.clapi.ui.shared.components.DenseDropdownMenuItem
import io.github.makeforge.clapi.ui.shared.components.DocsHelpButton
import io.github.makeforge.clapi.ui.shared.components.RabbitMqBadge
import io.github.makeforge.clapi.ui.shared.components.editor.CompactCodeField
import io.github.makeforge.clapi.ui.shared.components.editor.ConnectionActionButton
import io.github.makeforge.clapi.ui.shared.components.editor.ConnectionPillStatus
import io.github.makeforge.clapi.ui.shared.components.editor.ConnectionStatusPill
import io.github.makeforge.clapi.ui.shared.components.editor.EditorSaveButton
import io.github.makeforge.clapi.ui.shared.components.editor.RequestUrlField
import io.github.makeforge.clapi.ui.shared.components.handPointerHover
import io.github.makeforge.clapi.ui.shared.generated.resources.Res
import io.github.makeforge.clapi.ui.shared.generated.resources.ic_play_arrow
import io.github.makeforge.clapi.ui.shared.generated.resources.ic_send
import io.github.makeforge.clapi.ui.shared.generated.resources.ic_stop
import io.github.makeforge.clapi.ui.shared.i18n.Strings
import io.github.makeforge.clapi.ui.shared.platform.DocsLinks
import io.github.makeforge.clapi.ui.shared.state.AppState
import io.github.makeforge.clapi.ui.shared.state.RequestTabState
import io.github.makeforge.clapi.ui.shared.theme.ClapiColors

internal fun formatAmqpUrl(conn: RabbitMqConnectionConfig): String {
    val rawHost = conn.host.trim()
    if (rawHost.startsWith("amqp://", ignoreCase = true) || rawHost.startsWith("amqps://", ignoreCase = true)) {
        return rawHost
    }
    val scheme = if (conn.useTls) "amqps" else "amqp"
    val portPart = conn.port?.let { ":$it" } ?: ""
    val vhostPart = when {
        conn.vhost.isBlank() || conn.vhost == "/" -> "/"
        conn.vhost.startsWith("/") -> conn.vhost
        else -> "/${conn.vhost}"
    }
    return "$scheme://${rawHost.ifBlank { "localhost" }}$portPart$vhostPart"
}

internal fun parseAmqpUrlIntoConfig(raw: String, current: RabbitMqConnectionConfig): RabbitMqConnectionConfig {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return current.copy(host = "")
    val useTls = when {
        trimmed.startsWith("amqps://", ignoreCase = true) -> true
        trimmed.startsWith("amqp://", ignoreCase = true) -> false
        else -> current.useTls
    }
    val withoutScheme = trimmed
        .removePrefix("amqps://").removePrefix("AMQPS://")
        .removePrefix("amqp://").removePrefix("AMQP://")
    val slashIdx = withoutScheme.indexOf('/')
    val authority = if (slashIdx >= 0) withoutScheme.substring(0, slashIdx) else withoutScheme
    val vhost = if (slashIdx >= 0) {
        val path = withoutScheme.substring(slashIdx)
        path.ifBlank { "/" }
    } else {
        current.vhost.ifBlank { "/" }
    }
    val colonIdx = authority.lastIndexOf(':')
    val (host, port) = if (colonIdx > 0 && authority.substring(colonIdx + 1).toIntOrNull() != null) {
        authority.substring(0, colonIdx) to authority.substring(colonIdx + 1).toInt()
    } else {
        authority to current.port
    }
    return current.copy(host = host, port = port, vhost = vhost, useTls = useTls)
}

/**
 * Top address bar for RabbitMQ requests reusing shared [RequestUrlField],
 * [ConnectionStatusPill], [ConnectionActionButton], and [EditorSaveButton].
 */
@Composable
fun RabbitMqConnectionBar(
    tab: RequestTabState,
    state: AppState,
    onPrimaryAction: () -> Unit,
    onSave: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val rmq = tab.rabbitMqPayload ?: return
    var modeMenuOpen by remember { mutableStateOf(false) }
    val displayUrl = remember(rmq.connection) { formatAmqpUrl(rmq.connection) }
    var urlText by remember(tab.id) { mutableStateOf(displayUrl) }

    LaunchedEffect(displayUrl, rmq.connection) {
        if (parseAmqpUrlIntoConfig(urlText, rmq.connection) != rmq.connection) {
            urlText = displayUrl
        }
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(ClapiColors.Surface)
            .border(width = 1.dp, color = ClapiColors.Border)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .handPointerHover()
                    .clickable { modeMenuOpen = true }
                    .padding(horizontal = 4.dp, vertical = 4.dp)
                    .testTag("rabbitmq-mode-selector"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                RabbitMqBadge(modeBadge = rmq.mode.badge, compact = false)
                Text("▾", color = ClapiColors.OnSurfaceDim, fontSize = 11.sp)
            }
            DropdownMenu(expanded = modeMenuOpen, onDismissRequest = { modeMenuOpen = false }) {
                RabbitMqOperationMode.entries.forEach { mode ->
                    DenseDropdownMenuItem(
                        text = { Text("${mode.badge} — ${mode.value.replaceFirstChar { it.uppercase() }}") },
                        modifier = Modifier.testTag("rabbitmq-mode-option-${mode.value}"),
                        onClick = {
                            rmq.switchMode(mode)
                            tab.markDirty()
                            modeMenuOpen = false
                        },
                    )
                }
            }
        }

        RequestUrlField(
            value = urlText,
            onValueChange = { newVal ->
                urlText = newVal
                rmq.url = newVal
                rmq.connection = parseAmqpUrlIntoConfig(newVal, rmq.connection)
                tab.markDirty()
            },
            placeholder = "amqp://localhost:5672/ or amqps://…",
            state = state,
            tab = tab,
            undoStack = rmq.urlUndoStack,
            modifier = Modifier.weight(1f),
            inputTestTag = "rabbitmq-host-input",
        )

        if (rmq.mode == RabbitMqOperationMode.SUBSCRIBE) {
            ConnectionStatusPill(
                status = when (rmq.runtime.connectionStatus) {
                    RabbitMqConnectionStatus.CONNECTED -> ConnectionPillStatus.CONNECTED
                    RabbitMqConnectionStatus.CONNECTING -> ConnectionPillStatus.CONNECTING
                    RabbitMqConnectionStatus.DISCONNECTING -> ConnectionPillStatus.DISCONNECTING
                    RabbitMqConnectionStatus.ERROR -> ConnectionPillStatus.ERROR
                    RabbitMqConnectionStatus.DISCONNECTED -> ConnectionPillStatus.DISCONNECTED
                },
            )
        }

        val isSubscribed = rmq.mode == RabbitMqOperationMode.SUBSCRIBE &&
            (rmq.runtime.connectionStatus == RabbitMqConnectionStatus.CONNECTED ||
                rmq.runtime.connectionStatus == RabbitMqConnectionStatus.CONNECTING)
        val actionLabel = when (rmq.mode) {
            RabbitMqOperationMode.PUBLISH -> if (rmq.runtime.isExecuting) "Publishing…" else Strings.t("rabbitmq_publish")
            RabbitMqOperationMode.SUBSCRIBE -> if (isSubscribed) Strings.t("rabbitmq_unsubscribe") else Strings.t("rabbitmq_subscribe")
            RabbitMqOperationMode.RPC -> if (rmq.runtime.isExecuting) "Waiting…" else Strings.t("rabbitmq_send_rpc")
        }
        val accentColor = if (isSubscribed) ClapiColors.Error else ClapiColors.MethodRabbitMq
        val actionIcon = when {
            isSubscribed -> Res.drawable.ic_stop
            rmq.mode == RabbitMqOperationMode.SUBSCRIBE -> Res.drawable.ic_play_arrow
            else -> Res.drawable.ic_send
        }

        ConnectionActionButton(
            label = actionLabel,
            icon = actionIcon,
            accentColor = accentColor,
            enabled = !rmq.runtime.isExecuting,
            onClick = onPrimaryAction,
            testTag = "rabbitmq-primary-action",
        )

        EditorSaveButton(isLoading = rmq.runtime.isExecuting, onClick = onSave)

        DocsHelpButton(
            url = DocsLinks.rabbitmq,
            tooltip = "RabbitMQ documentation",
            tag = "rabbitmq-docs-button",
            size = 32.dp,
        )
    }
}

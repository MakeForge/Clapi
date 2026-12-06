package io.github.makeforge.clapi.ui.shared.components.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.makeforge.clapi.ui.shared.components.handPointerHover
import io.github.makeforge.clapi.ui.shared.generated.resources.Res
import io.github.makeforge.clapi.ui.shared.generated.resources.ic_save
import io.github.makeforge.clapi.ui.shared.generated.resources.ic_send
import io.github.makeforge.clapi.ui.shared.generated.resources.ic_stop
import io.github.makeforge.clapi.ui.shared.i18n.Strings
import io.github.makeforge.clapi.ui.shared.theme.ClapiColors
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.painterResource

/**
 * Shared Send / Stop primary action button reused by HTTP, gRPC, and GraphQL bars.
 */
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
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isHovered by interactionSource.collectIsHoveredAsState()

    if (isLoading) {
        Box(
            modifier = modifier
                .widthIn(min = 80.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(if (isHovered) ClapiColors.Error.copy(alpha = 0.85f) else ClapiColors.Error)
                .hoverable(interactionSource)
                .handPointerHover()
                .clickable(onClick = onCancel)
                .padding(horizontal = 16.dp, vertical = 8.dp)
                .testTag(stopTestTag),
            contentAlignment = Alignment.Center,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Icon(
                    painter = painterResource(Res.drawable.ic_stop),
                    contentDescription = Strings.t("stop_request"),
                    tint = ClapiColors.OnPrimary,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = Strings.t("stop"),
                    color = ClapiColors.OnPrimary,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 14.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Clip,
                )
            }
        }
    } else {
        Box(
            modifier = modifier
                .widthIn(min = 80.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(if (isHovered) accentColor.copy(alpha = 0.88f) else accentColor)
                .hoverable(interactionSource)
                .handPointerHover()
                .clickable(onClick = onSend)
                .padding(horizontal = 14.dp, vertical = 8.dp)
                .testTag(sendTestTag),
            contentAlignment = Alignment.Center,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = sendLabel,
                    color = ClapiColors.OnPrimary,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 14.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Clip,
                )
                Icon(
                    painter = painterResource(Res.drawable.ic_send),
                    contentDescription = null,
                    tint = ClapiColors.OnPrimary,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
    }
}

/**
 * Shared Save button reused across HTTP, gRPC, GraphQL, WebSocket, and RabbitMQ address bars.
 */
@Composable
fun EditorSaveButton(
    isLoading: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    testTag: String = "save-button",
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isHovered by interactionSource.collectIsHoveredAsState()

    Box(
        modifier = modifier
            .testTag(testTag)
            .widthIn(min = 56.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(if (isHovered && !isLoading) ClapiColors.SurfaceHigh else ClapiColors.SurfaceContainer)
            .hoverable(interactionSource)
            .handPointerHover(!isLoading)
            .clickable(enabled = !isLoading, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = Strings.save,
                color = ClapiColors.OnSurface,
                fontWeight = FontWeight.SemiBold,
                fontSize = 14.sp,
                maxLines = 1,
                overflow = TextOverflow.Clip,
            )
            Icon(
                painter = painterResource(Res.drawable.ic_save),
                contentDescription = null,
                tint = ClapiColors.OnSurface,
                modifier = Modifier.size(15.dp),
            )
        }
    }
}

/**
 * Shared outlined-tint action button used for Connect/Disconnect and Publish/Subscribe/Send RPC.
 */
@Composable
fun ConnectionActionButton(
    label: String,
    icon: DrawableResource,
    accentColor: Color,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    testTag: String? = null,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isHovered by interactionSource.collectIsHoveredAsState()
    val bgAlpha = if (isHovered && enabled) 0.24f else 0.15f

    Row(
        modifier = modifier
            .let { if (testTag != null) it.testTag(testTag) else it }
            .clip(RoundedCornerShape(8.dp))
            .background(accentColor.copy(alpha = bgAlpha))
            .border(1.dp, accentColor.copy(alpha = 0.4f), RoundedCornerShape(8.dp))
            .hoverable(interactionSource)
            .handPointerHover(enabled)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(
            painter = painterResource(icon),
            contentDescription = label,
            tint = accentColor,
            modifier = Modifier.size(16.dp),
        )
        Text(
            text = label,
            color = accentColor,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
    }
}

enum class ConnectionPillStatus {
    CONNECTED,
    CONNECTING,
    DISCONNECTING,
    DISCONNECTED,
    ERROR,
}

/**
 * Shared live connection status indicator pill for WebSocket and RabbitMQ address bars.
 */
@Composable
fun ConnectionStatusPill(
    status: ConnectionPillStatus,
    modifier: Modifier = Modifier,
    testTag: String? = null,
) {
    val (statusLabel, statusColor) = when (status) {
        ConnectionPillStatus.CONNECTED -> Strings.connected to ClapiColors.StatusSuccess
        ConnectionPillStatus.CONNECTING -> Strings.connecting to ClapiColors.StatusWarning
        ConnectionPillStatus.DISCONNECTING -> Strings.t("disconnecting") to ClapiColors.StatusWarning
        ConnectionPillStatus.DISCONNECTED -> Strings.disconnected to ClapiColors.OnSurfaceDim
        ConnectionPillStatus.ERROR -> Strings.error to ClapiColors.Error
    }

    Row(
        modifier = modifier
            .let { if (testTag != null) it.testTag(testTag) else it }
            .clip(RoundedCornerShape(12.dp))
            .background(statusColor.copy(alpha = 0.12f))
            .border(1.dp, statusColor.copy(alpha = 0.30f), RoundedCornerShape(12.dp))
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            modifier = Modifier
                .size(7.dp)
                .clip(CircleShape)
                .background(statusColor),
        )
        Text(
            text = statusLabel,
            color = statusColor,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
        )
    }
}

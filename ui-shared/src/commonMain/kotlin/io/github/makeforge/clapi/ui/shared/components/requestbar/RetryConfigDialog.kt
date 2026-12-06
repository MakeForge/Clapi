package io.github.makeforge.clapi.ui.shared.components.requestbar

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import io.github.makeforge.clapi.ui.shared.components.DialogTitleBar
import io.github.makeforge.clapi.ui.shared.components.draggableDialogBackdrop
import io.github.makeforge.clapi.ui.shared.components.draggableDialogCard
import io.github.makeforge.clapi.ui.shared.components.handPointerHover
import io.github.makeforge.clapi.ui.shared.components.rememberDraggableDialogState
import io.github.makeforge.clapi.ui.shared.generated.resources.Res
import io.github.makeforge.clapi.ui.shared.generated.resources.ic_refresh
import io.github.makeforge.clapi.ui.shared.i18n.Strings
import io.github.makeforge.clapi.ui.shared.shortcuts.AppHotkeys
import io.github.makeforge.clapi.ui.shared.shortcuts.hotkeys
import io.github.makeforge.clapi.ui.shared.theme.ClapiColors
import org.jetbrains.compose.resources.painterResource

@Composable
fun RetryConfigButton(
    retryEnabled: Boolean,
    retryCount: Int,
    retryDelayMs: Long,
    isLoading: Boolean,
    onRetryEnabledChanged: (Boolean) -> Unit,
    onRetryCountChanged: (Int) -> Unit,
    onRetryDelayChanged: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isHovered by interactionSource.collectIsHoveredAsState()
    var showDialog by remember { mutableStateOf(false) }
    val dragState = rememberDraggableDialogState()

    var localRetryEnabled by remember(showDialog, retryEnabled) { mutableStateOf(retryEnabled) }
    var localRetryCount by remember(showDialog, retryCount) { mutableStateOf(retryCount.toString()) }
    var localRetryDelayMs by remember(showDialog, retryDelayMs) { mutableStateOf(retryDelayMs.toString()) }

    Box(modifier = modifier) {
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .background(if (isHovered) ClapiColors.SurfaceHigh else ClapiColors.SurfaceContainer)
                .hoverable(interactionSource)
                .handPointerHover(!isLoading)
                .clickable(enabled = !isLoading) { showDialog = true }
                .padding(horizontal = 7.dp, vertical = 8.dp)
                .testTag("retry-menu-button"),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                painter = painterResource(Res.drawable.ic_refresh),
                contentDescription = if (retryEnabled) {
                    "${Strings.retry} ($retryCount, ${retryDelayMs}ms)"
                } else {
                    Strings.retry
                },
                tint = ClapiColors.OnSurface,
                modifier = Modifier.size(15.dp),
            )
        }

        if (showDialog) {
            Dialog(onDismissRequest = { showDialog = false }) {
                Box(
                    modifier = Modifier.draggableDialogBackdrop(dragState, onDismiss = { showDialog = false }),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(
                        modifier = Modifier
                            .draggableDialogCard(dragState, cornerRadius = 12.dp)
                            .widthIn(min = 420.dp, max = 560.dp)
                            .hotkeys {
                                on(AppHotkeys.Escape) { showDialog = false }
                            }
                            .testTag("retry-config-dialog"),
                    ) {
                        DialogTitleBar(
                            title = Strings.retry,
                            onClose = { showDialog = false },
                            onDrag = dragState::onDrag,
                        )

                        Column(
                            modifier = Modifier.padding(20.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(
                                    checked = localRetryEnabled,
                                    onCheckedChange = { localRetryEnabled = it },
                                    modifier = Modifier.testTag("retry-enabled-checkbox"),
                                )
                                Text(Strings.t("retry_enable"), color = ClapiColors.OnSurface)
                            }

                            OutlinedTextField(
                                value = localRetryCount,
                                onValueChange = { localRetryCount = it.filter { ch -> ch.isDigit() } },
                                singleLine = true,
                                enabled = localRetryEnabled,
                                label = { Text(Strings.t("attempts")) },
                                modifier = Modifier.fillMaxWidth().testTag("retry-attempts-input"),
                            )

                            OutlinedTextField(
                                value = localRetryDelayMs,
                                onValueChange = { localRetryDelayMs = it.filter { ch -> ch.isDigit() } },
                                singleLine = true,
                                enabled = localRetryEnabled,
                                label = { Text("${Strings.t("delay")} (ms)") },
                                modifier = Modifier.fillMaxWidth().testTag("retry-delay-input"),
                            )

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.End,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(ClapiColors.SurfaceContainer)
                                        .handPointerHover()
                                        .clickable { showDialog = false }
                                        .padding(horizontal = 14.dp, vertical = 8.dp)
                                        .testTag("retry-config-cancel"),
                                ) {
                                    Text(Strings.cancel, color = ClapiColors.OnSurface, fontWeight = FontWeight.Medium)
                                }

                                Spacer(Modifier.width(8.dp))

                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(ClapiColors.Primary)
                                        .handPointerHover()
                                        .clickable {
                                            val attempts = localRetryCount.toIntOrNull()?.coerceAtLeast(1) ?: retryCount
                                            val delayMs = localRetryDelayMs.toLongOrNull()?.coerceAtLeast(0L) ?: retryDelayMs
                                            onRetryEnabledChanged(localRetryEnabled)
                                            onRetryCountChanged(attempts)
                                            onRetryDelayChanged(delayMs)
                                            showDialog = false
                                        }
                                        .padding(horizontal = 14.dp, vertical = 8.dp)
                                        .testTag("retry-config-save"),
                                ) {
                                    Text(Strings.save, color = ClapiColors.OnPrimary, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

package io.github.makeforge.clapi.ui.shared.components.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Icon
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
import androidx.compose.ui.unit.sp
import io.github.makeforge.clapi.ui.shared.components.CodeEditor
import io.github.makeforge.clapi.ui.shared.components.DenseDropdownMenuItem
import io.github.makeforge.clapi.ui.shared.components.SyntaxLanguage
import io.github.makeforge.clapi.ui.shared.components.handPointerHover
import io.github.makeforge.clapi.ui.shared.generated.resources.Res
import io.github.makeforge.clapi.ui.shared.generated.resources.ic_arrow_drop_down
import io.github.makeforge.clapi.ui.shared.generated.resources.ic_send
import io.github.makeforge.clapi.ui.shared.i18n.Strings
import io.github.makeforge.clapi.ui.shared.state.MessagePayloadFormat
import io.github.makeforge.clapi.ui.shared.state.tab.MessageVariantsState
import io.github.makeforge.clapi.ui.shared.theme.ClapiColors
import kotlinx.serialization.ExperimentalSerializationApi
import org.jetbrains.compose.resources.painterResource

fun MessagePayloadFormat.toSyntaxLanguage(): SyntaxLanguage = when (this) {
    MessagePayloadFormat.JSON -> SyntaxLanguage.JSON
    MessagePayloadFormat.XML -> SyntaxLanguage.XML
    MessagePayloadFormat.TEXT, MessagePayloadFormat.BINARY -> SyntaxLanguage.PLAIN
}

/**
 * Protocol-agnostic message payload composer with variant tabs, format selector, and
 * optional Send button. Reused cleanly by both WebSocket (`testTagPrefix = "websocket"`)
 * and RabbitMQ (`testTagPrefix = "rabbitmq"`), eliminating WebSocket state/tag coupling.
 */
@OptIn(ExperimentalSerializationApi::class)
@Composable
fun PayloadMessagePane(
    variantsState: MessageVariantsState,
    onDirty: () -> Unit,
    testTagPrefix: String,
    modifier: Modifier = Modifier,
    showSendButton: Boolean = false,
    sendEnabled: Boolean = false,
    showCursorPosition: Boolean = false,
    onSend: () -> Unit = {},
) {
    var renamingVariantIndex by remember { mutableStateOf<Int?>(null) }

    renamingVariantIndex?.let { idx ->
        val currentTitle = variantsState.variants.getOrNull(idx)?.title.orEmpty()
        var newTitle by remember(idx) { mutableStateOf(currentTitle) }

        RenameVariantDialog(
            title = Strings.t("rename_message_variant"),
            value = newTitle,
            onValueChange = { newTitle = it },
            onDismiss = { renamingVariantIndex = null },
            onConfirm = {
                if (variantsState.renameVariant(idx, newTitle)) {
                    onDirty()
                }
                renamingVariantIndex = null
            },
        )
    }

    Column(modifier = modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MessageVariantStrip(
                variants = variantsState.variants.map { VariantChipItem(it.title) },
                activeIndex = variantsState.activeVariantIndex,
                onSelect = { variantsState.selectVariant(it) },
                onAdd = {
                    variantsState.addDefaultOrNextVariant()
                    onDirty()
                },
                onRenameRequest = { renamingVariantIndex = it },
                onDelete = { idx ->
                    if (variantsState.deleteVariant(idx)) {
                        onDirty()
                    }
                },
                testTagPrefix = testTagPrefix,
                modifier = Modifier.weight(1f),
            )

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PayloadFormatDropdown(
                    currentFormat = variantsState.effectiveFormat,
                    onFormatSelected = { format ->
                        variantsState.effectiveFormat = format
                        onDirty()
                    },
                    testTag = "$testTagPrefix-format-selector",
                )

                if (showSendButton) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(if (sendEnabled) ClapiColors.Primary else ClapiColors.Primary.copy(alpha = 0.35f))
                            .handPointerHover(sendEnabled)
                            .clickable(enabled = sendEnabled, onClick = onSend)
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                            .testTag("$testTagPrefix-send-button"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            painter = painterResource(Res.drawable.ic_send),
                            contentDescription = Strings.send,
                            tint = ClapiColors.OnPrimary,
                            modifier = Modifier.size(14.dp),
                        )
                        Text(
                            text = Strings.t("websocket_send"),
                            color = ClapiColors.OnPrimary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }
        }

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .border(1.dp, ClapiColors.Border, RoundedCornerShape(4.dp)),
        ) {
            CodeEditor(
                text = variantsState.effectivePayload,
                onTextChange = {
                    variantsState.effectivePayload = it
                    onDirty()
                },
                language = variantsState.effectiveFormat.toSyntaxLanguage(),
                modifier = Modifier.fillMaxSize(),
                showCursorPosition = showCursorPosition,
                placeholder = Strings.t("compose_outgoing_payload"),
                testTagPrefix = "$testTagPrefix-message-editor",
            )
        }
    }
}

@Composable
private fun PayloadFormatDropdown(
    currentFormat: MessagePayloadFormat,
    onFormatSelected: (MessagePayloadFormat) -> Unit,
    testTag: String,
    modifier: Modifier = Modifier,
) {
    var expanded by remember { mutableStateOf(false) }

    Box(modifier = modifier) {
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(6.dp))
                .background(ClapiColors.SurfaceContainer)
                .border(1.dp, ClapiColors.Border, RoundedCornerShape(6.dp))
                .handPointerHover()
                .clickable { expanded = true }
                .padding(horizontal = 8.dp, vertical = 4.dp)
                .testTag(testTag),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = currentFormat.name,
                color = ClapiColors.OnSurface,
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
            )
            Icon(
                painter = painterResource(Res.drawable.ic_arrow_drop_down),
                contentDescription = null,
                tint = ClapiColors.OnSurfaceDim,
                modifier = Modifier.size(14.dp),
            )
        }

        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
        ) {
            MessagePayloadFormat.entries.forEach { format ->
                DenseDropdownMenuItem(
                    text = {
                        Text(
                            text = format.name,
                            fontSize = 12.sp,
                            fontWeight = if (format == currentFormat) FontWeight.Bold else FontWeight.Normal,
                        )
                    },
                    onClick = {
                        onFormatSelected(format)
                        expanded = false
                    },
                )
            }
        }
    }
}

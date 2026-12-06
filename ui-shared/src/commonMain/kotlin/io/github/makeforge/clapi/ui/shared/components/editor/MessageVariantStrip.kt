package io.github.makeforge.clapi.ui.shared.components.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import io.github.makeforge.clapi.ui.shared.components.DialogBasicTextField
import io.github.makeforge.clapi.ui.shared.components.DialogTitleBar
import io.github.makeforge.clapi.ui.shared.components.draggableDialogBackdrop
import io.github.makeforge.clapi.ui.shared.components.draggableDialogCard
import io.github.makeforge.clapi.ui.shared.components.handPointerHover
import io.github.makeforge.clapi.ui.shared.components.rememberDraggableDialogState
import io.github.makeforge.clapi.ui.shared.generated.resources.Res
import io.github.makeforge.clapi.ui.shared.generated.resources.ic_add
import io.github.makeforge.clapi.ui.shared.generated.resources.ic_delete
import io.github.makeforge.clapi.ui.shared.generated.resources.ic_edit
import io.github.makeforge.clapi.ui.shared.i18n.Strings
import io.github.makeforge.clapi.ui.shared.shortcuts.AppHotkeys
import io.github.makeforge.clapi.ui.shared.shortcuts.hotkeys
import io.github.makeforge.clapi.ui.shared.theme.ClapiColors
import io.github.makeforge.clapi.ui.shared.theme.CodeFontFamily
import org.jetbrains.compose.resources.painterResource

data class VariantChipItem(val title: String)

/**
 * Unified horizontal variant chip strip reused by GraphQL, WebSocket, and RabbitMQ editors.
 */
@Composable
fun MessageVariantStrip(
    variants: List<VariantChipItem>,
    activeIndex: Int,
    onSelect: (Int) -> Unit,
    onAdd: () -> Unit,
    onRenameRequest: (Int) -> Unit,
    onDelete: (Int) -> Unit,
    testTagPrefix: String,
    modifier: Modifier = Modifier,
    leadingLabel: String? = null,
    showEmptyDefaultChip: Boolean = false,
) {
    Row(
        modifier = modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leadingLabel != null) {
            Text(
                text = leadingLabel,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                color = ClapiColors.OnSurfaceDim,
            )
        }

        if (variants.isEmpty()) {
            if (showEmptyDefaultChip) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(ClapiColors.Primary.copy(alpha = 0.15f))
                        .border(1.dp, ClapiColors.Primary.copy(alpha = 0.5f), RoundedCornerShape(6.dp))
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = Strings.t("default_label"),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = ClapiColors.Primary,
                    )
                }
                Icon(
                    painter = painterResource(Res.drawable.ic_add),
                    contentDescription = Strings.t("add_variant"),
                    tint = ClapiColors.Primary,
                    modifier = Modifier
                        .size(20.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .handPointerHover()
                        .clickable(onClick = onAdd)
                        .testTag("$testTagPrefix-add-variant"),
                )
            } else {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(ClapiColors.SurfaceContainer)
                        .handPointerHover()
                        .clickable(onClick = onAdd)
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                        .testTag("$testTagPrefix-add-variant"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        painter = painterResource(Res.drawable.ic_add),
                        contentDescription = Strings.t("add_variant"),
                        tint = ClapiColors.Primary,
                        modifier = Modifier.size(14.dp),
                    )
                    Text(
                        text = Strings.t("add_variant"),
                        fontSize = 11.sp,
                        color = ClapiColors.Primary,
                    )
                }
            }
        } else {
            variants.forEachIndexed { index, variant ->
                val isActive = index == activeIndex
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(if (isActive) ClapiColors.Primary.copy(alpha = 0.15f) else ClapiColors.SurfaceContainer)
                        .border(
                            1.dp,
                            if (isActive) ClapiColors.Primary.copy(alpha = 0.5f) else ClapiColors.Border,
                            RoundedCornerShape(6.dp),
                        )
                        .handPointerHover()
                        .clickable { onSelect(index) }
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                        .testTag("$testTagPrefix-variant-chip-$index"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = variant.title,
                        fontSize = 11.sp,
                        fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (isActive) ClapiColors.Primary else ClapiColors.OnSurface,
                    )

                    Icon(
                        painter = painterResource(Res.drawable.ic_edit),
                        contentDescription = Strings.rename,
                        tint = ClapiColors.OnSurfaceDim,
                        modifier = Modifier
                            .size(12.dp)
                            .handPointerHover()
                            .clickable { onRenameRequest(index) }
                            .testTag("$testTagPrefix-rename-variant-$index"),
                    )

                    if (variants.size > 1) {
                        Icon(
                            painter = painterResource(Res.drawable.ic_delete),
                            contentDescription = Strings.delete,
                            tint = ClapiColors.OnSurfaceDim,
                            modifier = Modifier
                                .size(12.dp)
                                .handPointerHover()
                                .clickable { onDelete(index) }
                                .testTag("$testTagPrefix-delete-variant-$index"),
                        )
                    }
                }
            }

            Icon(
                painter = painterResource(Res.drawable.ic_add),
                contentDescription = Strings.t("add_variant"),
                tint = ClapiColors.Primary,
                modifier = Modifier
                    .size(20.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .handPointerHover()
                    .clickable(onClick = onAdd)
                    .testTag("$testTagPrefix-add-variant"),
            )
        }
    }
}

/**
 * Shared draggable rename dialog supporting Escape to dismiss and Save hotkey to confirm.
 * Reused across GraphQL, WebSocket, and RabbitMQ variant editors.
 */
@Composable
fun RenameVariantDialog(
    title: String,
    value: String,
    onValueChange: (String) -> Unit,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
    modifier: Modifier = Modifier,
    inputTestTag: String = "rename-variant-dialog-input",
    confirmTestTag: String = "rename-variant-dialog-confirm",
) {
    val dragState = rememberDraggableDialogState()

    Dialog(onDismissRequest = onDismiss) {
        Box(
            modifier = Modifier.draggableDialogBackdrop(dragState, onDismiss = onDismiss),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier = modifier
                    .draggableDialogCard(dragState, cornerRadius = 12.dp)
                    .widthIn(min = 320.dp, max = 480.dp)
                    .hotkeys {
                        on(AppHotkeys.Save) { onConfirm() }
                        on(AppHotkeys.Escape) { onDismiss() }
                    },
            ) {
                DialogTitleBar(
                    title = title,
                    onClose = onDismiss,
                    onDrag = dragState::onDrag,
                )

                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    DialogBasicTextField(
                        value = value,
                        onValueChange = onValueChange,
                        singleLine = true,
                        textStyle = TextStyle(color = ClapiColors.OnSurface, fontSize = 13.sp, fontFamily = CodeFontFamily),
                        cursorBrush = SolidColor(ClapiColors.Primary),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(4.dp))
                            .background(ClapiColors.SurfaceContainer)
                            .border(1.dp, ClapiColors.Border, RoundedCornerShape(4.dp))
                            .padding(horizontal = 8.dp, vertical = 6.dp)
                            .testTag(inputTestTag),
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                    ) {
                        Text(
                            text = Strings.cancel,
                            color = ClapiColors.OnSurfaceVariant,
                            fontSize = 13.sp,
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .handPointerHover()
                                .clickable { onDismiss() }
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                        )
                        Text(
                            text = Strings.save,
                            color = ClapiColors.OnPrimary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .background(ClapiColors.Primary)
                                .handPointerHover()
                                .clickable { onConfirm() }
                                .padding(horizontal = 12.dp, vertical = 6.dp)
                                .testTag(confirmTestTag),
                        )
                    }
                }
            }
        }
    }
}

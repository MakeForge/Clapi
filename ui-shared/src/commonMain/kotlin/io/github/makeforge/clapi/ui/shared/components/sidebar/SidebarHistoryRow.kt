// Modified by MakeForge (2026)
package io.github.makeforge.clapi.ui.shared.components.sidebar

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.makeforge.clapi.core.model.ExecutionHistoryDetail
import io.github.makeforge.clapi.core.model.ExecutionHistoryIndexEntry
import io.github.makeforge.clapi.core.model.HistoryExecutionSource
import io.github.makeforge.clapi.core.model.HistoryOutcome
import io.github.makeforge.clapi.ui.shared.components.DenseDropdownMenuItem
import io.github.makeforge.clapi.ui.shared.components.IconButtonWithTooltip
import io.github.makeforge.clapi.ui.shared.components.MethodBadge
import io.github.makeforge.clapi.ui.shared.components.handPointerHover
import io.github.makeforge.clapi.ui.shared.components.sharedSidebarTooltipState
import io.github.makeforge.clapi.ui.shared.generated.resources.Res
import io.github.makeforge.clapi.ui.shared.generated.resources.ic_more_vert
import io.github.makeforge.clapi.ui.shared.i18n.Strings
import io.github.makeforge.clapi.ui.shared.platform.formatTimestamp
import io.github.makeforge.clapi.ui.shared.state.AppState
import io.github.makeforge.clapi.ui.shared.state.DeletedHistorySnapshot
import io.github.makeforge.clapi.ui.shared.state.HistoryItem
import io.github.makeforge.clapi.ui.shared.state.UndoableWorkspaceActions
import io.github.makeforge.clapi.ui.shared.theme.ClapiColors
import io.github.makeforge.clapi.ui.shared.theme.CodeFontFamily
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.painterResource

@Composable
@OptIn(ExperimentalFoundationApi::class, ExperimentalComposeUiApi::class)
internal fun ExecutionHistoryRow(
    state: AppState,
    entry: ExecutionHistoryIndexEntry,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isHovered by interactionSource.collectIsHoveredAsState()
    var showMenu by remember { mutableStateOf(false) }
    var menuOffset by remember { mutableStateOf(DpOffset.Zero) }
    var rowCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
    var menuAnchorCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
    val density = LocalDensity.current
    val tooltipIndentPx = with(density) { 28.dp.roundToPx() }
    val scope = rememberCoroutineScope()

    val legacyCompatibleTag = if (entry.executionId.startsWith("legacy-inline-")) {
        "history-row-${entry.originRequestId ?: entry.executionId}"
    } else {
        "history-row-${entry.executionId}"
    }
    val legacyCompatibleActionsTag = if (entry.executionId.startsWith("legacy-inline-")) {
        "history-actions-${entry.originRequestId ?: entry.executionId}"
    } else {
        "history-actions-${entry.executionId}"
    }

    LaunchedEffect(isHovered) {
        val tooltipId = "history-${entry.executionId}"
        if (isHovered) {
            val statusPart = entry.statusCode?.toString() ?: entry.statusText.ifBlank { "" }
            val detail = listOfNotNull(
                entry.name.takeIf { it.isNotBlank() },
                entry.sanitizedUrl.takeIf { it.isNotBlank() },
                statusPart.takeIf { it.isNotBlank() },
            ).joinToString("  ")
            sharedSidebarTooltipState.onHoverEnter(tooltipId, detail)
        } else {
            sharedSidebarTooltipState.onHoverExit(tooltipId)
        }
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(6.dp))
            .background(if (isHovered) ClapiColors.HoverOverlay else Color.Transparent)
            .onGloballyPositioned { coordinates ->
                rowCoords = coordinates
                if (sharedSidebarTooltipState.hoveredItemId == "history-${entry.executionId}") {
                    val position = coordinates.positionInRoot()
                    sharedSidebarTooltipState.updateHoverPosition(
                        rowRootY = position.y.toInt(),
                        rowHeightPx = coordinates.size.height,
                        indentXPx = tooltipIndentPx,
                    )
                }
            }
            .hoverable(interactionSource)
            .handPointerHover()
            .onPointerEvent(PointerEventType.Press) {
                if (it.buttons.isSecondaryPressed) {
                    menuOffset = computeContextMenuOffset(
                        event = it,
                        sourceCoordinates = rowCoords,
                        anchorCoordinates = menuAnchorCoords,
                        density = density,
                    )
                    showMenu = true
                }
            }
            .clickable(onClick = onClick)
            .testTag(legacyCompatibleTag)
            .padding(start = 28.dp, end = 6.dp, top = 5.dp, bottom = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        MethodBadge(entry.method, compact = true)
        Text(
            text = entry.name.ifBlank { entry.sanitizedUrl },
            style = MaterialTheme.typography.bodySmall,
            color = ClapiColors.OnSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (entry.source != HistoryExecutionSource.UI) {
            val sourceLabel = when (entry.source) {
                HistoryExecutionSource.MCP -> Strings.t("history_snapshot_source_mcp")
                HistoryExecutionSource.TEST_SUITE -> Strings.t("history_snapshot_source_suite")
                HistoryExecutionSource.UI -> ""
            }
            Text(
                text = sourceLabel,
                fontSize = 9.sp,
                fontWeight = FontWeight.Medium,
                color = ClapiColors.Secondary,
                modifier = Modifier
                    .clip(RoundedCornerShape(3.dp))
                    .background(ClapiColors.Secondary.copy(alpha = 0.14f))
                    .padding(horizontal = 4.dp, vertical = 1.dp),
            )
        }
        HistoryStatusPill(entry = entry)
        Text(
            text = formatTimestamp(entry.executedAtEpochMs),
            style = MaterialTheme.typography.bodySmall,
            color = ClapiColors.OnSurfaceDim,
            fontSize = 10.sp,
        )
        Box(modifier = Modifier.onGloballyPositioned { menuAnchorCoords = it }) {
            IconButtonWithTooltip(
                onClick = {
                    menuOffset = DpOffset.Zero
                    showMenu = true
                },
                tooltip = Strings.t("history_actions"),
                modifier = Modifier.size(20.dp).testTag(legacyCompatibleActionsTag),
            ) {
                Icon(
                    painter = painterResource(Res.drawable.ic_more_vert),
                    contentDescription = Strings.t("history_actions"),
                    tint = ClapiColors.OnSurfaceDim,
                    modifier = Modifier.size(14.dp),
                )
            }
            DropdownMenu(
                expanded = showMenu,
                onDismissRequest = { showMenu = false },
                offset = menuOffset,
            ) {
                DenseDropdownMenuItem(
                    text = { Text(Strings.historyOpenSnapshot) },
                    onClick = {
                        showMenu = false
                        onClick()
                    },
                )
                if (!entry.isAdHoc && entry.originRequestId != null) {
                    DenseDropdownMenuItem(
                        text = { Text(Strings.t("open_in_sidebar")) },
                        onClick = {
                            showMenu = false
                            state.revealRequestInSidebar(entry.originRequestId!!)
                        },
                    )
                }
                DenseDropdownMenuItem(
                    text = { Text(Strings.historySaveToCollection) },
                    onClick = {
                        showMenu = false
                        scope.launch {
                            val detail = state.executionHistoryStore.getDetail(entry.executionId)
                                ?: ExecutionHistoryDetail(index = entry)
                            state.saveHistorySnapshotAsNewRequest(detail)
                        }
                    },
                )
                DenseDropdownMenuItem(
                    text = { Text(Strings.t("remove_from_history")) },
                    onClick = {
                        showMenu = false
                        if (entry.executionId.startsWith("legacy-inline-") && entry.originRequestId != null) {
                            val snapshots = state.historyItems.mapIndexedNotNull { idx, item ->
                                if (item.requestId == entry.originRequestId) DeletedHistorySnapshot(item, idx) else null
                            }
                            state.removeHistoryItem(entry.originRequestId!!)
                            UndoableWorkspaceActions.showDeletedHistorySnackbar(state, snapshots)
                        } else {
                            scope.launch {
                                val detail = state.executionHistoryStore.getDetail(entry.executionId)
                                state.deleteExecutionHistoryEntry(entry.executionId)
                                UndoableWorkspaceActions.showDeletedExecutionHistorySnackbar(
                                    state = state,
                                    entry = entry,
                                    payload = detail?.payload,
                                )
                            }
                        }
                    },
                )
            }
        }
    }
}

@Composable
internal fun HistoryStatusPill(
    entry: ExecutionHistoryIndexEntry,
    modifier: Modifier = Modifier,
) {
    val label = when {
        entry.outcome == HistoryOutcome.CANCELLED -> "CAN"
        entry.outcome == HistoryOutcome.NETWORK_ERROR -> "ERR"
        entry.statusCode != null -> entry.statusCode.toString()
        else -> return
    }
    val color = historyOutcomeColor(entry.outcome)
    Text(
        text = label,
        fontSize = 9.sp,
        fontWeight = FontWeight.Bold,
        fontFamily = CodeFontFamily,
        color = color,
        modifier = modifier
            .clip(RoundedCornerShape(3.dp))
            .background(color.copy(alpha = 0.14f))
            .padding(horizontal = 4.dp, vertical = 1.dp),
    )
}

@Composable
internal fun historyOutcomeColor(outcome: HistoryOutcome): Color = when (outcome) {
    HistoryOutcome.SUCCESS -> ClapiColors.StatusSuccess
    HistoryOutcome.REDIRECT -> ClapiColors.StatusWarning
    HistoryOutcome.CLIENT_ERROR -> ClapiColors.StatusWarning
    HistoryOutcome.SERVER_ERROR -> ClapiColors.Error
    HistoryOutcome.NETWORK_ERROR -> ClapiColors.Error
    HistoryOutcome.CANCELLED -> ClapiColors.OnSurfaceDim
}

/** Legacy row composable retained for backward compatibility with existing sidebar callers. */
@Composable
internal fun HistoryRow(
    state: AppState,
    item: HistoryItem,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val bridged = remember(item) {
        ExecutionHistoryIndexEntry(
            executionId = "legacy-inline-${item.requestId}-${item.timestamp}",
            originRequestId = item.requestId,
            isAdHoc = false,
            collectionId = item.collectionId,
            folderPath = item.folderPath,
            source = HistoryExecutionSource.UI,
            method = item.method,
            name = item.name,
            sanitizedUrl = item.url,
            executedAtEpochMs = item.timestamp,
            statusCode = null,
            outcome = HistoryOutcome.SUCCESS,
            hasPayload = false,
        )
    }
    ExecutionHistoryRow(state = state, entry = bridged, onClick = onClick, modifier = modifier)
}

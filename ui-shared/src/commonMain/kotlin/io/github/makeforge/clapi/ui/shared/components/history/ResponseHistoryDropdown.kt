// Modified by MakeForge (2026)
package io.github.makeforge.clapi.ui.shared.components.history

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.HorizontalDivider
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
import io.github.makeforge.clapi.core.model.ExecutionHistoryIndexEntry
import io.github.makeforge.clapi.core.model.HistoryExecutionSource
import io.github.makeforge.clapi.ui.shared.components.IconButtonWithTooltip
import io.github.makeforge.clapi.ui.shared.components.handPointerHover
import io.github.makeforge.clapi.ui.shared.components.sidebar.HistoryStatusPill
import io.github.makeforge.clapi.ui.shared.generated.resources.Res
import io.github.makeforge.clapi.ui.shared.generated.resources.ic_history
import io.github.makeforge.clapi.ui.shared.i18n.Strings
import io.github.makeforge.clapi.ui.shared.platform.formatTimestamp
import io.github.makeforge.clapi.ui.shared.state.AppState
import io.github.makeforge.clapi.ui.shared.theme.ClapiColors
import io.github.makeforge.clapi.ui.shared.theme.CodeFontFamily
import org.jetbrains.compose.resources.painterResource

/**
 * Per-request execution history icon button and dropdown menu placed directly adjacent to the
 * response pane overflow ("...") actions button.
 */
@Composable
fun ResponseHistoryDropdownButton(
    requestId: String,
    state: AppState,
    modifier: Modifier = Modifier,
) {
    var expanded by remember { mutableStateOf(false) }
    val entries = state.historyEntriesForRequest(requestId)
    val tooltip = if (entries.isNotEmpty()) {
        "${Strings.historyRequestTooltip} (${entries.size})"
    } else {
        Strings.historyRequestTooltip
    }

    Box(modifier = modifier) {
        IconButtonWithTooltip(
            tooltip = tooltip,
            tooltipTag = "response-history-tooltip",
            onClick = { expanded = !expanded },
            modifier = Modifier
                .size(28.dp)
                .testTag("response-history-button"),
        ) {
            Icon(
                painter = painterResource(Res.drawable.ic_history),
                contentDescription = Strings.historyRequestTooltip,
                tint = if (entries.isNotEmpty()) ClapiColors.Primary else ClapiColors.OnSurfaceVariant,
                modifier = Modifier.size(18.dp),
            )
        }

        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            modifier = Modifier
                .width(340.dp)
                .background(ClapiColors.SurfaceContainer)
                .testTag("response-history-menu"),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = if (entries.isNotEmpty()) {
                        "${Strings.historyRequestTooltip} (${entries.size})"
                    } else {
                        Strings.historyRequestTooltip
                    },
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = ClapiColors.OnSurface,
                )
                Spacer(Modifier.weight(1f))
                if (entries.isNotEmpty()) {
                    Text(
                        text = Strings.clear,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        color = ClapiColors.Error,
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .handPointerHover()
                            .clickable {
                                expanded = false
                                state.clearRequestHistory(requestId)
                            }
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                            .testTag("response-history-clear"),
                    )
                }
            }
            HorizontalDivider(color = ClapiColors.Border)

            if (entries.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 16.dp)
                        .testTag("response-history-empty"),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = Strings.historyEmptyForRequest,
                        fontSize = 12.sp,
                        color = ClapiColors.OnSurfaceDim,
                    )
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp)
                        .verticalScroll(rememberScrollState()),
                ) {
                    entries.forEach { entry ->
                        ResponseHistoryEntryRow(
                            entry = entry,
                            onClick = {
                                expanded = false
                                state.openHistoryExecution(entry.executionId)
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ResponseHistoryEntryRow(
    entry: ExecutionHistoryIndexEntry,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .handPointerHover()
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp)
            .testTag("response-history-item-${entry.executionId}"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        HistoryStatusPill(entry = entry)

        Column(modifier = Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = formatTimestamp(entry.executedAtEpochMs),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = ClapiColors.OnSurface,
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
            }
            Text(
                text = "${entry.durationMs} ms · ${formatHistoryBytes(entry.responseSizeBytes)}",
                fontSize = 10.sp,
                fontFamily = CodeFontFamily,
                color = ClapiColors.OnSurfaceDim,
            )
        }
    }
}

internal fun formatHistoryBytes(bytes: Long): String = when {
    bytes < 1024L -> "$bytes B"
    bytes < 1024L * 1024L -> "${bytes / 1024L} KB"
    else -> String.format("%.1f MB", bytes.toDouble() / (1024.0 * 1024.0))
}

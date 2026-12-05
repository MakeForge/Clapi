// Modified by MakeForge (2026)
package io.github.makeforge.clapi.ui.shared.components.sidebar

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.makeforge.clapi.core.model.ExecutionHistoryIndexEntry
import io.github.makeforge.clapi.core.model.HistoryExecutionSource
import io.github.makeforge.clapi.core.model.HistoryOutcome
import io.github.makeforge.clapi.core.model.RequestKind
import io.github.makeforge.clapi.ui.shared.components.IconButtonWithTooltip
import io.github.makeforge.clapi.ui.shared.components.handPointerHover
import io.github.makeforge.clapi.ui.shared.generated.resources.Res
import io.github.makeforge.clapi.ui.shared.generated.resources.ic_delete
import io.github.makeforge.clapi.ui.shared.generated.resources.ic_history
import io.github.makeforge.clapi.ui.shared.i18n.Strings
import io.github.makeforge.clapi.ui.shared.platform.currentTimeMillis
import io.github.makeforge.clapi.ui.shared.state.AppState
import io.github.makeforge.clapi.ui.shared.state.LogLevel
import io.github.makeforge.clapi.ui.shared.theme.ClapiColors
import kotlinx.datetime.Instant
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import org.jetbrains.compose.resources.painterResource

internal fun LazyListScope.sidebarHistorySection(state: AppState) {
    val entries = resolveEffectiveHistoryEntries(state)

    item(key = "history-section-header") {
        val clearHistoryTitle = Strings.t("clear_history_title")
        val clearHistoryConfirmMessage = Strings.t("clear_history_confirm_message")
        val historyCleared = Strings.t("history_cleared")

        SectionHeader(
            icon = painterResource(Res.drawable.ic_history),
            title = Strings.history,
            expanded = state.historyExpanded,
            onToggle = { state.historyExpanded = !state.historyExpanded },
            trailing = if (entries.isNotEmpty()) {
                {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = entries.size.toString(),
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Medium,
                            color = ClapiColors.OnSurfaceDim,
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .background(ClapiColors.SurfaceVariant)
                                .padding(horizontal = 5.dp, vertical = 1.dp)
                                .testTag("sidebar-history-count"),
                        )
                        IconButtonWithTooltip(
                            onClick = {
                                state.showConfirm(
                                    title = clearHistoryTitle,
                                    message = clearHistoryConfirmMessage,
                                    action = {
                                        state.clearHistory()
                                        state.log(historyCleared, LogLevel.INFO)
                                    },
                                )
                            },
                            tooltip = Strings.clearHistory,
                            modifier = Modifier.size(22.dp).testTag("sidebar-history-clear"),
                        ) {
                            Icon(
                                painter = painterResource(Res.drawable.ic_delete),
                                contentDescription = Strings.clearHistory,
                                tint = ClapiColors.OnSurfaceDim,
                                modifier = Modifier.size(14.dp),
                            )
                        }
                    }
                }
            } else {
                null
            },
        )
    }

    if (state.historyExpanded) {
        if (entries.isNotEmpty()) {
            item(key = "history-filter-bar") {
                SidebarHistoryFilterBar(state = state)
            }
        }

        val historyQuery = normalizeSidebarSearchQuery(state.sidebarSearchQuery)
        val filtered = entries.filter { entry ->
            val matchesQuery = historyQuery.isBlank() ||
                entry.name.contains(historyQuery, ignoreCase = true) ||
                entry.sanitizedUrl.contains(historyQuery, ignoreCase = true) ||
                entry.slashPath?.contains(historyQuery, ignoreCase = true) == true
            val matchesOutcome = when (state.historyOutcomeFilter) {
                "2xx" -> entry.outcome == HistoryOutcome.SUCCESS
                "4xx_5xx" -> entry.outcome == HistoryOutcome.CLIENT_ERROR || entry.outcome == HistoryOutcome.SERVER_ERROR
                "errors" -> entry.outcome == HistoryOutcome.CLIENT_ERROR ||
                    entry.outcome == HistoryOutcome.SERVER_ERROR ||
                    entry.outcome == HistoryOutcome.NETWORK_ERROR ||
                    entry.outcome == HistoryOutcome.CANCELLED
                else -> true
            }
            val matchesMethod = state.historyMethodFilter == "all" ||
                entry.method.name.equals(state.historyMethodFilter, ignoreCase = true)
            matchesQuery && matchesOutcome && matchesMethod
        }

        if (filtered.isEmpty()) {
            item(key = "history-empty-state") {
                Text(
                    text = Strings.noHistory,
                    style = MaterialTheme.typography.bodySmall,
                    color = ClapiColors.OnSurfaceDim,
                    fontSize = 11.sp,
                    modifier = Modifier.padding(start = 28.dp, top = 6.dp, bottom = 6.dp),
                )
            }
        } else {
            val nowMs = currentTimeMillis()
            val grouped = groupHistoryEntriesByDateKey(filtered, nowMs)
            grouped.forEach { (dateKey, dayEntries) ->
                item(key = "history-date-group-$dateKey") {
                    val displayLabel = when (dateKey) {
                        "today" -> Strings.historyToday
                        "yesterday" -> Strings.historyYesterday
                        else -> dateKey
                    }
                    Text(
                        text = displayLabel,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = ClapiColors.OnSurfaceDim,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 28.dp, end = 8.dp, top = 6.dp, bottom = 2.dp)
                            .testTag("history-date-group-$dateKey"),
                    )
                }
                items(dayEntries, key = { "hist-${it.executionId}" }) { entry ->
                    ExecutionHistoryRow(
                        state = state,
                        entry = entry,
                        onClick = {
                            if (entry.executionId.startsWith("legacy-inline-")) {
                                val legacy = state.historyItems.firstOrNull {
                                    it.requestId == entry.originRequestId && it.timestamp == entry.executedAtEpochMs
                                }
                                if (legacy != null) state.openHistoryItem(legacy)
                                else state.openHistoryExecution(entry.executionId)
                            } else {
                                state.openHistoryExecution(entry.executionId)
                            }
                        },
                    )
                }
            }
        }
        item(key = "history-section-spacer") { SectionSpacer() }
    }
}

private fun resolveEffectiveHistoryEntries(state: AppState): List<ExecutionHistoryIndexEntry> {
    if (state.executionHistoryEntries.isNotEmpty()) {
        return state.executionHistoryEntries.toList()
    }
    if (state.historyItems.isEmpty()) return emptyList()
    return state.historyItems.map { item ->
        ExecutionHistoryIndexEntry(
            executionId = "legacy-inline-${item.requestId}-${item.timestamp}",
            originRequestId = item.requestId,
            isAdHoc = false,
            collectionId = item.collectionId,
            folderPath = item.folderPath,
            source = HistoryExecutionSource.UI,
            kind = RequestKind.HTTP,
            method = item.method,
            name = item.name,
            sanitizedUrl = item.url,
            executedAtEpochMs = item.timestamp,
            statusCode = null,
            statusText = "",
            outcome = HistoryOutcome.SUCCESS,
            hasPayload = false,
        )
    }
}

internal fun groupHistoryEntriesByDateKey(
    entries: List<ExecutionHistoryIndexEntry>,
    nowEpochMs: Long,
): List<Pair<String, List<ExecutionHistoryIndexEntry>>> {
    val tz = TimeZone.currentSystemDefault()
    val today = Instant.fromEpochMilliseconds(nowEpochMs).toLocalDateTime(tz).date
    val yesterday = Instant.fromEpochMilliseconds((nowEpochMs - 86_400_000L).coerceAtLeast(0L)).toLocalDateTime(tz).date
    val groups = LinkedHashMap<String, MutableList<ExecutionHistoryIndexEntry>>()
    for (entry in entries) {
        val key = if (entry.executedAtEpochMs <= 0L) {
            "today"
        } else {
            val d = Instant.fromEpochMilliseconds(entry.executedAtEpochMs).toLocalDateTime(tz).date
            when (d) {
                today -> "today"
                yesterday -> "yesterday"
                else -> d.toString()
            }
        }
        groups.getOrPut(key) { mutableListOf() }.add(entry)
    }
    return groups.entries.map { it.key to it.value }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SidebarHistoryFilterBar(
    state: AppState,
    modifier: Modifier = Modifier,
) {
    val outcomeChips = listOf(
        "all" to Strings.t("history_filter_all"),
        "2xx" to Strings.t("history_filter_2xx"),
        "4xx_5xx" to Strings.t("history_filter_4xx_5xx"),
        "errors" to Strings.t("history_filter_errors"),
    )

    FlowRow(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 28.dp, end = 8.dp, top = 2.dp, bottom = 4.dp)
            .testTag("sidebar-history-filters"),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        outcomeChips.forEach { (key, label) ->
            val selected = state.historyOutcomeFilter == key
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(4.dp))
                    .background(if (selected) ClapiColors.Primary.copy(alpha = 0.18f) else ClapiColors.Surface)
                    .border(
                        width = 1.dp,
                        color = if (selected) ClapiColors.Primary.copy(alpha = 0.5f) else ClapiColors.Border,
                        shape = RoundedCornerShape(4.dp),
                    )
                    .handPointerHover()
                    .clickable { state.historyOutcomeFilter = key }
                    .padding(horizontal = 6.dp, vertical = 2.dp)
                    .testTag("history-filter-$key"),
            ) {
                Text(
                    text = label,
                    fontSize = 10.sp,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (selected) ClapiColors.Primary else ClapiColors.OnSurfaceVariant,
                )
            }
        }
    }
}

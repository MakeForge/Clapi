// Modified by MakeForge (2026)
package io.github.makeforge.clapi.ui.shared.components.history

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.makeforge.clapi.core.model.ExecutionHistoryDetail
import io.github.makeforge.clapi.core.model.HistoryExecutionSource
import io.github.makeforge.clapi.core.model.HistoryKeyValue
import io.github.makeforge.clapi.core.model.HistoryRequestSnapshot
import io.github.makeforge.clapi.core.model.HistoryResponseSnapshot
import io.github.makeforge.clapi.ui.shared.components.HorizontalSplitPane
import io.github.makeforge.clapi.ui.shared.components.MethodBadge
import io.github.makeforge.clapi.ui.shared.components.VerticalSplitPane
import io.github.makeforge.clapi.ui.shared.components.executor.sendRequest
import io.github.makeforge.clapi.ui.shared.components.handPointerHover
import io.github.makeforge.clapi.ui.shared.components.sidebar.HistoryStatusPill
import io.github.makeforge.clapi.ui.shared.generated.resources.Res
import io.github.makeforge.clapi.ui.shared.generated.resources.ic_delete
import io.github.makeforge.clapi.ui.shared.generated.resources.ic_history
import io.github.makeforge.clapi.ui.shared.generated.resources.ic_refresh
import io.github.makeforge.clapi.ui.shared.generated.resources.ic_save
import io.github.makeforge.clapi.ui.shared.generated.resources.ic_send
import io.github.makeforge.clapi.ui.shared.i18n.Strings
import io.github.makeforge.clapi.ui.shared.platform.PlatformColumnVerticalScrollbar
import io.github.makeforge.clapi.ui.shared.platform.formatTimestamp
import io.github.makeforge.clapi.ui.shared.state.AppState
import io.github.makeforge.clapi.ui.shared.state.RequestTabState
import io.github.makeforge.clapi.ui.shared.state.ResponseLayout
import io.github.makeforge.clapi.ui.shared.state.UndoableWorkspaceActions
import io.github.makeforge.clapi.ui.shared.theme.ClapiColors
import io.github.makeforge.clapi.ui.shared.theme.CodeFontFamily
import org.jetbrains.compose.resources.painterResource

/**
 * Dedicated, detached read-only workspace view for inspecting a historical execution snapshot
 * without mutating any live request tab.
 */
@Composable
fun HistorySnapshotView(
    tab: RequestTabState,
    state: AppState,
    modifier: Modifier = Modifier,
) {
    val historyPayload = tab.historyPayload ?: return
    val scope = rememberCoroutineScope()
    val detail = historyPayload.detail

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(ClapiColors.Background)
            .testTag("history-snapshot-view"),
    ) {
        if (historyPayload.isLoading) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(modifier = Modifier.size(28.dp), color = ClapiColors.Primary)
            }
            return@Column
        }

        if (detail == null) {
            Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                Text(
                    text = historyPayload.error ?: Strings.t("history_snapshot_payload_unavailable"),
                    color = ClapiColors.OnSurfaceVariant,
                    fontSize = 13.sp,
                )
            }
            return@Column
        }

        val restoreConfirmTitle = Strings.t("history_snapshot_restore_confirm_title")
        val restoreConfirmMessage = Strings.t("history_snapshot_restore_confirm_message")
        val canRestore = detail.index.originRequestId != null &&
            detail.payload != null &&
            state.collections.any { containsRequestId(it, detail.index.originRequestId!!) }

        HistorySnapshotBanner(
            detail = detail,
            canRestore = canRestore,
            onRestore = {
                state.restoreHistorySnapshotToRequest(detail) { applyRestore ->
                    state.showConfirm(
                        title = restoreConfirmTitle,
                        message = restoreConfirmMessage,
                        action = applyRestore,
                    )
                }
            },
            onSaveNew = { state.saveHistorySnapshotAsNewRequest(detail) },
            onResend = {
                val resendTab = state.resendHistorySnapshot(detail)
                sendRequest(scope, state, resendTab)
            },
            onDelete = {
                state.deleteExecutionHistoryEntry(detail.index.executionId, closeSnapshotTab = true)
                UndoableWorkspaceActions.showDeletedExecutionHistorySnackbar(
                    state = state,
                    entry = detail.index,
                    payload = detail.payload,
                )
            },
        )

        val payload = detail.payload
        if (payload == null) {
            Box(
                modifier = Modifier.weight(1f).fillMaxWidth().padding(24.dp),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = detail.payloadUnavailableReason ?: Strings.t("history_snapshot_payload_unavailable"),
                        color = ClapiColors.OnSurfaceVariant,
                        fontSize = 13.sp,
                    )
                    SelectionContainer {
                        Text(
                            text = "${detail.index.method.name} ${detail.index.sanitizedUrl}",
                            color = ClapiColors.OnSurfaceDim,
                            fontSize = 12.sp,
                            fontFamily = CodeFontFamily,
                        )
                    }
                }
            }
        } else {
            val leftPane: @Composable () -> Unit = {
                SentRequestSnapshotPane(
                    request = payload.request,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            val rightPane: @Composable () -> Unit = {
                CapturedResponseSnapshotPane(
                    response = payload.response,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            if (state.settings.responseLayout == ResponseLayout.RIGHT) {
                HorizontalSplitPane(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    splitFraction = state.requestResponseSplit,
                    onSplitChanged = { state.requestResponseSplit = it },
                    first = leftPane,
                    second = rightPane,
                )
            } else {
                VerticalSplitPane(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    splitFraction = state.mainVerticalSplit,
                    onSplitChanged = { state.mainVerticalSplit = it },
                    first = leftPane,
                    second = rightPane,
                )
            }
        }
    }
}

@Composable
private fun HistorySnapshotBanner(
    detail: ExecutionHistoryDetail,
    canRestore: Boolean,
    onRestore: () -> Unit,
    onSaveNew: () -> Unit,
    onResend: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val entry = detail.index
    val sourceLabel = when (entry.source) {
        HistoryExecutionSource.UI -> Strings.t("history_snapshot_source_ui")
        HistoryExecutionSource.TEST_SUITE -> Strings.t("history_snapshot_source_suite")
        HistoryExecutionSource.MCP -> Strings.t("history_snapshot_source_mcp")
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(ClapiColors.SurfaceVariant)
            .testTag("history-snapshot-banner"),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                painter = painterResource(Res.drawable.ic_history),
                contentDescription = null,
                tint = ClapiColors.Primary,
                modifier = Modifier.size(16.dp),
            )
            Text(
                text = Strings.historySnapshotTitle,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = ClapiColors.Primary,
            )
            Text(
                text = "· ${formatTimestamp(entry.executedAtEpochMs)} · $sourceLabel",
                fontSize = 11.sp,
                color = ClapiColors.OnSurfaceVariant,
            )
            HistoryStatusPill(entry = entry)
            Text(
                text = "${entry.durationMs} ms · ${formatHistoryBytes(entry.responseSizeBytes)}",
                fontSize = 11.sp,
                fontFamily = CodeFontFamily,
                color = ClapiColors.OnSurfaceDim,
            )
            Spacer(Modifier.weight(1f))

            if (canRestore) {
                SnapshotActionButton(
                    label = Strings.historySnapshotRestore,
                    iconRes = Res.drawable.ic_refresh,
                    tint = ClapiColors.Primary,
                    onClick = onRestore,
                    modifier = Modifier.testTag("history-snapshot-restore"),
                )
            }
            SnapshotActionButton(
                label = Strings.historySnapshotSaveNew,
                iconRes = Res.drawable.ic_save,
                tint = ClapiColors.OnSurface,
                onClick = onSaveNew,
                modifier = Modifier.testTag("history-snapshot-save-new"),
            )
            SnapshotActionButton(
                label = Strings.historySnapshotResend,
                iconRes = Res.drawable.ic_send,
                tint = ClapiColors.Secondary,
                onClick = onResend,
                modifier = Modifier.testTag("history-snapshot-resend"),
            )
            SnapshotActionButton(
                label = Strings.delete,
                iconRes = Res.drawable.ic_delete,
                tint = ClapiColors.Error,
                onClick = onDelete,
                modifier = Modifier.testTag("history-snapshot-delete"),
            )
        }
        HorizontalDivider(color = ClapiColors.Border)
    }
}

@Composable
private fun SnapshotActionButton(
    label: String,
    iconRes: org.jetbrains.compose.resources.DrawableResource,
    tint: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(5.dp))
            .background(tint.copy(alpha = 0.10f))
            .border(1.dp, tint.copy(alpha = 0.28f), RoundedCornerShape(5.dp))
            .handPointerHover()
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(
            painter = painterResource(iconRes),
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(13.dp),
        )
        Text(
            text = label,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            color = tint,
        )
    }
}

@Composable
private fun SentRequestSnapshotPane(
    request: HistoryRequestSnapshot,
    modifier: Modifier = Modifier,
) {
    var selectedSubTab by remember { mutableStateOf(0) }
    val scrollState = rememberScrollState()

    Column(modifier = modifier.background(ClapiColors.Background)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(ClapiColors.Surface)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = Strings.t("history_snapshot_sent_request"),
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = ClapiColors.OnSurfaceVariant,
            )
            MethodBadge(request.method, compact = true)
            SelectionContainer(modifier = Modifier.weight(1f)) {
                Text(
                    text = request.url,
                    fontSize = 12.sp,
                    fontFamily = CodeFontFamily,
                    color = ClapiColors.OnSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        HorizontalDivider(color = ClapiColors.Border)

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(ClapiColors.Surface)
                .padding(horizontal = 8.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            SnapshotTabChip("${Strings.headers} (${request.headers.size})", selectedSubTab == 0) { selectedSubTab = 0 }
            SnapshotTabChip("${Strings.params} (${request.queryParams.size})", selectedSubTab == 1) { selectedSubTab = 1 }
            SnapshotTabChip(Strings.body, selectedSubTab == 2) { selectedSubTab = 2 }
            if (!request.authSummary.isNullOrBlank() || request.protocolExtras.isNotEmpty()) {
                SnapshotTabChip(Strings.info, selectedSubTab == 3) { selectedSubTab = 3 }
            }
        }
        HorizontalDivider(color = ClapiColors.Border)

        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(scrollState)
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                when (selectedSubTab) {
                    0 -> SnapshotKeyValueTable(request.headers)
                    1 -> SnapshotKeyValueTable(request.queryParams)
                    2 -> {
                        if (request.bodyTruncated) {
                            SnapshotNoticeBanner(
                                Strings.t("history_snapshot_truncated")
                                    .replace("{size}", formatHistoryBytes(request.bodyOriginalBytes)),
                            )
                        }
                        if (request.bodyText.isNullOrEmpty()) {
                            Text(Strings.noResults, color = ClapiColors.OnSurfaceDim, fontSize = 12.sp)
                        } else {
                            SelectionContainer {
                                Text(
                                    text = request.bodyText!!,
                                    fontSize = 12.sp,
                                    fontFamily = CodeFontFamily,
                                    color = ClapiColors.OnSurface,
                                )
                            }
                        }
                    }
                    3 -> {
                        request.authSummary?.let { summary ->
                            SnapshotInfoRow(Strings.auth, summary)
                        }
                        request.rawUrlTemplate?.let { tpl ->
                            SnapshotInfoRow("URL Template", tpl)
                        }
                        request.protocolExtras.forEach { (k, v) ->
                            SnapshotInfoRow(k, v)
                        }
                    }
                }
            }
            PlatformColumnVerticalScrollbar(
                scrollState = scrollState,
                modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight(),
            )
        }
    }
}

@Composable
private fun CapturedResponseSnapshotPane(
    response: HistoryResponseSnapshot,
    modifier: Modifier = Modifier,
) {
    var selectedSubTab by remember { mutableStateOf(0) }
    val scrollState = rememberScrollState()

    Column(modifier = modifier.background(ClapiColors.Background)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(ClapiColors.Surface)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = Strings.t("history_snapshot_response"),
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = ClapiColors.OnSurfaceVariant,
            )
            if (response.statusCode != null) {
                Text(
                    text = "${response.statusCode} ${response.statusText}",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    fontFamily = CodeFontFamily,
                    color = ClapiColors.OnSurface,
                )
            } else if (!response.errorMessage.isNullOrBlank()) {
                Text(
                    text = response.statusText,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = ClapiColors.Error,
                )
            }
            Spacer(Modifier.weight(1f))
            response.contentType?.let { ct ->
                Text(
                    text = ct,
                    fontSize = 11.sp,
                    fontFamily = CodeFontFamily,
                    color = ClapiColors.OnSurfaceDim,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        HorizontalDivider(color = ClapiColors.Border)

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(ClapiColors.Surface)
                .padding(horizontal = 8.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            SnapshotTabChip(Strings.body, selectedSubTab == 0) { selectedSubTab = 0 }
            SnapshotTabChip("${Strings.headers} (${response.headers.size})", selectedSubTab == 1) { selectedSubTab = 1 }
            SnapshotTabChip("${Strings.tests} (${response.assertions.size})", selectedSubTab == 2) { selectedSubTab = 2 }
            if (response.scriptLogs.isNotEmpty() || !response.scriptError.isNullOrBlank()) {
                SnapshotTabChip("Logs (${response.scriptLogs.size})", selectedSubTab == 3) { selectedSubTab = 3 }
            }
        }
        HorizontalDivider(color = ClapiColors.Border)

        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(scrollState)
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                when (selectedSubTab) {
                    0 -> {
                        if (!response.errorMessage.isNullOrBlank()) {
                            SnapshotNoticeBanner(response.errorMessage!!, isError = true)
                        }
                        if (response.binary) {
                            SnapshotNoticeBanner(
                                Strings.t("history_snapshot_binary_excluded")
                                    .replace("{size}", formatHistoryBytes(response.bodyOriginalBytes)),
                            )
                        } else {
                            if (response.bodyTruncated) {
                                SnapshotNoticeBanner(
                                    Strings.t("history_snapshot_truncated")
                                        .replace("{size}", formatHistoryBytes(response.bodyOriginalBytes)),
                                )
                            }
                            if (response.bodyText.isNullOrEmpty()) {
                                Text(Strings.noResults, color = ClapiColors.OnSurfaceDim, fontSize = 12.sp)
                            } else {
                                SelectionContainer {
                                    Text(
                                        text = response.bodyText!!,
                                        fontSize = 12.sp,
                                        fontFamily = CodeFontFamily,
                                        color = ClapiColors.OnSurface,
                                    )
                                }
                            }
                        }
                    }
                    1 -> SnapshotKeyValueTable(response.headers)
                    2 -> {
                        if (response.assertions.isEmpty()) {
                            Text(Strings.noResults, color = ClapiColors.OnSurfaceDim, fontSize = 12.sp)
                        } else {
                            response.assertions.forEach { assertion ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(4.dp))
                                        .background(ClapiColors.Surface)
                                        .padding(8.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = if (assertion.passed) "PASS" else "FAIL",
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = if (assertion.passed) ClapiColors.StatusSuccess else ClapiColors.Error,
                                    )
                                    Column {
                                        Text(assertion.name, fontSize = 12.sp, color = ClapiColors.OnSurface)
                                        assertion.message?.takeIf { it.isNotBlank() }?.let { msg ->
                                            Text(msg, fontSize = 11.sp, color = ClapiColors.OnSurfaceDim)
                                        }
                                    }
                                }
                            }
                        }
                    }
                    3 -> {
                        response.scriptError?.let { err ->
                            SnapshotNoticeBanner(err, isError = true)
                        }
                        SelectionContainer {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                response.scriptLogs.forEach { line ->
                                    Text(line, fontSize = 11.sp, fontFamily = CodeFontFamily, color = ClapiColors.OnSurface)
                                }
                            }
                        }
                    }
                }
            }
            PlatformColumnVerticalScrollbar(
                scrollState = scrollState,
                modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight(),
            )
        }
    }
}

@Composable
private fun SnapshotTabChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(4.dp))
            .background(if (selected) ClapiColors.Primary.copy(alpha = 0.16f) else Color.Transparent)
            .handPointerHover()
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 4.dp),
    ) {
        Text(
            text = label,
            fontSize = 11.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) ClapiColors.Primary else ClapiColors.OnSurfaceVariant,
        )
    }
}

@Composable
private fun SnapshotKeyValueTable(rows: List<HistoryKeyValue>) {
    if (rows.isEmpty()) {
        Text(Strings.noResults, color = ClapiColors.OnSurfaceDim, fontSize = 12.sp)
        return
    }
    SelectionContainer {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            rows.forEach { row ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(4.dp))
                        .background(ClapiColors.Surface)
                        .padding(horizontal = 8.dp, vertical = 5.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = row.key,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        fontFamily = CodeFontFamily,
                        color = ClapiColors.OnSurface,
                        modifier = Modifier.weight(0.35f),
                    )
                    Text(
                        text = row.value,
                        fontSize = 11.sp,
                        fontFamily = CodeFontFamily,
                        color = if (row.secret) ClapiColors.StatusWarning else ClapiColors.OnSurfaceVariant,
                        modifier = Modifier.weight(0.65f),
                    )
                }
            }
        }
    }
}

@Composable
private fun SnapshotInfoRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(4.dp))
            .background(ClapiColors.Surface)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(label, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = ClapiColors.OnSurfaceVariant, modifier = Modifier.weight(0.3f))
        SelectionContainer(modifier = Modifier.weight(0.7f)) {
            Text(value, fontSize = 11.sp, fontFamily = CodeFontFamily, color = ClapiColors.OnSurface)
        }
    }
}

@Composable
private fun SnapshotNoticeBanner(message: String, isError: Boolean = false) {
    val accent = if (isError) ClapiColors.Error else ClapiColors.StatusWarning
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(6.dp))
            .background(accent.copy(alpha = 0.12f))
            .border(1.dp, accent.copy(alpha = 0.35f), RoundedCornerShape(6.dp))
            .padding(horizontal = 10.dp, vertical = 6.dp),
    ) {
        Text(
            text = message,
            fontSize = 11.sp,
            color = accent,
        )
    }
}

private fun containsRequestId(node: io.github.makeforge.clapi.ui.shared.state.CollectionNode, targetId: String): Boolean {
    if (!node.isFolder && node.id == targetId) return true
    return node.children.any { containsRequestId(it, targetId) }
}

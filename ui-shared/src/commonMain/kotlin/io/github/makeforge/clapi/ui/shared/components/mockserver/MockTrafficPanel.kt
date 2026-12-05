package io.github.makeforge.clapi.ui.shared.components.mockserver

import androidx.compose.foundation.VerticalScrollbar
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.makeforge.clapi.core.model.HttpMethodType
import io.github.makeforge.clapi.core.model.mockserver.MockProtocol
import io.github.makeforge.clapi.core.model.mockserver.MockTrafficEntry
import io.github.makeforge.clapi.ui.shared.components.IconButtonWithTooltip
import io.github.makeforge.clapi.ui.shared.generated.resources.Res
import io.github.makeforge.clapi.ui.shared.generated.resources.ic_clear
import io.github.makeforge.clapi.ui.shared.i18n.Strings
import io.github.makeforge.clapi.ui.shared.platform.formatTimestamp
import io.github.makeforge.clapi.ui.shared.theme.ClapiColors
import io.github.makeforge.clapi.ui.shared.theme.CodeFontFamily
import io.github.makeforge.clapi.ui.shared.theme.httpMethodColor
import io.github.makeforge.clapi.ui.shared.theme.statusCodeColor
import org.jetbrains.compose.resources.painterResource

/**
 * Live Traffic Log panel for an HTTP Mock Server.
 * Displays newest-first inbound requests with matched/unmatched badges, an Unmatched-only filter,
 * a Clear control, and a collapsible request/response headers & body inspector.
 */
@Composable
fun MockTrafficPanel(
    entries: List<MockTrafficEntry>,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var unmatchedOnly by remember { mutableStateOf(false) }
    var selectedEntryId by remember { mutableStateOf<String?>(null) }
    var detailTab by remember { mutableStateOf(0) } // 0 = Request, 1 = Response

    val filtered = remember(entries, unmatchedOnly) {
        if (unmatchedOnly) entries.filter { !it.isMatched } else entries
    }
    val selectedEntry = remember(filtered, selectedEntryId) {
        filtered.firstOrNull { it.id == selectedEntryId } ?: filtered.firstOrNull()
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(ClapiColors.Surface)
            .testTag("mock-traffic-panel"),
    ) {
        // Header bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(36.dp)
                .background(ClapiColors.SurfaceVariant)
                .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = Strings.mockTrafficTitle,
                style = MaterialTheme.typography.titleSmall,
                color = ClapiColors.OnSurface,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = "${filtered.size}",
                fontSize = 11.sp,
                fontFamily = CodeFontFamily,
                color = ClapiColors.OnSurfaceDim,
                modifier = Modifier
                    .clip(RoundedCornerShape(4.dp))
                    .background(ClapiColors.SurfaceContainer)
                    .padding(horizontal = 6.dp, vertical = 1.dp)
                    .testTag("mock-traffic-count"),
            )
            Spacer(Modifier.weight(1f))

            // Unmatched filter chip
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(4.dp))
                    .background(
                        if (unmatchedOnly) ClapiColors.StatusWarning.copy(alpha = 0.20f)
                        else ClapiColors.SurfaceContainer
                    )
                    .border(
                        1.dp,
                        if (unmatchedOnly) ClapiColors.StatusWarning else ClapiColors.Border,
                        RoundedCornerShape(4.dp),
                    )
                    .pointerHoverIcon(PointerIcon.Hand)
                    .clickable { unmatchedOnly = !unmatchedOnly }
                    .padding(horizontal = 8.dp, vertical = 3.dp)
                    .testTag("mock-traffic-filter-unmatched"),
            ) {
                Text(
                    text = Strings.t("mock_traffic_unmatched_only"),
                    fontSize = 11.sp,
                    color = if (unmatchedOnly) ClapiColors.StatusWarning else ClapiColors.OnSurfaceVariant,
                    fontWeight = if (unmatchedOnly) FontWeight.SemiBold else FontWeight.Normal,
                )
            }

            IconButtonWithTooltip(
                onClick = {
                    selectedEntryId = null
                    onClear()
                },
                tooltip = Strings.mockTrafficClear,
                modifier = Modifier.size(24.dp).testTag("mock-traffic-clear-button"),
            ) {
                Icon(
                    painter = painterResource(Res.drawable.ic_clear),
                    contentDescription = Strings.mockTrafficClear,
                    tint = ClapiColors.OnSurfaceDim,
                    modifier = Modifier.size(14.dp),
                )
            }
        }
        HorizontalDivider(color = ClapiColors.Border)

        if (filtered.isEmpty()) {
            Box(
                modifier = Modifier.fillMaxSize().padding(24.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = Strings.t("mock_traffic_empty"),
                    style = MaterialTheme.typography.bodySmall,
                    color = ClapiColors.OnSurfaceDim,
                    modifier = Modifier.testTag("mock-traffic-empty-state"),
                )
            }
        } else {
            // Top half: Traffic list
            val listState = rememberLazyListState()
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(0.55f),
            ) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize().padding(end = 10.dp),
                ) {
                    items(filtered, key = { it.id }) { entry ->
                        TrafficRow(
                            entry = entry,
                            selected = selectedEntry?.id == entry.id,
                            onClick = { selectedEntryId = entry.id },
                        )
                        HorizontalDivider(color = ClapiColors.Border.copy(alpha = 0.4f))
                    }
                }
                VerticalScrollbar(
                    adapter = rememberScrollbarAdapter(listState),
                    modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight().padding(vertical = 2.dp),
                )
            }

            HorizontalDivider(color = ClapiColors.Border)

            // Bottom half: Detail inspector for selected entry
            if (selectedEntry != null) {
                TrafficEntryDetail(
                    entry = selectedEntry,
                    selectedTab = detailTab,
                    onSelectTab = { detailTab = it },
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(0.45f),
                )
            }
        }
    }
}

@Composable
private fun TrafficRow(
    entry: MockTrafficEntry,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val badgeText: String
    val badgeColor: Color
    val primaryLabel: String
    val statusText: String
    val statusColor: Color

    when (entry.protocol) {
        MockProtocol.GRAPHQL -> {
            val opKind = entry.method.uppercase().ifBlank { "GQL" }
            badgeText = when (opKind) {
                "QUERY" -> "QUERY"
                "MUTATION" -> "MUT"
                "SUBSCRIPTION" -> "SUB"
                else -> "GQL"
            }
            badgeColor = ClapiColors.MethodGraphQl
            primaryLabel = entry.operationLabel?.takeIf { it.isNotBlank() }
                ?: if (entry.queryString.isNullOrBlank()) entry.path else "${entry.path}?${entry.queryString}"
            statusText = entry.responseStatusLabel?.takeIf { it.isNotBlank() } ?: "${entry.responseStatus}"
            statusColor = statusCodeColor(entry.responseStatus)
        }
        MockProtocol.GRPC -> {
            badgeText = "gRPC"
            badgeColor = ClapiColors.BadgeGrpc
            primaryLabel = entry.operationLabel?.takeIf { it.isNotBlank() } ?: entry.path
            val grpcLabel = entry.responseStatusLabel?.takeIf { it.isNotBlank() }
                ?: if (entry.responseStatus == 0) "OK" else "ERR(${entry.responseStatus})"
            statusText = grpcLabel
            statusColor = if (grpcLabel.equals("OK", ignoreCase = true) || entry.responseStatus == 0) {
                ClapiColors.StatusSuccess
            } else {
                ClapiColors.Error
            }
        }
        MockProtocol.HTTP -> {
            val methodEnum = runCatching { HttpMethodType.valueOf(entry.method.uppercase()) }.getOrNull()
            badgeText = entry.method.uppercase()
            badgeColor = if (methodEnum != null) httpMethodColor(methodEnum) else ClapiColors.Primary
            primaryLabel = if (entry.queryString.isNullOrBlank()) entry.path else "${entry.path}?${entry.queryString}"
            statusText = "${entry.responseStatus}"
            statusColor = statusCodeColor(entry.responseStatus)
        }
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(if (selected) ClapiColors.SelectedItem else Color.Transparent)
            .pointerHoverIcon(PointerIcon.Hand)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp)
            .testTag("mock-traffic-row-${entry.id}"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = badgeText,
            color = badgeColor,
            fontSize = 10.sp,
            fontFamily = CodeFontFamily,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            modifier = Modifier.width(46.dp),
        )

        Text(
            text = primaryLabel,
            color = ClapiColors.OnSurface,
            fontSize = 12.sp,
            fontFamily = CodeFontFamily,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )

        if (!entry.isMatched) {
            Text(
                text = Strings.mockTrafficUnmatched,
                color = ClapiColors.StatusWarning,
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .clip(RoundedCornerShape(4.dp))
                    .background(ClapiColors.StatusWarning.copy(alpha = 0.16f))
                    .padding(horizontal = 5.dp, vertical = 1.dp)
                    .testTag("mock-traffic-unmatched-badge-${entry.id}"),
            )
        }

        Text(
            text = statusText,
            color = statusColor,
            fontSize = 11.sp,
            fontFamily = CodeFontFamily,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )

        Text(
            text = "${entry.durationMs}ms",
            color = ClapiColors.OnSurfaceDim,
            fontSize = 10.sp,
            fontFamily = CodeFontFamily,
        )
    }
}

@Composable
private fun TrafficEntryDetail(
    entry: MockTrafficEntry,
    selectedTab: Int,
    onSelectTab: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scrollState = rememberScrollState()
    Column(modifier = modifier.fillMaxSize().background(ClapiColors.Background)) {
        // Detail header tabs
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(30.dp)
                .background(ClapiColors.SurfaceVariant)
                .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            DetailTabButton(
                label = Strings.t("mock_traffic_request"),
                selected = selectedTab == 0,
                onClick = { onSelectTab(0) },
                modifier = Modifier.testTag("mock-traffic-detail-request-tab"),
            )
            DetailTabButton(
                label = Strings.t("mock_traffic_response"),
                selected = selectedTab == 1,
                onClick = { onSelectTab(1) },
                modifier = Modifier.testTag("mock-traffic-detail-response-tab"),
            )
            Spacer(Modifier.weight(1f))
            Text(
                text = formatTimestamp(entry.timestampEpochMs),
                fontSize = 10.sp,
                color = ClapiColors.OnSurfaceDim,
                fontFamily = CodeFontFamily,
            )
        }
        HorizontalDivider(color = ClapiColors.Border)

        Box(modifier = Modifier.fillMaxSize()) {
            val headers = if (selectedTab == 0) entry.requestHeaders else entry.responseHeaders
            val body = if (selectedTab == 0) entry.requestBodyPreview else entry.responseBodyPreview
            val truncated = if (selectedTab == 0) entry.requestBodyTruncated else entry.responseBodyTruncated

            SelectionContainer {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(scrollState)
                        .padding(start = 10.dp, end = 16.dp, top = 8.dp, bottom = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (selectedTab == 0 && entry.matchedRoutePattern != null) {
                        Text(
                            text = "${Strings.t("mock_traffic_matched")}: ${entry.matchedRouteId ?: ""} (${entry.matchedRoutePattern})".trim(),
                            fontSize = 11.sp,
                            color = ClapiColors.StatusSuccess,
                            fontFamily = CodeFontFamily,
                        )
                    }

                    Text(
                        text = if (entry.protocol == MockProtocol.GRPC) {
                            Strings.t("mock_traffic_metadata")
                        } else {
                            Strings.t("mock_traffic_headers")
                        },
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = ClapiColors.OnSurfaceVariant,
                    )
                    if (headers.isEmpty()) {
                        Text(
                            text = "(none)",
                            fontSize = 11.sp,
                            color = ClapiColors.OnSurfaceDim,
                            fontFamily = CodeFontFamily,
                        )
                    } else {
                        headers.forEach { header ->
                            Text(
                                text = "${header.name}: ${header.value}",
                                fontSize = 11.sp,
                                color = ClapiColors.OnSurface,
                                fontFamily = CodeFontFamily,
                            )
                        }
                    }

                    if (selectedTab == 1 && (entry.protocol == MockProtocol.GRPC || entry.responseTrailers.isNotEmpty())) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = Strings.t("mock_traffic_trailers"),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = ClapiColors.OnSurfaceVariant,
                            modifier = Modifier.testTag("mock-traffic-trailers-header"),
                        )
                        if (entry.responseTrailers.isEmpty()) {
                            Text(
                                text = "(none)",
                                fontSize = 11.sp,
                                color = ClapiColors.OnSurfaceDim,
                                fontFamily = CodeFontFamily,
                            )
                        } else {
                            entry.responseTrailers.forEach { trailer ->
                                Text(
                                    text = "${trailer.name}: ${trailer.value}",
                                    fontSize = 11.sp,
                                    color = ClapiColors.OnSurface,
                                    fontFamily = CodeFontFamily,
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(4.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = Strings.t("mock_traffic_body"),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = ClapiColors.OnSurfaceVariant,
                        )
                        if (truncated) {
                            Text(
                                text = Strings.t("mock_traffic_truncated"),
                                fontSize = 10.sp,
                                color = ClapiColors.StatusWarning,
                            )
                        }
                    }
                    Text(
                        text = body.ifEmpty { "(empty)" },
                        fontSize = 11.sp,
                        color = if (body.isEmpty()) ClapiColors.OnSurfaceDim else ClapiColors.OnSurface,
                        fontFamily = CodeFontFamily,
                    )
                }
            }
            VerticalScrollbar(
                adapter = rememberScrollbarAdapter(scrollState),
                modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight().padding(vertical = 2.dp),
            )
        }
    }
}

@Composable
private fun DetailTabButton(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Text(
        text = label,
        fontSize = 11.sp,
        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
        color = if (selected) ClapiColors.Primary else ClapiColors.OnSurfaceVariant,
        modifier = modifier
            .clip(RoundedCornerShape(4.dp))
            .background(if (selected) ClapiColors.Primary.copy(alpha = 0.12f) else Color.Transparent)
            .pointerHoverIcon(PointerIcon.Hand)
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 3.dp),
    )
}

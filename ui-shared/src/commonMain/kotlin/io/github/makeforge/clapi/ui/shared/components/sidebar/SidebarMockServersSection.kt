package io.github.makeforge.clapi.ui.shared.components.sidebar

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.makeforge.clapi.core.model.mockserver.MockProtocol
import io.github.makeforge.clapi.core.model.mockserver.MockServerLifecycleStatus
import io.github.makeforge.clapi.core.model.mockserver.MockServerRuntimeState
import io.github.makeforge.clapi.core.model.mockserver.StoredMockServerRecord
import io.github.makeforge.clapi.core.model.storage.StorageType
import io.github.makeforge.clapi.ui.shared.components.DenseDropdownMenuItem
import io.github.makeforge.clapi.ui.shared.components.IconButtonWithTooltip
import io.github.makeforge.clapi.ui.shared.generated.resources.Res
import io.github.makeforge.clapi.ui.shared.generated.resources.ic_add
import io.github.makeforge.clapi.ui.shared.generated.resources.ic_content_copy
import io.github.makeforge.clapi.ui.shared.generated.resources.ic_delete
import io.github.makeforge.clapi.ui.shared.generated.resources.ic_edit
import io.github.makeforge.clapi.ui.shared.generated.resources.ic_fork_right
import io.github.makeforge.clapi.ui.shared.generated.resources.ic_help_outline
import io.github.makeforge.clapi.ui.shared.generated.resources.ic_hub
import io.github.makeforge.clapi.ui.shared.generated.resources.ic_play_arrow
import io.github.makeforge.clapi.ui.shared.generated.resources.ic_stop
import io.github.makeforge.clapi.ui.shared.generated.resources.ic_storage
import io.github.makeforge.clapi.ui.shared.i18n.Strings
import io.github.makeforge.clapi.ui.shared.platform.DocsLinks
import io.github.makeforge.clapi.ui.shared.platform.ioDispatcher
import io.github.makeforge.clapi.ui.shared.platform.openUrlInBrowser
import io.github.makeforge.clapi.ui.shared.state.AppState
import io.github.makeforge.clapi.ui.shared.state.LogLevel
import io.github.makeforge.clapi.ui.shared.theme.ClapiColors
import io.github.makeforge.clapi.ui.shared.theme.CodeFontFamily
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.painterResource

internal fun LazyListScope.sidebarMockServersSection(
    state: AppState,
    records: List<StoredMockServerRecord>,
    runtimeStates: Map<String, MockServerRuntimeState>,
    scope: CoroutineScope,
    persistWorkspaceAsync: () -> Unit,
    onRenameMockServer: (StoredMockServerRecord) -> Unit,
) {
    val searchQuery = normalizeSidebarSearchQuery(state.sidebarSearchQuery)
    val visibleRecords = if (searchQuery.isBlank()) {
        records
    } else {
        records.filter {
            it.displayName.contains(searchQuery, ignoreCase = true) ||
                it.document?.info?.description?.contains(searchQuery, ignoreCase = true) == true
        }
    }

    val createNewMockServer: (MockProtocol) -> Unit = { protocol ->
        scope.launch(ioDispatcher) {
            val created = state.mockServerManager.createFromStarter(protocol = protocol)
            withContext(Dispatchers.Main) {
                state.mockServersExpanded = true
                state.settings.mockServersExpanded = true
                state.openMockServerTab(created.id)
                state.log("Created ${protocol.name.lowercase()} mock server: ${created.displayName}", LogLevel.SUCCESS)
                persistWorkspaceAsync()
            }
        }
    }

    item(key = "mock_servers_header") {
        var showCreateMenu by remember { mutableStateOf(false) }
        SectionHeader(
            icon = painterResource(Res.drawable.ic_hub),
            title = Strings.mockServers,
            expanded = state.mockServersExpanded,
            onToggle = {
                state.mockServersExpanded = !state.mockServersExpanded
                state.settings.mockServersExpanded = state.mockServersExpanded
            },
            trailing = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButtonWithTooltip(
                        onClick = { openUrlInBrowser(DocsLinks.mockServers) },
                        tooltip = Strings.t("mock_docs_tooltip"),
                        modifier = Modifier.size(24.dp).testTag("sidebar-mock-servers-docs-button"),
                    ) {
                        Icon(
                            painter = painterResource(Res.drawable.ic_help_outline),
                            contentDescription = Strings.t("mock_docs_tooltip"),
                            tint = ClapiColors.OnSurfaceDim,
                            modifier = Modifier.size(14.dp),
                        )
                    }
                    Box {
                        IconButtonWithTooltip(
                            onClick = { showCreateMenu = true },
                            tooltip = Strings.mockNewServer,
                            modifier = Modifier.size(24.dp).testTag("sidebar-new-mock-server-button"),
                        ) {
                            Icon(
                                painter = painterResource(Res.drawable.ic_add),
                                contentDescription = Strings.mockNewServer,
                                tint = ClapiColors.OnSurfaceDim,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                        DropdownMenu(
                            expanded = showCreateMenu,
                            onDismissRequest = { showCreateMenu = false },
                            modifier = Modifier.testTag("sidebar-new-mock-protocol-menu"),
                        ) {
                            DenseDropdownMenuItem(
                                text = {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        MockProtocolBadge(protocol = MockProtocol.HTTP)
                                        Text(Strings.t("mock_new_http"))
                                    }
                                },
                                onClick = {
                                    showCreateMenu = false
                                    createNewMockServer(MockProtocol.HTTP)
                                },
                                modifier = Modifier.testTag("sidebar-new-mock-http"),
                            )
                            DenseDropdownMenuItem(
                                text = {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        MockProtocolBadge(protocol = MockProtocol.GRAPHQL)
                                        Text(Strings.t("mock_new_graphql"))
                                    }
                                },
                                onClick = {
                                    showCreateMenu = false
                                    createNewMockServer(MockProtocol.GRAPHQL)
                                },
                                modifier = Modifier.testTag("sidebar-new-mock-graphql"),
                            )
                            DenseDropdownMenuItem(
                                text = {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        MockProtocolBadge(protocol = MockProtocol.GRPC)
                                        Text(Strings.t("mock_new_grpc"))
                                    }
                                },
                                onClick = {
                                    showCreateMenu = false
                                    createNewMockServer(MockProtocol.GRPC)
                                },
                                modifier = Modifier.testTag("sidebar-new-mock-grpc"),
                            )
                        }
                    }
                }
            },
        )
    }

    if (state.mockServersExpanded) {
        if (visibleRecords.isEmpty()) {
            item(key = "mock_servers_empty") {
                var showEmptyCreateMenu by remember { mutableStateOf(false) }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 28.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = Strings.t("mock_no_servers"),
                        style = MaterialTheme.typography.bodySmall,
                        color = ClapiColors.OnSurfaceDim,
                        modifier = Modifier.weight(1f),
                    )
                    if (searchQuery.isBlank()) {
                        Box {
                            Text(
                                text = Strings.t("mock_create_first"),
                                style = MaterialTheme.typography.bodySmall,
                                color = ClapiColors.Primary,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(ClapiColors.Primary.copy(alpha = 0.10f))
                                    .pointerHoverIcon(PointerIcon.Hand)
                                    .clickable { showEmptyCreateMenu = true }
                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                                    .testTag("sidebar-create-first-mock-button"),
                            )
                            DropdownMenu(
                                expanded = showEmptyCreateMenu,
                                onDismissRequest = { showEmptyCreateMenu = false },
                            ) {
                                DenseDropdownMenuItem(
                                    text = {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            MockProtocolBadge(protocol = MockProtocol.HTTP)
                                            Text(Strings.t("mock_new_http"))
                                        }
                                    },
                                    onClick = {
                                        showEmptyCreateMenu = false
                                        createNewMockServer(MockProtocol.HTTP)
                                    },
                                )
                                DenseDropdownMenuItem(
                                    text = {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            MockProtocolBadge(protocol = MockProtocol.GRAPHQL)
                                            Text(Strings.t("mock_new_graphql"))
                                        }
                                    },
                                    onClick = {
                                        showEmptyCreateMenu = false
                                        createNewMockServer(MockProtocol.GRAPHQL)
                                    },
                                )
                                DenseDropdownMenuItem(
                                    text = {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            MockProtocolBadge(protocol = MockProtocol.GRPC)
                                            Text(Strings.t("mock_new_grpc"))
                                        }
                                    },
                                    onClick = {
                                        showEmptyCreateMenu = false
                                        createNewMockServer(MockProtocol.GRPC)
                                    },
                                )
                            }
                        }
                    }
                }
            }
        } else {
            visibleRecords.forEach { record ->
                item(key = "mock_${record.id}") {
                    val runtime = runtimeStates[record.id]
                    val isActiveTab = state.activeTab?.mockServerId == record.id
                    MockServerSidebarRow(
                        record = record,
                        runtime = runtime,
                        selected = isActiveTab,
                        onOpen = { state.openMockServerTab(record.id) },
                        onToggleRun = {
                            scope.launch(ioDispatcher) {
                                val currentlyRunning = runtime?.isRunning == true
                                val result = if (currentlyRunning) {
                                    state.mockServerManager.stop(record.id)
                                } else {
                                    state.mockServerManager.start(record.id)
                                }
                                withContext(Dispatchers.Main) {
                                    if (result.status == MockServerLifecycleStatus.RUNNING) {
                                        state.log("Started mock server '${record.displayName}' at ${result.endpointUrl}", LogLevel.SUCCESS)
                                    } else if (result.status == MockServerLifecycleStatus.ERROR) {
                                        state.log("Failed to start mock server '${record.displayName}': ${result.lastError}", LogLevel.ERROR)
                                    } else {
                                        state.log("Stopped mock server '${record.displayName}'", LogLevel.INFO)
                                    }
                                }
                            }
                        },
                        onRename = { onRenameMockServer(record) },
                        onDuplicate = {
                            scope.launch(ioDispatcher) {
                                val copy = state.mockServerManager.duplicate(record.id)
                                withContext(Dispatchers.Main) {
                                    state.openMockServerTab(copy.id)
                                    state.log("Duplicated mock server: ${copy.displayName}", LogLevel.SUCCESS)
                                    persistWorkspaceAsync()
                                }
                            }
                        },
                        onStorage = { state.showMockServerStorageDialogForId = record.id },
                        onDelete = {
                            val performDelete: () -> Unit = {
                                scope.launch(ioDispatcher) {
                                    state.mockServerManager.delete(record.id)
                                    withContext(Dispatchers.Main) {
                                        state.closeMockServerTabs(record.id)
                                        state.log("Deleted mock server: ${record.displayName}", LogLevel.INFO)
                                        persistWorkspaceAsync()
                                    }
                                }
                            }
                            if (state.settings.confirmBeforeDelete) {
                                state.showConfirm(
                                    title = Strings.resolve(state.settings.language, "mock_delete_title"),
                                    message = Strings.resolve(state.settings.language, "mock_delete_message")
                                        .replace("{name}", record.displayName),
                                    action = performDelete,
                                )
                            } else {
                                performDelete()
                            }
                        },
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun MockServerSidebarRow(
    record: StoredMockServerRecord,
    runtime: MockServerRuntimeState?,
    selected: Boolean,
    onOpen: () -> Unit,
    onToggleRun: () -> Unit,
    onRename: () -> Unit,
    onDuplicate: () -> Unit,
    onStorage: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var showMenu by remember { mutableStateOf(false) }
    var menuOffset by remember { mutableStateOf(DpOffset.Zero) }
    var rowCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
    var menuAnchorCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
    val density = LocalDensity.current
    val isRunning = runtime?.isRunning == true
    val isError = runtime?.status == MockServerLifecycleStatus.ERROR
    val dotColor = when {
        isRunning -> ClapiColors.StatusSuccess
        isError -> ClapiColors.Error
        else -> ClapiColors.OnSurfaceDim.copy(alpha = 0.45f)
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .onGloballyPositioned { menuAnchorCoords = it },
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, end = 4.dp, top = 1.dp, bottom = 1.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(if (selected) ClapiColors.SelectedItem else Color.Transparent)
                .pointerHoverIcon(PointerIcon.Hand)
                .clickable(onClick = onOpen)
                .onGloballyPositioned { rowCoords = it }
                .onPointerEvent(PointerEventType.Press) { event ->
                    if (event.buttons.isSecondaryPressed) {
                        menuOffset = computeContextMenuOffset(
                            event = event,
                            sourceCoordinates = rowCoords,
                            anchorCoordinates = menuAnchorCoords,
                            density = density,
                        )
                        showMenu = true
                    }
                }
                .padding(horizontal = 8.dp, vertical = 5.dp)
                .testTag("mock-server-row-${record.id}"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(dotColor)
                    .testTag("mock-server-status-dot-${record.id}"),
            )

            MockProtocolBadge(
                protocol = record.protocol,
                modifier = Modifier.testTag("mock-server-protocol-badge-${record.id}"),
            )

            Text(
                text = record.displayName,
                style = MaterialTheme.typography.bodySmall,
                color = if (selected) ClapiColors.OnSurface else ClapiColors.OnSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )

            if (record.storage.type == StorageType.GIT) {
                Icon(
                    painter = painterResource(Res.drawable.ic_fork_right),
                    contentDescription = Strings.storageGit,
                    tint = ClapiColors.OnSurfaceDim,
                    modifier = Modifier.size(12.dp).testTag("mock-server-git-icon-${record.id}"),
                )
            }

            if (isRunning && runtime?.boundPort != null) {
                Text(
                    text = ":${runtime.boundPort}",
                    color = ClapiColors.StatusSuccess,
                    fontSize = 10.sp,
                    fontFamily = CodeFontFamily,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.testTag("mock-server-port-${record.id}"),
                )
            }

            IconButtonWithTooltip(
                onClick = onToggleRun,
                tooltip = if (isRunning) Strings.mockStop else Strings.mockStart,
                modifier = Modifier.size(22.dp).testTag("mock-server-toggle-${record.id}"),
            ) {
                Icon(
                    painter = painterResource(if (isRunning) Res.drawable.ic_stop else Res.drawable.ic_play_arrow),
                    contentDescription = if (isRunning) Strings.mockStop else Strings.mockStart,
                    tint = if (isRunning) ClapiColors.Error else ClapiColors.StatusSuccess,
                    modifier = Modifier.size(14.dp),
                )
            }
        }

        DropdownMenu(
            expanded = showMenu,
            onDismissRequest = { showMenu = false },
            offset = menuOffset,
            modifier = Modifier.testTag("mock-server-menu-${record.id}"),
        ) {
            DenseDropdownMenuItem(
                text = { Text(Strings.t("rename")) },
                leadingIcon = {
                    Icon(painter = painterResource(Res.drawable.ic_edit), contentDescription = null, modifier = Modifier.size(15.dp))
                },
                onClick = { showMenu = false; onRename() },
            )
            DenseDropdownMenuItem(
                text = { Text(Strings.t("mock_duplicate")) },
                leadingIcon = {
                    Icon(painter = painterResource(Res.drawable.ic_content_copy), contentDescription = null, modifier = Modifier.size(15.dp))
                },
                onClick = { showMenu = false; onDuplicate() },
            )
            DenseDropdownMenuItem(
                text = { Text(Strings.storage) },
                leadingIcon = {
                    Icon(painter = painterResource(Res.drawable.ic_storage), contentDescription = null, modifier = Modifier.size(15.dp))
                },
                onClick = { showMenu = false; onStorage() },
            )
            DenseDropdownMenuItem(
                text = { Text(Strings.delete, color = ClapiColors.Error) },
                leadingIcon = {
                    Icon(
                        painter = painterResource(Res.drawable.ic_delete),
                        contentDescription = null,
                        tint = ClapiColors.Error,
                        modifier = Modifier.size(15.dp),
                    )
                },
                onClick = { showMenu = false; onDelete() },
            )
        }
    }
}

@Composable
private fun MockProtocolBadge(
    protocol: MockProtocol,
    modifier: Modifier = Modifier,
) {
    val (label, color) = when (protocol) {
        MockProtocol.HTTP -> "HTTP" to ClapiColors.BadgeHttp
        MockProtocol.GRAPHQL -> "GQL" to ClapiColors.MethodGraphQl
        MockProtocol.GRPC -> "gRPC" to ClapiColors.BadgeGrpc
    }
    Text(
        text = label,
        color = color,
        fontSize = 9.sp,
        fontWeight = FontWeight.Bold,
        fontFamily = CodeFontFamily,
        modifier = modifier
            .clip(RoundedCornerShape(3.dp))
            .background(color.copy(alpha = 0.14f))
            .padding(horizontal = 4.dp, vertical = 1.dp),
    )
}

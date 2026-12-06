package io.github.makeforge.clapi.ui.shared.components.rabbitmq

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import io.github.makeforge.clapi.core.model.RabbitMqConnectionStatus
import io.github.makeforge.clapi.core.model.opencollection.RabbitMqOperationMode
import io.github.makeforge.clapi.ui.shared.components.AuthEditor
import io.github.makeforge.clapi.ui.shared.components.editor.DualScriptEditorPane
import io.github.makeforge.clapi.ui.shared.components.editor.EditorSubTabBar
import io.github.makeforge.clapi.ui.shared.components.editor.EditorSubTabItem
import io.github.makeforge.clapi.ui.shared.components.editor.PayloadMessagePane
import io.github.makeforge.clapi.ui.shared.components.editor.RequestDocsPane
import io.github.makeforge.clapi.ui.shared.components.editor.WorkspaceSplitLayout
import io.github.makeforge.clapi.ui.shared.components.executor.ackRabbitMqMessage
import io.github.makeforge.clapi.ui.shared.components.executor.executeRabbitMqPublishTab
import io.github.makeforge.clapi.ui.shared.components.executor.executeRabbitMqRpcTab
import io.github.makeforge.clapi.ui.shared.components.executor.nackRabbitMqMessage
import io.github.makeforge.clapi.ui.shared.components.executor.startRabbitMqSubscriptionTab
import io.github.makeforge.clapi.ui.shared.components.executor.stopRabbitMqSubscriptionTab
import io.github.makeforge.clapi.ui.shared.i18n.Strings
import io.github.makeforge.clapi.ui.shared.shortcuts.onSaveHotkey
import io.github.makeforge.clapi.ui.shared.state.AppState
import io.github.makeforge.clapi.ui.shared.state.RabbitMqEditorTab
import io.github.makeforge.clapi.ui.shared.state.RequestTabState
import io.github.makeforge.clapi.ui.shared.state.tab.RabbitMqTabPayload
import io.github.makeforge.clapi.ui.shared.theme.ClapiColors
import kotlinx.serialization.ExperimentalSerializationApi

/**
 * Focused RabbitMQ request editor orchestrator reusing shared `components/editor/` controls
 * and protocol-agnostic [PayloadMessagePane] (zero coupling to WebSocket state or test tags).
 */
@OptIn(ExperimentalSerializationApi::class)
@Composable
fun RabbitMqRequestEditor(
    tab: RequestTabState,
    state: AppState,
    onSave: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val rmq = tab.rabbitMqPayload ?: return
    val scope = state.appScope
    val markDirty = { tab.markDirty() }
    var splitFraction by remember(tab.id) { mutableFloatStateOf(0.55f) }

    val onPrimaryAction: () -> Unit = {
        when (rmq.mode) {
            RabbitMqOperationMode.PUBLISH -> executeRabbitMqPublishTab(scope, state, tab)
            RabbitMqOperationMode.RPC -> executeRabbitMqRpcTab(scope, state, tab)
            RabbitMqOperationMode.SUBSCRIBE -> {
                val active = rmq.runtime.connectionStatus == RabbitMqConnectionStatus.CONNECTED ||
                    rmq.runtime.connectionStatus == RabbitMqConnectionStatus.CONNECTING
                if (active) {
                    stopRabbitMqSubscriptionTab(scope, tab)
                } else {
                    startRabbitMqSubscriptionTab(scope, state, tab)
                }
            }
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(ClapiColors.Background)
            .onSaveHotkey { onSave() }
            .testTag("rabbitmq-request-editor"),
    ) {
        RabbitMqConnectionBar(
            tab = tab,
            state = state,
            onPrimaryAction = onPrimaryAction,
            onSave = onSave,
        )

        WorkspaceSplitLayout(
            state = state,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            allowCollapseAndDetach = false,
            hairline = true,
            splitFractionOverride = splitFraction,
            onSplitFractionOverrideChanged = { splitFraction = it },
            first = {
                RabbitMqLeftPane(
                    tab = tab,
                    rmq = rmq,
                    state = state,
                    markDirty = markDirty,
                )
            },
            second = {
                if (rmq.mode == RabbitMqOperationMode.SUBSCRIBE) {
                    RabbitMqTimelinePane(
                        tab = tab,
                        onAck = { tag -> ackRabbitMqMessage(scope, tab, tag) },
                        onNack = { tag, requeue -> nackRabbitMqMessage(scope, tab, tag, requeue) },
                        state = state,
                    )
                } else {
                    RabbitMqRpcReplyPane(tab = tab, state = state)
                }
            },
        )
    }
}

@OptIn(ExperimentalSerializationApi::class)
@Composable
private fun RabbitMqLeftPane(
    tab: RequestTabState,
    rmq: RabbitMqTabPayload,
    state: AppState,
    markDirty: () -> Unit,
) {
    val visibleTabs = remember(rmq.mode) {
        if (rmq.mode == RabbitMqOperationMode.SUBSCRIBE) {
            RabbitMqEditorTab.entries.filter {
                it != RabbitMqEditorTab.MESSAGE && it != RabbitMqEditorTab.HEADERS
            }
        } else {
            RabbitMqEditorTab.entries.toList()
        }
    }
    val effectiveSelectedTab = if (rmq.selectedTab in visibleTabs) {
        rmq.selectedTab
    } else {
        visibleTabs.first()
    }

    Column(modifier = Modifier.fillMaxSize()) {
        EditorSubTabBar(
            tabs = visibleTabs.map { editorTab ->
                EditorSubTabItem(
                    id = editorTab,
                    label = editorTab.label,
                    testTag = "rabbitmq-tab-${editorTab.name.lowercase()}",
                    badgeCount = when (editorTab) {
                        RabbitMqEditorTab.HEADERS -> rmq.headers.count { it.key.isNotBlank() }
                        RabbitMqEditorTab.MESSAGE -> rmq.messageVariants.variants.size.takeIf { it > 0 }
                        else -> null
                    },
                )
            },
            selectedTab = effectiveSelectedTab,
            onTabSelected = { rmq.selectedTab = it },
            barTestTag = "rabbitmq-editor-tabs",
            rowTestTag = "rabbitmq-editor-tab-row",
            scrollbarTestTag = "rabbitmq-editor-tabs-scrollbar",
        )

        Box(modifier = Modifier.weight(1f).fillMaxWidth().padding(8.dp)) {
            when (effectiveSelectedTab) {
                RabbitMqEditorTab.MESSAGE -> PayloadMessagePane(
                    variantsState = rmq.messageVariants,
                    onDirty = markDirty,
                    testTagPrefix = "rabbitmq",
                    showSendButton = false,
                    showCursorPosition = state.settings.showEditorPositionIndicator,
                )
                RabbitMqEditorTab.AMQP -> RabbitMqAmqpTab(tab = tab)
                RabbitMqEditorTab.HEADERS -> RabbitMqHeadersPropsTab(tab = tab, state = state)
                RabbitMqEditorTab.AUTH -> AuthEditor(
                    tab = tab,
                    state = state,
                    onDirty = markDirty,
                )
                RabbitMqEditorTab.SCRIPTS -> if (rmq.mode == RabbitMqOperationMode.SUBSCRIBE) {
                    DualScriptEditorPane(
                        scripts = rmq.scripts,
                        state = state,
                        tab = tab,
                        onDirty = markDirty,
                        singlePhaseTitle = Strings.t("on_message_script"),
                        singlePhaseUsesTestScript = true,
                    )
                } else {
                    DualScriptEditorPane(
                        scripts = rmq.scripts,
                        state = state,
                        tab = tab,
                        onDirty = markDirty,
                        prePhaseTestTag = "rabbitmq-script-tab-pre",
                        postPhaseTestTag = "rabbitmq-script-tab-post",
                    )
                }
                RabbitMqEditorTab.SETTINGS -> RabbitMqSettingsTab(tab = tab)
                RabbitMqEditorTab.DOCS -> RequestDocsPane(
                    docs = rmq.docs,
                    onDocsChange = { rmq.docs = it; markDirty() },
                    placeholder = Strings.t("rabbitmq_docs_placeholder"),
                    testTagPrefix = "rabbitmq-docs-editor",
                )
            }
        }
    }
}

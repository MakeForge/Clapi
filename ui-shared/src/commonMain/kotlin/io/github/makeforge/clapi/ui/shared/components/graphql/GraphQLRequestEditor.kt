package io.github.makeforge.clapi.ui.shared.components.graphql

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import io.github.makeforge.clapi.ui.shared.components.AuthEditor
import io.github.makeforge.clapi.ui.shared.components.KeyValueEditor
import io.github.makeforge.clapi.ui.shared.components.editor.DualScriptEditorPane
import io.github.makeforge.clapi.ui.shared.components.editor.EditorSubTabBar
import io.github.makeforge.clapi.ui.shared.components.editor.EditorSubTabItem
import io.github.makeforge.clapi.ui.shared.components.editor.RequestDocsPane
import io.github.makeforge.clapi.ui.shared.i18n.Strings
import io.github.makeforge.clapi.ui.shared.shortcuts.onSaveHotkey
import io.github.makeforge.clapi.ui.shared.state.AppState
import io.github.makeforge.clapi.ui.shared.state.GraphQLEditorTab
import io.github.makeforge.clapi.ui.shared.state.RequestTabState
import io.github.makeforge.clapi.ui.shared.theme.ClapiColors
import kotlinx.serialization.ExperimentalSerializationApi

/**
 * Focused GraphQL request editor orchestrator reusing shared editor building blocks.
 */
@OptIn(ExperimentalSerializationApi::class)
@Composable
fun GraphQLRequestEditor(
    tab: RequestTabState,
    state: AppState,
    onSend: () -> Unit,
    onSave: () -> Unit,
    modifier: Modifier = Modifier,
    onCancel: () -> Unit = {},
) {
    val gql = tab.graphQlPayload ?: return
    val markDirty = { tab.markDirty() }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(ClapiColors.Background)
            .onSaveHotkey { onSave() }
            .testTag("graphql-request-editor"),
    ) {
        GraphQLAddressBar(
            tab = tab,
            state = state,
            onSend = onSend,
            onCancel = onCancel,
            onSave = onSave,
            markDirty = markDirty,
        )

        EditorSubTabBar(
            tabs = GraphQLEditorTab.entries.map { editorTab ->
                EditorSubTabItem(
                    id = editorTab,
                    label = editorTab.label,
                    testTag = "graphql-tab-${editorTab.name.lowercase()}",
                    badgeCount = when (editorTab) {
                        GraphQLEditorTab.HEADERS -> gql.headers.size
                        GraphQLEditorTab.PARAMS -> gql.params.size
                        else -> null
                    },
                )
            },
            selectedTab = gql.selectedTab,
            onTabSelected = { gql.selectedTab = it },
            barTestTag = "graphql-editor-tabs",
            rowTestTag = "graphql-editor-tab-row",
            scrollbarTestTag = "graphql-editor-tabs-scrollbar",
        )

        Box(modifier = Modifier.weight(1f).fillMaxWidth().padding(4.dp)) {
            when (gql.selectedTab) {
                GraphQLEditorTab.BODY -> GraphQLBodyPane(
                    gql = gql,
                    state = state,
                    markDirty = markDirty,
                )
                GraphQLEditorTab.HEADERS -> KeyValueEditor(
                    entries = gql.headers,
                    tag = "headers",
                    state = state,
                    tab = tab,
                    onDirty = markDirty,
                )
                GraphQLEditorTab.PARAMS -> KeyValueEditor(
                    entries = gql.params,
                    tag = "params",
                    state = state,
                    tab = tab,
                    onDirty = markDirty,
                )
                GraphQLEditorTab.AUTH -> AuthEditor(
                    tab = tab,
                    state = state,
                    onDirty = markDirty,
                )
                GraphQLEditorTab.SCRIPTS -> DualScriptEditorPane(
                    scripts = gql.scripts,
                    state = state,
                    tab = tab,
                    onDirty = markDirty,
                    prePhaseTestTag = "graphql-script-tab-0",
                    postPhaseTestTag = "graphql-script-tab-1",
                )
                GraphQLEditorTab.SETTINGS -> GraphQLSettingsPane(
                    gql = gql,
                    markDirty = markDirty,
                )
                GraphQLEditorTab.DOCS -> RequestDocsPane(
                    docs = gql.docs,
                    onDocsChange = { gql.docs = it; markDirty() },
                    placeholder = Strings.t("graphql_docs_placeholder"),
                    testTagPrefix = "graphql-docs-editor",
                )
            }
        }
    }
}

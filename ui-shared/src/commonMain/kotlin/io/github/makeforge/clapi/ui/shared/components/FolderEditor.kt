package io.github.makeforge.clapi.ui.shared.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.makeforge.clapi.ui.shared.generated.resources.Res
import io.github.makeforge.clapi.ui.shared.generated.resources.ic_folder
import io.github.makeforge.clapi.ui.shared.generated.resources.ic_save
import io.github.makeforge.clapi.ui.shared.i18n.Strings
import io.github.makeforge.clapi.ui.shared.platform.DocsLinks
import io.github.makeforge.clapi.ui.shared.shortcuts.onSaveHotkey
import io.github.makeforge.clapi.ui.shared.state.AppState
import io.github.makeforge.clapi.ui.shared.state.RequestEditorTab
import io.github.makeforge.clapi.ui.shared.state.RequestTabState
import io.github.makeforge.clapi.ui.shared.theme.ClapiColors
import org.jetbrains.compose.resources.painterResource

/**
 * Dedicated editor for configuring folder request defaults (variables, headers,
 * authentication, and scripts) which cascade down to descendant requests.
 */
@Composable
fun FolderEditor(
    tab: RequestTabState,
    state: AppState,
    onSave: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val folderPayload = tab.folderPayload ?: return
    val markDirty = { tab.markDirty() }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(ClapiColors.Background)
            .onSaveHotkey { onSave() }
            .testTag("folder-editor"),
    ) {
        // Header bar displaying folder icon, name, and Save button
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .background(ClapiColors.Surface)
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(painter = painterResource(Res.drawable.ic_folder),
                contentDescription = null,
                tint = ClapiColors.Tertiary,
                modifier = Modifier.size(20.dp),
            )
            Text(
                text = tab.name,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = ClapiColors.OnSurface,
                modifier = Modifier.weight(1f).testTag("folder-editor-title"),
            )
            DocsHelpButton(
                url = DocsLinks.folders,
                tooltip = "Folders documentation",
                tag = "folder-docs-btn",
            )
            Button(
                onClick = onSave,
                colors = ButtonDefaults.buttonColors(
                    containerColor = ClapiColors.Primary,
                    contentColor = ClapiColors.OnPrimary,
                ),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                shape = RoundedCornerShape(6.dp),
                modifier = Modifier.height(32.dp).testTag("folder-save-button"),
            ) {
                Icon(painter = painterResource(Res.drawable.ic_save),
                    contentDescription = null,
                    modifier = Modifier.size(16.dp).padding(end = 4.dp),
                )
                Text(Strings.save, fontSize = 12.sp)
            }
        }

        val availableTabs = listOf(
            RequestEditorTab.VARIABLES,
            RequestEditorTab.HEADERS,
            RequestEditorTab.AUTH,
            RequestEditorTab.PRE_REQUEST,
            RequestEditorTab.TESTS,
        )

        EditorTabBar(
            selectedTab = tab.selectedEditorTab,
            onTabSelected = { tab.selectedEditorTab = it },
            paramCount = 0,
            variableCount = folderPayload.variables.size,
            headerCount = folderPayload.headers.size,
            availableTabs = availableTabs,
        )

        Box(modifier = Modifier.weight(1f).fillMaxWidth().padding(1.dp)) {
            when (folderPayload.selectedTab) {
                io.github.makeforge.clapi.ui.shared.state.FolderEditorTab.VARIABLES -> KeyValueEditor(
                    entries = folderPayload.variables,
                    tag = "variable",
                    state = state,
                    tab = tab,
                ) { markDirty() }
                io.github.makeforge.clapi.ui.shared.state.FolderEditorTab.HEADERS -> KeyValueEditor(
                    entries = folderPayload.headers,
                    tag = "header",
                    state = state,
                    tab = tab,
                ) { markDirty() }
                io.github.makeforge.clapi.ui.shared.state.FolderEditorTab.AUTH -> AuthEditor(tab, state) {
                    markDirty()
                }
                io.github.makeforge.clapi.ui.shared.state.FolderEditorTab.PRE_REQUEST -> ScriptEditor(
                    script = folderPayload.scripts.preRequestScript,
                    onScriptChanged = { folderPayload.scripts.preRequestScript = it; markDirty() },
                    title = "Pre-request Script",
                    showCursorPosition = state.settings.showEditorPositionIndicator,
                    availableVariables = getAvailableVariables(state, tab),
                )
                io.github.makeforge.clapi.ui.shared.state.FolderEditorTab.TESTS -> ScriptEditor(
                    script = folderPayload.scripts.testScript,
                    onScriptChanged = { folderPayload.scripts.testScript = it; markDirty() },
                    title = "Post-request Script",
                    showCursorPosition = state.settings.showEditorPositionIndicator,
                    availableVariables = getAvailableVariables(state, tab),
                )
            }
        }
    }
}

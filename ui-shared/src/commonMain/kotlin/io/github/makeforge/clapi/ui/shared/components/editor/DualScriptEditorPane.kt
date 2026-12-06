package io.github.makeforge.clapi.ui.shared.components.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.makeforge.clapi.ui.shared.components.ScriptEditor
import io.github.makeforge.clapi.ui.shared.components.getAvailableVariables
import io.github.makeforge.clapi.ui.shared.components.handPointerHover
import io.github.makeforge.clapi.ui.shared.i18n.Strings
import io.github.makeforge.clapi.ui.shared.state.AppState
import io.github.makeforge.clapi.ui.shared.state.RequestTabState
import io.github.makeforge.clapi.ui.shared.state.tab.ScriptsState
import io.github.makeforge.clapi.ui.shared.theme.ClapiColors
import kotlinx.serialization.ExperimentalSerializationApi

/**
 * Unified script editing pane supporting both dual-phase (Pre-request / Post-request)
 * and single-phase (WebSocket Handshake / RabbitMQ On-Message) script modes.
 *
 * Consistently wires variable autocomplete suggestions and the cursor-position indicator setting.
 */
@OptIn(ExperimentalSerializationApi::class)
@Composable
fun DualScriptEditorPane(
    scripts: ScriptsState,
    state: AppState,
    tab: RequestTabState,
    onDirty: () -> Unit,
    modifier: Modifier = Modifier,
    singlePhaseTitle: String? = null,
    singlePhaseUsesTestScript: Boolean = false,
    prePhaseTestTag: String = "script-tab-pre",
    postPhaseTestTag: String = "script-tab-post",
) {
    val availableVariables = getAvailableVariables(state, tab)
    val showCursorPosition = state.settings.showEditorPositionIndicator

    if (singlePhaseTitle != null) {
        Box(modifier = modifier.fillMaxSize()) {
            ScriptEditor(
                script = if (singlePhaseUsesTestScript) scripts.testScript else scripts.preRequestScript,
                onScriptChanged = {
                    if (singlePhaseUsesTestScript) scripts.testScript = it else scripts.preRequestScript = it
                    onDirty()
                },
                title = singlePhaseTitle,
                showCursorPosition = showCursorPosition,
                availableVariables = availableVariables,
            )
        }
        return
    }

    var selectedPhase by remember(tab.id) { mutableIntStateOf(0) }

    Column(modifier = modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(ClapiColors.Surface)
                .border(1.dp, ClapiColors.Border, RoundedCornerShape(6.dp))
                .padding(horizontal = 8.dp, vertical = 5.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            listOf(
                Triple(0, Strings.t("pre_request_script"), prePhaseTestTag),
                Triple(1, Strings.t("post_request_script"), postPhaseTestTag),
            ).forEach { (idx, label, tag) ->
                val active = selectedPhase == idx
                val interactionSource = remember(idx) { MutableInteractionSource() }
                val hovered by interactionSource.collectIsHoveredAsState()
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(
                            when {
                                active -> ClapiColors.Primary.copy(alpha = 0.16f)
                                hovered -> ClapiColors.HoverOverlay
                                else -> Color.Transparent
                            },
                        )
                        .border(
                            width = 1.dp,
                            color = if (active) ClapiColors.Primary else ClapiColors.Border,
                            shape = RoundedCornerShape(6.dp),
                        )
                        .hoverable(interactionSource)
                        .handPointerHover()
                        .clickable { selectedPhase = idx }
                        .padding(horizontal = 12.dp, vertical = 4.dp)
                        .testTag(tag),
                ) {
                    Text(
                        text = label,
                        fontSize = 12.sp,
                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (active) ClapiColors.Primary else ClapiColors.OnSurfaceVariant,
                    )
                }
            }
        }

        Spacer(Modifier.height(4.dp))

        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            if (selectedPhase == 0) {
                ScriptEditor(
                    script = scripts.preRequestScript,
                    onScriptChanged = {
                        scripts.preRequestScript = it
                        onDirty()
                    },
                    title = Strings.t("pre_request_script"),
                    showCursorPosition = showCursorPosition,
                    availableVariables = availableVariables,
                )
            } else {
                ScriptEditor(
                    script = scripts.testScript,
                    onScriptChanged = {
                        scripts.testScript = it
                        onDirty()
                    },
                    title = Strings.t("post_request_script"),
                    showCursorPosition = showCursorPosition,
                    availableVariables = availableVariables,
                )
            }
        }
    }
}

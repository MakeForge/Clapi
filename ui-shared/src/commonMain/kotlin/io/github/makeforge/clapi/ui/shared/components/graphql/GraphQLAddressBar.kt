package io.github.makeforge.clapi.ui.shared.components.graphql

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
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
import io.github.makeforge.clapi.ui.shared.components.DenseDropdownMenuItem
import io.github.makeforge.clapi.ui.shared.components.DocsHelpButton
import io.github.makeforge.clapi.ui.shared.components.GraphQLBadge
import io.github.makeforge.clapi.ui.shared.components.editor.EditorSaveButton
import io.github.makeforge.clapi.ui.shared.components.editor.RequestUrlField
import io.github.makeforge.clapi.ui.shared.components.editor.SendStopButton
import io.github.makeforge.clapi.ui.shared.components.handPointerHover
import io.github.makeforge.clapi.ui.shared.generated.resources.Res
import io.github.makeforge.clapi.ui.shared.generated.resources.ic_arrow_drop_down
import io.github.makeforge.clapi.ui.shared.platform.DocsLinks
import io.github.makeforge.clapi.ui.shared.state.AppState
import io.github.makeforge.clapi.ui.shared.state.RequestTabState
import io.github.makeforge.clapi.ui.shared.theme.ClapiColors
import io.github.makeforge.clapi.ui.shared.theme.CodeFontFamily
import org.jetbrains.compose.resources.painterResource

@Composable
fun GraphQLAddressBar(
    tab: RequestTabState,
    state: AppState,
    onSend: () -> Unit,
    onCancel: () -> Unit,
    onSave: () -> Unit,
    markDirty: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val gql = tab.graphQlPayload ?: return
    var methodMenuExpanded by remember { mutableStateOf(false) }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(ClapiColors.Surface)
            .border(width = 1.dp, color = ClapiColors.Border)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        GraphQLBadge(compact = false)

        Box {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(ClapiColors.SurfaceContainer)
                    .border(1.dp, ClapiColors.Border, RoundedCornerShape(6.dp))
                    .handPointerHover()
                    .clickable { methodMenuExpanded = true }
                    .padding(horizontal = 10.dp, vertical = 7.dp)
                    .testTag("graphql-method-selector"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = gql.httpMethod,
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.sp,
                    fontFamily = CodeFontFamily,
                    color = ClapiColors.MethodGraphQl,
                )
                Icon(
                    painter = painterResource(Res.drawable.ic_arrow_drop_down),
                    contentDescription = null,
                    tint = ClapiColors.OnSurfaceDim,
                    modifier = Modifier.size(14.dp),
                )
            }

            DropdownMenu(
                expanded = methodMenuExpanded,
                onDismissRequest = { methodMenuExpanded = false },
            ) {
                listOf("POST", "GET").forEach { m ->
                    DenseDropdownMenuItem(
                        text = {
                            Text(
                                text = m,
                                fontWeight = if (gql.httpMethod == m) FontWeight.Bold else FontWeight.Normal,
                                color = if (gql.httpMethod == m) ClapiColors.MethodGraphQl else ClapiColors.OnSurface,
                                fontFamily = CodeFontFamily,
                            )
                        },
                        onClick = {
                            gql.httpMethod = m
                            methodMenuExpanded = false
                            markDirty()
                        },
                        modifier = Modifier.testTag("graphql-method-option-$m"),
                    )
                }
            }
        }

        RequestUrlField(
            value = gql.url,
            onValueChange = { newUrl ->
                gql.url = newUrl
                markDirty()
            },
            placeholder = "https://example.com/graphql",
            state = state,
            tab = tab,
            undoStack = gql.urlUndoStack,
            modifier = Modifier.weight(1f),
            inputTestTag = "graphql-url-input",
        )

        SendStopButton(
            isLoading = gql.responseState.isLoading,
            onSend = onSend,
            onCancel = onCancel,
            accentColor = ClapiColors.MethodGraphQl,
            sendTestTag = "graphql-send-button",
            stopTestTag = "graphql-stop-button",
        )

        EditorSaveButton(isLoading = false, onClick = onSave)

        DocsHelpButton(
            url = DocsLinks.graphql,
            tooltip = "GraphQL documentation",
            tag = "graphql-docs-button",
            size = 32.dp,
        )
    }
}

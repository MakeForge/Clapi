package io.github.makeforge.clapi.ui.shared.components.graphql

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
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
import io.github.makeforge.clapi.ui.shared.components.CodeEditor
import io.github.makeforge.clapi.ui.shared.components.SyntaxLanguage
import io.github.makeforge.clapi.ui.shared.components.VerticalSplitPane
import io.github.makeforge.clapi.ui.shared.components.editor.MessageVariantStrip
import io.github.makeforge.clapi.ui.shared.components.editor.RenameVariantDialog
import io.github.makeforge.clapi.ui.shared.components.editor.VariantChipItem
import io.github.makeforge.clapi.ui.shared.components.formatGraphQL
import io.github.makeforge.clapi.ui.shared.components.formatJsonSafe
import io.github.makeforge.clapi.ui.shared.components.handPointerHover
import io.github.makeforge.clapi.ui.shared.generated.resources.Res
import io.github.makeforge.clapi.ui.shared.generated.resources.ic_format_align_left
import io.github.makeforge.clapi.ui.shared.i18n.Strings
import io.github.makeforge.clapi.ui.shared.state.AppState
import io.github.makeforge.clapi.ui.shared.state.tab.GraphQlTabPayload
import io.github.makeforge.clapi.ui.shared.theme.ClapiColors
import io.github.makeforge.clapi.ui.shared.theme.CodeFontFamily
import kotlinx.serialization.ExperimentalSerializationApi
import org.jetbrains.compose.resources.painterResource

/**
 * GraphQL Query + Variables split body pane with shared [MessageVariantStrip] and draggable [RenameVariantDialog].
 */
@OptIn(ExperimentalSerializationApi::class)
@Composable
fun GraphQLBodyPane(
    gql: GraphQlTabPayload,
    state: AppState,
    markDirty: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var splitFraction by remember { mutableFloatStateOf(0.65f) }
    var renamingVariantIndex by remember { mutableStateOf<Int?>(null) }
    var renameTitleValue by remember { mutableStateOf("") }

    renamingVariantIndex?.let { idx ->
        RenameVariantDialog(
            title = Strings.t("rename_variant"),
            value = renameTitleValue,
            onValueChange = { renameTitleValue = it },
            onDismiss = { renamingVariantIndex = null },
            onConfirm = {
                if (gql.renameVariant(idx, renameTitleValue)) {
                    markDirty()
                }
                renamingVariantIndex = null
            },
            inputTestTag = "graphql-rename-variant-input",
            confirmTestTag = "graphql-rename-variant-confirm",
        )
    }

    Column(modifier = modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(ClapiColors.Surface)
                .border(1.dp, ClapiColors.Border, RoundedCornerShape(6.dp))
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MessageVariantStrip(
                variants = gql.variants.map { VariantChipItem(it.title) },
                activeIndex = gql.activeVariantIndex,
                onSelect = {
                    gql.selectVariant(it)
                    markDirty()
                },
                onAdd = {
                    gql.addVariant()
                    markDirty()
                },
                onRenameRequest = { idx ->
                    renameTitleValue = gql.variants.getOrNull(idx)?.title.orEmpty()
                    renamingVariantIndex = idx
                },
                onDelete = { idx ->
                    if (gql.deleteVariant(idx)) {
                        markDirty()
                    }
                },
                testTagPrefix = "graphql",
                leadingLabel = "VARIANTS:",
                showEmptyDefaultChip = true,
                modifier = Modifier.fillMaxWidth(),
            )
        }

        Spacer(Modifier.height(4.dp))

        VerticalSplitPane(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            splitFraction = splitFraction,
            onSplitChanged = { splitFraction = it },
            first = {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .border(1.dp, ClapiColors.Border, RoundedCornerShape(4.dp)),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(ClapiColors.Surface)
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = "GRAPHQL QUERY",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = ClapiColors.MethodGraphQl,
                            fontFamily = CodeFontFamily,
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .background(ClapiColors.MethodGraphQl.copy(alpha = 0.1f))
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                        Spacer(Modifier.weight(1f))
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .handPointerHover()
                                .clickable {
                                    gql.effectiveQuery = formatGraphQL(gql.effectiveQuery)
                                    markDirty()
                                }
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                                .testTag("graphql-prettify-button"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                painter = painterResource(Res.drawable.ic_format_align_left),
                                contentDescription = Strings.t("graphql_prettify"),
                                tint = ClapiColors.OnSurfaceDim,
                                modifier = Modifier.size(14.dp),
                            )
                            Text(
                                text = Strings.t("graphql_prettify"),
                                fontSize = 11.sp,
                                color = ClapiColors.OnSurfaceDim,
                            )
                        }
                    }

                    Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                        CodeEditor(
                            text = gql.effectiveQuery,
                            onTextChange = {
                                gql.effectiveQuery = it
                                markDirty()
                            },
                            language = SyntaxLanguage.GRAPHQL,
                            placeholder = "query {\n  \n}",
                            modifier = Modifier.fillMaxSize(),
                            showToolbar = true,
                            enableFolding = true,
                            enableSearch = true,
                            enableFormat = true,
                            enableWordWrap = true,
                            enableCopy = true,
                            showCursorPosition = state.settings.showEditorPositionIndicator,
                            testTagPrefix = "graphql-query-editor",
                        )
                    }
                }
            },
            second = {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .border(1.dp, ClapiColors.Border, RoundedCornerShape(4.dp)),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(ClapiColors.Surface)
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = "VARIABLES (JSON)",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = ClapiColors.StatusWarning,
                            fontFamily = CodeFontFamily,
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .background(ClapiColors.StatusWarning.copy(alpha = 0.1f))
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                        Spacer(Modifier.weight(1f))
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .handPointerHover()
                                .clickable {
                                    gql.effectiveVariables = formatJsonSafe(gql.effectiveVariables)
                                    markDirty()
                                }
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                                .testTag("graphql-format-variables-button"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                painter = painterResource(Res.drawable.ic_format_align_left),
                                contentDescription = Strings.format,
                                tint = ClapiColors.OnSurfaceDim,
                                modifier = Modifier.size(14.dp),
                            )
                            Text(
                                text = Strings.format,
                                fontSize = 11.sp,
                                color = ClapiColors.OnSurfaceDim,
                            )
                        }
                    }

                    Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                        CodeEditor(
                            text = gql.effectiveVariables,
                            onTextChange = {
                                gql.effectiveVariables = it
                                markDirty()
                            },
                            language = SyntaxLanguage.JSON,
                            placeholder = "{\n  \n}",
                            modifier = Modifier.fillMaxSize(),
                            showToolbar = true,
                            enableFolding = true,
                            enableSearch = true,
                            enableFormat = true,
                            enableWordWrap = true,
                            enableCopy = true,
                            showCursorPosition = state.settings.showEditorPositionIndicator,
                            testTagPrefix = "graphql-variables-editor",
                        )
                    }
                }
            },
        )
    }
}

package io.github.makeforge.clapi.ui.shared.components.editor

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import io.github.makeforge.clapi.core.network.VariableResolver
import io.github.makeforge.clapi.ui.shared.components.VariableAwareTextField
import io.github.makeforge.clapi.ui.shared.components.handPointerHover
import io.github.makeforge.clapi.ui.shared.generated.resources.Res
import io.github.makeforge.clapi.ui.shared.generated.resources.ic_close
import io.github.makeforge.clapi.ui.shared.generated.resources.ic_content_copy
import io.github.makeforge.clapi.ui.shared.generated.resources.ic_visibility
import io.github.makeforge.clapi.ui.shared.i18n.Strings
import io.github.makeforge.clapi.ui.shared.platform.copyToClipboard
import io.github.makeforge.clapi.ui.shared.state.AppState
import io.github.makeforge.clapi.ui.shared.state.RequestTabState
import io.github.makeforge.clapi.ui.shared.theme.ClapiColors
import io.github.makeforge.clapi.ui.shared.theme.CodeFontFamily
import org.jetbrains.compose.resources.painterResource

/**
 * Shared variable-aware endpoint/broker URL field with integrated Resolved URL Preview popup.
 * Reused across HTTP, gRPC, GraphQL, WebSocket, and RabbitMQ address bars.
 */
@Composable
fun RequestUrlField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    state: AppState?,
    tab: RequestTabState?,
    undoStack: ArrayDeque<String>?,
    modifier: Modifier = Modifier,
    inputTestTag: String = "url-input",
    showResolvedPreview: Boolean = true,
) {
    var showPreviewPopup by remember { mutableStateOf(false) }
    var urlTextWidth by remember { mutableIntStateOf(0) }
    val density = LocalDensity.current

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(ClapiColors.SurfaceContainer)
            .border(1.dp, ClapiColors.Border, RoundedCornerShape(8.dp))
            .padding(start = 8.dp, end = 4.dp, top = 2.dp, bottom = 2.dp)
            .onSizeChanged { urlTextWidth = it.width },
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(modifier = Modifier.weight(1f)) {
                VariableAwareTextField(
                    value = value,
                    onValueChange = onValueChange,
                    placeholder = placeholder,
                    textStyle = TextStyle(
                        color = ClapiColors.OnSurface,
                        fontSize = 14.sp,
                        fontFamily = CodeFontFamily,
                    ),
                    state = state,
                    tab = tab,
                    undoStack = undoStack,
                    modifier = Modifier.fillMaxWidth().testTag(inputTestTag),
                )
            }

            if (showResolvedPreview) {
                IconButton(
                    onClick = { showPreviewPopup = !showPreviewPopup },
                    modifier = Modifier
                        .size(24.dp)
                        .testTag("preview-resolved-url-btn")
                        .handPointerHover(),
                ) {
                    Icon(
                        painter = painterResource(Res.drawable.ic_visibility),
                        contentDescription = Strings.t("resolved_url_preview"),
                        tint = if (showPreviewPopup) ClapiColors.Primary else ClapiColors.OnSurfaceDim,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }

        if (showResolvedPreview && showPreviewPopup) {
            val resolvedUrl = remember(value, state, tab, showPreviewPopup) {
                if (state != null) {
                    val layers = state.activeVariableLayers(tab)
                    val dynamicVars = state.activeDynamicVariables(tab)
                    VariableResolver.resolve(
                        value = value,
                        variableLayers = layers,
                        removeUnresolved = false,
                        userDynamicVariables = dynamicVars,
                    )
                } else {
                    value
                }
            }
            val popupWidthDp = with(density) { urlTextWidth.toDp() }

            Popup(
                alignment = Alignment.TopStart,
                offset = IntOffset(x = 0, y = 38),
                properties = PopupProperties(focusable = false),
                onDismissRequest = { showPreviewPopup = false },
            ) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = ClapiColors.Surface,
                    tonalElevation = 8.dp,
                    shadowElevation = 8.dp,
                    border = BorderStroke(1.dp, ClapiColors.Border),
                    modifier = Modifier
                        .width(popupWidthDp.coerceAtLeast(360.dp))
                        .testTag("preview-resolved-url-popup"),
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = Strings.t("resolved_url_preview"),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = ClapiColors.OnSurface,
                            )
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                IconButton(
                                    onClick = { runCatching { copyToClipboard(resolvedUrl) } },
                                    modifier = Modifier.size(24.dp).handPointerHover().testTag("copy-resolved-url-btn"),
                                ) {
                                    Icon(
                                        painter = painterResource(Res.drawable.ic_content_copy),
                                        contentDescription = Strings.copy,
                                        tint = ClapiColors.OnSurfaceDim,
                                        modifier = Modifier.size(14.dp),
                                    )
                                }
                                IconButton(
                                    onClick = { showPreviewPopup = false },
                                    modifier = Modifier.size(24.dp).handPointerHover().testTag("close-resolved-url-popup-btn"),
                                ) {
                                    Icon(
                                        painter = painterResource(Res.drawable.ic_close),
                                        contentDescription = Strings.close,
                                        tint = ClapiColors.OnSurfaceDim,
                                        modifier = Modifier.size(14.dp),
                                    )
                                }
                            }
                        }

                        SelectionContainer {
                            Text(
                                text = resolvedUrl.ifBlank { Strings.t("empty_url_placeholder") },
                                fontFamily = CodeFontFamily,
                                fontSize = 13.sp,
                                color = if (resolvedUrl.isBlank()) ClapiColors.OnSurfaceDim else ClapiColors.Primary,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(ClapiColors.SurfaceContainer)
                                    .border(1.dp, ClapiColors.Border, RoundedCornerShape(6.dp))
                                    .padding(horizontal = 10.dp, vertical = 8.dp)
                                    .testTag("resolved-url-text"),
                            )
                        }
                    }
                }
            }
        }
    }
}

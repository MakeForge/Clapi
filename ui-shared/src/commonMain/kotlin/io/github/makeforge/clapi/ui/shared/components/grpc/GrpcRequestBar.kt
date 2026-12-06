package io.github.makeforge.clapi.ui.shared.components.grpc

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.makeforge.clapi.core.network.grpc.ProtoMethodInfo
import io.github.makeforge.clapi.ui.shared.components.DenseDropdownMenuItem
import io.github.makeforge.clapi.ui.shared.components.DocsHelpButton
import io.github.makeforge.clapi.ui.shared.components.GrpcBadge
import io.github.makeforge.clapi.ui.shared.components.HoverTooltip
import io.github.makeforge.clapi.ui.shared.components.editor.EditorSaveButton
import io.github.makeforge.clapi.ui.shared.components.editor.RequestUrlField
import io.github.makeforge.clapi.ui.shared.components.editor.SendStopButton
import io.github.makeforge.clapi.ui.shared.components.handPointerHover
import io.github.makeforge.clapi.ui.shared.generated.resources.Res
import io.github.makeforge.clapi.ui.shared.generated.resources.ic_arrow_drop_down
import io.github.makeforge.clapi.ui.shared.generated.resources.ic_description
import io.github.makeforge.clapi.ui.shared.platform.DocsLinks
import io.github.makeforge.clapi.ui.shared.state.AppState
import io.github.makeforge.clapi.ui.shared.state.RequestTabState
import io.github.makeforge.clapi.ui.shared.state.tab.GrpcTabPayload
import io.github.makeforge.clapi.ui.shared.theme.ClapiColors
import io.github.makeforge.clapi.ui.shared.theme.CodeFontFamily
import org.jetbrains.compose.resources.painterResource

/**
 * Top request bar for gRPC requests reusing [RequestUrlField], [SendStopButton], and [EditorSaveButton].
 */
@Composable
fun GrpcRequestBar(
    tab: RequestTabState,
    grpc: GrpcTabPayload,
    state: AppState,
    onUrlChanged: (String) -> Unit,
    onOpenProtoDialog: () -> Unit,
    onMethodSelected: (ProtoMethodInfo) -> Unit,
    onSend: () -> Unit,
    onCancel: () -> Unit,
    onSave: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var methodMenuExpanded by remember { mutableStateOf(false) }
    val protoTooltip = remember(grpc.protoFilePath) {
        val path = grpc.protoFilePath?.trim().orEmpty()
        if (path.isEmpty()) {
            "Select Proto File"
        } else {
            val fileName = path.substringAfterLast('/').substringAfterLast('\\').ifBlank { path }
            "Proto: $fileName"
        }
    }
    val methodLabel = grpc.grpcMethod?.takeIf { it.isNotBlank() } ?: "Select Method"

    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(ClapiColors.Surface)
            .padding(8.dp)
            .testTag("grpc-request-bar"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        GrpcBadge()

        RequestUrlField(
            value = grpc.url,
            onValueChange = onUrlChanged,
            placeholder = "Enter gRPC server URL (e.g. localhost:50051)…",
            state = state,
            tab = tab,
            undoStack = grpc.urlUndoStack,
            modifier = Modifier.weight(1f),
            inputTestTag = "url-input",
        )

        HoverTooltip(tooltip = protoTooltip) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(ClapiColors.SurfaceContainer)
                    .border(1.dp, ClapiColors.Border, RoundedCornerShape(8.dp))
                    .handPointerHover()
                    .clickable(onClick = onOpenProtoDialog)
                    .padding(horizontal = 10.dp, vertical = 9.dp)
                    .testTag("grpc-proto-button"),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = painterResource(Res.drawable.ic_description),
                    contentDescription = protoTooltip,
                    tint = ClapiColors.MethodPatch,
                    modifier = Modifier.size(16.dp),
                )
            }
        }

        Box {
            Row(
                modifier = Modifier
                    .widthIn(min = 140.dp, max = 260.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(ClapiColors.SurfaceContainer)
                    .border(1.dp, ClapiColors.Border, RoundedCornerShape(8.dp))
                    .handPointerHover()
                    .clickable { methodMenuExpanded = true }
                    .padding(horizontal = 10.dp, vertical = 8.dp)
                    .testTag("grpc-method-dropdown"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = methodLabel,
                    color = if (grpc.grpcMethod.isNullOrBlank()) ClapiColors.OnSurfaceDim else ClapiColors.OnSurface,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                Spacer(Modifier.width(4.dp))
                Icon(
                    painter = painterResource(Res.drawable.ic_arrow_drop_down),
                    contentDescription = null,
                    tint = ClapiColors.OnSurfaceDim,
                    modifier = Modifier.size(18.dp),
                )
            }

            DropdownMenu(
                expanded = methodMenuExpanded,
                onDismissRequest = { methodMenuExpanded = false },
            ) {
                if (grpc.availableMethods.isEmpty()) {
                    DenseDropdownMenuItem(
                        text = {
                            Text(
                                text = "Select a .proto file first",
                                color = ClapiColors.OnSurfaceDim,
                                fontSize = 12.sp,
                            )
                        },
                        onClick = {
                            methodMenuExpanded = false
                            onOpenProtoDialog()
                        },
                        modifier = Modifier.testTag("grpc-method-empty-item"),
                    )
                } else {
                    grpc.availableMethods.forEach { methodInfo ->
                        DenseDropdownMenuItem(
                            text = {
                                Text(
                                    text = methodInfo.fullMethodName,
                                    color = ClapiColors.OnSurface,
                                    fontSize = 12.sp,
                                    fontFamily = CodeFontFamily,
                                )
                            },
                            onClick = {
                                onMethodSelected(methodInfo)
                                methodMenuExpanded = false
                            },
                            modifier = Modifier.testTag("grpc-method-item-${methodInfo.fullMethodName}"),
                        )
                    }
                }
            }
        }

        SendStopButton(
            isLoading = grpc.responseState.isLoading,
            onSend = onSend,
            onCancel = onCancel,
        )

        EditorSaveButton(
            isLoading = grpc.responseState.isLoading,
            onClick = onSave,
        )

        DocsHelpButton(
            url = DocsLinks.grpc,
            tooltip = "gRPC documentation",
            tag = "grpc-docs-button",
            size = 32.dp,
        )
    }
}

package io.github.makeforge.clapi.ui.shared.components.grpc

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.makeforge.clapi.ui.shared.components.CodeEditor
import io.github.makeforge.clapi.ui.shared.components.SyntaxLanguage
import io.github.makeforge.clapi.ui.shared.components.findVariableTokenRangeAtOffset
import io.github.makeforge.clapi.ui.shared.components.getAvailableVariables
import io.github.makeforge.clapi.ui.shared.components.variable.VariableEditorPopup
import io.github.makeforge.clapi.ui.shared.components.variableRangesForLine
import io.github.makeforge.clapi.ui.shared.state.AppState
import io.github.makeforge.clapi.ui.shared.state.RequestTabState
import io.github.makeforge.clapi.ui.shared.state.tab.GrpcTabPayload
import kotlinx.serialization.ExperimentalSerializationApi

@OptIn(ExperimentalSerializationApi::class)
@Composable
fun GrpcMessageEditor(
    tab: RequestTabState,
    grpc: GrpcTabPayload,
    state: AppState,
    onDirty: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val definedVarNames: Set<String> = state.allDefinedVariableNames(tab)
    var popupVariable by remember { mutableStateOf<String?>(null) }
    var popupRange by remember { mutableStateOf<IntRange?>(null) }
    val allowJson5 = state.settings.allowJson5InJsonBodies
    val bodyViewModel = remember(grpc, allowJson5) {
        grpc.getOrCreateMessageViewModel(
            initialText = grpc.messageBody,
            allowJson5 = allowJson5,
        )
    }

    Box(modifier = modifier.fillMaxSize().padding(8.dp)) {
        CodeEditor(
            text = grpc.messageBody,
            onTextChange = {
                grpc.messageBody = it
                onDirty()
            },
            language = SyntaxLanguage.JSON,
            modifier = Modifier.fillMaxSize(),
            showToolbar = true,
            enableFolding = true,
            enableSearch = true,
            enableFormat = true,
            enableWordWrap = true,
            enableCopy = true,
            enableDownload = false,
            showCursorPosition = state.settings.showEditorPositionIndicator,
            placeholder = "{\n  \"key\": \"value\"\n}",
            testTagPrefix = "grpc-message-editor",
            onCursorTap = { offset ->
                val found = if (offset >= 0) findVariableTokenRangeAtOffset(grpc.messageBody, offset) else null
                popupRange = found?.first
                popupVariable = found?.second
            },
            lineVariableSpans = { lineText, _ ->
                variableRangesForLine(lineText, definedVarNames)
            },
            allowJson5 = allowJson5,
            availableVariables = getAvailableVariables(state, tab),
            externalViewModel = bodyViewModel,
        )

        if (popupVariable != null) {
            VariableEditorPopup(
                variableName = popupVariable!!,
                state = state,
                tab = tab,
                onDismiss = {
                    popupVariable = null
                    popupRange = null
                },
                onApply = { newVarToken ->
                    val tokenToReplace = "{{${popupVariable!!}}}"
                    val targetRange = popupRange?.takeIf {
                        it.first in grpc.messageBody.indices && it.last in grpc.messageBody.indices &&
                            grpc.messageBody.substring(it) == tokenToReplace
                    }
                    val newContent = if (targetRange != null) {
                        grpc.messageBody.replaceRange(targetRange, "{{$newVarToken}}")
                    } else if (grpc.messageBody.contains(tokenToReplace)) {
                        grpc.messageBody.replaceFirst(tokenToReplace, "{{$newVarToken}}")
                    } else {
                        grpc.messageBody
                    }
                    grpc.messageBody = newContent
                    onDirty()
                },
            )
        }
    }
}

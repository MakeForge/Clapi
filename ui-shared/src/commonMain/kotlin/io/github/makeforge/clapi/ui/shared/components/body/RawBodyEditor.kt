// Modified by MakeForge (2026)
package io.github.makeforge.clapi.ui.shared.components.body

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.makeforge.clapi.core.model.BodyType
import io.github.makeforge.clapi.ui.shared.components.CodeEditor
import io.github.makeforge.clapi.ui.shared.components.SyntaxLanguage
import io.github.makeforge.clapi.ui.shared.components.VariableEditorPopup
import io.github.makeforge.clapi.ui.shared.components.findVariableTokenRangeAtOffset
import io.github.makeforge.clapi.ui.shared.components.getAvailableVariables
import io.github.makeforge.clapi.ui.shared.components.variableRangesForLine
import io.github.makeforge.clapi.ui.shared.state.AppState
import io.github.makeforge.clapi.ui.shared.state.RequestTabState
import io.github.makeforge.clapi.ui.shared.state.tab.HttpBodyState
import io.github.makeforge.clapi.ui.shared.theme.ClapiColors

internal fun bodyTypeToLanguage(bodyType: BodyType): SyntaxLanguage = when (bodyType) {
    BodyType.JSON       -> SyntaxLanguage.JSON
    BodyType.XML        -> SyntaxLanguage.XML
    BodyType.HTML       -> SyntaxLanguage.HTML
    BodyType.JAVASCRIPT -> SyntaxLanguage.JAVASCRIPT
    BodyType.GRAPHQL    -> SyntaxLanguage.GRAPHQL
    else                -> SyntaxLanguage.PLAIN
}

@kotlinx.serialization.ExperimentalSerializationApi
@Composable
internal fun RawBodyEditor(
    body: HttpBodyState,
    tab: RequestTabState,
    state: AppState,
    onDirty: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val language = bodyTypeToLanguage(body.bodyType)
    var bodyPopupVariable by remember { mutableStateOf<String?>(null) }
    var bodyPopupRange by remember { mutableStateOf<IntRange?>(null) }

    val definedVarNames: Set<String> by remember(state, tab) {
        derivedStateOf {
            state.allDefinedVariableNames(tab)
        }
    }
    val availableVars = remember(state, tab, definedVarNames) {
        getAvailableVariables(state, tab)
    }
    val hasVariableTokens = remember(body.bodyContent) {
        body.bodyContent.contains("{{")
    }
    val variableHighlightProvider = remember(hasVariableTokens, definedVarNames) {
        if (hasVariableTokens) {
            { line: String, _: Int -> variableRangesForLine(line, definedVarNames) }
        } else null
    }

    val allowJson5 = state.settings.allowJson5InJsonBodies
    val validationPaused = shouldPauseValidation(body.bodyContent.length)

    Column(modifier = modifier.fillMaxSize()) {
        if (validationPaused) {
            Text(
                text = "\u26A0 Validation paused \u2014 file too large (> 20 MB)",
                fontSize = 11.sp,
                color = ClapiColors.OnSurfaceDim,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 3.dp),
            )
        }
        Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
            val bodyViewModel = body.getOrCreateBodyViewModel(
                bodyType = body.bodyType,
                initialText = body.bodyContent,
                languageMode = language.toLanguageMode(),
                allowJson5 = allowJson5 && language == SyntaxLanguage.JSON,
            )
            CodeEditor(
                text = body.bodyContent,
                onTextChange = { body.bodyContent = it; onDirty() },
                language = language,
                modifier = Modifier.fillMaxSize(),
                showToolbar = true,
                enableFolding = language != SyntaxLanguage.PLAIN,
                enableSearch = true,
                enableFormat = language != SyntaxLanguage.PLAIN,
                enableWordWrap = true,
                enableCopy = true,
                enableDownload = false,
                showCursorPosition = state.settings.showEditorPositionIndicator,
                allowJson5 = allowJson5 && language == SyntaxLanguage.JSON,
                placeholder = when (body.bodyType) {
                    BodyType.JSON       -> "{\n  \n}"
                    BodyType.XML        -> "<root>\n  \n</root>"
                    BodyType.HTML       -> "<html>\n  <body></body>\n</html>"
                    BodyType.JAVASCRIPT -> "// script\n"
                    BodyType.GRAPHQL    -> "query {\n  \n}"
                    else                -> "Enter request body\u2026"
                },
                testTagPrefix = "body-editor",
                onCursorTap = { offset ->
                    val found = if (offset >= 0) findVariableTokenRangeAtOffset(body.bodyContent, offset) else null
                    bodyPopupRange = found?.first
                    bodyPopupVariable = found?.second
                },
                lineVariableSpans = variableHighlightProvider,
                availableVariables = availableVars,
                variableTypes = state.activeVariableTypes(tab),
                externalViewModel = bodyViewModel,
            )

            bodyPopupVariable?.let { variableName ->
                VariableEditorPopup(
                    variableName = variableName,
                    state = state,
                    tab = tab,
                    onDismiss = {
                        bodyPopupVariable = null
                        bodyPopupRange = null
                    },
                    onApply = { newVarToken ->
                        val tokenToReplace = "{{$variableName}}"
                        val targetRange = bodyPopupRange?.takeIf {
                            it.first in body.bodyContent.indices && it.last in body.bodyContent.indices &&
                                body.bodyContent.substring(it) == tokenToReplace
                        }
                        val newContent = if (targetRange != null) {
                            body.bodyContent.replaceRange(targetRange, "{{$newVarToken}}")
                        } else if (body.bodyContent.contains(tokenToReplace)) {
                            body.bodyContent.replaceFirst(tokenToReplace, "{{$newVarToken}}")
                        } else {
                            body.bodyContent
                        }
                        body.bodyContent = newContent
                        onDirty()
                    },
                )
            }
        }
    }
}

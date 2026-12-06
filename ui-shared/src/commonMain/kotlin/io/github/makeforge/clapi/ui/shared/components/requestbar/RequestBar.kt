package io.github.makeforge.clapi.ui.shared.components.requestbar

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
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
import io.github.makeforge.clapi.core.model.HttpMethodType
import io.github.makeforge.clapi.ui.shared.components.CopyFormatOption
import io.github.makeforge.clapi.ui.shared.components.DenseDropdownMenuItem
import io.github.makeforge.clapi.ui.shared.components.editor.EditorSaveButton
import io.github.makeforge.clapi.ui.shared.components.editor.RequestUrlField
import io.github.makeforge.clapi.ui.shared.components.editor.SendStopButton
import io.github.makeforge.clapi.ui.shared.components.handPointerHover
import io.github.makeforge.clapi.ui.shared.generated.resources.Res
import io.github.makeforge.clapi.ui.shared.generated.resources.ic_arrow_drop_down
import io.github.makeforge.clapi.ui.shared.state.AppState
import io.github.makeforge.clapi.ui.shared.state.RequestTabState
import io.github.makeforge.clapi.ui.shared.theme.ClapiColors
import io.github.makeforge.clapi.ui.shared.theme.httpMethodColor
import org.jetbrains.compose.resources.painterResource

/**
 * Focused HTTP request bar reusing [RequestUrlField], [SendStopButton],
 * [EditorSaveButton], [RetryConfigButton], and [CopyFormatButton].
 */
@Composable
fun RequestBar(
    method: HttpMethodType,
    onMethodChanged: (HttpMethodType) -> Unit,
    url: String,
    onUrlChanged: (String) -> Unit,
    isLoading: Boolean,
    onSend: () -> Unit,
    onSave: () -> Unit,
    retryEnabled: Boolean,
    retryCount: Int,
    retryDelayMs: Long,
    onRetryEnabledChanged: (Boolean) -> Unit,
    onRetryCountChanged: (Int) -> Unit,
    onRetryDelayChanged: (Long) -> Unit,
    modifier: Modifier = Modifier,
    onCancel: () -> Unit = {},
    copyFormats: List<CopyFormatOption> = emptyList(),
    state: AppState? = null,
    tab: RequestTabState? = state?.activeTab,
    urlUndoStack: ArrayDeque<String>? = null,
) {
    val urlInput: @Composable (Modifier) -> Unit = { boxModifier ->
        RequestUrlField(
            value = url,
            onValueChange = onUrlChanged,
            placeholder = "Enter request URL…",
            state = state,
            tab = tab,
            undoStack = urlUndoStack,
            modifier = boxModifier,
            inputTestTag = "url-input",
        )
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .background(ClapiColors.Surface)
            .padding(horizontal = 6.dp, vertical = 6.dp)
            .testTag("request-bar"),
    ) {
        if (maxWidth < 400.dp) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    MethodDropdown(method, onMethodChanged)
                    urlInput(Modifier.weight(1f))
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.End),
                ) {
                    SendStopButton(isLoading = isLoading, onSend = onSend, onCancel = onCancel)
                    EditorSaveButton(isLoading = isLoading, onClick = onSave)
                    RetryConfigButton(
                        retryEnabled = retryEnabled,
                        retryCount = retryCount,
                        retryDelayMs = retryDelayMs,
                        isLoading = isLoading,
                        onRetryEnabledChanged = onRetryEnabledChanged,
                        onRetryCountChanged = onRetryCountChanged,
                        onRetryDelayChanged = onRetryDelayChanged,
                    )
                    CopyFormatButton(isLoading = isLoading, copyFormats = copyFormats)
                }
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                MethodDropdown(method, onMethodChanged)
                urlInput(Modifier.weight(1f))
                SendStopButton(isLoading = isLoading, onSend = onSend, onCancel = onCancel)
                EditorSaveButton(isLoading = isLoading, onClick = onSave)
                RetryConfigButton(
                    retryEnabled = retryEnabled,
                    retryCount = retryCount,
                    retryDelayMs = retryDelayMs,
                    isLoading = isLoading,
                    onRetryEnabledChanged = onRetryEnabledChanged,
                    onRetryCountChanged = onRetryCountChanged,
                    onRetryDelayChanged = onRetryDelayChanged,
                )
                CopyFormatButton(isLoading = isLoading, copyFormats = copyFormats)
            }
        }
    }
}

@Composable
private fun MethodDropdown(
    method: HttpMethodType,
    onMethodChanged: (HttpMethodType) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val color = httpMethodColor(method)

    Box {
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .background(color.copy(alpha = 0.12f))
                .border(1.dp, color.copy(alpha = 0.3f), RoundedCornerShape(8.dp))
                .handPointerHover()
                .clickable { expanded = true }
                .padding(horizontal = 10.dp, vertical = 8.dp)
                .testTag("method-dropdown"),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(method.name, color = color, fontWeight = FontWeight.Bold, fontSize = 13.sp)
            Spacer(Modifier.width(2.dp))
            Icon(
                painter = painterResource(Res.drawable.ic_arrow_drop_down),
                contentDescription = null,
                tint = color,
                modifier = Modifier.size(18.dp),
            )
        }

        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            HttpMethodType.entries.forEach { m ->
                DenseDropdownMenuItem(
                    text = { Text(m.name, color = httpMethodColor(m), fontWeight = FontWeight.Bold, fontSize = 13.sp) },
                    onClick = { onMethodChanged(m); expanded = false },
                )
            }
        }
    }
}

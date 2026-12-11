package io.github.makeforge.clapi.ui.shared.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import io.github.makeforge.clapi.core.storage.git.GitChangeKind
import io.github.makeforge.clapi.core.storage.git.GitFileChange
import io.github.makeforge.clapi.ui.shared.generated.resources.Res
import io.github.makeforge.clapi.ui.shared.generated.resources.ic_content_copy
import io.github.makeforge.clapi.ui.shared.generated.resources.ic_difference
import io.github.makeforge.clapi.ui.shared.i18n.Strings
import io.github.makeforge.clapi.ui.shared.platform.PlatformHorizontalScrollbar
import io.github.makeforge.clapi.ui.shared.platform.PlatformLazyVerticalScrollbar
import io.github.makeforge.clapi.ui.shared.platform.copyToClipboard
import io.github.makeforge.clapi.ui.shared.theme.ClapiColors
import io.github.makeforge.clapi.ui.shared.theme.CodeFontFamily
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.painterResource

/**
 * Read-only unified diff viewer dialog for a single changed file in a Git-synced repository.
 */
@Composable
fun GitFileDiffDialog(
    fileChange: GitFileChange,
    diffText: String?,
    isLoading: Boolean,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    useDialogWindow: Boolean = true,
) {
    val scope = rememberCoroutineScope()
    var copiedFeedback by remember { mutableStateOf(false) }
    val dragState = rememberDraggableDialogState()

    val kindLabel = when (fileChange.changeKind) {
        GitChangeKind.MODIFIED -> "Modified"
        GitChangeKind.ADDED, GitChangeKind.UNTRACKED -> "Added"
        GitChangeKind.DELETED -> "Deleted"
        GitChangeKind.CONFLICTED -> "Conflicted"
    }
    val kindColor = when (fileChange.changeKind) {
        GitChangeKind.ADDED, GitChangeKind.UNTRACKED -> ClapiColors.StatusSuccess
        GitChangeKind.DELETED, GitChangeKind.CONFLICTED -> ClapiColors.Error
        GitChangeKind.MODIFIED -> ClapiColors.Primary
    }

    val diffLines = remember(diffText) {
        diffText?.lines().orEmpty()
    }

    val dialogCard: @Composable () -> Unit = {
        Column(
            modifier = modifier
                .draggableDialogCard(dragState, cornerRadius = 8.dp)
                .widthIn(min = 640.dp, max = 920.dp)
                .heightIn(min = 360.dp, max = 640.dp)
                .onPreviewKeyEvent { event ->
                    if (event.type == KeyEventType.KeyDown && event.key == Key.Escape) {
                        onDismiss()
                        true
                    } else {
                        false
                    }
                }
                .testTag("git-diff-dialog"),
        ) {
            DialogTitleBar(
                title = "${Strings.gitDiffTitle} — ${fileChange.relativePath.substringAfterLast('/').substringAfterLast('\\')}",
                titleTag = "git-diff-dialog-title",
                subtitle = "${fileChange.relativePath} • ${Strings.gitDiffReadOnly}",
                icon = painterResource(Res.drawable.ic_difference),
                actions = {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(kindColor.copy(alpha = 0.14f))
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    ) {
                        Text(
                            text = kindLabel,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            color = kindColor,
                        )
                    }
                    if (!isLoading && !diffText.isNullOrBlank()) {
                        IconButtonWithTooltip(
                            onClick = {
                                copyToClipboard(diffText)
                                copiedFeedback = true
                                scope.launch {
                                    delay(1500)
                                    copiedFeedback = false
                                }
                            },
                            tooltip = if (copiedFeedback) Strings.gitDiffCopied else Strings.gitDiffCopy,
                            modifier = Modifier.size(26.dp).testTag("git-diff-copy-button"),
                        ) {
                            Icon(
                                painter = painterResource(Res.drawable.ic_content_copy),
                                contentDescription = Strings.gitDiffCopy,
                                tint = if (copiedFeedback) ClapiColors.StatusSuccess else ClapiColors.OnSurfaceVariant,
                                modifier = Modifier.size(14.dp),
                            )
                        }
                    }
                },
                onClose = onDismiss,
                closeButtonTag = "git-diff-close-icon",
                onDrag = dragState::onDrag,
                cornerRadius = 8.dp,
            )

            HorizontalDivider(color = ClapiColors.Border)

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(16.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(ClapiColors.SurfaceContainer)
                    .border(1.dp, ClapiColors.Border, RoundedCornerShape(6.dp))
                    .testTag("git-diff-content"),
            ) {
                when {
                    isLoading -> {
                        Box(
                            modifier = Modifier.fillMaxWidth().fillMaxHeight(),
                            contentAlignment = Alignment.Center,
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(24.dp),
                                strokeWidth = 2.dp,
                                color = ClapiColors.Primary,
                            )
                        }
                    }
                    diffLines.isEmpty() || diffText.isNullOrBlank() -> {
                        Box(
                            modifier = Modifier.fillMaxWidth().fillMaxHeight().padding(20.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = Strings.gitDiffEmpty,
                                fontSize = 12.sp,
                                color = ClapiColors.OnSurfaceDim,
                            )
                        }
                    }
                    else -> {
                        val listState = rememberLazyListState()
                        val hScrollState = rememberScrollState()

                        SelectionContainer {
                            LazyColumn(
                                state = listState,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .fillMaxHeight()
                                    .padding(end = 10.dp, bottom = 10.dp)
                                    .horizontalScroll(hScrollState),
                                contentPadding = PaddingValues(vertical = 8.dp),
                            ) {
                                itemsIndexed(diffLines, key = { index, _ -> index }) { index, line ->
                                    DiffLineRow(lineNumber = index + 1, line = line)
                                }
                            }
                        }

                        PlatformLazyVerticalScrollbar(
                            listState = listState,
                            modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight().padding(bottom = 10.dp),
                            testTag = "git-diff-vertical-scrollbar",
                        )
                        PlatformHorizontalScrollbar(
                            scrollState = hScrollState,
                            modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(end = 10.dp),
                            testTag = "git-diff-horizontal-scrollbar",
                        )
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Button(
                    onClick = onDismiss,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = ClapiColors.SurfaceContainer,
                        contentColor = ClapiColors.OnSurface,
                    ),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                    shape = RoundedCornerShape(6.dp),
                    modifier = Modifier
                        .height(34.dp)
                        .pointerHoverIcon(PointerIcon.Hand)
                        .testTag("git-diff-close-button"),
                ) {
                    Text(Strings.close, fontSize = 12.sp)
                }
            }
        }
    }

    if (useDialogWindow) {
        Dialog(onDismissRequest = onDismiss) {
            Box(
                modifier = Modifier.draggableDialogBackdrop(dragState, onDismiss = onDismiss),
                contentAlignment = Alignment.Center,
            ) {
                dialogCard()
            }
        }
    } else {
        dialogCard()
    }
}

@Composable
private fun DiffLineRow(
    lineNumber: Int,
    line: String,
    modifier: Modifier = Modifier,
) {
    val isFileHeader = line.startsWith("diff --git") ||
        line.startsWith("index ") ||
        line.startsWith("--- ") ||
        line.startsWith("+++ ")
    val isHunkHeader = line.startsWith("@@")
    val isAdded = !isFileHeader && line.startsWith("+")
    val isRemoved = !isFileHeader && line.startsWith("-")

    val bgColor = when {
        isAdded -> ClapiColors.StatusSuccess.copy(alpha = 0.14f)
        isRemoved -> ClapiColors.Error.copy(alpha = 0.14f)
        isHunkHeader -> ClapiColors.Primary.copy(alpha = 0.10f)
        else -> Color.Transparent
    }
    val textColor = when {
        isAdded -> ClapiColors.StatusSuccess
        isRemoved -> ClapiColors.Error
        isHunkHeader -> ClapiColors.Primary
        isFileHeader -> ClapiColors.OnSurfaceDim
        else -> ClapiColors.OnSurface
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(bgColor)
            .padding(horizontal = 10.dp, vertical = 1.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = lineNumber.toString().padStart(4, ' '),
            fontSize = 11.sp,
            fontFamily = CodeFontFamily,
            color = ClapiColors.OnSurfaceDim,
            softWrap = false,
            modifier = Modifier.width(36.dp),
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = line,
            fontSize = 12.sp,
            fontFamily = CodeFontFamily,
            color = textColor,
            softWrap = false,
            maxLines = 1,
        )
    }
}

package io.github.makeforge.clapi.ui.shared.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import io.github.makeforge.clapi.ui.shared.platform.DocsLinks
import io.github.makeforge.clapi.ui.shared.platform.PlatformLazyVerticalScrollbar
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import io.github.makeforge.clapi.core.storage.git.GitChangeKind
import io.github.makeforge.clapi.core.storage.git.GitConflictException
import io.github.makeforge.clapi.core.storage.git.GitErrorTranslator
import io.github.makeforge.clapi.core.storage.git.GitFileChange
import io.github.makeforge.clapi.ui.shared.generated.resources.Res
import io.github.makeforge.clapi.ui.shared.generated.resources.ic_arrow_downward
import io.github.makeforge.clapi.ui.shared.generated.resources.ic_arrow_upward
import io.github.makeforge.clapi.ui.shared.generated.resources.ic_close
import io.github.makeforge.clapi.ui.shared.generated.resources.ic_difference
import io.github.makeforge.clapi.ui.shared.generated.resources.ic_fork_right
import io.github.makeforge.clapi.ui.shared.generated.resources.ic_keyboard_arrow_down
import io.github.makeforge.clapi.ui.shared.generated.resources.ic_keyboard_arrow_right
import io.github.makeforge.clapi.ui.shared.i18n.Strings
import io.github.makeforge.clapi.ui.shared.persistence.WorkspaceRepository
import io.github.makeforge.clapi.ui.shared.platform.ioDispatcher
import io.github.makeforge.clapi.ui.shared.state.AppState
import io.github.makeforge.clapi.ui.shared.state.LogLevel
import io.github.makeforge.clapi.ui.shared.theme.ClapiColors
import io.github.makeforge.clapi.ui.shared.theme.CodeFontFamily
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.painterResource

@Composable
fun GitSyncDialog(
    state: AppState,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    useDialogWindow: Boolean = true,
) {
    val scope = rememberCoroutineScope()
    val activeTarget = state.activeGitTarget
    if (activeTarget == null) {
        onDismiss()
        return
    }

    val remoteUrl = activeTarget.remoteUrl
    val branch = activeTarget.branch
    val repoDir = state.gitRepositoryManager.getRepositoryDirectory(remoteUrl)
    val gitStatus = state.activeGitStatus
    val changes = gitStatus?.changes.orEmpty()
    val aheadCount = gitStatus?.aheadCount ?: 0
    val behindCount = gitStatus?.behindCount ?: 0
    val groupedChanges = changes.groupBy { it.collectionName }
    val expandedGroups = remember { mutableStateMapOf<String, Boolean>() }

    var commitMessage by remember { mutableStateOf("") }
    var isExecuting by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var conflictWarning by remember { mutableStateOf<String?>(null) }
    var statusSuccessMessage by remember { mutableStateOf<String?>(null) }
    var selectedDiffChange by remember { mutableStateOf<GitFileChange?>(null) }
    var selectedDiffContent by remember { mutableStateOf<String?>(null) }
    var isLoadingDiff by remember { mutableStateOf(false) }

    fun openDiff(change: GitFileChange) {
        selectedDiffChange = change
        selectedDiffContent = null
        isLoadingDiff = true
        scope.launch {
            val diff = withContext(ioDispatcher) {
                state.gitRepositoryManager.getFileDiff(repoDir, change.relativePath, change.changeKind)
            }
            selectedDiffContent = diff
            isLoadingDiff = false
        }
    }

    LaunchedEffect(activeTarget.id, remoteUrl) {
        val refreshed = state.refreshGitStatusForTarget(remoteUrl, branch)
        if (refreshed?.hasConflicts == true) {
            conflictWarning = "Merge conflict detected. Please resolve conflicts using an external Git client."
        }
    }

    val repoShortName = remember(remoteUrl, branch) {
        val repoName = remoteUrl.removeSuffix(".git").substringAfterLast('/').substringAfterLast(':')
            .ifBlank { "Repository" }
        "$repoName / ${gitStatus?.branch ?: branch}"
    }

    fun handleCommit() {
        if (commitMessage.isBlank() || changes.isEmpty()) return
        isExecuting = true
        errorMessage = null
        statusSuccessMessage = null
        scope.launch {
            try {
                val result = withContext(ioDispatcher) {
                    state.gitRepositoryManager.commit(repoDir, commitMessage.trim())
                }
                val refreshed = state.refreshGitStatusForTarget(remoteUrl, branch)
                if (result.isSuccess) {
                    commitMessage = ""
                    statusSuccessMessage = "Changes committed locally."
                    state.log("Git commit succeeded on branch ${refreshed?.branch ?: branch}", LogLevel.SUCCESS)
                } else {
                    errorMessage = GitErrorTranslator.translateStderr(result.stderr.ifBlank { result.stdout })
                    state.log("Git commit failed: $errorMessage", LogLevel.ERROR)
                }
            } catch (e: Exception) {
                errorMessage = GitErrorTranslator.translate(e)
                state.log("Git commit failed: $errorMessage", LogLevel.ERROR)
            } finally {
                isExecuting = false
            }
        }
    }

    fun handlePush() {
        isExecuting = true
        errorMessage = null
        statusSuccessMessage = null
        scope.launch {
            try {
                val result = withContext(ioDispatcher) {
                    state.gitRepositoryManager.push(repoDir, gitStatus?.branch ?: branch)
                }
                state.refreshGitStatusForTarget(remoteUrl, branch)
                if (result.isSuccess) {
                    statusSuccessMessage = "Pushed to origin/${gitStatus?.branch ?: branch}."
                    state.log("Git push succeeded to origin/${gitStatus?.branch ?: branch}", LogLevel.SUCCESS)
                } else {
                    errorMessage = GitErrorTranslator.translateStderr(result.stderr.ifBlank { result.stdout })
                    state.log("Git push failed: $errorMessage", LogLevel.ERROR)
                }
            } catch (e: Exception) {
                errorMessage = GitErrorTranslator.translate(e)
                state.log("Git push failed: $errorMessage", LogLevel.ERROR)
            } finally {
                isExecuting = false
            }
        }
    }

    fun handlePull() {
        isExecuting = true
        errorMessage = null
        conflictWarning = null
        statusSuccessMessage = null
        scope.launch {
            try {
                val effectiveBranch = gitStatus?.branch ?: branch
                val beforeInventory = withContext(ioDispatcher) {
                    WorkspaceRepository.snapshotGitRepositoryInventory(state, remoteUrl)
                }
                val result = withContext(ioDispatcher) {
                    state.gitRepositoryManager.pull(repoDir, effectiveBranch)
                }
                val refreshed = state.refreshGitStatusForTarget(remoteUrl, branch)
                if (refreshed?.hasConflicts == true) {
                    conflictWarning = "Merge conflict detected. Please resolve conflicts using an external Git client."
                    state.log("Merge conflict detected during pull", LogLevel.WARNING)
                } else if (result.isSuccess) {
                    val syncSummary = WorkspaceRepository.syncFromGitRepository(
                        state = state,
                        remoteUrl = remoteUrl,
                        branch = effectiveBranch,
                        beforeInventory = beforeInventory,
                    )
                    state.refreshGitStatusForTarget(remoteUrl, branch)
                    val summarySuffix = syncSummary.describe()?.let { " ($it)" }.orEmpty()
                    statusSuccessMessage = "Pulled latest changes from origin/$effectiveBranch$summarySuffix."
                    state.log("Git pull succeeded from origin/$effectiveBranch$summarySuffix", LogLevel.SUCCESS)
                } else {
                    errorMessage = GitErrorTranslator.translateStderr(result.stderr.ifBlank { result.stdout })
                    state.log("Git pull failed: $errorMessage", LogLevel.ERROR)
                }
            } catch (e: GitConflictException) {
                state.refreshGitStatusForTarget(remoteUrl, branch)
                conflictWarning = "Merge conflict detected. Please resolve conflicts using an external Git client."
                state.log("Merge conflict detected during pull: ${e.message}", LogLevel.WARNING)
            } catch (e: Exception) {
                errorMessage = GitErrorTranslator.translate(e)
                state.log("Git pull failed: $errorMessage", LogLevel.ERROR)
            } finally {
                isExecuting = false
            }
        }
    }

    val dragState = rememberDraggableDialogState()

    val dialogCard: @Composable () -> Unit = {
        Column(
            modifier = modifier
                .draggableDialogCard(dragState, cornerRadius = 8.dp)
                .widthIn(min = 500.dp, max = 620.dp)
                .onPreviewKeyEvent { event ->
                    if (event.type == KeyEventType.KeyDown && event.key == Key.Escape && selectedDiffChange == null) {
                        onDismiss()
                        true
                    } else {
                        false
                    }
                }
                .testTag("git-sync-dialog"),
        ) {
                DialogTitleBar(
                    title = "Git Sync - $repoShortName",
                    titleTag = "git-sync-dialog-title",
                    subtitle = "Synchronize collections with remote repository",
                    icon = painterResource(Res.drawable.ic_fork_right),
                    actions = {
                        DocsHelpButton(
                            url = DocsLinks.gitSync,
                            tooltip = "Git sync documentation",
                            tag = "git-sync-docs-btn",
                            size = 24.dp,
                        )
                    },
                    onClose = onDismiss,
                    closeButtonTag = "git-sync-close-icon",
                    onDrag = dragState::onDrag,
                    cornerRadius = 8.dp,
                )

                Column(
                    modifier = Modifier.padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {

            HorizontalDivider(color = ClapiColors.Border)

            // Conflict / Error / Success banners
            if (conflictWarning != null || gitStatus?.hasConflicts == true) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(6.dp))
                        .background(ClapiColors.Error.copy(alpha = 0.15f))
                        .padding(12.dp)
                        .testTag("git-sync-conflict-banner"),
                ) {
                    Text(
                        text = conflictWarning ?: "Merge conflict detected. Please resolve conflicts using an external Git client.",
                        color = ClapiColors.Error,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                    )
                }
            }

            if (errorMessage != null) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(6.dp))
                        .background(ClapiColors.Error.copy(alpha = 0.15f))
                        .padding(12.dp)
                        .testTag("git-sync-error-banner"),
                ) {
                    SelectionContainer {
                        Text(
                            text = errorMessage!!,
                            color = ClapiColors.Error,
                            fontSize = 12.sp,
                        )
                    }
                }
            }

            if (statusSuccessMessage != null) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(6.dp))
                        .background(ClapiColors.Primary.copy(alpha = 0.15f))
                        .padding(12.dp)
                        .testTag("git-sync-success-banner"),
                ) {
                    SelectionContainer {
                        Text(
                            text = statusSuccessMessage!!,
                            color = ClapiColors.Primary,
                            fontSize = 12.sp,
                        )
                    }
                }
            }

            if (aheadCount > 0 || behindCount > 0) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("git-sync-pending-commits-banner"),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (aheadCount > 0) {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(ClapiColors.Primary.copy(alpha = 0.14f))
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                                .testTag("git-sync-ahead-badge"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Icon(
                                painter = painterResource(Res.drawable.ic_arrow_upward),
                                contentDescription = null,
                                tint = ClapiColors.Primary,
                                modifier = Modifier.size(13.dp),
                            )
                            Text(
                                text = Strings.gitPendingPush(aheadCount),
                                color = ClapiColors.Primary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                            )
                        }
                    }
                    if (behindCount > 0) {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(ClapiColors.StatusInfo.copy(alpha = 0.14f))
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                                .testTag("git-sync-behind-badge"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Icon(
                                painter = painterResource(Res.drawable.ic_arrow_downward),
                                contentDescription = null,
                                tint = ClapiColors.StatusInfo,
                                modifier = Modifier.size(13.dp),
                            )
                            Text(
                                text = Strings.gitBehindRemote(behindCount),
                                color = ClapiColors.StatusInfo,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                            )
                        }
                    }
                }
            }

            // Uncommitted Changes Section
            Text(
                text = Strings.gitChanges,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = ClapiColors.OnSurface,
            )

            if (changes.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(6.dp))
                        .background(ClapiColors.SurfaceContainer)
                        .padding(16.dp)
                        .testTag("git-sync-clean-state"),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = if (aheadCount > 0) Strings.gitPendingPush(aheadCount) else Strings.gitUpToDate,
                        color = if (aheadCount > 0) ClapiColors.Primary else ClapiColors.OnSurfaceDim,
                        fontSize = 12.sp,
                    )
                }
            } else {
                val changesListState = rememberLazyListState()
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 200.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(ClapiColors.SurfaceContainer),
                ) {
                    LazyColumn(
                        state = changesListState,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(end = 10.dp, start = 8.dp, top = 8.dp, bottom = 8.dp)
                            .testTag("git-sync-changes-list"),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        groupedChanges.forEach { (collectionFolder, colChanges) ->
                            val isExpanded = expandedGroups[collectionFolder] ?: true
                            val displayCollectionName = state.collections.firstOrNull {
                                state.gitRepositoryManager.sanitizeCollectionName(it.name) == collectionFolder
                            }?.name ?: collectionFolder

                            item(key = "header_$collectionFolder") {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(4.dp))
                                        .clickable { expandedGroups[collectionFolder] = !isExpanded }
                                        .padding(horizontal = 6.dp, vertical = 4.dp)
                                        .testTag("git-sync-group-$collectionFolder"),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Icon(
                                        painter = if (isExpanded) painterResource(Res.drawable.ic_keyboard_arrow_down) else painterResource(Res.drawable.ic_keyboard_arrow_right),
                                        contentDescription = null,
                                        tint = ClapiColors.OnSurfaceDim,
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Text(
                                        text = "$displayCollectionName (${colChanges.size} change${if (colChanges.size == 1) "" else "s"})",
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = ClapiColors.OnSurface,
                                    )
                                }
                            }

                            if (isExpanded) {
                                items(colChanges, key = { it.relativePath }) { change ->
                                    val fileWithinCollection = change.relativePath
                                        .removePrefix("$collectionFolder/")
                                        .removePrefix("$collectionFolder\\")
                                    val kindLabel = when (change.changeKind) {
                                        GitChangeKind.MODIFIED -> "Modified"
                                        GitChangeKind.ADDED, GitChangeKind.UNTRACKED -> "Added"
                                        GitChangeKind.DELETED -> "Deleted"
                                        GitChangeKind.CONFLICTED -> "Conflicted"
                                    }
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(start = 24.dp, end = 8.dp, top = 2.dp, bottom = 2.dp)
                                            .testTag("git-sync-file-${change.relativePath}"),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                    ) {
                                        Text(
                                            text = "• $fileWithinCollection",
                                            fontSize = 12.sp,
                                            fontFamily = CodeFontFamily,
                                            color = ClapiColors.OnSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f),
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        Text(
                                            text = "($kindLabel)",
                                            fontSize = 11.sp,
                                            color = if (change.changeKind == GitChangeKind.CONFLICTED) ClapiColors.Error else ClapiColors.OnSurfaceDim,
                                        )
                                        if (change.additions > 0 || change.deletions > 0) {
                                            Spacer(Modifier.width(6.dp))
                                            Row(
                                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                modifier = Modifier.testTag("git-sync-file-stats-${change.relativePath}"),
                                            ) {
                                                if (change.additions > 0) {
                                                    Text(
                                                        text = "+${change.additions}",
                                                        fontSize = 11.sp,
                                                        fontFamily = CodeFontFamily,
                                                        fontWeight = FontWeight.Medium,
                                                        color = ClapiColors.StatusSuccess,
                                                    )
                                                }
                                                if (change.deletions > 0) {
                                                    Text(
                                                        text = "-${change.deletions}",
                                                        fontSize = 11.sp,
                                                        fontFamily = CodeFontFamily,
                                                        fontWeight = FontWeight.Medium,
                                                        color = ClapiColors.Error,
                                                    )
                                                }
                                            }
                                        }
                                        Spacer(Modifier.width(4.dp))
                                        IconButtonWithTooltip(
                                            onClick = { openDiff(change) },
                                            tooltip = Strings.gitViewDiff,
                                            modifier = Modifier
                                                .size(22.dp)
                                                .testTag("git-sync-diff-button-${change.relativePath}"),
                                        ) {
                                            Icon(
                                                painter = painterResource(Res.drawable.ic_difference),
                                                contentDescription = Strings.gitViewDiff,
                                                tint = ClapiColors.OnSurfaceVariant,
                                                modifier = Modifier.size(14.dp),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                    PlatformLazyVerticalScrollbar(
                        listState = changesListState,
                        modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight(),
                        testTag = "git-sync-changes-scrollbar",
                    )
                }
            }

            // Commit Section
            val (commitMessageTfv, onCommitMessageChange) = rememberAutoSelectTextFieldValue(
                value = commitMessage,
                onValueChange = { commitMessage = it },
            )
            OutlinedTextField(
                value = commitMessageTfv,
                onValueChange = onCommitMessageChange,
                label = { Text(Strings.gitCommitMessage) },
                placeholder = { Text(Strings.gitCommitMessage) },
                minLines = 2,
                maxLines = 4,
                modifier = Modifier
                    .fillMaxWidth()
                    .autoFocus(enabled = changes.isNotEmpty())
                    .testTag("git-sync-commit-message"),
            )

            // Actions Footer
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { handlePull() },
                        enabled = !isExecuting,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = ClapiColors.SurfaceContainer,
                            contentColor = ClapiColors.OnSurface,
                        ),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        shape = RoundedCornerShape(6.dp),
                        modifier = Modifier.height(34.dp).testTag("git-sync-pull-button"),
                    ) {
                        Text(Strings.gitPull, fontSize = 12.sp)
                    }

                    Button(
                        onClick = { handleCommit() },
                        enabled = !isExecuting && commitMessage.isNotBlank() && changes.isNotEmpty(),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = ClapiColors.Primary,
                            contentColor = ClapiColors.OnPrimary,
                            disabledContainerColor = ClapiColors.SurfaceContainer,
                            disabledContentColor = ClapiColors.OnSurfaceDim,
                        ),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        shape = RoundedCornerShape(6.dp),
                        modifier = Modifier.height(34.dp).testTag("git-sync-commit-button"),
                    ) {
                        Text(Strings.gitCommit, fontSize = 12.sp)
                    }

                    val highlightPush = changes.isEmpty() && aheadCount > 0
                    Button(
                        onClick = { handlePush() },
                        enabled = !isExecuting,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (highlightPush) ClapiColors.Primary else ClapiColors.SurfaceContainer,
                            contentColor = if (highlightPush) ClapiColors.OnPrimary else ClapiColors.OnSurface,
                        ),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        shape = RoundedCornerShape(6.dp),
                        modifier = Modifier
                            .height(34.dp)
                            .pointerHoverIcon(PointerIcon.Hand)
                            .testTag("git-sync-push-button"),
                    ) {
                        Text(
                            text = if (aheadCount > 0) "${Strings.gitPush} ($aheadCount)" else Strings.gitPush,
                            fontSize = 12.sp,
                        )
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (isExecuting) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = ClapiColors.Primary,
                        )
                    }
                    Button(
                        onClick = onDismiss,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = ClapiColors.SurfaceContainer,
                            contentColor = ClapiColors.OnSurface,
                        ),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        shape = RoundedCornerShape(6.dp),
                        modifier = Modifier.height(34.dp).testTag("git-sync-close-button"),
                    ) {
                        Text(Strings.close, fontSize = 12.sp)
                    }
                }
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

    val diffTarget = selectedDiffChange
    if (diffTarget != null) {
        GitFileDiffDialog(
            fileChange = diffTarget,
            diffText = selectedDiffContent,
            isLoading = isLoadingDiff,
            onDismiss = {
                selectedDiffChange = null
                selectedDiffContent = null
            },
            useDialogWindow = useDialogWindow,
        )
    }
}

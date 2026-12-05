package io.github.makeforge.clapi.ui.shared.components.mockserver

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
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
import io.github.makeforge.clapi.core.model.storage.GitStorageConfig
import io.github.makeforge.clapi.core.model.storage.StorageExtension
import io.github.makeforge.clapi.core.model.storage.StorageType
import io.github.makeforge.clapi.core.storage.git.GitErrorTranslator
import io.github.makeforge.clapi.ui.shared.components.DialogTitleBar
import io.github.makeforge.clapi.ui.shared.components.DocsHelpButton
import io.github.makeforge.clapi.ui.shared.components.draggableDialogCard
import io.github.makeforge.clapi.ui.shared.components.rememberDraggableDialogState
import io.github.makeforge.clapi.ui.shared.generated.resources.Res
import io.github.makeforge.clapi.ui.shared.generated.resources.ic_storage
import io.github.makeforge.clapi.ui.shared.i18n.Strings
import io.github.makeforge.clapi.ui.shared.persistence.WorkspaceRepository
import io.github.makeforge.clapi.ui.shared.platform.DocsLinks
import io.github.makeforge.clapi.ui.shared.platform.ioDispatcher
import io.github.makeforge.clapi.ui.shared.state.AppState
import io.github.makeforge.clapi.ui.shared.state.LogLevel
import io.github.makeforge.clapi.ui.shared.theme.ClapiColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.painterResource

/**
 * Storage configuration dialog for a Mock Server (Local vs Git Sync).
 * Reuses [StorageExtension] so a mock server can live in its own Git repo or share a repo
 * alongside Collections (`<repo>/<sanitizedMockName>/mock.clapi.yaml`).
 */
@Composable
fun MockServerStorageDialog(
    mockId: String,
    state: AppState,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val record = remember(mockId) { state.mockServerManager.findRecord(mockId) }
    if (record == null) {
        onDismiss()
        return
    }

    val scope = rememberCoroutineScope()
    var storageType by remember(mockId) { mutableStateOf(record.storage.type) }
    var remoteUrl by remember(mockId) { mutableStateOf(record.gitRemoteUrl) }
    var branch by remember(mockId) { mutableStateOf(record.gitBranch.ifBlank { "main" }) }
    var isSaving by remember(mockId) { mutableStateOf(false) }
    var errorMessage by remember(mockId) { mutableStateOf<String?>(null) }

    val canSave = !isSaving && (
        storageType == StorageType.LOCAL ||
            (remoteUrl.trim().isNotEmpty() && branch.trim().isNotEmpty())
        )

    val dragState = rememberDraggableDialogState()

    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = modifier
                .draggableDialogCard(dragState, cornerRadius = 8.dp)
                .widthIn(min = 460.dp, max = 560.dp)
                .onPreviewKeyEvent { event ->
                    if (event.type == KeyEventType.KeyDown && event.key == Key.Escape) {
                        onDismiss()
                        true
                    } else false
                }
                .testTag("mock-storage-dialog"),
        ) {
            DialogTitleBar(
                title = "${Strings.mockStorageTitle} — ${record.displayName}",
                titleTag = "mock-storage-dialog-title",
                subtitle = Strings.storageType,
                icon = painterResource(Res.drawable.ic_storage),
                actions = {
                    DocsHelpButton(
                        url = DocsLinks.mockServers,
                        tooltip = Strings.t("mock_docs_tooltip"),
                        tag = "mock-storage-docs-btn",
                        size = 24.dp,
                    )
                },
                onClose = onDismiss,
                closeButtonTag = "mock-storage-close-button",
                onDrag = dragState::onDrag,
                cornerRadius = 8.dp,
            )

            HorizontalDivider(color = ClapiColors.Border)

            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .pointerHoverIcon(PointerIcon.Hand)
                            .clickable { storageType = StorageType.LOCAL; errorMessage = null }
                            .padding(end = 8.dp)
                            .testTag("mock-storage-radio-local"),
                    ) {
                        RadioButton(
                            selected = storageType == StorageType.LOCAL,
                            onClick = { storageType = StorageType.LOCAL; errorMessage = null },
                        )
                        Text(Strings.storageLocal, style = MaterialTheme.typography.bodyMedium, color = ClapiColors.OnSurface)
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .pointerHoverIcon(PointerIcon.Hand)
                            .clickable { storageType = StorageType.GIT; errorMessage = null }
                            .padding(end = 8.dp)
                            .testTag("mock-storage-radio-git"),
                    ) {
                        RadioButton(
                            selected = storageType == StorageType.GIT,
                            onClick = { storageType = StorageType.GIT; errorMessage = null },
                        )
                        Text(Strings.storageGit, style = MaterialTheme.typography.bodyMedium, color = ClapiColors.OnSurface)
                    }
                }

                if (storageType == StorageType.LOCAL) {
                    Text(
                        text = Strings.t("mock_storage_local_desc"),
                        style = MaterialTheme.typography.bodySmall,
                        color = ClapiColors.OnSurfaceVariant,
                        modifier = Modifier.testTag("mock-storage-local-description"),
                    )
                } else {
                    Text(
                        text = Strings.t("mock_storage_git_desc"),
                        style = MaterialTheme.typography.bodySmall,
                        color = ClapiColors.OnSurfaceVariant,
                    )
                    OutlinedTextField(
                        value = remoteUrl,
                        onValueChange = { remoteUrl = it; errorMessage = null },
                        label = { Text(Strings.storageGitRemoteUrl) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("mock-storage-git-remote-url"),
                    )
                    OutlinedTextField(
                        value = branch,
                        onValueChange = { branch = it; errorMessage = null },
                        label = { Text(Strings.storageGitBranch) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("mock-storage-git-branch"),
                    )
                    Text(
                        text = Strings.storageGitCredentialsNote,
                        fontSize = 11.sp,
                        color = ClapiColors.OnSurfaceDim,
                    )
                }

                if (!errorMessage.isNullOrBlank()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(6.dp))
                            .background(ClapiColors.Error.copy(alpha = 0.14f))
                            .padding(10.dp)
                            .testTag("mock-storage-error"),
                    ) {
                        Text(
                            text = errorMessage.orEmpty(),
                            color = ClapiColors.Error,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }

                Spacer(Modifier.height(4.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedButton(
                        onClick = onDismiss,
                        enabled = !isSaving,
                        modifier = Modifier.pointerHoverIcon(PointerIcon.Hand),
                    ) {
                        Text(Strings.cancel)
                    }
                    Spacer(Modifier.size(8.dp))
                    Button(
                        onClick = {
                            isSaving = true
                            errorMessage = null
                            scope.launch {
                                try {
                                    val newExt = if (storageType == StorageType.GIT) {
                                        val cleanUrl = remoteUrl.trim()
                                        val cleanBranch = branch.trim().ifBlank { "main" }
                                        withContext(ioDispatcher) {
                                            state.gitRepositoryManager.ensureClonedOrCheckedOut(cleanUrl, cleanBranch)
                                            state.gitRepositoryManager.registerMockServer(cleanUrl, record.displayName, cleanBranch)
                                        }
                                        StorageExtension(
                                            type = StorageType.GIT,
                                            git = GitStorageConfig(remoteUrl = cleanUrl, branch = cleanBranch),
                                        )
                                    } else {
                                        StorageExtension(type = StorageType.LOCAL)
                                    }
                                    val updated = withContext(ioDispatcher) {
                                        val savedRec = state.mockServerManager.updateStorage(mockId, newExt)
                                        if (newExt.type == StorageType.GIT) {
                                            WorkspaceRepository.exportMockServerToGitRepository(state, savedRec)
                                        }
                                        savedRec
                                    }
                                    WorkspaceRepository.saveAsync(state, ioDispatcher)
                                    if (updated.storage.type == StorageType.GIT) {
                                        state.refreshGitStatusForTarget(updated.gitRemoteUrl, updated.gitBranch)
                                    }
                                    withContext(Dispatchers.Main) {
                                        state.log("Updated storage for mock server '${updated.displayName}' (${newExt.type.name})", LogLevel.SUCCESS)
                                        onDismiss()
                                    }
                                } catch (e: Exception) {
                                    errorMessage = GitErrorTranslator.translate(e)
                                    state.log("Failed to configure mock server Git storage: $errorMessage", LogLevel.ERROR)
                                } finally {
                                    isSaving = false
                                }
                            }
                        },
                        enabled = canSave,
                        modifier = Modifier.pointerHoverIcon(PointerIcon.Hand).testTag("mock-storage-save-button"),
                    ) {
                        if (isSaving) {
                            CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.size(6.dp))
                        }
                        Text(Strings.storageSaveSettings)
                    }
                }
            }
        }
    }
}

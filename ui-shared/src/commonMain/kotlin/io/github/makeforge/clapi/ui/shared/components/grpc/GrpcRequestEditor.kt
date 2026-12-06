package io.github.makeforge.clapi.ui.shared.components.grpc

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import io.github.makeforge.clapi.core.model.storage.StorageType
import io.github.makeforge.clapi.core.network.grpc.ProtoMethodInfo
import io.github.makeforge.clapi.core.network.grpc.ProtoParseException
import io.github.makeforge.clapi.core.storage.git.ProtoPathResolver
import io.github.makeforge.clapi.ui.shared.components.AuthEditor
import io.github.makeforge.clapi.ui.shared.components.KeyValueEditor
import io.github.makeforge.clapi.ui.shared.components.SelectProtoFileDialog
import io.github.makeforge.clapi.ui.shared.components.editor.DualScriptEditorPane
import io.github.makeforge.clapi.ui.shared.components.editor.EditorSubTabBar
import io.github.makeforge.clapi.ui.shared.components.editor.EditorSubTabItem
import io.github.makeforge.clapi.ui.shared.components.executor.resolveGrpcIncludePaths
import io.github.makeforge.clapi.ui.shared.generated.resources.Res
import io.github.makeforge.clapi.ui.shared.generated.resources.ic_code
import io.github.makeforge.clapi.ui.shared.generated.resources.ic_lock
import io.github.makeforge.clapi.ui.shared.generated.resources.ic_play_arrow
import io.github.makeforge.clapi.ui.shared.network.NetworkClientFactory
import io.github.makeforge.clapi.ui.shared.platform.listProtoFilesInDirectory
import io.github.makeforge.clapi.ui.shared.shortcuts.onSaveHotkey
import io.github.makeforge.clapi.ui.shared.state.AppState
import io.github.makeforge.clapi.ui.shared.state.GrpcEditorTab
import io.github.makeforge.clapi.ui.shared.state.LogLevel
import io.github.makeforge.clapi.ui.shared.state.RequestTabState
import io.github.makeforge.clapi.ui.shared.theme.ClapiColors
import kotlinx.coroutines.launch
import kotlinx.serialization.ExperimentalSerializationApi

/**
 * Focused gRPC request editor orchestrator.
 * Delegates top bar to [GrpcRequestBar], JSON body to [GrpcMessageEditor],
 * sub-tabs to [EditorSubTabBar], and scripts to [DualScriptEditorPane].
 */
@OptIn(ExperimentalSerializationApi::class)
@Composable
fun GrpcRequestEditor(
    tab: RequestTabState,
    state: AppState,
    onSend: () -> Unit,
    onSave: () -> Unit,
    modifier: Modifier = Modifier,
    onCancel: () -> Unit = {},
) {
    val grpc = tab.grpcPayload ?: return
    val scope = rememberCoroutineScope()
    val markDirty = { tab.markDirty() }
    var showProtoDialog by remember { mutableStateOf(false) }

    val parentCollection = state.collections.firstOrNull { it.id == tab.collectionId }
        ?: state.activeCollectionNode
    val isGitSyncEnabled = parentCollection?.storageType == StorageType.GIT

    val importPathsKey = state.collectionImportPaths.joinToString(";") { "${it.path}:${it.enabled}" }
    val collectionProtoFilesKey = state.collectionProtoFiles.joinToString(";") { it.path }

    LaunchedEffect(grpc.protoFilePath, grpc.protoFolderPath, importPathsKey, collectionProtoFilesKey) {
        val path = grpc.protoFilePath?.trim().orEmpty()
        if (path.isNotEmpty() && !grpc.isProtoLoading) {
            grpc.isProtoLoading = true
            try {
                val collectionGitDir = state.getCollectionGitDirectory(tab)
                val resolvedPath = ProtoPathResolver.resolve(path, collectionGitDir)
                val includePaths = resolveGrpcIncludePaths(
                    protoFolderPath = grpc.protoFolderPath,
                    collectionImportPaths = state.collectionImportPaths,
                    collectionProtoFiles = state.collectionProtoFiles,
                    collectionGitDir = collectionGitDir,
                )
                val schema = NetworkClientFactory.createProtoParser().parseProtoFile(resolvedPath, includePaths)
                val methods = schema.services.flatMap { it.methods }
                grpc.availableMethods = methods
                grpc.protoLoadError = null
                if (grpc.grpcMethod.isNullOrBlank() && methods.isNotEmpty()) {
                    grpc.grpcMethod = methods.first().fullMethodName
                    grpc.grpcMethodType = methodTypeString(methods.first())
                }
            } catch (e: Exception) {
                grpc.protoLoadError = e.message ?: "Failed to parse proto file"
                grpc.availableMethods = emptyList()
            } finally {
                grpc.isProtoLoading = false
            }
        }
    }

    if (showProtoDialog) {
        val handleSaveProto: (String, String?, Boolean, Boolean) -> Unit = { selectedPath, selectedFolder, syncToGit, closeDialog ->
            scope.launch {
                grpc.isProtoLoading = true
                grpc.protoLoadError = null
                try {
                    val collectionGitDir = state.getCollectionGitDirectory(tab)
                    val resolvedPath = ProtoPathResolver.resolve(selectedPath, collectionGitDir)
                    val includePaths = resolveGrpcIncludePaths(
                        protoFolderPath = selectedFolder,
                        collectionImportPaths = state.collectionImportPaths,
                        collectionProtoFiles = state.collectionProtoFiles,
                        collectionGitDir = collectionGitDir,
                    )
                    val schema = NetworkClientFactory.createProtoParser().parseProtoFile(resolvedPath, includePaths)
                    val methods = schema.services.flatMap { it.methods }
                    grpc.protoFilePath = selectedPath
                    grpc.protoFolderPath = selectedFolder?.takeIf { it.isNotBlank() }
                    grpc.protoSyncToGit = syncToGit
                    grpc.availableMethods = methods
                    if (methods.isNotEmpty()) {
                        val matched = methods.firstOrNull { it.fullMethodName == grpc.grpcMethod } ?: methods.first()
                        grpc.grpcMethod = matched.fullMethodName
                        grpc.grpcMethodType = methodTypeString(matched)
                    } else {
                        grpc.grpcMethod = null
                    }
                    markDirty()
                    if (closeDialog) showProtoDialog = false
                } catch (e: ProtoParseException) {
                    grpc.protoLoadError = e.message ?: "Failed to parse .proto file"
                    state.log("✗ Proto parse error: ${grpc.protoLoadError}", LogLevel.ERROR)
                } catch (e: Exception) {
                    grpc.protoLoadError = e.message ?: "Failed to parse .proto file"
                    state.log("✗ Proto parse error: ${grpc.protoLoadError}", LogLevel.ERROR)
                } finally {
                    grpc.isProtoLoading = false
                }
            }
        }
        val collectionGitDir = state.getCollectionGitDirectory(tab)
        SelectProtoFileDialog(
            currentProtoFilePath = grpc.protoFilePath,
            currentProtoFolderPath = grpc.protoFolderPath,
            errorMessage = grpc.protoLoadError,
            isLoading = grpc.isProtoLoading,
            collectionProtoFiles = state.collectionProtoFiles.map { it.path },
            isGitSyncEnabled = isGitSyncEnabled,
            initialSyncToGit = grpc.protoSyncToGit,
            onSave = { selectedPath -> handleSaveProto(selectedPath, null, grpc.protoSyncToGit, true) },
            onSaveWithSync = { selectedPath, syncToGit -> handleSaveProto(selectedPath, null, syncToGit, true) },
            onSaveWithClose = { selectedPath, syncToGit, closeDialog -> handleSaveProto(selectedPath, null, syncToGit, closeDialog) },
            onSaveSelection = { selectedPath, selectedFolder, syncToGit, closeDialog ->
                handleSaveProto(selectedPath, selectedFolder, syncToGit, closeDialog)
            },
            onListProtoFiles = { dirPath ->
                listProtoFilesInDirectory(ProtoPathResolver.resolve(dirPath, collectionGitDir))
            },
            onDismiss = {
                grpc.protoLoadError = null
                showProtoDialog = false
            },
        )
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(ClapiColors.Background)
            .onSaveHotkey { onSave() }
            .testTag("grpc-request-editor"),
    ) {
        GrpcRequestBar(
            tab = tab,
            grpc = grpc,
            state = state,
            onUrlChanged = { newUrl ->
                grpc.url = newUrl
                markDirty()
            },
            onOpenProtoDialog = {
                grpc.protoLoadError = null
                showProtoDialog = true
            },
            onMethodSelected = { methodInfo ->
                grpc.grpcMethod = methodInfo.fullMethodName
                grpc.grpcMethodType = methodTypeString(methodInfo)
                markDirty()
            },
            onSend = onSend,
            onCancel = onCancel,
            onSave = onSave,
        )

        val metadataCount = grpc.metadata.count { it.key.isNotBlank() }
        EditorSubTabBar(
            tabs = GrpcEditorTab.entries.map { editorTab ->
                EditorSubTabItem(
                    id = editorTab,
                    label = editorTab.label,
                    testTag = "grpc-tab-${editorTab.name.lowercase()}",
                    icon = when (editorTab) {
                        GrpcEditorTab.MESSAGE -> Res.drawable.ic_code
                        GrpcEditorTab.AUTH -> Res.drawable.ic_lock
                        GrpcEditorTab.SCRIPTS -> Res.drawable.ic_play_arrow
                        GrpcEditorTab.HEADERS -> null
                    },
                    badgeCount = if (editorTab == GrpcEditorTab.HEADERS) metadataCount else null,
                )
            },
            selectedTab = grpc.selectedTab,
            onTabSelected = { grpc.selectedTab = it },
            barTestTag = "grpc-editor-tabs",
            rowTestTag = "grpc-editor-tab-row",
            scrollbarTestTag = "grpc-editor-tabs-scrollbar",
        )

        Box(modifier = Modifier.weight(1f).fillMaxWidth().padding(1.dp)) {
            when (grpc.selectedTab) {
                GrpcEditorTab.MESSAGE -> GrpcMessageEditor(
                    tab = tab,
                    grpc = grpc,
                    state = state,
                    onDirty = markDirty,
                )
                GrpcEditorTab.HEADERS -> KeyValueEditor(
                    entries = grpc.metadata,
                    tag = "metadata",
                    state = state,
                    tab = tab,
                    onDirty = markDirty,
                )
                GrpcEditorTab.AUTH -> AuthEditor(
                    tab = tab,
                    state = state,
                    onDirty = markDirty,
                )
                GrpcEditorTab.SCRIPTS -> DualScriptEditorPane(
                    scripts = grpc.scripts,
                    state = state,
                    tab = tab,
                    onDirty = markDirty,
                    prePhaseTestTag = "grpc-script-tab-pre",
                    postPhaseTestTag = "grpc-script-tab-post",
                )
            }
        }
    }
}

private fun methodTypeString(method: ProtoMethodInfo): String = when {
    method.isClientStreaming && method.isServerStreaming -> "bidi-streaming"
    method.isClientStreaming -> "client-streaming"
    method.isServerStreaming -> "server-streaming"
    else -> "unary"
}

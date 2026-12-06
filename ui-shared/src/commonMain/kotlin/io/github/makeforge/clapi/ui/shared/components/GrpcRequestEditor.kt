package io.github.makeforge.clapi.ui.shared.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import io.github.makeforge.clapi.core.model.KeyValueEntry
import io.github.makeforge.clapi.core.network.grpc.GrpcCallRequest
import io.github.makeforge.clapi.ui.shared.components.executor.resolveGrpcCallRequest as executorResolveGrpcCallRequest
import io.github.makeforge.clapi.ui.shared.components.executor.resolveGrpcIncludePaths as executorResolveGrpcIncludePaths
import io.github.makeforge.clapi.ui.shared.components.grpc.GrpcRequestEditor as DelegateGrpcRequestEditor
import io.github.makeforge.clapi.ui.shared.state.AppState
import io.github.makeforge.clapi.ui.shared.state.ProtoFileItemState
import io.github.makeforge.clapi.ui.shared.state.ProtoImportPathState
import io.github.makeforge.clapi.ui.shared.state.RequestTabState

@Composable
fun GrpcRequestEditor(
    tab: RequestTabState,
    state: AppState,
    onSend: () -> Unit,
    onSave: () -> Unit,
    modifier: Modifier = Modifier,
    onCancel: () -> Unit = {},
) {
    DelegateGrpcRequestEditor(
        tab = tab,
        state = state,
        onSend = onSend,
        onSave = onSave,
        modifier = modifier,
        onCancel = onCancel,
    )
}

fun resolveGrpcCallRequest(
    tab: RequestTabState,
    state: AppState,
    requestScopedVars: Map<String, String> = emptyMap(),
    urlOverride: String? = null,
    metadataOverride: List<KeyValueEntry>? = null,
    bodyOverride: String? = null,
): GrpcCallRequest = executorResolveGrpcCallRequest(
    tab = tab,
    state = state,
    requestScopedVars = requestScopedVars,
    urlOverride = urlOverride,
    metadataOverride = metadataOverride,
    bodyOverride = bodyOverride,
)

internal fun resolveGrpcIncludePaths(
    protoFolderPath: String?,
    collectionImportPaths: List<ProtoImportPathState>,
    collectionProtoFiles: List<ProtoFileItemState>,
    collectionGitDir: String?,
): List<String> = executorResolveGrpcIncludePaths(
    protoFolderPath = protoFolderPath,
    collectionImportPaths = collectionImportPaths,
    collectionProtoFiles = collectionProtoFiles,
    collectionGitDir = collectionGitDir,
)

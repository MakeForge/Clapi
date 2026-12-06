package io.github.makeforge.clapi.ui.shared.state.tab

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.makeforge.clapi.core.model.RequestKind
import io.github.makeforge.clapi.core.model.storage.StorageType
import io.github.makeforge.clapi.ui.shared.state.CollectionEditorTab
import io.github.makeforge.clapi.ui.shared.state.FolderEditorTab
import io.github.makeforge.clapi.ui.shared.state.MutableKeyValue
import io.github.makeforge.clapi.ui.shared.state.ProtoFileItemState
import io.github.makeforge.clapi.ui.shared.state.ProtoImportPathState

/**
 * Exclusive per-tab state for Folder defaults editors (`RequestKind.FOLDER`).
 * Uses dedicated [FolderEditorTab] so invalid sub-tabs are unrepresentable at compile time.
 */
class FolderTabPayload : TabPayload, HasVariables, HasHeaders, HasAuth, HasScripts {

    override val snapshotTag: String = "FOLDER"
    override val requestKind: RequestKind = RequestKind.FOLDER

    var selectedTab by mutableStateOf(FolderEditorTab.VARIABLES)

    override val variables = mutableStateListOf<MutableKeyValue>()
    override val headers = mutableStateListOf<MutableKeyValue>()
    override val auth = AuthState()
    override val scripts = ScriptsState()

    override fun estimatedPayloadBytes(): Int = scripts.estimatedBytes()

    override fun dirtySnapshot(lightweight: Boolean): String = listOf(
        snapshotKeyValues(variables),
        snapshotHeaders(headers),
        auth.dirtySnapshot(),
        scripts.dirtySnapshot(lightweight),
    ).joinToString("#")
}

/**
 * Exclusive per-tab state for Collection configuration editors (`RequestKind.COLLECTION`).
 */
class CollectionTabPayload(
    summary: String? = null,
    version: String? = null,
) : TabPayload, HasVariables, HasHeaders, HasAuth, HasScripts {

    override val snapshotTag: String = "COLLECTION"
    override val requestKind: RequestKind = RequestKind.COLLECTION

    var selectedTab by mutableStateOf(CollectionEditorTab.INFO)
    var summary by mutableStateOf(summary)
    var version by mutableStateOf(version)
    var storageType by mutableStateOf(StorageType.LOCAL)
    var gitRemoteUrl by mutableStateOf("")
    var gitBranch by mutableStateOf("main")

    // Runtime storage save state (excluded from dirty tracking)
    var storageError by mutableStateOf<String?>(null)
    var isSavingStorage by mutableStateOf(false)

    val protoFiles = mutableStateListOf<ProtoFileItemState>()
    val importPaths = mutableStateListOf<ProtoImportPathState>()
    var snapshotProvider by mutableStateOf<(() -> String)?>(null)

    override val variables = mutableStateListOf<MutableKeyValue>()
    override val headers = mutableStateListOf<MutableKeyValue>()
    override val auth = AuthState()
    override val scripts = ScriptsState()

    override fun estimatedPayloadBytes(): Int = scripts.estimatedBytes()

    override fun dirtySnapshot(lightweight: Boolean): String = listOf(
        summary.orEmpty(),
        version.orEmpty(),
        storageType.name,
        gitRemoteUrl,
        gitBranch,
        protoFiles.joinToString(";") { "${it.path}:${it.syncToGit}" },
        importPaths.joinToString(";") { "${it.path}:${it.enabled}:${it.syncToGit}" },
        snapshotKeyValues(variables),
        snapshotHeaders(headers),
        auth.dirtySnapshot(),
        scripts.dirtySnapshot(lightweight),
        snapshotProvider?.invoke().orEmpty(),
    ).joinToString("#")
}

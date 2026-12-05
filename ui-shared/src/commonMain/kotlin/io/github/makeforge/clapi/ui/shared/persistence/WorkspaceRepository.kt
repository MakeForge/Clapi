// Modified by MakeForge (2026)
package io.github.makeforge.clapi.ui.shared.persistence

import androidx.compose.runtime.toMutableStateList
import io.github.makeforge.clapi.core.model.ExecutionHistoryIndexEntry
import io.github.makeforge.clapi.core.model.HistoryExecutionSource
import io.github.makeforge.clapi.core.model.HistoryOutcome
import io.github.makeforge.clapi.core.model.RequestKind
import io.github.makeforge.clapi.core.model.opencollection.FolderItem
import io.github.makeforge.clapi.core.model.storage.StorageType
import io.github.makeforge.clapi.core.storage.history.DefaultExecutionHistoryStore
import io.github.makeforge.clapi.core.storage.history.ExecutionHistoryStore
import io.github.makeforge.clapi.core.storage.mockserver.DefaultMockServerRepository
import io.github.makeforge.clapi.core.storage.mockserver.MockServerRepository
import io.github.makeforge.clapi.core.model.mockserver.MockProtocol
import io.github.makeforge.clapi.core.model.mockserver.StoredMockServerRecord
import io.github.makeforge.clapi.core.storage.opencollection.CanonicalCollectionRepository
import io.github.makeforge.clapi.core.storage.opencollection.CollectionStorageException
import io.github.makeforge.clapi.core.storage.opencollection.CollectionValidationException
import io.github.makeforge.clapi.core.storage.opencollection.DefaultCanonicalCollectionRepository
import io.github.makeforge.clapi.core.storage.opencollection.OpenCollectionSerializer
import io.github.makeforge.clapi.core.storage.opencollection.fileExists
import io.github.makeforge.clapi.core.storage.opencollection.readTextFile
import io.github.makeforge.clapi.core.storage.opencollection.writeTextFile
import io.github.makeforge.clapi.ui.shared.platform.generateUuid
import io.github.makeforge.clapi.ui.shared.state.AppState
import io.github.makeforge.clapi.ui.shared.state.CollectionNode
import io.github.makeforge.clapi.ui.shared.state.ProtoFileItemState
import io.github.makeforge.clapi.ui.shared.state.ProtoImportPathState
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

/**
 * Saves and restores workspace state using [CanonicalCollectionRepository] for the single global
 * OpenCollection document (collections as top-level folders, environments in `config.environments`)
 * and [PrivateStateRepository] for global variables, request history, and expanded tree state.
 */
object WorkspaceRepository {

    var canonicalRepository: CanonicalCollectionRepository = DefaultCanonicalCollectionRepository()
        set(value) {
            field = value
            if (value is DefaultCanonicalCollectionRepository) {
                privateStateRepository = PrivateStateRepository(baseDirectory = value.baseDirectory)
                executionHistoryStore = DefaultExecutionHistoryStore(baseDirectory = value.baseDirectory)
                mockServerRepository = DefaultMockServerRepository(baseDirectory = value.baseDirectory)
            }
        }

    var privateStateRepository: PrivateStateRepository = PrivateStateRepository()
    var executionHistoryStore: ExecutionHistoryStore = DefaultExecutionHistoryStore(
        baseDirectory = (canonicalRepository as? DefaultCanonicalCollectionRepository)?.baseDirectory,
    )
    var mockServerRepository: MockServerRepository = DefaultMockServerRepository(
        baseDirectory = (canonicalRepository as? DefaultCanonicalCollectionRepository)?.baseDirectory,
    )

    fun localBaseDirectory(): String? =
        (canonicalRepository as? DefaultCanonicalCollectionRepository)?.baseDirectory

    val delegatingMockServerRepository: MockServerRepository = object : MockServerRepository {
        override suspend fun loadAll(): List<StoredMockServerRecord> = mockServerRepository.loadAll()
        override suspend fun saveAll(records: List<StoredMockServerRecord>) = mockServerRepository.saveAll(records)
        override suspend fun clear() = mockServerRepository.clear()
    }

    private var lastReportedSaveError: String? = null

    /**
     * Captures the serializable workspace snapshot on the calling (UI/Main) thread, performs
     * file/storage I/O on [ioDispatcher], and reports any error or git status refresh back on
     * the calling thread.
     */
    suspend fun saveAsync(state: AppState, ioDispatcher: CoroutineDispatcher): Boolean {
        return try {
            val globalDoc = state.toGlobalOpenCollectionDocument()
            val mockRecords = state.mockServerManager.records.value
            val mockLocalStates = mockRecords.mapNotNull { rec ->
                if (rec.localPortOverride != null || !rec.localEnvironmentOverride.isNullOrBlank()) {
                    rec.id to MockServerLocalState(
                        localPortOverride = rec.localPortOverride,
                        localEnvironmentOverride = rec.localEnvironmentOverride,
                    )
                } else null
            }.toMap()
            val privateState = PrivateWorkspaceState(
                globalVariables = state.globalVariables
                    .filter { it.key.trim().isNotEmpty() }
                    .map { it.toStoredVariable() },
                history = state.historyItems.map { it.toStoredHistoryItem() },
                expandedState = state.collectionExpandedState.toMap(),
                mockServersExpanded = state.mockServersExpanded,
                mockLocalStates = mockLocalStates,
            )
            val gitCollections = state.collections.filter {
                it.isCollection && it.storageType == StorageType.GIT && it.gitRemoteUrl.isNotBlank()
            }
            val gitExports = gitCollections.map { col ->
                val colDir = state.gitRepositoryManager.getCollectionDirectory(col.gitRemoteUrl, col.name)
                val doc = col.toOpenCollectionDocumentForGitSync(colDir)
                colDir to doc
            }
            val gitMockExports = mockRecords
                .filter { it.storage.type == StorageType.GIT && it.gitRemoteUrl.isNotBlank() }
                .map { rec ->
                    val mockDir = state.gitRepositoryManager.getMockServerDirectory(rec.gitRemoteUrl, rec.displayName)
                    mockDir to rec.rawYaml
                }

            withContext(ioDispatcher) {
                canonicalRepository.saveGlobalCollection(globalDoc)
                for ((colDir, doc) in gitExports) {
                    runCatching {
                        val yaml = OpenCollectionSerializer.serializeYaml(doc)
                        writeTextFile("$colDir/collection.opencollection.yaml", yaml)
                    }
                }
                for ((mockDir, rawYaml) in gitMockExports) {
                    runCatching {
                        writeTextFile("$mockDir/mock.clapi.yaml", rawYaml)
                    }
                }
                privateStateRepository.save(privateState)
            }
            if (gitExports.isNotEmpty() || gitMockExports.isNotEmpty()) {
                state.refreshAllGitStatusesAsync()
            }
            lastReportedSaveError = null
            true
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (error: Throwable) {
            reportSaveError(state, error)
            false
        }
    }

    /**
     * Persists collections and environments to the single global OpenCollection document, and
     * global variables, history, and expanded state to [privateStateRepository].
     * Returns false and reports the failure to the user if any step fails.
     */
    fun save(state: AppState): Boolean =
        runCatching {
            val globalDoc = state.toGlobalOpenCollectionDocument()
            runBlocking {
                canonicalRepository.saveGlobalCollection(globalDoc)
            }
            exportGitSyncedCollections(state)
            exportGitSyncedMockServers(state)
            val mockLocalStates = state.mockServerManager.records.value.mapNotNull { rec ->
                if (rec.localPortOverride != null || !rec.localEnvironmentOverride.isNullOrBlank()) {
                    rec.id to MockServerLocalState(
                        localPortOverride = rec.localPortOverride,
                        localEnvironmentOverride = rec.localEnvironmentOverride,
                    )
                } else null
            }.toMap()
            privateStateRepository.save(
                PrivateWorkspaceState(
                    globalVariables = state.globalVariables
                        .filter { it.key.trim().isNotEmpty() }
                        .map { it.toStoredVariable() },
                    history = state.historyItems.map { it.toStoredHistoryItem() },
                    expandedState = state.collectionExpandedState.toMap(),
                    mockServersExpanded = state.mockServersExpanded,
                    mockLocalStates = mockLocalStates,
                )
            )
            lastReportedSaveError = null
            true
        }.getOrElse { error ->
            reportSaveError(state, error)
            false
        }

    fun exportCollectionToGitRepository(state: AppState, collection: CollectionNode): String {
        val manager = state.gitRepositoryManager
        val colDir = manager.getCollectionDirectory(collection.gitRemoteUrl, collection.name)
        val doc = collection.toOpenCollectionDocumentForGitSync(colDir)
        val yaml = OpenCollectionSerializer.serializeYaml(doc)
        val yamlPath = "$colDir/collection.opencollection.yaml"
        writeTextFile(yamlPath, yaml)
        return yamlPath
    }

    private fun exportGitSyncedCollections(state: AppState) {
        val gitCollections = state.collections.filter {
            it.isCollection && it.storageType == StorageType.GIT && it.gitRemoteUrl.isNotBlank()
        }
        for (col in gitCollections) {
            runCatching {
                exportCollectionToGitRepository(state, col)
            }
        }
        if (gitCollections.isNotEmpty()) {
            state.refreshAllGitStatusesAsync()
        }
    }

    fun exportMockServerToGitRepository(state: AppState, record: StoredMockServerRecord): String {
        val manager = state.gitRepositoryManager
        val mockDir = manager.getMockServerDirectory(record.gitRemoteUrl, record.displayName)
        val yamlPath = "$mockDir/mock.clapi.yaml"
        writeTextFile(yamlPath, record.rawYaml)
        return yamlPath
    }

    private fun exportGitSyncedMockServers(state: AppState) {
        val gitMocks = state.mockServerManager.records.value.filter {
            it.storage.type == StorageType.GIT && it.gitRemoteUrl.isNotBlank()
        }
        for (mock in gitMocks) {
            runCatching {
                exportMockServerToGitRepository(state, mock)
            }
        }
        if (gitMocks.isNotEmpty()) {
            state.refreshAllGitStatusesAsync()
        }
    }

    fun reloadMockServersFromGitRepository(state: AppState, remoteUrl: String): Int {
        val manager = state.gitRepositoryManager
        val normalizedRemote = remoteUrl.trim()
        var reloadedCount = 0
        val currentMocks = state.mockServerManager.records.value
        for (mock in currentMocks) {
            if (mock.storage.type == StorageType.GIT && mock.gitRemoteUrl.trim() == normalizedRemote) {
                val mockDir = manager.getMockServerDirectory(mock.gitRemoteUrl, mock.displayName)
                val yamlPath = "$mockDir/mock.clapi.yaml"
                if (fileExists(yamlPath)) {
                    runCatching {
                        val content = readTextFile(yamlPath)
                        val externalSchemaDeps = mock.protocol == MockProtocol.GRPC ||
                            mock.document?.graphql?.schemaFile != null
                        if (content != mock.rawYaml || externalSchemaDeps) {
                            val result = runBlocking {
                                state.mockServerManager.updateYaml(
                                    idOrName = mock.id,
                                    rawYaml = content,
                                    persistEvenIfInvalid = true,
                                )
                            }
                            state.syncMockServerTabNames(mock.id, result.record.displayName)
                            state.openTabs.filter { it.mockServerId == mock.id }.forEach { tab ->
                                tab.mockServerProtocol = result.record.protocol
                            }
                            if (content != mock.rawYaml || result.hotReloaded) {
                                reloadedCount++
                            }
                        }
                    }
                }
            }
        }
        return reloadedCount
    }

    fun reloadCollectionsFromGitRepository(state: AppState, remoteUrl: String) {
        val manager = state.gitRepositoryManager
        var changed = false
        for (i in state.collections.indices) {
            val col = state.collections[i]
            if (col.isCollection && col.storageType == StorageType.GIT && col.gitRemoteUrl.trim() == remoteUrl.trim()) {
                val colDir = manager.getCollectionDirectory(col.gitRemoteUrl, col.name)
                val yamlPath = "$colDir/collection.opencollection.yaml"
                if (fileExists(yamlPath)) {
                    runCatching {
                        val content = readTextFile(yamlPath)
                        val doc = OpenCollectionSerializer.deserializeYaml(content)
                        val reloadedNode = doc.toCollectionNode(
                            nameOverride = col.name,
                            preserveIds = true,
                        ).copy(
                            id = col.id,
                            storageExtension = col.storageExtension,
                        )
                        state.collections[i] = reloadedNode
                        changed = true
                    }
                }
            }
        }
        if (changed) {
            state.notifyCollectionsChanged()
            runCatching {
                val globalDoc = state.toGlobalOpenCollectionDocument()
                runBlocking {
                    canonicalRepository.saveGlobalCollection(globalDoc)
                }
            }
        }
    }

    // Save runs on every state change, so the same failure is shown once until its message changes.
    private fun reportSaveError(state: AppState, error: Throwable) {
        val message = when (error) {
            is CollectionValidationException ->
                "A collection was not saved because it failed validation. ${error.message}"
            is CollectionStorageException ->
                "A collection could not be written to storage. ${error.message}"
            else -> "Workspace could not be saved. ${error.message}"
        }
        if (message == lastReportedSaveError) return
        lastReportedSaveError = message
        state.showError(title = "Save error", message = message)
    }

    fun load(state: AppState) {
        runCatching {
            val globalDoc = runBlocking { canonicalRepository.loadGlobalCollection() }
            val privateState = privateStateRepository.load()
            // Always load standalone mock servers from mock-servers.json even if no collections exist yet
            val loadedMocks = runCatching { runBlocking { state.mockServerManager.load() } }.getOrDefault(emptyList())
            if (globalDoc == null && privateState == null) return

            if (globalDoc != null) {
                val clapiRequests = (globalDoc.extensions["clapi"] as? JsonObject)?.get("requests")?.jsonObject
                state.collections.clear()
                var existingIds = emptySet<String>()
                val loadedItems = globalDoc.items.mapIndexed { index, item ->
                    item.toCollectionNode(
                        preserveIds = true,
                        clapiRequests = clapiRequests,
                        path = index.toString(),
                        existingIds = existingIds,
                    ).also { existingIds = existingIds + it.id }
                }

                // T028: Detect legacy single-collection files and wrap items into a primary collection on load
                val isWorkspaceDoc = globalDoc.info.name == "Workspace"
                val hasLegacySingleCollection = !isWorkspaceDoc && loadedItems.isNotEmpty() && loadedItems.any { !it.isCollection }
                if (hasLegacySingleCollection) {
                    val primaryName = if (globalDoc.info.name != "Workspace" && globalDoc.info.name.isNotBlank()) {
                        globalDoc.info.name
                    } else {
                        "Collection"
                    }
                    val primaryCol = CollectionNode(
                        id = generateUuid(),
                        name = primaryName,
                        kind = RequestKind.COLLECTION,
                        isFolder = true,
                        summary = globalDoc.info.summary,
                        version = globalDoc.info.version,
                        children = loadedItems.toMutableStateList(),
                    )
                    state.collections.add(primaryCol)
                } else {
                    var itemsToLoad = loadedItems
                    while (isWorkspaceDoc && itemsToLoad.size == 1 && itemsToLoad.first().name == "Collection" && itemsToLoad.first().children.isNotEmpty() && itemsToLoad.first().children.all { it.isFolder }) {
                        itemsToLoad = itemsToLoad.first().children
                    }
                    val normalizedItems = if (isWorkspaceDoc) {
                        itemsToLoad.map { if (it.isFolder && !it.isCollection) it.copy(kind = RequestKind.COLLECTION) else it }
                    } else {
                        itemsToLoad
                    }
                    state.collections.addAll(normalizedItems)
                }

                state.environments.clear()
                state.environments.addAll(
                    globalDoc.config?.environments.orEmpty().map { it.toEnvState() }
                )

                state.collectionProtoFiles.clear()
                state.collectionProtoFiles.addAll(
                    globalDoc.config?.protobuf?.protoFiles.orEmpty()
                        .map { ProtoFileItemState(path = it.path) }
                )

                state.collectionImportPaths.clear()
                state.collectionImportPaths.addAll(
                    globalDoc.config?.protobuf?.importPaths.orEmpty()
                        .map { ProtoImportPathState(path = it.path, enabled = it.disabled != true) }
                )
                val savedName = state.settings.selectedEnvName
                state.selectedEnvIndex = when {
                    state.environments.isEmpty() -> 0
                    savedName.isNotEmpty() -> {
                        val idx = state.environments.indexOfFirst { it.name == savedName }
                        if (idx >= 0) idx else 0
                    }
                    else -> state.selectedEnvIndex.coerceIn(0, state.environments.lastIndex)
                }
            }

            if (privateState != null) {
                state.globalVariables.clear()
                state.globalVariables.addAll(
                    privateState.globalVariables.map { it.toMutableKeyValue() }
                )

                state.replaceHistoryItems(
                    privateState.history.map { it.toHistoryItem() }
                )

                state.collectionExpandedState.clear()
                state.collectionExpandedState.putAll(privateState.expandedState)
                privateState.mockServersExpanded?.let {
                    state.mockServersExpanded = it
                    state.settings.mockServersExpanded = it
                }
            }

            // Apply any machine-local mock server overrides persisted in private-state.json
            runCatching {
                val localOverrides = privateState?.mockLocalStates.orEmpty()
                if (localOverrides.isNotEmpty()) {
                    runBlocking {
                        loadedMocks.forEach { rec ->
                            localOverrides[rec.id]?.let { ov ->
                                state.mockServerManager.updateLocalOverrides(
                                    idOrName = rec.id,
                                    localPortOverride = ov.localPortOverride,
                                    localEnvironmentOverride = ov.localEnvironmentOverride,
                                )
                            }
                        }
                    }
                }
            }

            // Initialize bounded ExecutionHistoryStore with user's persisted retention policy
            // and perform one-time migration of legacy private-state history items if needed.
            state.executionHistoryStore = executionHistoryStore
            val legacyEntries = privateState?.history.orEmpty().map { legacy ->
                val legacyItem = legacy.toHistoryItem()
                ExecutionHistoryIndexEntry(
                    executionId = "legacy-${legacyItem.requestId}-${legacyItem.timestamp}",
                    originRequestId = legacyItem.requestId,
                    isAdHoc = false,
                    collectionId = legacyItem.collectionId,
                    folderPath = legacyItem.folderPath,
                    source = HistoryExecutionSource.UI,
                    kind = RequestKind.HTTP,
                    method = legacyItem.method,
                    name = legacyItem.name,
                    sanitizedUrl = legacyItem.url,
                    executedAtEpochMs = legacyItem.timestamp,
                    statusCode = null,
                    statusText = "",
                    outcome = HistoryOutcome.SUCCESS,
                    hasPayload = false,
                )
            }
            runBlocking {
                executionHistoryStore.updatePolicy(state.settings.toHistoryRetentionPolicy())
                val report = executionHistoryStore.initialize(legacyEntries)
                if (report.recoveredFromCorruption && !report.warningMessage.isNullOrBlank()) {
                    state.log(report.warningMessage!!, io.github.makeforge.clapi.ui.shared.state.LogLevel.WARNING)
                }
                state.refreshExecutionHistoryFromStore()
            }
        }
    }
}

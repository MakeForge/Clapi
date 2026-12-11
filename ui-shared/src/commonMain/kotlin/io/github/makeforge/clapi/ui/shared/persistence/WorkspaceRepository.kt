// Modified by MakeForge (2026)
package io.github.makeforge.clapi.ui.shared.persistence

import androidx.compose.runtime.toMutableStateList
import io.github.makeforge.clapi.core.model.ExecutionHistoryIndexEntry
import io.github.makeforge.clapi.core.model.HistoryExecutionSource
import io.github.makeforge.clapi.core.model.HistoryOutcome
import io.github.makeforge.clapi.core.model.RequestKind
import io.github.makeforge.clapi.core.model.opencollection.Environment
import io.github.makeforge.clapi.core.model.opencollection.FolderItem
import io.github.makeforge.clapi.core.model.storage.GitStorageConfig
import io.github.makeforge.clapi.core.model.storage.StorageExtension
import io.github.makeforge.clapi.core.model.storage.StorageType
import io.github.makeforge.clapi.core.storage.history.DefaultExecutionHistoryStore
import io.github.makeforge.clapi.core.storage.history.ExecutionHistoryStore
import io.github.makeforge.clapi.core.storage.mockserver.DefaultMockServerRepository
import io.github.makeforge.clapi.core.storage.mockserver.MockServerRepository
import io.github.makeforge.clapi.core.storage.mockserver.MockServerSerializer
import io.github.makeforge.clapi.core.model.mockserver.MockProtocol
import io.github.makeforge.clapi.core.model.mockserver.StoredMockServerRecord
import io.github.makeforge.clapi.core.storage.opencollection.CanonicalCollectionRepository
import io.github.makeforge.clapi.core.storage.opencollection.CollectionStorageException
import io.github.makeforge.clapi.core.storage.opencollection.CollectionValidationException
import io.github.makeforge.clapi.core.storage.opencollection.DefaultCanonicalCollectionRepository
import io.github.makeforge.clapi.core.storage.opencollection.OpenCollectionSerializer
import io.github.makeforge.clapi.core.storage.opencollection.fileExists
import io.github.makeforge.clapi.core.storage.opencollection.listFilesInDirectory
import io.github.makeforge.clapi.core.storage.opencollection.listSubdirectoriesInDirectory
import io.github.makeforge.clapi.core.storage.opencollection.readTextFile
import io.github.makeforge.clapi.core.storage.opencollection.writeTextFile
import io.github.makeforge.clapi.ui.shared.platform.generateUuid
import io.github.makeforge.clapi.ui.shared.state.AppState
import io.github.makeforge.clapi.ui.shared.state.CollectionNode
import io.github.makeforge.clapi.ui.shared.state.EnvState
import io.github.makeforge.clapi.ui.shared.state.ProtoFileItemState
import io.github.makeforge.clapi.ui.shared.state.ProtoImportPathState
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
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
                        val yamlPath = "$colDir/collection.opencollection.yaml"
                        if (!fileExists(yamlPath) || runCatching { readTextFile(yamlPath) }.getOrNull() != yaml) {
                            writeTextFile(yamlPath, yaml)
                        }
                    }
                }
                for ((mockDir, rawYaml) in gitMockExports) {
                    runCatching {
                        val yamlPath = "$mockDir/mock.clapi.yaml"
                        if (!fileExists(yamlPath) || runCatching { readTextFile(yamlPath) }.getOrNull() != rawYaml) {
                            writeTextFile(yamlPath, rawYaml)
                        }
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

    data class GitRepoInventory(
        val collectionFolders: Set<String> = emptySet(),
        val mockServerFolders: Set<String> = emptySet(),
        val environmentNames: Set<String> = emptySet(),
    )

    data class GitPullSyncSummary(
        val collectionsAdded: Int = 0,
        val collectionsUpdated: Int = 0,
        val collectionsRemoved: Int = 0,
        val mockServersAdded: Int = 0,
        val mockServersUpdated: Int = 0,
        val mockServersRemoved: Int = 0,
        val environmentsAdded: Int = 0,
        val environmentsUpdated: Int = 0,
        val environmentsRemoved: Int = 0,
    ) {
        val hasChanges: Boolean
            get() = collectionsAdded + collectionsUpdated + collectionsRemoved +
                mockServersAdded + mockServersUpdated + mockServersRemoved +
                environmentsAdded + environmentsUpdated + environmentsRemoved > 0

        fun describe(): String? {
            val parts = buildList {
                if (collectionsAdded > 0) add("+$collectionsAdded collection${if (collectionsAdded == 1) "" else "s"}")
                if (collectionsUpdated > 0) add("~$collectionsUpdated collection${if (collectionsUpdated == 1) "" else "s"}")
                if (collectionsRemoved > 0) add("-$collectionsRemoved collection${if (collectionsRemoved == 1) "" else "s"}")
                if (mockServersAdded > 0) add("+$mockServersAdded mock${if (mockServersAdded == 1) "" else "s"}")
                if (mockServersUpdated > 0) add("~$mockServersUpdated mock${if (mockServersUpdated == 1) "" else "s"}")
                if (mockServersRemoved > 0) add("-$mockServersRemoved mock${if (mockServersRemoved == 1) "" else "s"}")
                if (environmentsAdded > 0) add("+$environmentsAdded env${if (environmentsAdded == 1) "" else "s"}")
                if (environmentsUpdated > 0) add("~$environmentsUpdated env${if (environmentsUpdated == 1) "" else "s"}")
                if (environmentsRemoved > 0) add("-$environmentsRemoved env${if (environmentsRemoved == 1) "" else "s"}")
            }
            return parts.takeIf { it.isNotEmpty() }?.joinToString(", ")
        }
    }

    fun snapshotGitRepositoryInventory(state: AppState, remoteUrl: String): GitRepoInventory {
        val repoDir = state.gitRepositoryManager.getRepositoryDirectory(remoteUrl)
        val collectionFolders = mutableSetOf<String>()
        val mockServerFolders = mutableSetOf<String>()
        val environmentNames = mutableSetOf<String>()

        for (subDir in listSubdirectoriesInDirectory(repoDir)) {
            val folderName = subDir.substringAfterLast('/').substringAfterLast('\\')
            val colYaml = "$subDir/collection.opencollection.yaml"
            if (fileExists(colYaml)) {
                collectionFolders.add(folderName)
                runCatching {
                    val doc = OpenCollectionSerializer.deserializeYaml(readTextFile(colYaml))
                    doc.config?.environments.orEmpty().forEach { env ->
                        if (env.name.isNotBlank()) environmentNames.add(env.name)
                    }
                }
            }
            if (fileExists("$subDir/mock.clapi.yaml")) {
                mockServerFolders.add(folderName)
            }
        }

        readEnvironmentsFromGitDirectory(repoDir).keys.forEach { environmentNames.add(it) }

        return GitRepoInventory(
            collectionFolders = collectionFolders,
            mockServerFolders = mockServerFolders,
            environmentNames = environmentNames,
        )
    }

    private fun readEnvironmentsFromGitDirectory(repoDir: String): LinkedHashMap<String, Environment> {
        val result = LinkedHashMap<String, Environment>()
        val envDir = "$repoDir/environments"
        if (!fileExists(envDir)) return result
        for (filePath in listFilesInDirectory(envDir)) {
            val lower = filePath.lowercase()
            if (!lower.endsWith(".yaml") && !lower.endsWith(".yml")) continue
            runCatching {
                val content = readTextFile(filePath)
                val env = OpenCollectionSerializer.deserializeEnvironmentYaml(content)
                if (env.name.isNotBlank()) {
                    result[env.name] = env
                }
            }
        }
        return result
    }

    fun exportCollectionToGitRepository(state: AppState, collection: CollectionNode): String {
        val manager = state.gitRepositoryManager
        val colDir = manager.getCollectionDirectory(collection.gitRemoteUrl, collection.name)
        val doc = collection.toOpenCollectionDocumentForGitSync(colDir)
        val yaml = OpenCollectionSerializer.serializeYaml(doc)
        val yamlPath = "$colDir/collection.opencollection.yaml"
        if (!fileExists(yamlPath) || runCatching { readTextFile(yamlPath) }.getOrNull() != yaml) {
            writeTextFile(yamlPath, yaml)
        }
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
        if (!fileExists(yamlPath) || runCatching { readTextFile(yamlPath) }.getOrNull() != record.rawYaml) {
            writeTextFile(yamlPath, record.rawYaml)
        }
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

    fun reloadMockServersFromGitRepository(
        state: AppState,
        remoteUrl: String,
        branch: String = "main",
    ): Int {
        val summary = syncMockServersFromGitRepository(state, remoteUrl, branch)
        return summary.first + summary.second + summary.third
    }

    private fun syncMockServersFromGitRepository(
        state: AppState,
        remoteUrl: String,
        branch: String,
    ): Triple<Int, Int, Int> {
        val manager = state.gitRepositoryManager
        val normalizedRemote = remoteUrl.trim()
        val effectiveBranch = branch.trim().ifBlank { "main" }
        val repoDir = manager.getRepositoryDirectory(normalizedRemote)

        var added = 0
        var updated = 0
        var removed = 0

        val currentMocks = state.mockServerManager.records.value.filter {
            it.storage.type == StorageType.GIT && it.gitRemoteUrl.trim() == normalizedRemote
        }
        val matchedMockIds = mutableSetOf<String>()

        for (subDir in listSubdirectoriesInDirectory(repoDir)) {
            val folderName = subDir.substringAfterLast('/').substringAfterLast('\\')
            val yamlPath = "$subDir/mock.clapi.yaml"
            if (!fileExists(yamlPath)) continue

            runCatching {
                val content = readTextFile(yamlPath)
                val parsed = MockServerSerializer.parseAndValidate(content, state.mockServerManager.validator)
                val parsedName = parsed.document?.info?.name?.trim()

                val existing = currentMocks.firstOrNull { rec ->
                    rec.id !in matchedMockIds && (
                        manager.sanitizeResourceName(rec.displayName, defaultName = "mock_server") == folderName ||
                            (parsedName != null && rec.displayName.equals(parsedName, ignoreCase = true))
                        )
                }

                if (existing != null) {
                    matchedMockIds.add(existing.id)
                    val externalSchemaDeps = existing.protocol == MockProtocol.GRPC ||
                        existing.document?.graphql?.schemaFile != null
                    if (content != existing.rawYaml || externalSchemaDeps) {
                        val result = runBlocking {
                            state.mockServerManager.updateYaml(
                                idOrName = existing.id,
                                rawYaml = content,
                                persistEvenIfInvalid = true,
                            )
                        }
                        state.syncMockServerTabNames(existing.id, result.record.displayName)
                        state.openTabs.filter { it.mockServerId == existing.id }.forEach { tab ->
                            tab.mockServerProtocol = result.record.protocol
                        }
                        if (content != existing.rawYaml || result.hotReloaded) {
                            updated++
                        }
                    }
                } else {
                    val storageExt = StorageExtension(
                        type = StorageType.GIT,
                        git = GitStorageConfig(remoteUrl = normalizedRemote, branch = effectiveBranch),
                    )
                    val created = runBlocking {
                        state.mockServerManager.createFromYaml(rawYaml = content, storage = storageExt)
                    }
                    if (created.valid) {
                        manager.registerMockServer(normalizedRemote, created.record.displayName, effectiveBranch)
                        matchedMockIds.add(created.record.id)
                        added++
                    }
                }
            }
        }

        for (mock in currentMocks) {
            if (mock.id !in matchedMockIds) {
                runCatching {
                    runBlocking { state.mockServerManager.delete(mock.id) }
                    state.closeMockServerTabs(mock.id)
                    removed++
                }
            }
        }

        return Triple(added, updated, removed)
    }

    fun reloadCollectionsFromGitRepository(
        state: AppState,
        remoteUrl: String,
        branch: String = "main",
        beforeInventory: GitRepoInventory? = null,
    ): GitPullSyncSummary {
        val manager = state.gitRepositoryManager
        val normalizedRemote = remoteUrl.trim()
        val effectiveBranch = branch.trim().ifBlank { "main" }
        val repoDir = manager.getRepositoryDirectory(normalizedRemote)

        var collectionsAdded = 0
        var collectionsUpdated = 0
        var collectionsRemoved = 0
        var environmentsAdded = 0
        var environmentsUpdated = 0
        var environmentsRemoved = 0

        val existingGitCols = state.collections.filter {
            it.isCollection && it.storageType == StorageType.GIT && it.gitRemoteUrl.trim() == normalizedRemote
        }
        val matchedExistingIds = mutableSetOf<String>()
        val allExistingIds = state.collections.map { it.id }.toMutableSet()
        val pulledEnvironments = LinkedHashMap<String, Environment>()

        // 1. Scan repository subdirectories for collections (added or updated)
        for (subDir in listSubdirectoriesInDirectory(repoDir)) {
            val folderName = subDir.substringAfterLast('/').substringAfterLast('\\')
            val yamlPath = "$subDir/collection.opencollection.yaml"
            if (!fileExists(yamlPath)) continue

            runCatching {
                val content = readTextFile(yamlPath)
                val doc = OpenCollectionSerializer.deserializeYaml(content)
                doc.config?.environments.orEmpty().forEach { env ->
                    if (env.name.isNotBlank()) pulledEnvironments[env.name] = env
                }

                val docId = (doc.extensions["id"] as? JsonPrimitive)?.content?.takeIf { it.isNotBlank() }
                val existingCol = existingGitCols.firstOrNull { col ->
                    col.id !in matchedExistingIds && docId != null && col.id == docId
                } ?: existingGitCols.firstOrNull { col ->
                    col.id !in matchedExistingIds && manager.sanitizeCollectionName(col.name) == folderName
                } ?: existingGitCols.firstOrNull { col ->
                    col.id !in matchedExistingIds && col.name == doc.info.name
                }

                if (existingCol != null) {
                    matchedExistingIds.add(existingCol.id)
                    val colIdx = state.collections.indexOfFirst { it.id == existingCol.id }
                    if (colIdx >= 0) {
                        val currentYaml = runCatching {
                            OpenCollectionSerializer.serializeYaml(
                                existingCol.toOpenCollectionDocument(collectionDir = null)
                            )
                        }.getOrNull()
                        val reloadedNode = doc.toCollectionNode(
                            nameOverride = doc.info.name.ifBlank { existingCol.name },
                            preserveIds = true,
                        ).copy(
                            id = existingCol.id,
                            storageExtension = existingCol.storageExtension,
                        )
                        val reloadedYaml = runCatching {
                            OpenCollectionSerializer.serializeYaml(
                                reloadedNode.toOpenCollectionDocument(collectionDir = null)
                            )
                        }.getOrNull()
                        if (currentYaml != content.trim() && currentYaml != reloadedYaml || existingCol.name != reloadedNode.name) {
                            state.collections[colIdx] = reloadedNode
                            collectionsUpdated++
                        }
                    }
                } else {
                    val storageExt = StorageExtension(
                        type = StorageType.GIT,
                        git = GitStorageConfig(remoteUrl = normalizedRemote, branch = effectiveBranch),
                    )
                    val newNode = doc.toCollectionNode(
                        preserveIds = true,
                        existingIds = allExistingIds,
                    ).copy(
                        storageExtension = storageExt,
                    )
                    state.collections.add(newNode)
                    allExistingIds.add(newNode.id)
                    matchedExistingIds.add(newNode.id)
                    manager.registerCollection(normalizedRemote, newNode.name, effectiveBranch)
                    collectionsAdded++
                }
            }
        }

        // 2. Remove Git-synced collections linked to this repo that were deleted on remote
        val deletedCols = existingGitCols.filter { it.id !in matchedExistingIds }
        for (deleted in deletedCols) {
            if (state.deleteCollection(deleted.id) != null) {
                collectionsRemoved++
            }
        }

        // 3. Discover added/updated/deleted environments (from environments/ dir and collection configs)
        readEnvironmentsFromGitDirectory(repoDir).forEach { (name, env) ->
            pulledEnvironments[name] = env
        }

        for ((envName, pulledEnv) in pulledEnvironments) {
            val existingIdx = state.environments.indexOfFirst { it.name == envName }
            val newState = pulledEnv.toEnvState()
            if (existingIdx >= 0) {
                val existing = state.environments[existingIdx]
                // Preserve local secret values for matching secret keys so pull never wipes local secrets
                val localSecrets = existing.variables
                    .filter { it.secret && it.value.isNotBlank() }
                    .associate { it.key to it.value }
                newState.variables.forEach { v ->
                    if (v.secret && v.value.isBlank()) {
                        localSecrets[v.key]?.let { v.value = it }
                    }
                }
                if (!envStatesEqual(existing, newState)) {
                    state.environments[existingIdx] = newState
                    environmentsUpdated++
                }
            } else {
                state.environments.add(newState)
                environmentsAdded++
            }
        }

        val removedEnvNames = beforeInventory?.environmentNames.orEmpty() - pulledEnvironments.keys
        for (removedName in removedEnvNames) {
            val idx = state.environments.indexOfFirst { it.name == removedName }
            if (idx >= 0) {
                state.environments.removeAt(idx)
                environmentsRemoved++
            }
        }
        if (environmentsRemoved > 0) {
            state.selectedEnvIndex = if (state.environments.isEmpty()) 0
            else state.selectedEnvIndex.coerceIn(0, state.environments.lastIndex)
        }

        val collectionsChanged = collectionsAdded + collectionsUpdated + collectionsRemoved > 0
        if (collectionsChanged) {
            state.notifyCollectionsChanged()
            state.refreshOpenTabsFromCollections(closeMissingLinkedTabs = true)
        }
        if (collectionsChanged || environmentsAdded + environmentsUpdated + environmentsRemoved > 0) {
            runCatching {
                val globalDoc = state.toGlobalOpenCollectionDocument()
                runBlocking {
                    canonicalRepository.saveGlobalCollection(globalDoc)
                }
            }
        }

        return GitPullSyncSummary(
            collectionsAdded = collectionsAdded,
            collectionsUpdated = collectionsUpdated,
            collectionsRemoved = collectionsRemoved,
            environmentsAdded = environmentsAdded,
            environmentsUpdated = environmentsUpdated,
            environmentsRemoved = environmentsRemoved,
        )
    }

    fun syncFromGitRepository(
        state: AppState,
        remoteUrl: String,
        branch: String = "main",
        beforeInventory: GitRepoInventory? = null,
    ): GitPullSyncSummary {
        val colAndEnv = reloadCollectionsFromGitRepository(
            state = state,
            remoteUrl = remoteUrl,
            branch = branch,
            beforeInventory = beforeInventory,
        )
        val (mocksAdded, mocksUpdated, mocksRemoved) = syncMockServersFromGitRepository(
            state = state,
            remoteUrl = remoteUrl,
            branch = branch,
        )
        return colAndEnv.copy(
            mockServersAdded = mocksAdded,
            mockServersUpdated = mocksUpdated,
            mockServersRemoved = mocksRemoved,
        )
    }

    private fun envStatesEqual(a: EnvState, b: EnvState): Boolean {
        if (a.name != b.name ||
            a.color != b.color ||
            a.extends != b.extends ||
            a.description != b.description ||
            a.clientCertificates != b.clientCertificates ||
            a.dotEnvFilePath != b.dotEnvFilePath ||
            a.externalSecretsProvider != b.externalSecretsProvider
        ) return false
        if (a.variables.size != b.variables.size) return false
        for (i in a.variables.indices) {
            val va = a.variables[i]
            val vb = b.variables[i]
            if (va.key != vb.key ||
                va.value != vb.value ||
                va.enabled != vb.enabled ||
                va.secret != vb.secret ||
                va.isDynamic != vb.isDynamic ||
                va.variableType != vb.variableType ||
                va.dynamicScript != vb.dynamicScript ||
                va.dynamicParameters != vb.dynamicParameters ||
                va.description != vb.description
            ) return false
        }
        if (a.externalSecrets.size != b.externalSecrets.size) return false
        for (i in a.externalSecrets.indices) {
            val sa = a.externalSecrets[i]
            val sb = b.externalSecrets[i]
            if (sa.name != sb.name ||
                sa.path != sb.path ||
                sa.description != sb.description ||
                sa.enabled != sb.enabled ||
                sa.url != sb.url ||
                sa.targetField != sb.targetField ||
                sa.customFilters.toMap() != sb.customFilters.toMap()
            ) return false
        }
        return true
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

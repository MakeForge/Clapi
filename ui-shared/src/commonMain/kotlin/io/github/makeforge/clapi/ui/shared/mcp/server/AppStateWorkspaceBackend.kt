package io.github.makeforge.clapi.ui.shared.mcp.server

import androidx.compose.runtime.snapshots.Snapshot
import io.github.makeforge.clapi.core.model.AmqpAckStatus
import io.github.makeforge.clapi.core.model.HttpMethodType
import io.github.makeforge.clapi.core.model.KeyValueEntry
import io.github.makeforge.clapi.core.model.MessageDirection
import io.github.makeforge.clapi.core.model.RabbitMqDeliveryMessage
import io.github.makeforge.clapi.core.model.ResponseDefinition
import io.github.makeforge.clapi.core.model.opencollection.AmqpMessageProperties
import io.github.makeforge.clapi.core.model.opencollection.VariableType
import io.github.makeforge.clapi.core.network.ApiClient
import io.github.makeforge.clapi.core.network.KtorApiClient
import io.github.makeforge.clapi.core.storage.opencollection.DefaultCanonicalCollectionRepository
import io.github.makeforge.clapi.mcp.server.backend.ClearMockTrafficResultDto
import io.github.makeforge.clapi.mcp.server.backend.ControlMockServerInput
import io.github.makeforge.clapi.mcp.server.backend.ControlMockServerResultDto
import io.github.makeforge.clapi.mcp.server.backend.DeleteResultDto
import io.github.makeforge.clapi.mcp.server.backend.EnvironmentsOverviewDto
import io.github.makeforge.clapi.mcp.server.backend.ExecuteRequestInput
import io.github.makeforge.clapi.mcp.server.backend.ExecutionResultDto
import io.github.makeforge.clapi.mcp.server.backend.ExecutionSnapshot
import io.github.makeforge.clapi.mcp.server.backend.ExportCollectionInput
import io.github.makeforge.clapi.mcp.server.backend.ExportResultDto
import io.github.makeforge.clapi.mcp.server.backend.GetMockTrafficInput
import io.github.makeforge.clapi.mcp.server.backend.GitSyncInput
import io.github.makeforge.clapi.mcp.server.backend.GitSyncResultDto
import io.github.makeforge.clapi.mcp.server.backend.HeadlessWorkspaceBackend
import io.github.makeforge.clapi.mcp.server.backend.HistoryInspectResultDto
import io.github.makeforge.clapi.mcp.server.backend.HistoryListResultDto
import io.github.makeforge.clapi.mcp.server.backend.ImportSpecInput
import io.github.makeforge.clapi.mcp.server.backend.InspectHistoryInput
import io.github.makeforge.clapi.mcp.server.backend.InspectResponseInput
import io.github.makeforge.clapi.mcp.server.backend.InspectResponseResultDto
import io.github.makeforge.clapi.mcp.server.backend.ListHistoryInput
import io.github.makeforge.clapi.mcp.server.backend.MASKED_SECRET_PLACEHOLDER
import io.github.makeforge.clapi.mcp.server.backend.ManageCollectionInput
import io.github.makeforge.clapi.mcp.server.backend.ManageFolderInput
import io.github.makeforge.clapi.mcp.server.backend.McpWorkspaceBackend
import io.github.makeforge.clapi.mcp.server.backend.MockSchemaResourceDto
import io.github.makeforge.clapi.mcp.server.backend.MockServerDetailDto
import io.github.makeforge.clapi.mcp.server.backend.MockServerMcpBridge
import io.github.makeforge.clapi.mcp.server.backend.MockServerSummaryDto
import io.github.makeforge.clapi.mcp.server.backend.MockTrafficListDto
import io.github.makeforge.clapi.mcp.server.backend.PatchMockRouteInput
import io.github.makeforge.clapi.mcp.server.backend.RunTestSuiteInput
import io.github.makeforge.clapi.mcp.server.backend.SanitizedCollectionDto
import io.github.makeforge.clapi.mcp.server.backend.SanitizedConsoleEntryDto
import io.github.makeforge.clapi.mcp.server.backend.SanitizedEnvironmentDto
import io.github.makeforge.clapi.mcp.server.backend.SanitizedFolderDto
import io.github.makeforge.clapi.mcp.server.backend.SanitizedRequestDto
import io.github.makeforge.clapi.mcp.server.backend.SanitizedVariableDto
import io.github.makeforge.clapi.mcp.server.backend.SetVariableInput
import io.github.makeforge.clapi.mcp.server.backend.SubscribeRabbitMqInput
import io.github.makeforge.clapi.mcp.server.backend.SubscribeRabbitMqResultDto
import io.github.makeforge.clapi.mcp.server.backend.TestSuiteResultDto
import io.github.makeforge.clapi.mcp.server.backend.UpsertEnvironmentInput
import io.github.makeforge.clapi.mcp.server.backend.UpsertMockServerInput
import io.github.makeforge.clapi.mcp.server.backend.UpsertMockServerResultDto
import io.github.makeforge.clapi.mcp.server.backend.UpsertRequestInput
import io.github.makeforge.clapi.mcp.server.backend.WorkspaceTreeNodeDto
import io.github.makeforge.clapi.mcp.server.security.SecretSanitizer
import io.github.makeforge.clapi.ui.shared.network.NetworkClientFactory
import io.github.makeforge.clapi.ui.shared.persistence.WorkspaceRepository
import io.github.makeforge.clapi.ui.shared.persistence.toGlobalOpenCollectionDocument
import io.github.makeforge.clapi.ui.shared.platform.generateUuid
import io.github.makeforge.clapi.ui.shared.state.AppState
import io.github.makeforge.clapi.ui.shared.state.CollectionNode
import io.github.makeforge.clapi.ui.shared.state.ConsoleEntry
import io.github.makeforge.clapi.ui.shared.state.LogLevel
import io.github.makeforge.clapi.ui.shared.state.MutableKeyValue
import io.github.makeforge.clapi.ui.shared.state.TestResultEntry
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Live [McpWorkspaceBackend] implementation synchronized with a running [AppState] instance.
 *
 * Ensures that:
 * 1. Before any MCP operation, current in-memory [AppState] collections, environments,
 *    active environment, and global variables are flushed to the backing repository.
 * 2. After any MCP mutation, [AppState] collections, environments, active environment,
 *    and global variables are immediately updated and persisted via [WorkspaceRepository].
 */
class AppStateWorkspaceBackend(
    val appState: AppState,
    apiClient: ApiClient = KtorApiClient(),
) : McpWorkspaceBackend {

    private val syncMutex = Mutex()

    private val delegate: HeadlessWorkspaceBackend
        get() = cachedDelegate ?: createDelegate().also { cachedDelegate = it }

    private var cachedDelegate: HeadlessWorkspaceBackend? = null
    private val customApiClient: ApiClient = apiClient
    private var lastSyncedGlobalDoc: io.github.makeforge.clapi.core.model.opencollection.OpenCollectionDocument? = null
    private var lastSyncedActiveEnv: String? = null
    private var lastSyncedGlobalVars: Map<String, SetVariableInput> = emptyMap()
    private var lastSyncedEnvSecrets: Map<Pair<String, String>, SetVariableInput> = emptyMap()

    private fun createDelegate(): HeadlessWorkspaceBackend {
        val repo = WorkspaceRepository.canonicalRepository
        val baseDir = (repo as? DefaultCanonicalCollectionRepository)?.baseDirectory
        return HeadlessWorkspaceBackend(
            baseDirectory = baseDir,
            canonicalRepository = repo,
            apiClient = customApiClient,
            grpcClient = NetworkClientFactory.buildGrpcClient(appState.settings),
            gitRepositoryManager = appState.gitRepositoryManager,
            executionHistoryStore = appState.executionHistoryStore,
        )
    }

    private fun snapshotGlobalVarsFromAppState(): Map<String, SetVariableInput> {
        val map = linkedMapOf<String, SetVariableInput>()
        for (gv in appState.globalVariables) {
            if (gv.key.isBlank()) continue
            val trimmedKey = gv.key.trim()
            val kind = when {
                gv.secret -> "secret"
                gv.isDynamic -> "dynamic"
                else -> "regular"
            }
            map[trimmedKey] = SetVariableInput(
                scope = "global",
                key = trimmedKey,
                action = "upsert",
                kind = kind,
                variableType = gv.variableType.value,
                value = gv.value,
                enabled = gv.enabled,
                dynamicScript = gv.dynamicScript,
                dynamicParameters = gv.dynamicParameters.toList(),
            )
        }
        return map
    }

    private fun snapshotEnvSecretsFromAppState(): Map<Pair<String, String>, SetVariableInput> {
        val map = linkedMapOf<Pair<String, String>, SetVariableInput>()
        for (env in appState.environments) {
            for (v in env.variables) {
                if (v.secret && v.key.isNotBlank() && v.value.isNotBlank()) {
                    val trimmedKey = v.key.trim()
                    map[env.name to trimmedKey] = SetVariableInput(
                        scope = "environment",
                        target = env.name,
                        key = trimmedKey,
                        action = "upsert",
                        kind = "secret",
                        variableType = v.variableType.value,
                        value = v.value,
                        enabled = v.enabled,
                    )
                }
            }
        }
        return map
    }

    private suspend fun syncFromAppStateToDelegate() {
        val globalDoc = appState.toGlobalOpenCollectionDocument()
        if (globalDoc != lastSyncedGlobalDoc) {
            delegate.canonicalRepository.saveGlobalCollection(globalDoc)
            lastSyncedGlobalDoc = globalDoc
        }
        val activeEnvName = appState.environments.getOrNull(appState.selectedEnvIndex)?.name
        if (activeEnvName != null && activeEnvName != lastSyncedActiveEnv) {
            val synced = runCatching { delegate.setActiveEnvironment(activeEnvName) }.isSuccess
            if (synced) {
                lastSyncedActiveEnv = activeEnvName
            }
        }
        // Sync changed and deleted global variables into delegate
        val currentGlobalVars = snapshotGlobalVarsFromAppState()
        if (currentGlobalVars != lastSyncedGlobalVars) {
            for (removedKey in lastSyncedGlobalVars.keys - currentGlobalVars.keys) {
                delegate.setVariable(
                    SetVariableInput(
                        scope = "global",
                        key = removedKey,
                        action = "delete",
                    )
                )
            }
            for ((key, input) in currentGlobalVars) {
                if (lastSyncedGlobalVars[key] != input) {
                    delegate.setVariable(input)
                }
            }
            lastSyncedGlobalVars = currentGlobalVars
        }
        // Sync only changed in-memory environment secret values into delegate
        val currentEnvSecrets = snapshotEnvSecretsFromAppState()
        if (currentEnvSecrets != lastSyncedEnvSecrets) {
            for ((key, input) in currentEnvSecrets) {
                if (lastSyncedEnvSecrets[key] != input) {
                    delegate.setVariable(input)
                }
            }
            lastSyncedEnvSecrets = currentEnvSecrets
            // delegate.setVariable(scope="environment") persists the updated global doc
            lastSyncedGlobalDoc = appState.toGlobalOpenCollectionDocument()
        }
    }

    private suspend fun syncFromDelegateToAppState(
        forceRefreshIds: Set<String> = emptySet(),
        closeMissingLinkedTabs: Boolean = false,
        afterRefresh: () -> Unit = {},
    ) {
        val overview = delegate.listEnvironments(includeVariables = false)
        Snapshot.withMutableSnapshot {
            // Preserve in-memory secret values before reload
            val envSecretCache = mutableMapOf<Pair<String, String>, String>()
            appState.environments.forEach { env ->
                env.variables.filter { it.secret && it.value.isNotBlank() }.forEach { v ->
                    envSecretCache[env.name to v.key.trim()] = v.value
                }
            }

            WorkspaceRepository.load(appState)

            // Restore in-memory secret values
            appState.environments.forEach { env ->
                env.variables.filter { it.secret && it.value.isBlank() }.forEach { v ->
                    envSecretCache[env.name to v.key.trim()]?.let { v.value = it }
                }
            }

            if (overview.activeEnvironment != null) {
                val idx = appState.environments.indexOfFirst { it.name == overview.activeEnvironment }
                if (idx >= 0) {
                    appState.selectedEnvIndex = idx
                    appState.settings.selectedEnvName = overview.activeEnvironment!!
                }
            } else if (appState.selectedEnvIndex >= 0) {
                appState.selectedEnvIndex = -1
                appState.settings.selectedEnvName = ""
            }

            appState.notifyCollectionsChanged()
            appState.refreshOpenTabsFromCollections(
                forceRefreshIds = forceRefreshIds,
                closeMissingLinkedTabs = closeMissingLinkedTabs,
            )
            afterRefresh()
            WorkspaceRepository.save(appState)
            lastSyncedGlobalDoc = appState.toGlobalOpenCollectionDocument()
            lastSyncedActiveEnv = overview.activeEnvironment
            lastSyncedGlobalVars = snapshotGlobalVarsFromAppState()
            lastSyncedEnvSecrets = snapshotEnvSecretsFromAppState()
        }
    }

    override suspend fun listTree(
        collectionFilter: String?,
        kindFilter: String?,
        query: String?,
    ): List<WorkspaceTreeNodeDto> = syncMutex.withLock {
        syncFromAppStateToDelegate()
        delegate.listTree(collectionFilter, kindFilter, query)
    }

    override suspend fun getCollection(idOrPath: String): SanitizedCollectionDto = syncMutex.withLock {
        syncFromAppStateToDelegate()
        delegate.getCollection(idOrPath)
    }

    override suspend fun manageCollection(input: ManageCollectionInput): SanitizedCollectionDto = syncMutex.withLock {
        syncFromAppStateToDelegate()
        val result = delegate.manageCollection(input)
        syncFromDelegateToAppState(forceRefreshIds = setOf(result.id)) {
            appState.expandNodeInTree(result.id, expandSelf = true)
            appState.openCollection(result.id)
        }
        result
    }

    override suspend fun deleteCollection(idOrPath: String, confirm: Boolean): DeleteResultDto = syncMutex.withLock {
        syncFromAppStateToDelegate()
        val result = delegate.deleteCollection(idOrPath, confirm)
        syncFromDelegateToAppState(closeMissingLinkedTabs = true)
        result
    }

    override suspend fun manageFolder(input: ManageFolderInput): SanitizedFolderDto = syncMutex.withLock {
        syncFromAppStateToDelegate()
        val result = delegate.manageFolder(input)
        syncFromDelegateToAppState(forceRefreshIds = setOf(result.id)) {
            appState.expandNodeInTree(result.id, expandSelf = true)
            appState.openFolder(result.id)
        }
        result
    }

    override suspend fun deleteFolder(idOrPath: String, confirm: Boolean): DeleteResultDto = syncMutex.withLock {
        syncFromAppStateToDelegate()
        val result = delegate.deleteFolder(idOrPath, confirm)
        syncFromDelegateToAppState(closeMissingLinkedTabs = true)
        result
    }

    override suspend fun getRequest(idOrPath: String): SanitizedRequestDto = syncMutex.withLock {
        syncFromAppStateToDelegate()
        delegate.getRequest(idOrPath)
    }

    override suspend fun upsertRequest(input: UpsertRequestInput): SanitizedRequestDto = syncMutex.withLock {
        syncFromAppStateToDelegate()
        val result = delegate.upsertRequest(input)
        syncFromDelegateToAppState(forceRefreshIds = setOf(result.id)) {
            openAndFocusRequestNode(result.id, result.slashPath)
        }
        result
    }

    override suspend fun deleteRequest(idOrPath: String, confirm: Boolean): DeleteResultDto = syncMutex.withLock {
        syncFromAppStateToDelegate()
        val result = delegate.deleteRequest(idOrPath, confirm)
        syncFromDelegateToAppState(closeMissingLinkedTabs = true)
        result
    }

    override suspend fun listEnvironments(includeVariables: Boolean): EnvironmentsOverviewDto = syncMutex.withLock {
        syncFromAppStateToDelegate()
        delegate.listEnvironments(includeVariables)
    }

    override suspend fun getEnvironmentDetails(name: String): SanitizedEnvironmentDto = syncMutex.withLock {
        syncFromAppStateToDelegate()
        delegate.getEnvironmentDetails(name)
    }

    override suspend fun setActiveEnvironment(name: String?): EnvironmentsOverviewDto = syncMutex.withLock {
        syncFromAppStateToDelegate()
        val result = delegate.setActiveEnvironment(name)
        syncFromDelegateToAppState()
        result
    }

    override suspend fun upsertEnvironment(input: UpsertEnvironmentInput): SanitizedEnvironmentDto = syncMutex.withLock {
        syncFromAppStateToDelegate()
        val result = delegate.upsertEnvironment(input)
        syncFromDelegateToAppState()
        result
    }

    override suspend fun deleteEnvironment(name: String, confirm: Boolean): DeleteResultDto = syncMutex.withLock {
        syncFromAppStateToDelegate()
        val result = delegate.deleteEnvironment(name, confirm)
        syncFromDelegateToAppState()
        result
    }

    override suspend fun setVariable(input: SetVariableInput): SanitizedVariableDto = syncMutex.withLock {
        syncFromAppStateToDelegate()
        val result = delegate.setVariable(input)
        val scope = input.scope.trim().lowercase()
        val varType = VariableType.fromValue(input.variableType) ?: VariableType.STRING
        if (scope == "global") {
            Snapshot.withMutableSnapshot {
                val idx = appState.globalVariables.indexOfFirst { it.key.trim() == input.key.trim() }
                if (input.action.equals("delete", ignoreCase = true)) {
                    if (idx >= 0) appState.globalVariables.removeAt(idx)
                } else {
                    val prevVal = appState.globalVariables.getOrNull(idx)?.value.orEmpty()
                    val effectiveVal = if (input.kind == "secret" && input.value == MASKED_SECRET_PLACEHOLDER) prevVal else input.value
                    val kv = MutableKeyValue(
                        key = input.key.trim(),
                        value = effectiveVal,
                        enabled = input.enabled,
                        secret = input.kind == "secret",
                        isDynamic = input.kind == "dynamic",
                        variableType = varType,
                        dynamicScript = input.dynamicScript.orEmpty(),
                        dynamicParameters = input.dynamicParameters,
                    )
                    if (idx >= 0) appState.globalVariables[idx] = kv else appState.globalVariables.add(kv)
                }
                WorkspaceRepository.save(appState)
                lastSyncedGlobalVars = snapshotGlobalVarsFromAppState()
            }
        } else {
            syncFromDelegateToAppState()
            if (scope == "environment" && input.kind == "secret" && input.value != MASKED_SECRET_PLACEHOLDER) {
                Snapshot.withMutableSnapshot {
                    val envName = input.target ?: appState.environments.getOrNull(appState.selectedEnvIndex)?.name
                    val env = appState.environments.firstOrNull { it.name.equals(envName, ignoreCase = true) }
                    env?.variables?.firstOrNull { it.key.trim() == input.key.trim() }?.let { v ->
                        v.value = input.value
                    }
                    lastSyncedEnvSecrets = snapshotEnvSecretsFromAppState()
                }
            }
        }
        result
    }

    override suspend fun executeRequest(input: ExecuteRequestInput): ExecutionResultDto = syncMutex.withLock {
        syncFromAppStateToDelegate()
        val preOpenedTabId = Snapshot.withMutableSnapshot {
            val targetNode = findNodeById(appState.collections, input.requestId)
                ?: findNodeBySlashPath(appState.collections, input.requestId)
            if (targetNode != null && !targetNode.isFolder) {
                val tab = openAndFocusRequestNode(targetNode.id, null)
                tab?.isLoading = true
                tab?.lastError = null
                tab?.id
            } else {
                null
            }
        }
        val res = try {
            delegate.executeRequest(input)
        } catch (e: Throwable) {
            if (preOpenedTabId != null) {
                Snapshot.withMutableSnapshot {
                    appState.openTabs.firstOrNull { it.id == preOpenedTabId }?.let { tab ->
                        tab.isLoading = false
                        tab.lastError = e.message ?: "Request execution failed"
                    }
                }
            }
            throw e
        }
        val snapshot = delegate.snapshotCache.get(res.requestId)
        Snapshot.withMutableSnapshot {
            if (preOpenedTabId != null) {
                appState.openTabs.firstOrNull { it.id == preOpenedTabId }?.isLoading = false
            }
            applyExecutionToAppState(
                snapshot = snapshot,
                result = res,
                sourceLabel = "MCP",
                updateStandaloneTests = true,
                openTabIfMissing = true,
                focusTab = true,
            )
        }
        appState.refreshExecutionHistoryFromStore()
        res
    }

    private fun openAndFocusRequestNode(
        id: String,
        slashPath: String?,
    ): io.github.makeforge.clapi.ui.shared.state.RequestTabState? {
        val node = findNodeById(appState.collections, id)
            ?: slashPath?.let { findNodeBySlashPath(appState.collections, it) }
            ?: return null
        if (node.isFolder) return null
        appState.expandNodeInTree(node.id)
        val existingIdx = appState.openTabs.indexOfFirst { tab ->
            !tab.isFolderTab && !tab.isCollectionTab && !tab.isHistorySnapshotTab && (
                tab.id == node.id ||
                    tab.id == id ||
                    (node.requestRef != null && tab.requestRef == node.requestRef) ||
                    tab.requestRef == node.id ||
                    tab.requestRef == id
                )
        }
        if (existingIdx >= 0) {
            appState.activeTabIndex = existingIdx
            val tab = appState.openTabs[existingIdx]
            appState.selectedRequestId = tab.id
            return tab
        }
        appState.openRequest(
            requestId = node.id,
            name = node.name,
            method = node.method ?: HttpMethodType.GET,
            url = node.url.orEmpty(),
        )
        return appState.openTabs.firstOrNull { it.id == node.id }
    }

    private fun applyExecutionToAppState(
        snapshot: ExecutionSnapshot?,
        result: ExecutionResultDto,
        sourceLabel: String,
        updateStandaloneTests: Boolean,
        openTabIfMissing: Boolean = false,
        focusTab: Boolean = false,
    ) {
        val node = findNodeById(appState.collections, result.requestId)
            ?: findNodeBySlashPath(appState.collections, result.slashPath)
        val resolvedId = node?.id ?: result.requestId
        val method = node?.method ?: HttpMethodType.GET
        val name = node?.name ?: result.slashPath.substringAfterLast('/')
        val url = node?.url.orEmpty()

        // Keep legacy historyItems mirrored without creating a duplicate store entry
        val legacyItem = io.github.makeforge.clapi.ui.shared.state.HistoryItem(
            requestId = resolvedId,
            method = method,
            name = name,
            url = url,
            timestamp = result.executedAtEpochMillis,
            collectionId = appState.findCollectionIdForRequest(resolvedId),
        )
        appState.historyItems.removeAll { it.requestId == resolvedId || it.requestId == result.requestId }
        appState.historyItems.add(0, legacyItem)

        val methodLabel = node?.method?.name ?: node?.kind?.name ?: "REQ"
        val targetLabel = url.takeIf { it.isNotBlank() } ?: result.slashPath
        val level = when {
            result.scriptError != null -> LogLevel.ERROR
            result.statusCode in 200..399 -> LogLevel.SUCCESS
            result.statusCode >= 400 -> LogLevel.WARNING
            else -> LogLevel.INFO
        }
        appState.logNetworkEvent(
            message = "[$sourceLabel] $methodLabel $targetLabel → ${result.statusCode} ${result.statusText} (${result.metrics.responseTimeMs} ms)",
            level = level,
            echoToConsole = true,
        )

        val scriptLogs = snapshot?.scriptLogs ?: result.scriptLogs
        val scriptError = snapshot?.scriptError ?: result.scriptError
        scriptLogs.forEach { msg ->
            appendConsoleEntry(ConsoleEntry(message = "[$sourceLabel] $msg", level = LogLevel.INFO))
        }
        scriptError?.let { err ->
            appendConsoleEntry(ConsoleEntry(message = "[$sourceLabel Error] $err", level = LogLevel.ERROR))
        }

        val responseHeaders = (snapshot?.sanitizedResponseHeaders ?: result.responseHeaders).map { h ->
            KeyValueEntry(
                key = h.key,
                value = h.value,
                enabled = h.enabled,
                secret = h.secret,
                description = h.description.orEmpty(),
            )
        }
        val responseDef = ResponseDefinition(
            requestId = resolvedId,
            statusCode = snapshot?.statusCode ?: result.statusCode,
            statusText = snapshot?.statusText ?: result.statusText,
            headers = responseHeaders,
            cookies = emptyList(),
            bodyText = snapshot?.sanitizedBodyText ?: result.bodyPreview,
            contentType = snapshot?.contentType ?: result.contentType,
            executedAtEpochMillis = snapshot?.executedAtEpochMillis ?: result.executedAtEpochMillis,
            metrics = snapshot?.metrics ?: result.metrics,
        )
        val testEntries = (snapshot?.assertions ?: result.assertions).map { a ->
            TestResultEntry(name = a.name, passed = a.passed, message = a.message.orEmpty())
        }

        if (openTabIfMissing || focusTab) {
            val existingIdx = appState.openTabs.indexOfFirst { tab ->
                !tab.isFolderTab && !tab.isCollectionTab && !tab.isHistorySnapshotTab && (
                    tab.id == resolvedId ||
                        tab.id == result.requestId ||
                        tab.requestRef == resolvedId ||
                        tab.requestRef == result.requestId
                    )
            }
            if (existingIdx >= 0) {
                if (focusTab) {
                    appState.activeTabIndex = existingIdx
                    appState.selectedRequestId = appState.openTabs[existingIdx].id
                }
            } else if (openTabIfMissing && node != null && !node.isFolder) {
                openAndFocusRequestNode(node.id, result.slashPath)
            }
        }

        val matchingTabs = appState.openTabs.filter { tab ->
            !tab.isFolderTab && !tab.isCollectionTab && !tab.isHistorySnapshotTab && (
                tab.id == resolvedId ||
                    tab.id == result.requestId ||
                    tab.requestRef == resolvedId ||
                    tab.requestRef == result.requestId
                )
        }
        matchingTabs.forEach { tab ->
            tab.isLoading = false
            tab.response = responseDef
            tab.lastError = scriptError
            tab.testResults.clear()
            tab.testResults.addAll(testEntries)
        }
        if (updateStandaloneTests && matchingTabs.isEmpty() && testEntries.isNotEmpty()) {
            appState.setStandaloneTestResults(testEntries)
        }
    }

    private fun findNodeById(roots: List<CollectionNode>, id: String): CollectionNode? {
        for (node in roots) {
            if (node.id == id || node.requestRef == id) return node
            if (node.isFolder) {
                findNodeById(node.children, id)?.let { return it }
            }
        }
        return null
    }

    private fun findNodeBySlashPath(roots: List<CollectionNode>, slashPath: String): CollectionNode? {
        if (slashPath.isBlank()) return null
        fun walk(nodes: List<CollectionNode>, prefix: String): CollectionNode? {
            for (n in nodes) {
                val escapedName = n.name.replace("/", "\\/")
                val currentPath = if (prefix.isEmpty()) escapedName else "$prefix/$escapedName"
                if (currentPath == slashPath || currentPath.equals(slashPath, ignoreCase = true)) {
                    return n
                }
                if (n.isFolder) {
                    walk(n.children, currentPath)?.let { return it }
                }
            }
            return null
        }
        return walk(roots, "")
    }

    private fun appendConsoleEntry(entry: ConsoleEntry) {
        appState.consoleLogs.add(entry)
        val overflow = appState.consoleLogs.size - MAX_CONSOLE_LOG_ENTRIES
        if (overflow > 0) {
            repeat(overflow) { appState.consoleLogs.removeAt(0) }
        }
    }

    private companion object {
        private const val MAX_CONSOLE_LOG_ENTRIES = 500
    }

    override suspend fun subscribeRabbitMq(
        input: SubscribeRabbitMqInput,
    ): SubscribeRabbitMqResultDto = syncMutex.withLock {
        syncFromAppStateToDelegate()
        val res = delegate.subscribeRabbitMq(input)
        Snapshot.withMutableSnapshot {
            val node = findNodeById(appState.collections, res.requestId)
            val resolvedId = node?.id ?: res.requestId
            val name = node?.name ?: res.requestId
            val url = node?.url.orEmpty()

            appState.recordHistory(
                requestId = resolvedId,
                method = node?.method ?: HttpMethodType.GET,
                name = name,
                url = url,
                aliasRequestIds = setOf(res.requestId),
            )

            val level = if (res.error != null) LogLevel.ERROR else LogLevel.INFO
            val summary = if (res.error != null) {
                "[MCP] RabbitMQ Subscribe $name failed: ${res.error}"
            } else {
                "[MCP] RabbitMQ Subscribe $name → ${res.messageCount} message(s) in ${res.elapsedMs} ms"
            }
            appState.logNetworkEvent(summary, level = level, echoToConsole = true)

            val matchingTabs = appState.openTabs.filter { tab ->
                tab.id == resolvedId || tab.id == res.requestId || tab.requestRef == resolvedId
            }.ifEmpty {
                listOfNotNull(openAndFocusRequestNode(resolvedId, null))
            }
            matchingTabs.firstOrNull()?.let { firstTab ->
                val idx = appState.openTabs.indexOf(firstTab)
                if (idx >= 0) {
                    appState.activeTabIndex = idx
                    appState.selectedRequestId = firstTab.id
                }
            }
            matchingTabs.forEach { tab ->
                val rmq = tab.rabbitMqPayload ?: return@forEach
                rmq.runtime.error = res.error
                val cap = rmq.settings.maxTimelineMessages.coerceIn(1, 5000)
                res.messages.forEach { m ->
                    rmq.runtime.messages.add(
                        RabbitMqDeliveryMessage(
                            id = generateUuid(),
                            timestampEpochMillis = m.timestamp,
                            direction = MessageDirection.RECEIVED,
                            exchange = m.exchange,
                            routingKey = m.routingKey,
                            contentType = m.contentType,
                            headers = m.headers,
                            properties = AmqpMessageProperties(
                                contentType = m.properties.contentType,
                                contentEncoding = m.properties.contentEncoding,
                                correlationId = m.properties.correlationId,
                                replyTo = m.properties.replyTo,
                                messageId = m.properties.messageId,
                                type = m.properties.type,
                                appId = m.properties.appId,
                                expiration = m.properties.expiration,
                                priority = m.properties.priority,
                                deliveryMode = m.properties.deliveryMode,
                            ),
                            payloadText = m.bodyPreview,
                            isBinary = m.isBinary,
                            byteLength = m.byteLength,
                            ackStatus = AmqpAckStatus.AUTO_ACKED,
                        )
                    )
                }
                while (rmq.runtime.messages.size > cap) {
                    rmq.runtime.messages.removeAt(0)
                }
            }
        }
        res
    }

    override suspend fun inspectResponse(input: InspectResponseInput): InspectResponseResultDto = syncMutex.withLock {
        delegate.inspectResponse(input)
    }

    override suspend fun getLatestResponse(idOrPath: String, maxBodyLength: Int): ExecutionResultDto? = syncMutex.withLock {
        delegate.getLatestResponse(idOrPath, maxBodyLength)
    }

    override suspend fun runTestSuite(input: RunTestSuiteInput): TestSuiteResultDto = syncMutex.withLock {
        syncFromAppStateToDelegate()
        val suite = delegate.runTestSuite(input)
        Snapshot.withMutableSnapshot {
            val aggregatedTests = mutableListOf<TestResultEntry>()
            suite.results.forEach { item ->
                val snapshot = delegate.snapshotCache.get(item.requestId)
                if (snapshot != null) {
                    val dto = io.github.makeforge.clapi.mcp.server.inspection.ResponseSnapshotCache
                        .toExecutionResultDto(snapshot)
                    applyExecutionToAppState(
                        snapshot = snapshot,
                        result = dto,
                        sourceLabel = "MCP Suite",
                        updateStandaloneTests = false,
                    )
                } else if (item.error != null && !item.error!!.startsWith("SKIPPED:")) {
                    appState.logNetworkEvent(
                        message = "[MCP Suite] ${item.slashPath} failed: ${item.error}",
                        level = LogLevel.ERROR,
                        echoToConsole = true,
                    )
                }
                item.assertions.forEach { a ->
                    aggregatedTests.add(
                        TestResultEntry(
                            name = "[${item.name}] ${a.name}",
                            passed = a.passed,
                            message = a.message.orEmpty(),
                        )
                    )
                }
            }
            if (aggregatedTests.isNotEmpty()) {
                appState.setStandaloneTestResults(aggregatedTests)
            }
            val suiteLevel = if (suite.failedRequests == 0 && suite.failedAssertions == 0) LogLevel.SUCCESS else LogLevel.WARNING
            appState.logNetworkEvent(
                message = "[MCP Suite] ${suite.targetName}: ${suite.passedRequests}/${suite.totalRequests} requests passed, " +
                    "${suite.passedAssertions}/${suite.totalAssertions} assertions passed (${suite.durationMs} ms)",
                level = suiteLevel,
                echoToConsole = true,
            )
        }
        appState.refreshExecutionHistoryFromStore()
        suite
    }

    override suspend fun importSpecification(input: ImportSpecInput): SanitizedCollectionDto = syncMutex.withLock {
        syncFromAppStateToDelegate()
        val result = delegate.importSpecification(input)
        syncFromDelegateToAppState {
            appState.expandNodeInTree(result.id, expandSelf = true)
            appState.openCollection(result.id)
        }
        result
    }

    override suspend fun exportCollection(input: ExportCollectionInput): ExportResultDto = syncMutex.withLock {
        syncFromAppStateToDelegate()
        delegate.exportCollection(input)
    }

    override suspend fun gitSync(input: GitSyncInput): GitSyncResultDto = syncMutex.withLock {
        syncFromAppStateToDelegate()
        val result = delegate.gitSync(input)
        if (input.action.equals("pull", ignoreCase = true)) {
            syncFromDelegateToAppState(closeMissingLinkedTabs = true)
        }
        result
    }

    override suspend fun getConsoleLogs(limit: Int): List<SanitizedConsoleEntryDto> = syncMutex.withLock {
        val delegateLogs = delegate.getConsoleLogs(limit)
        if (delegateLogs.isNotEmpty()) return@withLock delegateLogs
        appState.consoleLogs.takeLast(limit.coerceIn(1, 200)).map {
            SanitizedConsoleEntryDto(
                timestamp = it.timestamp,
                level = it.level.name,
                message = it.message,
            )
        }
    }

    override suspend fun listHistory(input: ListHistoryInput): HistoryListResultDto = syncMutex.withLock {
        syncFromAppStateToDelegate()
        delegate.listHistory(input)
    }

    override suspend fun inspectHistory(input: InspectHistoryInput): HistoryInspectResultDto = syncMutex.withLock {
        syncFromAppStateToDelegate()
        delegate.inspectHistory(input)
    }

    // ── Mock Server Operations (live-synchronized with AppState.mockServerManager) ──

    private val mockBridge: MockServerMcpBridge by lazy {
        MockServerMcpBridge(
            manager = appState.mockServerManager,
            knownSecretsProvider = { collectAppStateKnownSecrets() },
            onAfterMutation = { rec ->
                Snapshot.withMutableSnapshot {
                    appState.syncMockServerTabNames(rec.id, rec.displayName)
                }
                WorkspaceRepository.save(appState)
            },
            onAfterDelete = { rec ->
                Snapshot.withMutableSnapshot {
                    appState.closeMockServerTabs(rec.id)
                }
                WorkspaceRepository.save(appState)
            },
        )
    }

    private fun collectAppStateKnownSecrets(): Set<String> {
        val secrets = mutableSetOf<String>()
        appState.globalVariables.forEach { gv ->
            if (gv.secret && gv.value.length >= SecretSanitizer.MIN_SCRUB_SECRET_LENGTH) {
                secrets.add(gv.value)
            }
        }
        appState.environments.forEach { env ->
            env.variables.forEach { v ->
                if (v.secret && v.value.length >= SecretSanitizer.MIN_SCRUB_SECRET_LENGTH) {
                    secrets.add(v.value)
                }
            }
        }
        return secrets
    }

    override suspend fun getMockSchema(): MockSchemaResourceDto = mockBridge.getMockSchema()

    override suspend fun listMockServers(
        runningOnly: Boolean,
        query: String?,
        protocol: String?,
    ): List<MockServerSummaryDto> =
        mockBridge.listMockServers(runningOnly = runningOnly, query = query, protocol = protocol)

    override suspend fun getMockServer(idOrName: String): MockServerDetailDto =
        mockBridge.getMockServer(idOrName)

    override suspend fun upsertMockServer(input: UpsertMockServerInput): UpsertMockServerResultDto =
        mockBridge.upsertMockServer(input)

    override suspend fun patchMockRoute(input: PatchMockRouteInput): UpsertMockServerResultDto =
        mockBridge.patchMockRoute(input)

    override suspend fun controlMockServer(input: ControlMockServerInput): ControlMockServerResultDto =
        mockBridge.controlMockServer(input)

    override suspend fun deleteMockServer(idOrName: String, confirm: Boolean): DeleteResultDto =
        mockBridge.deleteMockServer(idOrName, confirm)

    override suspend fun getMockTraffic(input: GetMockTrafficInput): MockTrafficListDto =
        mockBridge.getMockTraffic(input)

    override suspend fun clearMockTraffic(idOrName: String): ClearMockTrafficResultDto =
        mockBridge.clearMockTraffic(idOrName)
}

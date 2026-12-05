package io.github.makeforge.clapi.mock.server

import io.github.makeforge.clapi.core.model.mockserver.HttpMockRoute
import io.github.makeforge.clapi.core.model.mockserver.MockServerLifecycleStatus
import io.github.makeforge.clapi.core.model.mockserver.MockServerRuntimeState
import io.github.makeforge.clapi.core.model.mockserver.MockTrafficEntry
import io.github.makeforge.clapi.core.model.mockserver.MockValidationIssue
import io.github.makeforge.clapi.core.model.mockserver.MockValidationSeverity
import io.github.makeforge.clapi.core.model.mockserver.StoredMockServerRecord
import io.github.makeforge.clapi.core.model.storage.StorageExtension
import io.github.makeforge.clapi.core.storage.mockserver.DefaultMockServerRepository
import io.github.makeforge.clapi.core.storage.mockserver.MockServerRepository
import io.github.makeforge.clapi.core.storage.mockserver.MockServerSchemaValidator
import io.github.makeforge.clapi.core.storage.mockserver.MockServerSerializer
import io.github.makeforge.clapi.core.storage.mockserver.MockYamlParseResult
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.net.BindException
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

data class MockUpdateResult(
    val record: StoredMockServerRecord,
    val valid: Boolean,
    val hotReloaded: Boolean,
    val issues: List<MockValidationIssue>,
)

class MockServerManager(
    val repository: MockServerRepository = DefaultMockServerRepository(baseDirectory = null),
    val validator: MockServerSchemaValidator = MockServerSchemaValidator(),
    environmentProvider: MockEnvironmentProvider = MockEnvironmentProvider { MockEnvironmentContext() },
    @Volatile var responseRenderer: MockResponseRenderer = MockTemplateRenderer(environmentProvider = environmentProvider),
) {
    fun updateEnvironmentProvider(provider: MockEnvironmentProvider) {
        responseRenderer = MockTemplateRenderer(environmentProvider = provider)
    }
    private val mutex = Mutex()
    private val hosts = ConcurrentHashMap<String, KtorHttpMockServerHost>()
    private val trafficBuffers = ConcurrentHashMap<String, MockTrafficBuffer>()

    private val _records = MutableStateFlow<List<StoredMockServerRecord>>(emptyList())
    val records: StateFlow<List<StoredMockServerRecord>> = _records.asStateFlow()

    private val _runtimeStates = MutableStateFlow<Map<String, MockServerRuntimeState>>(emptyMap())
    val runtimeStates: StateFlow<Map<String, MockServerRuntimeState>> = _runtimeStates.asStateFlow()

    fun getTrafficBuffer(mockId: String): MockTrafficBuffer =
        trafficBuffers.computeIfAbsent(mockId) { MockTrafficBuffer() }

    fun getRuntimeState(mockId: String): MockServerRuntimeState =
        _runtimeStates.value[mockId] ?: MockServerRuntimeState(mockId = mockId)

    fun findRecord(idOrName: String): StoredMockServerRecord? {
        val needle = idOrName.trim()
        if (needle.isEmpty()) return null
        val list = _records.value
        return list.firstOrNull { it.id == needle }
            ?: list.firstOrNull { it.displayName.equals(needle, ignoreCase = true) }
    }

    fun validateYaml(rawYaml: String): MockYamlParseResult =
        MockServerSerializer.parseAndValidate(rawYaml, validator)

    suspend fun load(): List<StoredMockServerRecord> = mutex.withLock {
        val loaded = repository.loadAll().map { rec ->
            if (rec.document != null) rec
            else {
                val parsed = MockServerSerializer.parseAndValidate(rec.rawYaml, validator)
                rec.copy(document = parsed.document)
            }
        }
        _records.value = loaded
        val updatedStates = _runtimeStates.value.toMutableMap()
        loaded.forEach { rec ->
            val existing = updatedStates[rec.id]
            if (existing == null) {
                val parsed = MockServerSerializer.parseAndValidate(rec.rawYaml, validator)
                updatedStates[rec.id] = MockServerRuntimeState(
                    mockId = rec.id,
                    status = MockServerLifecycleStatus.STOPPED,
                    validationIssues = parsed.issues,
                    activeRouteCount = rec.document?.routes?.count { it.enabled } ?: 0,
                )
            }
            getTrafficBuffer(rec.id)
        }
        _runtimeStates.value = updatedStates
        loaded
    }

    suspend fun createFromStarter(
        name: String? = null,
        port: Int = 0,
        storage: StorageExtension = StorageExtension(),
    ): StoredMockServerRecord = mutex.withLock {
        val uniqueName = generateUniqueName(name?.takeIf { it.isNotBlank() } ?: "My HTTP Mock")
        val yaml = MockServerSerializer.starterYaml(uniqueName, port = port)
        val parsed = MockServerSerializer.parseAndValidate(yaml, validator)
        val record = StoredMockServerRecord(
            id = UUID.randomUUID().toString(),
            rawYaml = yaml,
            document = parsed.document,
            storage = storage,
            revision = 1L,
        )
        val updated = _records.value + record
        _records.value = updated
        getTrafficBuffer(record.id)
        updateRuntimeState(record.id) {
            MockServerRuntimeState(
                mockId = record.id,
                status = MockServerLifecycleStatus.STOPPED,
                validationIssues = parsed.issues,
                activeRouteCount = parsed.document?.routes?.count { it.enabled } ?: 0,
            )
        }
        repository.saveAll(updated)
        record
    }

    suspend fun createFromYaml(
        rawYaml: String,
        id: String = UUID.randomUUID().toString(),
        storage: StorageExtension = StorageExtension(),
    ): MockUpdateResult = mutex.withLock {
        val parsed = MockServerSerializer.parseAndValidate(rawYaml, validator)
        val record = StoredMockServerRecord(
            id = id,
            rawYaml = rawYaml,
            document = parsed.document,
            storage = storage,
            revision = 1L,
        )
        if (!parsed.isValid) {
            return@withLock MockUpdateResult(
                record = record,
                valid = false,
                hotReloaded = false,
                issues = parsed.issues,
            )
        }
        val updated = _records.value + record
        _records.value = updated
        getTrafficBuffer(record.id)
        updateRuntimeState(record.id) {
            MockServerRuntimeState(
                mockId = record.id,
                status = MockServerLifecycleStatus.STOPPED,
                validationIssues = parsed.issues,
                activeRouteCount = parsed.document?.routes?.count { it.enabled } ?: 0,
            )
        }
        repository.saveAll(updated)
        MockUpdateResult(
            record = record,
            valid = true,
            hotReloaded = false,
            issues = parsed.issues,
        )
    }

    suspend fun updateYaml(
        idOrName: String,
        rawYaml: String,
        persistEvenIfInvalid: Boolean = true,
    ): MockUpdateResult = mutex.withLock {
        val existing = findRecordLocked(idOrName)
            ?: throw NoSuchElementException("Mock server not found: $idOrName")
        val parsed = MockServerSerializer.parseAndValidate(rawYaml, validator)
        val runningHost = hosts[existing.id]

        if (!parsed.isValid) {
            val updatedRecord = if (persistEvenIfInvalid) {
                existing.copy(
                    rawYaml = rawYaml,
                    revision = existing.revision + 1L,
                )
            } else {
                existing
            }
            if (persistEvenIfInvalid) {
                replaceRecordLocked(updatedRecord)
                repository.saveAll(_records.value)
            }
            updateRuntimeState(existing.id) { current ->
                current.copy(
                    validationIssues = parsed.issues,
                    hasUnappliedInvalidEdits = runningHost != null,
                )
            }
            return@withLock MockUpdateResult(
                record = updatedRecord,
                valid = false,
                hotReloaded = false,
                issues = parsed.issues,
            )
        }

        val validDoc = parsed.document!!
        val updatedRecord = existing.copy(
            rawYaml = rawYaml,
            document = validDoc,
            revision = existing.revision + 1L,
        )
        replaceRecordLocked(updatedRecord)
        repository.saveAll(_records.value)

        var hotReloaded = false
        if (runningHost != null && runningHost.isRunning) {
            val compiled = HttpMockRouter.compile(validDoc)
            runningHost.updateTable(compiled)
            hotReloaded = true
            updateRuntimeState(existing.id) { current ->
                current.copy(
                    endpointUrl = runningHost.endpointUrl,
                    validationIssues = parsed.issues,
                    hasUnappliedInvalidEdits = false,
                    activeRouteCount = compiled.activeRouteCount,
                )
            }
        } else {
            updateRuntimeState(existing.id) { current ->
                current.copy(
                    validationIssues = parsed.issues,
                    hasUnappliedInvalidEdits = false,
                    activeRouteCount = validDoc.routes.count { it.enabled },
                )
            }
        }

        MockUpdateResult(
            record = updatedRecord,
            valid = true,
            hotReloaded = hotReloaded,
            issues = parsed.issues,
        )
    }

    suspend fun patchRoute(
        idOrName: String,
        action: String,
        routeId: String? = null,
        route: HttpMockRoute? = null,
        method: String? = null,
        path: String? = null,
    ): MockUpdateResult {
        val existing = mutex.withLock {
            findRecordLocked(idOrName) ?: throw NoSuchElementException("Mock server not found: $idOrName")
        }
        val doc = existing.document
            ?: throw IllegalStateException("Mock server '${existing.displayName}' does not have a valid document to patch.")
        val routes = doc.routes.toMutableList()
        val normalizedAction = action.trim().lowercase()

        when (normalizedAction) {
            "upsert" -> {
                val targetRoute = route ?: throw IllegalArgumentException("Route payload is required for upsert")
                val normalizedTarget = targetRoute.copy(
                    id = targetRoute.id ?: routeId,
                    method = targetRoute.method.trim().uppercase(),
                )
                val idx = findRouteIndex(
                    routes = routes,
                    routeId = routeId ?: normalizedTarget.id,
                    method = normalizedTarget.method,
                    path = normalizedTarget.path,
                )
                if (idx >= 0) {
                    routes[idx] = normalizedTarget
                } else {
                    routes.add(normalizedTarget)
                }
            }
            "delete" -> {
                val idx = findRouteIndex(
                    routes = routes,
                    routeId = routeId,
                    method = method?.trim()?.uppercase(),
                    path = path?.trim(),
                )
                if (idx < 0) {
                    throw NoSuchElementException(
                        "Mock route not found for deletion (routeId=$routeId, method=$method, path=$path)"
                    )
                }
                routes.removeAt(idx)
            }
            else -> throw IllegalArgumentException("Unsupported patch action '$action'. Expected 'upsert' or 'delete'.")
        }

        val updatedDoc = doc.copy(routes = routes)
        val updatedYaml = MockServerSerializer.serializeYaml(updatedDoc)
        return updateYaml(existing.id, updatedYaml, persistEvenIfInvalid = false)
    }

    suspend fun duplicate(idOrName: String): StoredMockServerRecord = mutex.withLock {
        val source = findRecordLocked(idOrName)
            ?: throw NoSuchElementException("Mock server not found: $idOrName")
        val newName = generateUniqueName("${source.displayName} Copy")
        val duplicatedYaml = if (source.document != null) {
            MockServerSerializer.serializeYaml(
                source.document!!.copy(info = source.document!!.info.copy(name = newName))
            )
        } else {
            source.rawYaml
        }
        val parsed = MockServerSerializer.parseAndValidate(duplicatedYaml, validator)
        val copyRecord = StoredMockServerRecord(
            id = UUID.randomUUID().toString(),
            rawYaml = duplicatedYaml,
            document = parsed.document,
            storage = StorageExtension(),
            revision = 1L,
        )
        val updated = _records.value + copyRecord
        _records.value = updated
        getTrafficBuffer(copyRecord.id)
        updateRuntimeState(copyRecord.id) {
            MockServerRuntimeState(
                mockId = copyRecord.id,
                status = MockServerLifecycleStatus.STOPPED,
                validationIssues = parsed.issues,
                activeRouteCount = parsed.document?.routes?.count { it.enabled } ?: 0,
            )
        }
        repository.saveAll(updated)
        copyRecord
    }

    suspend fun rename(idOrName: String, newName: String): MockUpdateResult {
        val trimmed = newName.trim()
        require(trimmed.isNotEmpty()) { "Mock server name cannot be blank" }
        val existing = mutex.withLock {
            findRecordLocked(idOrName) ?: throw NoSuchElementException("Mock server not found: $idOrName")
        }
        val doc = existing.document
            ?: throw IllegalStateException("Cannot rename mock server while YAML is invalid")
        val updatedDoc = doc.copy(info = doc.info.copy(name = trimmed))
        return updateYaml(existing.id, MockServerSerializer.serializeYaml(updatedDoc), persistEvenIfInvalid = false)
    }

    suspend fun updateStorage(idOrName: String, storage: StorageExtension): StoredMockServerRecord = mutex.withLock {
        val existing = findRecordLocked(idOrName)
            ?: throw NoSuchElementException("Mock server not found: $idOrName")
        val updated = existing.copy(storage = storage)
        replaceRecordLocked(updated)
        repository.saveAll(_records.value)
        updated
    }

    suspend fun updateLocalOverrides(
        idOrName: String,
        localPortOverride: Int? = null,
        localEnvironmentOverride: String? = null,
    ): StoredMockServerRecord = mutex.withLock {
        val existing = findRecordLocked(idOrName)
            ?: throw NoSuchElementException("Mock server not found: $idOrName")
        val updated = existing.copy(
            localPortOverride = localPortOverride,
            localEnvironmentOverride = localEnvironmentOverride,
        )
        replaceRecordLocked(updated)
        repository.saveAll(_records.value)
        updated
    }

    suspend fun delete(idOrName: String): StoredMockServerRecord = mutex.withLock {
        val existing = findRecordLocked(idOrName)
            ?: throw NoSuchElementException("Mock server not found: $idOrName")
        hosts.remove(existing.id)?.stop()
        trafficBuffers.remove(existing.id)
        val remaining = _records.value.filterNot { it.id == existing.id }
        _records.value = remaining
        _runtimeStates.value = _runtimeStates.value - existing.id
        repository.saveAll(remaining)
        existing
    }

    suspend fun start(
        idOrName: String,
        portOverride: Int? = null,
        enforceLoopback: Boolean = false,
        maxBindAttempts: Int = 2,
    ): MockServerRuntimeState = mutex.withLock {
        val record = findRecordLocked(idOrName)
            ?: throw NoSuchElementException("Mock server not found: $idOrName")
        val doc = record.document
            ?: run {
                val parsed = MockServerSerializer.parseAndValidate(record.rawYaml, validator)
                if (!parsed.isValid) {
                    val errState = MockServerRuntimeState(
                        mockId = record.id,
                        status = MockServerLifecycleStatus.ERROR,
                        lastError = parsed.issues.firstOrNull { it.severity == MockValidationSeverity.ERROR }?.message
                            ?: "Mock server YAML is invalid",
                        validationIssues = parsed.issues,
                    )
                    updateRuntimeState(record.id) { errState }
                    return@withLock errState
                }
                parsed.document!!
            }

        hosts.remove(record.id)?.stop()

        val effectiveHost = if (enforceLoopback) "127.0.0.1" else doc.server.host.trim().ifBlank { "127.0.0.1" }
        val requestedPort = (portOverride ?: record.localPortOverride ?: doc.server.port).coerceIn(0, 65535)
        val compiled = HttpMockRouter.compile(doc)
        val buffer = getTrafficBuffer(record.id)

        updateRuntimeState(record.id) { current ->
            current.copy(status = MockServerLifecycleStatus.STARTING, lastError = null)
        }

        var lastException: Throwable? = null
        val attempts = maxBindAttempts.coerceAtLeast(1)
        for (attempt in 1..attempts) {
            val hostInstance = KtorHttpMockServerHost(
                mockId = record.id,
                host = effectiveHost,
                requestedPort = requestedPort,
                initialTable = compiled,
                trafficBuffer = buffer,
                responseRendererProvider = { responseRenderer },
            )
            try {
                hostInstance.start()
                hosts[record.id] = hostInstance
                val runningState = MockServerRuntimeState(
                    mockId = record.id,
                    status = MockServerLifecycleStatus.RUNNING,
                    boundHost = effectiveHost,
                    boundPort = hostInstance.actualPort,
                    endpointUrl = hostInstance.endpointUrl,
                    lastError = null,
                    validationIssues = getRuntimeState(record.id).validationIssues,
                    hasUnappliedInvalidEdits = false,
                    activeRouteCount = compiled.activeRouteCount,
                )
                updateRuntimeState(record.id) { runningState }
                return@withLock runningState
            } catch (e: Throwable) {
                lastException = e
                runCatching { hostInstance.stop(0, 0) }
                if (isBindException(e) && attempt < attempts) {
                    runCatching { Thread.sleep(80L) }
                } else {
                    break
                }
            }
        }

        val errMsg = if (isBindException(lastException)) {
            "Port $requestedPort on $effectiveHost is already in use. Choose another port or set port: 0 for auto-assignment."
        } else {
            lastException?.message ?: "Failed to start mock server on $effectiveHost:$requestedPort"
        }
        val errorState = MockServerRuntimeState(
            mockId = record.id,
            status = MockServerLifecycleStatus.ERROR,
            boundHost = null,
            boundPort = null,
            endpointUrl = null,
            lastError = errMsg,
            validationIssues = getRuntimeState(record.id).validationIssues,
            activeRouteCount = compiled.activeRouteCount,
        )
        updateRuntimeState(record.id) { errorState }
        errorState
    }

    suspend fun stop(idOrName: String): MockServerRuntimeState = mutex.withLock {
        val record = findRecordLocked(idOrName)
            ?: throw NoSuchElementException("Mock server not found: $idOrName")
        updateRuntimeState(record.id) { it.copy(status = MockServerLifecycleStatus.STOPPING) }
        hosts.remove(record.id)?.stop()
        val stopped = MockServerRuntimeState(
            mockId = record.id,
            status = MockServerLifecycleStatus.STOPPED,
            boundHost = null,
            boundPort = null,
            endpointUrl = null,
            lastError = null,
            validationIssues = getRuntimeState(record.id).validationIssues,
            hasUnappliedInvalidEdits = false,
            activeRouteCount = record.document?.routes?.count { it.enabled } ?: 0,
        )
        updateRuntimeState(record.id) { stopped }
        stopped
    }

    suspend fun restart(
        idOrName: String,
        portOverride: Int? = null,
        enforceLoopback: Boolean = false,
    ): MockServerRuntimeState {
        stop(idOrName)
        return start(idOrName, portOverride = portOverride, enforceLoopback = enforceLoopback)
    }

    fun stopAll() {
        val running = hosts.entries.toList()
        hosts.clear()
        running.forEach { (_, hostInstance) ->
            runCatching { hostInstance.stop() }
        }
        val updated = _runtimeStates.value.mapValues { (id, state) ->
            val doc = _records.value.firstOrNull { it.id == id }?.document
            state.copy(
                status = MockServerLifecycleStatus.STOPPED,
                boundHost = null,
                boundPort = null,
                endpointUrl = null,
                activeRouteCount = doc?.routes?.count { it.enabled } ?: 0,
            )
        }
        _runtimeStates.value = updated
    }

    fun getTrafficSnapshot(mockId: String): List<MockTrafficEntry> =
        getTrafficBuffer(mockId).snapshot()

    fun clearTraffic(mockId: String): Int =
        getTrafficBuffer(mockId).clear()

    private fun findRecordLocked(idOrName: String): StoredMockServerRecord? = findRecord(idOrName)

    private fun replaceRecordLocked(updated: StoredMockServerRecord) {
        _records.value = _records.value.map { if (it.id == updated.id) updated else it }
    }

    private fun updateRuntimeState(
        mockId: String,
        transform: (MockServerRuntimeState) -> MockServerRuntimeState,
    ) {
        val currentMap = _runtimeStates.value
        val current = currentMap[mockId] ?: MockServerRuntimeState(mockId = mockId)
        _runtimeStates.value = currentMap + (mockId to transform(current))
    }

    private fun generateUniqueName(baseName: String): String {
        val existing = _records.value.map { it.displayName }.toSet()
        if (baseName !in existing) return baseName
        var idx = 1
        while ("$baseName ($idx)" in existing) {
            idx++
        }
        return "$baseName ($idx)"
    }

    private fun findRouteIndex(
        routes: List<HttpMockRoute>,
        routeId: String?,
        method: String?,
        path: String?,
    ): Int {
        if (!routeId.isNullOrBlank()) {
            val byId = routes.indexOfFirst { it.id == routeId }
            if (byId >= 0) return byId
        }
        if (!method.isNullOrBlank() && !path.isNullOrBlank()) {
            return routes.indexOfFirst {
                it.method.equals(method, ignoreCase = true) && it.path.trim() == path.trim()
            }
        }
        return -1
    }

    private fun isBindException(error: Throwable?): Boolean {
        var cursor = error
        while (cursor != null) {
            if (cursor is BindException) return true
            cursor = cursor.cause
        }
        return false
    }
}

package io.github.makeforge.clapi.mock.server

import io.github.makeforge.clapi.core.model.mockserver.GraphQlMockConfig
import io.github.makeforge.clapi.core.model.mockserver.GraphQlMockOperation
import io.github.makeforge.clapi.core.model.mockserver.GrpcMockConfig
import io.github.makeforge.clapi.core.model.mockserver.GrpcMockMethod
import io.github.makeforge.clapi.core.model.mockserver.HttpMockRoute
import io.github.makeforge.clapi.core.model.mockserver.MockProtocol
import io.github.makeforge.clapi.core.model.mockserver.MockServerDocument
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
import io.github.makeforge.clapi.mock.server.graphql.GraphQlMockRouter
import io.github.makeforge.clapi.mock.server.graphql.KtorGraphQlMockServerHost
import io.github.makeforge.clapi.mock.server.grpc.GrpcMockRouter
import io.github.makeforge.clapi.mock.server.grpc.GrpcMockServerHost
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
    @Volatile var baseDirectoryProvider: (StoredMockServerRecord) -> String? = { null },
) {
    fun updateEnvironmentProvider(provider: MockEnvironmentProvider) {
        responseRenderer = MockTemplateRenderer(environmentProvider = provider)
    }

    fun updateBaseDirectoryProvider(provider: (StoredMockServerRecord) -> String?) {
        baseDirectoryProvider = provider
    }

    private val mutex = Mutex()
    private val hosts = ConcurrentHashMap<String, MockServerHost>()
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

    /**
     * Validates YAML and, for gRPC definitions, also compiles `.proto` sources to catch
     * schema/import errors early (used by MCP `validateOnly` and live hot-reload).
     */
    suspend fun validateYamlDeep(rawYaml: String, baseDir: String? = null): MockYamlParseResult {
        val parsed = MockServerSerializer.parseAndValidate(rawYaml, validator)
        if (!parsed.isValid) return parsed
        val doc = parsed.document!!
        if (doc.protocol == MockProtocol.GRPC) {
            try {
                GrpcMockRouter.compile(doc, baseDir = baseDir)
            } catch (e: Throwable) {
                val issue = MockValidationIssue(
                    path = "$.grpc",
                    message = e.message ?: "Failed to compile gRPC proto schema",
                    severity = MockValidationSeverity.ERROR,
                    keyword = "protoCompile",
                )
                return MockYamlParseResult(document = null, issues = parsed.issues + issue)
            }
        }
        return parsed
    }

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
                    activeRouteCount = rec.activeRuleCount,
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
        protocol: MockProtocol = MockProtocol.HTTP,
        storage: StorageExtension = StorageExtension(),
    ): StoredMockServerRecord = mutex.withLock {
        val defaultName = when (protocol) {
            MockProtocol.HTTP -> "My HTTP Mock"
            MockProtocol.GRAPHQL -> "My GraphQL Mock"
            MockProtocol.GRPC -> "My gRPC Mock"
        }
        val uniqueName = generateUniqueName(name?.takeIf { it.isNotBlank() } ?: defaultName)
        val yaml = MockServerSerializer.starterYaml(uniqueName, port = port, protocol = protocol)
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
                activeRouteCount = record.activeRuleCount,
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
                activeRouteCount = record.activeRuleCount,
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
                existing.copy(rawYaml = rawYaml, revision = existing.revision + 1L)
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
        val baseDir = baseDirectoryProvider(existing)

        // If gRPC is running, compile .proto BEFORE mutating or swapping so invalid proto keeps running server healthy!
        var hotReloaded = false
        var activeCount = countActiveRules(validDoc)
        if (runningHost != null && runningHost.isRunning && runningHost.protocol == validDoc.protocol) {
            when (runningHost) {
                is KtorHttpMockServerHost -> {
                    val compiled = HttpMockRouter.compile(validDoc)
                    runningHost.updateTable(compiled)
                    activeCount = compiled.activeRouteCount
                    hotReloaded = true
                }
                is KtorGraphQlMockServerHost -> {
                    val compiled = GraphQlMockRouter.compile(validDoc, baseDir = baseDir)
                    runningHost.updateTable(compiled)
                    activeCount = compiled.activeOperationCount
                    hotReloaded = true
                }
                is GrpcMockServerHost -> {
                    val compiled = try {
                        GrpcMockRouter.compile(validDoc, baseDir = baseDir)
                    } catch (e: Throwable) {
                        val protoIssue = MockValidationIssue(
                            path = "$.grpc",
                            message = e.message ?: "Failed to compile gRPC proto schema",
                            severity = MockValidationSeverity.ERROR,
                            keyword = "protoCompile",
                        )
                        val allIssues = parsed.issues + protoIssue
                        val updatedRecord = if (persistEvenIfInvalid) {
                            existing.copy(rawYaml = rawYaml, revision = existing.revision + 1L)
                        } else existing
                        if (persistEvenIfInvalid) {
                            replaceRecordLocked(updatedRecord)
                            repository.saveAll(_records.value)
                        }
                        updateRuntimeState(existing.id) { current ->
                            current.copy(
                                validationIssues = allIssues,
                                hasUnappliedInvalidEdits = true,
                            )
                        }
                        return@withLock MockUpdateResult(
                            record = updatedRecord,
                            valid = false,
                            hotReloaded = false,
                            issues = allIssues,
                        )
                    }
                    runningHost.updateTable(compiled)
                    activeCount = compiled.activeMethodCount
                    hotReloaded = true
                }
            }
        }

        val updatedRecord = existing.copy(
            rawYaml = rawYaml,
            document = validDoc,
            revision = existing.revision + 1L,
        )
        replaceRecordLocked(updatedRecord)
        repository.saveAll(_records.value)

        updateRuntimeState(existing.id) { current ->
            current.copy(
                endpointUrl = if (hotReloaded) runningHost?.endpointUrl else current.endpointUrl,
                validationIssues = parsed.issues,
                hasUnappliedInvalidEdits = false,
                activeRouteCount = activeCount,
            )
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
                if (idx >= 0) routes[idx] = normalizedTarget else routes.add(normalizedTarget)
            }
            "delete" -> {
                val idx = findRouteIndex(
                    routes = routes,
                    routeId = routeId,
                    method = method?.trim()?.uppercase(),
                    path = path?.trim(),
                )
                if (idx < 0) {
                    throw NoSuchElementException("Mock route not found for deletion (routeId=$routeId, method=$method, path=$path)")
                }
                routes.removeAt(idx)
            }
            else -> throw IllegalArgumentException("Unsupported patch action '$action'. Expected 'upsert' or 'delete'.")
        }

        val updatedDoc = doc.copy(routes = routes)
        return updateYaml(existing.id, MockServerSerializer.serializeYaml(updatedDoc), persistEvenIfInvalid = false)
    }

    suspend fun patchGraphQlOperation(
        idOrName: String,
        action: String,
        operationId: String? = null,
        operation: GraphQlMockOperation? = null,
        operationName: String? = null,
    ): MockUpdateResult {
        val existing = mutex.withLock {
            findRecordLocked(idOrName) ?: throw NoSuchElementException("Mock server not found: $idOrName")
        }
        val doc = existing.document
            ?: throw IllegalStateException("Mock server '${existing.displayName}' does not have a valid document to patch.")
        require(doc.protocol == MockProtocol.GRAPHQL) {
            "Mock server '${existing.displayName}' has protocol '${doc.protocol.value}', not 'graphql'."
        }
        val gqlCfg = doc.graphql ?: GraphQlMockConfig()
        val ops = gqlCfg.operations.toMutableList()
        val normalizedAction = action.trim().lowercase()

        when (normalizedAction) {
            "upsert" -> {
                val target = operation ?: throw IllegalArgumentException("graphqlOperation payload is required for upsert")
                val normalizedTarget = target.copy(
                    id = target.id ?: operationId,
                    operationType = target.operationType.trim().lowercase().ifBlank { "query" },
                    operationName = target.operationName.trim(),
                )
                val idx = findGraphQlOpIndex(ops, operationId ?: normalizedTarget.id, normalizedTarget.operationName)
                if (idx >= 0) ops[idx] = normalizedTarget else ops.add(normalizedTarget)
            }
            "delete" -> {
                val idx = findGraphQlOpIndex(ops, operationId, operationName?.trim())
                if (idx < 0) {
                    throw NoSuchElementException("GraphQL mock operation not found for deletion (id=$operationId, operationName=$operationName)")
                }
                ops.removeAt(idx)
            }
            else -> throw IllegalArgumentException("Unsupported patch action '$action'. Expected 'upsert' or 'delete'.")
        }

        val updatedDoc = doc.copy(graphql = gqlCfg.copy(operations = ops))
        return updateYaml(existing.id, MockServerSerializer.serializeYaml(updatedDoc), persistEvenIfInvalid = false)
    }

    suspend fun patchGrpcMethod(
        idOrName: String,
        action: String,
        methodId: String? = null,
        grpcMethod: GrpcMockMethod? = null,
        service: String? = null,
        method: String? = null,
    ): MockUpdateResult {
        val existing = mutex.withLock {
            findRecordLocked(idOrName) ?: throw NoSuchElementException("Mock server not found: $idOrName")
        }
        val doc = existing.document
            ?: throw IllegalStateException("Mock server '${existing.displayName}' does not have a valid document to patch.")
        require(doc.protocol == MockProtocol.GRPC) {
            "Mock server '${existing.displayName}' has protocol '${doc.protocol.value}', not 'grpc'."
        }
        val grpcCfg = doc.grpc ?: GrpcMockConfig()
        val methods = grpcCfg.methods.toMutableList()
        val normalizedAction = action.trim().lowercase()

        when (normalizedAction) {
            "upsert" -> {
                val target = grpcMethod ?: throw IllegalArgumentException("grpcMethod payload is required for upsert")
                val normalizedTarget = target.copy(
                    id = target.id ?: methodId,
                    service = target.service.trim().removePrefix("/"),
                    method = target.method.trim(),
                )
                val idx = findGrpcMethodIndex(methods, methodId ?: normalizedTarget.id, normalizedTarget.service, normalizedTarget.method)
                if (idx >= 0) methods[idx] = normalizedTarget else methods.add(normalizedTarget)
            }
            "delete" -> {
                val idx = findGrpcMethodIndex(methods, methodId, service?.trim()?.removePrefix("/"), method?.trim())
                if (idx < 0) {
                    throw NoSuchElementException("gRPC mock method not found for deletion (id=$methodId, service=$service, method=$method)")
                }
                methods.removeAt(idx)
            }
            else -> throw IllegalArgumentException("Unsupported patch action '$action'. Expected 'upsert' or 'delete'.")
        }

        val updatedDoc = doc.copy(grpc = grpcCfg.copy(methods = methods))
        return updateYaml(existing.id, MockServerSerializer.serializeYaml(updatedDoc), persistEvenIfInvalid = false)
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
                activeRouteCount = copyRecord.activeRuleCount,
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
        val buffer = getTrafficBuffer(record.id)
        val baseDir = baseDirectoryProvider(record)

        updateRuntimeState(record.id) { current ->
            current.copy(status = MockServerLifecycleStatus.STARTING, lastError = null)
        }

        // Pre-compile protocol table (catching proto compilation errors cleanly before binding port)
        val activeRuleCount: Int
        val hostFactory: () -> MockServerHost = try {
            when (doc.protocol) {
                MockProtocol.HTTP -> {
                    val compiled = HttpMockRouter.compile(doc)
                    activeRuleCount = compiled.activeRouteCount
                    {
                        KtorHttpMockServerHost(
                            mockId = record.id,
                            host = effectiveHost,
                            requestedPort = requestedPort,
                            initialTable = compiled,
                            trafficBuffer = buffer,
                            responseRendererProvider = { responseRenderer },
                        )
                    }
                }
                MockProtocol.GRAPHQL -> {
                    val compiled = GraphQlMockRouter.compile(doc, baseDir = baseDir)
                    activeRuleCount = compiled.activeOperationCount
                    {
                        KtorGraphQlMockServerHost(
                            mockId = record.id,
                            host = effectiveHost,
                            requestedPort = requestedPort,
                            initialTable = compiled,
                            trafficBuffer = buffer,
                            responseRendererProvider = { responseRenderer },
                        )
                    }
                }
                MockProtocol.GRPC -> {
                    val compiled = GrpcMockRouter.compile(doc, baseDir = baseDir)
                    activeRuleCount = compiled.activeMethodCount
                    {
                        GrpcMockServerHost(
                            mockId = record.id,
                            host = effectiveHost,
                            requestedPort = requestedPort,
                            initialTable = compiled,
                            trafficBuffer = buffer,
                            responseRendererProvider = { responseRenderer },
                        )
                    }
                }
            }
        } catch (e: Throwable) {
            val errMsg = e.message ?: "Failed to compile ${doc.protocol.value} mock server schema"
            val errorState = MockServerRuntimeState(
                mockId = record.id,
                status = MockServerLifecycleStatus.ERROR,
                lastError = errMsg,
                validationIssues = getRuntimeState(record.id).validationIssues + MockValidationIssue(
                    path = "$.${doc.protocol.value}",
                    message = errMsg,
                    severity = MockValidationSeverity.ERROR,
                    keyword = "compile",
                ),
            )
            updateRuntimeState(record.id) { errorState }
            return@withLock errorState
        }

        var lastException: Throwable? = null
        val attempts = maxBindAttempts.coerceAtLeast(1)
        for (attempt in 1..attempts) {
            val hostInstance = hostFactory()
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
                    activeRouteCount = activeRuleCount,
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
            activeRouteCount = activeRuleCount,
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
            activeRouteCount = record.activeRuleCount,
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
            val rec = _records.value.firstOrNull { it.id == id }
            state.copy(
                status = MockServerLifecycleStatus.STOPPED,
                boundHost = null,
                boundPort = null,
                endpointUrl = null,
                activeRouteCount = rec?.activeRuleCount ?: 0,
            )
        }
        _runtimeStates.value = updated
    }

    fun getTrafficSnapshot(mockId: String): List<MockTrafficEntry> =
        getTrafficBuffer(mockId).snapshot()

    fun clearTraffic(mockId: String): Int =
        getTrafficBuffer(mockId).clear()

    private fun countActiveRules(doc: MockServerDocument): Int = when (doc.protocol) {
        MockProtocol.HTTP -> doc.routes.count { it.enabled }
        MockProtocol.GRAPHQL -> doc.graphql?.operations?.count { it.enabled } ?: 0
        MockProtocol.GRPC -> doc.grpc?.methods?.count { it.enabled } ?: 0
    }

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

    private fun findGraphQlOpIndex(
        ops: List<GraphQlMockOperation>,
        operationId: String?,
        operationName: String?,
    ): Int {
        if (!operationId.isNullOrBlank()) {
            val byId = ops.indexOfFirst { it.id == operationId }
            if (byId >= 0) return byId
        }
        if (!operationName.isNullOrBlank()) {
            return ops.indexOfFirst { it.operationName.trim() == operationName.trim() }
        }
        return -1
    }

    private fun findGrpcMethodIndex(
        methods: List<GrpcMockMethod>,
        methodId: String?,
        service: String?,
        method: String?,
    ): Int {
        if (!methodId.isNullOrBlank()) {
            val byId = methods.indexOfFirst { it.id == methodId }
            if (byId >= 0) return byId
        }
        if (!service.isNullOrBlank() && !method.isNullOrBlank()) {
            return methods.indexOfFirst {
                it.service.trim().removePrefix("/") == service && it.method.trim() == method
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

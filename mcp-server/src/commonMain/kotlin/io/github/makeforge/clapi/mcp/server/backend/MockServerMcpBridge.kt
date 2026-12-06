package io.github.makeforge.clapi.mcp.server.backend

import io.github.makeforge.clapi.core.model.mockserver.CLAPI_MOCK_SCHEMA_VERSION
import io.github.makeforge.clapi.core.model.mockserver.HttpMockResponse
import io.github.makeforge.clapi.core.model.mockserver.HttpMockRoute
import io.github.makeforge.clapi.core.model.mockserver.MockHeader
import io.github.makeforge.clapi.core.model.mockserver.MockProtocol
import io.github.makeforge.clapi.core.model.mockserver.MockServerRuntimeState
import io.github.makeforge.clapi.core.model.mockserver.MockTrafficEntry
import io.github.makeforge.clapi.core.model.mockserver.MockValidationIssue
import io.github.makeforge.clapi.core.model.mockserver.StoredMockServerRecord
import io.github.makeforge.clapi.core.storage.mockserver.MockServerSerializer
import io.github.makeforge.clapi.mcp.server.security.SecretSanitizer
import io.github.makeforge.clapi.mock.server.MockServerManager

/**
 * Shared MCP adapter over [MockServerManager] used by both [HeadlessWorkspaceBackend]
 * and desktop `AppStateWorkspaceBackend`, guaranteeing identical loopback-only security
 * enforcement and [SecretSanitizer] redaction across all MCP transports.
 */
class MockServerMcpBridge(
    val manager: MockServerManager,
    private val knownSecretsProvider: suspend () -> Set<String> = { emptySet() },
    private val onAfterMutation: (suspend (StoredMockServerRecord) -> Unit)? = null,
    private val onAfterDelete: (suspend (StoredMockServerRecord) -> Unit)? = null,
) {
    fun getMockSchema(): MockSchemaResourceDto {
        val rawSchema = manager.validator.loadRawSchemaJson()
        val d = "$"
        val templateSummary = """
            Template expressions use {{...}} in response body/data/errors, headers, trailers, and status messages:
            - HTTP introspection: {{req.method}}, {{req.path}}, {{req.params.<name>}}, {{req.query.<name>}}, {{req.headers.<name>}}, {{req.body}}, {{req.body.<json.path>}}
            - GraphQL introspection: {{req.operationName}}, {{req.operationType}}, {{req.query}}, {{req.variables.<json.path>}}, {{req.headers.<name>}}
            - gRPC introspection: {{req.service}}, {{req.method}}, {{req.body}}, {{req.body.<json.path>}}, {{req.metadata.<key>}}
            - Default fallback filter: {{req.query.role | default: 'member'}} or {{req.variables.id | default: '1'}} or {{req.body.user_id | default: '1'}}
            - Precedence: req.* > mock variables > bound environment non-secret variables > user dynamic variables > built-in dynamic & Faker tokens
            - Built-in & Faker tokens: {{${d}guid}}, {{${d}timestamp}}, {{${d}isoTimestamp}}, {{${d}randomInt}}, {{${d}randomInt(min, max)}}, {{${d}randomBoolean}}, {{${d}randomFirstName}}, {{${d}randomLastName}}, {{${d}randomFullName}}, {{${d}randomEmail}}, {{${d}randomUserName}}, {{${d}randomPrice}}, {{${d}randomRecentDate}}, {{${d}randomDatePast}}, {{${d}randomDateFuture}}, {{${d}randomCity}}, {{${d}randomCountry}}, {{${d}randomCompanyName}}, {{${d}randomJobTitle}}, {{${d}randomPhoneNumber}}, {{${d}randomColor}}, {{${d}randomHexColor}}, {{${d}randomUrl}}, {{${d}randomIP}}, {{${d}randomLoremWord}}, {{${d}randomLoremSentence}}
            - Secret isolation: secret: true environment variables and external vault secrets are NEVER resolved inside mock responses or metadata.
            - Protocols: protocol: http (routes[]), protocol: graphql (graphql.endpoint, optional graphql.schema SDL, graphql.operations[]), protocol: grpc (grpc.protoFiles[] and/or grpc.inlineProtos[], grpc.reflectionEnabled, grpc.methods[]).
        """.trimIndent()
        val httpExample = MockServerSerializer.starterYaml("Example HTTP Mock", port = 0, protocol = MockProtocol.HTTP)
        val graphqlExample = MockServerSerializer.starterYaml("Example GraphQL Mock", port = 0, protocol = MockProtocol.GRAPHQL)
        val grpcExample = MockServerSerializer.starterYaml("Example gRPC Mock", port = 0, protocol = MockProtocol.GRPC)
        return MockSchemaResourceDto(
            schemaVersion = CLAPI_MOCK_SCHEMA_VERSION,
            jsonSchema = rawSchema,
            templateSyntax = templateSummary,
            exampleYaml = httpExample,
            examples = mapOf(
                "http" to httpExample,
                "graphql" to graphqlExample,
                "grpc" to grpcExample,
            ),
        )
    }

    fun listMockServers(
        runningOnly: Boolean = false,
        query: String? = null,
        protocol: String? = null,
    ): List<MockServerSummaryDto> {
        val q = query?.trim().orEmpty()
        val protoFilter = protocol?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }
        return manager.records.value.mapNotNull { rec ->
            val rt = manager.getRuntimeState(rec.id)
            if (runningOnly && !rt.isRunning) return@mapNotNull null
            if (protoFilter != null && !rec.protocol.value.equals(protoFilter, ignoreCase = true)) return@mapNotNull null
            if (q.isNotEmpty()) {
                val matchesName = rec.displayName.contains(q, ignoreCase = true)
                val matchesDesc = rec.document?.info?.description?.contains(q, ignoreCase = true) == true
                if (!matchesName && !matchesDesc) return@mapNotNull null
            }
            rec.toSummaryDto(rt)
        }
    }

    fun getMockServer(idOrName: String): MockServerDetailDto {
        val rec = manager.findRecord(idOrName)
            ?: throw NodeNotFoundException(idOrName, "mock server")
        val rt = manager.getRuntimeState(rec.id)
        return MockServerDetailDto(
            server = rec.toSummaryDto(rt),
            rawYaml = rec.rawYaml,
            revision = rec.revision,
            validationIssues = rt.validationIssues.map { it.toDto() },
        )
    }

    suspend fun upsertMockServer(input: UpsertMockServerInput): UpsertMockServerResultDto {
        val parsed = if (input.validateOnly) {
            val baseDir = input.mockId?.let { manager.findRecord(it) }?.let { manager.baseDirectoryProvider(it) }
            manager.validateYamlDeep(input.yaml, baseDir = baseDir)
        } else {
            manager.validateYaml(input.yaml)
        }
        if (input.validateOnly) {
            return UpsertMockServerResultDto(
                valid = parsed.isValid,
                hotReloaded = false,
                server = null,
                issues = parsed.issues.map { it.toDto() },
            )
        }
        if (!parsed.isValid) {
            return UpsertMockServerResultDto(
                valid = false,
                hotReloaded = false,
                server = null,
                issues = parsed.issues.map { it.toDto() },
            )
        }

        val targetExisting = when {
            !input.mockId.isNullOrBlank() -> manager.findRecord(input.mockId)
            input.overwriteByName -> parsed.document?.info?.name?.let { manager.findRecord(it) }
            else -> null
        }

        val result = if (targetExisting != null) {
            manager.updateYaml(targetExisting.id, input.yaml, persistEvenIfInvalid = false)
        } else {
            manager.createFromYaml(input.yaml)
        }
        if (result.valid) {
            onAfterMutation?.invoke(result.record)
        }
        val rt = manager.getRuntimeState(result.record.id)
        return UpsertMockServerResultDto(
            valid = result.valid,
            hotReloaded = result.hotReloaded,
            server = if (result.valid) result.record.toSummaryDto(rt) else null,
            issues = result.issues.map { it.toDto() },
        )
    }

    suspend fun patchMockRoute(input: PatchMockRouteInput): UpsertMockServerResultDto {
        val rec = manager.findRecord(input.mockId)
            ?: throw NodeNotFoundException(input.mockId, "mock server")
        val res = when {
            input.graphqlOperation != null || rec.protocol == MockProtocol.GRAPHQL -> {
                manager.patchGraphQlOperation(
                    idOrName = rec.id,
                    action = input.action,
                    operationId = input.routeId,
                    operation = input.graphqlOperation,
                    operationName = input.operationName,
                )
            }
            input.grpcMethod != null || rec.protocol == MockProtocol.GRPC -> {
                manager.patchGrpcMethod(
                    idOrName = rec.id,
                    action = input.action,
                    methodId = input.routeId,
                    grpcMethod = input.grpcMethod,
                    service = input.service,
                    method = input.method,
                )
            }
            else -> {
                val routeModel = input.route?.let { p ->
                    HttpMockRoute(
                        id = p.id,
                        name = p.name,
                        enabled = p.enabled,
                        method = p.method,
                        path = p.path,
                        match = p.match,
                        delayMs = p.delayMs,
                        response = HttpMockResponse(
                            status = p.response.status,
                            statusText = p.response.statusText,
                            mimeType = p.response.mimeType,
                            headers = p.response.headers.map { MockHeader(it.name, it.value, it.disabled) },
                            body = p.response.body,
                        ),
                    )
                }
                manager.patchRoute(
                    idOrName = rec.id,
                    action = input.action,
                    routeId = input.routeId,
                    route = routeModel,
                    method = input.method,
                    path = input.path,
                )
            }
        }
        if (res.valid) {
            onAfterMutation?.invoke(res.record)
        }
        val rt = manager.getRuntimeState(res.record.id)
        return UpsertMockServerResultDto(
            valid = res.valid,
            hotReloaded = res.hotReloaded,
            server = if (res.valid) res.record.toSummaryDto(rt) else null,
            issues = res.issues.map { it.toDto() },
        )
    }

    suspend fun controlMockServer(input: ControlMockServerInput): ControlMockServerResultDto {
        val rec = manager.findRecord(input.mockId)
            ?: throw NodeNotFoundException(input.mockId, "mock server")
        val action = input.action.trim().lowercase()
        val rt = when (action) {
            "start" -> manager.start(rec.id, portOverride = input.port, enforceLoopback = true)
            "stop" -> manager.stop(rec.id)
            "restart" -> manager.restart(rec.id, portOverride = input.port, enforceLoopback = true)
            else -> throw IllegalArgumentException("Unsupported mock server action '${input.action}'. Expected 'start', 'stop', or 'restart'.")
        }
        val latest = manager.findRecord(rec.id) ?: rec
        return ControlMockServerResultDto(
            server = latest.toSummaryDto(rt),
            endpointUrl = rt.endpointUrl,
        )
    }

    suspend fun deleteMockServer(idOrName: String, confirm: Boolean): DeleteResultDto {
        val rec = manager.findRecord(idOrName)
            ?: throw NodeNotFoundException(idOrName, "mock server")
        if (!confirm) {
            throw IllegalArgumentException(
                "Refusing to delete mock server '${rec.displayName}' without confirm=true."
            )
        }
        val deleted = manager.delete(rec.id)
        onAfterDelete?.invoke(deleted)
        return DeleteResultDto(
            deleted = true,
            id = deleted.id,
            name = deleted.displayName,
            kind = "mock_server",
        )
    }

    suspend fun getMockTraffic(input: GetMockTrafficInput): MockTrafficListDto {
        val rec = manager.findRecord(input.mockId)
            ?: throw NodeNotFoundException(input.mockId, "mock server")
        val allEntries = manager.getTrafficSnapshot(rec.id)
        val clampedLimit = input.limit.coerceIn(1, 200)
        val clampedMaxBody = input.maxBodyLength.coerceIn(MIN_BODY_LENGTH, MAX_BODY_LENGTH)
        val methodFilter = input.method?.trim()?.uppercase()?.takeIf { it.isNotEmpty() }
        val knownSecrets = knownSecretsProvider()

        val filtered = allEntries
            .asSequence()
            .filter { entry ->
                if (input.unmatchedOnly && entry.isMatched) return@filter false
                if (methodFilter != null && !entry.method.equals(methodFilter, ignoreCase = true)) return@filter false
                if (input.statusCode != null && entry.responseStatus != input.statusCode) return@filter false
                true
            }
            .take(clampedLimit)
            .map { entry -> entry.toSanitizedDto(knownSecrets, clampedMaxBody) }
            .toList()

        return MockTrafficListDto(
            mockId = rec.id,
            totalBuffered = allEntries.size,
            returnedCount = filtered.size,
            entries = filtered,
        )
    }

    fun clearMockTraffic(idOrName: String): ClearMockTrafficResultDto {
        val rec = manager.findRecord(idOrName)
            ?: throw NodeNotFoundException(idOrName, "mock server")
        val cleared = manager.clearTraffic(rec.id)
        return ClearMockTrafficResultDto(
            mockId = rec.id,
            clearedCount = cleared,
        )
    }

    private fun StoredMockServerRecord.toSummaryDto(rt: MockServerRuntimeState): MockServerSummaryDto =
        MockServerSummaryDto(
            id = id,
            name = displayName,
            description = document?.info?.description,
            protocol = document?.protocol?.value ?: "http",
            status = rt.status.name,
            boundHost = rt.boundHost,
            boundPort = rt.boundPort,
            endpointUrl = rt.endpointUrl,
            routeCount = totalRuleCount,
            enabledRouteCount = activeRuleCount,
            storageType = storage.type.name.lowercase(),
            lastError = rt.lastError,
            hasUnappliedInvalidEdits = rt.hasUnappliedInvalidEdits,
        )

    private fun MockValidationIssue.toDto(): MockValidationIssueDto =
        MockValidationIssueDto(
            path = path,
            message = message,
            line = line,
            column = column,
            severity = severity.name,
            keyword = keyword,
        )

    private fun MockTrafficEntry.toSanitizedDto(
        knownSecrets: Set<String>,
        maxBodyLength: Int,
    ): SanitizedMockTrafficEntryDto {
        val scrubbedReq = SecretSanitizer.scrubText(requestBodyPreview, knownSecrets)
        val (reqBody, reqTrunc) = capText(scrubbedReq, maxBodyLength, requestBodyTruncated)
        val scrubbedRes = SecretSanitizer.scrubText(responseBodyPreview, knownSecrets)
        val (resBody, resTrunc) = capText(scrubbedRes, maxBodyLength, responseBodyTruncated)

        return SanitizedMockTrafficEntryDto(
            id = id,
            timestampEpochMs = timestampEpochMs,
            protocol = protocol.value,
            clientAddress = clientAddress,
            method = method,
            path = path,
            queryString = SecretSanitizer.scrubText(queryString, knownSecrets),
            operationLabel = operationLabel,
            requestHeaders = requestHeaders.map { h ->
                SecretSanitizer.sanitizeHeader(
                    key = h.name,
                    value = h.value,
                    enabled = !h.disabled,
                    knownSecrets = knownSecrets,
                )
            },
            requestBodyPreview = reqBody,
            requestBodyTruncated = reqTrunc,
            isMatched = isMatched,
            matchedRouteId = matchedRouteId,
            matchedRoutePattern = matchedRoutePattern,
            responseStatus = responseStatus,
            responseStatusLabel = responseStatusLabel ?: responseStatus.toString(),
            responseHeaders = responseHeaders.map { h ->
                SecretSanitizer.sanitizeHeader(
                    key = h.name,
                    value = h.value,
                    enabled = !h.disabled,
                    knownSecrets = knownSecrets,
                )
            },
            responseTrailers = responseTrailers.map { t ->
                SecretSanitizer.sanitizeHeader(
                    key = t.name,
                    value = t.value,
                    enabled = !t.disabled,
                    knownSecrets = knownSecrets,
                )
            },
            responseBodyPreview = resBody,
            responseBodyTruncated = resTrunc,
            durationMs = durationMs,
            warnings = warnings.map { SecretSanitizer.scrubText(it, knownSecrets) },
        )
    }

    private fun capText(text: String, maxChars: Int, alreadyTruncated: Boolean): Pair<String, Boolean> {
        if (text.length <= maxChars) return text to alreadyTruncated
        return text.substring(0, maxChars) to true
    }
}

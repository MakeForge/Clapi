package io.github.makeforge.clapi.mcp.server.backend

import io.github.makeforge.clapi.core.model.mockserver.CLAPI_MOCK_SCHEMA_VERSION
import io.github.makeforge.clapi.core.model.mockserver.HttpMockResponse
import io.github.makeforge.clapi.core.model.mockserver.HttpMockRoute
import io.github.makeforge.clapi.core.model.mockserver.MockHeader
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
            Template expressions use {{...}} in response body, headers, and statusText:
            - Request introspection: {{req.method}}, {{req.path}}, {{req.params.<name>}}, {{req.query.<name>}}, {{req.headers.<name>}}, {{req.body}}, {{req.body.<json.path>}}
            - Default fallback filter: {{req.query.role | default: 'member'}} or {{req.query.limit | default: 10}}
            - Precedence: req.* > mock variables > bound environment non-secret variables > user dynamic variables > built-in dynamic & Faker tokens
            - Built-in & Faker tokens: {{${d}guid}}, {{${d}timestamp}}, {{${d}isoTimestamp}}, {{${d}randomInt}}, {{${d}randomInt(min, max)}}, {{${d}randomBoolean}}, {{${d}randomFirstName}}, {{${d}randomLastName}}, {{${d}randomFullName}}, {{${d}randomEmail}}, {{${d}randomUserName}}, {{${d}randomPrice}}, {{${d}randomRecentDate}}, {{${d}randomDatePast}}, {{${d}randomDateFuture}}, {{${d}randomCity}}, {{${d}randomCountry}}, {{${d}randomCompanyName}}, {{${d}randomJobTitle}}, {{${d}randomPhoneNumber}}, {{${d}randomColor}}, {{${d}randomHexColor}}, {{${d}randomUrl}}, {{${d}randomIP}}, {{${d}randomLoremWord}}, {{${d}randomLoremSentence}}
            - Secret isolation: secret: true environment variables and external vault secrets are NEVER resolved inside mock responses.
            - Route path matching: static > :param / {param} > trailing * wildcard > declaration order.
        """.trimIndent()
        return MockSchemaResourceDto(
            schemaVersion = CLAPI_MOCK_SCHEMA_VERSION,
            jsonSchema = rawSchema,
            templateSyntax = templateSummary,
            exampleYaml = MockServerSerializer.starterYaml("Example HTTP Mock", port = 0),
        )
    }

    fun listMockServers(runningOnly: Boolean = false, query: String? = null): List<MockServerSummaryDto> {
        val q = query?.trim().orEmpty()
        return manager.records.value.mapNotNull { rec ->
            val rt = manager.getRuntimeState(rec.id)
            if (runningOnly && !rt.isRunning) return@mapNotNull null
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
        val parsed = manager.validateYaml(input.yaml)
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
        val routeModel = input.route?.let { p ->
            HttpMockRoute(
                id = p.id,
                name = p.name,
                enabled = p.enabled,
                method = p.method,
                path = p.path,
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
        val res = manager.patchRoute(
            idOrName = rec.id,
            action = input.action,
            routeId = input.routeId,
            route = routeModel,
            method = input.method,
            path = input.path,
        )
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
            routeCount = document?.routes?.size ?: 0,
            enabledRouteCount = document?.routes?.count { it.enabled } ?: 0,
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
            clientAddress = clientAddress,
            method = method,
            path = path,
            queryString = SecretSanitizer.scrubText(queryString, knownSecrets),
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
            responseHeaders = responseHeaders.map { h ->
                SecretSanitizer.sanitizeHeader(
                    key = h.name,
                    value = h.value,
                    enabled = !h.disabled,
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

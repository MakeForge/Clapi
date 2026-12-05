// Modified by MakeForge (2026)
package io.github.makeforge.clapi.ui.shared.components.executor

import io.github.makeforge.clapi.core.model.AuthType
import io.github.makeforge.clapi.core.model.BodyType
import io.github.makeforge.clapi.core.model.ExecutionHistoryIndexEntry
import io.github.makeforge.clapi.core.model.ExecutionHistoryPayload
import io.github.makeforge.clapi.core.model.HistoryAssertionResult
import io.github.makeforge.clapi.core.model.HistoryExecutionSource
import io.github.makeforge.clapi.core.model.HistoryKeyValue
import io.github.makeforge.clapi.core.model.HistoryOutcome
import io.github.makeforge.clapi.core.model.HistoryRequestSnapshot
import io.github.makeforge.clapi.core.model.HistoryResponseSnapshot
import io.github.makeforge.clapi.core.model.HistorySecretScrubber
import io.github.makeforge.clapi.core.model.HttpMethodType
import io.github.makeforge.clapi.core.model.KeyValueEntry
import io.github.makeforge.clapi.core.model.RequestKind
import io.github.makeforge.clapi.core.model.ResponseDefinition
import io.github.makeforge.clapi.core.model.ResponseMetrics
import io.github.makeforge.clapi.core.model.historyOutcomeForHttpStatus
import io.github.makeforge.clapi.ui.shared.platform.currentTimeMillis
import io.github.makeforge.clapi.ui.shared.platform.generateUuid
import io.github.makeforge.clapi.ui.shared.state.AppState
import io.github.makeforge.clapi.ui.shared.state.RequestTabState
import io.github.makeforge.clapi.ui.shared.state.TestResultEntry

/**
 * Builds capture-time sanitized [ExecutionHistoryIndexEntry] + [ExecutionHistoryPayload]
 * snapshots from UI and MCP executions, collecting active secret values across all scopes.
 */
object HistoryCaptureHelper {

    fun collectAllSecrets(
        state: AppState,
        tab: RequestTabState? = null,
        resolvedSecrets: Map<String, String>? = null,
    ): Pair<Set<String>, List<Pair<String, String>>> {
        val secrets = mutableSetOf<String>()
        val basicPairs = mutableListOf<Pair<String, String>>()

        secrets.addAll(SecretLogRedactor.collectSecretValues(state, tab, resolvedSecrets))

        fun addSecret(value: String?) {
            val trimmed = value?.trim().orEmpty()
            if (trimmed.length >= HistorySecretScrubber.MIN_SCRUB_SECRET_LENGTH &&
                trimmed != HistorySecretScrubber.MASKED_SECRET_PLACEHOLDER
            ) {
                secrets.add(trimmed)
            }
        }

        if (tab != null) {
            tab.variables.forEach { if (it.enabled && it.secret) addSecret(it.value) }
            tab.headers.forEach { if (it.enabled && it.secret) addSecret(it.value) }
            addSecret(tab.authPassword)
            addSecret(tab.authToken)
            addSecret(tab.authApiValue)
            addSecret(tab.authOAuth2ClientSecret)
            addSecret(tab.authOAuth2Password)
            addSecret(tab.authOAuth2AccessToken)
            addSecret(tab.authOAuth2RefreshToken)
            if (tab.authUsername.isNotBlank() && tab.authPassword.isNotBlank()) {
                basicPairs.add(tab.authUsername to tab.authPassword)
            }
            if (tab.authOAuth2Username.isNotBlank() && tab.authOAuth2Password.isNotBlank()) {
                basicPairs.add(tab.authOAuth2Username to tab.authOAuth2Password)
            }
        }
        return secrets to basicPairs
    }

    fun buildAuthSummary(tab: RequestTabState): String? = when (tab.authType) {
        AuthType.NONE -> null
        AuthType.INHERIT -> "Inherit"
        AuthType.BASIC -> if (tab.authUsername.isNotBlank()) "Basic (${tab.authUsername})" else "Basic (masked)"
        AuthType.BEARER -> "Bearer (masked)"
        AuthType.JWT -> "JWT (masked)"
        AuthType.API_KEY -> {
            val keyName = tab.authApiKey.ifBlank { "key" }
            "API Key (${tab.authApiPlacement}: $keyName)"
        }
        AuthType.OAUTH2 -> "OAuth 2.0 (${tab.authOAuth2Flow.value})"
    }

    fun captureFromTab(
        state: AppState,
        tab: RequestTabState,
        resolvedUrl: String,
        sentHeaders: List<KeyValueEntry> = emptyList(),
        sentBodyType: BodyType = tab.bodyType,
        sentBodyText: String? = null,
        protocolExtras: Map<String, String> = emptyMap(),
        operationLabel: String? = null,
        response: ResponseDefinition? = null,
        errorMessage: String? = null,
        cancelled: Boolean = false,
        durationMs: Long = response?.metrics?.responseTimeMs ?: 0L,
        assertions: List<TestResultEntry> = tab.testResults.toList(),
        scriptLogs: List<String> = emptyList(),
        scriptError: String? = null,
        source: HistoryExecutionSource = HistoryExecutionSource.UI,
        resolvedSecrets: Map<String, String>? = null,
        executionId: String = generateUuid(),
        executedAtEpochMs: Long = response?.executedAtEpochMillis ?: currentTimeMillis(),
    ): Pair<ExecutionHistoryIndexEntry, ExecutionHistoryPayload> {
        val (secrets, basicPairs) = collectAllSecrets(state, tab, resolvedSecrets)

        val resolvedNode = state.findRequestNodeForTab(tab)
        val originRequestId = resolvedNode?.id ?: tab.id
        val isAdHoc = resolvedNode == null
        val collectionId = tab.collectionId ?: resolvedNode?.let { state.findCollectionIdForRequest(it.id) }
        val collectionName = tab.collectionName ?: collectionId?.let { cid ->
            state.collections.firstOrNull { it.id == cid }?.name
        }
        val folderPath = tab.folderPath
        val slashPath = if (!isAdHoc && collectionName != null) {
            (listOf(collectionName) + folderPath + tab.name).joinToString("/")
        } else {
            null
        }

        val requestHeaders = if (sentHeaders.isNotEmpty()) {
            sentHeaders.map { h ->
                HistoryKeyValue(
                    key = h.key,
                    value = h.value,
                    enabled = h.enabled,
                    secret = h.secret || HistorySecretScrubber.isSensitiveHeader(h.key),
                    description = h.description,
                )
            }
        } else {
            tab.headers.filter { it.key.isNotBlank() }.map { h ->
                HistoryKeyValue(
                    key = h.key,
                    value = h.value,
                    enabled = h.enabled,
                    secret = h.secret || HistorySecretScrubber.isSensitiveHeader(h.key),
                    description = h.description,
                )
            }
        }

        val queryParams = tab.params.filter { it.key.isNotBlank() }.map { p ->
            HistoryKeyValue(
                key = p.key,
                value = p.value,
                enabled = p.enabled,
                secret = p.secret,
                description = p.description,
            )
        }

        val effectiveBody = sentBodyText ?: when (sentBodyType) {
            BodyType.NONE -> null
            BodyType.FORM_DATA -> tab.formRows
                .filter { it.enabled && it.key.isNotBlank() }
                .joinToString("\n") { "${it.key}=${it.value}" }
                .takeIf { it.isNotEmpty() }
            BodyType.X_WWW_FORM_URLENCODED -> tab.urlencodedRows
                .filter { it.enabled && it.key.isNotBlank() }
                .joinToString("&") { "${it.key}=${it.value}" }
                .takeIf { it.isNotEmpty() }
            else -> tab.bodyContent.takeIf { it.isNotEmpty() }
        }

        val rawRequestSnapshot = HistoryRequestSnapshot(
            url = resolvedUrl.ifBlank { tab.url },
            rawUrlTemplate = tab.url.takeIf { it.isNotBlank() },
            method = tab.method,
            kind = tab.kind,
            queryParams = queryParams,
            headers = requestHeaders,
            authType = tab.authType,
            authSummary = buildAuthSummary(tab),
            bodyType = sentBodyType,
            bodyText = effectiveBody,
            bodyOriginalBytes = effectiveBody?.encodeToByteArray()?.size?.toLong() ?: 0L,
            protocolExtras = protocolExtras,
        )

        val outcome = when {
            cancelled -> HistoryOutcome.CANCELLED
            response != null -> historyOutcomeForHttpStatus(response.statusCode)
            else -> HistoryOutcome.NETWORK_ERROR
        }

        val statusCode = response?.statusCode
        val statusText = when {
            cancelled -> "Cancelled"
            response != null -> response.statusText.ifBlank { statusCode?.toString() ?: "" }
            else -> errorMessage?.lineSequence()?.firstOrNull()?.take(120) ?: "Network Error"
        }

        val rawResponseSnapshot = HistoryResponseSnapshot(
            statusCode = statusCode,
            statusText = statusText,
            errorMessage = errorMessage,
            headers = response?.headers.orEmpty().map { h ->
                HistoryKeyValue(
                    key = h.key,
                    value = h.value,
                    enabled = h.enabled,
                    secret = h.secret || HistorySecretScrubber.isSensitiveHeader(h.key),
                    description = h.description,
                )
            },
            contentType = response?.contentType,
            bodyText = response?.bodyText,
            bodyOriginalBytes = response?.metrics?.responseSizeBytes
                ?: response?.bodyText?.encodeToByteArray()?.size?.toLong()
                ?: 0L,
            metrics = response?.metrics ?: ResponseMetrics(
                statusCode = statusCode ?: 0,
                responseTimeMs = durationMs.coerceAtLeast(0L),
                responseSizeBytes = 0L,
            ),
            assertions = assertions.map { a ->
                HistoryAssertionResult(name = a.name, passed = a.passed, message = a.message.takeIf { it.isNotBlank() })
            },
            scriptLogs = scriptLogs,
            scriptError = scriptError,
        )

        val cleanRequest = HistorySecretScrubber.sanitizeRequestSnapshot(rawRequestSnapshot, secrets, basicPairs)
        val cleanResponse = HistorySecretScrubber.sanitizeResponseSnapshot(rawResponseSnapshot, secrets, basicPairs)

        val indexEntry = ExecutionHistoryIndexEntry(
            executionId = executionId,
            originRequestId = originRequestId,
            isAdHoc = isAdHoc,
            collectionId = collectionId,
            collectionName = collectionName,
            folderPath = folderPath,
            slashPath = slashPath,
            source = source,
            kind = tab.kind,
            method = tab.method,
            operationLabel = operationLabel,
            name = tab.name.ifBlank { cleanRequest.url.ifBlank { "Untitled" } },
            sanitizedUrl = cleanRequest.url,
            executedAtEpochMs = executedAtEpochMs,
            statusCode = statusCode,
            statusText = cleanResponse.statusText,
            outcome = outcome,
            durationMs = cleanResponse.metrics.responseTimeMs.coerceAtLeast(0L),
            responseSizeBytes = cleanResponse.bodyOriginalBytes,
            contentType = cleanResponse.contentType,
            assertionTotal = cleanResponse.assertions.size,
            assertionPassed = cleanResponse.assertions.count { it.passed },
            hasPayload = true,
        )

        val payload = ExecutionHistoryPayload(
            executionId = executionId,
            request = cleanRequest,
            response = cleanResponse,
        )
        return indexEntry to payload
    }
}

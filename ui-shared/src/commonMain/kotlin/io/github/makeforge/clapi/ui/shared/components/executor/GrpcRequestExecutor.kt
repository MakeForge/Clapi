package io.github.makeforge.clapi.ui.shared.components.executor

import io.github.makeforge.clapi.core.model.AuthType
import io.github.makeforge.clapi.core.model.KeyValueEntry
import io.github.makeforge.clapi.core.model.ResponseDefinition
import io.github.makeforge.clapi.core.model.ResponseMetrics
import io.github.makeforge.clapi.core.model.json.Json5
import io.github.makeforge.clapi.core.network.ApiClient
import io.github.makeforge.clapi.core.network.NetworkLogger
import io.github.makeforge.clapi.core.network.NoOpNetworkLogger
import io.github.makeforge.clapi.core.network.RetryPolicy
import io.github.makeforge.clapi.core.network.VariableResolver
import io.github.makeforge.clapi.core.network.getEnvironmentVariable
import io.github.makeforge.clapi.core.network.grpc.DynamicGrpcClient
import io.github.makeforge.clapi.core.network.grpc.GrpcCallRequest
import io.github.makeforge.clapi.core.network.grpc.parseGrpcEndpoint
import io.github.makeforge.clapi.core.network.oauth2.KtorOAuth2TokenClient
import io.github.makeforge.clapi.core.network.oauth2.OAuth2TokenClient
import io.github.makeforge.clapi.core.network.vault.SecretResolutionService
import io.github.makeforge.clapi.core.scripting.ClapiScriptEngine
import io.github.makeforge.clapi.core.scripting.ScriptContext
import io.github.makeforge.clapi.core.storage.git.ProtoPathResolver
import io.github.makeforge.clapi.ui.shared.network.NetworkClientFactory
import io.github.makeforge.clapi.ui.shared.platform.currentTimeMillis
import io.github.makeforge.clapi.ui.shared.state.AppSettings
import io.github.makeforge.clapi.ui.shared.state.AppState
import io.github.makeforge.clapi.ui.shared.state.HeaderKind
import io.github.makeforge.clapi.ui.shared.state.LogLevel
import io.github.makeforge.clapi.ui.shared.state.ProtoFileItemState
import io.github.makeforge.clapi.ui.shared.state.ProtoImportPathState
import io.github.makeforge.clapi.ui.shared.state.RequestTabState
import io.ktor.util.encodeBase64
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

internal fun sendGrpcRequestInternal(
    scope: CoroutineScope,
    state: AppState,
    tab: RequestTabState,
    chainDepth: Int,
    tokenClient: OAuth2TokenClient = SharedExecutionClients.oauth2TokenClient,
    clientFactory: (AppSettings, NetworkLogger, RetryPolicy) -> ApiClient = { s, l, r ->
        NetworkClientFactory.build(s, l, r)
    },
    grpcClientFactory: (AppSettings) -> DynamicGrpcClient = { s ->
        NetworkClientFactory.buildGrpcClient(s)
    },
    secretResolutionService: SecretResolutionService = SharedExecutionClients.secretResolutionService,
    processEnvProvider: (String) -> String? = ::getEnvironmentVariable,
) {
    if (tab.url.isBlank()) {
        tab.lastError = "URL is empty"
        state.log("URL is empty", LogLevel.WARNING)
        return
    }
    if (tab.protoFilePath.isNullOrBlank()) {
        tab.lastError = "No proto file selected"
        state.log("No proto file selected", LogLevel.WARNING)
        return
    }
    if (tab.grpcMethod.isNullOrBlank()) {
        tab.lastError = "No gRPC method selected"
        state.log("No gRPC method selected", LogLevel.WARNING)
        return
    }

    tab.currentJob?.cancel()

    val job = scope.launch {
        val subReqHolder = LazySubRequestClientHolder(state.settings, clientFactory)
        try {
            val scriptEngine = ClapiScriptEngine(
                sendRequestExecutor = { spec -> executeSubRequest(subReqHolder.getOrCreate(), spec) },
            )
        tab.isLoading = true
        tab.response = null
        tab.lastError = null
        tab.streamChunks.clear()
        tab.liveStreamText = ""
        tab.testResults.clear()
        if (tab !in state.openTabs) {
            state.standaloneTestResultsTab = tab
        }

        var effectiveUrl = tab.url.trim()
        val effectiveMetadata = tab.grpcMetadata
            .filter { it.enabled && it.key.isNotBlank() }
            .map { KeyValueEntry(it.key, it.value, it.enabled, it.secret) }
            .toMutableList()
        var effectiveMessageBody = tab.grpcMessageBody
        val requestScopedScriptVars = mutableMapOf<String, String>()

        val preScriptChain = buildPreScriptChain(state, tab)

        if (preScriptChain.isNotEmpty()) {
            if (tab.scriptInjectedVarKeys.isNotEmpty()) {
                val env = state.selectedEnvironment
                env?.variables?.removeAll { it.key in tab.scriptInjectedVarKeys && it.kind == HeaderKind.USER }
                tab.scriptInjectedVarKeys.clear()
            }

            // Pass 1: Resolve any secret:true environment variables or {{_secret.*}} tokens
            // referenced in the pre-request scripts so ScriptContext.variables has resolved values.
            val preScriptSecrets = resolvePreScriptSecretsForTab(
                state = state,
                tab = tab,
                preScriptChain = preScriptChain,
                secretResolutionService = secretResolutionService,
                processEnvProvider = processEnvProvider,
            ) ?: return@launch

            for ((source, scriptContent) in preScriptChain) {
                val layers = state.activeVariableLayers(tab)
                val flatVars = buildMap<String, String> {
                    layers.asReversed().forEach { putAll(it) }
                    putAll(preScriptSecrets)
                    putAll(requestScopedScriptVars)
                }
                val preCtx = ScriptContext(
                    url = effectiveUrl,
                    method = tab.grpcMethod.orEmpty(),
                    variables = flatVars,
                    globalVariables = state.globalVariables.filter { it.enabled }.associate { it.key to it.value },
                    collectionVariables = state.collectionVariablesFor(tab),
                    requestHeaders = effectiveMetadata.associate { it.key to it.value },
                    requestQueryParams = emptyMap(),
                    requestBody = effectiveMessageBody,
                )

                val preResult = scriptEngine.executePreRequestScript(scriptContent, preCtx, state.settings.scriptPrefix)
                preResult.logs.forEach { state.log(it) }
                if (preResult.error != null) {
                    state.log("⚠ Pre-request script error ($source): ${preResult.error}", LogLevel.ERROR)
                }
                if (preResult.newVariables.isNotEmpty()) {
                    tab.scriptInjectedVarKeys.addAll(preResult.newVariables.keys)
                    state.mergeScriptVariables(preResult.newVariables)
                }
                if (preResult.newRequestVariables.isNotEmpty()) {
                    requestScopedScriptVars.putAll(preResult.newRequestVariables)
                }
                if (preResult.newGlobalVariables.isNotEmpty()) {
                    state.mergeGlobalScriptVariables(preResult.newGlobalVariables)
                }
                if (preResult.newCollectionVariables.isNotEmpty()) {
                    state.mergeCollectionScriptVariables(preResult.newCollectionVariables, tab)
                }
                if (preResult.executionSkipRequest) {
                    state.log("↷ Request skipped by script ($source)", LogLevel.INFO)
                    tab.isLoading = false
                    tab.currentJob = null
                    return@launch
                }
                if (preResult.requestMutations.url != null) {
                    effectiveUrl = preResult.requestMutations.url!!.trim()
                }
                if (preResult.requestMutations.body != null) {
                    effectiveMessageBody = preResult.requestMutations.body ?: effectiveMessageBody
                }
                if (preResult.requestMutations.headers.isNotEmpty()) {
                    preResult.requestMutations.headers.forEach { (key, value) ->
                        val firstIndex = effectiveMetadata.indexOfFirst { it.key.equals(key, ignoreCase = true) }
                        effectiveMetadata.removeAll { it.key.equals(key, ignoreCase = true) }
                        val replacement = KeyValueEntry(key, value)
                        if (firstIndex >= 0) {
                            effectiveMetadata.add(firstIndex, replacement)
                        } else {
                            effectiveMetadata.add(replacement)
                        }
                    }
                }
            }
        }

        val textsToScan = buildList {
            add(effectiveUrl)
            add(effectiveMessageBody)
            effectiveMetadata.forEach {
                add(it.key)
                add(it.value)
            }
            tab.protoFilePath?.let { add(it) }
            tab.grpcMethod?.let { add(it) }
            addAll(collectAuthTextsToScan(state, tab))
            addAll(requestScopedScriptVars.values)
        }

        val resolvedSecrets = resolveExternalSecretsForTab(
            state = state,
            tab = tab,
            textsToScan = textsToScan,
            secretResolutionService = secretResolutionService,
            processEnvProvider = processEnvProvider,
        ) ?: return@launch

        val baseVariableLayers = buildList {
            if (requestScopedScriptVars.isNotEmpty()) add(requestScopedScriptVars.toMap())
            if (resolvedSecrets.isNotEmpty()) add(resolvedSecrets)
            addAll(state.activeVariableLayers(tab))
        }

        val resolvedDynamicVars = resolveDynamicVariablesForTab(
            state = state,
            tab = tab,
            textsToScan = textsToScan,
            variableLayers = baseVariableLayers,
            tokenClient = tokenClient,
        ) ?: return@launch

        val effectiveVariableLayers = assembleEffectiveVariableLayers(
            state = state,
            tab = tab,
            requestScopedScriptVars = requestScopedScriptVars,
            resolvedDynamicVars = resolvedDynamicVars,
            resolvedSecrets = resolvedSecrets,
        )

        val hasValidAuth = ensureValidOAuth2Token(
            state = state,
            tab = tab,
            variableLayers = effectiveVariableLayers,
            tokenClient = tokenClient,
        )
        if (!hasValidAuth) {
            tab.isLoading = false
            tab.currentJob = null
            return@launch
        }

        // Layer 0 priority: requestScopedScriptVars overrides resolvedDynamicVars and resolvedSecrets
        val mergedScopedVars = buildMap {
            putAll(resolvedSecrets)
            putAll(resolvedDynamicVars)
            putAll(requestScopedScriptVars)
        }

        val grpcCallRequest = resolveGrpcCallRequest(
            tab = tab,
            state = state,
            requestScopedVars = mergedScopedVars,
            urlOverride = effectiveUrl,
            metadataOverride = effectiveMetadata,
            bodyOverride = effectiveMessageBody,
        )

        state.logNetworkEvent("→ gRPC ${grpcCallRequest.fullMethodName} ${grpcCallRequest.host}:${grpcCallRequest.port}")

        val grpcClient = grpcClientFactory(state.settings)
        val execStartMs = currentTimeMillis()
        try {
            val grpcResp = grpcClient.executeUnary(grpcCallRequest)
            val bodyText = grpcResp.responseJson ?: buildString {
                append("{\n")
                append("  \"status\": \"${grpcResp.statusDescription}\",\n")
                append("  \"code\": ${grpcResp.statusCode},\n")
                append("  \"message\": \"${(grpcResp.errorMessage ?: "").replace("\"", "\\\"")}\"\n")
                append("}")
            }
            val bodyBytes = bodyText.encodeToByteArray().size.toLong()
            val responseDef = ResponseDefinition(
                requestId = tab.id,
                statusCode = grpcResp.statusCode,
                statusText = grpcResp.statusDescription,
                headers = grpcResp.responseMetadata.map { (k, v) -> KeyValueEntry(k, v) },
                cookies = emptyList(),
                bodyText = bodyText,
                contentType = "application/json",
                executedAtEpochMillis = currentTimeMillis(),
                metrics = ResponseMetrics(
                    statusCode = grpcResp.statusCode,
                    responseTimeMs = grpcResp.durationMs,
                    responseSizeBytes = bodyBytes,
                    serverMs = grpcResp.durationMs,
                ),
            )
            tab.response = responseDef
            if (grpcResp.statusCode == 0) {
                tab.lastError = null
                state.logNetworkEvent(
                    "← 0 OK (${grpcResp.durationMs}ms, ${bodyBytes}B)",
                    LogLevel.SUCCESS,
                )
            } else {
                tab.lastError = "${grpcResp.statusCode} ${grpcResp.statusDescription}: ${grpcResp.errorMessage ?: "gRPC call failed"}"
                state.logNetworkEvent(
                    "✗ ${grpcResp.statusCode} ${grpcResp.statusDescription} — ${grpcResp.errorMessage ?: ""}",
                    LogLevel.ERROR,
                )
            }

            val testScriptChain = buildPostScriptChain(state, tab)
            executePostRequestScriptChain(
                scope = scope,
                state = state,
                tab = tab,
                chainDepth = chainDepth,
                scriptEngine = scriptEngine,
                testScriptChain = testScriptChain,
                effectiveUrl = effectiveUrl,
                effectiveMethodName = grpcCallRequest.fullMethodName,
                statusCode = responseDef.statusCode,
                responseBody = responseDef.bodyText,
                responseHeaders = responseDef.headers.associate { it.key to it.value },
                responseTimeMs = responseDef.metrics.responseTimeMs,
                requestHeaders = grpcCallRequest.metadata.toMap(),
                requestQueryParams = emptyMap(),
                requestBody = grpcCallRequest.jsonPayload,
                requestScopedScriptVars = requestScopedScriptVars,
                resolvedSecrets = resolvedSecrets,
                tokenClient = tokenClient,
                clientFactory = clientFactory,
                grpcClientFactory = grpcClientFactory,
                secretResolutionService = secretResolutionService,
                processEnvProvider = processEnvProvider,
            )

            val (idx, pay) = HistoryCaptureHelper.captureFromTab(
                state = state,
                tab = tab,
                resolvedUrl = "${grpcCallRequest.host}:${grpcCallRequest.port}",
                sentHeaders = grpcCallRequest.metadata.map { (k, v) -> KeyValueEntry(k, v) },
                sentBodyType = io.github.makeforge.clapi.core.model.BodyType.JSON,
                sentBodyText = grpcCallRequest.jsonPayload,
                protocolExtras = buildMap {
                    put("grpcMethod", grpcCallRequest.fullMethodName)
                    tab.protoFilePath?.takeIf { it.isNotBlank() }?.let { put("protoFilePath", it) }
                },
                operationLabel = grpcCallRequest.fullMethodName,
                response = responseDef,
                errorMessage = if (grpcResp.statusCode != 0) grpcResp.errorMessage else null,
                assertions = tab.testResults.toList(),
                resolvedSecrets = resolvedSecrets,
            )
            val grpcOutcome = if (grpcResp.statusCode == 0) {
                io.github.makeforge.clapi.core.model.HistoryOutcome.SUCCESS
            } else {
                io.github.makeforge.clapi.core.model.HistoryOutcome.SERVER_ERROR
            }
            state.recordExecutionHistory(idx.copy(outcome = grpcOutcome), pay)
        } catch (e: Exception) {
            val elapsed = (currentTimeMillis() - execStartMs).coerceAtLeast(0L)
            if (e is kotlinx.coroutines.CancellationException) {
                state.log("Request cancelled", LogLevel.WARNING)
                val (idx, pay) = HistoryCaptureHelper.captureFromTab(
                    state = state,
                    tab = tab,
                    resolvedUrl = "${grpcCallRequest.host}:${grpcCallRequest.port}",
                    operationLabel = grpcCallRequest.fullMethodName,
                    cancelled = true,
                    durationMs = elapsed,
                    resolvedSecrets = resolvedSecrets,
                )
                state.recordExecutionHistoryAsync(idx, pay)
            } else {
                val errMsg = e.message ?: "Unknown error"
                tab.lastError = errMsg
                state.log("✗ $errMsg", LogLevel.ERROR)
                val (idx, pay) = HistoryCaptureHelper.captureFromTab(
                    state = state,
                    tab = tab,
                    resolvedUrl = "${grpcCallRequest.host}:${grpcCallRequest.port}",
                    operationLabel = grpcCallRequest.fullMethodName,
                    errorMessage = errMsg,
                    durationMs = elapsed,
                    resolvedSecrets = resolvedSecrets,
                )
                state.recordExecutionHistoryAsync(idx, pay)
            }
            } finally {
                runCatching { grpcClient.shutdown() }
                tab.isLoading = false
                tab.currentJob = null
            }
        } finally {
            subReqHolder.close()
        }
    }
    tab.currentJob = job
}

/**
 * Resolves `{{variable}}` placeholders across the gRPC URL, metadata entries, and JSON message payload
 * using the active environment/folder/collection/global variable layers.
 */
fun resolveGrpcCallRequest(
    tab: RequestTabState,
    state: AppState,
    requestScopedVars: Map<String, String> = emptyMap(),
    urlOverride: String? = null,
    metadataOverride: List<KeyValueEntry>? = null,
    bodyOverride: String? = null,
): GrpcCallRequest {
    val baseLayers = state.activeVariableLayers(tab)
    val allLayers = if (requestScopedVars.isNotEmpty()) {
        listOf(requestScopedVars) + baseLayers
    } else {
        baseLayers
    }

    val rawUrl = (urlOverride ?: tab.url).trim()
    val resolvedUrl = VariableResolver.resolve(rawUrl, allLayers, removeUnresolved = false)
    val endpoint = parseGrpcEndpoint(resolvedUrl)

    val collectionGitDir = state.getCollectionGitDirectory(tab)
    val rawProtoPath = tab.protoFilePath?.trim().orEmpty()
    val varResolvedProtoPath = VariableResolver.resolve(rawProtoPath, allLayers, removeUnresolved = false)
    val resolvedProtoPath = ProtoPathResolver.resolve(varResolvedProtoPath, collectionGitDir)

    val rawMethod = tab.grpcMethod?.trim().orEmpty()
    val resolvedMethod = VariableResolver.resolve(rawMethod, allLayers, removeUnresolved = false)

    val rawBody = bodyOverride ?: tab.grpcMessageBody
    val resolvedBody = VariableResolver.resolve(rawBody, allLayers, removeUnresolved = false)
    val wireJsonPayload = if (state.settings.allowJson5InJsonBodies && resolvedBody.isNotBlank()) {
        Json5.toWireJson(resolvedBody).getOrDefault(resolvedBody)
    } else {
        resolvedBody
    }

    val rawMetadata: List<KeyValueEntry> = metadataOverride ?: tab.grpcMetadata
        .filter { it.enabled && it.key.isNotBlank() }
        .map { KeyValueEntry(it.key, it.value, it.enabled, it.secret) }

    val resolvedMetadata = rawMetadata
        .filter { it.enabled && it.key.isNotBlank() }
        .map { entry ->
            VariableResolver.resolve(entry.key, allLayers, removeUnresolved = false) to
                VariableResolver.resolve(entry.value, allLayers, removeUnresolved = false)
        }
        .toMutableList()

    val authConfig = buildAuthConfig(tab, state)
    when (authConfig.type) {
        AuthType.NONE, AuthType.INHERIT -> Unit
        AuthType.BASIC -> {
            val username = VariableResolver.resolve(authConfig.params["username"].orEmpty(), allLayers, removeUnresolved = false)
            val password = VariableResolver.resolve(authConfig.params["password"].orEmpty(), allLayers, removeUnresolved = false)
            if ((username.isNotBlank() || password.isNotBlank()) &&
                resolvedMetadata.none { it.first.equals("authorization", ignoreCase = true) }
            ) {
                val encoded = "$username:$password".encodeToByteArray().encodeBase64()
                resolvedMetadata.add("authorization" to "Basic $encoded")
            }
        }
        AuthType.BEARER, AuthType.JWT -> {
            val token = VariableResolver.resolve(authConfig.params["token"].orEmpty(), allLayers, removeUnresolved = false)
            if (token.isNotBlank() && resolvedMetadata.none { it.first.equals("authorization", ignoreCase = true) }) {
                resolvedMetadata.add("authorization" to "Bearer $token")
            }
        }
        AuthType.API_KEY -> {
            val key = VariableResolver.resolve(authConfig.params["key"].orEmpty(), allLayers, removeUnresolved = false)
            val value = VariableResolver.resolve(authConfig.params["value"].orEmpty(), allLayers, removeUnresolved = false)
            if (key.isNotBlank() && resolvedMetadata.none { it.first.equals(key, ignoreCase = true) }) {
                resolvedMetadata.add(key to value)
            }
        }
        AuthType.OAUTH2 -> {
            val accessToken = VariableResolver.resolve(authConfig.params["accessToken"].orEmpty(), allLayers, removeUnresolved = false)
            if (accessToken.isNotBlank() && resolvedMetadata.none { it.first.equals("authorization", ignoreCase = true) }) {
                resolvedMetadata.add("authorization" to "Bearer $accessToken")
            }
        }
    }

    val enabledImportPaths = resolveGrpcIncludePaths(
        protoFolderPath = tab.protoFolderPath?.let { VariableResolver.resolve(it.trim(), allLayers, removeUnresolved = false) },
        collectionImportPaths = state.collectionImportPaths,
        collectionProtoFiles = state.collectionProtoFiles,
        collectionGitDir = collectionGitDir,
    )

    return GrpcCallRequest(
        requestId = tab.id,
        host = endpoint.host,
        port = endpoint.port,
        useTls = endpoint.useTls,
        protoFilePath = resolvedProtoPath,
        fullMethodName = resolvedMethod,
        jsonPayload = wireJsonPayload,
        metadata = resolvedMetadata,
        includePaths = enabledImportPaths,
    )
}

/**
 * Resolves all protobuf include paths for a gRPC request in priority order:
 * 1. Request-level selected proto folder (if configured)
 * 2. Enabled collection-level import paths
 * 3. Collection-level proto files (whose parent directories are included during compilation)
 */
internal fun resolveGrpcIncludePaths(
    protoFolderPath: String?,
    collectionImportPaths: List<ProtoImportPathState>,
    collectionProtoFiles: List<ProtoFileItemState>,
    collectionGitDir: String?,
): List<String> {
    val rawPaths = buildList {
        protoFolderPath?.trim()?.takeIf { it.isNotEmpty() }?.let { add(it) }
        collectionImportPaths.filter { it.enabled }.forEach { item ->
            item.path.trim().takeIf { it.isNotEmpty() }?.let { add(it) }
        }
        collectionProtoFiles.forEach { item ->
            item.path.trim().takeIf { it.isNotEmpty() }?.let { add(it) }
        }
    }
    return ProtoPathResolver.resolveAll(rawPaths, collectionGitDir)
        .filter { it.isNotBlank() }
        .distinct()
}

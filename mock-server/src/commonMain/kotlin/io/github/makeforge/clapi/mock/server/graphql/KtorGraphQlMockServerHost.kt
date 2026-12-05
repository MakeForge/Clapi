package io.github.makeforge.clapi.mock.server.graphql

import io.github.makeforge.clapi.core.model.mockserver.MockHeader
import io.github.makeforge.clapi.core.model.mockserver.MockProtocol
import io.github.makeforge.clapi.core.model.mockserver.MockTrafficEntry
import io.github.makeforge.clapi.mock.server.MockIncomingRequest
import io.github.makeforge.clapi.mock.server.MockResponseRenderer
import io.github.makeforge.clapi.mock.server.MockServerHost
import io.github.makeforge.clapi.mock.server.MockTemplateRenderer
import io.github.makeforge.clapi.mock.server.MockTrafficBuffer
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.connector
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import io.ktor.server.plugins.origin
import io.ktor.server.request.contentType
import io.ktor.server.request.httpMethod
import io.ktor.server.request.path
import io.ktor.server.request.queryString
import io.ktor.server.request.receiveText
import io.ktor.server.response.header
import io.ktor.server.response.respondText
import io.ktor.server.routing.route
import io.ktor.server.routing.routing
import io.netty.channel.ChannelOption
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.util.UUID
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/**
 * Embedded Ktor Netty server hosting a local GraphQL mock server (`POST` JSON/batch/raw & `GET`)
 * with atomic zero-restart hot-reload, automatic SDL introspection, CORS, delays, and traffic logging.
 */
class KtorGraphQlMockServerHost(
    override val mockId: String,
    override val host: String = "127.0.0.1",
    override val requestedPort: Int = 0,
    initialTable: CompiledGraphQlMockTable,
    val trafficBuffer: MockTrafficBuffer = MockTrafficBuffer(),
    private val responseRendererProvider: () -> MockResponseRenderer = { MockTemplateRenderer() },
) : MockServerHost {

    override val protocol: MockProtocol = MockProtocol.GRAPHQL
    private val activeTable = AtomicReference(initialTable)
    private var engine: EmbeddedServer<*, *>? = null
    private val lenientJson = Json { isLenient = true; ignoreUnknownKeys = true }

    @Volatile
    override var actualPort: Int = requestedPort
        private set

    override val isRunning: Boolean
        get() = engine != null

    val currentTable: CompiledGraphQlMockTable
        get() = activeTable.get()

    override val endpointUrl: String
        get() = "http://$host:$actualPort${activeTable.get().endpoint}"

    fun updateTable(newTable: CompiledGraphQlMockTable) {
        activeTable.set(newTable)
    }

    @Synchronized
    override fun start() {
        if (engine != null) return
        val srv = embeddedServer(Netty, configure = {
            connector {
                this.host = this@KtorGraphQlMockServerHost.host
                this.port = this@KtorGraphQlMockServerHost.requestedPort
            }
            configureBootstrap = {
                option(ChannelOption.SO_REUSEADDR, true)
                childOption(ChannelOption.SO_REUSEADDR, true)
            }
        }) {
            routing {
                route("{...}") {
                    handle {
                        handleGraphQlCall(call)
                    }
                }
            }
        }
        try {
            srv.start(wait = false)
            val resolved = runBlocking { srv.engine.resolvedConnectors().firstOrNull()?.port }
            actualPort = resolved ?: requestedPort
            engine = srv
        } catch (t: Throwable) {
            runCatching { srv.stop(0, 0) }
            engine = null
            throw t
        }
    }

    @Synchronized
    override fun stop(gracePeriodMillis: Long, timeoutMillis: Long) {
        val current = engine ?: return
        engine = null
        runCatching { current.stop(gracePeriodMillis, timeoutMillis) }
    }

    private data class IncomingGraphQlOp(
        val query: String,
        val operationName: String?,
        val variables: JsonElement?,
        val rawBody: String,
    )

    private data class EvaluatedOpResult(
        val httpStatus: Int,
        val responseHeaders: List<MockHeader>,
        val envelope: JsonObject,
        val operationType: String,
        val operationLabel: String,
        val isMatched: Boolean,
        val matchedId: String?,
        val matchedPattern: String?,
        val warnings: List<String>,
    )

    private suspend fun handleGraphQlCall(call: ApplicationCall) {
        val startNanos = System.nanoTime()
        val table = activeTable.get()
        val cors = table.document.server.cors
        val rawPath = GraphQlMockRouter.normalizeEndpoint(call.request.path())
        val httpMethod = call.request.httpMethod.value.uppercase()

        // Apply CORS headers
        if (cors.enabled) {
            call.response.header(HttpHeaders.AccessControlAllowOrigin, cors.allowOrigin)
            call.response.header(HttpHeaders.AccessControlAllowMethods, cors.allowMethods)
            call.response.header(HttpHeaders.AccessControlAllowHeaders, cors.allowHeaders)
            cors.exposeHeaders?.takeIf { it.isNotBlank() }?.let {
                call.response.header(HttpHeaders.AccessControlExposeHeaders, it)
            }
            cors.maxAgeSeconds?.let {
                call.response.header(HttpHeaders.AccessControlMaxAge, it.toString())
            }
            if (call.request.httpMethod == HttpMethod.Options) {
                call.respondText("", status = HttpStatusCode.NoContent)
                return
            }
        }

        val reqHeadersList = mutableListOf<MockHeader>()
        val reqHeadersMap = linkedMapOf<String, String>()
        call.request.headers.forEach { name, values ->
            val joined = values.joinToString(", ")
            reqHeadersList.add(MockHeader(name = name, value = joined))
            reqHeadersMap[name] = joined
        }
        val clientAddr = runCatching { call.request.origin.remoteHost }.getOrDefault("127.0.0.1")
        val queryString = call.request.queryString()

        if (rawPath != table.endpoint) {
            val errJson = buildErrorEnvelope("GraphQL endpoint is '${table.endpoint}', received '$rawPath'.").toString()
            call.respondText(errJson, ContentType.Application.Json, HttpStatusCode.NotFound)
            recordTraffic(
                method = httpMethod,
                path = rawPath,
                queryString = queryString,
                operationLabel = rawPath,
                reqHeaders = reqHeadersList,
                reqBody = "",
                isMatched = false,
                matchedId = null,
                matchedPattern = null,
                status = 404,
                resHeaders = listOf(MockHeader("Content-Type", "application/json")),
                resBody = errJson,
                startNanos = startNanos,
                clientAddr = clientAddr,
                warnings = emptyList(),
            )
            return
        }

        // Parse single or batched GraphQL operations from POST / GET
        val (ops, isBatch, parseError, rawIncomingBody) = extractIncomingOperations(call)
        if (parseError != null) {
            val errJson = buildErrorEnvelope(parseError).toString()
            call.respondText(errJson, ContentType.Application.Json, HttpStatusCode.BadRequest)
            recordTraffic(
                method = httpMethod,
                path = rawPath,
                queryString = queryString,
                operationLabel = "parse-error",
                reqHeaders = reqHeadersList,
                reqBody = rawIncomingBody,
                isMatched = false,
                matchedId = null,
                matchedPattern = null,
                status = 400,
                resHeaders = listOf(MockHeader("Content-Type", "application/json")),
                resBody = errJson,
                startNanos = startNanos,
                clientAddr = clientAddr,
                warnings = listOf(parseError),
            )
            return
        }

        val evaluatedResults = ops.map { op ->
            evaluateSingleOperation(
                table = table,
                op = op,
                httpMethod = httpMethod,
                path = rawPath,
                queryString = queryString,
                reqHeadersMap = reqHeadersMap,
                reqHeadersList = reqHeadersList,
                clientAddr = clientAddr,
            )
        }

        val responseStatus = evaluatedResults.firstOrNull()?.httpStatus ?: 200
        val mergedHeaders = linkedMapOf<String, MockHeader>()
        evaluatedResults.forEach { res ->
            res.responseHeaders.forEach { h -> mergedHeaders[h.name.lowercase()] = h }
        }
        mergedHeaders.values.forEach { h ->
            if (!h.name.equals(HttpHeaders.ContentType, ignoreCase = true)) {
                call.response.header(h.name, h.value)
            }
        }
        val responseBody = if (isBatch) {
            JsonArray(evaluatedResults.map { it.envelope }).toString()
        } else {
            evaluatedResults.first().envelope.toString()
        }
        call.respondText(
            text = responseBody,
            contentType = ContentType.Application.Json,
            status = HttpStatusCode.fromValue(responseStatus),
        )

        val finalHeaders = listOf(MockHeader("Content-Type", "application/json")) + mergedHeaders.values
        evaluatedResults.forEach { res ->
            recordTraffic(
                method = res.operationType.uppercase(),
                path = rawPath,
                queryString = queryString,
                operationLabel = res.operationLabel,
                reqHeaders = reqHeadersList,
                reqBody = if (isBatch) rawIncomingBody else ops.first().rawBody,
                isMatched = res.isMatched,
                matchedId = res.matchedId,
                matchedPattern = res.matchedPattern,
                status = res.httpStatus,
                resHeaders = finalHeaders,
                resBody = res.envelope.toString(),
                startNanos = startNanos,
                clientAddr = clientAddr,
                warnings = res.warnings,
            )
        }
    }

    private data class ExtractedOps(
        val ops: List<IncomingGraphQlOp>,
        val isBatch: Boolean,
        val error: String?,
        val rawBody: String,
    )

    private suspend fun extractIncomingOperations(call: ApplicationCall): ExtractedOps {
        if (call.request.httpMethod == HttpMethod.Get) {
            val query = call.request.queryParameters["query"].orEmpty()
            if (query.isBlank()) {
                return ExtractedOps(emptyList(), false, "Missing 'query' parameter in GraphQL GET request.", "")
            }
            val opName = call.request.queryParameters["operationName"]
            val varsRaw = call.request.queryParameters["variables"]
            val vars = if (!varsRaw.isNullOrBlank()) {
                try {
                    lenientJson.parseToJsonElement(varsRaw)
                } catch (e: Exception) {
                    return ExtractedOps(emptyList(), false, "Invalid JSON in 'variables' query parameter: ${e.message}", varsRaw)
                }
            } else null
            val rawSummary = buildJsonObject {
                put("query", query)
                if (!opName.isNullOrBlank()) put("operationName", opName)
                if (vars != null) put("variables", vars)
            }.toString()
            return ExtractedOps(listOf(IncomingGraphQlOp(query, opName, vars, rawSummary)), false, null, rawSummary)
        }

        val rawBody = runCatching { call.receiveText() }.getOrDefault("")
        val contentType = call.request.contentType()
        if (contentType.contentType.equals("application", ignoreCase = true) &&
            contentType.contentSubtype.equals("graphql", ignoreCase = true)
        ) {
            return ExtractedOps(listOf(IncomingGraphQlOp(rawBody, null, null, rawBody)), false, null, rawBody)
        }

        if (rawBody.isBlank()) {
            return ExtractedOps(emptyList(), false, "GraphQL POST body cannot be empty.", rawBody)
        }

        val parsed = try {
            lenientJson.parseToJsonElement(rawBody)
        } catch (e: Exception) {
            return ExtractedOps(emptyList(), false, "Malformed JSON payload in GraphQL request: ${e.message}", rawBody)
        }

        return when (parsed) {
            is JsonObject -> {
                val op = parseSingleObject(parsed, rawBody)
                    ?: return ExtractedOps(emptyList(), false, "GraphQL JSON payload must include a non-empty 'query' string.", rawBody)
                ExtractedOps(listOf(op), false, null, rawBody)
            }
            is JsonArray -> {
                if (parsed.isEmpty()) {
                    return ExtractedOps(emptyList(), true, "GraphQL batch array cannot be empty.", rawBody)
                }
                val list = parsed.mapNotNull { el ->
                    (el as? JsonObject)?.let { parseSingleObject(it, it.toString()) }
                }
                if (list.size != parsed.size) {
                    return ExtractedOps(emptyList(), true, "Every element in a GraphQL batch array must be an object with a 'query' string.", rawBody)
                }
                ExtractedOps(list, true, null, rawBody)
            }
            else -> ExtractedOps(emptyList(), false, "GraphQL JSON body must be an object or array.", rawBody)
        }
    }

    private fun parseSingleObject(obj: JsonObject, raw: String): IncomingGraphQlOp? {
        val query = (obj["query"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() } ?: return null
        val opName = (obj["operationName"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
        val vars = obj["variables"]?.takeUnless { it is JsonNull }
        return IncomingGraphQlOp(query = query, operationName = opName, variables = vars, rawBody = raw)
    }

    private suspend fun evaluateSingleOperation(
        table: CompiledGraphQlMockTable,
        op: IncomingGraphQlOp,
        httpMethod: String,
        path: String,
        queryString: String,
        reqHeadersMap: Map<String, String>,
        reqHeadersList: List<MockHeader>,
        clientAddr: String,
    ): EvaluatedOpResult {
        val parsedTarget = GraphQlDocumentParser.resolveOperation(op.query, op.operationName)
        if (parsedTarget.error != null) {
            return EvaluatedOpResult(
                httpStatus = 400,
                responseHeaders = emptyList(),
                envelope = buildErrorEnvelope(parsedTarget.error),
                operationType = parsedTarget.operationType,
                operationLabel = parsedTarget.operationName.ifBlank { "syntax-error" },
                isMatched = false,
                matchedId = null,
                matchedPattern = null,
                warnings = listOf(parsedTarget.error),
            )
        }

        val matched = GraphQlMockRouter.match(
            table = table,
            operationType = parsedTarget.operationType,
            operationName = parsedTarget.operationName,
            rootFields = parsedTarget.rootFields,
            variables = op.variables,
            headers = reqHeadersMap,
        )

        // Automatic SDL introspection when no explicit operation rule overrode it
        if (matched == null && parsedTarget.isIntrospection && table.sdlSchema != null) {
            val typeArg = parsedTarget.introspectionTypeArg
                ?: (op.variables as? JsonObject)?.get("name")?.jsonPrimitive?.contentOrNull
            val introJson = GraphQlSdlIntrospector.buildIntrospectionResponse(
                schema = table.sdlSchema,
                rootFields = parsedTarget.rootFields,
                requestedTypeName = typeArg,
            )
            return EvaluatedOpResult(
                httpStatus = 200,
                responseHeaders = emptyList(),
                envelope = introJson,
                operationType = parsedTarget.operationType,
                operationLabel = parsedTarget.operationName.ifBlank { "__schema" },
                isMatched = true,
                matchedId = "__introspection",
                matchedPattern = "SDL Introspection",
                warnings = emptyList(),
            )
        }

        if (matched == null) {
            val msg = "Unmatched GraphQL ${parsedTarget.operationType} '${parsedTarget.operationName}'"
            return EvaluatedOpResult(
                httpStatus = 200,
                responseHeaders = emptyList(),
                envelope = buildErrorEnvelope(msg, code = "UNMATCHED_OPERATION"),
                operationType = parsedTarget.operationType,
                operationLabel = parsedTarget.operationName.ifBlank { "(anonymous)" },
                isMatched = false,
                matchedId = null,
                matchedPattern = null,
                warnings = emptyList(),
            )
        }

        val delayMs = matched.operation.delayMs.coerceIn(0L, 300_000L)
        if (delayMs > 0L) delay(delayMs)

        val incoming = MockIncomingRequest(
            method = httpMethod,
            path = path,
            queryString = queryString,
            fullUrl = "$endpointUrl${if (queryString.isNotEmpty()) "?$queryString" else ""}",
            headers = reqHeadersMap,
            rawHeaders = reqHeadersList,
            body = op.rawBody,
            clientAddress = clientAddr,
            graphqlOperationName = parsedTarget.operationName,
            graphqlOperationType = parsedTarget.operationType,
            graphqlQuery = op.query,
            graphqlVariablesJson = op.variables?.toString(),
        )

        val renderer = responseRendererProvider() as? MockTemplateRenderer ?: MockTemplateRenderer()
        val warnings = mutableListOf<String>()
        val routeLabel = matched.operation.name ?: "${matched.normalizedType} ${matched.normalizedName}"
        val respCfg = matched.operation.response

        val renderedHeaders = respCfg.headers.filter { !it.disabled }.map { h ->
            MockHeader(
                name = h.name,
                value = renderer.renderTemplate(table.document, h.value, routeLabel, incoming, warnings),
            )
        }

        val envelope = buildJsonObject {
            val rawData = respCfg.data
            if (rawData != null) {
                val renderedDataStr = renderer.renderTemplate(table.document, rawData, routeLabel, incoming, warnings)
                val dataEl = runCatching { lenientJson.parseToJsonElement(renderedDataStr) }.getOrElse { err ->
                    warnings.add("Failed to parse rendered GraphQL data as JSON: ${err.message}")
                    JsonPrimitive(renderedDataStr)
                }
                put("data", dataEl)
            } else if (respCfg.errors.isEmpty()) {
                put("data", JsonNull)
            }
            if (respCfg.errors.isNotEmpty()) {
                put("errors", buildJsonArray {
                    respCfg.errors.forEach { errItem ->
                        add(buildJsonObject {
                            put("message", renderer.renderTemplate(table.document, errItem.message, routeLabel, incoming, warnings))
                            if (errItem.path.isNotEmpty()) {
                                put("path", buildJsonArray { errItem.path.forEach { add(JsonPrimitive(it)) } })
                            }
                            if (errItem.extensions.isNotEmpty()) {
                                put("extensions", JsonObject(errItem.extensions))
                            }
                        })
                    }
                })
            }
        }

        return EvaluatedOpResult(
            httpStatus = respCfg.status.coerceIn(100, 599),
            responseHeaders = renderedHeaders,
            envelope = envelope,
            operationType = parsedTarget.operationType,
            operationLabel = parsedTarget.operationName,
            isMatched = true,
            matchedId = matched.operation.id,
            matchedPattern = "${matched.normalizedType} ${matched.normalizedName}",
            warnings = warnings.distinct(),
        )
    }

    private fun buildErrorEnvelope(message: String, code: String? = null): JsonObject = buildJsonObject {
        put("data", JsonNull)
        put("errors", buildJsonArray {
            add(buildJsonObject {
                put("message", message)
                if (code != null) {
                    put("extensions", buildJsonObject { put("code", code) })
                }
            })
        })
    }

    private fun recordTraffic(
        method: String,
        path: String,
        queryString: String,
        operationLabel: String,
        reqHeaders: List<MockHeader>,
        reqBody: String,
        isMatched: Boolean,
        matchedId: String?,
        matchedPattern: String?,
        status: Int,
        resHeaders: List<MockHeader>,
        resBody: String,
        startNanos: Long,
        clientAddr: String,
        warnings: List<String>,
    ) {
        val durationMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos).coerceAtLeast(0L)
        trafficBuffer.record(
            MockTrafficEntry(
                id = UUID.randomUUID().toString(),
                mockId = mockId,
                timestampEpochMs = System.currentTimeMillis(),
                protocol = MockProtocol.GRAPHQL,
                clientAddress = clientAddr,
                method = method,
                path = path,
                queryString = queryString,
                operationLabel = operationLabel,
                requestHeaders = reqHeaders,
                requestBodyPreview = reqBody,
                isMatched = isMatched,
                matchedRouteId = matchedId,
                matchedRoutePattern = matchedPattern,
                responseStatus = status,
                responseStatusLabel = status.toString(),
                responseHeaders = resHeaders,
                responseBodyPreview = resBody,
                durationMs = durationMs,
                warnings = warnings,
            )
        )
    }
}

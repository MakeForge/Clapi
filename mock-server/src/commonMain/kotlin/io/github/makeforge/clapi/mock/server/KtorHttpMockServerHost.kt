package io.github.makeforge.clapi.mock.server

import io.github.makeforge.clapi.core.model.mockserver.MockHeader
import io.github.makeforge.clapi.core.model.mockserver.MockProtocol
import io.github.makeforge.clapi.core.model.mockserver.MockServerDocument
import io.github.makeforge.clapi.core.model.mockserver.MockTrafficEntry
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.connector
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import io.ktor.server.plugins.origin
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
import java.util.UUID
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

data class MockIncomingRequest(
    val method: String,
    val path: String,
    val queryString: String = "",
    val fullUrl: String = "",
    val pathParams: Map<String, String> = emptyMap(),
    val queryParams: Map<String, String> = emptyMap(),
    val headers: Map<String, String> = emptyMap(),
    val rawHeaders: List<MockHeader> = emptyList(),
    val body: String = "",
    val clientAddress: String = "127.0.0.1",
    // GraphQL context (populated for protocol == GRAPHQL)
    val graphqlOperationName: String? = null,
    val graphqlOperationType: String? = null,
    val graphqlQuery: String? = null,
    val graphqlVariablesJson: String? = null,
    // gRPC context (populated for protocol == GRPC)
    val grpcService: String? = null,
    val grpcMethod: String? = null,
    val grpcMetadata: Map<String, String> = emptyMap(),
)

data class RenderedMockResponse(
    val status: Int,
    val statusText: String?,
    val mimeType: String,
    val headers: List<MockHeader>,
    val body: String,
    val warnings: List<String> = emptyList(),
)

fun interface MockResponseRenderer {
    suspend fun render(
        document: MockServerDocument,
        routeMatch: HttpRouteMatch,
        incoming: MockIncomingRequest,
    ): RenderedMockResponse
}

object StaticMockResponseRenderer : MockResponseRenderer {
    override suspend fun render(
        document: MockServerDocument,
        routeMatch: HttpRouteMatch,
        incoming: MockIncomingRequest,
    ): RenderedMockResponse {
        val resp = routeMatch.compiled.route.response
        return RenderedMockResponse(
            status = resp.status,
            statusText = resp.statusText,
            mimeType = resp.mimeType,
            headers = resp.headers.filter { !it.disabled },
            body = resp.body,
        )
    }
}

class KtorHttpMockServerHost(
    override val mockId: String,
    override val host: String = "127.0.0.1",
    override val requestedPort: Int = 0,
    initialTable: CompiledHttpMockTable,
    val trafficBuffer: MockTrafficBuffer = MockTrafficBuffer(),
    private val responseRendererProvider: () -> MockResponseRenderer = { StaticMockResponseRenderer },
) : MockServerHost {
    override val protocol: MockProtocol = MockProtocol.HTTP
    private val activeTable = AtomicReference(initialTable)
    private var engine: EmbeddedServer<*, *>? = null

    @Volatile
    override var actualPort: Int = requestedPort
        private set

    override val isRunning: Boolean
        get() = engine != null

    val currentTable: CompiledHttpMockTable
        get() = activeTable.get()

    override val endpointUrl: String
        get() {
            val basePath = activeTable.get().document.server.basePath.trim().trimEnd('/')
            return "http://$host:$actualPort$basePath"
        }

    fun updateTable(newTable: CompiledHttpMockTable) {
        activeTable.set(newTable)
    }

    @Synchronized
    override fun start() {
        if (engine != null) return
        val srv = embeddedServer(Netty, configure = {
            connector {
                this.host = this@KtorHttpMockServerHost.host
                this.port = this@KtorHttpMockServerHost.requestedPort
            }
            connectionGroupSize = 1
            workerGroupSize = 2
            callGroupSize = 4
            configureBootstrap = {
                option(ChannelOption.SO_REUSEADDR, true)
            }
        }) {
            routing {
                route("{...}") {
                    handle {
                        handleIncomingCall(call)
                    }
                }
            }
        }
        try {
            srv.start(wait = false)
            val resolved = runCatching {
                runBlocking { srv.engine.resolvedConnectors().firstOrNull()?.port }
            }.getOrNull()
            actualPort = resolved ?: requestedPort
            engine = srv
        } catch (e: Throwable) {
            runCatching { srv.stop(0, 0, TimeUnit.MILLISECONDS) }
            throw e
        }
    }

    @Synchronized
    override fun stop(gracePeriodMillis: Long, timeoutMillis: Long) {
        val current = engine ?: return
        engine = null
        runCatching {
            current.stop(gracePeriodMillis, timeoutMillis, TimeUnit.MILLISECONDS)
        }
    }

    private suspend fun handleIncomingCall(call: ApplicationCall) {
        val startedNanos = System.nanoTime()
        val arrivedEpochMs = System.currentTimeMillis()
        val table = activeTable.get()

        val method = call.request.httpMethod.value.uppercase()
        val reqPath = call.request.path().ifBlank { "/" }
        val queryString = call.request.queryString()
        val queryParams = linkedMapOf<String, String>()
        call.request.queryParameters.forEach { key, values ->
            queryParams[key] = values.firstOrNull().orEmpty()
        }

        val rawReqHeaders = mutableListOf<MockHeader>()
        val reqHeaderMap = linkedMapOf<String, String>()
        call.request.headers.forEach { name, values ->
            val joined = values.joinToString(", ")
            rawReqHeaders.add(MockHeader(name = name, value = joined))
            reqHeaderMap[name] = joined
        }

        val reqBody = if (method == "GET" || method == "HEAD" || method == "OPTIONS") {
            ""
        } else {
            runCatching { call.receiveText() }.getOrDefault("")
        }
        val clientAddress = runCatching { call.request.origin.remoteHost }.getOrDefault("127.0.0.1")
        val fullUrl = buildString {
            append("http://").append(host).append(':').append(actualPort).append(reqPath)
            if (queryString.isNotBlank()) append('?').append(queryString)
        }

        val match = table.match(
            method = method,
            rawPath = reqPath,
            queryParams = queryParams,
            headers = reqHeaderMap,
            rawBody = reqBody,
        )

        // Automatic CORS preflight handling when no explicit OPTIONS route matches
        if (match == null && method == "OPTIONS" && table.cors.enabled) {
            val corsHeaders = HttpMockRouter.buildCorsHeaders(table.cors, emptyList(), isPreflight = true)
            corsHeaders.forEach { h -> call.response.header(h.name, h.value) }
            val statusCode = HttpStatusCode.NoContent
            call.respondText(text = "", status = statusCode)
            val durationMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedNanos).coerceAtLeast(0L)
            trafficBuffer.record(
                MockTrafficEntry(
                    id = UUID.randomUUID().toString(),
                    mockId = mockId,
                    timestampEpochMs = arrivedEpochMs,
                    clientAddress = clientAddress,
                    method = method,
                    path = reqPath,
                    queryString = queryString,
                    requestHeaders = rawReqHeaders,
                    requestBodyPreview = reqBody,
                    isMatched = true,
                    matchedRouteId = "cors-preflight",
                    matchedRoutePattern = "OPTIONS * (CORS Preflight)",
                    responseStatus = statusCode.value,
                    responseHeaders = corsHeaders,
                    responseBodyPreview = "",
                    durationMs = durationMs,
                )
            )
            return
        }

        if (match == null) {
            val corsHeaders = HttpMockRouter.buildCorsHeaders(table.cors, emptyList(), isPreflight = false)
            corsHeaders.forEach { h -> call.response.header(h.name, h.value) }
            val body404 = HttpMockRouter.buildUnmatchedJsonBody(method, reqPath)
            val resHeaders = corsHeaders + MockHeader(HttpHeaders.ContentType, ContentType.Application.Json.toString())
            call.respondText(
                text = body404,
                contentType = ContentType.Application.Json,
                status = HttpStatusCode.NotFound,
            )
            val durationMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedNanos).coerceAtLeast(0L)
            trafficBuffer.record(
                MockTrafficEntry(
                    id = UUID.randomUUID().toString(),
                    mockId = mockId,
                    timestampEpochMs = arrivedEpochMs,
                    clientAddress = clientAddress,
                    method = method,
                    path = reqPath,
                    queryString = queryString,
                    requestHeaders = rawReqHeaders,
                    requestBodyPreview = reqBody,
                    isMatched = false,
                    matchedRouteId = null,
                    matchedRoutePattern = null,
                    responseStatus = HttpStatusCode.NotFound.value,
                    responseHeaders = resHeaders,
                    responseBodyPreview = body404,
                    durationMs = durationMs,
                )
            )
            return
        }

        val delayMs = match.compiled.route.delayMs.coerceIn(0L, 300_000L)
        if (delayMs > 0L) {
            delay(delayMs)
        }

        val incoming = MockIncomingRequest(
            method = method,
            path = reqPath,
            queryString = queryString,
            fullUrl = fullUrl,
            pathParams = match.pathParams,
            queryParams = queryParams,
            headers = reqHeaderMap,
            rawHeaders = rawReqHeaders,
            body = reqBody,
            clientAddress = clientAddress,
        )

        val rendered = responseRendererProvider().render(table.document, match, incoming)
        val corsHeaders = HttpMockRouter.buildCorsHeaders(table.cors, rendered.headers, isPreflight = false)
        val allResponseHeaders = rendered.headers + corsHeaders

        val explicitContentTypeHeader = allResponseHeaders.firstOrNull {
            it.name.equals(HttpHeaders.ContentType, ignoreCase = true)
        }
        val effectiveContentType = runCatching {
            val rawCt = explicitContentTypeHeader?.value?.takeIf { it.isNotBlank() }
                ?: rendered.mimeType.takeIf { it.isNotBlank() }
                ?: "application/json"
            ContentType.parse(rawCt)
        }.getOrElse { ContentType.Text.Plain }

        for (header in allResponseHeaders) {
            if (!header.name.equals(HttpHeaders.ContentType, ignoreCase = true)) {
                call.response.header(header.name, header.value)
            }
        }

        val defaultStatus = HttpStatusCode.fromValue(rendered.status.coerceIn(100, 599))
        val effectiveStatus = if (!rendered.statusText.isNullOrBlank()) {
            HttpStatusCode(defaultStatus.value, rendered.statusText)
        } else {
            defaultStatus
        }

        val responseBodyToSend = if (method == "HEAD") "" else rendered.body
        call.respondText(
            text = responseBodyToSend,
            contentType = effectiveContentType,
            status = effectiveStatus,
        )

        val loggedHeaders = if (explicitContentTypeHeader != null) {
            allResponseHeaders
        } else {
            allResponseHeaders + MockHeader(HttpHeaders.ContentType, effectiveContentType.toString())
        }
        val durationMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedNanos).coerceAtLeast(0L)
        trafficBuffer.record(
            MockTrafficEntry(
                id = UUID.randomUUID().toString(),
                mockId = mockId,
                timestampEpochMs = arrivedEpochMs,
                clientAddress = clientAddress,
                method = method,
                path = reqPath,
                queryString = queryString,
                requestHeaders = rawReqHeaders,
                requestBodyPreview = reqBody,
                isMatched = true,
                matchedRouteId = match.compiled.effectiveRouteId,
                matchedRoutePattern = match.compiled.displayPattern,
                responseStatus = effectiveStatus.value,
                responseHeaders = loggedHeaders,
                responseBodyPreview = responseBodyToSend,
                durationMs = durationMs,
                warnings = rendered.warnings,
            )
        )
    }
}

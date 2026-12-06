package io.github.makeforge.clapi.mcp.server.transport

import io.github.makeforge.clapi.mcp.server.ClapiMcpServer
import io.github.makeforge.clapi.mcp.server.McpServerLogging
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.connector
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import io.ktor.server.request.header
import io.ktor.server.request.receiveText
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.response.respondText
import io.ktor.server.response.respondTextWriter
import io.ktor.server.routing.Route
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.options
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import io.netty.channel.ChannelOption
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * Embedded Ktor Netty host for Clapi MCP Server bound strictly to `127.0.0.1`.
 *
 * Exposes:
 * - `POST /mcp`, `GET /mcp`, `DELETE /mcp` (Streamable HTTP `2025-06-18` with `Mcp-Session-Id`)
 * - `GET /mcp/sse`, `POST /mcp/messages` (Legacy HTTP+SSE `2024-11-05`)
 */
class KtorMcpServerHost(
    val mcpServer: ClapiMcpServer,
    val host: String = "127.0.0.1",
    val requestedPort: Int = 3333,
) {
    private var engine: EmbeddedServer<*, *>? = null
    private val sseChannels = ConcurrentHashMap<String, Channel<String>>()

    @Volatile
    var actualPort: Int = requestedPort
        private set

    val isRunning: Boolean
        get() = engine != null

    val endpointUrl: String
        get() = "http://$host:$actualPort/mcp"

    val legacySseUrl: String
        get() = "http://$host:$actualPort/mcp/sse"

    @Synchronized
    fun start() {
        if (engine != null) return
        val srv = embeddedServer(Netty, configure = {
            connector {
                this.host = this@KtorMcpServerHost.host
                this.port = this@KtorMcpServerHost.requestedPort
            }
            // Localhost single-user embedded MCP server does not need 2x CPU Netty pools.
            connectionGroupSize = 1
            workerGroupSize = 2
            callGroupSize = 4
            configureBootstrap = {
                option(ChannelOption.SO_REUSEADDR, true)
            }
        }) {
            routing {
                installClapiMcpRoutes(mcpServer, sseChannels)
            }
        }
        try {
            srv.start(wait = false)
            val resolved = runCatching {
                runBlocking { srv.engine.resolvedConnectors().firstOrNull()?.port }
            }.getOrNull()
            actualPort = resolved ?: requestedPort
            engine = srv
            McpServerLogging.info {
                "HTTP transport listening on $endpointUrl (legacy SSE: $legacySseUrl, version: ${mcpServer.serverVersion})"
            }
        } catch (e: Throwable) {
            McpServerLogging.error(e) {
                "Failed to bind HTTP transport on $host:$requestedPort: ${McpServerLogging.sanitizeSummary(e.message)}"
            }
            runCatching { srv.stop(0, 0, TimeUnit.MILLISECONDS) }
            throw e
        }
    }

    @Synchronized
    fun stop(gracePeriodMillis: Long = 100, timeoutMillis: Long = 500) {
        val current = engine ?: return
        engine = null
        // Close all open SSE streams first so Netty shuts down immediately instead of waiting for timeoutMillis.
        val channels = sseChannels.values.toList()
        sseChannels.clear()
        channels.forEach { ch -> runCatching { ch.close() } }
        runCatching {
            current.stop(gracePeriodMillis, timeoutMillis, TimeUnit.MILLISECONDS)
        }
        McpServerLogging.info {
            "HTTP transport stopped on $endpointUrl (closed ${channels.size} SSE stream(s))"
        }
    }
}

fun Route.installClapiMcpRoutes(
    mcpServer: ClapiMcpServer,
    sseChannels: ConcurrentHashMap<String, Channel<String>> = ConcurrentHashMap(),
) {
    val eventIds = AtomicInteger(1)
    val lenientJson = Json { ignoreUnknownKeys = true; isLenient = true }

    fun ApplicationCall.applyMcpCors() {
        response.header("Access-Control-Allow-Origin", "*")
        response.header("Access-Control-Allow-Headers", "*")
        response.header("Access-Control-Allow-Methods", "GET,POST,DELETE,OPTIONS")
        response.header("Access-Control-Expose-Headers", "Mcp-Session-Id, MCP-Protocol-Version")
    }

    fun formatSseFrame(data: String, id: Int, event: String = "message"): String = buildString {
        append("id: ").append(id).append('\n')
        if (event != "message") append("event: ").append(event).append('\n')
        append("data: ").append(data).append("\n\n")
    }

    fun containsInitialize(body: String): Boolean = runCatching {
        when (val elem = lenientJson.parseToJsonElement(body)) {
            is JsonObject -> (elem["method"] as? JsonPrimitive)?.contentOrNull == "initialize"
            is JsonArray -> elem.any { item ->
                (item as? JsonObject)?.get("method")?.let { (it as? JsonPrimitive)?.contentOrNull } == "initialize"
            }
            else -> false
        }
    }.getOrDefault(false)

    fun hasSuccessResult(payload: kotlinx.serialization.json.JsonElement?): Boolean = when (payload) {
        is JsonObject -> payload["result"] != null
        is JsonArray -> payload.any { (it as? JsonObject)?.get("result") != null }
        else -> false
    }

    options("/mcp") {
        call.applyMcpCors()
        call.respond(HttpStatusCode.NoContent)
    }
    options("/mcp/sse") {
        call.applyMcpCors()
        call.respond(HttpStatusCode.NoContent)
    }
    options("/mcp/messages") {
        call.applyMcpCors()
        call.respond(HttpStatusCode.NoContent)
    }

    post("/mcp") {
        call.applyMcpCors()
        val sessionHeader = call.request.header("Mcp-Session-Id")
        if (!sessionHeader.isNullOrBlank() && !mcpServer.sessions.containsKey(sessionHeader)) {
            McpServerLogging.warn {
                "POST /mcp rejected (404): unknown session=${McpServerLogging.shortSessionId(sessionHeader)}"
            }
            call.respond(HttpStatusCode.NotFound, "Unknown MCP session")
            return@post
        }
        val body = call.receiveText()
        val session = mcpServer.getOrCreateSession(sessionHeader)
        val responsePayload = mcpServer.handleJsonRpcPayload(body, session)

        if (containsInitialize(body) && hasSuccessResult(responsePayload)) {
            call.response.header("Mcp-Session-Id", session.id)
        }

        if (responsePayload == null) {
            call.respond(HttpStatusCode.Accepted)
        } else {
            val accept = call.request.header(HttpHeaders.Accept).orEmpty()
            val sseOnly = accept.contains("text/event-stream", ignoreCase = true) &&
                !accept.contains("application/json", ignoreCase = true) &&
                !accept.contains("*/*")
            if (sseOnly) {
                call.response.header(HttpHeaders.CacheControl, "no-cache")
                call.respondText(
                    text = formatSseFrame(responsePayload.toString(), eventIds.getAndIncrement()),
                    contentType = ContentType.parse("text/event-stream"),
                )
            } else {
                call.respondText(responsePayload.toString(), ContentType.Application.Json)
            }
        }
    }

    get("/mcp") {
        call.applyMcpCors()
        val sessionHeader = call.request.header("Mcp-Session-Id")
        if (sessionHeader.isNullOrBlank()) {
            McpServerLogging.warn { "GET /mcp rejected (405): missing Mcp-Session-Id header" }
            call.respond(HttpStatusCode.MethodNotAllowed, "GET SSE requires active Mcp-Session-Id")
            return@get
        }
        val session = mcpServer.sessions[sessionHeader]
        if (session == null) {
            McpServerLogging.warn {
                "GET /mcp rejected (404): unknown session=${McpServerLogging.shortSessionId(sessionHeader)}"
            }
            call.respond(HttpStatusCode.NotFound, "Unknown MCP session")
            return@get
        }
        val sid = McpServerLogging.shortSessionId(session.id)
        val channel = sseChannels.getOrPut(session.id) { Channel(Channel.UNLIMITED) }
        McpServerLogging.info { "[session=$sid] SSE stream connected (GET /mcp)" }
        call.response.header(HttpHeaders.CacheControl, "no-cache")
        call.respondTextWriter(contentType = ContentType.parse("text/event-stream")) {
            // Immediately flush an SSE comment so Ktor Netty commits HTTP 200 + text/event-stream
            // headers right away instead of hanging clients waiting for response headers.
            write(": connected\n\n")
            flush()
            try {
                for (frame in channel) {
                    write(frame)
                    flush()
                }
            } finally {
                sseChannels.remove(session.id, channel)
                McpServerLogging.info { "[session=$sid] SSE stream disconnected (GET /mcp)" }
            }
        }
    }

    delete("/mcp") {
        call.applyMcpCors()
        val sessionHeader = call.request.header("Mcp-Session-Id")
        if (sessionHeader != null) {
            val removed = mcpServer.sessions.remove(sessionHeader) != null
            sseChannels.remove(sessionHeader)?.close()
            McpServerLogging.info {
                "[session=${McpServerLogging.shortSessionId(sessionHeader)}] Session terminated (DELETE /mcp, existed=$removed)"
            }
        }
        call.respond(HttpStatusCode.NoContent)
    }

    // Legacy 2024-11-05 HTTP+SSE transport
    get("/mcp/sse") {
        call.applyMcpCors()
        val session = mcpServer.getOrCreateSession(null)
        val sid = McpServerLogging.shortSessionId(session.id)
        val channel = Channel<String>(Channel.UNLIMITED)
        sseChannels[session.id] = channel
        McpServerLogging.info { "[session=$sid] Legacy SSE session connected (GET /mcp/sse)" }
        call.response.header(HttpHeaders.CacheControl, "no-cache")
        call.respondTextWriter(contentType = ContentType.parse("text/event-stream")) {
            write("event: endpoint\ndata: /mcp/messages?sessionId=${session.id}\n\n")
            flush()
            try {
                for (frame in channel) {
                    write(frame)
                    flush()
                }
            } finally {
                sseChannels.remove(session.id, channel)
                McpServerLogging.info { "[session=$sid] Legacy SSE session disconnected (GET /mcp/sse)" }
            }
        }
    }

    post("/mcp/messages") {
        call.applyMcpCors()
        val sid = call.request.queryParameters["sessionId"]
        val session = mcpServer.getOrCreateSession(sid)
        val channel = sseChannels[session.id]
        val responseObj = mcpServer.handleJsonRpc(call.receiveText(), session)
        if (responseObj != null) {
            channel?.send(formatSseFrame(responseObj.toString(), eventIds.getAndIncrement()))
        }
        call.respond(HttpStatusCode.Accepted)
    }
}

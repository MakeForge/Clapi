package io.github.makeforge.clapi.mcp.server

import io.github.makeforge.clapi.core.model.ClapiVersion
import io.github.makeforge.clapi.core.model.JsonRpcEnvelope
import io.github.makeforge.clapi.core.model.JsonRpcError
import io.github.makeforge.clapi.core.model.JsonRpcErrorCodes
import io.github.makeforge.clapi.core.model.MCP_PROTOCOL_VERSION
import io.github.makeforge.clapi.core.model.MCP_PROTOCOL_VERSION_LEGACY
import io.github.makeforge.clapi.core.model.McpCompleteResult
import io.github.makeforge.clapi.core.model.McpCompletion
import io.github.makeforge.clapi.core.model.McpCompletionsCapability
import io.github.makeforge.clapi.core.model.McpGetPromptResult
import io.github.makeforge.clapi.core.model.McpImplementation
import io.github.makeforge.clapi.core.model.McpInitializeResult
import io.github.makeforge.clapi.core.model.McpListPromptsResult
import io.github.makeforge.clapi.core.model.McpListResourceTemplatesResult
import io.github.makeforge.clapi.core.model.McpListResourcesResult
import io.github.makeforge.clapi.core.model.McpListToolsResult
import io.github.makeforge.clapi.core.model.McpLoggingCapability
import io.github.makeforge.clapi.core.model.McpPrompt
import io.github.makeforge.clapi.core.model.McpPromptsCapability
import io.github.makeforge.clapi.core.model.McpReadResourceResult
import io.github.makeforge.clapi.core.model.McpResourcesCapability
import io.github.makeforge.clapi.core.model.McpServerCapabilities
import io.github.makeforge.clapi.core.model.McpTool
import io.github.makeforge.clapi.core.model.McpToolResult
import io.github.makeforge.clapi.core.model.McpToolsCapability
import io.github.makeforge.clapi.mcp.server.backend.McpWorkspaceBackend
import io.github.makeforge.clapi.mcp.server.prompts.McpPromptRegistry
import io.github.makeforge.clapi.mcp.server.resources.McpResourceRegistry
import io.github.makeforge.clapi.mcp.server.tools.DocsTools
import io.github.makeforge.clapi.mcp.server.tools.EnvironmentTools
import io.github.makeforge.clapi.mcp.server.tools.ExecutionTools
import io.github.makeforge.clapi.mcp.server.tools.HistoryTools
import io.github.makeforge.clapi.mcp.server.tools.MockServerTools
import io.github.makeforge.clapi.mcp.server.tools.RequestTools
import io.github.makeforge.clapi.mcp.server.tools.SyncImportExportTools
import io.github.makeforge.clapi.mcp.server.tools.WorkspaceTools
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

private const val MCP_PROTOCOL_VERSION_2025_03_26 = "2025-03-26"
private val SUPPORTED_MCP_PROTOCOL_VERSIONS = setOf(
    MCP_PROTOCOL_VERSION,
    MCP_PROTOCOL_VERSION_2025_03_26,
    MCP_PROTOCOL_VERSION_LEGACY,
)

class McpServerSession(
    val id: String = UUID.randomUUID().toString(),
    val subscribedResources: MutableSet<String> = ConcurrentHashMap.newKeySet(),
    var logLevel: String = "info",
)

interface McpToolProvider {
    val tools: List<McpTool>
    suspend fun handleToolCall(toolName: String, args: JsonObject, backend: McpWorkspaceBackend): McpToolResult?
}

interface McpPromptProvider {
    val prompts: List<McpPrompt>
    suspend fun getPrompt(name: String, arguments: Map<String, String>, backend: McpWorkspaceBackend): McpGetPromptResult
}

/**
 * Core JSON-RPC 2.0 MCP Protocol Dispatcher for Clapi.
 *
 * Supports MCP protocol versions `2025-06-18` (default) and `2024-11-05` (legacy),
 * routing requests to [McpWorkspaceBackend], [McpResourceRegistry], tool handlers, and prompt providers.
 */
class ClapiMcpServer(
    val backend: McpWorkspaceBackend,
    val serverName: String = "clapi-mcp-server",
    val serverVersion: String = ClapiVersion.APP_VERSION,
    private val extraToolProviders: List<McpToolProvider> = emptyList(),
    private val promptProvider: McpPromptProvider = McpPromptRegistry,
) {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        encodeDefaults = true
        explicitNulls = false
    }

    val sessions = ConcurrentHashMap<String, McpServerSession>()

    fun getOrCreateSession(sessionId: String? = null): McpServerSession {
        if (!sessionId.isNullOrBlank()) {
            sessions[sessionId]?.let { return it }
        }
        val created = McpServerSession(id = sessionId?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString())
        sessions[created.id] = created
        return created
    }

    fun allTools(): List<McpTool> =
        WorkspaceTools.tools +
            RequestTools.tools +
            EnvironmentTools.tools +
            ExecutionTools.tools +
            HistoryTools.tools +
            SyncImportExportTools.tools +
            MockServerTools.tools +
            DocsTools.tools +
            extraToolProviders.flatMap { it.tools }

    /**
     * Handles either a single JSON-RPC object or a JSON-RPC batch array (MCP 2025-03-26).
     * Returns `null` when all messages are notifications requiring no response.
     */
    suspend fun handleJsonRpcPayload(
        rawJson: String,
        session: McpServerSession = getOrCreateSession(),
    ): JsonElement? {
        val parsed = try {
            json.parseToJsonElement(rawJson)
        } catch (e: Exception) {
            McpServerLogging.warn {
                "[session=${McpServerLogging.shortSessionId(session.id)}] JSON-RPC parse error: ${McpServerLogging.sanitizeSummary(e.message)}"
            }
            return encodeError(null, JsonRpcErrorCodes.PARSE_ERROR, "Parse error: ${e.message}")
        }
        return when (parsed) {
            is JsonArray -> {
                if (parsed.isEmpty()) {
                    McpServerLogging.warn {
                        "[session=${McpServerLogging.shortSessionId(session.id)}] Rejected empty JSON-RPC batch"
                    }
                    encodeError(null, JsonRpcErrorCodes.INVALID_REQUEST, "Invalid JSON-RPC batch: empty array")
                } else {
                    val responses = parsed.mapNotNull { item ->
                        handleJsonRpc(item.toString(), session)
                    }
                    if (responses.isEmpty()) null else JsonArray(responses)
                }
            }
            is JsonObject -> handleJsonRpc(rawJson, session)
            else -> {
                McpServerLogging.warn {
                    "[session=${McpServerLogging.shortSessionId(session.id)}] Invalid JSON-RPC payload: expected object or array"
                }
                encodeError(null, JsonRpcErrorCodes.INVALID_REQUEST, "Invalid JSON-RPC payload: expected object or array")
            }
        }
    }

    suspend fun handleJsonRpc(
        rawJson: String,
        session: McpServerSession = getOrCreateSession(),
    ): JsonObject? {
        val sid = McpServerLogging.shortSessionId(session.id)
        val envelope = try {
            json.decodeFromString(JsonRpcEnvelope.serializer(), rawJson)
        } catch (e: Exception) {
            McpServerLogging.warn {
                "[session=$sid] JSON-RPC parse error: ${McpServerLogging.sanitizeSummary(e.message)}"
            }
            return encodeError(null, JsonRpcErrorCodes.PARSE_ERROR, "Parse error: ${e.message}")
        }

        val method = envelope.method
        val id = envelope.id
        if (method == null) {
            return if (id != null && id !is JsonNull) {
                McpServerLogging.warn { "[session=$sid] Invalid JSON-RPC request: missing 'method'" }
                encodeError(id, JsonRpcErrorCodes.INVALID_REQUEST, "Invalid JSON-RPC request: missing 'method'")
            } else {
                null
            }
        }

        // Notifications (no id) produce no response
        if (id == null || id is JsonNull) {
            if (method == "notifications/initialized") {
                McpServerLogging.info { "[session=$sid] Client initialized notification" }
            } else {
                McpServerLogging.debug { "[session=$sid] Notification $method" }
            }
            return null
        }

        val params = envelope.params as? JsonObject
        val startedNanos = System.nanoTime()
        return try {
            when (method) {
                "initialize" -> handleInitialize(id, params, sid)
                "ping" -> {
                    McpServerLogging.debug { "[session=$sid] ping" }
                    encodeResult(id, buildJsonObject {})
                }
                "tools/list" -> handleToolsList(id, sid)
                "tools/call" -> handleToolsCall(id, params, sid, startedNanos)
                "resources/list" -> handleResourcesList(id, sid)
                "resources/templates/list" -> handleResourceTemplatesList(id, sid)
                "resources/read" -> handleResourcesRead(id, params, sid, startedNanos)
                "resources/subscribe" -> {
                    val uri = (params?.get("uri") as? JsonPrimitive)?.contentOrNull.orEmpty()
                    if (uri.isNotBlank()) session.subscribedResources.add(uri)
                    McpServerLogging.info { "[session=$sid] resources/subscribe uri=$uri" }
                    encodeResult(id, buildJsonObject {})
                }
                "resources/unsubscribe" -> {
                    val uri = (params?.get("uri") as? JsonPrimitive)?.contentOrNull.orEmpty()
                    session.subscribedResources.remove(uri)
                    McpServerLogging.info { "[session=$sid] resources/unsubscribe uri=$uri" }
                    encodeResult(id, buildJsonObject {})
                }
                "prompts/list" -> handlePromptsList(id, sid)
                "prompts/get" -> handlePromptsGet(id, params, sid, startedNanos)
                "completion/complete" -> handleComplete(id, params, sid)
                "logging/setLevel" -> {
                    val level = (params?.get("level") as? JsonPrimitive)?.contentOrNull ?: "info"
                    session.logLevel = level
                    McpServerLogging.info { "[session=$sid] logging/setLevel level=$level" }
                    encodeResult(id, buildJsonObject {})
                }
                else -> {
                    McpServerLogging.warn { "[session=$sid] Method not found: $method" }
                    encodeError(id, JsonRpcErrorCodes.METHOD_NOT_FOUND, "Method not found: $method")
                }
            }
        } catch (e: IllegalArgumentException) {
            val elapsedMs = (System.nanoTime() - startedNanos) / 1_000_000L
            McpServerLogging.warn {
                "[session=$sid] $method invalid params (${elapsedMs} ms): ${McpServerLogging.sanitizeSummary(e.message)}"
            }
            encodeError(id, JsonRpcErrorCodes.INVALID_PARAMS, e.message ?: "Invalid parameters")
        } catch (e: Exception) {
            val elapsedMs = (System.nanoTime() - startedNanos) / 1_000_000L
            McpServerLogging.error(e) {
                "[session=$sid] $method internal error (${elapsedMs} ms): ${McpServerLogging.sanitizeSummary(e.message)}"
            }
            encodeError(id, JsonRpcErrorCodes.INTERNAL_ERROR, e.message ?: "Internal server error")
        }
    }

    private fun handleInitialize(id: JsonElement, params: JsonObject?, sid: String): JsonObject {
        val requestedVersion = (params?.get("protocolVersion") as? JsonPrimitive)?.contentOrNull
        val negotiatedVersion = if (requestedVersion in SUPPORTED_MCP_PROTOCOL_VERSIONS) {
            requestedVersion!!
        } else {
            MCP_PROTOCOL_VERSION
        }
        val clientInfo = params?.get("clientInfo") as? JsonObject
        val clientName = (clientInfo?.get("name") as? JsonPrimitive)?.contentOrNull
        val clientVersion = (clientInfo?.get("version") as? JsonPrimitive)?.contentOrNull
        val clientDesc = when {
            !clientName.isNullOrBlank() && !clientVersion.isNullOrBlank() -> "$clientName@$clientVersion"
            !clientName.isNullOrBlank() -> clientName
            else -> "unknown"
        }
        McpServerLogging.info {
            "[session=$sid] initialize client=$clientDesc protocol=$negotiatedVersion server=$serverName@$serverVersion"
        }
        val result = McpInitializeResult(
            protocolVersion = negotiatedVersion,
            capabilities = McpServerCapabilities(
                tools = McpToolsCapability(listChanged = true),
                resources = McpResourcesCapability(subscribe = true, listChanged = true),
                prompts = McpPromptsCapability(listChanged = false),
                logging = McpLoggingCapability(),
                completions = McpCompletionsCapability(),
            ),
            serverInfo = McpImplementation(
                name = serverName,
                version = serverVersion,
                title = "Clapi API Client MCP Server",
            ),
            instructions = "Clapi MCP Server exposing multi-protocol API collections, environments, request execution, response inspection, local mock servers, bundled Clapi reference docs (clapi_docs / clapi://docs), and zero-exfiltration secret sanitization.",
        )
        return encodeResult(id, json.encodeToJsonElement(McpInitializeResult.serializer(), result))
    }

    private fun handleToolsList(id: JsonElement, sid: String): JsonObject {
        val tools = allTools()
        McpServerLogging.info { "[session=$sid] tools/list -> ${tools.size} tools" }
        val result = McpListToolsResult(tools = tools)
        return encodeResult(id, json.encodeToJsonElement(McpListToolsResult.serializer(), result))
    }

    private suspend fun handleToolsCall(
        id: JsonElement,
        params: JsonObject?,
        sid: String,
        startedNanos: Long,
    ): JsonObject {
        val toolName = (params?.get("name") as? JsonPrimitive)?.contentOrNull
            ?: run {
                McpServerLogging.warn { "[session=$sid] tools/call rejected: missing 'name'" }
                return encodeError(id, JsonRpcErrorCodes.INVALID_PARAMS, "Missing required 'name' in tools/call")
            }
        val args = (params["arguments"] as? JsonObject) ?: buildJsonObject {}
        val argSummary = McpServerLogging.summarizeArguments(args)
        val callLabel = if (argSummary.isEmpty()) toolName else "$toolName($argSummary)"

        val toolResult: McpToolResult = try {
            WorkspaceTools.handleToolCall(toolName, args, backend)
                ?: RequestTools.handleToolCall(toolName, args, backend)
                ?: EnvironmentTools.handleToolCall(toolName, args, backend)
                ?: ExecutionTools.handleToolCall(toolName, args, backend)
                ?: HistoryTools.handleToolCall(toolName, args, backend)
                ?: SyncImportExportTools.handleToolCall(toolName, args, backend)
                ?: MockServerTools.handleToolCall(toolName, args, backend)
                ?: DocsTools.handleToolCall(toolName, args, backend)
                ?: extraToolProviders.firstNotNullOfOrNull { it.handleToolCall(toolName, args, backend) }
                ?: run {
                    McpServerLogging.warn { "[session=$sid] tools/call rejected: unknown tool '$toolName'" }
                    return encodeError(id, JsonRpcErrorCodes.INVALID_PARAMS, "Unknown tool: $toolName")
                }
        } catch (e: Exception) {
            val elapsedMs = (System.nanoTime() - startedNanos) / 1_000_000L
            McpServerLogging.error(e) {
                "[session=$sid] tools/call $callLabel failed (${elapsedMs} ms): ${McpServerLogging.sanitizeSummary(e.message)}"
            }
            WorkspaceTools.errorResult(e.message ?: "Tool execution failed")
        }

        val elapsedMs = (System.nanoTime() - startedNanos) / 1_000_000L
        if (toolResult.isError) {
            val errDetail = McpServerLogging.sanitizeSummary(toolResult.content.firstOrNull()?.text)
            McpServerLogging.warn {
                "[session=$sid] tools/call $callLabel -> ERROR (${elapsedMs} ms)${if (errDetail.isNotEmpty()) ": $errDetail" else ""}"
            }
        } else {
            McpServerLogging.info { "[session=$sid] tools/call $callLabel -> OK (${elapsedMs} ms)" }
        }

        return encodeResult(id, json.encodeToJsonElement(McpToolResult.serializer(), toolResult))
    }

    private fun handleResourcesList(id: JsonElement, sid: String): JsonObject {
        val resources = McpResourceRegistry.staticResources
        McpServerLogging.info { "[session=$sid] resources/list -> ${resources.size} resources" }
        val result = McpListResourcesResult(resources = resources)
        return encodeResult(id, json.encodeToJsonElement(McpListResourcesResult.serializer(), result))
    }

    private fun handleResourceTemplatesList(id: JsonElement, sid: String): JsonObject {
        val templates = McpResourceRegistry.resourceTemplates
        McpServerLogging.info { "[session=$sid] resources/templates/list -> ${templates.size} templates" }
        val result = McpListResourceTemplatesResult(resourceTemplates = templates)
        return encodeResult(id, json.encodeToJsonElement(McpListResourceTemplatesResult.serializer(), result))
    }

    private suspend fun handleResourcesRead(
        id: JsonElement,
        params: JsonObject?,
        sid: String,
        startedNanos: Long,
    ): JsonObject {
        val uri = (params?.get("uri") as? JsonPrimitive)?.contentOrNull
            ?: run {
                McpServerLogging.warn { "[session=$sid] resources/read rejected: missing 'uri'" }
                return encodeError(id, JsonRpcErrorCodes.INVALID_PARAMS, "Missing required 'uri' in resources/read")
            }
        val readResult = McpResourceRegistry.readResource(uri, backend)
        val elapsedMs = (System.nanoTime() - startedNanos) / 1_000_000L
        McpServerLogging.info {
            "[session=$sid] resources/read uri=$uri -> ${readResult.contents.size} item(s) (${elapsedMs} ms)"
        }
        return encodeResult(id, json.encodeToJsonElement(McpReadResourceResult.serializer(), readResult))
    }

    private fun handlePromptsList(id: JsonElement, sid: String): JsonObject {
        val prompts = promptProvider.prompts
        McpServerLogging.info { "[session=$sid] prompts/list -> ${prompts.size} prompts" }
        val result = McpListPromptsResult(prompts = prompts)
        return encodeResult(id, json.encodeToJsonElement(McpListPromptsResult.serializer(), result))
    }

    private suspend fun handlePromptsGet(
        id: JsonElement,
        params: JsonObject?,
        sid: String,
        startedNanos: Long,
    ): JsonObject {
        val name = (params?.get("name") as? JsonPrimitive)?.contentOrNull
            ?: run {
                McpServerLogging.warn { "[session=$sid] prompts/get rejected: missing 'name'" }
                return encodeError(id, JsonRpcErrorCodes.INVALID_PARAMS, "Missing required 'name' in prompts/get")
            }
        val argsMap = (params["arguments"] as? JsonObject)?.entries?.mapNotNull { (k, v) ->
            (v as? JsonPrimitive)?.contentOrNull?.let { k to it }
        }?.toMap().orEmpty()
        val promptResult = promptProvider.getPrompt(name, argsMap, backend)
        val elapsedMs = (System.nanoTime() - startedNanos) / 1_000_000L
        val keysLabel = if (argsMap.isEmpty()) "" else " keys=${argsMap.keys.joinToString(",")}"
        McpServerLogging.info {
            "[session=$sid] prompts/get $name$keysLabel -> ${promptResult.messages.size} message(s) (${elapsedMs} ms)"
        }
        return encodeResult(id, json.encodeToJsonElement(McpGetPromptResult.serializer(), promptResult))
    }

    private suspend fun handleComplete(id: JsonElement, params: JsonObject?, sid: String): JsonObject {
        val argObj = params?.get("argument") as? JsonObject
        val prefix = (argObj?.get("value") as? JsonPrimitive)?.contentOrNull.orEmpty()
        val tree = runCatching { backend.listTree() }.getOrDefault(emptyList())
        val paths = io.github.makeforge.clapi.mcp.server.backend.NodeLookupResolver.flatten(tree)
            .map { it.slashPath }
            .filter { it.startsWith(prefix, ignoreCase = true) }
            .take(25)
        McpServerLogging.debug { "[session=$sid] completion/complete -> ${paths.size} suggestion(s)" }
        val result = McpCompleteResult(
            completion = McpCompletion(
                values = paths,
                total = paths.size,
                hasMore = false,
            )
        )
        return encodeResult(id, json.encodeToJsonElement(McpCompleteResult.serializer(), result))
    }

    private fun encodeResult(id: JsonElement, result: JsonElement): JsonObject {
        val env = JsonRpcEnvelope(
            jsonrpc = "2.0",
            id = id,
            result = result,
        )
        return json.encodeToJsonElement(JsonRpcEnvelope.serializer(), env).jsonObject
    }

    private fun encodeError(id: JsonElement?, code: Int, message: String): JsonObject {
        val env = JsonRpcEnvelope(
            jsonrpc = "2.0",
            id = id ?: JsonNull,
            error = JsonRpcError(code = code, message = message),
        )
        return json.encodeToJsonElement(JsonRpcEnvelope.serializer(), env).jsonObject
    }
}

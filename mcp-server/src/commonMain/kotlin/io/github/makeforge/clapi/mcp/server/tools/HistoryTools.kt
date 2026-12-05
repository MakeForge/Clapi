// Modified by MakeForge (2026)
package io.github.makeforge.clapi.mcp.server.tools

import io.github.makeforge.clapi.core.model.McpTool
import io.github.makeforge.clapi.core.model.McpToolResult
import io.github.makeforge.clapi.mcp.server.backend.DEFAULT_MAX_BODY_LENGTH
import io.github.makeforge.clapi.mcp.server.backend.HistoryInspectResultDto
import io.github.makeforge.clapi.mcp.server.backend.HistoryListResultDto
import io.github.makeforge.clapi.mcp.server.backend.InspectHistoryInput
import io.github.makeforge.clapi.mcp.server.backend.ListHistoryInput
import io.github.makeforge.clapi.mcp.server.backend.McpWorkspaceBackend
import io.github.makeforge.clapi.mcp.server.tools.WorkspaceTools.okResult
import io.github.makeforge.clapi.mcp.server.tools.WorkspaceTools.optString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

object HistoryTools {

    private val json = Json {
        prettyPrint = true
        encodeDefaults = true
        ignoreUnknownKeys = true
        explicitNulls = false
    }

    val tools: List<McpTool> = listOf(
        McpTool(
            name = "clapi_list_history",
            title = "List Request Execution History",
            description = "Returns a newest-first, paginated list of sanitized request execution history summaries (covering UI, test suite, and MCP runs) with optional filtering by collection, request, protocol, HTTP method, status category/code, source, text query, and time range.",
            inputSchema = buildJsonObject {
                put("type", "object")
                put("properties", buildJsonObject {
                    put("collection", buildJsonObject {
                        put("type", "string")
                        put("description", "Optional collection UUID or display name filter.")
                    })
                    put("requestId", buildJsonObject {
                        put("type", "string")
                        put("description", "Optional originating request UUID or slash path (e.g., 'Collection/Folder/RequestName').")
                    })
                    put("kind", buildJsonObject {
                        put("type", "string")
                        put("enum", buildJsonArray {
                            listOf("http", "graphql", "grpc", "rabbitmq", "websocket", "mcp").forEach { add(JsonPrimitive(it)) }
                        })
                        put("description", "Optional request protocol filter.")
                    })
                    put("method", buildJsonObject {
                        put("type", "string")
                        put("description", "Optional HTTP method filter (e.g., 'GET', 'POST').")
                    })
                    put("statusCategory", buildJsonObject {
                        put("type", "string")
                        put("enum", buildJsonArray {
                            listOf(
                                "success", "redirect", "client_error", "server_error",
                                "network_error", "cancelled", "2xx", "3xx", "4xx", "5xx", "error",
                            ).forEach { add(JsonPrimitive(it)) }
                        })
                        put("description", "Optional outcome category filter ('error' matches 4xx, 5xx, and network_error).")
                    })
                    put("statusCode", buildJsonObject {
                        put("type", "integer")
                        put("description", "Optional exact numeric status code filter (e.g., 200, 404, 500).")
                    })
                    put("source", buildJsonObject {
                        put("type", "string")
                        put("enum", buildJsonArray {
                            listOf("ui", "test_suite", "mcp").forEach { add(JsonPrimitive(it)) }
                        })
                        put("description", "Optional execution trigger source filter.")
                    })
                    put("query", buildJsonObject {
                        put("type", "string")
                        put("description", "Optional case-insensitive substring match against request name, sanitized URL, slashPath, or operation label.")
                    })
                    put("sinceEpochMs", buildJsonObject {
                        put("type", "integer")
                        put("description", "Optional inclusive lower bound execution timestamp in epoch milliseconds.")
                    })
                    put("untilEpochMs", buildJsonObject {
                        put("type", "integer")
                        put("description", "Optional inclusive upper bound execution timestamp in epoch milliseconds.")
                    })
                    put("limit", buildJsonObject {
                        put("type", "integer")
                        put("description", "Maximum number of entries to return (default 25, clamped to 1..100).")
                    })
                    put("offset", buildJsonObject {
                        put("type", "integer")
                        put("description", "Zero-based pagination offset into matching entries (default 0).")
                    })
                })
            },
        ),
        McpTool(
            name = "clapi_inspect_history",
            title = "Inspect Execution History Snapshot",
            description = "Retrieves the full sanitized request and response snapshot for a specific historical executionId, supporting optional JSONPath extraction and UTF-8 byteOffset/maxBodyLength pagination with strict zero-exfiltration secret redaction.",
            inputSchema = buildJsonObject {
                put("type", "object")
                put("required", buildJsonArray { add(JsonPrimitive("executionId")) })
                put("properties", buildJsonObject {
                    put("executionId", buildJsonObject {
                        put("type", "string")
                        put("description", "Unique execution UUID returned by clapi_list_history or clapi_execute_request.")
                    })
                    put("jsonPath", buildJsonObject {
                        put("type", "string")
                        put("description", "Optional JSONPath expression applied to the captured JSON response body (e.g., '$.items[0].id').")
                    })
                    put("byteOffset", buildJsonObject {
                        put("type", "integer")
                        put("description", "UTF-8 byte offset into the response body or JSONPath result (default 0).")
                    })
                    put("maxBodyLength", buildJsonObject {
                        put("type", "integer")
                        put("description", "Maximum UTF-8 bytes returned for requestBodyPreview and responseBodyPreview (default 4096, clamped to 256..65536).")
                    })
                })
            },
        ),
    )

    suspend fun handleToolCall(
        toolName: String,
        args: JsonObject,
        backend: McpWorkspaceBackend,
    ): McpToolResult? {
        return when (toolName) {
            "clapi_list_history" -> {
                val input = ListHistoryInput(
                    collection = args.optString("collection"),
                    requestId = args.optString("requestId"),
                    kind = args.optString("kind"),
                    method = args.optString("method"),
                    statusCategory = args.optString("statusCategory"),
                    statusCode = (args["statusCode"] as? JsonPrimitive)?.intOrNull,
                    source = args.optString("source"),
                    query = args.optString("query"),
                    sinceEpochMs = (args["sinceEpochMs"] as? JsonPrimitive)?.longOrNull,
                    untilEpochMs = (args["untilEpochMs"] as? JsonPrimitive)?.longOrNull,
                    limit = ((args["limit"] as? JsonPrimitive)?.intOrNull ?: 25).coerceIn(1, 100),
                    offset = ((args["offset"] as? JsonPrimitive)?.intOrNull ?: 0).coerceAtLeast(0),
                )
                val result = backend.listHistory(input)
                okResult(json.encodeToJsonElement(HistoryListResultDto.serializer(), result))
            }
            "clapi_inspect_history" -> {
                val executionId = args.optString("executionId")
                    ?: throw IllegalArgumentException("Missing required argument 'executionId'.")
                val input = InspectHistoryInput(
                    executionId = executionId,
                    jsonPath = args.optString("jsonPath"),
                    byteOffset = ((args["byteOffset"] as? JsonPrimitive)?.intOrNull ?: 0).coerceAtLeast(0),
                    maxBodyLength = (args["maxBodyLength"] as? JsonPrimitive)?.intOrNull ?: DEFAULT_MAX_BODY_LENGTH,
                )
                val result = backend.inspectHistory(input)
                okResult(json.encodeToJsonElement(HistoryInspectResultDto.serializer(), result))
            }
            else -> null
        }
    }
}

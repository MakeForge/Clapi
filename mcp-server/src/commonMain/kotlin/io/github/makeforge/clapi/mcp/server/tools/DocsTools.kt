// Modified by MakeForge (2026)
package io.github.makeforge.clapi.mcp.server.tools

import io.github.makeforge.clapi.core.model.McpTool
import io.github.makeforge.clapi.core.model.McpToolResult
import io.github.makeforge.clapi.mcp.server.backend.McpWorkspaceBackend
import io.github.makeforge.clapi.mcp.server.docs.McpDocReadResultDto
import io.github.makeforge.clapi.mcp.server.docs.McpDocsListResultDto
import io.github.makeforge.clapi.mcp.server.docs.McpDocsRepository
import io.github.makeforge.clapi.mcp.server.docs.McpDocsSearchResultDto
import io.github.makeforge.clapi.mcp.server.tools.WorkspaceTools.okResult
import io.github.makeforge.clapi.mcp.server.tools.WorkspaceTools.optString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put

object DocsTools {

    private val json = Json {
        prettyPrint = true
        encodeDefaults = true
        ignoreUnknownKeys = true
        explicitNulls = false
    }

    val tools: List<McpTool> = listOf(
        McpTool(
            name = "clapi_docs",
            title = "Search & Read Clapi Documentation",
            description = "Browse, search, or read bundled Clapi reference documentation (exact clapi.* scripting/assertion API, built-in & user V8 dynamic/Faker variables, clapiMock v1.0.0 YAML & req.* templates, environment inheritance, secret managers, Git sync, and HTTP/GraphQL/gRPC/RabbitMQ/WebSocket protocol details). Use action='search' to find relevant pages, action='list' to browse all slugs, or action='read' (with optional 'section' heading) to fetch markdown.",
            inputSchema = buildJsonObject {
                put("type", "object")
                put("required", buildJsonArray { add(JsonPrimitive("action")) })
                put("properties", buildJsonObject {
                    put("action", buildJsonObject {
                        put("type", "string")
                        put("enum", buildJsonArray {
                            add(JsonPrimitive("list"))
                            add(JsonPrimitive("search"))
                            add(JsonPrimitive("read"))
                        })
                        put("description", "Operation to perform: 'list' (catalog of slugs/titles/descriptions), 'search' (ranked keyword search with snippets), or 'read' (full or section-scoped markdown).")
                    })
                    put("query", buildJsonObject {
                        put("type", "string")
                        put("description", "Search query (required when action='search'), e.g. 'clapi.expect', '\$randomEmail', 'gRPC reflection', or 'dynamic responses'.")
                    })
                    put("slug", buildJsonObject {
                        put("type", "string")
                        put("description", "Documentation page slug (required when action='read'), e.g. 'automation/api-reference' or 'organization/environments/dynamic-variables'.")
                    })
                    put("section", buildJsonObject {
                        put("type", "string")
                        put("description", "Optional heading title (or substring) when action='read' to extract only that markdown section instead of the entire page.")
                    })
                    put("category", buildJsonObject {
                        put("type", "string")
                        put("description", "Optional category or path prefix filter for action='list' or 'search', e.g. 'automation/scripting', 'automation/mock-servers', 'organization/environments', or 'protocols/grpc'.")
                    })
                    put("limit", buildJsonObject {
                        put("type", "integer")
                        put("description", "Maximum search results to return when action='search' (default 8, clamped to 1..20).")
                    })
                })
            },
        ),
    )

    fun handleToolCall(
        toolName: String,
        args: JsonObject,
        @Suppress("UNUSED_PARAMETER") backend: McpWorkspaceBackend,
        repository: McpDocsRepository = McpDocsRepository.default,
    ): McpToolResult? {
        if (toolName != "clapi_docs") return null
        val action = args.optString("action")?.lowercase()
            ?: throw IllegalArgumentException("Missing required argument 'action' ('list', 'search', or 'read').")

        return when (action) {
            "list" -> {
                val result = repository.listDocs(category = args.optString("category"))
                okResult(json.encodeToJsonElement(McpDocsListResultDto.serializer(), result))
            }
            "search" -> {
                val query = args.optString("query")
                    ?: throw IllegalArgumentException("Missing required argument 'query' for action='search'.")
                val limit = (args["limit"] as? JsonPrimitive)?.intOrNull ?: 8
                val result = repository.searchDocs(
                    query = query,
                    category = args.optString("category"),
                    limit = limit,
                )
                okResult(json.encodeToJsonElement(McpDocsSearchResultDto.serializer(), result))
            }
            "read" -> {
                val slug = args.optString("slug")
                    ?: throw IllegalArgumentException("Missing required argument 'slug' for action='read'.")
                val result = repository.readDoc(
                    slug = slug,
                    section = args.optString("section"),
                )
                okResult(json.encodeToJsonElement(McpDocReadResultDto.serializer(), result))
            }
            else -> throw IllegalArgumentException(
                "Invalid action '$action' for clapi_docs. Expected 'list', 'search', or 'read'."
            )
        }
    }
}

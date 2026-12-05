package io.github.makeforge.clapi.mcp.server.resources

import io.github.makeforge.clapi.core.model.McpReadResourceResult
import io.github.makeforge.clapi.core.model.McpResource
import io.github.makeforge.clapi.core.model.McpResourceContents
import io.github.makeforge.clapi.core.model.McpResourceTemplate
import io.github.makeforge.clapi.mcp.server.backend.EnvironmentsOverviewDto
import io.github.makeforge.clapi.mcp.server.backend.ExecutionResultDto
import io.github.makeforge.clapi.mcp.server.backend.GetMockTrafficInput
import io.github.makeforge.clapi.mcp.server.backend.HistoryInspectResultDto
import io.github.makeforge.clapi.mcp.server.backend.HistoryListResultDto
import io.github.makeforge.clapi.mcp.server.backend.InspectHistoryInput
import io.github.makeforge.clapi.mcp.server.backend.ListHistoryInput
import io.github.makeforge.clapi.mcp.server.backend.McpWorkspaceBackend
import io.github.makeforge.clapi.mcp.server.backend.MockSchemaResourceDto
import io.github.makeforge.clapi.mcp.server.backend.MockServerDetailDto
import io.github.makeforge.clapi.mcp.server.backend.MockServerSummaryDto
import io.github.makeforge.clapi.mcp.server.backend.MockTrafficListDto
import io.github.makeforge.clapi.mcp.server.backend.NodeNotFoundException
import io.github.makeforge.clapi.mcp.server.backend.SanitizedCollectionDto
import io.github.makeforge.clapi.mcp.server.backend.SanitizedConsoleEntryDto
import io.github.makeforge.clapi.mcp.server.backend.SanitizedEnvironmentDto
import io.github.makeforge.clapi.mcp.server.backend.SanitizedRequestDto
import io.github.makeforge.clapi.mcp.server.backend.WorkspaceTreeNodeDto
import io.github.makeforge.clapi.mcp.server.docs.McpDocsListResultDto
import io.github.makeforge.clapi.mcp.server.docs.McpDocsRepository
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.net.URLDecoder
import java.nio.charset.StandardCharsets

object McpResourceRegistry {

    private val json = Json {
        prettyPrint = true
        encodeDefaults = true
        ignoreUnknownKeys = true
        explicitNulls = false
    }

    val staticResources: List<McpResource> = listOf(
        McpResource(
            uri = "clapi://tree",
            name = "Workspace Tree",
            title = "Clapi Workspace Tree",
            description = "Hierarchical summary of all collections, folders, and requests (UUIDs, names, types, HTTP methods, and slash paths).",
            mimeType = "application/json",
        ),
        McpResource(
            uri = "clapi://environments",
            name = "Environments Overview",
            title = "Clapi Environments & Global Variables",
            description = "Active environment selection, sanitized global variables, and list of environments with inheritance metadata.",
            mimeType = "application/json",
        ),
        McpResource(
            uri = "clapi://logs/console",
            name = "Script & Execution Console Logs",
            title = "Clapi Console Logs",
            description = "Recent sanitized pre-request and post-request script console logs and execution diagnostics.",
            mimeType = "application/json",
        ),
        McpResource(
            uri = "clapi://history",
            name = "Recent Execution History",
            title = "Clapi Execution History",
            description = "Newest-first summary list of the 25 most recent sanitized request executions across UI, test suite, and MCP runs.",
            mimeType = "application/json",
        ),
        McpResource(
            uri = "clapi://mocks",
            name = "HTTP Mock Servers",
            title = "Clapi HTTP Mock Servers",
            description = "Summary list of all local HTTP mock servers with runtime status, bound host/port, endpoint URL, route counts, and storage type.",
            mimeType = "application/json",
        ),
        McpResource(
            uri = "clapi://mocks/schema",
            name = "Mock Server YAML Schema",
            title = "Clapi Mock Server v1.0.0 Schema & Examples",
            description = "Authoritative Draft-07 JSON Schema, dynamic template/Faker syntax reference, and minimal copyable HTTP mock server YAML example.",
            mimeType = "application/json",
        ),
        McpResource(
            uri = "clapi://docs",
            name = "Documentation Index",
            title = "Clapi Documentation Catalog",
            description = "Compact JSON catalog of bundled Clapi reference documentation pages (slug, title, description, category, headings, and charCount).",
            mimeType = "application/json",
        ),
    )

    val resourceTemplates: List<McpResourceTemplate> = listOf(
        McpResourceTemplate(
            uriTemplate = "clapi://collections/{collectionId}",
            name = "Collection Details",
            title = "Clapi Collection Details",
            description = "Sanitized collection structure, default auth, headers, variables, scripts, and protobuf configuration by collection UUID or name.",
            mimeType = "application/json",
        ),
        McpResourceTemplate(
            uriTemplate = "clapi://requests/{requestId}",
            name = "Request Details",
            title = "Clapi Request Definition",
            description = "Complete sanitized request definition (HTTP, gRPC, GraphQL, or WebSocket) by request UUID or slash path.",
            mimeType = "application/json",
        ),
        McpResourceTemplate(
            uriTemplate = "clapi://environments/{envName}",
            name = "Environment Projection",
            title = "Clapi Environment Effective Variables",
            description = "Effective resolved non-secret variables (with inheritance and override metadata) and external secret declarations for an environment.",
            mimeType = "application/json",
        ),
        McpResourceTemplate(
            uriTemplate = "clapi://responses/{requestId}/latest",
            name = "Latest Execution Snapshot",
            title = "Latest Request Execution Response",
            description = "Latest cached execution response snapshot for a request (sanitized headers, truncated body preview, timing metrics, and test assertion results).",
            mimeType = "application/json",
        ),
        McpResourceTemplate(
            uriTemplate = "clapi://history/{executionId}",
            name = "Execution History Snapshot",
            title = "Clapi Historical Execution Snapshot",
            description = "Full sanitized request and budgeted response snapshot for a specific historical executionId.",
            mimeType = "application/json",
        ),
        McpResourceTemplate(
            uriTemplate = "clapi://mocks/{mockId}",
            name = "Mock Server Definition",
            title = "Clapi Mock Server YAML & Status",
            description = "Full YAML definition, runtime status, and validation diagnostics for a mock server by UUID or name.",
            mimeType = "application/json",
        ),
        McpResourceTemplate(
            uriTemplate = "clapi://mocks/{mockId}/traffic",
            name = "Mock Server Traffic Log",
            title = "Clapi Mock Server Incoming Traffic",
            description = "50 most recent sanitized incoming HTTP requests and responses captured by a mock server.",
            mimeType = "application/json",
        ),
        McpResourceTemplate(
            uriTemplate = "clapi://docs/{slug}",
            name = "Documentation Page",
            title = "Clapi Documentation Page (Markdown)",
            description = "Cleaned Markdown content of a bundled Clapi documentation page by slug (e.g., 'automation/api-reference' or 'organization/environments/dynamic-variables').",
            mimeType = "text/markdown",
        ),
    )

    suspend fun readResource(
        uri: String,
        backend: McpWorkspaceBackend,
        docsRepository: McpDocsRepository = McpDocsRepository.default,
    ): McpReadResourceResult {
        val trimmed = uri.trim()
        val (mimeType, payloadText) = when {
            trimmed == "clapi://tree" -> {
                val tree = backend.listTree()
                "application/json" to json.encodeToString(ListSerializer(WorkspaceTreeNodeDto.serializer()), tree)
            }
            trimmed == "clapi://environments" -> {
                val envs = backend.listEnvironments(includeVariables = true)
                "application/json" to json.encodeToString(EnvironmentsOverviewDto.serializer(), envs)
            }
            trimmed == "clapi://logs/console" -> {
                val logs = backend.getConsoleLogs(limit = 100)
                "application/json" to json.encodeToString(ListSerializer(SanitizedConsoleEntryDto.serializer()), logs)
            }
            trimmed == "clapi://history" -> {
                val page = backend.listHistory(ListHistoryInput(limit = 25, offset = 0))
                "application/json" to json.encodeToString(HistoryListResultDto.serializer(), page)
            }
            trimmed.startsWith("clapi://history/") -> {
                val execId = decodeUriParam(trimmed.removePrefix("clapi://history/"))
                val detail = backend.inspectHistory(InspectHistoryInput(executionId = execId))
                "application/json" to json.encodeToString(HistoryInspectResultDto.serializer(), detail)
            }
            trimmed.startsWith("clapi://collections/") -> {
                val rawId = decodeUriParam(trimmed.removePrefix("clapi://collections/"))
                val col = backend.getCollection(rawId)
                "application/json" to json.encodeToString(SanitizedCollectionDto.serializer(), col)
            }
            trimmed.startsWith("clapi://requests/") -> {
                val rawId = decodeUriParam(trimmed.removePrefix("clapi://requests/"))
                val req = backend.getRequest(rawId)
                "application/json" to json.encodeToString(SanitizedRequestDto.serializer(), req)
            }
            trimmed.startsWith("clapi://environments/") -> {
                val envName = decodeUriParam(trimmed.removePrefix("clapi://environments/"))
                val env = backend.getEnvironmentDetails(envName)
                "application/json" to json.encodeToString(SanitizedEnvironmentDto.serializer(), env)
            }
            trimmed.startsWith("clapi://responses/") && trimmed.endsWith("/latest") -> {
                val rawId = decodeUriParam(
                    trimmed.removePrefix("clapi://responses/").removeSuffix("/latest")
                )
                val latest = backend.getLatestResponse(rawId)
                    ?: throw NodeNotFoundException(rawId, "cached response snapshot")
                "application/json" to json.encodeToString(ExecutionResultDto.serializer(), latest)
            }
            trimmed == "clapi://mocks" -> {
                val mocks = backend.listMockServers()
                "application/json" to json.encodeToString(ListSerializer(MockServerSummaryDto.serializer()), mocks)
            }
            trimmed == "clapi://mocks/schema" -> {
                val schemaBundle = backend.getMockSchema()
                "application/json" to json.encodeToString(MockSchemaResourceDto.serializer(), schemaBundle)
            }
            trimmed.startsWith("clapi://mocks/") && trimmed.endsWith("/traffic") -> {
                val rawId = decodeUriParam(
                    trimmed.removePrefix("clapi://mocks/").removeSuffix("/traffic")
                )
                val traffic = backend.getMockTraffic(GetMockTrafficInput(mockId = rawId, limit = 50))
                "application/json" to json.encodeToString(MockTrafficListDto.serializer(), traffic)
            }
            trimmed.startsWith("clapi://mocks/") -> {
                val rawId = decodeUriParam(trimmed.removePrefix("clapi://mocks/"))
                val detail = backend.getMockServer(rawId)
                "application/json" to json.encodeToString(MockServerDetailDto.serializer(), detail)
            }
            trimmed == "clapi://docs" -> {
                val list = docsRepository.listDocs()
                "application/json" to json.encodeToString(McpDocsListResultDto.serializer(), list)
            }
            trimmed.startsWith("clapi://docs/") -> {
                val slug = decodeUriParam(trimmed.removePrefix("clapi://docs/"))
                "text/markdown" to docsRepository.readDocMarkdown(slug)
            }
            else -> throw IllegalArgumentException("Unknown MCP resource URI: '$uri'")
        }

        return McpReadResourceResult(
            contents = listOf(
                McpResourceContents(
                    uri = trimmed,
                    mimeType = mimeType,
                    text = payloadText,
                )
            )
        )
    }

    private fun decodeUriParam(raw: String): String =
        runCatching {
            URLDecoder.decode(raw, StandardCharsets.UTF_8.name())
        }.getOrDefault(raw)
}

package io.github.makeforge.clapi.mcp.server.prompts

import io.github.makeforge.clapi.core.model.McpContent
import io.github.makeforge.clapi.core.model.McpGetPromptResult
import io.github.makeforge.clapi.core.model.McpPrompt
import io.github.makeforge.clapi.core.model.McpPromptArgument
import io.github.makeforge.clapi.core.model.McpPromptMessage
import io.github.makeforge.clapi.mcp.server.McpPromptProvider
import io.github.makeforge.clapi.mcp.server.backend.ExecutionResultDto
import io.github.makeforge.clapi.mcp.server.backend.GetMockTrafficInput
import io.github.makeforge.clapi.mcp.server.backend.McpWorkspaceBackend
import io.github.makeforge.clapi.mcp.server.backend.MockTrafficListDto
import io.github.makeforge.clapi.mcp.server.backend.SanitizedCollectionDto
import io.github.makeforge.clapi.mcp.server.backend.SanitizedRequestDto
import kotlinx.serialization.json.Json

object McpPromptRegistry : McpPromptProvider {

    private val json = Json {
        prettyPrint = true
        encodeDefaults = true
        ignoreUnknownKeys = true
        explicitNulls = false
    }

    override val prompts: List<McpPrompt> = listOf(
        McpPrompt(
            name = "debug_api_failure",
            title = "Debug API Failure",
            description = "Analyzes a request's sanitized configuration, latest response status/headers/body preview, failed test assertions, and script console logs to recommend fixes.",
            arguments = listOf(
                McpPromptArgument(
                    name = "requestId",
                    description = "Request UUID or slash path (e.g., 'Collection/Folder/RequestName').",
                    required = true,
                )
            ),
        ),
        McpPrompt(
            name = "generate_api_tests",
            title = "Generate Post-Request API Tests",
            description = "Inspects a request and its latest execution response to generate post-request JavaScript assertions using clapi.test and clapi.expect.",
            arguments = listOf(
                McpPromptArgument(
                    name = "requestId",
                    description = "Request UUID or slash path.",
                    required = true,
                )
            ),
        ),
        McpPrompt(
            name = "curl_to_clapi_request",
            title = "Convert cURL to Clapi Request",
            description = "Converts a raw cURL command into a structured Clapi request inside a target collection and optional folder, extracting sensitive headers/tokens into secret variables.",
            arguments = listOf(
                McpPromptArgument(
                    name = "curlCommand",
                    description = "Raw cURL command string.",
                    required = true,
                ),
                McpPromptArgument(
                    name = "targetCollection",
                    description = "Target collection UUID or name.",
                    required = true,
                ),
                McpPromptArgument(
                    name = "targetFolder",
                    description = "Optional target folder path within the collection.",
                    required = false,
                ),
            ),
        ),
        McpPrompt(
            name = "create_mock_from_collection",
            title = "Create Mock Server from Collection",
            description = "Inspects a sanitized Clapi collection and the clapiMock v1.0.0 schema to generate, validate, save, and start a matching local HTTP, GraphQL, or gRPC mock server.",
            arguments = listOf(
                McpPromptArgument(
                    name = "collectionId",
                    description = "Collection UUID or name.",
                    required = true,
                ),
                McpPromptArgument(
                    name = "mockName",
                    description = "Optional display name for the new mock server.",
                    required = false,
                ),
                McpPromptArgument(
                    name = "port",
                    description = "Optional preferred local port (0 for auto-assign).",
                    required = false,
                ),
                McpPromptArgument(
                    name = "protocol",
                    description = "Optional target protocol: 'http', 'graphql', or 'grpc' (defaults to 'http').",
                    required = false,
                ),
            ),
        ),
        McpPrompt(
            name = "mock_unmatched_traffic",
            title = "Mock Unmatched Incoming Traffic",
            description = "Inspects unmatched incoming requests (HTTP 404, GraphQL unmatched operations, or gRPC UNIMPLEMENTED calls) captured by a mock server and adds realistic rules via clapi_patch_mock_route.",
            arguments = listOf(
                McpPromptArgument(
                    name = "mockId",
                    description = "Mock server UUID or name.",
                    required = true,
                ),
            ),
        ),
    )

    override suspend fun getPrompt(
        name: String,
        arguments: Map<String, String>,
        backend: McpWorkspaceBackend,
    ): McpGetPromptResult {
        return when (name) {
            "debug_api_failure" -> {
                val requestId = arguments["requestId"]?.trim()?.takeIf { it.isNotEmpty() }
                    ?: throw IllegalArgumentException("Missing required prompt argument 'requestId'.")
                val req = backend.getRequest(requestId)
                val latest = backend.getLatestResponse(req.id)
                val logs = backend.getConsoleLogs(limit = 30)
                val reqJson = json.encodeToString(SanitizedRequestDto.serializer(), req)
                val latestJson = latest?.let { json.encodeToString(ExecutionResultDto.serializer(), it) }
                    ?: "No cached execution snapshot available. Run `clapi_execute_request` first if live response data is needed."
                val logsText = if (logs.isEmpty()) "No console logs." else logs.joinToString("\n") { "[${it.level}] ${it.message}" }

                McpGetPromptResult(
                    description = "Debug API failure for '${req.slashPath}'",
                    messages = listOf(
                        McpPromptMessage(
                            role = "user",
                            content = McpContent(
                                type = "text",
                                text = """
                                    Please diagnose the API request failure for **${req.slashPath}** (`id=${req.id}`).

                                    ### 1. Sanitized Request Configuration
                                    ```json
                                    $reqJson
                                    ```

                                    ### 2. Latest Execution Snapshot
                                    ```json
                                    $latestJson
                                    ```

                                    ### 3. Recent Script & Execution Console Logs
                                    ```text
                                    $logsText
                                    ```

                                    Identify the root cause (e.g., missing/unresolved variables, wrong HTTP method/headers/body schema, auth misconfiguration, or script assertion bug) and propose an exact fix using `clapi_upsert_request` or `clapi_set_variable`.
                                """.trimIndent()
                            )
                        )
                    )
                )
            }
            "generate_api_tests" -> {
                val requestId = arguments["requestId"]?.trim()?.takeIf { it.isNotEmpty() }
                    ?: throw IllegalArgumentException("Missing required prompt argument 'requestId'.")
                val req = backend.getRequest(requestId)
                val latest = backend.getLatestResponse(req.id)
                val reqJson = json.encodeToString(SanitizedRequestDto.serializer(), req)
                val latestJson = latest?.let { json.encodeToString(ExecutionResultDto.serializer(), it) }
                    ?: "No cached response yet — execute the request with `clapi_execute_request` to inspect live response fields."

                McpGetPromptResult(
                    description = "Generate post-request test assertions for '${req.slashPath}'",
                    messages = listOf(
                        McpPromptMessage(
                            role = "user",
                            content = McpContent(
                                type = "text",
                                text = """
                                    Write comprehensive post-request JavaScript test assertions for **${req.slashPath}** (`id=${req.id}`) and save them to the request's `testScript` using `clapi_upsert_request`.

                                    ### Clapi Scripting API Reference
                                    - `clapi.test("Assertion name", function() { ... });`
                                    - `clapi.expect(clapi.response.code).to.equal(200);`
                                    - `var body = clapi.response.json();`
                                    - `clapi.expect(body).to.be.an("object");`
                                    - `clapi.expect(clapi.response.responseTime).to.be.below(2000);`

                                    ### Request Definition
                                    ```json
                                    $reqJson
                                    ```

                                    ### Latest Response Snapshot
                                    ```json
                                    $latestJson
                                    ```
                                """.trimIndent()
                            )
                        )
                    )
                )
            }
            "curl_to_clapi_request" -> {
                val curl = arguments["curlCommand"]?.trim()?.takeIf { it.isNotEmpty() }
                    ?: throw IllegalArgumentException("Missing required prompt argument 'curlCommand'.")
                val targetCol = arguments["targetCollection"]?.trim()?.takeIf { it.isNotEmpty() }
                    ?: throw IllegalArgumentException("Missing required prompt argument 'targetCollection'.")
                val targetFolder = arguments["targetFolder"]?.trim()?.takeIf { it.isNotEmpty() }
                val parentPath = if (targetFolder != null) "$targetCol/$targetFolder" else targetCol

                McpGetPromptResult(
                    description = "Convert cURL command to Clapi request in '$parentPath'",
                    messages = listOf(
                        McpPromptMessage(
                            role = "user",
                            content = McpContent(
                                type = "text",
                                text = """
                                    Convert the following cURL command into a structured Clapi request inside **$parentPath**:

                                    ```bash
                                    $curl
                                    ```

                                    ### Instructions
                                    1. Ensure the target collection/folder `$parentPath` exists (using `clapi_list_tree`, `clapi_manage_collection`, or `clapi_manage_folder` if needed).
                                    2. If the cURL command contains hardcoded secrets, API keys, or bearer tokens, store them as write-only secret variables (`kind: "secret"`) using `clapi_set_variable` and reference them via `{{variableName}}`.
                                    3. Call `clapi_upsert_request` with `parentId: "$parentPath"` and the parsed HTTP method, URL, query parameters, headers, auth configuration, and body.
                                """.trimIndent()
                            )
                        )
                    )
                )
            }
            "create_mock_from_collection" -> {
                val collectionId = arguments["collectionId"]?.trim()?.takeIf { it.isNotEmpty() }
                    ?: throw IllegalArgumentException("Missing required prompt argument 'collectionId'.")
                val collection = backend.getCollection(collectionId)
                val schema = backend.getMockSchema()
                val mockName = arguments["mockName"]?.trim()?.takeIf { it.isNotEmpty() } ?: "${collection.name} Mock"
                val port = arguments["port"]?.trim()?.toIntOrNull() ?: 0
                val protocol = arguments["protocol"]?.trim()?.lowercase()?.takeIf { it in setOf("http", "graphql", "grpc") } ?: "http"
                val exampleYaml = schema.examples[protocol] ?: schema.exampleYaml
                val protocolLabel = when (protocol) {
                    "graphql" -> "GraphQL"
                    "grpc" -> "gRPC"
                    else -> "HTTP"
                }
                val protocolGuidance = when (protocol) {
                    "graphql" -> "Use `protocol: graphql` with a `graphql:` section (`endpoint`, optional `schema` SDL for introspection, and `operations:` rules with `operationType`, `operationName`, optional `match.variables`/`match.headers`, and `response.data`/`response.errors`)."
                    "grpc" -> "Use `protocol: grpc` with a `grpc:` section (`reflectionEnabled: true`, `inlineProtos` or relative `protoFiles`, and `methods:` rules with `service`, `method`, optional `match.body`/`match.metadata`, and `response.status`/`response.body`/`response.trailers`)."
                    else -> "Use `protocol: http` with `routes:` covering the collection's HTTP endpoints with realistic status codes, headers, and bodies."
                }
                val colJson = json.encodeToString(SanitizedCollectionDto.serializer(), collection)

                McpGetPromptResult(
                    description = "Create $protocolLabel mock server '$mockName' from collection '${collection.name}'",
                    messages = listOf(
                        McpPromptMessage(
                            role = "user",
                            content = McpContent(
                                type = "text",
                                text = """
                                    Generate a Clapi $protocolLabel Mock Server named **$mockName** (port `$port`, protocol `$protocol`) covering the requests in collection **${collection.name}**.

                                    ### 1. Sanitized Collection
                                    ```json
                                    $colJson
                                    ```

                                    ### 2. Clapi Mock Template Syntax & $protocolLabel Example YAML
                                    ${schema.templateSyntax}

                                    ```yaml
                                    $exampleYaml
                                    ```

                                    ### Instructions
                                    1. Craft a complete `clapiMock: "1.0.0"` YAML document. $protocolGuidance Use `req.*` and built-in Faker tokens (`{{${'$'}guid}}`, `{{${'$'}randomEmail}}`, etc.) where helpful.
                                    2. Dry-run validate with `clapi_upsert_mock_server(yaml=..., validateOnly=true)`.
                                    3. Save with `clapi_upsert_mock_server(yaml=..., validateOnly=false)` and start it using `clapi_control_mock_server(mockId=..., action="start")`.
                                """.trimIndent()
                            )
                        )
                    )
                )
            }
            "mock_unmatched_traffic" -> {
                val mockId = arguments["mockId"]?.trim()?.takeIf { it.isNotEmpty() }
                    ?: throw IllegalArgumentException("Missing required prompt argument 'mockId'.")
                val detail = backend.getMockServer(mockId)
                val unmatched = backend.getMockTraffic(
                    GetMockTrafficInput(mockId = detail.server.id, limit = 50, unmatchedOnly = true)
                )
                val schema = backend.getMockSchema()
                val unmatchedJson = json.encodeToString(MockTrafficListDto.serializer(), unmatched)
                val protocol = detail.server.protocol.lowercase()
                val patchGuidance = when (protocol) {
                    "graphql" -> "For each distinct unmatched GraphQL operation, call `clapi_patch_mock_route(mockId=\"${detail.server.id}\", action=\"upsert\", graphqlOperation=...)` with realistic `data` or `errors` responses."
                    "grpc" -> "For each distinct unmatched `(service, method)` unary RPC (returned `UNIMPLEMENTED`), call `clapi_patch_mock_route(mockId=\"${detail.server.id}\", action=\"upsert\", grpcMethod=...)` with realistic `status`, `body`, and `trailers`."
                    else -> "For each distinct unmatched `(method, path)` pattern, call `clapi_patch_mock_route(mockId=\"${detail.server.id}\", action=\"upsert\", route=...)` with realistic status codes, headers, and response bodies."
                }
                val unmatchedHeading = when (protocol) {
                    "graphql" -> "Captured Unmatched GraphQL Operations"
                    "grpc" -> "Captured Unmatched gRPC Calls (UNIMPLEMENTED)"
                    else -> "Captured Unmatched HTTP Requests (404)"
                }

                McpGetPromptResult(
                    description = "Add missing rules for unmatched $protocol traffic on '${detail.server.name}'",
                    messages = listOf(
                        McpPromptMessage(
                            role = "user",
                            content = McpContent(
                                type = "text",
                                text = """
                                    Inspect the unmatched incoming requests on **$protocol** mock server **${detail.server.name}** (`id=${detail.server.id}`) and add realistic mock rules for them using `clapi_patch_mock_route`.

                                    ### 1. Current Mock Server YAML
                                    ```yaml
                                    ${detail.rawYaml}
                                    ```

                                    ### 2. $unmatchedHeading
                                    ```json
                                    $unmatchedJson
                                    ```

                                    ### 3. Template Reference
                                    ${schema.templateSyntax}

                                    $patchGuidance
                                """.trimIndent()
                            )
                        )
                    )
                )
            }
            else -> throw IllegalArgumentException("Unknown MCP prompt: '$name'")
        }
    }
}

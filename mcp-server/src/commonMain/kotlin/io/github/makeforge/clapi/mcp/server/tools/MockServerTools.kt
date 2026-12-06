package io.github.makeforge.clapi.mcp.server.tools

import io.github.makeforge.clapi.core.model.McpTool
import io.github.makeforge.clapi.core.model.McpToolResult
import io.github.makeforge.clapi.core.model.mockserver.GraphQlMockOperation
import io.github.makeforge.clapi.core.model.mockserver.GrpcMockMethod
import io.github.makeforge.clapi.core.model.mockserver.HttpMockMatch
import io.github.makeforge.clapi.mcp.server.McpToolProvider
import io.github.makeforge.clapi.mcp.server.backend.ClearMockTrafficResultDto
import io.github.makeforge.clapi.mcp.server.backend.ControlMockServerInput
import io.github.makeforge.clapi.mcp.server.backend.ControlMockServerResultDto
import io.github.makeforge.clapi.mcp.server.backend.DEFAULT_MAX_BODY_LENGTH
import io.github.makeforge.clapi.mcp.server.backend.DeleteResultDto
import io.github.makeforge.clapi.mcp.server.backend.GetMockTrafficInput
import io.github.makeforge.clapi.mcp.server.backend.McpWorkspaceBackend
import io.github.makeforge.clapi.mcp.server.backend.MockServerDetailDto
import io.github.makeforge.clapi.mcp.server.backend.MockServerSummaryDto
import io.github.makeforge.clapi.mcp.server.backend.MockTrafficListDto
import io.github.makeforge.clapi.mcp.server.backend.PatchMockRouteHeaderDto
import io.github.makeforge.clapi.mcp.server.backend.PatchMockRouteInput
import io.github.makeforge.clapi.mcp.server.backend.PatchMockRoutePayloadDto
import io.github.makeforge.clapi.mcp.server.backend.PatchMockRouteResponseDto
import io.github.makeforge.clapi.mcp.server.backend.UpsertMockServerInput
import io.github.makeforge.clapi.mcp.server.backend.UpsertMockServerResultDto
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

@Serializable
private data class ListMockServersResponseDto(
    val servers: List<MockServerSummaryDto>,
)

object MockServerTools : McpToolProvider {

    private val json = Json {
        prettyPrint = true
        encodeDefaults = true
        ignoreUnknownKeys = true
        explicitNulls = false
    }

    override val tools: List<McpTool> = listOf(
        McpTool(
            name = "clapi_list_mock_servers",
            title = "List Mock Servers",
            description = "Lists local HTTP, GraphQL, and gRPC mock servers with runtime status, bound host/port, endpoint URL, route/operation/method counts, and storage type.",
            inputSchema = buildJsonObject {
                put("type", "object")
                put("properties", buildJsonObject {
                    put("runningOnly", buildJsonObject {
                        put("type", "boolean")
                        put("description", "If true, return only currently running mock servers.")
                    })
                    put("protocol", buildJsonObject {
                        put("type", "string")
                        put("enum", buildJsonArray {
                            add(JsonPrimitive("http"))
                            add(JsonPrimitive("graphql"))
                            add(JsonPrimitive("grpc"))
                        })
                        put("description", "Optional protocol filter: 'http', 'graphql', or 'grpc'.")
                    })
                    put("query", buildJsonObject {
                        put("type", "string")
                        put("description", "Optional case-insensitive substring filter on mock server name or description.")
                    })
                })
            },
        ),
        McpTool(
            name = "clapi_get_mock_server",
            title = "Get Mock Server",
            description = "Retrieves a mock server's full YAML definition, runtime status, bound endpoint URL, and validation issues by UUID or name.",
            inputSchema = buildJsonObject {
                put("type", "object")
                put("required", buildJsonArray { add(JsonPrimitive("mockId")) })
                put("properties", buildJsonObject {
                    put("mockId", buildJsonObject {
                        put("type", "string")
                        put("description", "Mock server UUID or name.")
                    })
                })
            },
        ),
        McpTool(
            name = "clapi_upsert_mock_server",
            title = "Upsert Mock Server from YAML",
            description = "Creates or updates an HTTP, GraphQL, or gRPC mock server from a complete clapiMock v1.0.0 YAML document. Supports validateOnly=true dry-run mode (including .proto compilation check for gRPC) and immediately hot-reloads a running server when valid. Read clapi://mocks/schema first for exact YAML syntax.",
            inputSchema = buildJsonObject {
                put("type", "object")
                put("required", buildJsonArray { add(JsonPrimitive("yaml")) })
                put("properties", buildJsonObject {
                    put("yaml", buildJsonObject {
                        put("type", "string")
                        put("description", "Complete clapiMock v1.0.0 YAML definition.")
                    })
                    put("mockId", buildJsonObject {
                        put("type", "string")
                        put("description", "Optional existing mock server UUID or name to update. Omit to create a new mock server.")
                    })
                    put("validateOnly", buildJsonObject {
                        put("type", "boolean")
                        put("description", "If true, validate YAML syntax and schema without saving or modifying runtime state.")
                    })
                    put("overwriteByName", buildJsonObject {
                        put("type", "boolean")
                        put("description", "If true and mockId is omitted, update an existing mock server matching info.name if found.")
                    })
                })
            },
        ),
        McpTool(
            name = "clapi_patch_mock_route",
            title = "Patch Mock Route",
            description = "Adds, updates, or removes a single HTTP route, GraphQL operation, or gRPC method inside a mock server without rewriting the full YAML file, hot-reloading immediately if running.",
            inputSchema = buildJsonObject {
                put("type", "object")
                put("required", buildJsonArray {
                    add(JsonPrimitive("mockId"))
                    add(JsonPrimitive("action"))
                })
                put("properties", buildJsonObject {
                    put("mockId", buildJsonObject {
                        put("type", "string")
                        put("description", "Mock server UUID or name.")
                    })
                    put("action", buildJsonObject {
                        put("type", "string")
                        put("enum", buildJsonArray {
                            add(JsonPrimitive("upsert"))
                            add(JsonPrimitive("delete"))
                        })
                        put("description", "Action to perform: 'upsert' or 'delete'.")
                    })
                    put("routeId", buildJsonObject {
                        put("type", "string")
                        put("description", "Optional route/operation/method id to match or assign.")
                    })
                    put("method", buildJsonObject {
                        put("type", "string")
                        put("description", "HTTP method (for HTTP delete) or gRPC RPC method name (for gRPC delete) when routeId is omitted.")
                    })
                    put("path", buildJsonObject {
                        put("type", "string")
                        put("description", "HTTP route path for delete when routeId is omitted.")
                    })
                    put("operationName", buildJsonObject {
                        put("type", "string")
                        put("description", "GraphQL operationName for delete when routeId is omitted.")
                    })
                    put("service", buildJsonObject {
                        put("type", "string")
                        put("description", "Fully qualified gRPC service name for delete when routeId is omitted.")
                    })
                    put("route", buildJsonObject {
                        put("type", "object")
                        put("description", "HTTP route definition object (method, path, match, delayMs, response) for protocol='http' when action='upsert'.")
                    })
                    put("graphqlOperation", buildJsonObject {
                        put("type", "object")
                        put("description", "GraphQL operation object (operationName, operationType, match, delayMs, response) for protocol='graphql' when action='upsert'.")
                    })
                    put("grpcMethod", buildJsonObject {
                        put("type", "object")
                        put("description", "gRPC method object (service, method, match, delayMs, response) for protocol='grpc' when action='upsert'.")
                    })
                })
            },
        ),
        McpTool(
            name = "clapi_control_mock_server",
            title = "Control Mock Server Lifecycle",
            description = "Starts, stops, or restarts an HTTP mock server. Strictly binds to loopback 127.0.0.1 for security and returns the active endpointUrl.",
            inputSchema = buildJsonObject {
                put("type", "object")
                put("required", buildJsonArray {
                    add(JsonPrimitive("mockId"))
                    add(JsonPrimitive("action"))
                })
                put("properties", buildJsonObject {
                    put("mockId", buildJsonObject {
                        put("type", "string")
                        put("description", "Mock server UUID or name.")
                    })
                    put("action", buildJsonObject {
                        put("type", "string")
                        put("enum", buildJsonArray {
                            add(JsonPrimitive("start"))
                            add(JsonPrimitive("stop"))
                            add(JsonPrimitive("restart"))
                        })
                    })
                    put("port", buildJsonObject {
                        put("type", "integer")
                        put("minimum", 0)
                        put("maximum", 65535)
                        put("description", "Optional TCP port override (0 for automatic ephemeral port).")
                    })
                })
            },
        ),
        McpTool(
            name = "clapi_delete_mock_server",
            title = "Delete Mock Server",
            description = "Stops (if running) and deletes a mock server. Requires confirm=true.",
            inputSchema = buildJsonObject {
                put("type", "object")
                put("required", buildJsonArray {
                    add(JsonPrimitive("mockId"))
                    add(JsonPrimitive("confirm"))
                })
                put("properties", buildJsonObject {
                    put("mockId", buildJsonObject {
                        put("type", "string")
                        put("description", "Mock server UUID or name.")
                    })
                    put("confirm", buildJsonObject {
                        put("type", "boolean")
                        put("description", "Must be true to confirm deletion.")
                    })
                })
            },
        ),
        McpTool(
            name = "clapi_get_mock_traffic",
            title = "Get Mock Server Traffic",
            description = "Retrieves sanitized incoming HTTP requests and responses captured by a mock server. Use unmatchedOnly=true to discover unmocked endpoints hit by a client app.",
            inputSchema = buildJsonObject {
                put("type", "object")
                put("required", buildJsonArray { add(JsonPrimitive("mockId")) })
                put("properties", buildJsonObject {
                    put("mockId", buildJsonObject {
                        put("type", "string")
                        put("description", "Mock server UUID or name.")
                    })
                    put("limit", buildJsonObject {
                        put("type", "integer")
                        put("minimum", 1)
                        put("maximum", 200)
                        put("description", "Max entries to return (default 25).")
                    })
                    put("method", buildJsonObject {
                        put("type", "string")
                        put("description", "Optional HTTP method filter (e.g. GET, POST).")
                    })
                    put("statusCode", buildJsonObject {
                        put("type", "integer")
                        put("description", "Optional HTTP response status code filter (e.g. 404).")
                    })
                    put("unmatchedOnly", buildJsonObject {
                        put("type", "boolean")
                        put("description", "If true, return only unmatched incoming requests (404).")
                    })
                    put("maxBodyLength", buildJsonObject {
                        put("type", "integer")
                        put("description", "Maximum character budget for request/response body previews (default 4096).")
                    })
                })
            },
        ),
        McpTool(
            name = "clapi_clear_mock_traffic",
            title = "Clear Mock Server Traffic",
            description = "Clears all captured traffic log entries for a mock server without stopping it.",
            inputSchema = buildJsonObject {
                put("type", "object")
                put("required", buildJsonArray { add(JsonPrimitive("mockId")) })
                put("properties", buildJsonObject {
                    put("mockId", buildJsonObject {
                        put("type", "string")
                        put("description", "Mock server UUID or name.")
                    })
                })
            },
        ),
    )

    override suspend fun handleToolCall(
        toolName: String,
        args: JsonObject,
        backend: McpWorkspaceBackend,
    ): McpToolResult? {
        return when (toolName) {
            "clapi_list_mock_servers" -> {
                val runningOnly = (args["runningOnly"] as? JsonPrimitive)?.booleanOrNull ?: false
                val query = (args["query"] as? JsonPrimitive)?.contentOrNull
                val protocol = (args["protocol"] as? JsonPrimitive)?.contentOrNull
                val servers = backend.listMockServers(runningOnly = runningOnly, query = query, protocol = protocol)
                WorkspaceTools.okResult(
                    json.encodeToJsonElement(ListMockServersResponseDto.serializer(), ListMockServersResponseDto(servers))
                )
            }
            "clapi_get_mock_server" -> {
                val mockId = requireString(args, "mockId")
                val detail = backend.getMockServer(mockId)
                WorkspaceTools.okResult(json.encodeToJsonElement(MockServerDetailDto.serializer(), detail))
            }
            "clapi_upsert_mock_server" -> {
                val yaml = requireString(args, "yaml")
                val mockId = (args["mockId"] as? JsonPrimitive)?.contentOrNull
                val validateOnly = (args["validateOnly"] as? JsonPrimitive)?.booleanOrNull ?: false
                val overwriteByName = (args["overwriteByName"] as? JsonPrimitive)?.booleanOrNull ?: false
                val res = backend.upsertMockServer(
                    UpsertMockServerInput(
                        yaml = yaml,
                        mockId = mockId,
                        validateOnly = validateOnly,
                        overwriteByName = overwriteByName,
                    )
                )
                val elem = json.encodeToJsonElement(UpsertMockServerResultDto.serializer(), res)
                if (!res.valid && !validateOnly) {
                    WorkspaceTools.errorResult(json.encodeToString(JsonElement.serializer(), elem))
                } else {
                    WorkspaceTools.okResult(elem)
                }
            }
            "clapi_patch_mock_route" -> {
                val mockId = requireString(args, "mockId")
                val action = requireString(args, "action")
                val routeId = (args["routeId"] as? JsonPrimitive)?.contentOrNull
                val method = (args["method"] as? JsonPrimitive)?.contentOrNull
                val path = (args["path"] as? JsonPrimitive)?.contentOrNull
                val operationName = (args["operationName"] as? JsonPrimitive)?.contentOrNull
                val service = (args["service"] as? JsonPrimitive)?.contentOrNull
                val routePayload = (args["route"] as? JsonObject)?.let(::parseRoutePayload)
                val gqlOp = (args["graphqlOperation"] as? JsonObject)?.let {
                    json.decodeFromJsonElement(GraphQlMockOperation.serializer(), it)
                }
                val grpcMethod = (args["grpcMethod"] as? JsonObject)?.let {
                    json.decodeFromJsonElement(GrpcMockMethod.serializer(), it)
                }
                val res = backend.patchMockRoute(
                    PatchMockRouteInput(
                        mockId = mockId,
                        action = action,
                        routeId = routeId,
                        route = routePayload,
                        graphqlOperation = gqlOp,
                        grpcMethod = grpcMethod,
                        method = method,
                        path = path,
                        operationName = operationName,
                        service = service,
                    )
                )
                val elem = json.encodeToJsonElement(UpsertMockServerResultDto.serializer(), res)
                if (!res.valid) WorkspaceTools.errorResult(json.encodeToString(JsonElement.serializer(), elem))
                else WorkspaceTools.okResult(elem)
            }
            "clapi_control_mock_server" -> {
                val mockId = requireString(args, "mockId")
                val action = requireString(args, "action")
                val port = (args["port"] as? JsonPrimitive)?.intOrNull
                val res = backend.controlMockServer(
                    ControlMockServerInput(
                        mockId = mockId,
                        action = action,
                        port = port,
                    )
                )
                val elem = json.encodeToJsonElement(ControlMockServerResultDto.serializer(), res)
                if (res.server.status == "ERROR") WorkspaceTools.errorResult(json.encodeToString(JsonElement.serializer(), elem))
                else WorkspaceTools.okResult(elem)
            }
            "clapi_delete_mock_server" -> {
                val mockId = requireString(args, "mockId")
                val confirm = (args["confirm"] as? JsonPrimitive)?.booleanOrNull ?: false
                val res = backend.deleteMockServer(mockId, confirm)
                WorkspaceTools.okResult(json.encodeToJsonElement(DeleteResultDto.serializer(), res))
            }
            "clapi_get_mock_traffic" -> {
                val mockId = requireString(args, "mockId")
                val limit = (args["limit"] as? JsonPrimitive)?.intOrNull ?: 25
                val method = (args["method"] as? JsonPrimitive)?.contentOrNull
                val statusCode = (args["statusCode"] as? JsonPrimitive)?.intOrNull
                val unmatchedOnly = (args["unmatchedOnly"] as? JsonPrimitive)?.booleanOrNull ?: false
                val maxBodyLength = (args["maxBodyLength"] as? JsonPrimitive)?.intOrNull ?: DEFAULT_MAX_BODY_LENGTH
                val res = backend.getMockTraffic(
                    GetMockTrafficInput(
                        mockId = mockId,
                        limit = limit,
                        method = method,
                        statusCode = statusCode,
                        unmatchedOnly = unmatchedOnly,
                        maxBodyLength = maxBodyLength,
                    )
                )
                WorkspaceTools.okResult(json.encodeToJsonElement(MockTrafficListDto.serializer(), res))
            }
            "clapi_clear_mock_traffic" -> {
                val mockId = requireString(args, "mockId")
                val res = backend.clearMockTraffic(mockId)
                WorkspaceTools.okResult(json.encodeToJsonElement(ClearMockTrafficResultDto.serializer(), res))
            }
            else -> null
        }
    }

    private fun requireString(args: JsonObject, key: String): String =
        (args[key] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
            ?: throw IllegalArgumentException("Missing required argument '$key'.")

    private fun parseRoutePayload(obj: JsonObject): PatchMockRoutePayloadDto {
        val respObj = obj["response"] as? JsonObject
        val headersArr = respObj?.get("headers") as? JsonArray
        val headers = headersArr?.mapNotNull { elem ->
            val hObj = elem as? JsonObject ?: return@mapNotNull null
            val name = hObj["name"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            PatchMockRouteHeaderDto(
                name = name,
                value = hObj["value"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                disabled = hObj["disabled"]?.jsonPrimitive?.booleanOrNull ?: false,
            )
        }.orEmpty()
        val response = PatchMockRouteResponseDto(
            status = respObj?.get("status")?.jsonPrimitive?.intOrNull ?: 200,
            statusText = respObj?.get("statusText")?.jsonPrimitive?.contentOrNull,
            mimeType = respObj?.get("mimeType")?.jsonPrimitive?.contentOrNull ?: "application/json",
            headers = headers,
            body = respObj?.get("body")?.jsonPrimitive?.contentOrNull.orEmpty(),
        )
        val matchObj = (obj["match"] as? JsonObject)?.let {
            json.decodeFromJsonElement(HttpMockMatch.serializer(), it)
        }
        return PatchMockRoutePayloadDto(
            id = obj["id"]?.jsonPrimitive?.contentOrNull,
            name = obj["name"]?.jsonPrimitive?.contentOrNull,
            enabled = obj["enabled"]?.jsonPrimitive?.booleanOrNull ?: true,
            method = obj["method"]?.jsonPrimitive?.contentOrNull ?: "GET",
            path = obj["path"]?.jsonPrimitive?.contentOrNull ?: "/",
            match = matchObj,
            delayMs = obj["delayMs"]?.jsonPrimitive?.longOrNull ?: 0L,
            response = response,
        )
    }
}

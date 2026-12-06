package io.github.makeforge.clapi.mcp.server

import io.github.makeforge.clapi.core.network.grpc.GrpcCallRequest
import io.github.makeforge.clapi.core.network.grpc.NettyDynamicGrpcClient
import io.github.makeforge.clapi.mcp.server.backend.HeadlessWorkspaceBackend
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.File
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class MockServerMcpToolsTest {

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    private suspend fun callTool(server: ClapiMcpServer, name: String, args: JsonObject): JsonObject {
        val req = buildJsonObject {
            put("jsonrpc", "2.0")
            put("id", 1)
            put("method", "tools/call")
            put("params", buildJsonObject {
                put("name", name)
                put("arguments", args)
            })
        }
        val resp = assertNotNull(server.handleJsonRpc(req.toString()))
        return resp["result"]!!.jsonObject
    }

    private suspend fun readResource(server: ClapiMcpServer, uri: String): String {
        val req = buildJsonObject {
            put("jsonrpc", "2.0")
            put("id", 2)
            put("method", "resources/read")
            put("params", buildJsonObject { put("uri", uri) })
        }
        val resp = assertNotNull(server.handleJsonRpc(req.toString()))
        return resp["result"]!!.jsonObject["contents"]!!.jsonArray.first().jsonObject["text"]!!.jsonPrimitive.content
    }

    private fun extractToolJson(toolResult: JsonObject): JsonObject {
        val text = toolResult["content"]!!.jsonArray.first().jsonObject["text"]!!.jsonPrimitive.content
        return json.parseToJsonElement(text).jsonObject
    }

    @Test
    fun fullAgentWorkflowSchemaUpsertStartUnmatchedTrafficPatchSanitizationAndDelete() = runTest {
        val backend = HeadlessWorkspaceBackend(baseDirectory = null)
        val server = ClapiMcpServer(backend = backend)
        val http = HttpClient.newHttpClient()
        try {
            // 1. Read clapi://mocks/schema
            val schemaText = readResource(server, "clapi://mocks/schema")
            val schemaObj = json.parseToJsonElement(schemaText).jsonObject
            assertEquals("1.0.0", schemaObj["schemaVersion"]!!.jsonPrimitive.content)
            assertTrue(schemaObj["jsonSchema"]!!.jsonPrimitive.content.contains("clapiMock"))
            assertTrue(schemaObj["exampleYaml"]!!.jsonPrimitive.content.contains("routes:"))

            // 2. Dry-run validateOnly on invalid YAML does not persist
            val invalidYaml = """
                clapiMock: "1.0.0"
                info:
                  name: "Broken"
                routes:
                  - method: GET
                    path: /ok
                    response:
                      status: 999
            """.trimIndent()
            val dryRunRes = callTool(
                server,
                "clapi_upsert_mock_server",
                buildJsonObject {
                    put("yaml", invalidYaml)
                    put("validateOnly", true)
                },
            )
            assertFalse(dryRunRes["isError"]?.jsonPrimitive?.boolean == true)
            val dryRunPayload = extractToolJson(dryRunRes)
            assertFalse(dryRunPayload["valid"]!!.jsonPrimitive.boolean)
            assertTrue(dryRunPayload["issues"]!!.jsonArray.isNotEmpty())
            assertTrue(backend.listMockServers().isEmpty())

            // 3. Upsert valid YAML (deliberately requesting host 0.0.0.0 to test MCP loopback lock)
            val validYaml = """
                clapiMock: "1.0.0"
                info:
                  name: "Agent Mock"
                server:
                  host: "0.0.0.0"
                  port: 0
                routes:
                  - id: health
                    method: GET
                    path: /health
                    response:
                      status: 200
                      body: '{"ok":true}'
            """.trimIndent()
            val upsertRes = callTool(
                server,
                "clapi_upsert_mock_server",
                buildJsonObject { put("yaml", validYaml) },
            )
            assertFalse(upsertRes["isError"]?.jsonPrimitive?.boolean == true)
            val upsertPayload = extractToolJson(upsertRes)
            assertTrue(upsertPayload["valid"]!!.jsonPrimitive.boolean)
            val mockId = upsertPayload["server"]!!.jsonObject["id"]!!.jsonPrimitive.content

            // 4. Start mock server via MCP -> MUST bind strictly to 127.0.0.1
            val startRes = callTool(
                server,
                "clapi_control_mock_server",
                buildJsonObject {
                    put("mockId", mockId)
                    put("action", "start")
                },
            )
            val startPayload = extractToolJson(startRes)
            val serverDto = startPayload["server"]!!.jsonObject
            assertEquals("RUNNING", serverDto["status"]!!.jsonPrimitive.content)
            assertEquals("127.0.0.1", serverDto["boundHost"]!!.jsonPrimitive.content)
            val endpointUrl = startPayload["endpointUrl"]!!.jsonPrimitive.content
            assertTrue(endpointUrl.startsWith("http://127.0.0.1:"))

            // 5. Send a matched request and an unmatched request carrying sensitive headers
            val okResp = http.send(
                HttpRequest.newBuilder(URI.create("$endpointUrl/health")).GET().build(),
                HttpResponse.BodyHandlers.ofString(),
            )
            assertEquals(200, okResp.statusCode())

            val missResp = http.send(
                HttpRequest.newBuilder(URI.create("$endpointUrl/orders/42"))
                    .header("Authorization", "Bearer top-secret-jwt-token")
                    .header("X-Api-Key", "super-secret-api-key")
                    .GET()
                    .build(),
                HttpResponse.BodyHandlers.ofString(),
            )
            assertEquals(404, missResp.statusCode())

            // 6. Query unmatched traffic via MCP -> only /orders/42 returned, sensitive headers redacted
            val trafficRes = callTool(
                server,
                "clapi_get_mock_traffic",
                buildJsonObject {
                    put("mockId", mockId)
                    put("unmatchedOnly", true)
                },
            )
            val trafficText = trafficRes["content"]!!.jsonArray.first().jsonObject["text"]!!.jsonPrimitive.content
            assertFalse(trafficText.contains("top-secret-jwt-token"), "Authorization header must be redacted!")
            assertFalse(trafficText.contains("super-secret-api-key"), "X-Api-Key header must be redacted!")
            val trafficPayload = json.parseToJsonElement(trafficText).jsonObject
            assertEquals(1, trafficPayload["returnedCount"]!!.jsonPrimitive.int)
            val unmatchedEntry = trafficPayload["entries"]!!.jsonArray.first().jsonObject
            assertEquals("/orders/42", unmatchedEntry["path"]!!.jsonPrimitive.content)
            assertFalse(unmatchedEntry["isMatched"]!!.jsonPrimitive.boolean)

            // Also verify resource templates clapi://mocks, clapi://mocks/{id}, clapi://mocks/{id}/traffic
            val listResText = readResource(server, "clapi://mocks")
            assertTrue(listResText.contains("Agent Mock"))
            val detailResText = readResource(server, "clapi://mocks/$mockId")
            assertTrue(detailResText.contains("/health"))
            val resTrafficText = readResource(server, "clapi://mocks/$mockId/traffic")
            assertFalse(resTrafficText.contains("top-secret-jwt-token"))

            // 7. Patch missing route via clapi_patch_mock_route -> hot-reloads live
            val patchRes = callTool(
                server,
                "clapi_patch_mock_route",
                buildJsonObject {
                    put("mockId", mockId)
                    put("action", "upsert")
                    put("route", buildJsonObject {
                        put("id", "get-order")
                        put("method", "GET")
                        put("path", "/orders/:id")
                        put("response", buildJsonObject {
                            put("status", 200)
                            put("body", """{"order":"patched"}""")
                        })
                    })
                },
            )
            val patchPayload = extractToolJson(patchRes)
            assertTrue(patchPayload["valid"]!!.jsonPrimitive.boolean)
            assertTrue(patchPayload["hotReloaded"]!!.jsonPrimitive.boolean)

            val fixedResp = http.send(
                HttpRequest.newBuilder(URI.create("$endpointUrl/orders/42")).GET().build(),
                HttpResponse.BodyHandlers.ofString(),
            )
            assertEquals(200, fixedResp.statusCode())
            assertEquals("""{"order":"patched"}""", fixedResp.body())

            // 7b. Patch two HTTP routes on the same POST /check path with distinct IDs and match.body predicates
            val patchFallbackRes = extractToolJson(
                callTool(
                    server,
                    "clapi_patch_mock_route",
                    buildJsonObject {
                        put("mockId", mockId)
                        put("action", "upsert")
                        put("route", buildJsonObject {
                            put("id", "check-fallback")
                            put("method", "POST")
                            put("path", "/check")
                            put("response", buildJsonObject {
                                put("status", 404)
                                put("body", """{"ok":false}""")
                            })
                        })
                    },
                )
            )
            assertTrue(patchFallbackRes["valid"]!!.jsonPrimitive.boolean)

            val patchMatchRes = extractToolJson(
                callTool(
                    server,
                    "clapi_patch_mock_route",
                    buildJsonObject {
                        put("mockId", mockId)
                        put("action", "upsert")
                        put("route", buildJsonObject {
                            put("id", "check-foo")
                            put("method", "POST")
                            put("path", "/check")
                            put("match", buildJsonObject {
                                put("body", buildJsonObject {
                                    put("text", "foo")
                                })
                            })
                            put("response", buildJsonObject {
                                put("status", 200)
                                put("body", """{"ok":true}""")
                            })
                        })
                    },
                )
            )
            assertTrue(patchMatchRes["valid"]!!.jsonPrimitive.boolean)
            assertTrue(patchMatchRes["hotReloaded"]!!.jsonPrimitive.boolean)

            val checkFooResp = http.send(
                HttpRequest.newBuilder(URI.create("$endpointUrl/check"))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString("""{"text":"foo"}"""))
                    .build(),
                HttpResponse.BodyHandlers.ofString(),
            )
            assertEquals(200, checkFooResp.statusCode())
            assertEquals("""{"ok":true}""", checkFooResp.body())

            val checkBarResp = http.send(
                HttpRequest.newBuilder(URI.create("$endpointUrl/check"))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString("""{"text":"bar"}"""))
                    .build(),
                HttpResponse.BodyHandlers.ofString(),
            )
            assertEquals(404, checkBarResp.statusCode())
            assertEquals("""{"ok":false}""", checkBarResp.body())

            // 8. Prompts mock_unmatched_traffic works
            val promptReq = buildJsonObject {
                put("jsonrpc", "2.0")
                put("id", 3)
                put("method", "prompts/get")
                put("params", buildJsonObject {
                    put("name", "mock_unmatched_traffic")
                    put("arguments", buildJsonObject { put("mockId", mockId) })
                })
            }
            val promptResp = assertNotNull(server.handleJsonRpc(promptReq.toString()))
            val promptText = promptResp["result"]!!.jsonObject["messages"]!!.jsonArray
                .first().jsonObject["content"]!!.jsonObject["text"]!!.jsonPrimitive.content
            assertTrue(promptText.contains("clapi_patch_mock_route"))
            assertFalse(promptText.contains("top-secret-jwt-token"))

            // 9. Clear traffic works
            val clearRes = callTool(server, "clapi_clear_mock_traffic", buildJsonObject { put("mockId", mockId) })
            val clearPayload = extractToolJson(clearRes)
            assertTrue(clearPayload["clearedCount"]!!.jsonPrimitive.int >= 3)

            // 10. Delete without confirm=true is refused; with confirm=true stops and deletes
            val refusedDelete = callTool(
                server,
                "clapi_delete_mock_server",
                buildJsonObject {
                    put("mockId", mockId)
                    put("confirm", false)
                },
            )
            assertTrue(refusedDelete["isError"]?.jsonPrimitive?.boolean == true)
            assertEquals(1, backend.listMockServers().size)

            val okDelete = callTool(
                server,
                "clapi_delete_mock_server",
                buildJsonObject {
                    put("mockId", mockId)
                    put("confirm", true)
                },
            )
            assertFalse(okDelete["isError"]?.jsonPrimitive?.boolean == true)
            assertTrue(backend.listMockServers().isEmpty())
        } finally {
            backend.mockServerManager.stopAll()
        }
    }

    @Test
    fun multiProtocolGraphQlAndGrpcAgentWorkflowSchemaFilterPatchTrafficAndPrompts() = runTest {
        val backend = HeadlessWorkspaceBackend(baseDirectory = null)
        val server = ClapiMcpServer(backend = backend)
        val http = HttpClient.newHttpClient()
        val grpcClient = NettyDynamicGrpcClient()
        try {
            // 1. clapi://mocks/schema exposes examples for http, graphql, and grpc
            val schemaText = readResource(server, "clapi://mocks/schema")
            val schemaObj = json.parseToJsonElement(schemaText).jsonObject
            val examples = schemaObj["examples"]!!.jsonObject
            assertTrue(examples["http"]!!.jsonPrimitive.content.contains("routes:"))
            assertTrue(examples["graphql"]!!.jsonPrimitive.content.contains("protocol: graphql"))
            assertTrue(examples["grpc"]!!.jsonPrimitive.content.contains("protocol: grpc"))

            // 2. Create, start, query, patch & hot-reload a GraphQL mock server
            val gqlYaml = """
                clapiMock: "1.0.0"
                protocol: graphql
                info:
                  name: "Orders GraphQL Mock"
                server:
                  host: "0.0.0.0"
                  port: 0
                graphql:
                  endpoint: /graphql
                  operations:
                    - id: get-order
                      operationType: query
                      operationName: GetOrder
                      response:
                        data: '{"order":{"id":"{{req.variables.id}}","status":"OPEN"}}'
            """.trimIndent()
            val gqlUpsert = extractToolJson(
                callTool(server, "clapi_upsert_mock_server", buildJsonObject { put("yaml", gqlYaml) })
            )
            assertTrue(gqlUpsert["valid"]!!.jsonPrimitive.boolean)
            val gqlId = gqlUpsert["server"]!!.jsonObject["id"]!!.jsonPrimitive.content
            assertEquals("graphql", gqlUpsert["server"]!!.jsonObject["protocol"]!!.jsonPrimitive.content)

            val gqlStart = extractToolJson(
                callTool(server, "clapi_control_mock_server", buildJsonObject {
                    put("mockId", gqlId)
                    put("action", "start")
                })
            )
            assertEquals("127.0.0.1", gqlStart["server"]!!.jsonObject["boundHost"]!!.jsonPrimitive.content)
            val gqlUrl = gqlStart["endpointUrl"]!!.jsonPrimitive.content
            assertTrue(gqlUrl.endsWith("/graphql"), "Expected GraphQL endpointUrl to end with /graphql, got: $gqlUrl")

            // Matched GraphQL query
            val gqlMatched = http.send(
                HttpRequest.newBuilder(URI.create(gqlUrl))
                    .header("Content-Type", "application/json")
                    .POST(
                        HttpRequest.BodyPublishers.ofString(
                            """{"operationName":"GetOrder","query":"query GetOrder(${'$'}id: ID!) { order(id: ${'$'}id) { id status } }","variables":{"id":"ord-7"}}"""
                        )
                    ).build(),
                HttpResponse.BodyHandlers.ofString(),
            )
            assertEquals(200, gqlMatched.statusCode())
            assertTrue(gqlMatched.body().contains("ord-7"))

            // Unmatched GraphQL mutation carrying sensitive header
            val gqlUnmatched = http.send(
                HttpRequest.newBuilder(URI.create(gqlUrl))
                    .header("Content-Type", "application/json")
                    .header("Authorization", "Bearer gql-super-secret")
                    .POST(
                        HttpRequest.BodyPublishers.ofString(
                            """{"operationName":"CancelOrder","query":"mutation CancelOrder { cancelOrder }"}"""
                        )
                    ).build(),
                HttpResponse.BodyHandlers.ofString(),
            )
            assertEquals(200, gqlUnmatched.statusCode())
            assertTrue(gqlUnmatched.body().contains("UNMATCHED_OPERATION"), "Expected UNMATCHED_OPERATION in: ${gqlUnmatched.body()}")

            // Patch missing GraphQL operation via clapi_patch_mock_route -> hot-reloads live
            val gqlPatch = extractToolJson(
                callTool(
                    server,
                    "clapi_patch_mock_route",
                    buildJsonObject {
                        put("mockId", gqlId)
                        put("action", "upsert")
                        put("graphqlOperation", buildJsonObject {
                            put("id", "cancel-order")
                            put("operationType", "mutation")
                            put("operationName", "CancelOrder")
                            put("response", buildJsonObject {
                                put("data", """{"cancelOrder":{"ok":true}}""")
                            })
                        })
                    },
                )
            )
            assertTrue(gqlPatch["valid"]!!.jsonPrimitive.boolean)
            assertTrue(gqlPatch["hotReloaded"]!!.jsonPrimitive.boolean)

            val gqlAfterPatch = http.send(
                HttpRequest.newBuilder(URI.create(gqlUrl))
                    .header("Content-Type", "application/json")
                    .POST(
                        HttpRequest.BodyPublishers.ofString(
                            """{"operationName":"CancelOrder","query":"mutation CancelOrder { cancelOrder }"}"""
                        )
                    ).build(),
                HttpResponse.BodyHandlers.ofString(),
            )
            assertTrue(gqlAfterPatch.body().contains(""""ok":true"""))

            // 3. Dry-run validateOnly catches invalid .proto syntax on gRPC mock
            val badProtoYaml = """
                clapiMock: "1.0.0"
                protocol: grpc
                info:
                  name: "Broken gRPC"
                grpc:
                  inlineProtos:
                    - name: broken.proto
                      content: "this is not valid protobuf syntax ;;;;"
                  methods:
                    - service: demo.S
                      method: M
            """.trimIndent()
            val badProtoRes = extractToolJson(
                callTool(
                    server,
                    "clapi_upsert_mock_server",
                    buildJsonObject {
                        put("yaml", badProtoYaml)
                        put("validateOnly", true)
                    },
                )
            )
            assertFalse(badProtoRes["valid"]!!.jsonPrimitive.boolean)
            assertTrue(badProtoRes["issues"]!!.jsonArray.isNotEmpty())

            // 4. Create & start inline-proto gRPC mock server via MCP (loopback-enforced)
            val grpcYaml = """
                clapiMock: "1.0.0"
                protocol: grpc
                info:
                  name: "Greeter gRPC Mock"
                server:
                  host: "0.0.0.0"
                  port: 0
                grpc:
                  reflectionEnabled: true
                  inlineProtos:
                    - name: greeter.proto
                      content: |
                        syntax = "proto3";
                        package demo;
                        service Greeter {
                          rpc SayHello (HelloReq) returns (HelloReply);
                          rpc SayBye (HelloReq) returns (HelloReply);
                        }
                        message HelloReq {
                          string name = 1;
                        }
                        message HelloReply {
                          string message = 1;
                        }
                  methods:
                    - id: say-hello
                      service: demo.Greeter
                      method: SayHello
                      response:
                        status: OK
                        trailers:
                          - name: x-trace-id
                            value: "tr-123"
                        body: '{"message":"Hello {{req.body.name}}"}'
            """.trimIndent()
            val grpcUpsert = extractToolJson(
                callTool(server, "clapi_upsert_mock_server", buildJsonObject { put("yaml", grpcYaml) })
            )
            assertTrue(grpcUpsert["valid"]!!.jsonPrimitive.boolean)
            val grpcId = grpcUpsert["server"]!!.jsonObject["id"]!!.jsonPrimitive.content
            assertEquals("grpc", grpcUpsert["server"]!!.jsonObject["protocol"]!!.jsonPrimitive.content)

            val grpcStart = extractToolJson(
                callTool(server, "clapi_control_mock_server", buildJsonObject {
                    put("mockId", grpcId)
                    put("action", "start")
                })
            )
            val grpcPort = grpcStart["server"]!!.jsonObject["boundPort"]!!.jsonPrimitive.int
            assertEquals("127.0.0.1", grpcStart["server"]!!.jsonObject["boundHost"]!!.jsonPrimitive.content)

            // 5. Filter clapi_list_mock_servers by protocol
            val onlyGrpc = extractToolJson(
                callTool(server, "clapi_list_mock_servers", buildJsonObject { put("protocol", "grpc") })
            )
            assertEquals(1, onlyGrpc["servers"]!!.jsonArray.size)
            assertEquals(grpcId, onlyGrpc["servers"]!!.jsonArray.first().jsonObject["id"]!!.jsonPrimitive.content)

            val onlyGraphql = extractToolJson(
                callTool(server, "clapi_list_mock_servers", buildJsonObject { put("protocol", "graphql") })
            )
            assertEquals(1, onlyGraphql["servers"]!!.jsonArray.size)
            assertEquals(gqlId, onlyGraphql["servers"]!!.jsonArray.first().jsonObject["id"]!!.jsonPrimitive.content)

            // 6. Invoke live gRPC mock via NettyDynamicGrpcClient + send sensitive metadata
            val tempProto = File.createTempFile("clapi_mcp_greeter_", ".proto").apply {
                deleteOnExit()
                writeText(
                    """
                    syntax = "proto3";
                    package demo;
                    service Greeter {
                      rpc SayHello (HelloReq) returns (HelloReply);
                      rpc SayBye (HelloReq) returns (HelloReply);
                    }
                    message HelloReq {
                      string name = 1;
                    }
                    message HelloReply {
                      string message = 1;
                    }
                    """.trimIndent()
                )
            }
            val helloCall = grpcClient.executeUnary(
                GrpcCallRequest(
                    requestId = "mcp-grpc-1",
                    host = "127.0.0.1",
                    port = grpcPort,
                    useTls = false,
                    protoFilePath = tempProto.absolutePath,
                    fullMethodName = "demo.Greeter/SayHello",
                    jsonPayload = """{"name":"Agent"}""",
                    metadata = listOf("authorization" to "Bearer grpc-secret-token"),
                )
            )
            assertEquals(0, helloCall.statusCode, "Expected gRPC OK (0), got ${helloCall.statusCode}: ${helloCall.errorMessage}")
            assertTrue(helloCall.responseJson.orEmpty().contains("Hello Agent"))

            val byeMiss = grpcClient.executeUnary(
                GrpcCallRequest(
                    requestId = "mcp-grpc-2",
                    host = "127.0.0.1",
                    port = grpcPort,
                    useTls = false,
                    protoFilePath = tempProto.absolutePath,
                    fullMethodName = "demo.Greeter/SayBye",
                    jsonPayload = """{"name":"Agent"}""",
                    metadata = listOf("authorization" to "Bearer grpc-secret-token"),
                )
            )
            assertEquals(12, byeMiss.statusCode, "Expected gRPC UNIMPLEMENTED (12), got ${byeMiss.statusCode}")

            // 7. Traffic inspection redacts sensitive metadata & reports trailers and gRPC status label
            val grpcTrafficRaw = callTool(
                server,
                "clapi_get_mock_traffic",
                buildJsonObject { put("mockId", grpcId) },
            )["content"]!!.jsonArray.first().jsonObject["text"]!!.jsonPrimitive.content
            assertFalse(grpcTrafficRaw.contains("grpc-secret-token"), "gRPC authorization metadata must be redacted")
            val grpcTraffic = json.parseToJsonElement(grpcTrafficRaw).jsonObject
            assertTrue(grpcTraffic["returnedCount"]!!.jsonPrimitive.int >= 2)
            assertTrue(
                grpcTraffic["entries"]!!.jsonArray.any {
                    it.jsonObject["protocol"]?.jsonPrimitive?.content == "grpc" &&
                        it.jsonObject["responseStatusLabel"]?.jsonPrimitive?.content == "UNIMPLEMENTED"
                }
            )

            // 8. Patch SayBye method via clapi_patch_mock_route -> hot-reloads live
            val grpcPatch = extractToolJson(
                callTool(
                    server,
                    "clapi_patch_mock_route",
                    buildJsonObject {
                        put("mockId", grpcId)
                        put("action", "upsert")
                        put("grpcMethod", buildJsonObject {
                            put("id", "say-bye")
                            put("service", "demo.Greeter")
                            put("method", "SayBye")
                            put("response", buildJsonObject {
                                put("status", "OK")
                                put("body", """{"message":"Bye {{req.body.name}}"}""")
                            })
                        })
                    },
                )
            )
            assertTrue(grpcPatch["valid"]!!.jsonPrimitive.boolean)
            assertTrue(grpcPatch["hotReloaded"]!!.jsonPrimitive.boolean)

            val byeFixed = grpcClient.executeUnary(
                GrpcCallRequest(
                    requestId = "mcp-grpc-3",
                    host = "127.0.0.1",
                    port = grpcPort,
                    useTls = false,
                    protoFilePath = tempProto.absolutePath,
                    fullMethodName = "demo.Greeter/SayBye",
                    jsonPayload = """{"name":"Agent"}""",
                )
            )
            assertEquals(0, byeFixed.statusCode, "Expected gRPC OK (0), got ${byeFixed.statusCode}: ${byeFixed.errorMessage}")
            assertTrue(byeFixed.responseJson.orEmpty().contains("Bye Agent"))

            // 9. Protocol-aware mock_unmatched_traffic prompt mentions grpcMethod for gRPC mocks
            val grpcPromptReq = buildJsonObject {
                put("jsonrpc", "2.0")
                put("id", 9)
                put("method", "prompts/get")
                put("params", buildJsonObject {
                    put("name", "mock_unmatched_traffic")
                    put("arguments", buildJsonObject { put("mockId", grpcId) })
                })
            }
            val grpcPromptResp = assertNotNull(server.handleJsonRpc(grpcPromptReq.toString()))
            val grpcPromptText = grpcPromptResp["result"]!!.jsonObject["messages"]!!.jsonArray
                .first().jsonObject["content"]!!.jsonObject["text"]!!.jsonPrimitive.content
            assertTrue(grpcPromptText.contains("grpcMethod"))
            assertFalse(grpcPromptText.contains("grpc-secret-token"))
        } finally {
            backend.mockServerManager.stopAll()
        }
    }
}

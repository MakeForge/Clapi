package io.github.makeforge.clapi.mcp.server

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
}

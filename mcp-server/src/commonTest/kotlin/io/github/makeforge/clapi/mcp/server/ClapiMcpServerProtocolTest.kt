package io.github.makeforge.clapi.mcp.server

import io.github.makeforge.clapi.core.model.ClapiVersion
import io.github.makeforge.clapi.core.model.McpGetPromptResult
import io.github.makeforge.clapi.core.model.McpInitializeParams
import io.github.makeforge.clapi.core.model.McpInitializeResult
import io.github.makeforge.clapi.core.model.McpListPromptsResult
import io.github.makeforge.clapi.core.model.McpListResourceTemplatesResult
import io.github.makeforge.clapi.core.model.McpListResourcesResult
import io.github.makeforge.clapi.core.model.McpListToolsResult
import io.github.makeforge.clapi.mcp.server.backend.HeadlessWorkspaceBackend
import io.github.makeforge.clapi.mcp.server.backend.ManageCollectionInput
import io.github.makeforge.clapi.mcp.server.backend.UpsertRequestInput
import io.github.makeforge.clapi.mcp.server.transport.KtorMcpServerHost
import io.github.makeforge.clapi.mcp.server.transport.StdioMcpServerRunner
import io.github.makeforge.clapi.mcp.server.transport.installClapiMcpRoutes
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.server.routing.routing
import io.ktor.server.testing.testApplication
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URI
import java.nio.charset.StandardCharsets
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class ClapiMcpServerProtocolTest {

    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun `exposes all 29 tools 7 static resources 8 resource templates and 5 prompts`() = runTest {
        val backend = HeadlessWorkspaceBackend()
        backend.manageCollection(ManageCollectionInput(action = "create", name = "Demo"))
        val req = backend.upsertRequest(
            UpsertRequestInput(
                parentId = "Demo",
                name = "Get Users",
                kind = "http",
                method = "GET",
                url = "https://api.example.com/users",
            )
        )
        val server = ClapiMcpServer(backend = backend)

        // 1. Initialize
        val initResp = server.handleJsonRpc(
            """{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-06-18"}}"""
        )
        val initRes = json.decodeFromJsonElement(McpInitializeResult.serializer(), initResp!!["result"]!!)
        assertEquals("2025-06-18", initRes.protocolVersion)
        assertNotNull(initRes.capabilities.tools)
        assertNotNull(initRes.capabilities.resources)
        assertNotNull(initRes.capabilities.prompts)

        // 2. Tools list (29 tools including 8 mock server tools and clapi_docs)
        val toolsResp = server.handleJsonRpc("""{"jsonrpc":"2.0","id":2,"method":"tools/list"}""")
        val toolsRes = json.decodeFromJsonElement(McpListToolsResult.serializer(), toolsResp!!["result"]!!)
        assertEquals(29, toolsRes.tools.size)

        // 3. Static resources & templates
        val resResp = server.handleJsonRpc("""{"jsonrpc":"2.0","id":3,"method":"resources/list"}""")
        val resList = json.decodeFromJsonElement(McpListResourcesResult.serializer(), resResp!!["result"]!!)
        assertEquals(7, resList.resources.size)

        val tplResp = server.handleJsonRpc("""{"jsonrpc":"2.0","id":4,"method":"resources/templates/list"}""")
        val tplList = json.decodeFromJsonElement(McpListResourceTemplatesResult.serializer(), tplResp!!["result"]!!)
        assertEquals(8, tplList.resourceTemplates.size)

        // 4. Prompts list & get
        val promptsResp = server.handleJsonRpc("""{"jsonrpc":"2.0","id":5,"method":"prompts/list"}""")
        val promptsList = json.decodeFromJsonElement(McpListPromptsResult.serializer(), promptsResp!!["result"]!!)
        assertEquals(5, promptsList.prompts.size)

        for (promptName in listOf("debug_api_failure", "generate_api_tests")) {
            val getPromptResp = server.handleJsonRpc(
                buildJsonObject {
                    put("jsonrpc", "2.0")
                    put("id", 6)
                    put("method", "prompts/get")
                    put("params", buildJsonObject {
                        put("name", promptName)
                        put("arguments", buildJsonObject {
                            put("requestId", req.id)
                        })
                    })
                }.toString()
            )
            val promptResult = json.decodeFromJsonElement(McpGetPromptResult.serializer(), getPromptResp!!["result"]!!)
            assertTrue(promptResult.messages.isNotEmpty())
            assertTrue(promptResult.messages.first().content.text!!.contains("Get Users"))
        }

        val curlPromptResp = server.handleJsonRpc(
            buildJsonObject {
                put("jsonrpc", "2.0")
                put("id", 7)
                put("method", "prompts/get")
                put("params", buildJsonObject {
                    put("name", "curl_to_clapi_request")
                    put("arguments", buildJsonObject {
                        put("curlCommand", "curl -X POST https://api.example.com/items -d '{\"a\":1}'")
                        put("targetCollection", "Demo")
                    })
                })
            }.toString()
        )
        val curlPrompt = json.decodeFromJsonElement(McpGetPromptResult.serializer(), curlPromptResp!!["result"]!!)
        assertTrue(curlPrompt.messages.first().content.text!!.contains("clapi_upsert_request"))
    }

    @Test
    fun `stdio stream loop frames newline delimited JSON-RPC cleanly`() = runTest {
        val backend = HeadlessWorkspaceBackend()
        val server = ClapiMcpServer(backend = backend)

        val inputLines = listOf(
            """{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-06-18"}}""",
            """{"jsonrpc":"2.0","method":"notifications/initialized"}""",
            """{"jsonrpc":"2.0","id":2,"method":"ping"}""",
        ).joinToString("\n") + "\n"

        val input = ByteArrayInputStream(inputLines.toByteArray(StandardCharsets.UTF_8))
        val output = ByteArrayOutputStream()

        StdioMcpServerRunner.runStreamLoop(input, output, server)

        val outLines = output.toString(StandardCharsets.UTF_8.name())
            .lines()
            .filter { it.isNotBlank() }
        // Only 2 responses (notification produces no response line)
        assertEquals(2, outLines.size)
        val line1 = json.parseToJsonElement(outLines[0]).jsonObject
        val line2 = json.parseToJsonElement(outLines[1]).jsonObject
        assertNotNull(line1["result"])
        assertNotNull(line2["result"])
    }

    @Test
    fun `Ktor MCP route supports Streamable HTTP session lifecycle`() = testApplication {
        val backend = HeadlessWorkspaceBackend()
        val mcpServer = ClapiMcpServer(backend = backend)
        application {
            routing {
                installClapiMcpRoutes(mcpServer)
            }
        }

        // 1. Initialize and receive Mcp-Session-Id header
        val initHttpResp = client.post("/mcp") {
            contentType(ContentType.Application.Json)
            setBody("""{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-06-18"}}""")
        }
        assertEquals(HttpStatusCode.OK, initHttpResp.status)
        val sessionId = initHttpResp.headers["Mcp-Session-Id"]
        assertNotNull(sessionId)

        // 2. Notification returns 202 Accepted
        val notifResp = client.post("/mcp") {
            header("Mcp-Session-Id", sessionId)
            contentType(ContentType.Application.Json)
            setBody("""{"jsonrpc":"2.0","method":"notifications/initialized"}""")
        }
        assertEquals(HttpStatusCode.Accepted, notifResp.status)

        // 3. Call tools/list within session
        val toolsHttpResp = client.post("/mcp") {
            header("Mcp-Session-Id", sessionId)
            contentType(ContentType.Application.Json)
            setBody("""{"jsonrpc":"2.0","id":2,"method":"tools/list"}""")
        }
        assertEquals(HttpStatusCode.OK, toolsHttpResp.status)
        assertTrue(toolsHttpResp.bodyAsText().contains("clapi_execute_request"))

        // 4. Delete session
        val delResp = client.delete("/mcp") {
            header("Mcp-Session-Id", sessionId)
        }
        assertEquals(HttpStatusCode.NoContent, delResp.status)

        // Subsequent call with deleted session returns 404
        val afterDelResp = client.post("/mcp") {
            header("Mcp-Session-Id", sessionId)
            contentType(ContentType.Application.Json)
            setBody("""{"jsonrpc":"2.0","id":3,"method":"ping"}""")
        }
        assertEquals(HttpStatusCode.NotFound, afterDelResp.status)
    }

    @Test
    fun `negotiates 2025-03-26 protocol version when requested by Streamable HTTP clients`() = runTest {
        val server = ClapiMcpServer(backend = HeadlessWorkspaceBackend())
        val resp = server.handleJsonRpc(
            """{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-03-26"}}"""
        )
        val initRes = json.decodeFromJsonElement(McpInitializeResult.serializer(), resp!!["result"]!!)
        assertEquals("2025-03-26", initRes.protocolVersion)
    }

    @Test
    fun `all tool inputSchemas define items on every array property for strict validators`() {
        val server = ClapiMcpServer(backend = HeadlessWorkspaceBackend())
        val violations = mutableListOf<String>()

        fun audit(toolName: String, element: JsonElement, path: String) {
            when (element) {
                is JsonObject -> {
                    val type = (element["type"] as? kotlinx.serialization.json.JsonPrimitive)?.content
                    if (type == "array" && element["items"] == null) {
                        violations.add("$toolName$path")
                    }
                    element.forEach { (k, v) -> audit(toolName, v, "$path.$k") }
                }
                is JsonArray -> element.forEachIndexed { idx, v -> audit(toolName, v, "$path[$idx]") }
                else -> Unit
            }
        }

        server.allTools().forEach { tool ->
            audit(tool.name, tool.inputSchema, "")
        }

        assertEquals(
            emptyList(),
            violations,
            "Every array property in MCP tool schemas must declare 'items', missing on: $violations",
        )
    }

    @Test
    fun `POST mcp supports JSON-RPC batch arrays and GET mcp flushes SSE headers immediately`() {
        val host = KtorMcpServerHost(
            mcpServer = ClapiMcpServer(backend = HeadlessWorkspaceBackend()),
            host = "127.0.0.1",
            requestedPort = 0,
        )
        host.start()
        try {
            // 1. Initialize with 2025-03-26
            val initConn = (URI.create(host.endpointUrl).toURL().openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                connectTimeout = 2000
                readTimeout = 2000
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("Accept", "application/json, text/event-stream")
                outputStream.use {
                    it.write(
                        """{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-03-26"}}"""
                            .toByteArray(StandardCharsets.UTF_8)
                    )
                }
            }
            assertEquals(200, initConn.responseCode)
            val sessionId = initConn.getHeaderField("Mcp-Session-Id")
            assertNotNull(sessionId)
            val initBody = initConn.inputStream.bufferedReader().readText()
            assertEquals("2025-03-26", json.parseToJsonElement(initBody).jsonObject["result"]!!.jsonObject["protocolVersion"]!!.jsonPrimitive.content)
            initConn.disconnect()

            // 2. GET /mcp must flush HTTP 200 + text/event-stream response headers immediately (not hang)
            val sseConn = (URI.create(host.endpointUrl).toURL().openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 2000
                readTimeout = 2000
                setRequestProperty("Accept", "text/event-stream")
                setRequestProperty("Mcp-Session-Id", sessionId)
            }
            try {
                assertEquals(200, sseConn.responseCode)
                assertTrue(
                    sseConn.contentType.orEmpty().startsWith("text/event-stream"),
                    "Expected text/event-stream content-type, got ${sseConn.contentType}",
                )
            } finally {
                sseConn.disconnect()
            }

            // 3. POST /mcp supports JSON-RPC batch array
            val batchConn = (URI.create(host.endpointUrl).toURL().openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                connectTimeout = 2000
                readTimeout = 2000
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("Accept", "application/json, text/event-stream")
                setRequestProperty("Mcp-Session-Id", sessionId)
                outputStream.use {
                    it.write(
                        """[{"jsonrpc":"2.0","id":10,"method":"ping"},{"jsonrpc":"2.0","method":"notifications/initialized"}]"""
                            .toByteArray(StandardCharsets.UTF_8)
                    )
                }
            }
            assertEquals(200, batchConn.responseCode)
            val batchJson = json.parseToJsonElement(batchConn.inputStream.bufferedReader().readText()).jsonArray
            assertEquals(1, batchJson.size)
            assertEquals("10", batchJson[0].jsonObject["id"]!!.jsonPrimitive.content)
            batchConn.disconnect()

            // 4. Stopping host while an SSE connection is open unbinds quickly and allows immediate rebind on the same port
            val boundPort = host.actualPort
            val activeSse = (URI.create(host.endpointUrl).toURL().openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 2000
                readTimeout = 5000
                setRequestProperty("Accept", "text/event-stream")
                setRequestProperty("Mcp-Session-Id", sessionId)
            }
            assertEquals(200, activeSse.responseCode)

            val stopStart = System.currentTimeMillis()
            host.stop()
            val stopElapsedMs = System.currentTimeMillis() - stopStart
            activeSse.disconnect()
            assertTrue(stopElapsedMs < 900, "Expected host.stop() to close SSE streams promptly, took ${stopElapsedMs}ms")

            val rebindHost = KtorMcpServerHost(
                mcpServer = ClapiMcpServer(backend = HeadlessWorkspaceBackend()),
                host = "127.0.0.1",
                requestedPort = boundPort,
            )
            try {
                rebindHost.start()
                assertEquals(boundPort, rebindHost.actualPort)
                assertEquals("http://127.0.0.1:$boundPort/mcp", rebindHost.endpointUrl)
                assertEquals("http://127.0.0.1:$boundPort/mcp/sse", rebindHost.legacySseUrl)
            } finally {
                rebindHost.stop()
            }
        } finally {
            host.stop()
        }
    }

    @Test
    fun `Headless MCP readiness log messages include transport address storage and pid`() {
        val httpMsg = StdioMcpServerRunner.formatHttpReadyMessage(
            endpointUrl = "http://127.0.0.1:3333/mcp",
            legacySseUrl = "http://127.0.0.1:3333/mcp/sse",
            storageDir = "/tmp/clapi-workspace",
            pid = 4242L,
        )
        assertTrue(httpMsg.contains("ready"))
        assertTrue(httpMsg.contains("http://127.0.0.1:3333/mcp"))
        assertTrue(httpMsg.contains("http://127.0.0.1:3333/mcp/sse"))
        assertTrue(httpMsg.contains("/tmp/clapi-workspace"))
        assertTrue(httpMsg.contains("4242"))

        val stdioMsg = StdioMcpServerRunner.formatStdioReadyMessage(
            storageDir = "/tmp/clapi-workspace",
            pid = 4242L,
        )
        assertTrue(stdioMsg.contains("ready"))
        assertTrue(stdioMsg.contains("stdio"))
        assertTrue(stdioMsg.contains("/tmp/clapi-workspace"))
        assertTrue(stdioMsg.contains("4242"))
    }

    @Test
    fun `MCP server and client default versions track build appVersion`() = runTest {
        val server = ClapiMcpServer(backend = HeadlessWorkspaceBackend())
        val resp = server.handleJsonRpc("""{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-06-18"}}""")
        assertNotNull(resp)
        val serverVersion = resp["result"]!!.jsonObject["serverInfo"]!!.jsonObject["version"]!!.jsonPrimitive.content
        assertEquals(ClapiVersion.APP_VERSION, serverVersion)
        assertEquals(ClapiVersion.APP_VERSION, McpInitializeParams().clientInfo.version)
        assertTrue(ClapiVersion.APP_VERSION != "1.19.0", "Expected build appVersion, not stale 1.19.0")
    }
}

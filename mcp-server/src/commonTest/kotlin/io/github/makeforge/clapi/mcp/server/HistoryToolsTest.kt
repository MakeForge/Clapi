// Modified by MakeForge (2026)
package io.github.makeforge.clapi.mcp.server

import io.github.makeforge.clapi.core.model.KeyValueEntry
import io.github.makeforge.clapi.core.model.RequestDefinition
import io.github.makeforge.clapi.core.model.ResponseDefinition
import io.github.makeforge.clapi.core.model.ResponseMetrics
import io.github.makeforge.clapi.core.network.ApiClient
import io.github.makeforge.clapi.core.network.NetworkEvent
import io.github.makeforge.clapi.core.network.VariableResolver
import io.github.makeforge.clapi.mcp.server.backend.ExecuteRequestInput
import io.github.makeforge.clapi.mcp.server.backend.HeadlessWorkspaceBackend
import io.github.makeforge.clapi.mcp.server.backend.HistoryInspectResultDto
import io.github.makeforge.clapi.mcp.server.backend.HistoryListResultDto
import io.github.makeforge.clapi.mcp.server.backend.ManageCollectionInput
import io.github.makeforge.clapi.mcp.server.backend.SanitizedAuthDto
import io.github.makeforge.clapi.mcp.server.backend.SetVariableInput
import io.github.makeforge.clapi.mcp.server.backend.UpsertRequestInput
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class HistoryToolsTest {

    private val json = Json { ignoreUnknownKeys = true }

    private class FakeApiClient(
        private val handler: (RequestDefinition, List<Map<String, String>>) -> ResponseDefinition,
    ) : ApiClient {
        override fun execute(
            request: RequestDefinition,
            variableLayers: List<Map<String, String>>,
        ): Flow<NetworkEvent> = flow {
            emit(NetworkEvent.Started(request.id, 1000L))
            emit(NetworkEvent.Success(handler(request, variableLayers)))
        }
    }

    private suspend fun callTool(
        server: ClapiMcpServer,
        name: String,
        args: JsonObject,
    ): JsonObject {
        val req = buildJsonObject {
            put("jsonrpc", "2.0")
            put("id", 1)
            put("method", "tools/call")
            put("params", buildJsonObject {
                put("name", name)
                put("arguments", args)
            })
        }
        return server.handleJsonRpcPayload(req.toString())!!.jsonObject
    }

    @Test
    fun listsFiltersAndInspectsSanitizedHistoryViaMcpToolsAndResources() = runTest {
        val secretToken = "top-secret-bearer-token-xyz"
        var callCounter = 0

        val fakeClient = FakeApiClient { req, layers ->
            callCounter++
            val resolvedUrl = VariableResolver.resolve(req.url, layers, removeUnresolved = false)
            if (resolvedUrl.endsWith("/fail")) {
                ResponseDefinition(
                    requestId = req.id,
                    statusCode = 500,
                    statusText = "Internal Server Error",
                    headers = listOf(KeyValueEntry("Content-Type", "application/json")),
                    cookies = emptyList(),
                    bodyText = """{"error":"boom","leaked":"$secretToken"}""",
                    contentType = "application/json",
                    executedAtEpochMillis = 1_700_000_000_000L + callCounter * 1000L,
                    metrics = ResponseMetrics(500, 35L, 48L),
                )
            } else {
                val payload = """{"run":$callCounter,"items":[{"id":10,"label":"alpha"},{"id":20,"label":"beta"}],"echo":"$secretToken"}"""
                ResponseDefinition(
                    requestId = req.id,
                    statusCode = 200,
                    statusText = "OK",
                    headers = listOf(
                        KeyValueEntry("Content-Type", "application/json"),
                        KeyValueEntry("Set-Cookie", "sid=$secretToken"),
                    ),
                    cookies = emptyList(),
                    bodyText = payload,
                    contentType = "application/json",
                    executedAtEpochMillis = 1_700_000_000_000L + callCounter * 1000L,
                    metrics = ResponseMetrics(200, 22L, payload.encodeToByteArray().size.toLong()),
                )
            }
        }

        val backend = HeadlessWorkspaceBackend(baseDirectory = null, apiClient = fakeClient)
        val server = ClapiMcpServer(backend = backend)

        // Verify tools and resources are registered
        val toolNames = server.allTools().map { it.name }
        assertTrue("clapi_list_history" in toolNames)
        assertTrue("clapi_inspect_history" in toolNames)

        val col = backend.manageCollection(ManageCollectionInput(action = "create", name = "Orders API"))
        backend.setVariable(
            SetVariableInput(
                scope = "global",
                key = "apiToken",
                kind = "secret",
                value = secretToken,
            ),
        )
        val okReq = backend.upsertRequest(
            UpsertRequestInput(
                parentId = col.id,
                name = "Get Orders",
                method = "GET",
                url = "https://api.example.com/orders",
                auth = SanitizedAuthDto(type = "BEARER", token = secretToken),
            ),
        )
        val failReq = backend.upsertRequest(
            UpsertRequestInput(
                parentId = col.id,
                name = "Broken Endpoint",
                method = "POST",
                url = "https://api.example.com/fail",
            ),
        )

        val exec1 = backend.executeRequest(ExecuteRequestInput(requestId = okReq.id))
        val exec2 = backend.executeRequest(ExecuteRequestInput(requestId = okReq.id))
        val exec3 = backend.executeRequest(ExecuteRequestInput(requestId = failReq.id))
        assertNotNull(exec1.executionId)
        assertNotNull(exec2.executionId)
        assertNotNull(exec3.executionId)

        // 1. List all history via MCP tool
        val listResp = callTool(server, "clapi_list_history", buildJsonObject { put("limit", 10) })
        val listText = listResp["result"]!!.jsonObject["content"]!!.jsonArray[0].jsonObject["text"]!!.jsonPrimitive.content
        assertFalse(listText.contains(secretToken), "Raw secret leaked in clapi_list_history")
        val listDto = json.decodeFromString(HistoryListResultDto.serializer(), listText)
        assertEquals(3, listDto.totalCount)
        assertEquals(exec3.executionId, listDto.entries[0].executionId)
        assertEquals(exec2.executionId, listDto.entries[1].executionId)
        assertEquals(exec1.executionId, listDto.entries[2].executionId)

        // 2. Filter by slashPath + statusCategory
        val filteredResp = callTool(
            server,
            "clapi_list_history",
            buildJsonObject {
                put("requestId", "Orders API/Get Orders")
                put("statusCategory", "2xx")
            },
        )
        val filteredText = filteredResp["result"]!!.jsonObject["content"]!!.jsonArray[0].jsonObject["text"]!!.jsonPrimitive.content
        val filteredDto = json.decodeFromString(HistoryListResultDto.serializer(), filteredText)
        assertEquals(2, filteredDto.totalCount)
        assertTrue(filteredDto.entries.all { it.originRequestId == okReq.id })

        val errResp = callTool(server, "clapi_list_history", buildJsonObject { put("statusCategory", "error") })
        val errText = errResp["result"]!!.jsonObject["content"]!!.jsonArray[0].jsonObject["text"]!!.jsonPrimitive.content
        val errDto = json.decodeFromString(HistoryListResultDto.serializer(), errText)
        assertEquals(1, errDto.totalCount)
        assertEquals(500, errDto.entries.single().statusCode)

        // 3. Inspect specific execution with JSONPath and verify zero-exfiltration
        val inspectResp = callTool(
            server,
            "clapi_inspect_history",
            buildJsonObject {
                put("executionId", exec2.executionId!!)
                put("jsonPath", "$.items[1].label")
            },
        )
        val inspectText = inspectResp["result"]!!.jsonObject["content"]!!.jsonArray[0].jsonObject["text"]!!.jsonPrimitive.content
        assertFalse(inspectText.contains(secretToken), "Raw secret leaked in clapi_inspect_history")
        val inspectDto = json.decodeFromString(HistoryInspectResultDto.serializer(), inspectText)
        assertEquals(exec2.executionId, inspectDto.executionId)
        assertEquals("beta", inspectDto.response?.bodyPreview)
        assertTrue(inspectDto.request!!.headers.any { it.key == "Authorization" && it.value == "Bearer ********" })
        assertTrue(inspectDto.response!!.headers.any { it.key == "Set-Cookie" && it.value == "********" })

        // 4. Inspect full body without jsonPath -> secret scrubbed
        val fullInspectResp = callTool(
            server,
            "clapi_inspect_history",
            buildJsonObject { put("executionId", exec3.executionId!!) },
        )
        val fullInspectText = fullInspectResp["result"]!!.jsonObject["content"]!!.jsonArray[0].jsonObject["text"]!!.jsonPrimitive.content
        assertFalse(fullInspectText.contains(secretToken))
        assertTrue(fullInspectText.contains("[REDACTED_SECRET]"))

        // 5. Unknown executionId returns structured tool error
        val missingResp = callTool(
            server,
            "clapi_inspect_history",
            buildJsonObject { put("executionId", "non-existent-id") },
        )
        assertTrue(missingResp["result"]!!.jsonObject["isError"]!!.jsonPrimitive.boolean)

        // 6. Read MCP resources clapi://history and clapi://history/{executionId}
        val resListReq = buildJsonObject {
            put("jsonrpc", "2.0")
            put("id", 2)
            put("method", "resources/read")
            put("params", buildJsonObject { put("uri", "clapi://history") })
        }
        val resListRaw = server.handleJsonRpcPayload(resListReq.toString())!!.jsonObject
        val resListText = resListRaw["result"]!!.jsonObject["contents"]!!.jsonArray[0].jsonObject["text"]!!.jsonPrimitive.content
        assertEquals(3, json.decodeFromString(HistoryListResultDto.serializer(), resListText).totalCount)

        val resItemReq = buildJsonObject {
            put("jsonrpc", "2.0")
            put("id", 3)
            put("method", "resources/read")
            put("params", buildJsonObject { put("uri", "clapi://history/${exec1.executionId}") })
        }
        val resItemRaw = server.handleJsonRpcPayload(resItemReq.toString())!!.jsonObject
        val resItemText = resItemRaw["result"]!!.jsonObject["contents"]!!.jsonArray[0].jsonObject["text"]!!.jsonPrimitive.content
        assertFalse(resItemText.contains(secretToken))
        assertEquals(exec1.executionId, json.decodeFromString(HistoryInspectResultDto.serializer(), resItemText).executionId)
    }
}

package io.github.makeforge.clapi.ui.shared.mcp.server

import io.github.makeforge.clapi.core.model.BodyType
import io.github.makeforge.clapi.core.model.HttpMethodType
import io.github.makeforge.clapi.core.model.KeyValueEntry
import io.github.makeforge.clapi.core.model.RequestDefinition
import io.github.makeforge.clapi.core.model.RequestKind
import io.github.makeforge.clapi.core.model.ResponseDefinition
import io.github.makeforge.clapi.core.model.ResponseMetrics
import io.github.makeforge.clapi.core.network.ApiClient
import io.github.makeforge.clapi.core.network.NetworkEvent
import io.github.makeforge.clapi.core.storage.opencollection.DefaultCanonicalCollectionRepository
import io.github.makeforge.clapi.mcp.server.backend.ExecuteRequestInput
import io.github.makeforge.clapi.mcp.server.backend.MASKED_SECRET_PLACEHOLDER
import io.github.makeforge.clapi.mcp.server.backend.ManageCollectionInput
import io.github.makeforge.clapi.mcp.server.backend.ManageFolderInput
import io.github.makeforge.clapi.mcp.server.backend.RunTestSuiteInput
import io.github.makeforge.clapi.mcp.server.backend.SanitizedKeyValueDto
import io.github.makeforge.clapi.mcp.server.backend.SetVariableInput
import io.github.makeforge.clapi.mcp.server.backend.UpsertEnvironmentInput
import io.github.makeforge.clapi.mcp.server.backend.UpsertRequestInput
import io.github.makeforge.clapi.ui.shared.persistence.WorkspaceRepository
import io.github.makeforge.clapi.ui.shared.state.AppState
import io.github.makeforge.clapi.ui.shared.state.CollectionNode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.runTest
import java.net.InetAddress
import java.net.ServerSocket
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AppStateWorkspaceBackendTest {

    @Test
    fun `synchronizes MCP mutations bidirectionally with live AppState`() = runTest {
        val tempDir = Files.createTempDirectory("clapi-appstate-mcp-test").toFile()
        val previousRepo = WorkspaceRepository.canonicalRepository
        try {
            WorkspaceRepository.canonicalRepository = DefaultCanonicalCollectionRepository(baseDirectory = tempDir.absolutePath)
            val appState = AppState(openDefaultTab = false)
            appState.collections.clear()
            appState.environments.clear()
            appState.globalVariables.clear()

            // 1. Add a collection directly in AppState (simulating UI creation)
            appState.collections.add(
                CollectionNode(
                    id = "ui-col-1",
                    name = "UI Created API",
                    isFolder = true,
                    kind = RequestKind.COLLECTION,
                )
            )
            WorkspaceRepository.save(appState)

            val backend = AppStateWorkspaceBackend(appState)

            // 2. MCP reads the UI-created collection
            val tree = backend.listTree()
            assertEquals(1, tree.size)
            assertEquals("UI Created API", tree.first().name)

            // 3. MCP creates a new collection, folder, request, environment, and variables
            backend.manageCollection(ManageCollectionInput(action = "create", name = "Agent Created API"))
            backend.manageFolder(ManageFolderInput(action = "create", parentId = "Agent Created API", name = "Users"))
            val createdReq = backend.upsertRequest(
                UpsertRequestInput(
                    parentId = "Agent Created API/Users",
                    name = "List Users",
                    kind = "http",
                    method = "GET",
                    url = "https://api.example.com/users",
                )
            )
            assertEquals("Agent Created API/Users/List Users", createdReq.slashPath)

            // 4. Verify live AppState immediately reflects the MCP-created collection, folder, and request
            assertEquals(2, appState.collections.size)
            val agentCol = appState.collections.first { it.name == "Agent Created API" }
            assertEquals(1, agentCol.children.size)
            assertEquals("Users", agentCol.children.first().name)
            assertEquals("List Users", agentCol.children.first().children.first().name)

            // 5. MCP creates and activates an environment and sets global & environment secret variables
            backend.upsertEnvironment(UpsertEnvironmentInput(name = "Staging", color = "#00FF00"))
            backend.setActiveEnvironment("Staging")
            assertEquals("Staging", appState.environments.getOrNull(appState.selectedEnvIndex)?.name)

            val secretVar = backend.setVariable(
                SetVariableInput(
                    scope = "environment",
                    target = "Staging",
                    key = "stagingSecret",
                    kind = "secret",
                    variableType = "string",
                    value = "top-secret-staging-key",
                )
            )
            assertEquals(MASKED_SECRET_PLACEHOLDER, secretVar.value)
            assertTrue(secretVar.isSet)

            val globalNumVar = backend.setVariable(
                SetVariableInput(
                    scope = "global",
                    key = "maxRetries",
                    kind = "regular",
                    variableType = "number",
                    value = "3",
                )
            )
            assertEquals("number", globalNumVar.variableType)
            assertTrue(appState.globalVariables.any { it.key == "maxRetries" && it.value == "3" })

            // 6. Verify EmbeddedMcpServerController start/stop lifecycle
            val controller = appState.embeddedMcpServerController
            assertFalse(controller.isRunning)
            val started = controller.start(port = 0)
            assertTrue(started)
            assertTrue(controller.isRunning)
            assertTrue(controller.activePort > 0)

            appState.disposeAndAwait()
            assertFalse(controller.isRunning)
        } finally {
            WorkspaceRepository.canonicalRepository = previousRepo
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun `embedded MCP server retries bind when previous owner releases port shortly after startup`() = runTest {
        val blocker = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))
        val port = blocker.localPort
        val appState = AppState(openDefaultTab = false)
        val controller = appState.embeddedMcpServerController
        val releaser = Thread {
            Thread.sleep(180)
            runCatching { blocker.close() }
        }
        try {
            releaser.start()
            val started = controller.start(port = port, maxBindAttempts = 8, bindRetryDelayMs = 80L)
            assertTrue(started, "Expected bind retry to succeed once blocker closed, lastError=${controller.lastError}")
            assertTrue(controller.isRunning)
            assertEquals(port, controller.activePort)
            assertNull(controller.lastError)
        } finally {
            runCatching { blocker.close() }
            releaser.join(2000)
            appState.disposeAndAwait()
        }
    }

    @Test
    fun `refreshes open tabs on MCP edits, closes deleted tabs, and preserves unrelated dirty drafts`() = runTest {
        val tempDir = Files.createTempDirectory("clapi-appstate-mcp-tabs-test").toFile()
        val previousRepo = WorkspaceRepository.canonicalRepository
        val appState = AppState(openDefaultTab = false)
        try {
            WorkspaceRepository.canonicalRepository = DefaultCanonicalCollectionRepository(baseDirectory = tempDir.absolutePath)
            appState.collections.clear()
            appState.environments.clear()
            appState.globalVariables.clear()

            val backend = AppStateWorkspaceBackend(appState)
            val createdCol = backend.manageCollection(ManageCollectionInput(action = "create", name = "Live Sync API"))
            // Creating a collection automatically opens and focuses its collection tab
            assertEquals(createdCol.id, appState.activeTab?.id)
            assertEquals(RequestKind.COLLECTION, appState.activeTab?.kind)
            assertEquals(true, appState.collectionExpandedState[createdCol.id])

            val reqA = backend.upsertRequest(
                UpsertRequestInput(
                    parentId = "Live Sync API",
                    name = "Get Items",
                    kind = "http",
                    method = "GET",
                    url = "https://api.example.com/v1/items",
                )
            )
            // Creating reqA automatically opens and focuses its request tab
            assertEquals(reqA.id, appState.activeTab?.id)

            val reqB = backend.upsertRequest(
                UpsertRequestInput(
                    parentId = "Live Sync API",
                    name = "Other Request",
                    kind = "http",
                    method = "GET",
                    url = "https://api.example.com/v1/other",
                )
            )
            assertEquals(reqB.id, appState.activeTab?.id)

            // Make reqB dirty (unsaved user draft)
            val tabA = appState.openTabs.first { it.id == reqA.id }
            val tabB = appState.openTabs.first { it.id == reqB.id }
            tabB.url = "https://draft.example.com/unsaved"
            tabB.recomputeDirty()
            assertTrue(tabB.isDirty)

            // MCP updates reqA -> refreshes and focuses tabA
            backend.upsertRequest(
                UpsertRequestInput(
                    requestId = reqA.id,
                    name = "Create Item",
                    kind = "http",
                    method = "POST",
                    url = "https://api.example.com/v2/items",
                    headers = listOf(SanitizedKeyValueDto(key = "X-Trace", value = "mcp-live")),
                    bodyType = "JSON",
                    bodyContent = """{"title":"from-mcp"}""",
                    testScript = """clapi.test("ok", () => clapi.expect(clapi.response.code).to.equal(201));""",
                )
            )

            // Open tabA reflects all MCP updates live, is focused, and stays clean
            assertEquals(reqA.id, appState.activeTab?.id)
            assertEquals("Create Item", tabA.name)
            assertEquals(HttpMethodType.POST, tabA.method)
            assertEquals("https://api.example.com/v2/items", tabA.url)
            assertEquals(BodyType.JSON, tabA.bodyType)
            assertEquals("""{"title":"from-mcp"}""", tabA.bodyContent)
            assertTrue(tabA.headers.any { it.key == "X-Trace" && it.value == "mcp-live" })
            assertTrue(tabA.testScript.contains("clapi.test"))
            assertFalse(tabA.isDirty)

            // Unrelated dirty draft tabB was NOT clobbered
            assertEquals("https://draft.example.com/unsaved", tabB.url)
            assertTrue(tabB.isDirty)

            // MCP deletes reqA -> open tabA is closed automatically while tabB remains open
            backend.deleteRequest(reqA.id, confirm = true)
            assertFalse(appState.openTabs.any { it.id == reqA.id })
            assertTrue(appState.openTabs.any { it.id == reqB.id })
        } finally {
            appState.disposeAndAwait()
            WorkspaceRepository.canonicalRepository = previousRepo
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun `reflects MCP executeRequest and runTestSuite live in open tabs, history, network logs, console, and test results`() = runTest {
        val tempDir = Files.createTempDirectory("clapi-appstate-mcp-exec-test").toFile()
        val previousRepo = WorkspaceRepository.canonicalRepository
        val appState = AppState(openDefaultTab = false)
        val largeBody = """{"payload":"${"x".repeat(6000)}"}"""
        val fakeClient = object : ApiClient {
            override fun execute(
                request: RequestDefinition,
                variableLayers: List<Map<String, String>>,
            ): Flow<NetworkEvent> = flow {
                emit(
                    NetworkEvent.Success(
                        ResponseDefinition(
                            requestId = request.id,
                            statusCode = 200,
                            statusText = "OK",
                            headers = listOf(KeyValueEntry("Content-Type", "application/json")),
                            cookies = emptyList(),
                            bodyText = largeBody,
                            contentType = "application/json",
                            executedAtEpochMillis = 123456789L,
                            metrics = ResponseMetrics(
                                statusCode = 200,
                                responseTimeMs = 42L,
                                responseSizeBytes = largeBody.length.toLong(),
                            ),
                        )
                    )
                )
            }
        }
        try {
            WorkspaceRepository.canonicalRepository = DefaultCanonicalCollectionRepository(baseDirectory = tempDir.absolutePath)
            appState.collections.clear()
            appState.environments.clear()
            appState.globalVariables.clear()

            val backend = AppStateWorkspaceBackend(appState, apiClient = fakeClient)
            backend.manageCollection(ManageCollectionInput(action = "create", name = "Exec API"))
            val reqOpen = backend.upsertRequest(
                UpsertRequestInput(
                    parentId = "Exec API",
                    name = "Open Req",
                    kind = "http",
                    method = "GET",
                    url = "https://api.example.com/open",
                    testScript = """
                        console.log("mcp-open-log");
                        clapi.test("status 200", function() {
                            clapi.expect(clapi.response.code).to.equal(200);
                        });
                    """.trimIndent(),
                )
            )
            val reqClosed = backend.upsertRequest(
                UpsertRequestInput(
                    parentId = "Exec API",
                    name = "Closed Req",
                    kind = "http",
                    method = "GET",
                    url = "https://api.example.com/closed",
                    testScript = """
                        clapi.test("closed status 200", function() {
                            clapi.expect(clapi.response.code).to.equal(200);
                        });
                    """.trimIndent(),
                )
            )

            // Both created requests were auto-opened; close reqClosed to verify executeRequest re-opens & focuses it
            val openTab = appState.openTabs.first { it.id == reqOpen.id }
            appState.closeTabsByIds(listOf(reqClosed.id))
            assertFalse(appState.openTabs.any { it.id == reqClosed.id })
            assertNull(openTab.response)

            // 1. Execute reqOpen via MCP (with small maxBodyLength to prove UI still gets the FULL body!)
            val execRes = backend.executeRequest(
                ExecuteRequestInput(requestId = reqOpen.id, maxBodyLength = 512)
            )
            assertEquals(200, execRes.statusCode)
            assertTrue(execRes._truncated)

            // Open tab is focused, not loading, and gets FULL response body, headers, metrics, and test results
            assertEquals(reqOpen.id, appState.activeTab?.id)
            assertFalse(openTab.isLoading)
            val uiResponse = assertNotNull(openTab.response)
            assertEquals(200, uiResponse.statusCode)
            assertEquals(largeBody, uiResponse.bodyText)
            assertEquals(42L, uiResponse.metrics.responseTimeMs)
            assertEquals(1, openTab.testResults.size)
            assertEquals("status 200", openTab.testResults.first().name)
            assertTrue(openTab.testResults.first().passed)

            // History, Network Logs, and Console all recorded the execution
            assertTrue(appState.historyItems.any { it.requestId == reqOpen.id })
            assertTrue(appState.networkEventLogs.any { it.message.contains("[MCP] GET https://api.example.com/open") && it.message.contains("200") })
            assertTrue(appState.consoleLogs.any { it.message.contains("mcp-open-log") })

            // 2. Execute reqClosed (previously closed tab) via MCP -> auto-opens & focuses tab with live response
            backend.executeRequest(ExecuteRequestInput(requestId = reqClosed.id))
            assertEquals(reqClosed.id, appState.activeTab?.id)
            val reopenedClosedTab = appState.openTabs.first { it.id == reqClosed.id }
            assertFalse(reopenedClosedTab.isLoading)
            assertEquals(200, reopenedClosedTab.response?.statusCode)
            assertEquals(largeBody, reopenedClosedTab.response?.bodyText)
            assertTrue(reopenedClosedTab.testResults.any { it.name == "closed status 200" && it.passed })
            assertTrue(appState.historyItems.any { it.requestId == reqClosed.id })
            assertTrue(appState.networkEventLogs.any { it.message.contains("[MCP] GET https://api.example.com/closed") })

            // 3. Run test suite via MCP -> updates open tabs and aggregated standalone test results without opening closed tabs
            appState.closeTabsByIds(listOf(reqClosed.id))
            appState.networkEventLogs.clear()
            val suiteRes = backend.runTestSuite(RunTestSuiteInput(targetId = "Exec API"))
            assertEquals(2, suiteRes.totalRequests)
            assertEquals(2, suiteRes.passedRequests)
            assertFalse(appState.openTabs.any { it.id == reqClosed.id })
            assertTrue(appState.networkEventLogs.any { it.message.contains("[MCP Suite] Exec API: 2/2 requests passed") })
            val suiteStandalone = assertNotNull(appState.standaloneTestResultsTab)
            assertEquals(2, suiteStandalone.testResults.size)
            assertTrue(suiteStandalone.testResults.any { it.name == "[Open Req] status 200" })
            assertTrue(suiteStandalone.testResults.any { it.name == "[Closed Req] closed status 200" })
        } finally {
            appState.disposeAndAwait()
            WorkspaceRepository.canonicalRepository = previousRepo
            tempDir.deleteRecursively()
        }
    }
}

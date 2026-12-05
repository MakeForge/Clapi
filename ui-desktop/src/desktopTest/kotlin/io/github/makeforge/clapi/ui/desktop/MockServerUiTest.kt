package io.github.makeforge.clapi.ui.desktop

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import io.github.makeforge.clapi.core.model.mockserver.MockProtocol
import io.github.makeforge.clapi.core.network.grpc.GrpcCallRequest
import io.github.makeforge.clapi.core.network.grpc.NettyDynamicGrpcClient
import io.github.makeforge.clapi.core.storage.mockserver.DefaultMockServerRepository
import io.github.makeforge.clapi.core.storage.opencollection.DefaultCanonicalCollectionRepository
import io.github.makeforge.clapi.mcp.server.backend.UpsertMockServerInput
import io.github.makeforge.clapi.ui.shared.MainScreen
import io.github.makeforge.clapi.ui.shared.mcp.server.AppStateWorkspaceBackend
import io.github.makeforge.clapi.ui.shared.persistence.WorkspaceRepository
import io.github.makeforge.clapi.ui.shared.state.AppState
import io.github.makeforge.clapi.ui.shared.theme.ClapiTheme
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.net.HttpURLConnection
import java.net.URI
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class MockServerUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var tempDir: File
    private var previousCanonicalRepo = WorkspaceRepository.canonicalRepository
    private var state: AppState? = null

    @Before
    fun setUp() {
        tempDir = File.createTempFile("clapi_mock_ui_test_", "").apply {
            delete()
            mkdirs()
        }
        previousCanonicalRepo = WorkspaceRepository.canonicalRepository
        WorkspaceRepository.canonicalRepository = DefaultCanonicalCollectionRepository(baseDirectory = tempDir.absolutePath)
        WorkspaceRepository.mockServerRepository = DefaultMockServerRepository(baseDirectory = tempDir.absolutePath)
    }

    @After
    fun tearDown() {
        runCatching { state?.mockServerManager?.stopAll() }
        runCatching { state?.dispose() }
        WorkspaceRepository.canonicalRepository = previousCanonicalRepo
        tempDir.deleteRecursively()
    }

    @Test
    fun createStartInspectTrafficHotReloadAndClearFromUi() {
        val appState = AppState(openDefaultTab = false).also { state = it }
        appState.mockServersExpanded = true

        composeRule.setContent {
            ClapiTheme {
                MainScreen(appState)
            }
        }
        composeRule.waitForIdle()

        // 1. Create an HTTP mock server from the sidebar protocol menu
        composeRule.onNodeWithTag("sidebar-new-mock-server-button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("sidebar-new-mock-http").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            appState.mockServerManager.records.value.isNotEmpty() && appState.activeTab?.isMockServerTab == true
        }
        composeRule.waitForIdle()

        val record = appState.mockServerManager.records.value.first()
        val tab = appState.activeTab!!
        assertEquals(record.id, tab.mockServerId)

        composeRule.onNodeWithTag("mock-server-editor-${record.id}").assertIsDisplayed()
        composeRule.onNodeWithTag("mock-editor-validation-pill").assertIsDisplayed()
        composeRule.onNodeWithTag("mock-traffic-panel").assertIsDisplayed()

        // 2. Start the server via toolbar button
        composeRule.onNodeWithTag("mock-editor-start-stop-button").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            appState.mockServerManager.getRuntimeState(record.id).isRunning
        }
        composeRule.waitForIdle()

        val endpointUrl = appState.mockServerManager.getRuntimeState(record.id).endpointUrl
        assertNotNull(endpointUrl)
        composeRule.onNodeWithTag("mock-editor-endpoint-url").assertIsDisplayed()

        // 3. Hit matched /health and unmatched /missing routes
        val (healthStatus, healthBody) = httpGet("$endpointUrl/health")
        assertEquals(200, healthStatus)
        assertTrue(healthBody.contains("\"status\""))

        val (missingStatus, _) = httpGet("$endpointUrl/missing")
        assertEquals(404, missingStatus)

        composeRule.waitUntil(timeoutMillis = 5_000) {
            appState.mockServerManager.getTrafficSnapshot(record.id).size == 2
        }
        composeRule.waitForIdle()

        // Filter unmatched only -> shows 1 entry
        composeRule.onNodeWithTag("mock-traffic-filter-unmatched").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("/missing").assertIsDisplayed()

        // Clear traffic
        composeRule.onNodeWithTag("mock-traffic-clear-button").performClick()
        composeRule.waitUntil(timeoutMillis = 3_000) {
            appState.mockServerManager.getTrafficSnapshot(record.id).isEmpty()
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("mock-traffic-empty-state").assertIsDisplayed()

        // 4. Invalid YAML edit shows diagnostics & keeps running server serving last valid config
        composeRule.runOnIdle {
            tab.mockServerYamlDraft = """
                clapiMock: "1.0.0"
                info:
                  name: "Broken"
                routes:
                  - method: GET
                    path: /health
                    response:
                      status: 999
                      body: "nope"
            """.trimIndent()
            tab.isDirty = true
        }
        composeRule.waitUntil(timeoutMillis = 3_000) {
            runCatching {
                composeRule.onNodeWithTag("mock-editor-diagnostics-panel").assertIsDisplayed()
                true
            }.getOrDefault(false)
        }
        // Running server still serves previous valid /health!
        val (stillValidStatus, _) = httpGet("$endpointUrl/health")
        assertEquals(200, stillValidStatus)

        // 5. Fix YAML & click Apply & Save -> live hot-reload serves updated body!
        composeRule.runOnIdle {
            tab.mockServerYamlDraft = """
                clapiMock: "1.0.0"
                protocol: http
                info:
                  name: "Hot Reloaded Mock"
                server:
                  host: "127.0.0.1"
                  port: 0
                routes:
                  - id: health
                    method: GET
                    path: /health
                    response:
                      status: 200
                      body: '{"reloaded": true}'
            """.trimIndent()
            tab.isDirty = true
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("mock-editor-save-button").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            !tab.isDirty && appState.mockServerManager.findRecord(record.id)?.displayName == "Hot Reloaded Mock"
        }
        val (reloadedStatus, reloadedBody) = httpGet("$endpointUrl/health")
        assertEquals(200, reloadedStatus)
        assertTrue(reloadedBody.contains("reloaded"))

        // 6. Stop server via toolbar button
        composeRule.onNodeWithTag("mock-editor-start-stop-button").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            !appState.mockServerManager.getRuntimeState(record.id).isRunning
        }
    }

    @Test
    fun displaysNonLoopbackWarningAndExternalMcpUpdateConflictBanner() {
        val appState = AppState(openDefaultTab = false).also { state = it }
        val record = runBlocking { appState.mockServerManager.createFromStarter("Banner Mock") }
        appState.openMockServerTab(record.id)
        val tab = appState.activeTab!!

        composeRule.setContent {
            ClapiTheme {
                MainScreen(appState)
            }
        }
        composeRule.waitForIdle()

        // Non-loopback host triggers warning banner
        composeRule.runOnIdle {
            tab.mockServerYamlDraft = record.rawYaml.replace("127.0.0.1", "0.0.0.0")
            tab.isDirty = true
        }
        composeRule.waitUntil(timeoutMillis = 3_000) {
            runCatching {
                composeRule.onNodeWithTag("mock-editor-non-loopback-warning").assertIsDisplayed()
                true
            }.getOrDefault(false)
        }

        // External MCP update while dirty shows non-destructive conflict banner
        val backend = AppStateWorkspaceBackend(appState)
        val mcpYaml = """
            clapiMock: "1.0.0"
            protocol: http
            info:
              name: "MCP Updated Mock"
            server:
              host: "127.0.0.1"
              port: 0
            routes:
              - id: ping
                method: GET
                path: /ping
                response:
                  status: 200
                  body: '{"pong": true}'
        """.trimIndent()

        runBlocking {
            val res = backend.upsertMockServer(UpsertMockServerInput(yaml = mcpYaml, mockId = record.id))
            assertTrue(res.valid)
        }

        composeRule.waitUntil(timeoutMillis = 5_000) {
            runCatching {
                composeRule.onNodeWithTag("mock-editor-external-update-banner").assertIsDisplayed()
                true
            }.getOrDefault(false)
        }

        // Clicking Reload Latest replaces draft with MCP YAML and clears warning
        composeRule.onNodeWithTag("mock-editor-reload-latest-button").performClick()
        composeRule.waitForIdle()
        assertEquals(mcpYaml, tab.mockServerYamlDraft)
        assertTrue(!tab.isDirty)
    }

    @Test
    fun createStartInspectTrafficAndHotReloadGraphQlAndGrpcFromUi() {
        val appState = AppState(openDefaultTab = false).also { state = it }
        appState.mockServersExpanded = true

        composeRule.setContent {
            ClapiTheme {
                MainScreen(appState)
            }
        }
        composeRule.waitForIdle()

        // ── 1. Create GraphQL Mock Server from Sidebar protocol picker ──
        composeRule.onNodeWithTag("sidebar-new-mock-server-button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("sidebar-new-mock-graphql").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            appState.mockServerManager.records.value.any { it.protocol == MockProtocol.GRAPHQL } &&
                appState.activeTab?.mockServerProtocol == MockProtocol.GRAPHQL
        }
        composeRule.waitForIdle()

        val gqlRecord = appState.mockServerManager.records.value.first { it.protocol == MockProtocol.GRAPHQL }
        val gqlTab = appState.activeTab!!
        composeRule.onNodeWithTag("mock-server-protocol-badge-${gqlRecord.id}", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("mock-editor-protocol-badge").assertIsDisplayed()

        // Start GraphQL mock
        composeRule.onNodeWithTag("mock-editor-start-stop-button").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            appState.mockServerManager.getRuntimeState(gqlRecord.id).isRunning
        }
        composeRule.waitForIdle()

        val gqlEndpoint = appState.mockServerManager.getRuntimeState(gqlRecord.id).endpointUrl!!
        val (gqlStatus, gqlBody) = httpPostJson(
            gqlEndpoint,
            """{"operationName":"GetUser","query":"query GetUser(${'$'}id: ID!) { user(id: ${'$'}id) { id name } }","variables":{"id":"99"}}""",
        )
        assertEquals(200, gqlStatus)
        assertTrue(gqlBody.contains("99"), "Expected echoed GraphQL id in: $gqlBody")

        composeRule.waitUntil(timeoutMillis = 5_000) {
            appState.mockServerManager.getTrafficSnapshot(gqlRecord.id).size == 1
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("GetUser", useUnmergedTree = true).assertIsDisplayed()

        // Hot-reload GraphQL mock from editor
        composeRule.runOnIdle {
            gqlTab.mockServerYamlDraft = """
                clapiMock: "1.0.0"
                protocol: graphql
                info:
                  name: "GraphQL Hot Reloaded"
                server:
                  host: "127.0.0.1"
                  port: 0
                graphql:
                  endpoint: /graphql
                  operations:
                    - id: get-user
                      operationType: query
                      operationName: GetUser
                      response:
                        data: '{"user":{"id":"{{req.variables.id}}","name":"Reloaded User"}}'
            """.trimIndent()
            gqlTab.isDirty = true
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("mock-editor-save-button").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            !gqlTab.isDirty && appState.mockServerManager.findRecord(gqlRecord.id)?.displayName == "GraphQL Hot Reloaded"
        }
        val (_, gqlReloadedBody) = httpPostJson(
            gqlEndpoint,
            """{"operationName":"GetUser","query":"query GetUser(${'$'}id: ID!) { user(id: ${'$'}id) { id name } }","variables":{"id":"99"}}""",
        )
        assertTrue(gqlReloadedBody.contains("Reloaded User"), "Expected reloaded GraphQL body, got: $gqlReloadedBody")

        // Stop GraphQL mock
        composeRule.onNodeWithTag("mock-editor-start-stop-button").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            !appState.mockServerManager.getRuntimeState(gqlRecord.id).isRunning
        }

        // ── 2. Create gRPC Mock Server from Sidebar protocol picker ──
        composeRule.onNodeWithTag("sidebar-new-mock-server-button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("sidebar-new-mock-grpc").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            appState.mockServerManager.records.value.any { it.protocol == MockProtocol.GRPC } &&
                appState.activeTab?.mockServerProtocol == MockProtocol.GRPC
        }
        composeRule.waitForIdle()

        val grpcRecord = appState.mockServerManager.records.value.first { it.protocol == MockProtocol.GRPC }
        val grpcTab = appState.activeTab!!
        composeRule.onNodeWithTag("mock-server-protocol-badge-${grpcRecord.id}", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("mock-editor-protocol-badge").assertIsDisplayed()

        // Start gRPC mock
        composeRule.onNodeWithTag("mock-editor-start-stop-button").performClick()
        composeRule.waitUntil(timeoutMillis = 10_000) {
            appState.mockServerManager.getRuntimeState(grpcRecord.id).isRunning
        }
        composeRule.waitForIdle()

        val grpcPort = appState.mockServerManager.getRuntimeState(grpcRecord.id).boundPort!!
        val starterProtoContent = grpcRecord.document!!.grpc!!.inlineProtos.first().content
        val protoFile = File(tempDir, "users.proto").apply { writeText(starterProtoContent) }

        val grpcClient = NettyDynamicGrpcClient()
        val firstRpc = runBlocking {
            grpcClient.executeUnary(
                GrpcCallRequest(
                    requestId = "ui-grpc-1",
                    host = "127.0.0.1",
                    port = grpcPort,
                    useTls = false,
                    protoFilePath = protoFile.absolutePath,
                    fullMethodName = "users.UserService/GetUser",
                    jsonPayload = """{"id":"42"}""",
                )
            )
        }
        assertEquals(0, firstRpc.statusCode, "Expected gRPC OK: ${firstRpc.errorMessage}")
        assertTrue(firstRpc.responseJson.orEmpty().contains("42"))

        composeRule.waitUntil(timeoutMillis = 5_000) {
            appState.mockServerManager.getTrafficSnapshot(grpcRecord.id).size == 1
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("users.UserService/GetUser", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("OK", useUnmergedTree = true).assertIsDisplayed()

        // Open Response detail tab -> verify Trailers section renders for gRPC
        composeRule.onNodeWithTag("mock-traffic-detail-response-tab").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("mock-traffic-trailers-header").assertIsDisplayed()

        // Hot-reload gRPC mock from editor
        val updatedGrpcYaml = grpcRecord.rawYaml.replace(
            "\"name\": \"{{\$randomFullName}}\"",
            "\"name\": \"Reloaded User\"",
        )
        composeRule.runOnIdle {
            grpcTab.mockServerYamlDraft = updatedGrpcYaml
            grpcTab.isDirty = true
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("mock-editor-save-button").performClick()
        composeRule.waitUntil(timeoutMillis = 10_000) {
            !grpcTab.isDirty && appState.mockServerManager.findRecord(grpcRecord.id)?.rawYaml?.contains("Reloaded User") == true
        }

        val reloadedRpc = runBlocking {
            grpcClient.executeUnary(
                GrpcCallRequest(
                    requestId = "ui-grpc-2",
                    host = "127.0.0.1",
                    port = grpcPort,
                    useTls = false,
                    protoFilePath = protoFile.absolutePath,
                    fullMethodName = "users.UserService/GetUser",
                    jsonPayload = """{"id":"42"}""",
                )
            )
        }
        assertEquals(0, reloadedRpc.statusCode)
        assertTrue(reloadedRpc.responseJson.orEmpty().contains("Reloaded User"), "Expected reloaded gRPC body, got: ${reloadedRpc.responseJson}")

        // Stop gRPC mock
        composeRule.onNodeWithTag("mock-editor-start-stop-button").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            !appState.mockServerManager.getRuntimeState(grpcRecord.id).isRunning
        }
    }

    private fun httpPostJson(url: String, jsonBody: String): Pair<Int, String> {
        val conn = URI(url).toURL().openConnection() as HttpURLConnection
        conn.requestMethod = "POST"
        conn.doOutput = true
        conn.setRequestProperty("Content-Type", "application/json")
        conn.connectTimeout = 3000
        conn.readTimeout = 3000
        conn.outputStream.use { it.write(jsonBody.toByteArray()) }
        return try {
            val code = conn.responseCode
            val stream = if (code in 200..399) conn.inputStream else conn.errorStream
            val body = stream?.bufferedReader()?.readText().orEmpty()
            code to body
        } finally {
            conn.disconnect()
        }
    }

    private fun httpGet(url: String): Pair<Int, String> {
        val conn = URI(url).toURL().openConnection() as HttpURLConnection
        conn.requestMethod = "GET"
        conn.connectTimeout = 3000
        conn.readTimeout = 3000
        return try {
            val code = conn.responseCode
            val stream = if (code in 200..399) conn.inputStream else conn.errorStream
            val body = stream?.bufferedReader()?.readText().orEmpty()
            code to body
        } finally {
            conn.disconnect()
        }
    }
}

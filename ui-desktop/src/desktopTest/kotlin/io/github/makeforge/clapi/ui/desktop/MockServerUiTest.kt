package io.github.makeforge.clapi.ui.desktop

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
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

        // 1. Create a mock server from the sidebar
        composeRule.onNodeWithTag("sidebar-new-mock-server-button").performClick()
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

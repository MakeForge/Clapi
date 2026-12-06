// Modified by MakeForge (2026)
package io.github.makeforge.clapi.ui.desktop.importers

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import com.sun.net.httpserver.HttpServer
import io.github.makeforge.clapi.ui.shared.components.ImportSpecificationDialog
import io.github.makeforge.clapi.ui.shared.network.ImportUrlFetchException
import io.github.makeforge.clapi.ui.shared.state.AppState
import org.junit.Rule
import org.junit.Test
import java.net.InetSocketAddress
import java.nio.charset.StandardCharsets
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ImportUrlUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val sampleOpenApi = """
        openapi: "3.0.3"
        info:
          title: "Remote Petstore API"
          version: "1.0.0"
        servers:
          - url: "https://petstore.example.com/v1"
        paths:
          /pets:
            get:
              summary: "List pets"
              responses:
                '200':
                  description: "ok"
    """.trimIndent()

    @Test
    fun urlTab_emptyInputDisablesScan_andClearButtonResets() {
        val state = AppState().apply { showImportSpecificationDialog = true }
        composeRule.setContent {
            ImportSpecificationDialog(
                state = state,
                onDismiss = { state.showImportSpecificationDialog = false },
            )
        }

        composeRule.onNodeWithTag("import-tab-url", useUnmergedTree = true).performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("import-url-panel").assertIsDisplayed()
        composeRule.onNodeWithTag("import-url-input").assertIsDisplayed()
        composeRule.onNodeWithTag("import-scan-button", useUnmergedTree = true).assertIsNotEnabled()

        composeRule.onNodeWithTag("import-url-input").performTextInput("https://example.com/openapi.yaml")
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("import-scan-button", useUnmergedTree = true).assertIsEnabled()

        composeRule.onNodeWithTag("import-url-clear-button", useUnmergedTree = true).performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("import-scan-button", useUnmergedTree = true).assertIsNotEnabled()
    }

    @Test
    fun urlTab_invalidUrlScheme_displaysErrorWithoutInvokingFetcher() {
        var fetchCalled = false
        val state = AppState().apply { showImportSpecificationDialog = true }
        composeRule.setContent {
            ImportSpecificationDialog(
                state = state,
                onDismiss = { state.showImportSpecificationDialog = false },
                urlFetcher = {
                    fetchCalled = true
                    Result.success(sampleOpenApi)
                },
            )
        }

        composeRule.onNodeWithTag("import-tab-url", useUnmergedTree = true).performClick()
        composeRule.onNodeWithTag("import-url-input").performTextInput("ftp://example.com/openapi.yaml")
        composeRule.onNodeWithTag("import-scan-button", useUnmergedTree = true).performClick()

        composeRule.waitUntil(5000) {
            composeRule.onAllNodesWithTag("import-scan-error").fetchSemanticsNodes().isNotEmpty()
        }

        assertFalse(fetchCalled)
        composeRule.onNodeWithTag("import-scan-error").assertIsDisplayed()
        composeRule.onNodeWithTag("import-url-panel").assertIsDisplayed()
    }

    @Test
    fun urlTab_validUrl_downloadsScansAndImportsSuccessfully() {
        var requestedUrl: String? = null
        val state = AppState().apply { showImportSpecificationDialog = true }
        composeRule.setContent {
            ImportSpecificationDialog(
                state = state,
                onDismiss = { state.showImportSpecificationDialog = false },
                urlFetcher = { url ->
                    requestedUrl = url
                    Result.success(sampleOpenApi)
                },
            )
        }

        composeRule.onNodeWithTag("import-tab-url", useUnmergedTree = true).performClick()
        composeRule.onNodeWithTag("import-url-input").performTextInput("  https://specs.example.com/petstore.yaml  ")
        composeRule.onNodeWithTag("import-scan-button", useUnmergedTree = true).performClick()

        composeRule.waitUntil(5000) {
            composeRule.onAllNodesWithTag("import-format-badge").fetchSemanticsNodes().isNotEmpty()
        }

        assertEquals("https://specs.example.com/petstore.yaml", requestedUrl)
        composeRule.onNodeWithTag("import-format-badge").assertIsDisplayed()

        composeRule.onNodeWithTag("import-confirm-button", useUnmergedTree = true).performClick()
        composeRule.waitForIdle()

        assertFalse(state.showImportSpecificationDialog)
        assertTrue(state.collections.any { it.name == "Remote Petstore API" })
        assertTrue(state.environments.any { it.name.contains("Remote Petstore API") })
    }

    @Test
    fun urlTab_downloadFailure_showsErrorBannerAndStaysOnStep1() {
        val state = AppState().apply { showImportSpecificationDialog = true }
        composeRule.setContent {
            ImportSpecificationDialog(
                state = state,
                onDismiss = { state.showImportSpecificationDialog = false },
                urlFetcher = {
                    Result.failure(ImportUrlFetchException("Failed to download URL (HTTP 404 Not Found)."))
                },
            )
        }

        composeRule.onNodeWithTag("import-tab-url", useUnmergedTree = true).performClick()
        composeRule.onNodeWithTag("import-url-input").performTextInput("https://specs.example.com/missing.yaml")
        composeRule.onNodeWithTag("import-scan-button", useUnmergedTree = true).performClick()

        composeRule.waitUntil(5000) {
            composeRule.onAllNodesWithTag("import-scan-error").fetchSemanticsNodes().isNotEmpty()
        }

        composeRule.onNodeWithTag("import-scan-error").assertIsDisplayed()
        composeRule.onNodeWithTag("import-url-panel").assertIsDisplayed()
        assertTrue(state.showImportSpecificationDialog)
    }

    @Test
    fun urlTab_realLocalHttpServerDownload_importsOpenApiEndToEnd() {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        try {
            server.createContext("/openapi.yaml") { exchange ->
                val bytes = sampleOpenApi.toByteArray(StandardCharsets.UTF_8)
                exchange.responseHeaders.add("Content-Type", "application/yaml; charset=utf-8")
                exchange.sendResponseHeaders(200, bytes.size.toLong())
                exchange.responseBody.use { it.write(bytes) }
            }
            server.start()

            val specUrl = "http://127.0.0.1:${server.address.port}/openapi.yaml"
            val state = AppState().apply { showImportSpecificationDialog = true }
            composeRule.setContent {
                ImportSpecificationDialog(
                    state = state,
                    onDismiss = { state.showImportSpecificationDialog = false },
                )
            }

            composeRule.onNodeWithTag("import-tab-url", useUnmergedTree = true).performClick()
            composeRule.onNodeWithTag("import-url-input").performTextInput(specUrl)
            composeRule.onNodeWithTag("import-scan-button", useUnmergedTree = true).performClick()

            composeRule.waitUntil(10_000) {
                composeRule.onAllNodesWithTag("import-format-badge").fetchSemanticsNodes().isNotEmpty()
            }

            composeRule.onNodeWithTag("import-confirm-button", useUnmergedTree = true).performClick()
            composeRule.waitForIdle()

            assertFalse(state.showImportSpecificationDialog)
            assertTrue(state.collections.any { it.name == "Remote Petstore API" })
        } finally {
            server.stop(0)
        }
    }
}

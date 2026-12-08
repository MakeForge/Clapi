// Modified by MakeForge (2026)
package io.github.makeforge.clapi.ui.desktop.e2e

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.pressKey
import io.github.makeforge.clapi.core.model.opencollection.ExternalSecretType
import io.github.makeforge.clapi.ui.desktop.e2e.support.EmbeddedMockVaultServerRule
import io.github.makeforge.clapi.ui.desktop.e2e.support.EmbeddedSampleServerRule
import io.github.makeforge.clapi.ui.desktop.e2e.support.IsolatedWorkspaceRule
import io.github.makeforge.clapi.ui.shared.MainScreen
import io.github.makeforge.clapi.ui.shared.persistence.SettingsRepository
import io.github.makeforge.clapi.ui.shared.persistence.TabsRepository
import io.github.makeforge.clapi.ui.shared.persistence.WorkspaceRepository
import io.github.makeforge.clapi.ui.shared.state.AppState
import io.github.makeforge.clapi.ui.shared.state.ResponseTab
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.ClassRule
import org.junit.Rule
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Full-blown, purely UI-driven end-to-end user-experience tests for Clapi Desktop.
 *
 * Unlike unit tests or state-seeded UI E2E tests that programmatically construct collections,
 * folders, environments, or request fields on [AppState], every test in this class starts from a
 * completely empty workspace (`AppState(openDefaultTab = false)`) and drives the live [MainScreen]
 * strictly through Compose UI interactions (clicking toolbar/sidebar buttons, menus, dialogs,
 * tabs, and typing into real text inputs) against two live local HTTP servers:
 *
 * - [EmbeddedSampleServerRule] — deterministic target API server (`/api/echo-full`).
 * - [EmbeddedMockVaultServerRule] — in-process HashiCorp Vault KV v2 HTTP server exercising the
 *   production [io.github.makeforge.clapi.core.network.vault.KtorHashiCorpVaultClient] over
 *   loopback TCP sockets.
 *
 * ## Covered End-to-End Journeys
 * 1. [full_user_journey_create_collection_folder_request_configure_vault_and_execute_with_secrets]
 *    — happy-path onboarding journey from empty workspace to live secret-backed execution,
 *    response inspection, redaction verification, and save/reload persistence.
 * 2. [external_secret_invalid_vault_token_blocks_execution_and_recovers_after_settings_fix]
 *    — negative/recovery journey verifying failed connection feedback, blocked request execution
 *    on unauthorized Vault credentials, and live recovery after fixing the token in Settings.
 */
@OptIn(ExperimentalTestApi::class)
class FullUserExperienceUiE2ETest {

    companion object {
        @JvmField
        @ClassRule
        val sampleServer = EmbeddedSampleServerRule()

        @JvmField
        @ClassRule
        val vaultServer = EmbeddedMockVaultServerRule()
    }

    @get:Rule
    val workspace = IsolatedWorkspaceRule()

    @get:Rule
    val composeRule = createComposeRule()

    private fun waitForVaultStatusBadge(expectedText: String) {
        composeRule.waitUntil(timeoutMillis = 10_000) {
            runCatching {
                composeRule.onNode(
                    hasTestTag("vault-status-badge") and hasAnyDescendant(hasText(expectedText)),
                    useUnmergedTree = true,
                ).assertExists()
                true
            }.getOrDefault(false)
        }
    }

    /**
     * End-to-end happy-path user journey starting from an empty workspace and driven entirely
     * through visible Compose UI interactions.
     *
     * ### Exact Steps Verified
     * 1. **Launch empty workspace**: Mount [MainScreen] with zero collections, zero folders,
     *    zero environments, zero open tabs, and unconfigured secret-manager settings.
     * 2. **Create and rename a collection via Sidebar UI**:
     *    - Click `sidebar-add-collection-button`.
     *    - Replace the inline rename field (`folder-rename-input-<collectionId>`) with
     *      `"Payments API"` and press `Enter`.
     *    - Verify `"Payments API"` is displayed in the sidebar tree.
     * 3. **Create and rename a folder inside the collection via Sidebar `+` menu**:
     *    - Click `collection-add-<collectionId>` and select `folder-menu-new-folder`.
     *    - Replace `rename-dialog-input` with `"Checkout"` and click `rename-dialog-save`.
     *    - Verify `"Checkout"` is created as a child folder under `"Payments API"`.
     * 4. **Create an HTTP request inside the folder via Sidebar `+` menu**:
     *    - Click `collection-add-<folderId>` and select `folder-menu-new-http`.
     *    - Verify a new HTTP request tab opens (`request-editor` and `url-input` displayed) and
     *      is nested under the `"Checkout"` folder.
     * 5. **Configure HashiCorp Vault in Settings UI and verify live connection**:
     *    - Click `settings-button` in the top toolbar and open `settings-section-secrets`.
     *    - Enter the embedded mock Vault server URL (`vault-server-url`), mount path `"secret"`
     *      (`vault-mount-path`), and valid Vault token (`vault-token`).
     *    - Click `vault-test-connection-btn` and wait for `vault-status-badge` to show
     *      `"Connected"`, confirming a live `GET /v1/auth/token/lookup-self` round-trip.
     *    - Close Settings via `settings-close-button`.
     * 6. **Create an environment with a regular variable and external secret variables via UI**:
     *    - Click `sidebar-new-environment-button`, enter `"Staging"` in `rename-dialog-input`,
     *      and click `rename-dialog-save` (which creates, activates, and opens `env-edit-dialog`).
     *    - In the **Variables** tab, add `baseUrl = <sampleServer.baseUrl>` via
     *      `env-quick-add-key`, `env-quick-add-value`, and `env-quick-add-variable-button`.
     *    - Switch to the **External Secrets** tab (`env-tab-secrets`) and add two Vault mappings
     *      for path `payment/foo` via `env-quick-add-secret-name`, `env-quick-add-secret-path`,
     *      and `env-quick-add-secret-button`:
     *      - `client_id` → `payment/foo`
     *      - `client_secret` → `payment/foo`
     *    - Click `env-save-button` and confirm the top toolbar `env-chip` displays `"Staging"`.
     * 7. **Author the HTTP request referencing environment and external-secret variables via UI**:
     *    - Type `{{baseUrl}}/api/echo-full?client={{_secret.client_id}}` into `url-input`.
     *    - Click the `Headers` editor tab and click `"Add Header"` to append a user header row.
     *    - Enter header key `X-Vault-Secret` (`header-row-<idx>-key`) and header value
     *      `{{_secret.client_secret}}` (`header-row-<idx>-value`).
     *    - Verify the request tab becomes dirty.
     * 8. **Save the request via toolbar Save button**:
     *    - Click `save-button` and wait for `"Request saved"` in console logs.
     *    - Verify `tab.isDirty == false` and the saved sidebar node stores the authored URL and
     *      custom `X-Vault-Secret` header.
     * 9. **Execute the request via Send button and verify live response & secret resolution**:
     *    - Click `send-button` and wait for the live HTTP response.
     *    - Verify the mock Vault server received a live `GET /v1/secret/data/payment/foo` call.
     *    - Verify `response-viewer` and `response-status-bar` display HTTP `200`.
     *    - Parse the JSON payload echoed by `/api/echo-full` and assert:
     *      - query parameter `client` equals the Vault-resolved `client_id` (`ux_vault_client_123`),
     *      - request header `X-Vault-Secret` equals the Vault-resolved `client_secret`
     *        (`ux_super_secret_token_98765`).
     *    - Click through `response-tab-headers`, `response-tab-raw`, and `response-tab-body` in
     *      the UI and verify each tab renders cleanly (including visible response headers such as
     *      `Content-Type`).
     * 10. **Verify secret redaction across logs and execution history**:
     *     - Verify a new execution entry was recorded in `state.historyItems`.
     *     - Verify neither the resolved external secrets (`ux_vault_client_123`,
     *       `ux_super_secret_token_98765`) nor the Vault token appear in plaintext in
     *       `state.consoleLogs`, `state.diagnostics` logs, or `state.historyItems`.
     * 11. **Verify workspace, tab, and settings persistence across a clean reload**:
     *     - Persist settings, workspace, and open tabs to the isolated test workspace and load
     *       them into a fresh [AppState].
     *     - Verify the `"Payments API"` collection, `"Checkout"` folder, saved HTTP request
     *       (with URL and `X-Vault-Secret` header), `"Staging"` environment (with `baseUrl` and
     *       both external secret mappings), and HashiCorp Vault settings all survive reload intact.
     */
    @Test
    fun full_user_journey_create_collection_folder_request_configure_vault_and_execute_with_secrets() {
        vaultServer.clearRecordedRequests()

        // Step 1: Launch empty workspace
        val state = workspace.newAppState(openDefaultTab = false)
        composeRule.setContent { MainScreen(state) }
        composeRule.waitForIdle()

        assertTrue(state.collections.isEmpty(), "Workspace should start with zero collections")
        assertTrue(state.environments.isEmpty(), "Workspace should start with zero environments")
        assertTrue(state.openTabs.isEmpty(), "Workspace should start with zero open tabs")

        // Step 2: Create and rename a collection via Sidebar UI
        composeRule.onNodeWithTag("sidebar-add-collection-button", useUnmergedTree = true)
            .assertIsDisplayed()
            .performClick()
        composeRule.waitForIdle()

        assertEquals(1, state.collections.size)
        val collectionId = state.collections.single().id
        composeRule.onNodeWithTag("folder-rename-input-$collectionId", useUnmergedTree = true)
            .performTextReplacement("Payments API")
        composeRule.onNodeWithTag("folder-rename-input-$collectionId", useUnmergedTree = true)
            .performKeyInput { pressKey(Key.Enter) }
        composeRule.waitForIdle()

        assertEquals("Payments API", state.collections.single().name)
        composeRule.onNodeWithTag("folder-name-$collectionId", useUnmergedTree = true)
            .assertIsDisplayed()
            .assert(hasText("Payments API"))

        // Step 3: Create and rename a folder inside the collection via Sidebar '+' menu
        composeRule.onNodeWithTag("collection-add-$collectionId", useUnmergedTree = true)
            .assertIsDisplayed()
            .performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("folder-menu-new-folder", useUnmergedTree = true)
            .assertIsDisplayed()
            .performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("rename-dialog-input", useUnmergedTree = true)
            .assertIsDisplayed()
            .performTextReplacement("Checkout")
        composeRule.onNodeWithTag("rename-dialog-save", useUnmergedTree = true)
            .performClick()
        composeRule.waitForIdle()

        val collectionNode = state.collections.single()
        val folderNode = collectionNode.children.single { it.isFolder }
        assertEquals("Checkout", folderNode.name)
        composeRule.onNodeWithTag("folder-name-${folderNode.id}", useUnmergedTree = true)
            .assertIsDisplayed()
            .assert(hasText("Checkout"))

        // Step 4: Create an HTTP request inside the folder via Sidebar '+' menu
        composeRule.onNodeWithTag("collection-add-${folderNode.id}", useUnmergedTree = true)
            .assertIsDisplayed()
            .performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("folder-menu-new-http", useUnmergedTree = true)
            .assertIsDisplayed()
            .performClick()
        composeRule.waitForIdle()

        assertEquals(1, folderNode.children.size, "Expected one request created inside Checkout folder")
        val requestNode = folderNode.children.single()
        assertEquals(1, state.openTabs.size)
        val tab = state.activeTab!!
        assertEquals(requestNode.id, tab.id)
        composeRule.onNodeWithTag("request-editor", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("url-input", useUnmergedTree = true).assertIsDisplayed()

        // Step 5: Configure HashiCorp Vault in Settings UI and verify live Test Connection
        composeRule.onNodeWithTag("settings-button", useUnmergedTree = true)
            .assertIsDisplayed()
            .performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("settings-dialog", useUnmergedTree = true).assertIsDisplayed()

        composeRule.onNodeWithTag("settings-section-secrets", useUnmergedTree = true)
            .assertIsDisplayed()
            .performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("vault-server-url", useUnmergedTree = true)
            .performScrollTo()
            .performTextReplacement(vaultServer.baseUrl)
        composeRule.onNodeWithTag("vault-mount-path", useUnmergedTree = true)
            .performScrollTo()
            .performTextReplacement(EmbeddedMockVaultServerRule.DEFAULT_MOUNT)
        composeRule.onNodeWithTag("vault-token", useUnmergedTree = true)
            .performScrollTo()
            .performTextReplacement(vaultServer.token)
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("vault-test-connection-btn", useUnmergedTree = true)
            .performScrollTo()
            .performClick()
        waitForVaultStatusBadge("Connected")
        assertTrue(
            vaultServer.requestPaths.contains("/v1/auth/token/lookup-self"),
            "Expected Vault lookup-self check during Test Connection; recorded=${vaultServer.requestPaths}",
        )

        composeRule.onNodeWithTag("settings-close-button", useUnmergedTree = true)
            .performClick()
        composeRule.waitForIdle()
        assertFalse(state.showSettingsDialog)

        // Step 6: Create an environment with regular variable + external secret variables via UI
        composeRule.onNodeWithTag("sidebar-new-environment-button", useUnmergedTree = true)
            .assertIsDisplayed()
            .performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("rename-dialog-input", useUnmergedTree = true)
            .assertIsDisplayed()
            .performTextReplacement("Staging")
        composeRule.onNodeWithTag("rename-dialog-save", useUnmergedTree = true)
            .performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("env-edit-dialog", useUnmergedTree = true).assertIsDisplayed()

        // 6a. Add regular variable: baseUrl -> sampleServer.baseUrl
        composeRule.onNodeWithTag("env-quick-add-key", useUnmergedTree = true)
            .performClick()
            .performTextInput("baseUrl")
        composeRule.onNodeWithTag("env-quick-add-value", useUnmergedTree = true)
            .performClick()
            .performTextInput(sampleServer.baseUrl)
        composeRule.onNodeWithTag("env-quick-add-variable-button", useUnmergedTree = true)
            .performClick()
        composeRule.waitForIdle()

        // 6b. Switch to External Secrets tab and add client_id & client_secret mappings
        composeRule.onNodeWithTag("env-tab-secrets", useUnmergedTree = true)
            .assertIsDisplayed()
            .performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("env-quick-add-secret-name", useUnmergedTree = true)
            .performClick()
            .performTextInput("client_id")
        composeRule.onNodeWithTag("env-quick-add-secret-path", useUnmergedTree = true)
            .performClick()
            .performTextInput(EmbeddedMockVaultServerRule.DEFAULT_PATH)
        composeRule.onNodeWithTag("env-quick-add-secret-button", useUnmergedTree = true)
            .performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("env-quick-add-secret-name", useUnmergedTree = true)
            .performClick()
            .performTextInput("client_secret")
        composeRule.onNodeWithTag("env-quick-add-secret-path", useUnmergedTree = true)
            .performClick()
            .performTextInput(EmbeddedMockVaultServerRule.DEFAULT_PATH)
        composeRule.onNodeWithTag("env-quick-add-secret-button", useUnmergedTree = true)
            .performClick()
        composeRule.waitForIdle()

        // 6c. Save environment and verify active env chip in top toolbar
        composeRule.onNodeWithTag("env-save-button", useUnmergedTree = true)
            .performClick()
        composeRule.waitForIdle()

        assertFalse(state.showEnvEditDialog)
        assertEquals(1, state.environments.size)
        val stagingEnv = state.environments.single()
        assertEquals("Staging", stagingEnv.name)
        assertEquals(sampleServer.baseUrl, stagingEnv.variables.single { it.key == "baseUrl" }.value)
        assertEquals(setOf("client_id", "client_secret"), stagingEnv.externalSecrets.map { it.name }.toSet())
        composeRule.onNodeWithTag("env-chip")
            .assertIsDisplayed()
            .assert(hasText("Staging", substring = true))

        // Step 7: Author URL and custom header referencing {{baseUrl}} and {{_secret.*}} via UI
        val authoredUrl = "{{baseUrl}}/api/echo-full?client={{_secret.client_id}}"
        composeRule.onNodeWithTag("url-input", useUnmergedTree = true)
            .performTextReplacement(authoredUrl)
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Headers", substring = true, useUnmergedTree = true)
            .assertIsDisplayed()
            .performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Add Header", useUnmergedTree = true)
            .assertIsDisplayed()
            .performClick()
        composeRule.waitForIdle()

        val newHeaderIdx = tab.headers.lastIndex
        composeRule.onNode(
            hasAnyAncestor(hasTestTag("header-row-$newHeaderIdx-key")) and hasSetTextAction(),
            useUnmergedTree = true,
        ).performTextReplacement("X-Vault-Secret")
        composeRule.onNode(
            hasAnyAncestor(hasTestTag("header-row-$newHeaderIdx-value")) and hasSetTextAction(),
            useUnmergedTree = true,
        ).performTextReplacement("{{_secret.client_secret}}")
        composeRule.waitForIdle()

        assertTrue(tab.isDirty, "Request tab should be marked dirty after authoring URL and header")

        // Step 8: Save the request via Save button
        composeRule.onNodeWithTag("save-button", useUnmergedTree = true)
            .assertIsDisplayed()
            .performClick()
        composeRule.waitUntil(timeoutMillis = 10_000) {
            state.consoleLogs.any { it.message.contains("Request saved") }
        }
        composeRule.waitForIdle()

        assertFalse(tab.isDirty, "Tab should be clean after saving")
        val savedRequestNode = state.collections.single()
            .children.single { it.isFolder && it.name == "Checkout" }
            .children.single()
        assertEquals(authoredUrl, savedRequestNode.url)
        assertTrue(
            savedRequestNode.headerEntries.orEmpty().any { it.key == "X-Vault-Secret" && it.value == "{{_secret.client_secret}}" },
            "Saved request node should retain custom X-Vault-Secret header; entries=${savedRequestNode.headerEntries}",
        )

        // Step 9: Execute the request via Send button and verify live Vault secret substitution
        vaultServer.clearRecordedRequests()
        composeRule.onNodeWithTag("send-button", useUnmergedTree = true)
            .assertIsDisplayed()
            .performClick()
        composeRule.waitUntil(timeoutMillis = 15_000) {
            !tab.isLoading && (tab.response != null || tab.lastError != null)
        }
        composeRule.waitForIdle()

        assertEquals(null, tab.lastError, "Expected clean execution with no error, got: ${tab.lastError}")
        val response = assertNotNull(tab.response, "Expected non-null live response after Send")
        assertEquals(200, response.statusCode)
        assertTrue(
            vaultServer.requestPaths.contains("/v1/secret/data/${EmbeddedMockVaultServerRule.DEFAULT_PATH}"),
            "Expected live HTTP secret fetch from mock Vault server; recorded=${vaultServer.requestPaths}",
        )

        // Verify echoed query param and header carry the resolved Vault secrets
        val echoed = Json.parseToJsonElement(response.bodyText).jsonObject
        val echoedParams = echoed["params"]!!.jsonObject
        val echoedHeaders = echoed["headers"]!!.jsonObject
        assertEquals(
            EmbeddedMockVaultServerRule.DEFAULT_CLIENT_ID,
            echoedParams["client"]?.jsonPrimitive?.content,
            "Query param 'client' did not receive Vault-resolved client_id; body=${response.bodyText}",
        )
        assertEquals(
            EmbeddedMockVaultServerRule.DEFAULT_CLIENT_SECRET,
            echoedHeaders.entries.firstOrNull { it.key.equals("X-Vault-Secret", ignoreCase = true) }
                ?.value?.jsonPrimitive?.content,
            "Header 'X-Vault-Secret' did not receive Vault-resolved client_secret; body=${response.bodyText}",
        )

        // Verify visible ResponseViewer UI and tab navigation
        composeRule.onNodeWithTag("response-viewer", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("response-status-bar", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onAllNodesWithText("200", substring = true, useUnmergedTree = true)[0].assertIsDisplayed()

        composeRule.onNodeWithTag("response-tab-headers", useUnmergedTree = true).performClick()
        composeRule.waitForIdle()
        assertEquals(ResponseTab.HEADERS, tab.responseTab)
        composeRule.onAllNodesWithText("Content-Type", substring = true, useUnmergedTree = true)[0]
            .assertIsDisplayed()

        composeRule.onNodeWithTag("response-tab-raw", useUnmergedTree = true).performClick()
        composeRule.waitForIdle()
        assertEquals(ResponseTab.RAW, tab.responseTab)

        composeRule.onNodeWithTag("response-tab-body", useUnmergedTree = true).performClick()
        composeRule.waitForIdle()
        assertEquals(ResponseTab.BODY, tab.responseTab)

        // Step 10: Verify secret redaction across Console logs, Diagnostics logs, and History
        assertTrue(state.historyItems.isNotEmpty(), "Expected execution recorded in sidebar History")

        val sensitiveValues = listOf(
            EmbeddedMockVaultServerRule.DEFAULT_CLIENT_ID,
            EmbeddedMockVaultServerRule.DEFAULT_CLIENT_SECRET,
            vaultServer.token,
        )
        val consoleDump = state.consoleLogs.joinToString("\n") { it.message }
        val diagnosticsDump = (state.diagnostics.consoleLogs + state.diagnostics.networkEventLogs)
            .joinToString("\n") { it.message }
        val historyDump = state.historyItems.joinToString("\n") { "${it.name} ${it.url}" }

        sensitiveValues.forEach { secret ->
            assertFalse(consoleDump.contains(secret), "Sensitive value leaked into Console logs: $consoleDump")
            assertFalse(diagnosticsDump.contains(secret), "Sensitive value leaked into Diagnostics logs: $diagnosticsDump")
            assertFalse(historyDump.contains(secret), "Sensitive value leaked into History items: $historyDump")
        }

        // Step 11: Persist workspace/settings/tabs and verify full round-trip reload into fresh AppState
        SettingsRepository.save(state.settings)
        WorkspaceRepository.save(state)
        TabsRepository.save(state)

        val reloaded = workspace.newAppState(openDefaultTab = false)
        SettingsRepository.load(reloaded.settings)
        WorkspaceRepository.load(reloaded)
        TabsRepository.load(reloaded)

        assertEquals(ExternalSecretType.HASHICORP_VAULT_SERVER, reloaded.settings.vaultProviderType)
        assertEquals(vaultServer.baseUrl, reloaded.settings.vaultServerUrl)
        assertEquals(EmbeddedMockVaultServerRule.DEFAULT_MOUNT, reloaded.settings.vaultMountPath)
        assertEquals(vaultServer.token, reloaded.settings.vaultToken)

        val reloadedCol = reloaded.collections.single { it.name == "Payments API" }
        val reloadedFolder = reloadedCol.children.single { it.isFolder && it.name == "Checkout" }
        val reloadedReq = reloadedFolder.children.single()
        assertEquals(authoredUrl, reloadedReq.url)
        assertTrue(
            reloadedReq.headerEntries.orEmpty().any { it.key == "X-Vault-Secret" && it.value == "{{_secret.client_secret}}" },
            "Reloaded request lost X-Vault-Secret header; entries=${reloadedReq.headerEntries}",
        )

        val reloadedEnv = reloaded.environments.single { it.name == "Staging" }
        assertEquals(sampleServer.baseUrl, reloadedEnv.variables.single { it.key == "baseUrl" }.value)
        assertEquals(setOf("client_id", "client_secret"), reloadedEnv.externalSecrets.map { it.name }.toSet())
    }

    /**
     * End-to-end negative and recovery user journey verifying how the desktop UI handles invalid
     * external secret manager credentials and recovers once corrected in Settings.
     *
     * ### Exact Steps Verified
     * 1. **Create collection, request, and environment with an external secret via UI**:
     *    - Create a collection and HTTP request through Sidebar buttons/menus.
     *    - Create an environment `"Vault Error Check"` with `baseUrl` and external secret
     *      `client_id` mapped to `payment/foo`.
     *    - Author `{{baseUrl}}/api/echo-full?client={{_secret.client_id}}` in `url-input`.
     * 2. **Configure an invalid Vault token via Settings UI**:
     *    - Open Settings → Secrets Manager, enter the mock Vault URL and an unauthorized token
     *      (`"wrong-vault-token"`).
     *    - Click `vault-test-connection-btn` and verify `vault-status-badge` displays
     *      `"Connection Failed"`.
     *    - Close Settings.
     * 3. **Execute request and verify clean failure handling**:
     *    - Click `send-button` and wait for execution to settle.
     *    - Verify `tab.isLoading == false`, `send-button` is restored, `tab.response == null`,
     *      and `tab.lastError` reports Vault authentication/permission failure (`403` /
     *      `permission denied`).
     * 4. **Fix the Vault token in Settings UI and re-execute**:
     *    - Re-open Settings → Secrets Manager, replace `vault-token` with the valid token, click
     *      `vault-test-connection-btn`, wait for `"Connected"`, and close Settings.
     *    - Click `send-button` again and verify the request succeeds with HTTP `200` and echoes
     *      the Vault-resolved `client_id`.
     */
    @Test
    fun external_secret_invalid_vault_token_blocks_execution_and_recovers_after_settings_fix() {
        vaultServer.clearRecordedRequests()

        val state = workspace.newAppState(openDefaultTab = false)
        composeRule.setContent { MainScreen(state) }
        composeRule.waitForIdle()

        // Step 1: Create collection, HTTP request, and environment via UI
        composeRule.onNodeWithTag("sidebar-add-collection-button", useUnmergedTree = true).performClick()
        composeRule.waitForIdle()
        val collectionId = state.collections.single().id
        composeRule.onNodeWithTag("folder-rename-input-$collectionId", useUnmergedTree = true)
            .performKeyInput { pressKey(Key.Enter) }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("collection-add-$collectionId", useUnmergedTree = true).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("folder-menu-new-http", useUnmergedTree = true).performClick()
        composeRule.waitForIdle()
        val tab = state.activeTab!!

        composeRule.onNodeWithTag("sidebar-new-environment-button", useUnmergedTree = true).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("rename-dialog-input", useUnmergedTree = true)
            .performTextReplacement("Vault Error Check")
        composeRule.onNodeWithTag("rename-dialog-save", useUnmergedTree = true).performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("env-quick-add-key", useUnmergedTree = true).performClick().performTextInput("baseUrl")
        composeRule.onNodeWithTag("env-quick-add-value", useUnmergedTree = true).performClick().performTextInput(sampleServer.baseUrl)
        composeRule.onNodeWithTag("env-quick-add-variable-button", useUnmergedTree = true).performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("env-tab-secrets", useUnmergedTree = true).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("env-quick-add-secret-name", useUnmergedTree = true).performClick().performTextInput("client_id")
        composeRule.onNodeWithTag("env-quick-add-secret-path", useUnmergedTree = true).performClick().performTextInput(EmbeddedMockVaultServerRule.DEFAULT_PATH)
        composeRule.onNodeWithTag("env-quick-add-secret-button", useUnmergedTree = true).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("env-save-button", useUnmergedTree = true).performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("url-input", useUnmergedTree = true)
            .performTextReplacement("{{baseUrl}}/api/echo-full?client={{_secret.client_id}}")
        composeRule.waitForIdle()

        // Step 2: Configure invalid Vault token in Settings UI and confirm Connection Failed
        composeRule.onNodeWithTag("settings-button", useUnmergedTree = true).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("settings-dialog", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("settings-section-secrets", useUnmergedTree = true).performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("vault-server-url", useUnmergedTree = true)
            .performScrollTo()
            .performTextReplacement(vaultServer.baseUrl)
        composeRule.onNodeWithTag("vault-token", useUnmergedTree = true)
            .performScrollTo()
            .performTextReplacement("wrong-vault-token")
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("vault-test-connection-btn", useUnmergedTree = true)
            .performScrollTo()
            .performClick()
        waitForVaultStatusBadge("Connection Failed")
        composeRule.onNodeWithTag("settings-close-button", useUnmergedTree = true).performClick()
        composeRule.waitForIdle()

        // Step 3: Attempt Send and confirm clean error handling
        composeRule.onNodeWithTag("send-button", useUnmergedTree = true).performClick()
        composeRule.waitUntil(timeoutMillis = 10_000) {
            !tab.isLoading && tab.lastError != null
        }
        composeRule.waitForIdle()

        assertEquals(null, tab.response, "Failed Vault auth must abort before sending target request")
        val err = assertNotNull(tab.lastError)
        assertTrue(
            err.contains("403") || err.contains("permission denied", ignoreCase = true) || err.contains("authentication failed", ignoreCase = true),
            "Expected Vault permission/auth error, got: $err",
        )
        composeRule.onNodeWithTag("send-button", useUnmergedTree = true).assertIsDisplayed()

        // Step 4: Fix Vault token in Settings UI, confirm Connected, and verify recovery on Send
        composeRule.onNodeWithTag("settings-button", useUnmergedTree = true).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("settings-section-secrets", useUnmergedTree = true).performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("vault-token", useUnmergedTree = true)
            .performScrollTo()
            .performTextReplacement(vaultServer.token)
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("vault-test-connection-btn", useUnmergedTree = true)
            .performScrollTo()
            .performClick()
        waitForVaultStatusBadge("Connected")
        composeRule.onNodeWithTag("settings-close-button", useUnmergedTree = true).performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("send-button", useUnmergedTree = true).performClick()
        composeRule.waitUntil(timeoutMillis = 15_000) {
            !tab.isLoading && tab.response != null
        }
        composeRule.waitForIdle()

        val recoveredResponse = assertNotNull(tab.response)
        assertEquals(200, recoveredResponse.statusCode)
        val echoed = Json.parseToJsonElement(recoveredResponse.bodyText).jsonObject
        assertEquals(
            EmbeddedMockVaultServerRule.DEFAULT_CLIENT_ID,
            echoed["params"]!!.jsonObject["client"]?.jsonPrimitive?.content,
        )
    }
}

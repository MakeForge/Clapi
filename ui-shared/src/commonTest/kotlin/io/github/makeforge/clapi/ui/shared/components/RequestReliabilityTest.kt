// Modified by MakeForge (2026)
package io.github.makeforge.clapi.ui.shared.components

import io.github.makeforge.clapi.ui.shared.components.executor.*

import io.github.makeforge.clapi.core.model.AuthType
import io.github.makeforge.clapi.core.model.AuthConfig
import io.github.makeforge.clapi.core.model.BodyType
import io.github.makeforge.clapi.core.model.FormEntryType
import io.github.makeforge.clapi.core.model.HttpMethodType
import io.github.makeforge.clapi.core.model.KeyValueEntry
import io.github.makeforge.clapi.core.model.McpConnectionConfig
import io.github.makeforge.clapi.core.model.McpHttpMode
import io.github.makeforge.clapi.core.model.McpOAuthConfig
import io.github.makeforge.clapi.core.model.McpOAuthGrantType
import io.github.makeforge.clapi.core.model.McpRoot
import io.github.makeforge.clapi.core.model.McpSamplingMode
import io.github.makeforge.clapi.core.model.McpTransportType
import io.github.makeforge.clapi.ui.shared.persistence.ImportExportRepository
import io.github.makeforge.clapi.ui.shared.state.AppState
import io.github.makeforge.clapi.ui.shared.state.CollectionNode
import io.github.makeforge.clapi.ui.shared.state.MutableFormDataRow
import io.github.makeforge.clapi.ui.shared.state.MutableKeyValue
import io.github.makeforge.clapi.ui.shared.state.RequestTabState
import io.github.makeforge.clapi.ui.shared.state.parseQueryPairs
import io.github.makeforge.clapi.ui.shared.state.splitRequestUrl
import io.github.makeforge.clapi.ui.shared.state.syncParamsFromUrl
import io.github.makeforge.clapi.ui.shared.state.syncUrlFromParams
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RequestReliabilityTest {
    @Test
    fun query_codec_decodes_once_and_rebuilds_literal_values_and_templates() {
        val tab = RequestTabState(url = "https://example.test/path?x=1&x=2&space=a%20b&plus=a%2Bb&literal=a+b&and=a%26b&eq=a%3Db&pct=%25&unicode=%E2%9C%93&empty=&token={{value}}#part")
        syncParamsFromUrl(tab, tab.url)
        assertEquals(listOf("1", "2"), tab.params.filter { it.key == "x" }.map { it.value })
        assertEquals("a+b", tab.params.first { it.key == "plus" }.value)
        assertEquals("a+b", tab.params.first { it.key == "literal" }.value)
        assertEquals("a&b", tab.params.first { it.key == "and" }.value)
        assertEquals("✓", tab.params.first { it.key == "unicode" }.value)
        syncUrlFromParams(tab)
        assertTrue(tab.url.contains("plus=a%2Bb"))
        assertTrue(tab.url.contains("literal=a%2Bb"))
        assertTrue(tab.url.contains("and=a%26b"))
        assertTrue(tab.url.contains("pct=%25"))
        assertTrue(tab.url.contains("token={{value}}"))
        assertTrue(tab.url.endsWith("#part"))
        assertEquals(listOf("1", "2"), parseQueryPairs(splitRequestUrl(tab.url).query).filter { it.first == "x" }.map { it.second })
    }

    @Test
    fun graphql_tab_prepares_envelope_instead_of_unused_raw_content() {
        val tab = RequestTabState().apply { bodyType = BodyType.GRAPHQL; bodyContent = "query { users { id } }" }
        val body = buildRequestBody(tab, tab.bodyContent)
        assertEquals(null, body.content)
        assertEquals("query { users { id } }", body.graphQl?.query)
        assertTrue(buildCurlCommand(tab).contains("query"))
        assertTrue(buildPythonCommand(tab).contains("query"))
    }

    @Test
    fun explicit_api_key_placement_is_normalized_with_legacy_fallback() {
        val tab = RequestTabState().apply {
            authType = AuthType.API_KEY
            authApiKey = "api_key"
            authApiValue = ""
            authApiPlacement = "QUERY"
        }
        val prepared = prepareTabRequest(tab)
        assertEquals("query", prepared.auth.placement)
        assertEquals(null, prepared.auth.params["placement"])
        assertEquals("query", effectiveApiKeyPlacement(prepared.auth))
        assertEquals(
            "query",
            effectiveApiKeyPlacement(
                AuthConfig(
                    AuthType.API_KEY,
                    mapOf("key" to "legacy", "placement" to "query"),
                ),
            ),
        )

        tab.authApiPlacement = "some-invalid-value"
        assertEquals("header", prepareTabRequest(tab).auth.placement)
    }

    @Test
    fun every_dirty_notification_advances_autosave_revision_and_mcp_headers_affect_dirty() {
        val tab = RequestTabState()
        tab.bodyType = BodyType.JSON
        tab.bodyContent = "abc"
        tab.markSaved()
        val first = tab.persistenceRevision
        tab.bodyContent = "xyz"
        tab.markDirty()
        assertEquals(first + 1, tab.persistenceRevision)
        assertTrue(tab.isDirty)
        tab.markSaved()
        val mcpTab = RequestTabState.mcp()
        mcpTab.markSaved()
        mcpTab.mcpConfig = mcpTab.mcpConfig.copy(headers = listOf(KeyValueEntry("X-MCP", "changed")))
        mcpTab.markDirty()
        assertTrue(mcpTab.isDirty)
        val a = mcpTab.mcpConfig.copy(
            args = listOf("--mode", "dev"), env = mapOf("A" to "1", "B" to "2"),
            workingDir = "/tmp/service", oauth = McpOAuthConfig(redirectPort = 9000),
        )
        mcpTab.mcpConfig = a
        val fingerprint = mcpTab.mcpClientFingerprint()
        mcpTab.mcpConfig = a.copy(env = mapOf("B" to "2", "A" to "1"))
        assertEquals(fingerprint, mcpTab.mcpClientFingerprint())
        mcpTab.mcpConfig = a.copy(oauth = a.oauth?.copy(redirectPort = 9001))
        assertTrue(fingerprint != mcpTab.mcpClientFingerprint())
    }

    @Test
    fun mcp_fingerprint_changes_for_every_persisted_configuration_field() {
        val tab = RequestTabState.mcp()
        fun fingerprint(config: McpConnectionConfig): String {
            tab.mcpConfig = config
            return tab.mcpClientFingerprint()
        }
        fun assertChanged(label: String, original: McpConnectionConfig, changed: McpConnectionConfig) {
            assertTrue(fingerprint(original) != fingerprint(changed), "Fingerprint omitted $label")
        }

        val base = McpConnectionConfig()
        listOf(
            "transport" to base.copy(transport = McpTransportType.STDIO),
            "httpMode" to base.copy(httpMode = McpHttpMode.LEGACY_2024_11_05),
            "url" to base.copy(url = "https://mcp.test"),
            "command" to base.copy(command = "node"),
            "args" to base.copy(args = listOf("server.js")),
            "env" to base.copy(env = mapOf("TOKEN" to "secret")),
            "workingDir" to base.copy(workingDir = "/tmp/mcp"),
            "samplingMode" to base.copy(samplingMode = McpSamplingMode.FORWARD_LLM),
            "samplingForwardUrl" to base.copy(samplingForwardUrl = "https://llm.test"),
            "samplingForwardToken" to base.copy(samplingForwardToken = "token"),
            "samplingMaxTokens" to base.copy(samplingMaxTokens = 512),
            "autoRespondElicitation" to base.copy(autoRespondElicitation = false),
        ).forEach { (label, changed) -> assertChanged(label, base, changed) }

        val headerBase = base.copy(headers = listOf(KeyValueEntry("X-Key", "value")))
        listOf(
            "header key" to headerBase.copy(headers = listOf(KeyValueEntry("X-Other", "value"))),
            "header value" to headerBase.copy(headers = listOf(KeyValueEntry("X-Key", "other"))),
            "header enabled" to headerBase.copy(headers = listOf(KeyValueEntry("X-Key", "value", enabled = false))),
            "header secret" to headerBase.copy(headers = listOf(KeyValueEntry("X-Key", "value", secret = true))),
        ).forEach { (label, changed) -> assertChanged(label, headerBase, changed) }

        val authBase = base.copy(auth = AuthConfig(AuthType.API_KEY, mapOf("key" to "X-Key"), "header"))
        listOf(
            "auth type" to authBase.copy(auth = authBase.auth.copy(type = AuthType.BEARER)),
            "auth params" to authBase.copy(auth = authBase.auth.copy(params = mapOf("key" to "X-Other"))),
            "auth placement" to authBase.copy(auth = authBase.auth.copy(placement = "query")),
        ).forEach { (label, changed) -> assertChanged(label, authBase, changed) }

        val rootBase = base.copy(roots = listOf(McpRoot("file:///one", "one")))
        assertChanged("root uri", rootBase, rootBase.copy(roots = listOf(McpRoot("file:///two", "one"))))
        assertChanged("root name", rootBase, rootBase.copy(roots = listOf(McpRoot("file:///one", "two"))))

        val oauth = McpOAuthConfig()
        val oauthBase = base.copy(oauth = oauth)
        listOf(
            "oauth authServerUrl" to oauth.copy(authServerUrl = "https://auth.test"),
            "oauth clientId" to oauth.copy(clientId = "client"),
            "oauth clientSecret" to oauth.copy(clientSecret = "secret"),
            "oauth scopes" to oauth.copy(scopes = listOf("tools:read")),
            "oauth redirectPort" to oauth.copy(redirectPort = 8100),
            "oauth redirectUri" to oauth.copy(redirectUri = "http://localhost/callback"),
            "oauth useDcr" to oauth.copy(useDcr = false),
            "oauth useDiscovery" to oauth.copy(useDiscovery = false),
            "oauth grantType" to oauth.copy(grantType = McpOAuthGrantType.CLIENT_CREDENTIALS),
            "oauth accessToken" to oauth.copy(accessToken = "access"),
            "oauth refreshToken" to oauth.copy(refreshToken = "refresh"),
            "oauth tokenType" to oauth.copy(tokenType = "DPoP"),
            "oauth expiresAtEpochMillis" to oauth.copy(expiresAtEpochMillis = 123L),
            "oauth resource" to oauth.copy(resource = "https://resource.test"),
        ).forEach { (label, changed) ->
            assertChanged(label, oauthBase, oauthBase.copy(oauth = changed))
        }
    }

    @Test
    fun collection_roundtrip_preserves_disabled_repeated_secret_rows_and_api_placement() {
        val state = AppState(openDefaultTab = false)
        val request = CollectionNode(
            id = "request", name = "Rows", method = HttpMethodType.GET,
            url = "https://example.test/path?x=1&x=2",
            queryEntries = listOf(
                KeyValueEntry("x", "1", secret = true),
                KeyValueEntry("x", "2"),
                KeyValueEntry("disabled", "value", enabled = false),
            ),
            headerEntries = listOf(
                KeyValueEntry("X-Repeat", "one", secret = true),
                KeyValueEntry("X-Repeat", "two"),
                KeyValueEntry("X-Off", "no", enabled = false),
            ),
            authType = AuthType.API_KEY, authApiKey = "key", authApiValue = "secret",
            authApiPlacement = "query",
        )
        state.collections.add(CollectionNode("collection", "Collection", isFolder = true).also { it.children.add(request) })
        val serialized = ImportExportRepository.exportCollectionToString(state.collections.single())
        assertTrue(serialized.contains("\"headerEntries\""))
        assertTrue(serialized.contains("\"queryEntries\""))
        assertTrue(serialized.contains("\"headers\""))
        val loaded = AppState(openDefaultTab = false)
        ImportExportRepository.importCollectionFromString(loaded, serialized)
        val node = loaded.collections.single().children.single()
        assertEquals(request.queryEntries, node.queryEntries)
        assertEquals(request.headerEntries, node.headerEntries)
        assertEquals("query", node.authApiPlacement)
        assertFalse(node.url.orEmpty().contains("disabled="))
        loaded.openRequest(node.id, node.name, HttpMethodType.GET, node.url.orEmpty())
        assertEquals(listOf("1", "2", "value"), loaded.activeTab!!.params.map { it.value })
        assertFalse(loaded.activeTab!!.params.last().enabled)
        assertEquals(listOf("one", "two", "no"), loaded.activeTab!!.headers.map { it.value })
    }

    @Test
    fun copy_menu_disables_unrepresentable_bodies_and_duplicate_headers() {
        val state = AppState()
        val tab = state.activeTab!!
        tab.headers.add(MutableKeyValue("X-Repeat", "one"))
        tab.headers.add(MutableKeyValue("X-Repeat", "two"))
        val options = buildCopyFormats(tab, state)
        assertTrue(options.first().available)
        assertFalse(options[1].available)
        assertFalse(options[2].available)
        assertTrue(options[1].reason.orEmpty().contains("Duplicate"))
        tab.bodyType = BodyType.FORM_DATA
        tab.formRows.add(MutableFormDataRow("file", FormEntryType.FILE, "attachment.txt", bytesBase64 = "YQ=="))
        assertTrue(buildCopyFormats(tab, state).all { !it.available && it.reason.orEmpty().contains("file") })
    }

    @Test
    fun opencollection_import_parses_query_params_headers_and_api_key_auth() {
        val doc = """
            {
              "opencollection": "1.0.0",
              "info": { "name": "Collection" },
              "items": [
                {
                  "info": { "name": "Old", "type": "http" },
                  "http": {
                    "method": "GET",
                    "url": "https://example.test/?x=1&x=2",
                    "headers": [{ "name": "X-Old", "value": "yes" }],
                    "auth": { "type": "apikey", "key": "key", "value": "value", "placement": "header" }
                  }
                }
              ]
            }
        """.trimIndent()
        val state = AppState(openDefaultTab = false)
        ImportExportRepository.importCollectionFromString(state, doc)
        val node = state.collections.single().children.single()
        assertEquals(emptyList(), node.queryEntries)
        assertEquals(listOf(KeyValueEntry("X-Old", "yes", enabled = true)), node.headerEntries)
        state.openRequest(node.id, node.name, HttpMethodType.GET, node.url.orEmpty())
        assertEquals(listOf("X-Old"), state.activeTab!!.headers.map { it.key })
        assertEquals("header", state.activeTab!!.authApiPlacement)
    }
}

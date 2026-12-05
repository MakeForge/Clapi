// Modified by MakeForge (2026)
package io.github.makeforge.clapi.mcp.server

import io.github.makeforge.clapi.core.model.McpReadResourceResult
import io.github.makeforge.clapi.core.model.McpToolResult
import io.github.makeforge.clapi.mcp.server.backend.HeadlessWorkspaceBackend
import io.github.makeforge.clapi.mcp.server.docs.McpDocReadResultDto
import io.github.makeforge.clapi.mcp.server.docs.McpDocsListResultDto
import io.github.makeforge.clapi.mcp.server.docs.McpDocsRepository
import io.github.makeforge.clapi.mcp.server.docs.McpDocsSearchResultDto
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class DocsToolsAndResourcesTest {

    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun `bundled docs index excludes low-value pages and strips VitePress markup`() {
        val entries = McpDocsRepository.loadBundledEntries()
        assertTrue(entries.size >= 40, "Expected at least 40 bundled docs pages, got ${entries.size}")

        val slugs = entries.map { it.slug }.toSet()
        // High-value pages must be present
        assertTrue("automation/api-reference" in slugs)
        assertTrue("organization/environments/dynamic-variables" in slugs)
        assertTrue("automation/mock-servers/yaml-reference" in slugs)
        assertTrue("automation/mock-servers/dynamic-responses" in slugs)

        // Excluded marketing/UI/empty pages must be absent
        assertFalse("index" in slugs)
        assertFalse("quickstart/installation" in slugs)
        assertFalse("settings/shortcuts" in slugs)
        assertFalse("settings/import-export/import" in slugs)
        assertTrue(slugs.none { it.startsWith("settings/about/") })

        // Every bundled page must be clean and populated
        for (entry in entries) {
            assertTrue(entry.title.isNotBlank(), "Blank title on ${entry.slug}")
            assertTrue(entry.description.isNotBlank(), "Blank description on ${entry.slug}")
            assertTrue(entry.category.isNotBlank(), "Blank category on ${entry.slug}")
            assertTrue(entry.content.isNotBlank(), "Blank content on ${entry.slug}")
            assertFalse(entry.content.contains("class=\"badges\""), "Unstripped badges on ${entry.slug}")
            assertFalse(entry.content.contains("<ThemedScreenshot"), "Unstripped ThemedScreenshot on ${entry.slug}")
            assertFalse(entry.content.contains("<InstallCommand"), "Unstripped InstallCommand on ${entry.slug}")
            assertFalse(entry.content.contains("<code v-pre>"), "Unstripped v-pre code tag on ${entry.slug}")
        }
    }

    @Test
    fun `clapi_docs tool supports list search and full or section-scoped read`() = runTest {
        val server = ClapiMcpServer(backend = HeadlessWorkspaceBackend())

        // 1. List with category filter
        val listTool = callDocsTool(server, buildJsonObject {
            put("action", "list")
            put("category", "automation/scripting")
        })
        assertFalse(listTool.isError)
        val listDto = json.decodeFromString(McpDocsListResultDto.serializer(), listTool.content.first().text!!)
        assertTrue(listDto.docs.any { it.slug == "automation/api-reference" })
        assertTrue(listDto.docs.all { it.category == "automation/scripting" })

        // 2. Search for clapi.expect
        val searchExpect = callDocsTool(server, buildJsonObject {
            put("action", "search")
            put("query", "clapi.expect")
            put("limit", 5)
        })
        assertFalse(searchExpect.isError)
        val expectDto = json.decodeFromString(McpDocsSearchResultDto.serializer(), searchExpect.content.first().text!!)
        assertTrue(expectDto.hits.isNotEmpty())
        assertEquals("automation/api-reference", expectDto.hits.first().slug)
        assertTrue(expectDto.hits.first().snippet.isNotBlank())

        // 3. Search for Faker variable
        val searchFaker = callDocsTool(server, buildJsonObject {
            put("action", "search")
            put("query", "\$randomEmail")
        })
        assertFalse(searchFaker.isError)
        val fakerDto = json.decodeFromString(McpDocsSearchResultDto.serializer(), searchFaker.content.first().text!!)
        assertTrue(fakerDto.hits.any { it.slug == "organization/environments/dynamic-variables" })

        // 4. Full page read
        val fullRead = callDocsTool(server, buildJsonObject {
            put("action", "read")
            put("slug", "organization/environments/dynamic-variables")
        })
        assertFalse(fullRead.isError)
        val fullDto = json.decodeFromString(McpDocReadResultDto.serializer(), fullRead.content.first().text!!)
        assertTrue(fullDto.content.contains("`{{\$guid}}`"))

        // 5. Section-scoped read returns a smaller focused excerpt
        val sectionRead = callDocsTool(server, buildJsonObject {
            put("action", "read")
            put("slug", "organization/environments/dynamic-variables")
            put("section", "Built-in Dynamic System Variables")
        })
        assertFalse(sectionRead.isError)
        val sectionDto = json.decodeFromString(McpDocReadResultDto.serializer(), sectionRead.content.first().text!!)
        assertEquals("Built-in Dynamic System Variables", sectionDto.section)
        assertTrue(sectionDto.content.startsWith("## Built-in Dynamic System Variables"))
        assertTrue(sectionDto.content.contains("`{{\$randomEmail}}`"))
        assertTrue(sectionDto.charCount < fullDto.charCount)

        // 6. Unknown section returns helpful error listing available headings
        val badSection = callDocsTool(server, buildJsonObject {
            put("action", "read")
            put("slug", "automation/api-reference")
            put("section", "Does Not Exist")
        })
        assertTrue(badSection.isError)
        assertTrue(badSection.content.first().text!!.contains("Available headings:"))

        // 7. Unknown slug returns helpful error
        val badSlug = callDocsTool(server, buildJsonObject {
            put("action", "read")
            put("slug", "no/such/page")
        })
        assertTrue(badSlug.isError)
        assertTrue(badSlug.content.first().text!!.contains("not found"))
    }

    @Test
    fun `clapi docs resources expose catalog JSON and cleaned page Markdown`() = runTest {
        val server = ClapiMcpServer(backend = HeadlessWorkspaceBackend())

        // 1. Static resource clapi://docs
        val indexResp = server.handleJsonRpc(
            """{"jsonrpc":"2.0","id":10,"method":"resources/read","params":{"uri":"clapi://docs"}}"""
        )
        val indexRes = json.decodeFromJsonElement(McpReadResourceResult.serializer(), indexResp!!["result"]!!)
        val indexContent = indexRes.contents.first()
        assertEquals("application/json", indexContent.mimeType)
        val catalog = json.decodeFromString(McpDocsListResultDto.serializer(), indexContent.text!!)
        assertTrue(catalog.total >= 40)
        assertTrue(catalog.docs.any { it.slug == "automation/api-reference" })

        // 2. Template resource clapi://docs/{slug}
        val pageResp = server.handleJsonRpc(
            """{"jsonrpc":"2.0","id":11,"method":"resources/read","params":{"uri":"clapi://docs/automation/api-reference"}}"""
        )
        val pageRes = json.decodeFromJsonElement(McpReadResourceResult.serializer(), pageResp!!["result"]!!)
        val pageContent = pageRes.contents.first()
        assertEquals("text/markdown", pageContent.mimeType)
        assertNotNull(pageContent.text)
        assertTrue(pageContent.text!!.contains("clapi.expect"))
        assertFalse(pageContent.text!!.contains("class=\"badges\""))

        // 3. URL-encoded nested slug also resolves
        val encodedResp = server.handleJsonRpc(
            """{"jsonrpc":"2.0","id":12,"method":"resources/read","params":{"uri":"clapi://docs/automation%2Fapi-reference"}}"""
        )
        val encodedRes = json.decodeFromJsonElement(McpReadResourceResult.serializer(), encodedResp!!["result"]!!)
        assertEquals("text/markdown", encodedRes.contents.first().mimeType)
        assertEquals(pageContent.text, encodedRes.contents.first().text)
    }

    private suspend fun callDocsTool(server: ClapiMcpServer, arguments: kotlinx.serialization.json.JsonObject): McpToolResult {
        val resp = server.handleJsonRpc(
            buildJsonObject {
                put("jsonrpc", "2.0")
                put("id", 1)
                put("method", "tools/call")
                put("params", buildJsonObject {
                    put("name", "clapi_docs")
                    put("arguments", arguments)
                })
            }.toString()
        )
        return json.decodeFromJsonElement(McpToolResult.serializer(), resp!!["result"]!!)
    }
}

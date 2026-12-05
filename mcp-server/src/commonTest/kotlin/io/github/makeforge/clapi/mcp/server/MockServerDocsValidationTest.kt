package io.github.makeforge.clapi.mcp.server

import io.github.makeforge.clapi.core.model.McpListPromptsResult
import io.github.makeforge.clapi.core.model.McpListResourceTemplatesResult
import io.github.makeforge.clapi.core.model.McpListResourcesResult
import io.github.makeforge.clapi.core.model.McpListToolsResult
import io.github.makeforge.clapi.core.storage.mockserver.MockServerSchemaValidator
import io.github.makeforge.clapi.core.storage.mockserver.MockServerSerializer
import io.github.makeforge.clapi.mcp.server.backend.HeadlessWorkspaceBackend
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Automated documentation guardrail (T049):
 * 1. Extracts every YAML code block containing `clapiMock:` from markdown files under `docs/mock-servers`
 *    and asserts zero YAML/JSON Schema validation errors via [MockServerSchemaValidator].
 * 2. Asserts every documented `clapi_*_mock_*` tool, `clapi://mocks*` resource, and
 *    mock server prompt in `docs/mock-servers/mcp-automation.md` exists in [ClapiMcpServer].
 */
class MockServerDocsValidationTest {

    private val json = Json { ignoreUnknownKeys = true }

    private fun resolveDocsDir(): File {
        var cursor = File(System.getProperty("user.dir")).absoluteFile
        repeat(4) {
            val candidate = File(cursor, "docs/mock-servers")
            if (candidate.isDirectory) return candidate
            cursor = cursor.parentFile ?: return candidate
        }
        error("Could not locate docs/mock-servers directory from ${System.getProperty("user.dir")}")
    }

    @Test
    fun allDocumentedClapiMockYamlExamplesPassSchemaValidation() {
        val docsDir = resolveDocsDir()
        val mdFiles = docsDir.listFiles { f -> f.isFile && f.extension == "md" }?.sortedBy { it.name }.orEmpty()
        assertTrue(mdFiles.size >= 5, "Expected at least 5 markdown files in docs/mock-servers, found ${mdFiles.map { it.name }}")

        val yamlFenceRegex = Regex("```yaml\\s*\\n([\\s\\S]*?)\\n```")
        val validator = MockServerSchemaValidator()
        var validatedCount = 0

        for (file in mdFiles) {
            val content = file.readText()
            yamlFenceRegex.findAll(content).forEachIndexed { idx, match ->
                val block = match.groupValues[1].trim()
                if (!block.contains("clapiMock:")) return@forEachIndexed
                val parsed = MockServerSerializer.parseAndValidate(block, validator)
                assertTrue(
                    parsed.isValid,
                    "Schema validation failed for ${file.name} YAML block #${idx + 1}: ${parsed.issues}",
                )
                validatedCount++
            }
        }
        assertTrue(validatedCount >= 5, "Expected at least 5 clapiMock YAML examples across docs/mock-servers, found $validatedCount")
    }

    @Test
    fun allDocumentedMcpMockToolsResourcesAndPromptsExistInServer() = runTest {
        val docsDir = resolveDocsDir()
        val mcpDoc = File(docsDir, "mcp-automation.md").readText()

        val tempDir = File.createTempFile("clapi_docs_mcp_", "").apply { delete(); mkdirs() }
        try {
            val backend = HeadlessWorkspaceBackend(baseDirectory = tempDir.absolutePath)
            val server = ClapiMcpServer(backend)

            val toolsResp = server.handleJsonRpc("""{"jsonrpc":"2.0","id":1,"method":"tools/list"}""")!!
            val registeredTools = json.decodeFromJsonElement(McpListToolsResult.serializer(), toolsResp["result"]!!)
                .tools.map { it.name }.toSet()

            val resResp = server.handleJsonRpc("""{"jsonrpc":"2.0","id":2,"method":"resources/list"}""")!!
            val registeredResources = json.decodeFromJsonElement(McpListResourcesResult.serializer(), resResp["result"]!!)
                .resources.map { it.uri }.toSet()

            val tplResp = server.handleJsonRpc("""{"jsonrpc":"2.0","id":3,"method":"resources/templates/list"}""")!!
            val registeredTemplates = json.decodeFromJsonElement(McpListResourceTemplatesResult.serializer(), tplResp["result"]!!)
                .resourceTemplates.map { it.uriTemplate }.toSet()
            val allResourceUris = registeredResources + registeredTemplates

            val promptsResp = server.handleJsonRpc("""{"jsonrpc":"2.0","id":4,"method":"prompts/list"}""")!!
            val registeredPrompts = json.decodeFromJsonElement(McpListPromptsResult.serializer(), promptsResp["result"]!!)
                .prompts.map { it.name }.toSet()

            val documentedTools = Regex("""`(clapi_[a-z0-9_]*mock[a-z0-9_]*)`""")
                .findAll(mcpDoc).map { it.groupValues[1] }.toSet()
            assertTrue(documentedTools.size == 8, "Expected 8 documented mock MCP tools, found $documentedTools")
            documentedTools.forEach { toolName ->
                assertTrue(toolName in registeredTools, "Documented MCP tool '$toolName' is not registered in ClapiMcpServer")
            }

            val documentedResources = Regex("""`(clapi://mocks[^`]*)`""")
                .findAll(mcpDoc).map { it.groupValues[1] }.toSet()
            assertTrue(documentedResources.size == 4, "Expected 4 documented mock MCP resources, found $documentedResources")
            documentedResources.forEach { uri ->
                assertTrue(uri in allResourceUris, "Documented MCP resource '$uri' is not registered in ClapiMcpServer")
            }

            val expectedPrompts = setOf("create_mock_from_collection", "mock_unmatched_traffic")
            expectedPrompts.forEach { promptName ->
                assertTrue(mcpDoc.contains(promptName), "Expected prompt '$promptName' to be documented in mcp-automation.md")
                assertTrue(promptName in registeredPrompts, "Documented MCP prompt '$promptName' is not registered in ClapiMcpServer")
            }
        } finally {
            tempDir.deleteRecursively()
        }
    }
}

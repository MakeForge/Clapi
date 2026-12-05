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
 * 1. Extracts every YAML code block containing `clapiMock:` from markdown files under
 *    `docs/automation/mock-servers` and `docs/automation/mcp-server` and asserts zero
 *    YAML/JSON Schema validation errors via [MockServerSchemaValidator].
 * 2. Asserts every documented `clapi_*_mock_*` tool, `clapi://mocks*` resource, and
 *    mock server prompt in `docs/automation/mcp-server/` exists in [ClapiMcpServer].
 */
class MockServerDocsValidationTest {

    private val json = Json { ignoreUnknownKeys = true }

    private fun resolveAutomationDocsDir(): File {
        var cursor = File(System.getProperty("user.dir")).absoluteFile
        repeat(4) {
            val candidate = File(cursor, "docs/automation")
            if (candidate.isDirectory) return candidate
            cursor = cursor.parentFile ?: return candidate
        }
        error("Could not locate docs/automation directory from ${System.getProperty("user.dir")}")
    }

    @Test
    fun allDocumentedClapiMockYamlExamplesPassSchemaValidation() {
        val automationDir = resolveAutomationDocsDir()
        val mockDocsDir = File(automationDir, "mock-servers")
        val mcpDocsDir = File(automationDir, "mcp-server")
        val mockMdFiles = mockDocsDir.listFiles { f -> f.isFile && f.extension == "md" }?.sortedBy { it.name }.orEmpty()
        val mcpMdFiles = mcpDocsDir.listFiles { f -> f.isFile && f.extension == "md" }?.sortedBy { it.name }.orEmpty()
        val mockFileNames = mockMdFiles.map { it.name }.toSet()
        assertTrue(mockMdFiles.size >= 7, "Expected at least 7 markdown files in docs/automation/mock-servers, found $mockFileNames")
        assertTrue("http.md" in mockFileNames, "Expected http.md in docs/automation/mock-servers")
        assertTrue("graphql.md" in mockFileNames, "Expected graphql.md in docs/automation/mock-servers")
        assertTrue("grpc.md" in mockFileNames, "Expected grpc.md in docs/automation/mock-servers")

        val allMdFiles = mockMdFiles + mcpMdFiles
        val yamlFenceRegex = Regex("```yaml\\s*\\n([\\s\\S]*?)\\n```")
        val validator = MockServerSchemaValidator()
        var validatedCount = 0
        val protocolsValidated = mutableSetOf<String>()

        for (file in allMdFiles) {
            val content = file.readText()
            yamlFenceRegex.findAll(content).forEachIndexed { idx, match ->
                val block = match.groupValues[1].trim()
                if (!block.contains("clapiMock:")) return@forEachIndexed
                val parsed = MockServerSerializer.parseAndValidate(block, validator)
                assertTrue(
                    parsed.isValid,
                    "Schema validation failed for ${file.name} YAML block #${idx + 1}: ${parsed.issues}",
                )
                parsed.document?.protocol?.name?.lowercase()?.let { protocolsValidated.add(it) }
                validatedCount++
            }
        }
        assertTrue(validatedCount >= 10, "Expected at least 10 clapiMock YAML examples across docs/automation, found $validatedCount")
        assertTrue(
            protocolsValidated.containsAll(setOf("http", "graphql", "grpc")),
            "Expected http, graphql, and grpc YAML examples to all be validated, found $protocolsValidated",
        )
    }

    @Test
    fun allDocumentedMcpMockToolsResourcesAndPromptsExistInServer() = runTest {
        val mcpDocsDir = File(resolveAutomationDocsDir(), "mcp-server")
        val indexDoc = File(mcpDocsDir, "index.md").readText()
        val resourcesDoc = File(mcpDocsDir, "resources.md").readText()
        val toolsDoc = File(mcpDocsDir, "tools.md").readText()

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
                .findAll(toolsDoc).map { it.groupValues[1] }.toSet()
            assertTrue(documentedTools.size == 8, "Expected 8 documented mock MCP tools in tools.md, found $documentedTools")
            documentedTools.forEach { toolName ->
                assertTrue(toolName in registeredTools, "Documented MCP tool '$toolName' is not registered in ClapiMcpServer")
            }

            val documentedResources = Regex("""`(clapi://mocks[^`]*)`""")
                .findAll(resourcesDoc).map { it.groupValues[1] }.toSet()
            assertTrue(documentedResources.size == 4, "Expected 4 documented mock MCP resources in resources.md, found $documentedResources")
            documentedResources.forEach { uri ->
                assertTrue(uri in allResourceUris, "Documented MCP resource '$uri' is not registered in ClapiMcpServer")
            }

            val expectedPrompts = setOf("create_mock_from_collection", "mock_unmatched_traffic")
            expectedPrompts.forEach { promptName ->
                assertTrue(indexDoc.contains(promptName), "Expected prompt '$promptName' to be documented in mcp-server/index.md")
                assertTrue(promptName in registeredPrompts, "Documented MCP prompt '$promptName' is not registered in ClapiMcpServer")
            }
        } finally {
            tempDir.deleteRecursively()
        }
    }
}

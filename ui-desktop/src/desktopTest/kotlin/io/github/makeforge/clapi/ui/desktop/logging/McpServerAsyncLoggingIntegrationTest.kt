package io.github.makeforge.clapi.ui.desktop.logging

import io.github.makeforge.clapi.core.logging.AppLogging
import io.github.makeforge.clapi.mcp.server.ClapiMcpServer
import io.github.makeforge.clapi.mcp.server.McpServerLogging
import io.github.makeforge.clapi.mcp.server.backend.HeadlessWorkspaceBackend
import io.github.makeforge.clapi.ui.shared.state.DiagnosticsLogState
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import java.io.File
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class McpServerAsyncLoggingIntegrationTest {

    private lateinit var testDir: File
    private lateinit var diagnostics: DiagnosticsLogState

    @Before
    fun setup() {
        testDir = File(System.getProperty("java.io.tmpdir"), "clapi-mcp-async-logs")
        testDir.mkdirs()
        UiLogDispatcher.unbind()
        diagnostics = DiagnosticsLogState()
    }

    @After
    fun tearDown() {
        UiLogDispatcher.unbind()
    }

    @Test
    fun mcpServerLogsRouteToDedicatedAsyncFileAndMcpLogsTabOnly() = runBlocking {
        val logDir = LogDirectoryConfigurator.configure(arrayOf("--dir", testDir.absolutePath))
        UiLogDispatcher.bind(diagnostics)

        val uniqueSuffix = System.currentTimeMillis().toString()
        val mcpMarker = "MCP_ONLY_EVENT_$uniqueSuffix"
        val appMarker = "APP_ONLY_EVENT_$uniqueSuffix"

        McpServerLogging.info { mcpMarker }
        AppLogging.logger("AppGeneralTest").info { appMarker }

        // Exercise real MCP server protocol requests so initialize + tools/list + tools/call emit logs.
        val server = ClapiMcpServer(backend = HeadlessWorkspaceBackend())
        val session = server.getOrCreateSession("abcd1234-test-session")
        server.handleJsonRpc(
            """{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-06-18","clientInfo":{"name":"TestClient","version":"1.0"}}}""",
            session,
        )
        server.handleJsonRpc("""{"jsonrpc":"2.0","id":2,"method":"tools/list"}""", session)
        server.handleJsonRpc(
            """{"jsonrpc":"2.0","id":3,"method":"tools/call","params":{"name":"clapi_list_tree","arguments":{}}}""",
            session,
        )

        // Wait for Tinylog's async writing thread (which may still be draining prior tests' logs)
        // to dispatch to both file writers and the UI writer.
        val effectiveLogDir = File(System.getProperty("clapi.log.dir") ?: logDir.absolutePath)
        val deadlineNanos = System.nanoTime() + 5_000_000_000L
        while (System.nanoTime() < deadlineNanos) {
            ClapiRollingFileWriter.flushCurrent()
            UiLogDispatcher.drainQueue()
            val uiReady =
                diagnostics.mcpServerLogs.any { it.message.contains(mcpMarker) } &&
                    diagnostics.mcpServerLogs.any { it.message.contains("initialize client=TestClient@1.0") } &&
                    diagnostics.mcpServerLogs.any { it.message.contains("tools/call clapi_list_tree -> OK") } &&
                    diagnostics.consoleLogs.any { it.message.contains(appMarker) }
            val mcpText = (effectiveLogDir.listFiles { _, name -> name.startsWith("mcp-server") } ?: emptyArray())
                .joinToString("\n") { runCatching { it.readText() }.getOrDefault("") }
            val appText = (effectiveLogDir.listFiles { _, name -> name.startsWith("clapi") } ?: emptyArray())
                .joinToString("\n") { runCatching { it.readText() }.getOrDefault("") }
            if (uiReady &&
                mcpText.contains(mcpMarker) &&
                mcpText.contains("tools/call clapi_list_tree -> OK") &&
                appText.contains(appMarker)
            ) {
                break
            }
            Thread.sleep(25)
        }
        ClapiRollingFileWriter.flushCurrent()
        UiLogDispatcher.drainQueue()

        // 1. UI routing isolation: MCP logs go to mcpServerLogs, general logs go to consoleLogs
        assertTrue(
            diagnostics.mcpServerLogs.any { it.message.contains(mcpMarker) },
            "MCP Logs tab should receive MCP server marker",
        )
        assertTrue(
            diagnostics.mcpServerLogs.any { it.message.contains("initialize client=TestClient@1.0") },
            "MCP Logs tab should record MCP initialize handshake",
        )
        assertTrue(
            diagnostics.mcpServerLogs.any { it.message.contains("tools/call clapi_list_tree -> OK") },
            "MCP Logs tab should record MCP tool calls",
        )
        assertFalse(
            diagnostics.mcpServerLogs.any { it.message.contains(appMarker) },
            "MCP Logs tab must not receive general app logs",
        )
        assertTrue(
            diagnostics.consoleLogs.any { it.message.contains(appMarker) },
            "Console tab should receive general app logs",
        )
        assertFalse(
            diagnostics.consoleLogs.any { it.message.contains(mcpMarker) },
            "Console tab must not receive MCP-server-only logs",
        )

        // 2. Async file routing isolation: mcp-server.log gets MCP logs; clapi.log gets general app logs
        val mcpLogFiles = effectiveLogDir.listFiles { _, name -> name.startsWith("mcp-server") } ?: emptyArray()
        val appLogFiles = effectiveLogDir.listFiles { _, name -> name.startsWith("clapi") } ?: emptyArray()

        assertTrue(mcpLogFiles.isNotEmpty(), "Expected dedicated mcp-server*.log file in $effectiveLogDir")
        val mcpFileContents = mcpLogFiles.joinToString("\n") { runCatching { it.readText() }.getOrDefault("") }
        val appFileContents = appLogFiles.joinToString("\n") { runCatching { it.readText() }.getOrDefault("") }

        assertTrue(mcpFileContents.contains(mcpMarker), "mcp-server.log should contain MCP server log entry")
        assertTrue(
            mcpFileContents.contains("tools/call clapi_list_tree -> OK"),
            "mcp-server.log should contain MCP tool call log",
        )
        assertFalse(mcpFileContents.contains(appMarker), "mcp-server.log must not contain general app logs")
        assertTrue(appFileContents.contains(appMarker), "clapi.log should contain general app log entry")
        assertFalse(appFileContents.contains(mcpMarker), "clapi.log must not duplicate MCP-server-only logs")
    }
}

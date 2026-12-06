package io.github.makeforge.clapi.ui.shared.mcp.server

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.makeforge.clapi.mcp.server.ClapiMcpServer
import io.github.makeforge.clapi.mcp.server.McpServerLogging
import io.github.makeforge.clapi.mcp.server.transport.KtorMcpServerHost
import io.github.makeforge.clapi.ui.shared.build.GeneratedBuildInfo
import io.github.makeforge.clapi.ui.shared.state.AppState

/**
 * Manages the lifecycle of the embedded Ktor HTTP MCP Server inside Clapi Desktop.
 */
class EmbeddedMcpServerController(
    private val appState: AppState,
) {
    val backend: AppStateWorkspaceBackend = AppStateWorkspaceBackend(appState)
    val mcpServer: ClapiMcpServer = ClapiMcpServer(
        backend = backend,
        serverVersion = GeneratedBuildInfo.APP_VERSION,
    )

    private var host: KtorMcpServerHost? = null

    var isRunning by mutableStateOf(false)
        private set

    var activePort by mutableStateOf(3333)
        private set

    var lastError by mutableStateOf<String?>(null)
        private set

    val endpointUrl: String
        get() = "http://127.0.0.1:$activePort/mcp"

    val legacySseUrl: String
        get() = "http://127.0.0.1:$activePort/mcp/sse"

    @Synchronized
    fun start(
        port: Int = appState.settings.mcpServerPort,
        maxBindAttempts: Int = 2,
        bindRetryDelayMs: Long = 100L,
    ): Boolean {
        stop()
        val safePort = port.coerceIn(0, 65535)
        val attempts = maxBindAttempts.coerceAtLeast(1)
        var lastException: Exception? = null
        for (attempt in 1..attempts) {
            try {
                val newHost = KtorMcpServerHost(
                    mcpServer = mcpServer,
                    host = "127.0.0.1",
                    requestedPort = safePort,
                )
                newHost.start()
                host = newHost
                activePort = newHost.actualPort
                isRunning = true
                lastError = null
                return true
            } catch (e: Exception) {
                lastException = e
                if (isBindException(e) && attempt < attempts) {
                    McpServerLogging.warn {
                        "Port 127.0.0.1:$safePort busy (attempt $attempt/$attempts); retrying in ${bindRetryDelayMs} ms"
                    }
                    runCatching { Thread.sleep(bindRetryDelayMs) }
                } else {
                    break
                }
            }
        }
        host = null
        isRunning = false
        lastError = lastException?.message ?: "Failed to bind MCP server on 127.0.0.1:$safePort"
        McpServerLogging.error { "Embedded MCP server failed to start on 127.0.0.1:$safePort: $lastError" }
        return false
    }

    @Synchronized
    fun stop() {
        val current = host
        host = null
        isRunning = false
        current?.stop()
    }

    @Synchronized
    fun applySettings(
        maxBindAttempts: Int = 2,
        bindRetryDelayMs: Long = 100L,
    ) {
        if (appState.settings.mcpServerEnabled) {
            if (!isRunning || activePort != appState.settings.mcpServerPort) {
                start(
                    port = appState.settings.mcpServerPort,
                    maxBindAttempts = maxBindAttempts,
                    bindRetryDelayMs = bindRetryDelayMs,
                )
            }
        } else {
            if (isRunning) {
                stop()
            }
        }
    }

    private fun isBindException(error: Throwable?): Boolean {
        var current: Throwable? = error
        while (current != null) {
            if (current is java.net.BindException) return true
            current = current.cause
        }
        return false
    }
}

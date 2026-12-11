package io.github.makeforge.clapi.ui.desktop.logging

import io.github.makeforge.clapi.core.logging.AppLogging
import io.github.makeforge.clapi.ui.shared.state.ConsoleEntry
import io.github.makeforge.clapi.ui.shared.state.DiagnosticsLogState
import io.github.makeforge.clapi.ui.shared.state.LogLevel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.tinylog.Level
import org.tinylog.core.LogEntry
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

object UiLogDispatcher {
    @Volatile
    private var diagnosticsState: DiagnosticsLogState? = null
    private val queueLock = ReentrantLock()
    private val drainLock = ReentrantLock()
    private val pendingQueue = ArrayDeque<ConsoleEntry>()
    private val pendingMcpQueue = ArrayDeque<ConsoleEntry>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val isFlushScheduled = AtomicBoolean(false)

    fun bind(state: DiagnosticsLogState) {
        drainLock.withLock {
            diagnosticsState = state
            drainQueueLocked(state)
        }
    }

    fun clear() {
        queueLock.withLock {
            pendingQueue.clear()
            pendingMcpQueue.clear()
        }
    }

    fun unbind() {
        drainLock.withLock {
            diagnosticsState = null
            queueLock.withLock {
                pendingQueue.clear()
                pendingMcpQueue.clear()
            }
        }
    }

    fun dispatch(logEntry: LogEntry) {
        val level = when (logEntry.level) {
            Level.ERROR -> LogLevel.ERROR
            Level.WARN -> LogLevel.WARNING
            Level.INFO -> LogLevel.INFO
            Level.DEBUG, Level.TRACE -> LogLevel.INFO
            else -> LogLevel.INFO
        }
        val baseMsg = logEntry.message ?: ""
        val exMsg = logEntry.exception?.let { " - ${it.message ?: it::class.simpleName}" } ?: ""
        val timestamp = runCatching { logEntry.timestamp?.toDate()?.time }.getOrNull() ?: System.currentTimeMillis()
        val isMcpServer = logEntry.tag == AppLogging.MCP_SERVER_TAG

        if (isMcpServer) {
            val entry = ConsoleEntry(
                message = "$baseMsg$exMsg",
                level = level,
                timestamp = timestamp,
            )
            queueLock.withLock {
                pendingMcpQueue.addLast(entry)
                while (pendingMcpQueue.size > DiagnosticsLogState.MAX_MCP_SERVER_LOGS) {
                    pendingMcpQueue.removeFirst()
                }
            }
        } else {
            val prefix = logEntry.className?.substringAfterLast('.') ?: "App"
            val entry = ConsoleEntry(
                message = "[$prefix] $baseMsg$exMsg",
                level = level,
                timestamp = timestamp,
            )
            queueLock.withLock {
                pendingQueue.addLast(entry)
                while (pendingQueue.size > DiagnosticsLogState.MAX_CONSOLE_LOGS) {
                    pendingQueue.removeFirst()
                }
            }
        }

        if (diagnosticsState != null) {
            scheduleBatchDrain()
        }
    }

    private fun scheduleBatchDrain() {
        if (!isFlushScheduled.compareAndSet(false, true)) return
        scope.launch {
            delay(50)
            isFlushScheduled.set(false)
            drainQueue()
        }
    }

    fun drainQueue() {
        drainLock.withLock {
            val state = diagnosticsState ?: return
            drainQueueLocked(state)
        }
    }

    private fun drainQueueLocked(state: DiagnosticsLogState) {
        val batch: List<ConsoleEntry>
        val mcpBatch: List<ConsoleEntry>
        queueLock.withLock {
            batch = if (pendingQueue.isEmpty()) {
                emptyList()
            } else {
                ArrayList(pendingQueue).also { pendingQueue.clear() }
            }
            mcpBatch = if (pendingMcpQueue.isEmpty()) {
                emptyList()
            } else {
                ArrayList(pendingMcpQueue).also { pendingMcpQueue.clear() }
            }
        }
        if (batch.isNotEmpty()) {
            state.appendBatch(batch)
        }
        if (mcpBatch.isNotEmpty()) {
            state.appendMcpBatch(mcpBatch)
        }
    }

    fun flush() {
        if (diagnosticsState != null) {
            scheduleBatchDrain()
        }
    }

    fun close() {
        drainQueue()
    }
}

package io.github.makeforge.clapi.ui.shared.state

import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.snapshots.SnapshotStateList

/**
 * Encapsulates bounded diagnostic log buffers (`consoleLogs`, `networkEventLogs`, and `mcpServerLogs`)
 * to prevent unbounded heap growth during long-running sessions.
 */
class DiagnosticsLogState {
    val consoleLogs: SnapshotStateList<ConsoleEntry> = mutableStateListOf()
    val networkEventLogs: SnapshotStateList<ConsoleEntry> = mutableStateListOf()
    val mcpServerLogs: SnapshotStateList<ConsoleEntry> = mutableStateListOf()

    fun log(message: String, level: LogLevel = LogLevel.INFO) {
        prependBounded(consoleLogs, ConsoleEntry(message, level), MAX_CONSOLE_LOGS)
    }

    fun logMcpServer(message: String, level: LogLevel = LogLevel.INFO) {
        prependBounded(mcpServerLogs, ConsoleEntry(message, level), MAX_MCP_SERVER_LOGS)
    }

    fun appendBatch(entries: List<ConsoleEntry>) {
        appendBatchTo(consoleLogs, entries, MAX_CONSOLE_LOGS)
    }

    fun appendMcpBatch(entries: List<ConsoleEntry>) {
        appendBatchTo(mcpServerLogs, entries, MAX_MCP_SERVER_LOGS)
    }

    private fun appendBatchTo(
        target: SnapshotStateList<ConsoleEntry>,
        entries: List<ConsoleEntry>,
        maxEntries: Int,
    ) {
        if (entries.isEmpty()) return
        val toAdd = entries.takeLast(maxEntries).reversed()
        val totalAfter = target.size + toAdd.size
        if (totalAfter > maxEntries) {
            val overflow = totalAfter - maxEntries
            val removeCount = minOf(overflow, target.size)
            if (removeCount > 0) {
                target.removeRange(target.size - removeCount, target.size)
            }
        }
        target.addAll(0, toAdd)
    }

    fun logNetworkEvent(
        message: String,
        level: LogLevel = LogLevel.INFO,
        echoToConsole: Boolean = true,
    ) {
        val entry = ConsoleEntry(message, level)
        prependBounded(networkEventLogs, entry, MAX_NETWORK_EVENT_LOGS)
        if (echoToConsole) {
            prependBounded(consoleLogs, entry, MAX_CONSOLE_LOGS)
        }
    }

    private fun <T> prependBounded(
        list: SnapshotStateList<T>,
        item: T,
        maxEntries: Int,
    ) {
        if (list.size >= maxEntries) {
            list.removeRange(maxEntries - 1, list.size)
        }
        list.add(0, item)
    }

    companion object {
        const val MAX_CONSOLE_LOGS = 1_000
        const val MAX_NETWORK_EVENT_LOGS = 1_000
        const val MAX_MCP_SERVER_LOGS = 1_000
        const val MAX_HISTORY_ITEMS = 500
    }
}

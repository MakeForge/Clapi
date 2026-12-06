package io.github.makeforge.clapi.mcp.server

import io.github.makeforge.clapi.core.logging.AppLogging
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * Dedicated, zero-exfiltration logging facade for Clapi's MCP Server.
 *
 * Every log entry is tagged with [AppLogging.mcpServerMarker] (`MCP_SERVER`) so Tinylog routes
 * entries asynchronously to `mcp-server.log` and the desktop UI routes them exclusively to the
 * bottom bar's **MCP Logs** view (never polluting stdout in stdio mode or the general Console tab).
 */
object McpServerLogging {
    private val logger = AppLogging.logger("ClapiMcpServer")
    private val marker = AppLogging.mcpServerMarker

    private const val MAX_SCALAR_VALUE_LEN = 80
    private const val MAX_MESSAGE_LEN = 300
    private const val MAX_ARG_ENTRIES = 8

    /**
     * Strict allowlist of non-sensitive MCP tool argument keys whose short scalar values are safe
     * to surface in operational logs. Any key outside this set (or containing sensitive substrings)
     * is logged by key name only so secrets, tokens, headers, scripts, and payloads never leak.
     */
    private val SAFE_ARGUMENT_KEYS: Set<String> = setOf(
        "action",
        "collection",
        "collectionId",
        "collectionName",
        "direction",
        "enabled",
        "env",
        "environment",
        "environmentId",
        "environmentName",
        "folder",
        "folderId",
        "format",
        "id",
        "idOrPath",
        "jsonPath",
        "kind",
        "limit",
        "maxBodyLength",
        "maxMessages",
        "method",
        "mockServerId",
        "mode",
        "name",
        "offset",
        "operation",
        "page",
        "parentId",
        "path",
        "port",
        "protocol",
        "query",
        "requestId",
        "routeId",
        "section",
        "slug",
        "status",
        "target",
        "targetPath",
        "timeoutMs",
        "topic",
        "type",
        "uri",
    )

    private val SENSITIVE_KEY_FRAGMENTS: List<String> = listOf(
        "secret",
        "token",
        "password",
        "passwd",
        "credential",
        "auth",
        "cookie",
        "header",
        "apikey",
        "api_key",
        "private",
        "bearer",
        "signature",
        "value",
        "body",
        "payload",
        "script",
        "content",
    )

    fun debug(message: () -> String) {
        logger.debug(marker) { sanitizeLine(message()) }
    }

    fun info(message: () -> String) {
        logger.info(marker) { sanitizeLine(message()) }
    }

    fun warn(message: () -> String) {
        logger.warn(marker) { sanitizeLine(message()) }
    }

    fun warn(throwable: Throwable, message: () -> String) {
        logger.warn(marker, throwable) { sanitizeLine(message()) }
    }

    fun error(message: () -> String) {
        logger.error(marker) { sanitizeLine(message()) }
    }

    fun error(throwable: Throwable, message: () -> String) {
        logger.error(marker, throwable) { sanitizeLine(message()) }
    }

    fun shortSessionId(sessionId: String?): String =
        sessionId?.trim()?.takeIf { it.isNotEmpty() }?.take(8) ?: "-"

    /**
     * Produces a concise, secret-safe summary of MCP tool call arguments.
     * Example: `idOrPath="Users API/Create User", headers=<redacted>, body=<redacted>`
     */
    fun summarizeArguments(args: JsonObject): String {
        if (args.isEmpty()) return ""
        val entries = args.entries.take(MAX_ARG_ENTRIES).map { (key, value) ->
            if (isSafeKey(key)) {
                "$key=${formatSafeValue(value)}"
            } else {
                "$key=<redacted>"
            }
        }
        val suffix = if (args.size > MAX_ARG_ENTRIES) ", +${args.size - MAX_ARG_ENTRIES} more" else ""
        return entries.joinToString(", ") + suffix
    }

    fun sanitizeSummary(text: String?, maxLength: Int = MAX_MESSAGE_LEN): String {
        if (text.isNullOrBlank()) return ""
        val singleLine = sanitizeLine(text).trim()
        return if (singleLine.length <= maxLength) {
            singleLine
        } else {
            singleLine.take(maxLength - 1) + "…"
        }
    }

    private fun isSafeKey(key: String): Boolean {
        val lower = key.lowercase()
        if (SENSITIVE_KEY_FRAGMENTS.any { lower.contains(it) }) return false
        return key in SAFE_ARGUMENT_KEYS
    }

    private fun formatSafeValue(element: JsonElement): String = when (element) {
        is JsonNull -> "null"
        is JsonPrimitive -> {
            val raw = element.contentOrNull ?: return "null"
            val cleaned = sanitizeLine(raw)
            val truncated = if (cleaned.length > MAX_SCALAR_VALUE_LEN) {
                cleaned.take(MAX_SCALAR_VALUE_LEN - 1) + "…"
            } else {
                cleaned
            }
            if (element.isString) "\"$truncated\"" else truncated
        }
        is JsonArray -> "[${element.size} items]"
        is JsonObject -> "{${element.size} fields}"
    }

    private fun sanitizeLine(raw: String): String =
        raw.replace('\r', ' ').replace('\n', ' ')
}

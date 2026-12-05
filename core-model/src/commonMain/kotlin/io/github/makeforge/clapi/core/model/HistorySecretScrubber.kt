// Modified by MakeForge (2026)
package io.github.makeforge.clapi.core.model

import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

/**
 * Shared Zero-Exfiltration Secret Scrubbing Pipeline used by execution history capture
 * and Clapi MCP Server sanitization.
 */
object HistorySecretScrubber {

    const val MASKED_SECRET_PLACEHOLDER = "********"
    const val REDACTED_SECRET_PLACEHOLDER = "[REDACTED_SECRET]"
    const val MIN_SCRUB_SECRET_LENGTH = 4

    val SENSITIVE_HEADER_NAMES: Set<String> = setOf(
        "authorization",
        "proxy-authorization",
        "x-api-key",
        "api-key",
        "token",
        "cookie",
        "set-cookie",
        "x-auth-token",
    )

    private val AUTH_SCHEME_PREFIXES = listOf("Bearer ", "Basic ", "Digest ", "Token ")

    fun isSensitiveHeader(headerName: String): Boolean =
        headerName.trim().lowercase() in SENSITIVE_HEADER_NAMES

    fun maskHeaderValue(headerName: String, rawValue: String, isSecretFlagged: Boolean = false): String {
        if (!isSecretFlagged && !isSensitiveHeader(headerName)) {
            return rawValue
        }
        val trimmed = rawValue.trim()
        for (prefix in AUTH_SCHEME_PREFIXES) {
            if (trimmed.startsWith(prefix, ignoreCase = true)) {
                val canonicalPrefix = trimmed.substring(0, prefix.length)
                return "$canonicalPrefix$MASKED_SECRET_PLACEHOLDER"
            }
        }
        return MASKED_SECRET_PLACEHOLDER
    }

    @OptIn(ExperimentalEncodingApi::class)
    fun expandScrubCandidates(
        rawSecrets: Iterable<String>,
        basicAuthPairs: Iterable<Pair<String, String>> = emptyList(),
    ): List<String> {
        val candidates = mutableSetOf<String>()
        for (secret in rawSecrets) {
            val trimmed = secret.trim()
            if (trimmed.length >= MIN_SCRUB_SECRET_LENGTH && trimmed != MASKED_SECRET_PLACEHOLDER) {
                candidates.add(trimmed)
                val formUrlEncoded = encodeUrlComponent(trimmed, plusForSpace = true)
                if (formUrlEncoded.length >= MIN_SCRUB_SECRET_LENGTH) {
                    candidates.add(formUrlEncoded)
                }
                val pctUrlEncoded = encodeUrlComponent(trimmed, plusForSpace = false)
                if (pctUrlEncoded.length >= MIN_SCRUB_SECRET_LENGTH) {
                    candidates.add(pctUrlEncoded)
                }
            }
        }
        for ((user, pass) in basicAuthPairs) {
            if (pass.trim().length >= MIN_SCRUB_SECRET_LENGTH && pass.trim() != MASKED_SECRET_PLACEHOLDER) {
                val encoded = Base64.encode("$user:$pass".encodeToByteArray())
                if (encoded.length >= MIN_SCRUB_SECRET_LENGTH) {
                    candidates.add(encoded)
                }
            }
        }
        return candidates.sortedByDescending { it.length }
    }

    fun scrubText(
        text: String,
        knownSecrets: Iterable<String>,
        basicAuthPairs: Iterable<Pair<String, String>> = emptyList(),
    ): String {
        if (text.isEmpty()) return text
        val candidates = expandScrubCandidates(knownSecrets, basicAuthPairs)
        return scrubTextWithExpandedCandidates(text, candidates)
    }

    fun scrubTextWithExpandedCandidates(text: String, candidates: List<String>): String {
        if (text.isEmpty() || candidates.isEmpty()) return text
        var result = text
        for (secret in candidates) {
            if (result.contains(secret)) {
                result = result.replace(secret, REDACTED_SECRET_PLACEHOLDER)
            }
        }
        return result
    }

    fun sanitizeKeyValue(
        entry: HistoryKeyValue,
        expandedSecrets: List<String>,
        checkSensitiveHeaderName: Boolean = true,
    ): HistoryKeyValue {
        val isSensitive = entry.secret || (checkSensitiveHeaderName && isSensitiveHeader(entry.key))
        val maskedValue = if (isSensitive) {
            maskHeaderValue(entry.key, entry.value, isSecretFlagged = true)
        } else {
            scrubTextWithExpandedCandidates(entry.value, expandedSecrets)
        }
        return entry.copy(
            value = maskedValue,
            secret = isSensitive,
        )
    }

    fun sanitizeRequestSnapshot(
        snapshot: HistoryRequestSnapshot,
        knownSecrets: Iterable<String>,
        basicAuthPairs: Iterable<Pair<String, String>> = emptyList(),
    ): HistoryRequestSnapshot {
        val expanded = expandScrubCandidates(knownSecrets, basicAuthPairs)
        return snapshot.copy(
            url = scrubTextWithExpandedCandidates(snapshot.url, expanded),
            rawUrlTemplate = snapshot.rawUrlTemplate?.let { scrubTextWithExpandedCandidates(it, expanded) },
            queryParams = snapshot.queryParams.map {
                sanitizeKeyValue(it, expanded, checkSensitiveHeaderName = false)
            },
            headers = snapshot.headers.map {
                sanitizeKeyValue(it, expanded, checkSensitiveHeaderName = true)
            },
            authSummary = snapshot.authSummary?.let { scrubTextWithExpandedCandidates(it, expanded) },
            bodyText = snapshot.bodyText?.let { scrubTextWithExpandedCandidates(it, expanded) },
            protocolExtras = snapshot.protocolExtras.mapValues { (_, v) ->
                scrubTextWithExpandedCandidates(v, expanded)
            },
        )
    }

    fun sanitizeResponseSnapshot(
        snapshot: HistoryResponseSnapshot,
        knownSecrets: Iterable<String>,
        basicAuthPairs: Iterable<Pair<String, String>> = emptyList(),
    ): HistoryResponseSnapshot {
        val expanded = expandScrubCandidates(knownSecrets, basicAuthPairs)
        return snapshot.copy(
            statusText = scrubTextWithExpandedCandidates(snapshot.statusText, expanded),
            errorMessage = snapshot.errorMessage?.let { scrubTextWithExpandedCandidates(it, expanded) },
            headers = snapshot.headers.map {
                sanitizeKeyValue(it, expanded, checkSensitiveHeaderName = true)
            },
            bodyText = snapshot.bodyText?.let { scrubTextWithExpandedCandidates(it, expanded) },
            assertions = snapshot.assertions.map { a ->
                a.copy(
                    name = scrubTextWithExpandedCandidates(a.name, expanded),
                    message = a.message?.let { scrubTextWithExpandedCandidates(it, expanded) },
                )
            },
            scriptLogs = snapshot.scriptLogs.map { scrubTextWithExpandedCandidates(it, expanded) },
            scriptError = snapshot.scriptError?.let { scrubTextWithExpandedCandidates(it, expanded) },
        )
    }

    private fun encodeUrlComponent(value: String, plusForSpace: Boolean): String {
        val bytes = value.encodeToByteArray()
        val sb = StringBuilder(bytes.size * 2)
        for (b in bytes) {
            val c = b.toInt() and 0xFF
            when {
                c in 'a'.code..'z'.code ||
                    c in 'A'.code..'Z'.code ||
                    c in '0'.code..'9'.code ||
                    c == '-'.code || c == '_'.code || c == '.'.code ||
                    (plusForSpace && c == '*'.code) ||
                    (!plusForSpace && c == '~'.code) -> sb.append(c.toChar())
                plusForSpace && c == ' '.code -> sb.append('+')
                else -> {
                    sb.append('%')
                    sb.append(HEX_CHARS[(c ushr 4) and 0x0F])
                    sb.append(HEX_CHARS[c and 0x0F])
                }
            }
        }
        return sb.toString()
    }

    private const val HEX_CHARS = "0123456789ABCDEF"
}

// Modified by MakeForge (2026)
package io.github.makeforge.clapi.core.storage.history

import io.github.makeforge.clapi.core.model.HistoryRetentionPolicy

/** Result of bounding a text/binary payload against [HistoryRetentionPolicy.maxBodyBytes]. */
data class BoundedBodyResult(
    val bodyText: String?,
    val originalBytes: Long,
    val truncated: Boolean,
    val binary: Boolean,
)

/**
 * Deterministic UTF-8 code-point truncation, binary content detection, and script log capping
 * for execution history payloads.
 */
object HistoryBodyProcessor {

    private val BINARY_MIME_PREFIXES = listOf("image/", "audio/", "video/", "font/")
    private val BINARY_MIME_EXACT = setOf(
        "application/octet-stream",
        "application/pdf",
        "application/zip",
        "application/gzip",
        "application/x-gzip",
        "application/x-tar",
        "application/x-7z-compressed",
        "application/x-rar-compressed",
        "application/java-archive",
        "application/wasm",
        "application/vnd.ms-excel",
        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
        "application/msword",
        "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
    )

    fun isBinaryContent(contentType: String?, bodyText: String?): Boolean {
        val normalized = contentType?.substringBefore(';')?.trim()?.lowercase().orEmpty()
        if (normalized.isNotEmpty()) {
            if (BINARY_MIME_PREFIXES.any { normalized.startsWith(it) } || normalized in BINARY_MIME_EXACT) {
                // SVG is XML text despite starting with image/
                if (normalized != "image/svg+xml") return true
            }
        }
        if (bodyText != null) {
            val sampleLen = minOf(bodyText.length, 4096)
            for (i in 0 until sampleLen) {
                if (bodyText[i] == '\u0000') return true
            }
        }
        return false
    }

    fun boundRequestBody(
        bodyText: String?,
        maxBodyBytes: Int,
        originalBytesOverride: Long? = null,
    ): BoundedBodyResult {
        if (bodyText.isNullOrEmpty()) {
            return BoundedBodyResult(
                bodyText = bodyText,
                originalBytes = originalBytesOverride ?: 0L,
                truncated = false,
                binary = false,
            )
        }
        val bytes = bodyText.encodeToByteArray()
        val originalBytes = maxOf(originalBytesOverride ?: 0L, bytes.size.toLong())
        if (bytes.size <= maxBodyBytes) {
            return BoundedBodyResult(
                bodyText = bodyText,
                originalBytes = originalBytes,
                truncated = false,
                binary = false,
            )
        }
        val truncatedText = truncateUtf8Safe(bodyText, maxBodyBytes)
        return BoundedBodyResult(
            bodyText = truncatedText,
            originalBytes = originalBytes,
            truncated = true,
            binary = false,
        )
    }

    fun boundResponseBody(
        bodyText: String?,
        contentType: String?,
        captureResponseBodies: Boolean,
        maxBodyBytes: Int,
        originalBytesOverride: Long? = null,
    ): BoundedBodyResult {
        val rawBytes = bodyText?.encodeToByteArray()
        val originalBytes = maxOf(originalBytesOverride ?: 0L, rawBytes?.size?.toLong() ?: 0L)
        if (isBinaryContent(contentType, bodyText)) {
            return BoundedBodyResult(
                bodyText = null,
                originalBytes = originalBytes,
                truncated = false,
                binary = true,
            )
        }
        if (!captureResponseBodies || bodyText == null) {
            return BoundedBodyResult(
                bodyText = null,
                originalBytes = originalBytes,
                truncated = false,
                binary = false,
            )
        }
        if (rawBytes != null && rawBytes.size <= maxBodyBytes) {
            return BoundedBodyResult(
                bodyText = bodyText,
                originalBytes = originalBytes,
                truncated = false,
                binary = false,
            )
        }
        val truncatedText = truncateUtf8Safe(bodyText, maxBodyBytes)
        return BoundedBodyResult(
            bodyText = truncatedText,
            originalBytes = originalBytes,
            truncated = true,
            binary = false,
        )
    }

    fun capScriptLogs(logs: List<String>, maxLines: Int = HistoryRetentionPolicy.MAX_SCRIPT_LOG_LINES): List<String> {
        if (logs.size <= maxLines) return logs
        return logs.take(maxLines)
    }

    /** Truncates [text] so its UTF-8 byte encoding never exceeds [maxBytes] and never splits a surrogate pair. */
    fun truncateUtf8Safe(text: String, maxBytes: Int): String {
        if (maxBytes <= 0 || text.isEmpty()) return ""
        var usedBytes = 0
        var idx = 0
        val len = text.length
        while (idx < len) {
            val ch = text[idx]
            val charUtf8Bytes: Int
            val step: Int
            if (ch.isHighSurrogate() && idx + 1 < len && text[idx + 1].isLowSurrogate()) {
                charUtf8Bytes = 4
                step = 2
            } else if (ch.code <= 0x7F) {
                charUtf8Bytes = 1
                step = 1
            } else if (ch.code <= 0x7FF) {
                charUtf8Bytes = 2
                step = 1
            } else {
                charUtf8Bytes = 3
                step = 1
            }
            if (usedBytes + charUtf8Bytes > maxBytes) break
            usedBytes += charUtf8Bytes
            idx += step
        }
        return text.substring(0, idx)
    }
}

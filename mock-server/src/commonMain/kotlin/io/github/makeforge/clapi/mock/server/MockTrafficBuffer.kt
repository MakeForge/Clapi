package io.github.makeforge.clapi.mock.server

import io.github.makeforge.clapi.core.model.mockserver.MockTrafficEntry
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

const val DEFAULT_MAX_TRAFFIC_ENTRIES = 200
const val DEFAULT_MAX_TRAFFIC_BODY_PREVIEW_BYTES = 65_536

class MockTrafficBuffer(
    val maxEntries: Int = DEFAULT_MAX_TRAFFIC_ENTRIES,
    val maxBodyPreviewBytes: Int = DEFAULT_MAX_TRAFFIC_BODY_PREVIEW_BYTES,
) {
    private val lock = Any()
    private val deque = ArrayDeque<MockTrafficEntry>(maxEntries.coerceAtLeast(1))
    private val _entries = MutableStateFlow<List<MockTrafficEntry>>(emptyList())
    val entries: StateFlow<List<MockTrafficEntry>> = _entries.asStateFlow()

    fun record(entry: MockTrafficEntry) {
        val bounded = enforceBodyCap(entry)
        synchronized(lock) {
            while (deque.size >= maxEntries.coerceAtLeast(1)) {
                deque.removeLast()
            }
            deque.addFirst(bounded)
            _entries.value = deque.toList()
        }
    }

    fun snapshot(): List<MockTrafficEntry> = synchronized(lock) {
        deque.toList()
    }

    fun clear(): Int = synchronized(lock) {
        val count = deque.size
        deque.clear()
        _entries.value = emptyList()
        count
    }

    fun truncateBody(raw: String): Pair<String, Boolean> {
        val bytes = raw.encodeToByteArray()
        if (bytes.size <= maxBodyPreviewBytes) {
            return raw to false
        }
        val truncated = bytes.copyOfRange(0, maxBodyPreviewBytes).decodeToString()
        return truncated to true
    }

    private fun enforceBodyCap(entry: MockTrafficEntry): MockTrafficEntry {
        val (reqBody, reqTrunc) = truncateBody(entry.requestBodyPreview)
        val (resBody, resTrunc) = truncateBody(entry.responseBodyPreview)
        return entry.copy(
            requestBodyPreview = reqBody,
            requestBodyTruncated = entry.requestBodyTruncated || reqTrunc,
            responseBodyPreview = resBody,
            responseBodyTruncated = entry.responseBodyTruncated || resTrunc,
        )
    }
}

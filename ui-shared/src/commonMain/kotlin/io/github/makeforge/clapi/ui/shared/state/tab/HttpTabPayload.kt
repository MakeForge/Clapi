package io.github.makeforge.clapi.ui.shared.state.tab

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.makeforge.clapi.core.model.HttpMethodType
import io.github.makeforge.clapi.core.model.RequestKind
import io.github.makeforge.clapi.ui.shared.state.HeaderKind
import io.github.makeforge.clapi.ui.shared.state.MutableKeyValue
import io.github.makeforge.clapi.ui.shared.state.RequestEditorTab
import io.github.makeforge.clapi.ui.shared.state.SystemHeaderRules

/**
 * Exclusive per-tab state for HTTP requests (`RequestKind.HTTP`).
 * Sole owner of HTTP system header initialization and synchronization (`Content-Type`, `Accept`, `User-Agent`).
 */
class HttpTabPayload(
    method: HttpMethodType = HttpMethodType.GET,
    url: String = "",
) : TabPayload, HasUrl, HasHeaders, HasParams, HasAuth, HasScripts, HasResponse, HasRetry {

    override val snapshotTag: String = "HTTP"
    override val requestKind: RequestKind = RequestKind.HTTP

    var method by mutableStateOf(method)
    override var url by mutableStateOf(url)
    override val urlUndoStack: ArrayDeque<String> = ArrayDeque(32)

    var selectedTab by mutableStateOf(RequestEditorTab.PARAMS)

    override val params = mutableStateListOf<MutableKeyValue>()
    override val headers = mutableStateListOf(
        MutableKeyValue(SystemHeaderRules.CONTENT_TYPE, "application/json", kind = HeaderKind.SYSTEM, keyLocked = true),
        MutableKeyValue(SystemHeaderRules.ACCEPT, "application/json", kind = HeaderKind.SYSTEM, keyLocked = true),
        MutableKeyValue(SystemHeaderRules.USER_AGENT, "Clapi/1.0", kind = HeaderKind.SYSTEM, keyLocked = true),
    )

    val body = HttpBodyState()
    override val auth = AuthState()
    override val scripts = ScriptsState()
    override val retry = RetryConfigState()
    override val responseState = HttpResponseState()

    fun syncSystemHeaders() {
        upsertSystemHeader(
            SystemHeaderRules.CONTENT_TYPE,
            SystemHeaderRules.defaultContentTypeFor(body.bodyType),
            overwriteIfExists = true,
        )
        upsertSystemHeader(SystemHeaderRules.ACCEPT, "application/json", overwriteIfExists = false)
        upsertSystemHeader(SystemHeaderRules.USER_AGENT, "Clapi/1.0", overwriteIfExists = false)
    }

    private fun upsertSystemHeader(key: String, value: String, overwriteIfExists: Boolean = true) {
        val existing = headers.indexOfFirst { it.key.equals(key, ignoreCase = true) }
        if (existing >= 0) {
            if (overwriteIfExists) {
                headers[existing].key = key
                headers[existing].value = value
            }
            headers[existing].kind = HeaderKind.SYSTEM
            headers[existing].keyLocked = true
            return
        }
        headers.add(
            MutableKeyValue(
                key = key,
                value = value,
                enabled = true,
                kind = HeaderKind.SYSTEM,
                keyLocked = true,
            ),
        )
    }

    override fun estimatedPayloadBytes(): Int = body.estimatedBytes() + scripts.estimatedBytes()

    override fun dirtySnapshot(lightweight: Boolean): String = listOf(
        method.name,
        url,
        body.dirtySnapshot(lightweight),
        auth.dirtySnapshot(),
        scripts.dirtySnapshot(lightweight),
        retry.dirtySnapshot(),
        snapshotKeyValues(params),
        snapshotHeaders(headers),
    ).joinToString("#")

    override fun dispose() {
        body.dispose()
    }
}

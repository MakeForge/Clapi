package io.github.makeforge.clapi.ui.shared.state

import io.github.makeforge.clapi.ui.shared.state.tab.HasParams
import io.github.makeforge.clapi.ui.shared.state.tab.HasUrl
import io.ktor.http.decodeURLQueryComponent
import io.ktor.http.encodeURLParameter

/**
 * Pure URL <-> Query Params synchronization helpers extracted from RequestEditor UI.
 */
data class RequestUrlParts(val base: String, val query: String, val fragment: String)

fun syncParamsFromUrl(tab: RequestTabState, url: String) {
    val params = (tab.payload as? HasParams)?.params ?: return
    val parts = splitRequestUrl(url)
    params.clear()
    params.addAll(parseQueryPairs(parts.query).map { MutableKeyValue(key = it.first, value = it.second) })
}

fun syncUrlFromParams(tab: RequestTabState) {
    val urlOwner = tab.payload as? HasUrl ?: return
    val params = (tab.payload as? HasParams)?.params ?: return
    val parts = splitRequestUrl(urlOwner.url)
    val enabled = params.filter { it.enabled && it.key.isNotBlank() }
    val query = encodeOrderedQuery(enabled.map { it.key to it.value }, preserveTemplates = true)
    urlOwner.url = joinRequestUrl(parts.base, query, parts.fragment)
}

fun splitRequestUrl(url: String): RequestUrlParts {
    val hashIdx = url.indexOf('#')
    val withoutFrag = if (hashIdx >= 0) url.substring(0, hashIdx) else url
    val fragment = if (hashIdx >= 0) url.substring(hashIdx + 1) else ""
    val qIdx = withoutFrag.indexOf('?')
    val base = if (qIdx >= 0) withoutFrag.substring(0, qIdx) else withoutFrag
    val query = if (qIdx >= 0 && qIdx < withoutFrag.lastIndex) withoutFrag.substring(qIdx + 1) else ""
    return RequestUrlParts(base, query, fragment)
}

fun joinRequestUrl(base: String, query: String, fragment: String): String {
    val withQuery = if (query.isEmpty()) base else "$base?$query"
    return if (fragment.isEmpty()) withQuery else "$withQuery#$fragment"
}

fun parseQueryPairs(query: String): List<Pair<String, String>> {
    if (query.isEmpty()) return emptyList()
    return query.split('&').mapNotNull { pair ->
        if (pair.isBlank()) return@mapNotNull null
        val eqIdx = pair.indexOf('=')
        when {
            eqIdx < 0 -> decodeQueryComponent(pair) to ""
            eqIdx == 0 -> "" to decodeQueryComponent(pair.substring(1))
            else -> decodeQueryComponent(pair.substring(0, eqIdx)) to
                decodeQueryComponent(pair.substring(eqIdx + 1))
        }
    }
}

private fun decodeQueryComponent(value: String): String =
    runCatching { value.decodeURLQueryComponent() }.getOrDefault(value)

private val templateToken = Regex("\\{\\{[^{}]+}}")

fun encodeQueryComponent(value: String, preserveTemplates: Boolean = false): String {
    if (!preserveTemplates) return value.encodeURLParameter()
    val result = StringBuilder()
    var offset = 0
    templateToken.findAll(value).forEach { match ->
        result.append(value.substring(offset, match.range.first).encodeURLParameter())
        result.append(match.value)
        offset = match.range.last + 1
    }
    result.append(value.substring(offset).encodeURLParameter())
    return result.toString()
}

fun encodeOrderedQuery(entries: List<Pair<String, String>>, preserveTemplates: Boolean = false): String =
    entries.joinToString("&") { (key, value) ->
        "${encodeQueryComponent(key, preserveTemplates)}=${encodeQueryComponent(value, preserveTemplates)}"
    }

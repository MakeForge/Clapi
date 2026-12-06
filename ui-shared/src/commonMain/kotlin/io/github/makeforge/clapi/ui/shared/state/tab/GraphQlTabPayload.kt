package io.github.makeforge.clapi.ui.shared.state.tab

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.makeforge.clapi.core.model.RequestKind
import io.github.makeforge.clapi.core.model.opencollection.GraphQLBody
import io.github.makeforge.clapi.core.model.opencollection.GraphQLBodyVariant
import io.github.makeforge.clapi.ui.shared.state.GraphQLEditorTab
import io.github.makeforge.clapi.ui.shared.state.MutableKeyValue

/**
 * Exclusive per-tab state for GraphQL requests (`RequestKind.GRAPHQL`).
 */
class GraphQlTabPayload(
    url: String = "https://",
) : TabPayload, HasUrl, HasHeaders, HasParams, HasAuth, HasScripts, HasResponse, HasRetry {

    override val snapshotTag: String = "GRAPHQL"
    override val requestKind: RequestKind = RequestKind.GRAPHQL

    override var url by mutableStateOf(url.ifBlank { "https://" })
    override val urlUndoStack: ArrayDeque<String> = ArrayDeque(32)

    var selectedTab by mutableStateOf(GraphQLEditorTab.BODY)
    var httpMethod by mutableStateOf("POST")
    var query by mutableStateOf("query {\n  \n}")
    var variables by mutableStateOf("{\n  \n}")
    val variants = mutableStateListOf<GraphQLBodyVariant>()
    var activeVariantIndex by mutableIntStateOf(0)
    var docs by mutableStateOf("")

    var timeout by mutableStateOf<String?>("inherit")
    var encodeUrl by mutableStateOf<String?>("inherit")
    var followRedirects by mutableStateOf<String?>("inherit")
    var forwardAuthHeader by mutableStateOf<String?>("inherit")
    var maxRedirects by mutableStateOf<String?>("inherit")

    override val headers = mutableStateListOf<MutableKeyValue>()
    override val params = mutableStateListOf<MutableKeyValue>()
    override val auth = AuthState()
    override val scripts = ScriptsState()
    override val retry = RetryConfigState()
    override val responseState = HttpResponseState()

    val activeVariant: GraphQLBodyVariant?
        get() = variants.getOrNull(activeVariantIndex)

    var effectiveQuery: String
        get() = activeVariant?.body?.query ?: query
        set(value) {
            val variant = activeVariant
            if (variant != null && activeVariantIndex in variants.indices) {
                variants[activeVariantIndex] = variant.copy(body = variant.body.copy(query = value))
            } else {
                query = value
            }
        }

    var effectiveVariables: String
        get() = activeVariant?.body?.variables ?: variables
        set(value) {
            val variant = activeVariant
            if (variant != null && activeVariantIndex in variants.indices) {
                variants[activeVariantIndex] = variant.copy(body = variant.body.copy(variables = value))
            } else {
                variables = value
            }
        }

    fun selectVariant(index: Int) {
        if (index !in variants.indices) return
        activeVariantIndex = index
        variants.indices.forEach { i ->
            val v = variants[i]
            variants[i] = v.copy(selected = (i == index))
        }
    }

    fun addVariant() {
        if (variants.isEmpty()) {
            variants.add(
                GraphQLBodyVariant(
                    title = "Default",
                    selected = false,
                    body = GraphQLBody(query = query, variables = variables),
                ),
            )
        }
        val nextNumber = variants.size + 1
        variants.add(
            GraphQLBodyVariant(
                title = "Variant $nextNumber",
                selected = true,
                body = GraphQLBody(query = "query {\n  \n}", variables = "{\n  \n}"),
            ),
        )
        selectVariant(variants.lastIndex)
    }

    fun renameVariant(index: Int, newTitle: String): Boolean {
        val trimmed = newTitle.trim()
        if (trimmed.isEmpty() || index !in variants.indices) return false
        variants[index] = variants[index].copy(title = trimmed)
        return true
    }

    fun deleteVariant(index: Int): Boolean {
        if (variants.size <= 1 || index !in variants.indices) return false
        variants.removeAt(index)
        val clamped = activeVariantIndex.coerceIn(0, variants.lastIndex)
        selectVariant(clamped)
        return true
    }

    override fun estimatedPayloadBytes(): Int =
        query.length + variables.length + docs.length + scripts.estimatedBytes() +
            variants.sumOf { it.body.query.length + (it.body.variables?.length ?: 0) }

    override fun dirtySnapshot(lightweight: Boolean): String = listOf(
        url,
        httpMethod,
        fingerprintText(effectiveQuery, lightweight),
        fingerprintText(effectiveVariables, lightweight),
        variants.joinToString(";") { v ->
            "${v.title}|${v.selected}|${fingerprintText(v.body.query, lightweight)}|${fingerprintText(v.body.variables.orEmpty(), lightweight)}"
        },
        timeout.orEmpty(),
        encodeUrl.orEmpty(),
        followRedirects.orEmpty(),
        forwardAuthHeader.orEmpty(),
        maxRedirects.orEmpty(),
        fingerprintText(docs, lightweight),
        snapshotKeyValues(params),
        snapshotHeaders(headers),
        auth.dirtySnapshot(),
        scripts.dirtySnapshot(lightweight),
        retry.dirtySnapshot(),
    ).joinToString("#")
}

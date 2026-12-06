package io.github.makeforge.clapi.mock.server

import io.github.makeforge.clapi.core.model.mockserver.HttpMockMatch
import io.github.makeforge.clapi.core.model.mockserver.HttpMockRoute
import io.github.makeforge.clapi.core.model.mockserver.MockCorsConfig
import io.github.makeforge.clapi.core.model.mockserver.MockHeader
import io.github.makeforge.clapi.core.model.mockserver.MockServerDocument
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

sealed interface RouteSegment {
    val weight: Int

    data class Static(val literal: String) : RouteSegment {
        override val weight: Int = 3
    }

    data class Param(val name: String) : RouteSegment {
        override val weight: Int = 2
    }

    data object Wildcard : RouteSegment {
        override val weight: Int = 1
    }
}

data class CompiledHttpRoute(
    val route: HttpMockRoute,
    val declarationIndex: Int,
    val normalizedMethod: String,
    val fullPattern: String,
    val segments: List<RouteSegment>,
    val hasWildcard: Boolean,
    val predicateScore: Int = HttpMockRouter.computePredicateScore(route.match),
) : Comparable<CompiledHttpRoute> {

    val effectiveRouteId: String
        get() = route.id?.takeIf { it.isNotBlank() } ?: "route-$declarationIndex"

    val displayPattern: String
        get() = "$normalizedMethod $fullPattern"

    override fun compareTo(other: CompiledHttpRoute): Int {
        val minLen = minOf(segments.size, other.segments.size)
        for (i in 0 until minLen) {
            val wCmp = other.segments[i].weight.compareTo(segments[i].weight)
            if (wCmp != 0) return wCmp
        }
        // Prefer non-wildcard routes over wildcard routes at the same prefix
        if (hasWildcard != other.hasWildcard) {
            return if (hasWildcard) 1 else -1
        }
        // Prefer more specific (longer) segment count
        val lenCmp = other.segments.size.compareTo(segments.size)
        if (lenCmp != 0) return lenCmp
        // Prefer routes with higher request predicate specificity (body/query/headers)
        val predCmp = other.predicateScore.compareTo(predicateScore)
        if (predCmp != 0) return predCmp
        // Preserve declaration order as tie-breaker
        return declarationIndex.compareTo(other.declarationIndex)
    }

    fun match(requestSegments: List<String>): Map<String, String>? {
        if (hasWildcard) {
            val prefixLen = segments.size - 1
            if (requestSegments.size < prefixLen) return null
            val params = linkedMapOf<String, String>()
            for (i in 0 until prefixLen) {
                when (val seg = segments[i]) {
                    is RouteSegment.Static -> if (requestSegments[i] != seg.literal) return null
                    is RouteSegment.Param -> params[seg.name] = requestSegments[i]
                    RouteSegment.Wildcard -> Unit
                }
            }
            val remainder = requestSegments.subList(prefixLen, requestSegments.size).joinToString("/")
            params["*"] = remainder
            return params
        } else {
            if (requestSegments.size != segments.size) return null
            val params = linkedMapOf<String, String>()
            for (i in segments.indices) {
                when (val seg = segments[i]) {
                    is RouteSegment.Static -> if (requestSegments[i] != seg.literal) return null
                    is RouteSegment.Param -> params[seg.name] = requestSegments[i]
                    RouteSegment.Wildcard -> Unit
                }
            }
            return params
        }
    }
}

data class HttpRouteMatch(
    val compiled: CompiledHttpRoute,
    val pathParams: Map<String, String>,
)

data class CompiledHttpMockTable(
    val document: MockServerDocument,
    val compiledRoutes: List<CompiledHttpRoute>,
) {
    val cors: MockCorsConfig
        get() = document.server.cors

    val activeRouteCount: Int
        get() = compiledRoutes.size

    fun match(
        method: String,
        rawPath: String,
        queryParams: Map<String, String> = emptyMap(),
        headers: Map<String, String> = emptyMap(),
        rawBody: String = "",
    ): HttpRouteMatch? {
        val normalizedMethod = method.trim().uppercase()
        val reqSegments = HttpMockRouter.splitPathSegments(rawPath)
        var jsonParsed = false
        var parsedJsonBody: JsonElement? = null

        for (candidate in compiledRoutes) {
            if (candidate.normalizedMethod != normalizedMethod) continue
            val params = candidate.match(reqSegments) ?: continue
            val matchRule = candidate.route.match
            if (matchRule != null) {
                if (matchRule.body.isNotEmpty() && !jsonParsed) {
                    jsonParsed = true
                    parsedJsonBody = HttpMockRouter.parseJsonBodyOrNull(rawBody)
                }
                if (!HttpMockRouter.matchesPredicates(matchRule, queryParams, headers, rawBody, parsedJsonBody)) {
                    continue
                }
            }
            return HttpRouteMatch(compiled = candidate, pathParams = params)
        }
        return null
    }
}

object HttpMockRouter {

    private val BRACE_PARAM_REGEX = Regex("^\\{([^{}/]+)\\}$")
    private val lenientJson = Json { isLenient = true; ignoreUnknownKeys = true }

    internal fun computePredicateScore(match: HttpMockMatch?): Int {
        if (match == null) return 0
        var score = 0
        if (match.bodyText != null) score += 15
        score += match.body.values.sumOf { countJsonLeafPredicates(it) } * 10
        score += match.query.size * 7
        score += match.headers.size * 5
        return score
    }

    private fun countJsonLeafPredicates(element: JsonElement): Int = when (element) {
        is JsonObject -> if (element.isEmpty()) 1 else element.values.sumOf { countJsonLeafPredicates(it) }
        else -> 1
    }

    internal fun parseJsonBodyOrNull(rawBody: String): JsonElement? {
        val trimmed = rawBody.trim()
        if (trimmed.isEmpty()) return null
        val parsed = runCatching { lenientJson.parseToJsonElement(trimmed) }.getOrNull() ?: return null
        return if (parsed is JsonObject || parsed is JsonArray) parsed else null
    }

    internal fun matchesPredicates(
        matchRule: HttpMockMatch,
        queryParams: Map<String, String>,
        headers: Map<String, String>,
        rawBody: String,
        parsedJsonBody: JsonElement?,
    ): Boolean {
        if (matchRule.bodyText != null && rawBody != matchRule.bodyText) {
            return false
        }
        for ((queryKey, expectedVal) in matchRule.query) {
            val actual = queryParams[queryKey]
            if (actual == null || actual != expectedVal) return false
        }
        for ((headerKey, expectedVal) in matchRule.headers) {
            val actual = headers.entries.firstOrNull { it.key.equals(headerKey, ignoreCase = true) }?.value
            if (actual == null || actual != expectedVal) return false
        }
        if (matchRule.body.isNotEmpty()) {
            if (parsedJsonBody == null) return false
            for ((bodyPath, expected) in matchRule.body) {
                val actual = lookupJsonField(parsedJsonBody, bodyPath)
                if (!jsonValuesMatch(actual, expected)) return false
            }
        }
        return true
    }

    private fun lookupJsonField(root: JsonElement, dottedPath: String): JsonElement? {
        if (root is JsonObject && dottedPath in root) {
            return root[dottedPath]
        }
        val segments = dottedPath.split('.').filter { it.isNotEmpty() }
        var current: JsonElement? = root
        for (seg in segments) {
            current = when (current) {
                is JsonObject -> current[seg]
                is JsonArray -> seg.toIntOrNull()?.let { current.getOrNull(it) }
                else -> null
            } ?: return null
        }
        return current
    }

    internal fun jsonValuesMatch(actual: JsonElement?, expected: JsonElement): Boolean {
        if (actual == null) return expected is JsonNull
        if (actual == expected) return true
        return when {
            expected is JsonObject && actual is JsonObject ->
                expected.entries.all { (k, v) -> jsonValuesMatch(actual[k], v) }
            expected is JsonArray && actual is JsonArray ->
                actual.size == expected.size && actual.indices.all { i -> jsonValuesMatch(actual[i], expected[i]) }
            expected is JsonPrimitive && actual is JsonPrimitive ->
                actual.content == expected.content
            else -> false
        }
    }

    fun compile(document: MockServerDocument): CompiledHttpMockTable {
        val basePath = document.server.basePath.trim().trimEnd('/')
        val compiled = document.routes.mapIndexedNotNull { idx, route ->
            if (!route.enabled) return@mapIndexedNotNull null
            val fullPattern = combineBasePath(basePath, route.path)
            val segments = parseRouteSegments(fullPattern)
            CompiledHttpRoute(
                route = route,
                declarationIndex = idx,
                normalizedMethod = route.method.trim().uppercase(),
                fullPattern = fullPattern,
                segments = segments,
                hasWildcard = segments.lastOrNull() is RouteSegment.Wildcard,
            )
        }.sorted()

        return CompiledHttpMockTable(
            document = document,
            compiledRoutes = compiled,
        )
    }

    fun combineBasePath(basePath: String, routePath: String): String {
        val cleanBase = basePath.trim().trimEnd('/')
        val cleanRoute = routePath.trim().let { if (it.startsWith("/")) it else "/$it" }
        if (cleanBase.isEmpty()) return cleanRoute
        if (cleanRoute == "/") return cleanBase
        return "$cleanBase$cleanRoute"
    }

    fun splitPathSegments(rawPath: String): List<String> {
        val pathOnly = rawPath.substringBefore('?').trim()
        if (pathOnly.isEmpty() || pathOnly == "/") return emptyList()
        return pathOnly.trim('/').split('/').filter { it.isNotEmpty() }
    }

    fun parseRouteSegments(pattern: String): List<RouteSegment> {
        val parts = splitPathSegments(pattern)
        return parts.map { part ->
            when {
                part == "*" -> RouteSegment.Wildcard
                part.startsWith(":") && part.length > 1 -> RouteSegment.Param(part.substring(1))
                BRACE_PARAM_REGEX.matches(part) -> {
                    val name = BRACE_PARAM_REGEX.find(part)!!.groupValues[1]
                    RouteSegment.Param(name)
                }
                else -> RouteSegment.Static(part)
            }
        }
    }

    fun buildCorsHeaders(
        cors: MockCorsConfig,
        existingHeaders: List<MockHeader>,
        isPreflight: Boolean,
    ): List<MockHeader> {
        if (!cors.enabled) return emptyList()
        val existingLower = existingHeaders.filter { !it.disabled }.map { it.name.lowercase() }.toSet()
        val out = mutableListOf<MockHeader>()

        fun addIfAbsent(name: String, value: String?) {
            if (!value.isNullOrBlank() && name.lowercase() !in existingLower) {
                out.add(MockHeader(name = name, value = value))
            }
        }

        addIfAbsent("Access-Control-Allow-Origin", cors.allowOrigin)
        if (isPreflight) {
            addIfAbsent("Access-Control-Allow-Methods", cors.allowMethods)
            addIfAbsent("Access-Control-Allow-Headers", cors.allowHeaders)
            cors.maxAgeSeconds?.let { addIfAbsent("Access-Control-Max-Age", it.toString()) }
        } else {
            addIfAbsent("Access-Control-Expose-Headers", cors.exposeHeaders)
        }
        return out
    }

    fun buildUnmatchedJsonBody(method: String, path: String): String =
        buildJsonObject {
            put("error", "Mock route not found")
            put("method", method.uppercase())
            put("path", path)
        }.toString()
}

package io.github.makeforge.clapi.mock.server

import io.github.makeforge.clapi.core.model.mockserver.HttpMockRoute
import io.github.makeforge.clapi.core.model.mockserver.MockCorsConfig
import io.github.makeforge.clapi.core.model.mockserver.MockHeader
import io.github.makeforge.clapi.core.model.mockserver.MockServerDocument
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

    fun match(method: String, rawPath: String): HttpRouteMatch? {
        val normalizedMethod = method.trim().uppercase()
        val reqSegments = HttpMockRouter.splitPathSegments(rawPath)
        for (candidate in compiledRoutes) {
            if (candidate.normalizedMethod != normalizedMethod) continue
            val params = candidate.match(reqSegments)
            if (params != null) {
                return HttpRouteMatch(compiled = candidate, pathParams = params)
            }
        }
        return null
    }
}

object HttpMockRouter {

    private val BRACE_PARAM_REGEX = Regex("^\\{([^{}/]+)\\}$")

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

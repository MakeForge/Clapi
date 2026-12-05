package io.github.makeforge.clapi.mock.server

import io.github.makeforge.clapi.core.model.mockserver.HttpMockResponse
import io.github.makeforge.clapi.core.model.mockserver.HttpMockRoute
import io.github.makeforge.clapi.core.model.mockserver.MockCorsConfig
import io.github.makeforge.clapi.core.model.mockserver.MockHeader
import io.github.makeforge.clapi.core.model.mockserver.MockServerConfig
import io.github.makeforge.clapi.core.model.mockserver.MockServerDocument
import io.github.makeforge.clapi.core.model.mockserver.MockServerInfo
import io.github.makeforge.clapi.core.model.mockserver.SUPPORTED_MOCK_HTTP_METHODS
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class HttpMockRouterTest {

    @Test
    fun matchesAllEightHttpMethodsAndSupportsColonAndBraceParamsAndWildcard() {
        val routes = SUPPORTED_MOCK_HTTP_METHODS.map { method ->
            HttpMockRoute(
                id = "m-$method",
                method = method,
                path = "/echo/:itemId/{subId}",
                response = HttpMockResponse(status = 200, body = method),
            )
        } + HttpMockRoute(
            id = "files-wild",
            method = "GET",
            path = "/files/*",
            response = HttpMockResponse(status = 200, body = "wildcard"),
        )
        val table = HttpMockRouter.compile(
            MockServerDocument(
                info = MockServerInfo("Methods Mock"),
                routes = routes,
            )
        )

        for (method in SUPPORTED_MOCK_HTTP_METHODS) {
            val match = table.match(method, "/echo/42/abc")
            assertNotNull(match, "Expected match for $method")
            assertEquals("m-$method", match.compiled.effectiveRouteId)
            assertEquals("42", match.pathParams["itemId"])
            assertEquals("abc", match.pathParams["subId"])
        }

        val wildMatch = table.match("GET", "/files/a/b/c.txt")
        assertNotNull(wildMatch)
        assertEquals("files-wild", wildMatch.compiled.effectiveRouteId)
        assertEquals("a/b/c.txt", wildMatch.pathParams["*"])
    }

    @Test
    fun resolvesOverlappingRoutesBySpecificityStaticOverParamOverWildcard() {
        // Intentionally declare wildcard first, param second, static last
        val doc = MockServerDocument(
            info = MockServerInfo("Specificity Mock"),
            routes = listOf(
                HttpMockRoute(id = "wild", method = "GET", path = "/users/*", response = HttpMockResponse(body = "wild")),
                HttpMockRoute(id = "param", method = "GET", path = "/users/:id", response = HttpMockResponse(body = "param")),
                HttpMockRoute(id = "static", method = "GET", path = "/users/me", response = HttpMockResponse(body = "static")),
            ),
        )
        val table = HttpMockRouter.compile(doc)

        assertEquals("static", table.match("GET", "/users/me")?.compiled?.effectiveRouteId)
        assertEquals("param", table.match("GET", "/users/123")?.compiled?.effectiveRouteId)
        assertEquals("wild", table.match("GET", "/users/123/posts")?.compiled?.effectiveRouteId)
    }

    @Test
    fun respectsBasePathDisabledRoutesAndDeclarationOrderTieBreak() {
        val doc = MockServerDocument(
            info = MockServerInfo("BasePath Mock"),
            server = MockServerConfig(basePath = "/api/v1"),
            routes = listOf(
                HttpMockRoute(id = "disabled", enabled = false, method = "GET", path = "/health", response = HttpMockResponse(body = "off")),
                HttpMockRoute(id = "first", method = "GET", path = "/health", response = HttpMockResponse(body = "first")),
                HttpMockRoute(id = "second", method = "GET", path = "/health", response = HttpMockResponse(body = "second")),
            ),
        )
        val table = HttpMockRouter.compile(doc)

        assertNull(table.match("GET", "/health"))
        val match = table.match("GET", "/api/v1/health")
        assertNotNull(match)
        assertEquals("first", match.compiled.effectiveRouteId)
    }

    @Test
    fun corsHelperPreservesExplicitHeadersAndBuildsPreflightHeaders() {
        val cors = MockCorsConfig(enabled = true, allowOrigin = "*", maxAgeSeconds = 300)
        val preflight = HttpMockRouter.buildCorsHeaders(cors, emptyList(), isPreflight = true)
        assertTrue(preflight.any { it.name == "Access-Control-Allow-Origin" && it.value == "*" })
        assertTrue(preflight.any { it.name == "Access-Control-Allow-Methods" })
        assertTrue(preflight.any { it.name == "Access-Control-Max-Age" && it.value == "300" })

        val customOrigin = listOf(MockHeader("Access-Control-Allow-Origin", "https://app.local"))
        val normal = HttpMockRouter.buildCorsHeaders(cors, customOrigin, isPreflight = false)
        assertTrue(normal.none { it.name.equals("Access-Control-Allow-Origin", ignoreCase = true) })
    }
}

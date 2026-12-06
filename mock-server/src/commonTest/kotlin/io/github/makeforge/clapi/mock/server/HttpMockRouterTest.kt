package io.github.makeforge.clapi.mock.server

import io.github.makeforge.clapi.core.model.mockserver.HttpMockMatch
import io.github.makeforge.clapi.core.model.mockserver.HttpMockResponse
import io.github.makeforge.clapi.core.model.mockserver.HttpMockRoute
import io.github.makeforge.clapi.core.model.mockserver.MockCorsConfig
import io.github.makeforge.clapi.core.model.mockserver.MockHeader
import io.github.makeforge.clapi.core.model.mockserver.MockServerConfig
import io.github.makeforge.clapi.core.model.mockserver.MockServerDocument
import io.github.makeforge.clapi.core.model.mockserver.MockServerInfo
import io.github.makeforge.clapi.core.model.mockserver.SUPPORTED_MOCK_HTTP_METHODS
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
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

    @Test
    fun matchesBodyQueryHeadersAndBodyTextWithSpecificityOverFallbackRegardlessOfOrder() {
        // Deliberately declare unconstrained fallback FIRST, specific matchers AFTER
        val doc = MockServerDocument(
            info = MockServerInfo("Conditional Mock"),
            routes = listOf(
                HttpMockRoute(
                    id = "fallback-404",
                    method = "POST",
                    path = "/items",
                    response = HttpMockResponse(status = 404, body = """{"error":"not found"}"""),
                ),
                HttpMockRoute(
                    id = "body-foo",
                    method = "POST",
                    path = "/items",
                    match = HttpMockMatch(
                        body = mapOf("text" to JsonPrimitive("foo")),
                    ),
                    response = HttpMockResponse(status = 200, body = """{"ok":true}"""),
                ),
                HttpMockRoute(
                    id = "body-foo-and-header",
                    method = "POST",
                    path = "/items",
                    match = HttpMockMatch(
                        headers = mapOf("x-role" to "admin"),
                        body = mapOf("text" to JsonPrimitive("foo")),
                    ),
                    response = HttpMockResponse(status = 201, body = """{"admin":true}"""),
                ),
                HttpMockRoute(
                    id = "raw-ping",
                    method = "POST",
                    path = "/items",
                    match = HttpMockMatch(bodyText = "ping"),
                    response = HttpMockResponse(status = 202, body = "pong"),
                ),
                HttpMockRoute(
                    id = "query-match",
                    method = "GET",
                    path = "/search",
                    match = HttpMockMatch(query = mapOf("q" to "clapi")),
                    response = HttpMockResponse(status = 200, body = """{"hits":1}"""),
                ),
                HttpMockRoute(
                    id = "query-fallback",
                    method = "GET",
                    path = "/search",
                    response = HttpMockResponse(status = 404, body = """{"hits":0}"""),
                ),
            ),
        )
        val table = HttpMockRouter.compile(doc)

        // body.text == "foo" beats earlier fallback -> 200
        val fooMatch = table.match("POST", "/items", rawBody = """{"text":"foo","extra":1}""")
        assertEquals("body-foo", fooMatch?.compiled?.effectiveRouteId)
        assertEquals(200, fooMatch?.compiled?.route?.response?.status)

        // body.text == "foo" + case-insensitive header X-Role: admin beats body-only -> 201
        val adminMatch = table.match(
            method = "POST",
            rawPath = "/items",
            headers = mapOf("X-Role" to "admin"),
            rawBody = """{"text":"foo"}""",
        )
        assertEquals("body-foo-and-header", adminMatch?.compiled?.effectiveRouteId)
        assertEquals(201, adminMatch?.compiled?.route?.response?.status)

        // Other body falls back to 404 route
        val barMatch = table.match("POST", "/items", rawBody = """{"text":"bar"}""")
        assertEquals("fallback-404", barMatch?.compiled?.effectiveRouteId)
        assertEquals(404, barMatch?.compiled?.route?.response?.status)

        // Non-JSON body does not match JSON body rule, matches bodyText or fallback
        val pingMatch = table.match("POST", "/items", rawBody = "ping")
        assertEquals("raw-ping", pingMatch?.compiled?.effectiveRouteId)
        val plainOther = table.match("POST", "/items", rawBody = "not-json")
        assertEquals("fallback-404", plainOther?.compiled?.effectiveRouteId)

        // Query param predicate
        assertEquals("query-match", table.match("GET", "/search", queryParams = mapOf("q" to "clapi"))?.compiled?.effectiveRouteId)
        assertEquals("query-fallback", table.match("GET", "/search", queryParams = mapOf("q" to "other"))?.compiled?.effectiveRouteId)
    }

    @Test
    fun matchesDottedNestedJsonPathsArrayIndicesNestedObjectsAndNull() {
        val doc = MockServerDocument(
            info = MockServerInfo("Nested JSON Mock"),
            routes = listOf(
                HttpMockRoute(
                    id = "dotted-and-array",
                    method = "POST",
                    path = "/orders",
                    match = HttpMockMatch(
                        body = mapOf(
                            "customer.tier" to JsonPrimitive("gold"),
                            "items.0.sku" to JsonPrimitive("SKU-1"),
                            "expedited" to JsonPrimitive(true),
                        ),
                    ),
                    response = HttpMockResponse(status = 200),
                ),
                HttpMockRoute(
                    id = "nested-subset",
                    method = "POST",
                    path = "/nested",
                    match = HttpMockMatch(
                        body = mapOf(
                            "user" to buildJsonObject {
                                put("role", "admin")
                            },
                        ),
                    ),
                    response = HttpMockResponse(status = 200),
                ),
                HttpMockRoute(
                    id = "null-field",
                    method = "POST",
                    path = "/nullable",
                    match = HttpMockMatch(
                        body = mapOf("deletedAt" to JsonNull),
                    ),
                    response = HttpMockResponse(status = 200),
                ),
            ),
        )
        val table = HttpMockRouter.compile(doc)

        assertEquals(
            "dotted-and-array",
            table.match(
                "POST",
                "/orders",
                rawBody = """{"customer":{"tier":"gold","name":"Ada"},"items":[{"sku":"SKU-1"}],"expedited":true}""",
            )?.compiled?.effectiveRouteId,
        )
        assertNull(
            table.match(
                "POST",
                "/orders",
                rawBody = """{"customer":{"tier":"silver"},"items":[{"sku":"SKU-1"}],"expedited":true}""",
            )
        )

        // Nested object subset match ignores sibling fields
        assertEquals(
            "nested-subset",
            table.match(
                "POST",
                "/nested",
                rawBody = """{"user":{"role":"admin","name":"Ada"}}""",
            )?.compiled?.effectiveRouteId,
        )

        // Explicit JSON null matches, but non-JSON plain text does not
        assertEquals(
            "null-field",
            table.match("POST", "/nullable", rawBody = """{"deletedAt":null}""")?.compiled?.effectiveRouteId,
        )
        assertNull(table.match("POST", "/nullable", rawBody = "plain text"))
    }
}

package io.github.makeforge.clapi.mock.server

import io.github.makeforge.clapi.core.model.mockserver.MockServerLifecycleStatus
import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.options
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.test.runTest
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class KtorHttpMockServerHostTest {

    @Test
    fun startHotReloadInvalidYamlFallbackDelayCorsAndShutdownWorkEndToEnd() = runTest {
        val manager = MockServerManager()
        val client = HttpClient(CIO)
        try {
            val created = manager.createFromStarter(name = "Live Mock", port = 0)
            val state = manager.start(created.id)
            assertEquals(MockServerLifecycleStatus.RUNNING, state.status)
            val port = assertNotNull(state.boundPort)
            assertTrue(port > 0)
            val baseUrl = assertNotNull(state.endpointUrl)

            // 1. Initial route works + CORS header present
            val healthRes = client.get("$baseUrl/health")
            assertEquals(HttpStatusCode.OK, healthRes.status)
            assertEquals("*", healthRes.headers["Access-Control-Allow-Origin"])

            // 2. CORS preflight OPTIONS auto-handled
            val preflightRes = client.options("$baseUrl/health")
            assertEquals(HttpStatusCode.NoContent, preflightRes.status)
            assertNotNull(preflightRes.headers["Access-Control-Allow-Methods"])

            // 3. Unmatched route returns 404 JSON and records as unmatched
            val missingRes = client.get("$baseUrl/does-not-exist")
            assertEquals(HttpStatusCode.NotFound, missingRes.status)
            assertTrue(missingRes.bodyAsText().contains("Mock route not found"))
            assertTrue(manager.getTrafficSnapshot(created.id).any { !it.isMatched && it.path == "/does-not-exist" })

            // 4. Live hot-reload without restarting or changing port
            val updatedYaml = """
                clapiMock: "1.0.0"
                info:
                  name: "Live Mock"
                routes:
                  - id: health
                    method: GET
                    path: /health
                    delayMs: 80
                    response:
                      status: 202
                      statusText: "Accepted Mock"
                      mimeType: application/json
                      headers:
                        - name: X-Version
                          value: "v2"
                      body: '{"status":"hot-reloaded"}'
            """.trimIndent()
            val reloadStartNanos = System.nanoTime()
            val updateRes = manager.updateYaml(created.id, updatedYaml)
            val reloadMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - reloadStartNanos)
            assertTrue(updateRes.valid)
            assertTrue(updateRes.hotReloaded)
            assertTrue(reloadMs < 500L, "Hot reload took ${reloadMs}ms, expected <500ms")
            assertEquals(port, manager.getRuntimeState(created.id).boundPort)

            val reqStart = System.nanoTime()
            val v2Res = client.get("$baseUrl/health")
            val reqElapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - reqStart)
            assertEquals(HttpStatusCode.Accepted, v2Res.status)
            assertEquals("v2", v2Res.headers["X-Version"])
            assertEquals("""{"status":"hot-reloaded"}""", v2Res.bodyAsText())
            assertTrue(reqElapsedMs >= 70L, "Expected delayMs (~80ms), observed ${reqElapsedMs}ms")

            // 5. Invalid YAML while running preserves previous valid configuration
            val invalidRes = manager.updateYaml(created.id, "clapiMock: \"1.0.0\"\ninfo:\n  name: \"Live Mock\"\nroutes:\n  - method: GET\n    path: /x\n    response:\n      status: 999\n")
            assertFalse(invalidRes.valid)
            assertFalse(invalidRes.hotReloaded)
            assertTrue(manager.getRuntimeState(created.id).hasUnappliedInvalidEdits)

            val stillV2 = client.get("$baseUrl/health")
            assertEquals(HttpStatusCode.Accepted, stillV2.status)
            assertEquals("""{"status":"hot-reloaded"}""", stillV2.bodyAsText())

            // 6. Port conflict reports clear actionable error
            val second = manager.createFromStarter(name = "Second Mock", port = port)
            val conflictState = manager.start(second.id, maxBindAttempts = 1)
            assertEquals(MockServerLifecycleStatus.ERROR, conflictState.status)
            assertTrue(conflictState.lastError.orEmpty().contains("already in use"))

            // 7. Deleting a running mock server stops it cleanly
            manager.delete(created.id)
            assertEquals(1, manager.records.value.size)
        } finally {
            manager.stopAll()
            client.close()
        }
    }

    @Test
    fun handles100ConcurrentRequestsWithBoundedTrafficBuffer() = runTest {
        val manager = MockServerManager()
        val client = HttpClient(CIO)
        try {
            val yaml = """
                clapiMock: "1.0.0"
                info:
                  name: "Load Mock"
                routes:
                  - id: ping
                    method: GET
                    path: /ping/:n
                    response:
                      status: 200
                      body: '{"ok":true}'
            """.trimIndent()
            val created = manager.createFromYaml(yaml).record
            val state = manager.start(created.id)
            val baseUrl = assertNotNull(state.endpointUrl)

            coroutineScope {
                val results = (1..250).map { idx ->
                    async {
                        val res = client.get("$baseUrl/ping/$idx") {
                            header("X-Req", idx.toString())
                        }
                        res.status.value
                    }
                }.awaitAll()
                assertTrue(results.all { it == 200 })
            }

            // Traffic buffer must stay bounded at DEFAULT_MAX_TRAFFIC_ENTRIES (200)
            val entries = manager.getTrafficSnapshot(created.id)
            assertEquals(DEFAULT_MAX_TRAFFIC_ENTRIES, entries.size)
        } finally {
            manager.stopAll()
            client.close()
        }
    }

    @Test
    fun servesDynamicStatusCodesBasedOnBodyQueryAndHeaderMatchPredicates() = runTest {
        val manager = MockServerManager()
        val client = HttpClient(CIO)
        try {
            val yaml = """
                clapiMock: "1.0.0"
                protocol: http
                info:
                  name: "Conditional Status Mock"
                routes:
                  - id: fallback-404
                    method: POST
                    path: /check
                    response:
                      status: 404
                      body: '{"found":false,"received":"{{req.body.text | default: ''none''}}"}'
                  - id: match-foo-200
                    method: POST
                    path: /check
                    match:
                      body:
                        text: "foo"
                    response:
                      status: 200
                      body: '{"found":true,"text":"{{req.body.text}}"}'
                  - id: match-admin-header
                    method: GET
                    path: /secret
                    match:
                      headers:
                        x-api-role: admin
                      query:
                        scope: full
                    response:
                      status: 200
                      body: '{"access":"granted"}'
                  - id: secret-denied
                    method: GET
                    path: /secret
                    response:
                      status: 403
                      body: '{"access":"denied"}'
            """.trimIndent()
            val created = manager.createFromYaml(yaml).record
            val state = manager.start(created.id)
            val baseUrl = assertNotNull(state.endpointUrl)

            // Body text == "foo" -> 200
            val fooRes = client.post("$baseUrl/check") {
                contentType(ContentType.Application.Json)
                setBody("""{"text":"foo"}""")
            }
            assertEquals(HttpStatusCode.OK, fooRes.status)
            assertEquals("""{"found":true,"text":"foo"}""", fooRes.bodyAsText())

            // Any other body -> 404 from fallback route
            val barRes = client.post("$baseUrl/check") {
                contentType(ContentType.Application.Json)
                setBody("""{"text":"bar"}""")
            }
            assertEquals(HttpStatusCode.NotFound, barRes.status)
            assertEquals("""{"found":false,"received":"bar"}""", barRes.bodyAsText())

            // Header + query match -> 200, missing header/query -> 403
            val adminRes = client.get("$baseUrl/secret?scope=full") {
                header("X-Api-Role", "admin")
            }
            assertEquals(HttpStatusCode.OK, adminRes.status)
            assertEquals("""{"access":"granted"}""", adminRes.bodyAsText())

            val deniedRes = client.get("$baseUrl/secret?scope=basic") {
                header("X-Api-Role", "admin")
            }
            assertEquals(HttpStatusCode.Forbidden, deniedRes.status)
            assertEquals("""{"access":"denied"}""", deniedRes.bodyAsText())
        } finally {
            manager.stopAll()
            client.close()
        }
    }
}

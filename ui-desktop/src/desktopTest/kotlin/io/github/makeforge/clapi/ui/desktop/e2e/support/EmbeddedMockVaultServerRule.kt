// Modified by MakeForge (2026)
package io.github.makeforge.clapi.ui.desktop.e2e.support

import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import io.ktor.server.netty.NettyApplicationEngine
import io.ktor.server.request.header
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import org.junit.rules.ExternalResource
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList

/**
 * JUnit [ExternalResource] running a deterministic in-process HTTP server that speaks the
 * HashiCorp Vault KV v2 API consumed by [io.github.makeforge.clapi.core.network.vault.KtorHashiCorpVaultClient].
 *
 * Supported endpoints:
 * - `GET /v1/auth/token/lookup-self` — validates `X-Vault-Token` for Settings **Test Connection**.
 * - `GET /v1/{mount}/data/{path...}` — validates `X-Vault-Token` and returns the seeded secret
 *   in the standard KV v2 `{"data": {"data": {...}}}` JSON envelope (or `403`/`404` on auth/path mismatch).
 *
 * This allows Compose Desktop UI E2E tests to exercise the full production Vault HTTP client over
 * loopback sockets with zero external Docker dependencies.
 */
class EmbeddedMockVaultServerRule(
    val token: String = DEFAULT_TOKEN,
    private val initialSecrets: Map<String, Map<String, String>> = DEFAULT_SECRETS,
) : ExternalResource() {

    private var server: EmbeddedServer<NettyApplicationEngine, NettyApplicationEngine.Configuration>? = null
    private val secrets = LinkedHashMap<String, Map<String, String>>()
    private val recordedRequests = CopyOnWriteArrayList<String>()

    var port: Int = 0
        private set

    val baseUrl: String
        get() = "http://127.0.0.1:$port"

    /** Snapshot of HTTP paths requested against this mock Vault server (e.g. `/v1/secret/data/payment/foo`). */
    val requestPaths: List<String>
        get() = recordedRequests.toList()

    fun clearRecordedRequests() {
        recordedRequests.clear()
    }

    /** Seeds or overrides a KV v2 secret stored under `mount/path` (e.g. `secret/payment/foo`). */
    fun putSecret(mount: String, path: String, values: Map<String, String>) {
        val normalized = "${mount.trim('/')}/${path.trim('/')}"
        secrets[normalized] = values.toMap()
    }

    override fun before() {
        secrets.clear()
        secrets.putAll(initialSecrets)
        recordedRequests.clear()

        port = ServerSocket(0).use { it.localPort }
        server = embeddedServer(Netty, port = port) {
            routing {
                get("/v1/auth/token/lookup-self") {
                    recordedRequests += "/v1/auth/token/lookup-self"
                    val suppliedToken = call.request.header("X-Vault-Token")
                    if (suppliedToken != token) {
                        call.respondText(
                            text = """{"errors":["permission denied"]}""",
                            contentType = ContentType.Application.Json,
                            status = HttpStatusCode.Forbidden,
                        )
                        return@get
                    }
                    call.respondText(
                        text = """{"data":{"display_name":"clapi-e2e-token","policies":["default"]}}""",
                        contentType = ContentType.Application.Json,
                        status = HttpStatusCode.OK,
                    )
                }

                get("/v1/{mount}/data/{path...}") {
                    val mount = call.parameters["mount"].orEmpty().trim('/')
                    val pathSegments = call.parameters.getAll("path").orEmpty()
                    val secretPath = pathSegments.joinToString("/").trim('/')
                    val fullRequestPath = "/v1/$mount/data/$secretPath"
                    recordedRequests += fullRequestPath

                    val suppliedToken = call.request.header("X-Vault-Token")
                    if (suppliedToken != token) {
                        call.respondText(
                            text = """{"errors":["permission denied"]}""",
                            contentType = ContentType.Application.Json,
                            status = HttpStatusCode.Forbidden,
                        )
                        return@get
                    }

                    val lookupKey = "$mount/$secretPath"
                    val values = secrets[lookupKey]
                    if (values == null) {
                        call.respondText(
                            text = """{"errors":[]}""",
                            contentType = ContentType.Application.Json,
                            status = HttpStatusCode.NotFound,
                        )
                        return@get
                    }

                    val payload = buildJsonObject {
                        putJsonObject("data") {
                            putJsonObject("data") {
                                values.forEach { (k, v) -> put(k, v) }
                            }
                            putJsonObject("metadata") {
                                put("version", 1)
                            }
                        }
                    }
                    call.respondText(
                        text = Json.encodeToString(payload),
                        contentType = ContentType.Application.Json,
                        status = HttpStatusCode.OK,
                    )
                }
            }
        }.also {
            it.start(wait = false)
        }

        val deadline = System.currentTimeMillis() + 5_000L
        while (System.currentTimeMillis() < deadline) {
            val ready = runCatching {
                Socket("127.0.0.1", port).use { true }
            }.getOrDefault(false)
            if (ready) return
            Thread.sleep(50)
        }
        error("Embedded mock Vault server failed to accept TCP connections on 127.0.0.1:$port within 5s")
    }

    override fun after() {
        runCatching { server?.stop(300, 1_500) }
        server = null
    }

    companion object {
        const val DEFAULT_TOKEN = "clapi-e2e-vault-root-token"
        const val DEFAULT_MOUNT = "secret"
        const val DEFAULT_PATH = "payment/foo"
        const val DEFAULT_CLIENT_ID = "ux_vault_client_123"
        const val DEFAULT_CLIENT_SECRET = "ux_super_secret_token_98765"

        val DEFAULT_SECRETS: Map<String, Map<String, String>> = mapOf(
            "$DEFAULT_MOUNT/$DEFAULT_PATH" to mapOf(
                "client_id" to DEFAULT_CLIENT_ID,
                "client_secret" to DEFAULT_CLIENT_SECRET,
            ),
        )
    }
}

package io.github.makeforge.clapi.mock.server

import io.github.makeforge.clapi.core.model.opencollection.DynamicVariable
import io.github.makeforge.clapi.core.model.opencollection.DynamicVariableParameter
import io.github.makeforge.clapi.core.model.opencollection.VariableType
import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.contentType
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class MockTemplateRendererTest {

    @Test
    fun resolvesRequestContextDefaultsPrecedenceFakerDynamicVarsAndBlocksSecrets() = runTest {
        val envProvider = MockEnvironmentProvider { envName ->
            if (envName == "staging") {
                MockEnvironmentContext(
                    nonSecretVariables = mapOf(
                        "sharedKey" to "from-env",
                        "envOnly" to "staging-region",
                    ),
                    blockedSecretNames = setOf("dbPassword", "apiToken"),
                    dynamicVariables = listOf(
                        DynamicVariable(
                            name = "tagUser",
                            type = VariableType.STRING,
                            script = "return prefix + '-' + request.method;",
                            parameters = listOf(DynamicVariableParameter(name = "prefix", defaultValue = "usr")),
                        ),
                        DynamicVariable(
                            name = "slowLoop",
                            type = VariableType.STRING,
                            script = "while (true) {}",
                        ),
                    ),
                )
            } else {
                MockEnvironmentContext()
            }
        }

        val manager = MockServerManager(
            environmentProvider = envProvider,
            responseRenderer = MockTemplateRenderer(
                environmentProvider = envProvider,
                scriptTimeoutMs = 200L,
            ),
        )
        val client = HttpClient(CIO)
        try {
            val yaml = """
                clapiMock: "1.0.0"
                info:
                  name: "Dynamic Mock"
                server:
                  port: 0
                  environment: "staging"
                variables:
                  - name: sharedKey
                    value: "from-mock"
                routes:
                  - id: create-user
                    method: POST
                    path: /users/:userId
                    response:
                      status: 201
                      headers:
                        - name: X-Echo-Trace
                          value: "{{req.headers.x-trace-id | default: 'none'}}"
                      body: |
                        {
                          "userId": "{{req.params.userId}}",
                          "role": "{{req.query.role | default: 'member'}}",
                          "name": "{{req.body.profile.name | default: 'fallback-name'}}",
                          "firstTag": "{{req.body.tags.0 | default: 'none'}}",
                          "shared": "{{sharedKey}}",
                          "env": "{{envOnly}}",
                          "dyn": "{{tagUser('vip')}}",
                          "uuid": "{{${'$'}guid}}",
                          "email": "{{${'$'}randomEmail}}",
                          "secret1": "{{dbPassword}}",
                          "secret2": "{{_secret.vault_key}}",
                          "secret3": "@secret{aws/prod}"
                        }
                  - id: timeout-route
                    method: POST
                    path: /timeout
                    response:
                      status: 200
                      body: '{"val":"{{slowLoop | default: ''timed-out''}}"}'
            """.trimIndent()

            val created = manager.createFromYaml(yaml)
            assertTrue(created.valid, "Expected valid YAML, got: ${created.issues}")
            val state = manager.start(created.record.id)
            val baseUrl = assertNotNull(state.endpointUrl)

            // 1. Valid JSON request
            val r1 = client.post("$baseUrl/users/42") {
                contentType(ContentType.Application.Json)
                header("X-Trace-Id", "trace-777")
                setBody("""{"profile":{"name":"Ada"},"tags":["admin","dev"]}""")
            }
            val body1 = r1.bodyAsText()
            assertEquals("trace-777", r1.headers["X-Echo-Trace"])
            assertTrue(body1.contains(""""userId": "42""""))
            assertTrue(body1.contains(""""role": "member""""))
            assertTrue(body1.contains(""""name": "Ada""""))
            assertTrue(body1.contains(""""firstTag": "admin""""))
            // Precedence: mock var beats env var
            assertTrue(body1.contains(""""shared": "from-mock""""))
            assertTrue(body1.contains(""""env": "staging-region""""))
            assertTrue(body1.contains(""""dyn": "vip-POST""""))
            // Secrets MUST be blocked (empty string) & logged as warnings
            assertTrue(body1.contains(""""secret1": """""))
            assertTrue(body1.contains(""""secret2": """""))
            assertTrue(body1.contains(""""secret3": """""))

            val entry1 = manager.getTrafficSnapshot(created.record.id).first()
            assertTrue(entry1.warnings.any { it.contains("dbPassword") })
            assertTrue(entry1.warnings.any { it.contains("_secret.vault_key") })
            assertTrue(entry1.warnings.any { it.contains("@secret{aws/prod}") })

            // 2. Second request generates fresh UUID & handles malformed JSON body gracefully
            val r2 = client.post("$baseUrl/users/43?role=owner") {
                contentType(ContentType.Text.Plain)
                setBody("not valid json {{{")
            }
            assertEquals(201, r2.status.value)
            val body2 = r2.bodyAsText()
            assertTrue(body2.contains(""""role": "owner""""))
            assertTrue(body2.contains(""""name": "fallback-name""""))
            assertNotEquals(body1, body2)

            // 3. Runaway dynamic variable script times out safely without crashing server
            val r3 = client.post("$baseUrl/timeout")
            assertEquals(200, r3.status.value)
            assertFalse(r3.bodyAsText().contains("{{slowLoop"))
            assertTrue(manager.getTrafficSnapshot(created.record.id).first().warnings.any { it.contains("slowLoop") })
        } finally {
            manager.stopAll()
            client.close()
        }
    }
}

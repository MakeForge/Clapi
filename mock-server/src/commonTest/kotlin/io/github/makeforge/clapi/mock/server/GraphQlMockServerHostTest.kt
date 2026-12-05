package io.github.makeforge.clapi.mock.server

import io.github.makeforge.clapi.core.model.mockserver.MockProtocol
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.net.HttpURLConnection
import java.net.URI
import java.net.URLEncoder
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class GraphQlMockServerHostTest {

    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun servesPostGetBatchVariablePredicatesErrorsIntrospectionSecretIsolationAndHotReload() = runTest {
        val manager = MockServerManager(
            environmentProvider = MockEnvironmentProvider {
                MockEnvironmentContext(
                    nonSecretVariables = mapOf("tenant" to "acme-dev"),
                    blockedSecretNames = setOf("superSecret"),
                )
            },
        )
        val yaml = """
            clapiMock: "1.0.0"
            protocol: graphql
            info:
              name: "GraphQL E2E Mock"
            server:
              host: "127.0.0.1"
              port: 0
              cors:
                enabled: true
            graphql:
              endpoint: "/graphql"
              schema: |
                type Query {
                  user(id: ID!): User
                }
                type User {
                  id: ID!
                  name: String!
                  tenant: String!
                }
              operations:
                - id: user-not-found
                  operationType: query
                  operationName: GetUser
                  match:
                    variables:
                      id: "404"
                  response:
                    status: 200
                    errors:
                      - message: "User {{req.variables.id}} not found"
                        path: ["user"]
                        extensions:
                          code: NOT_FOUND
                - id: get-user
                  operationType: query
                  operationName: GetUser
                  response:
                    status: 200
                    headers:
                      - name: X-Trace-Echo
                        value: "{{req.headers.x-trace | default: 'none'}}"
                    data: |
                      {
                        "user": {
                          "id": "{{req.variables.id | default: 'default-id'}}",
                          "name": "{{${'$'}randomFullName}}",
                          "tenant": "{{tenant}}",
                          "leaked": "{{superSecret | default: 'BLOCKED'}}",
                          "vault": "{{_secret.apiKey | default: 'VAULT_BLOCKED'}}"
                        }
                      }
        """.trimIndent()

        val created = manager.createFromYaml(yaml)
        assertTrue(created.valid, "Expected valid GraphQL YAML: ${created.issues}")
        val rt = manager.start(created.record.id)
        assertTrue(rt.isRunning, "GraphQL mock should start: ${rt.lastError}")
        val url = rt.endpointUrl!!
        assertTrue(url.endsWith("/graphql"))

        try {
            // 1. POST with matching variable id="404" -> GraphQL errors response
            val (code404, body404, _) = httpPostJson(
                url,
                """{"operationName":"GetUser","query":"query GetUser(${'$'}id: ID!){ user(id:${'$'}id){ id } }","variables":{"id":"404"}}""",
            )
            assertEquals(200, code404)
            val errObj = json.parseToJsonElement(body404).jsonObject
            assertEquals("User 404 not found", errObj["errors"]!!.jsonArray[0].jsonObject["message"]!!.jsonPrimitive.content)

            // 2. POST omitting operationName -> inferred from query + dynamic templating + secret isolation
            val (codeOk, bodyOk, headersOk) = httpPostJson(
                url,
                """{"query":"query GetUser(${'$'}id: ID!){ user(id:${'$'}id){ id name tenant } }","variables":{"id":"77"}}""",
                extraHeaders = mapOf("X-Trace" to "trace-abc"),
            )
            assertEquals(200, codeOk)
            assertEquals("trace-abc", headersOk["x-trace-echo"])
            val userObj = json.parseToJsonElement(bodyOk).jsonObject["data"]!!.jsonObject["user"]!!.jsonObject
            assertEquals("77", userObj["id"]!!.jsonPrimitive.content)
            assertEquals("acme-dev", userObj["tenant"]!!.jsonPrimitive.content)
            assertEquals("BLOCKED", userObj["leaked"]!!.jsonPrimitive.content)
            assertEquals("VAULT_BLOCKED", userObj["vault"]!!.jsonPrimitive.content)
            assertFalse(userObj["name"]!!.jsonPrimitive.content.contains("{{"))

            // 3. GET /graphql?query=...
            val encodedQuery = URLEncoder.encode("query GetUser { user(id: \"1\") { id } }", "UTF-8")
            val (getCode, getBody) = httpGet("$url?query=$encodedQuery")
            assertEquals(200, getCode)
            assertEquals("default-id", json.parseToJsonElement(getBody).jsonObject["data"]!!.jsonObject["user"]!!.jsonObject["id"]!!.jsonPrimitive.content)

            // 4. Automatic SDL Introspection (__schema)
            val (introCode, introBody, _) = httpPostJson(url, """{"query":"{ __schema { queryType { name } types { name } } }"}""")
            assertEquals(200, introCode)
            val introJson = json.parseToJsonElement(introBody).jsonObject["data"]!!.jsonObject["__schema"]!!.jsonObject
            assertEquals("Query", introJson["queryType"]!!.jsonObject["name"]!!.jsonPrimitive.content)

            // 5. Batch GraphQL array request
            val (batchCode, batchBody, _) = httpPostJson(
                url,
                """[
                  {"query":"query GetUser { user { id } }","variables":{"id":"1"}},
                  {"query":"query MissingOp { unknown { id } }"}
                ]""",
            )
            assertEquals(200, batchCode)
            val batchArr = json.parseToJsonElement(batchBody).jsonArray
            assertEquals(2, batchArr.size)
            assertEquals("1", batchArr[0].jsonObject["data"]!!.jsonObject["user"]!!.jsonObject["id"]!!.jsonPrimitive.content)
            assertNotNull(batchArr[1].jsonObject["errors"])

            // Verify unmatched entry captured in traffic buffer with GRAPHQL protocol
            val traffic = manager.getTrafficSnapshot(created.record.id)
            assertTrue(traffic.any { it.protocol == MockProtocol.GRAPHQL && !it.isMatched && it.operationLabel == "MissingOp" })

            // 6. Live zero-restart hot-reload via patchGraphQlOperation
            val patchedYaml = yaml.replace(""""tenant": "{{tenant}}"""", """"tenant": "hot-reloaded"""")
            val updateRes = manager.updateYaml(created.record.id, patchedYaml)
            assertTrue(updateRes.valid && updateRes.hotReloaded)

            val (_, reloadedBody, _) = httpPostJson(url, """{"query":"query GetUser { user { tenant } }"}""")
            assertEquals(
                "hot-reloaded",
                json.parseToJsonElement(reloadedBody).jsonObject["data"]!!.jsonObject["user"]!!.jsonObject["tenant"]!!.jsonPrimitive.content,
            )
        } finally {
            manager.stopAll()
        }
    }

    private fun httpPostJson(
        url: String,
        body: String,
        extraHeaders: Map<String, String> = emptyMap(),
    ): Triple<Int, String, Map<String, String>> {
        val conn = URI(url).toURL().openConnection() as HttpURLConnection
        conn.requestMethod = "POST"
        conn.doOutput = true
        conn.setRequestProperty("Content-Type", "application/json")
        extraHeaders.forEach { (k, v) -> conn.setRequestProperty(k, v) }
        conn.outputStream.use { it.write(body.toByteArray()) }
        return try {
            val code = conn.responseCode
            val stream = if (code in 200..399) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader()?.readText().orEmpty()
            val hdrs = conn.headerFields.entries
                .filter { it.key != null }
                .associate { it.key.lowercase() to it.value.joinToString(", ") }
            Triple(code, text, hdrs)
        } finally {
            conn.disconnect()
        }
    }

    private fun httpGet(url: String): Pair<Int, String> {
        val conn = URI(url).toURL().openConnection() as HttpURLConnection
        conn.requestMethod = "GET"
        return try {
            val code = conn.responseCode
            val stream = if (code in 200..399) conn.inputStream else conn.errorStream
            code to stream?.bufferedReader()?.readText().orEmpty()
        } finally {
            conn.disconnect()
        }
    }
}

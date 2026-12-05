package io.github.makeforge.clapi.core.storage.mockserver

import io.github.makeforge.clapi.core.model.mockserver.HttpMockResponse
import io.github.makeforge.clapi.core.model.mockserver.HttpMockRoute
import io.github.makeforge.clapi.core.model.mockserver.MockHeader
import io.github.makeforge.clapi.core.model.mockserver.MockProtocol
import io.github.makeforge.clapi.core.model.mockserver.MockServerConfig
import io.github.makeforge.clapi.core.model.mockserver.MockServerDocument
import io.github.makeforge.clapi.core.model.mockserver.MockServerInfo
import io.github.makeforge.clapi.core.model.mockserver.MockValidationSeverity
import io.github.makeforge.clapi.core.model.mockserver.MockVariable
import io.github.makeforge.clapi.core.model.mockserver.StoredMockServerRecord
import kotlinx.coroutines.test.runTest
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MockServerStorageTest {

    @Test
    fun starterYamlValidatesAndRoundTripsCleanly() {
        val yaml = MockServerSerializer.starterYaml("Orders Mock", port = 4010)
        val result = MockServerSerializer.parseAndValidate(yaml)

        assertTrue(result.isValid, "Expected starter YAML to be valid, got: ${result.issues}")
        val doc = assertNotNull(result.document)
        assertEquals("1.0.0", doc.clapiMock)
        assertEquals("Orders Mock", doc.info.name)
        assertEquals(4010, doc.server.port)
        assertEquals(3, doc.routes.size)

        val reserialized = MockServerSerializer.serializeYaml(doc)
        val roundTripped = MockServerSerializer.parseAndValidate(reserialized)
        assertTrue(roundTripped.isValid, "Expected re-serialized YAML to be valid, got: ${roundTripped.issues}")
        assertEquals(doc, roundTripped.document)
    }

    @Test
    fun invalidYamlSyntaxReportsLineAndColumn() {
        val broken = """
            clapiMock: "1.0.0"
            info:
              name: [unclosed
        """.trimIndent()
        val result = MockServerSerializer.parseAndValidate(broken)

        assertFalse(result.isValid)
        assertNull(result.document)
        assertTrue(result.issues.isNotEmpty())
        assertNotNull(result.issues.first().line)
    }

    @Test
    fun schemaRejectsInvalidStatusBasePathAndUnknownKeys() {
        val badStatus = """
            clapiMock: "1.0.0"
            info:
              name: "Bad Mock"
            server:
              basePath: "no-leading-slash/"
            unknownRootField: true
            routes:
              - method: GET
                path: /ok
                response:
                  status: 999
        """.trimIndent()
        val result = MockServerSerializer.parseAndValidate(badStatus)

        assertFalse(result.isValid)
        assertNull(result.document)
        assertTrue(result.issues.any { it.path.contains("status") || it.message.contains("999") || it.keyword == "maximum" })
        assertTrue(result.issues.any { it.path.contains("basePath") || it.keyword == "pattern" })
        assertTrue(result.issues.any { it.keyword == "additionalProperties" || it.message.contains("unknownRootField") })
    }

    @Test
    fun semanticChecksRejectNonTrailingWildcardAndWarnDuplicateRoutes() {
        val nonTrailingWildcard = """
            clapiMock: "1.0.0"
            info:
              name: "Wildcard Bad"
            routes:
              - method: GET
                path: /files/*/download
                response:
                  status: 200
        """.trimIndent()
        val wildcardRes = MockServerSerializer.parseAndValidate(nonTrailingWildcard)
        assertFalse(wildcardRes.isValid)
        assertTrue(wildcardRes.issues.any { it.keyword == "wildcard" && it.severity == MockValidationSeverity.ERROR })

        val duplicateYaml = """
            clapiMock: "1.0.0"
            info:
              name: "Duplicate Routes"
            routes:
              - id: r1
                method: GET
                path: /users/:id
                response:
                  status: 200
              - id: r2
                method: GET
                path: /users/{userId}
                response:
                  status: 201
        """.trimIndent()
        val dupRes = MockServerSerializer.parseAndValidate(duplicateYaml)
        assertTrue(dupRes.isValid, "Different param names still parse cleanly: ${dupRes.issues}")

        val exactDupYaml = """
            clapiMock: "1.0.0"
            info:
              name: "Exact Duplicate"
            routes:
              - id: r1
                method: GET
                path: /users/:id
                response:
                  status: 200
              - id: r2
                method: GET
                path: /users/{id}
                response:
                  status: 201
        """.trimIndent()
        val exactDupRes = MockServerSerializer.parseAndValidate(exactDupYaml)
        assertTrue(exactDupRes.isValid, "Duplicate route is a warning, not a fatal error")
        assertTrue(exactDupRes.issues.any { it.keyword == "duplicateRoute" && it.severity == MockValidationSeverity.WARNING })
    }

    @Test
    fun repositoryPersistsAndReloadsSeparatelyFromWorkspaceJson() = runTest {
        val tempDir = Files.createTempDirectory("clapi-mock-repo-test").toFile()
        try {
            val repo = DefaultMockServerRepository(baseDirectory = tempDir.absolutePath)
            val doc = MockServerDocument(
                info = MockServerInfo(name = "Billing Mock", description = "Billing API"),
                server = MockServerConfig(port = 4020, basePath = "/v1"),
                variables = listOf(MockVariable(name = "currency", value = "USD")),
                routes = listOf(
                    HttpMockRoute(
                        id = "list-invoices",
                        method = "GET",
                        path = "/invoices",
                        response = HttpMockResponse(
                            status = 200,
                            headers = listOf(MockHeader("X-Test", "1")),
                            body = """{"items":[]}""",
                        ),
                    )
                ),
            )
            val record = StoredMockServerRecord(
                id = "mock-1",
                rawYaml = MockServerSerializer.serializeYaml(doc),
                document = doc,
                localPortOverride = 4099,
            )

            repo.saveAll(listOf(record))
            assertTrue(tempDir.resolve(MOCK_SERVERS_FILENAME).exists())
            assertFalse(tempDir.resolve("workspace.json").exists())

            val reloadedRepo = DefaultMockServerRepository(baseDirectory = tempDir.absolutePath)
            val loaded = reloadedRepo.loadAll()
            assertEquals(1, loaded.size)
            assertEquals("mock-1", loaded.first().id)
            assertEquals(4099, loaded.first().localPortOverride)
            assertEquals("Billing Mock", loaded.first().document?.info?.name)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun starterYamlValidatesAndRoundTripsForGraphQlAndGrpc() {
        val gqlYaml = MockServerSerializer.starterYaml("Storefront GraphQL", port = 0, protocol = MockProtocol.GRAPHQL)
        val gqlParsed = MockServerSerializer.parseAndValidate(gqlYaml)
        assertTrue(gqlParsed.isValid, "GraphQL starter YAML should be valid: ${gqlParsed.issues}")
        assertEquals(MockProtocol.GRAPHQL, gqlParsed.document!!.protocol)
        assertEquals("/graphql", gqlParsed.document!!.graphql?.endpoint)
        assertEquals(3, gqlParsed.document!!.graphql?.operations?.size)

        val gqlRoundTrip = MockServerSerializer.parseAndValidate(MockServerSerializer.serializeYaml(gqlParsed.document!!))
        assertTrue(gqlRoundTrip.isValid, "Round-tripped GraphQL YAML should remain valid: ${gqlRoundTrip.issues}")

        val grpcYaml = MockServerSerializer.starterYaml("Users gRPC", port = 0, protocol = MockProtocol.GRPC)
        val grpcParsed = MockServerSerializer.parseAndValidate(grpcYaml)
        assertTrue(grpcParsed.isValid, "gRPC starter YAML should be valid: ${grpcParsed.issues}")
        assertEquals(MockProtocol.GRPC, grpcParsed.document!!.protocol)
        assertEquals(1, grpcParsed.document!!.grpc?.inlineProtos?.size)
        assertEquals(2, grpcParsed.document!!.grpc?.methods?.size)

        val grpcRoundTrip = MockServerSerializer.parseAndValidate(MockServerSerializer.serializeYaml(grpcParsed.document!!))
        assertTrue(grpcRoundTrip.isValid, "Round-tripped gRPC YAML should remain valid: ${grpcRoundTrip.issues}")
    }

    @Test
    fun semanticValidationRejectsMismatchedProtocolBlocksAndMissingGrpcProtoSources() {
        val missingProtoYaml = """
            clapiMock: "1.0.0"
            protocol: grpc
            info:
              name: "Empty gRPC"
            grpc:
              methods: []
        """.trimIndent()
        val missingProto = MockServerSerializer.parseAndValidate(missingProtoYaml)
        assertFalse(missingProto.isValid)
        assertTrue(missingProto.issues.any { it.keyword == "protoSourceRequired" })

        val mismatchYaml = """
            clapiMock: "1.0.0"
            protocol: graphql
            info:
              name: "Mismatched"
            routes:
              - method: GET
                path: /health
                response:
                  status: 200
            graphql:
              operations: []
        """.trimIndent()
        val mismatch = MockServerSerializer.parseAndValidate(mismatchYaml)
        assertFalse(mismatch.isValid)
        assertTrue(mismatch.issues.any { it.keyword == "protocolMismatch" })
    }
}

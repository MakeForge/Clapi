package io.github.makeforge.clapi.mock.server

import io.github.makeforge.clapi.mock.server.graphql.GraphQlDocumentParser
import io.github.makeforge.clapi.mock.server.graphql.GraphQlSdlIntrospector
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class GraphQlDocumentParserTest {

    @Test
    fun resolvesNamedQueryMutationAnonymousRootAndAliases() {
        val named = GraphQlDocumentParser.resolveOperation(
            query = """
                # comment above
                query GetUser(${'$'}id: ID!) {
                  user(id: ${'$'}id) { id name }
                }
            """.trimIndent(),
            requestedOperationName = null,
        )
        assertNull(named.error)
        assertEquals("query", named.operationType)
        assertEquals("GetUser", named.operationName)
        assertEquals(listOf("user"), named.rootFields)

        val anon = GraphQlDocumentParser.resolveOperation(
            query = "{ myAlias: viewer { id } }",
            requestedOperationName = null,
        )
        assertNull(anon.error)
        assertEquals("query", anon.operationType)
        assertEquals("viewer", anon.operationName)
        assertEquals(listOf("viewer"), anon.rootFields)

        val mutation = GraphQlDocumentParser.resolveOperation(
            query = "mutation UpdateUser { updateUser(id: \"1\") { id } }",
            requestedOperationName = "UpdateUser",
        )
        assertNull(mutation.error)
        assertEquals("mutation", mutation.operationType)
        assertEquals("UpdateUser", mutation.operationName)
    }

    @Test
    fun detectsMultiOperationAmbiguityAndResolvesWhenOperationNameProvided() {
        val multiDoc = """
            query FirstOp { a }
            mutation SecondOp { b }
        """.trimIndent()

        val ambiguous = GraphQlDocumentParser.resolveOperation(multiDoc, requestedOperationName = null)
        assertNotNull(ambiguous.error)
        assertTrue(ambiguous.error!!.contains("multiple operations", ignoreCase = true))

        val selected = GraphQlDocumentParser.resolveOperation(multiDoc, requestedOperationName = "SecondOp")
        assertNull(selected.error)
        assertEquals("mutation", selected.operationType)
        assertEquals("SecondOp", selected.operationName)
    }

    @Test
    fun detectsIntrospectionQueriesAndParsesSdlToIntrospectionJson() {
        val q = """query { __type(name: "User") { name fields { name } } }"""
        val res = GraphQlDocumentParser.resolveOperation(q, null)
        assertTrue(res.isIntrospection)
        assertEquals("User", res.introspectionTypeArg)

        val sdl = """
            type Query {
              user(id: ID!): User
            }
            type Mutation {
              deleteUser(id: ID!): Boolean!
            }
            enum Role {
              ADMIN
              MEMBER
            }
            type User {
              id: ID!
              name: String!
              role: Role
            }
        """.trimIndent()

        val schema = GraphQlSdlIntrospector.parseSdl(sdl)
        assertEquals("Query", schema.queryTypeName)
        assertEquals("Mutation", schema.mutationTypeName)
        assertTrue("User" in schema.types)
        assertTrue("Role" in schema.types)

        val schemaIntro = GraphQlSdlIntrospector.buildIntrospectionResponse(schema, listOf("__schema"), null)
        val typesArr = schemaIntro["data"]!!.jsonObject["__schema"]!!.jsonObject["types"]!!.jsonArray
        assertTrue(typesArr.any { it.jsonObject["name"]!!.jsonPrimitive.content == "User" })

        val typeIntro = GraphQlSdlIntrospector.buildIntrospectionResponse(schema, listOf("__type"), "User")
        assertEquals("OBJECT", typeIntro["data"]!!.jsonObject["__type"]!!.jsonObject["kind"]!!.jsonPrimitive.content)
    }
}

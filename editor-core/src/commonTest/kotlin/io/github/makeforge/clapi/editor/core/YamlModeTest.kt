package io.github.makeforge.clapi.editor.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class YamlModeTest {

    @Test
    fun registeredInLanguageRegistryAndDetectedFromExtensionAndMime() {
        LanguageRegistry.registerBuiltins()
        assertTrue(LanguageRegistry.hasProvider(LanguageMode.YAML))
        assertEquals(YamlMode, LanguageRegistry.getProvider(LanguageMode.YAML))
        assertEquals(LanguageMode.YAML, LanguageRegistry.detectFromExtension("yaml"))
        assertEquals(LanguageMode.YAML, LanguageRegistry.detectFromExtension(".yml"))
        assertEquals(LanguageMode.YAML, LanguageMode.fromContentType("application/yaml"))
        assertEquals(LanguageMode.YAML, LanguageMode.fromContentType("text/x-yaml"))
    }

    @Test
    fun tokenizesKeysBooleansNumbersStringsCommentsAndTemplates() {
        val (commentTokens, _) = YamlMode.tokenizeLine("# mock server config", 1)
        assertEquals(listOf(Token(0, 20, TokenType.COMMENT)), commentTokens)

        val (keyNumTokens, _) = YamlMode.tokenizeLine("  port: 4010 # default port", 2)
        assertTrue(keyNumTokens.any { it.type == TokenType.PROPERTY })
        assertTrue(keyNumTokens.any { it.type == TokenType.PUNCTUATION })
        assertTrue(keyNumTokens.any { it.type == TokenType.NUMBER })
        assertTrue(keyNumTokens.any { it.type == TokenType.COMMENT })

        val (boolTokens, _) = YamlMode.tokenizeLine("  enabled: true", 3)
        assertTrue(boolTokens.any { it.type == TokenType.KEYWORD })

        val (tplTokens, _) = YamlMode.tokenizeLine("""    body: '{"id": "{{req.params.id}}"}'""", 4)
        assertTrue(tplTokens.any { it.type == TokenType.VALUE }, "Expected template token in $tplTokens")
        assertTrue(tplTokens.any { it.type == TokenType.STRING })
    }

    @Test
    fun tokenizesMultilineBlockScalarWithStateTracking() {
        val (headerTokens, blockState) = YamlMode.tokenizeLine("      body: |", 1, null)
        assertTrue(headerTokens.any { it.type == TokenType.PROPERTY })
        assertTrue(headerTokens.any { it.type == TokenType.OPERATOR })
        assertNotNull(blockState, "Expected block scalar lexer state")

        val (innerTokens, state2) = YamlMode.tokenizeLine("""        {"user": "{{req.params.id}}"}""", 2, blockState)
        assertTrue(innerTokens.any { it.type == TokenType.STRING })
        assertTrue(innerTokens.any { it.type == TokenType.VALUE })
        assertNotNull(state2)

        // Dedented line exits block scalar state
        val (afterTokens, state3) = YamlMode.tokenizeLine("    status: 200", 3, state2)
        assertTrue(afterTokens.any { it.type == TokenType.PROPERTY })
        assertTrue(afterTokens.any { it.type == TokenType.NUMBER })
        assertEquals(null, state3)
    }

    @Test
    fun detectsIndentationBasedFoldRegions() {
        val yaml = """
            clapiMock: "1.0.0"
            info:
              name: "Users Mock"
              protocol: http
            routes:
              - id: get-user
                method: GET
                path: /users/:id
                response:
                  status: 200
                  body: "{}"
        """.trimIndent()

        val doc = EditorDocument.create(yaml)
        val regions = YamlMode.foldingRegions(doc)
        assertTrue(regions.any { it.startLine == 2 && it.endLine == 4 }, "Expected info fold (2..4), got $regions")
        assertTrue(regions.any { it.startLine == 5 && it.endLine == 11 }, "Expected routes fold (5..11), got $regions")
        assertTrue(regions.any { it.startLine == 9 && it.endLine == 11 }, "Expected response fold (9..11), got $regions")
    }

    @Test
    fun flagsTabIndentationAsInlineDiagnostic() {
        val yaml = "info:\n\tname: \"Bad Tabs\"\n"
        val errors = YamlMode.validate(yaml)
        assertEquals(1, errors.size)
        assertEquals(2, errors.first().line)
        assertEquals(1, errors.first().col)
    }
}

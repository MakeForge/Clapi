package io.github.makeforge.clapi.mock.server.graphql

data class GraphQlParsedOperation(
    val operationType: String, // "query", "mutation", "subscription"
    val name: String?,
    val rootFields: List<String>,
    val introspectionTypeArg: String? = null,
)

data class GraphQlResolutionResult(
    val operationType: String = "query",
    val operationName: String = "",
    val rootFields: List<String> = emptyList(),
    val isIntrospection: Boolean = false,
    val introspectionTypeArg: String? = null,
    val error: String? = null,
)

/**
 * Lightweight, zero-dependency recursive-descent GraphQL document parser used to extract
 * operation types, operation names, root selection fields (handling aliases, fragments,
 * comments, and string/block-string literals), multi-operation ambiguity, and introspection queries.
 */
object GraphQlDocumentParser {

    private enum class TokKind { NAME, STRING, PUNCT, EOF }
    private data class Tok(val kind: TokKind, val text: String)

    fun resolveOperation(query: String, requestedOperationName: String?): GraphQlResolutionResult {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) {
            return GraphQlResolutionResult(error = "GraphQL query cannot be empty.")
        }
        val parsed = try {
            parseOperations(trimmed)
        } catch (e: IllegalArgumentException) {
            return GraphQlResolutionResult(error = "Invalid GraphQL syntax: ${e.message}")
        }
        if (parsed.isEmpty()) {
            return GraphQlResolutionResult(error = "No executable GraphQL operation found in document.")
        }

        val target = if (!requestedOperationName.isNullOrBlank()) {
            val wanted = requestedOperationName.trim()
            parsed.firstOrNull { it.name == wanted }
                ?: return GraphQlResolutionResult(
                    operationName = wanted,
                    error = "Unknown operation named '$wanted'.",
                )
        } else {
            if (parsed.size > 1) {
                return GraphQlResolutionResult(
                    error = "Must provide operation name if query contains multiple operations.",
                )
            }
            parsed.first()
        }

        val effectiveName = target.name?.takeIf { it.isNotBlank() }
            ?: target.rootFields.firstOrNull().orEmpty()
        val isIntrospection = target.rootFields.any { it == "__schema" || it == "__type" }
        return GraphQlResolutionResult(
            operationType = target.operationType,
            operationName = effectiveName,
            rootFields = target.rootFields,
            isIntrospection = isIntrospection,
            introspectionTypeArg = target.introspectionTypeArg,
        )
    }

    internal fun parseOperations(source: String): List<GraphQlParsedOperation> {
        val tokens = tokenize(source)
        var pos = 0
        fun peek(offset: Int = 0): Tok = tokens.getOrElse(pos + offset) { Tok(TokKind.EOF, "") }
        fun next(): Tok = tokens.getOrElse(pos++) { Tok(TokKind.EOF, "") }

        fun skipBalanced(open: String, close: String) {
            if (peek().text != open) return
            var depth = 0
            while (peek().kind != TokKind.EOF) {
                val t = next()
                if (t.text == open) depth++
                else if (t.text == close) {
                    depth--
                    if (depth == 0) return
                }
            }
            throw IllegalArgumentException("Unclosed '$open'")
        }

        fun parseRootSelectionSet(): Pair<List<String>, String?> {
            if (peek().text != "{") {
                throw IllegalArgumentException("Expected '{' to start selection set")
            }
            next() // consume '{'
            val fields = mutableListOf<String>()
            var typeArg: String? = null
            while (peek().kind != TokKind.EOF && peek().text != "}") {
                val t = peek()
                if (t.text == "...") {
                    next() // consume '...'
                    if (peek().text == "on") {
                        next()
                        if (peek().kind == TokKind.NAME) next()
                    } else if (peek().kind == TokKind.NAME) {
                        next() // fragment spread name
                    }
                    // Skip directives on fragment
                    while (peek().text == "@") {
                        next()
                        if (peek().kind == TokKind.NAME) next()
                        if (peek().text == "(") skipBalanced("(", ")")
                    }
                    if (peek().text == "{") skipBalanced("{", "}")
                    continue
                }
                if (t.kind != TokKind.NAME) {
                    next()
                    continue
                }
                val firstName = next().text
                val actualField = if (peek().text == ":") {
                    next() // consume ':'
                    if (peek().kind == TokKind.NAME) next().text else firstName
                } else {
                    firstName
                }
                fields.add(actualField)

                // Arguments (capture `name: "..."` for `__type`)
                if (peek().text == "(") {
                    if (actualField == "__type") {
                        val argStart = pos
                        skipBalanced("(", ")")
                        // Inspect tokens inside ( ... ) for name: "TypeName"
                        for (i in argStart until (pos - 2)) {
                            if (tokens[i].text == "name" && tokens[i + 1].text == ":" && tokens[i + 2].kind == TokKind.STRING) {
                                typeArg = tokens[i + 2].text
                                break
                            }
                        }
                    } else {
                        skipBalanced("(", ")")
                    }
                }
                // Directives
                while (peek().text == "@") {
                    next()
                    if (peek().kind == TokKind.NAME) next()
                    if (peek().text == "(") skipBalanced("(", ")")
                }
                // Nested selection set
                if (peek().text == "{") {
                    skipBalanced("{", "}")
                }
            }
            if (peek().text != "}") {
                throw IllegalArgumentException("Unclosed '{' in selection set")
            }
            next() // consume '}'
            return fields to typeArg
        }

        val operations = mutableListOf<GraphQlParsedOperation>()
        while (peek().kind != TokKind.EOF) {
            val tok = peek()
            when {
                tok.kind == TokKind.NAME && tok.text == "fragment" -> {
                    next() // fragment
                    while (peek().kind != TokKind.EOF && peek().text != "{") next()
                    skipBalanced("{", "}")
                }
                tok.kind == TokKind.NAME && tok.text in setOf("query", "mutation", "subscription") -> {
                    val opType = next().text
                    val opName = if (peek().kind == TokKind.NAME) next().text else null
                    if (peek().text == "(") skipBalanced("(", ")")
                    while (peek().text == "@") {
                        next()
                        if (peek().kind == TokKind.NAME) next()
                        if (peek().text == "(") skipBalanced("(", ")")
                    }
                    val (rootFields, typeArg) = parseRootSelectionSet()
                    operations.add(
                        GraphQlParsedOperation(
                            operationType = opType,
                            name = opName,
                            rootFields = rootFields,
                            introspectionTypeArg = typeArg,
                        )
                    )
                }
                tok.text == "{" -> {
                    val (rootFields, typeArg) = parseRootSelectionSet()
                    operations.add(
                        GraphQlParsedOperation(
                            operationType = "query",
                            name = null,
                            rootFields = rootFields,
                            introspectionTypeArg = typeArg,
                        )
                    )
                }
                else -> {
                    throw IllegalArgumentException("Unexpected token '${tok.text}'")
                }
            }
        }
        return operations
    }

    private fun tokenize(src: String): List<Tok> {
        val out = mutableListOf<Tok>()
        var i = 0
        val n = src.length
        while (i < n) {
            val c = src[i]
            when {
                c.isWhitespace() || c == ',' -> i++
                c == '#' -> {
                    while (i < n && src[i] != '\n') i++
                }
                c == '.' && i + 2 < n && src[i + 1] == '.' && src[i + 2] == '.' -> {
                    out.add(Tok(TokKind.PUNCT, "..."))
                    i += 3
                }
                c == '"' && i + 2 < n && src[i + 1] == '"' && src[i + 2] == '"' -> {
                    i += 3
                    val start = i
                    while (i + 2 < n && !(src[i] == '"' && src[i + 1] == '"' && src[i + 2] == '"')) {
                        if (src[i] == '\\' && i + 3 < n && src[i + 1] == '"' && src[i + 2] == '"' && src[i + 3] == '"') {
                            i += 4
                        } else {
                            i++
                        }
                    }
                    if (i + 2 >= n) throw IllegalArgumentException("Unterminated block string")
                    out.add(Tok(TokKind.STRING, src.substring(start, i)))
                    i += 3
                }
                c == '"' -> {
                    i++
                    val sb = StringBuilder()
                    var closed = false
                    while (i < n) {
                        val ch = src[i]
                        if (ch == '\\' && i + 1 < n) {
                            sb.append(src[i + 1])
                            i += 2
                        } else if (ch == '"') {
                            i++
                            closed = true
                            break
                        } else {
                            sb.append(ch)
                            i++
                        }
                    }
                    if (!closed) throw IllegalArgumentException("Unterminated string literal")
                    out.add(Tok(TokKind.STRING, sb.toString()))
                }
                c.isLetter() || c == '_' -> {
                    val start = i
                    while (i < n && (src[i].isLetterOrDigit() || src[i] == '_')) i++
                    out.add(Tok(TokKind.NAME, src.substring(start, i)))
                }
                c.isDigit() || c == '-' -> {
                    val start = i
                    i++
                    while (i < n && (src[i].isDigit() || src[i] == '.' || src[i] == 'e' || src[i] == 'E' || src[i] == '+' || src[i] == '-')) i++
                    out.add(Tok(TokKind.NAME, src.substring(start, i)))
                }
                else -> {
                    out.add(Tok(TokKind.PUNCT, c.toString()))
                    i++
                }
            }
        }
        out.add(Tok(TokKind.EOF, ""))
        return out
    }
}

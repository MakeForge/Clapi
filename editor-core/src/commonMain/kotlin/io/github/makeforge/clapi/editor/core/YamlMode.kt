// Modified by MakeForge (2026)
package io.github.makeforge.clapi.editor.core

/**
 * YAML syntax highlighting, indentation-based code folding, and basic syntax diagnostics
 * for Clapi's editor engine. Supports block scalars (`|`, `>`), comments (`#`), mapping keys,
 * sequence items (`-`), booleans/null, numbers, quoted strings, and `{{...}}` template tokens.
 */
object YamlMode : LanguageModeProvider {
    override val mode = LanguageMode.YAML
    override val displayName = "YAML"
    override val fileExtensions = listOf("yaml", "yml")
    override val mimeTypes = listOf("application/yaml", "application/x-yaml", "text/yaml", "text/x-yaml")
    override val foldingStyle = FoldingStyle.PLAIN

    private data class YamlLexState(val blockScalarIndent: Int)

    override fun tokenizeLine(line: String, lineNumber: Int, state: Any?): Pair<List<Token>, Any?> {
        val tokens = mutableListOf<Token>()
        if (line.isEmpty()) return tokens to state

        val leadingSpaces = line.indexOfFirst { it != ' ' }.let { if (it == -1) line.length else it }
        val trimmed = line.trim()

        // Continue multi-line block scalar (`|` or `>`) while indented deeper than its parent key.
        if (state is YamlLexState) {
            if (trimmed.isEmpty()) {
                return tokens to state
            }
            if (leadingSpaces > state.blockScalarIndent) {
                emitStringWithTemplates(line, leadingSpaces, line.length, tokens)
                return tokens to state
            }
        }

        if (trimmed.isEmpty()) return tokens to null

        var i = leadingSpaces
        // Full-line comment
        if (line[i] == '#') {
            tokens.add(Token(i, line.length, TokenType.COMMENT))
            return tokens to null
        }

        // YAML document markers `---` or `...`
        if (i == 0 && (trimmed == "---" || trimmed == "...")) {
            tokens.add(Token(0, trimmed.length, TokenType.KEYWORD))
            return tokens to null
        }

        // Sequence item marker `- ` or standalone `-`
        var effectiveIndent = leadingSpaces
        while (i < line.length && line[i] == '-' && (i + 1 == line.length || line[i + 1] == ' ')) {
            tokens.add(Token(i, i + 1, TokenType.PUNCTUATION))
            i++
            while (i < line.length && line[i] == ' ') i++
            effectiveIndent = i
        }
        if (i >= line.length) return tokens to null

        if (line[i] == '#') {
            tokens.add(Token(i, line.length, TokenType.COMMENT))
            return tokens to null
        }

        // Check for a mapping key (`key:` where `:` is followed by space or EOL outside quotes).
        val colonIndex = findMappingColon(line, i)
        if (colonIndex != -1) {
            val keyEnd = trimTrailingSpaces(line, i, colonIndex)
            if (keyEnd > i) {
                tokens.add(Token(i, keyEnd, TokenType.PROPERTY))
            }
            tokens.add(Token(colonIndex, colonIndex + 1, TokenType.PUNCTUATION))
            var valStart = colonIndex + 1
            while (valStart < line.length && line[valStart] == ' ') valStart++
            if (valStart >= line.length) return tokens to null

            // Check for block scalar indicator (`|`, `>`, `|-`, `|+`, `>-`, `>+`, `|2`, etc.)
            val blockEnd = scanBlockScalarIndicator(line, valStart)
            if (blockEnd != -1) {
                tokens.add(Token(valStart, blockEnd, TokenType.OPERATOR))
                var commentStart = blockEnd
                while (commentStart < line.length && line[commentStart] == ' ') commentStart++
                if (commentStart < line.length && line[commentStart] == '#') {
                    tokens.add(Token(commentStart, line.length, TokenType.COMMENT))
                }
                return tokens to YamlLexState(effectiveIndent)
            }

            tokenizeValueSegment(line, valStart, tokens)
            return tokens to null
        }

        // Otherwise, treat the remainder as a scalar/flow value.
        tokenizeValueSegment(line, i, tokens)
        return tokens to null
    }

    override fun foldingRegions(document: EditorDocument): List<FoldRegion> {
        val lineCount = document.lineCount
        if (lineCount < 2) return emptyList()

        val lines = document.lines()
        val indents = IntArray(lineCount) { idx ->
            val l = lines[idx]
            val trimmed = l.trim()
            if (trimmed.isEmpty() || trimmed.startsWith("#")) -1
            else l.indexOfFirst { it != ' ' }.let { if (it == -1) -1 else it }
        }

        val regions = mutableListOf<FoldRegion>()
        for (i in 0 until lineCount - 1) {
            val baseIndent = indents[i]
            if (baseIndent < 0) continue

            // Find next significant line
            var next = i + 1
            while (next < lineCount && indents[next] < 0) next++
            if (next >= lineCount || indents[next] <= baseIndent) continue

            // Extend fold until a significant line with indent <= baseIndent
            var lastChild = next
            var j = next + 1
            while (j < lineCount) {
                val ind = indents[j]
                if (ind >= 0) {
                    if (ind <= baseIndent) break
                    lastChild = j
                }
                j++
            }
            if (lastChild > i) {
                regions.add(FoldRegion(startLine = i + 1, endLine = lastChild + 1))
            }
        }
        return regions.sortedBy { it.startLine }
    }

    override fun validate(text: String): List<InlineEditorError> {
        if (text.isBlank()) return emptyList()
        val errors = mutableListOf<InlineEditorError>()
        val lines = text.split('\n')
        for ((idx, rawLine) in lines.withIndex()) {
            val line = rawLine.trimEnd('\r')
            val tabIdx = line.takeWhile { it == ' ' || it == '\t' }.indexOf('\t')
            if (tabIdx >= 0) {
                errors.add(
                    InlineEditorError(
                        line = idx + 1,
                        col = tabIdx + 1,
                        message = "YAML does not allow tabs for indentation; use spaces.",
                    )
                )
            }
        }
        return errors
    }

    private fun findMappingColon(line: String, start: Int): Int {
        var i = start
        var inSingle = false
        var inDouble = false
        var braceDepth = 0
        var bracketDepth = 0
        while (i < line.length) {
            val c = line[i]
            when {
                inDouble -> {
                    if (c == '\\') i++
                    else if (c == '"') inDouble = false
                }
                inSingle -> {
                    if (c == '\'') {
                        if (i + 1 < line.length && line[i + 1] == '\'') i++
                        else inSingle = false
                    }
                }
                c == '"' -> inDouble = true
                c == '\'' -> inSingle = true
                c == '#' && (i == start || line[i - 1] == ' ') -> return -1
                c == '{' -> braceDepth++
                c == '}' -> if (braceDepth > 0) braceDepth--
                c == '[' -> bracketDepth++
                c == ']' -> if (bracketDepth > 0) bracketDepth--
                c == ':' && braceDepth == 0 && bracketDepth == 0 -> {
                    if (i + 1 == line.length || line[i + 1] == ' ') {
                        return i
                    }
                }
            }
            i++
        }
        return -1
    }

    private fun scanBlockScalarIndicator(line: String, start: Int): Int {
        val c = line[start]
        if (c != '|' && c != '>') return -1
        var i = start + 1
        while (i < line.length && (line[i] == '-' || line[i] == '+' || line[i].isDigit())) {
            i++
        }
        // Must be followed by EOL or whitespace + optional comment
        var rest = i
        while (rest < line.length && line[rest] == ' ') rest++
        return if (rest == line.length || line[rest] == '#') i else -1
    }

    private fun tokenizeValueSegment(line: String, start: Int, tokens: MutableList<Token>) {
        // Strip trailing comment outside quotes
        val commentIdx = findInlineComment(line, start)
        val contentEnd = trimTrailingSpaces(line, start, if (commentIdx >= 0) commentIdx else line.length)
        if (contentEnd > start) {
            val first = line[start]
            when {
                first == '{' || first == '[' -> tokenizeFlowCollection(line, start, contentEnd, tokens)
                first == '"' || first == '\'' -> emitStringWithTemplates(line, start, contentEnd, tokens)
                else -> {
                    val rawVal = line.substring(start, contentEnd)
                    when {
                        rawVal in KEYWORDS -> tokens.add(Token(start, contentEnd, TokenType.KEYWORD))
                        isYamlNumber(rawVal) -> tokens.add(Token(start, contentEnd, TokenType.NUMBER))
                        rawVal.contains("{{") -> emitStringWithTemplates(line, start, contentEnd, tokens)
                        else -> tokens.add(Token(start, contentEnd, TokenType.STRING))
                    }
                }
            }
        }
        if (commentIdx >= 0) {
            tokens.add(Token(commentIdx, line.length, TokenType.COMMENT))
        }
    }

    private fun tokenizeFlowCollection(line: String, start: Int, end: Int, tokens: MutableList<Token>) {
        var i = start
        while (i < end) {
            val c = line[i]
            when {
                c == ' ' || c == '\t' -> i++
                c == '{' || c == '}' || c == '[' || c == ']' || c == ',' || c == ':' -> {
                    tokens.add(Token(i, i + 1, TokenType.PUNCTUATION))
                    i++
                }
                c == '"' || c == '\'' -> {
                    val quoteEnd = findQuotedEnd(line, i, end)
                    emitStringWithTemplates(line, i, quoteEnd, tokens)
                    i = quoteEnd
                }
                c == '{' && i + 1 < end && line[i + 1] == '{' -> {
                    val close = line.indexOf("}}", i + 2)
                    if (close in (i + 2) until end) {
                        tokens.add(Token(i, close + 2, TokenType.VALUE))
                        i = close + 2
                    } else {
                        tokens.add(Token(i, i + 1, TokenType.PUNCTUATION))
                        i++
                    }
                }
                else -> {
                    val wordStart = i
                    while (i < end && line[i] !in charArrayOf('{', '}', '[', ']', ',', ':', '"', '\'')) {
                        i++
                    }
                    val trimmedEnd = trimTrailingSpaces(line, wordStart, i)
                    if (trimmedEnd > wordStart) {
                        val word = line.substring(wordStart, trimmedEnd)
                        val type = when {
                            word in KEYWORDS -> TokenType.KEYWORD
                            isYamlNumber(word) -> TokenType.NUMBER
                            else -> TokenType.STRING
                        }
                        if (type == TokenType.STRING && word.contains("{{")) {
                            emitStringWithTemplates(line, wordStart, trimmedEnd, tokens)
                        } else {
                            tokens.add(Token(wordStart, trimmedEnd, type))
                        }
                    }
                }
            }
        }
    }

    private fun emitStringWithTemplates(line: String, start: Int, end: Int, tokens: MutableList<Token>) {
        var pos = start
        while (pos < end) {
            val open = line.indexOf("{{", pos)
            if (open < 0 || open >= end) {
                if (pos < end) tokens.add(Token(pos, end, TokenType.STRING))
                break
            }
            val close = line.indexOf("}}", open + 2)
            if (close < 0 || close + 2 > end) {
                tokens.add(Token(pos, end, TokenType.STRING))
                break
            }
            if (open > pos) {
                tokens.add(Token(pos, open, TokenType.STRING))
            }
            tokens.add(Token(open, close + 2, TokenType.VALUE))
            pos = close + 2
        }
    }

    private fun findQuotedEnd(line: String, quoteStart: Int, limit: Int): Int {
        val quote = line[quoteStart]
        var i = quoteStart + 1
        while (i < limit) {
            val c = line[i]
            if (quote == '"' && c == '\\') {
                i += 2
                continue
            }
            if (c == quote) {
                if (quote == '\'' && i + 1 < limit && line[i + 1] == '\'') {
                    i += 2
                    continue
                }
                return i + 1
            }
            i++
        }
        return limit
    }

    private fun findInlineComment(line: String, start: Int): Int {
        var i = start
        var inSingle = false
        var inDouble = false
        while (i < line.length) {
            val c = line[i]
            when {
                inDouble -> {
                    if (c == '\\') i++
                    else if (c == '"') inDouble = false
                }
                inSingle -> {
                    if (c == '\'') {
                        if (i + 1 < line.length && line[i + 1] == '\'') i++
                        else inSingle = false
                    }
                }
                c == '"' -> inDouble = true
                c == '\'' -> inSingle = true
                c == '#' && (i == start || line[i - 1] == ' ') -> return i
            }
            i++
        }
        return -1
    }

    private fun trimTrailingSpaces(line: String, start: Int, end: Int): Int {
        var e = end
        while (e > start && line[e - 1] == ' ') e--
        return e
    }

    private fun isYamlNumber(value: String): Boolean {
        if (value.isEmpty()) return false
        return YAML_NUMBER_REGEX.matches(value)
    }

    private val KEYWORDS = setOf("true", "false", "True", "False", "TRUE", "FALSE", "null", "Null", "NULL", "~")
    private val YAML_NUMBER_REGEX = Regex("""^[+-]?(\d+(\.\d+)?([eE][+-]?\d+)?|0x[0-9a-fA-F]+)$""")
}

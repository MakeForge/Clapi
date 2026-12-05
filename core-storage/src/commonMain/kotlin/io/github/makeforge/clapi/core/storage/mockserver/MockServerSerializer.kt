package io.github.makeforge.clapi.core.storage.mockserver

import com.charleskorn.kaml.Yaml
import com.charleskorn.kaml.YamlException
import com.charleskorn.kaml.YamlList
import com.charleskorn.kaml.YamlMap
import com.charleskorn.kaml.YamlNode
import com.charleskorn.kaml.YamlNull
import com.charleskorn.kaml.YamlScalar
import io.github.makeforge.clapi.core.model.mockserver.CLAPI_MOCK_SCHEMA_VERSION
import io.github.makeforge.clapi.core.model.mockserver.MockServerDocument
import io.github.makeforge.clapi.core.model.mockserver.MockValidationIssue
import io.github.makeforge.clapi.core.model.mockserver.MockValidationSeverity
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonObject

data class MockYamlParseResult(
    val document: MockServerDocument? = null,
    val issues: List<MockValidationIssue> = emptyList(),
) {
    val isValid: Boolean
        get() = document != null && issues.none { it.severity == MockValidationSeverity.ERROR }
}

object MockServerSerializer {

    val json: Json = Json {
        prettyPrint = true
        isLenient = true
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
    }

    private val kaml: Yaml = Yaml.default

    fun starterYaml(name: String = "My HTTP Mock", port: Int = 0): String = """
clapiMock: "$CLAPI_MOCK_SCHEMA_VERSION"
protocol: http
info:
  name: "${escapeYamlDoubleQuoted(name)}"
  description: "Local HTTP mock server"
server:
  host: "127.0.0.1"
  port: $port
  basePath: ""
  cors:
    enabled: true
variables:
  - name: serviceName
    value: "clapi-mock"
routes:
  - id: health
    name: "Health check"
    method: GET
    path: /health
    response:
      status: 200
      mimeType: application/json
      body: |
        {
          "status": "ok",
          "service": "{{serviceName}}",
          "timestamp": "{{${'$'}isoTimestamp}}"
        }
  - id: get-user
    name: "Get user by ID"
    method: GET
    path: /users/:id
    response:
      status: 200
      mimeType: application/json
      headers:
        - name: X-Mock-Route
          value: get-user
      body: |
        {
          "id": "{{req.params.id}}",
          "name": "{{${'$'}randomFullName}}",
          "email": "{{${'$'}randomEmail}}",
          "role": "{{req.query.role | default: 'member'}}"
        }
  - id: create-user
    name: "Create user"
    method: POST
    path: /users
    delayMs: 50
    response:
      status: 201
      mimeType: application/json
      body: |
        {
          "id": "{{${'$'}guid}}",
          "name": "{{req.body.name | default: 'Anonymous'}}",
          "createdAt": "{{${'$'}isoTimestamp}}"
        }
""".trimIndent() + "\n"

    fun serializeJson(document: MockServerDocument): String {
        val clean = sanitizeForPortableExport(document)
        return json.encodeToString(MockServerDocument.serializer(), clean)
    }

    fun deserializeJson(rawJson: String): MockServerDocument =
        json.decodeFromString(MockServerDocument.serializer(), rawJson)

    fun serializeYaml(document: MockServerDocument): String {
        val clean = sanitizeForPortableExport(document)
        val rootElement = json.encodeToJsonElement(MockServerDocument.serializer(), clean).jsonObject
        val mutable = rootElement.toMutableMap()
        if (clean.extensions.isEmpty()) {
            mutable.remove("extensions")
        }
        if (clean.variables.isEmpty()) {
            mutable.remove("variables")
        }
        return formatYamlObject(JsonObject(mutable), indent = 0).trimEnd() + "\n"
    }

    fun deserializeYaml(rawYaml: String): MockServerDocument {
        val yamlNode = kaml.parseToYamlNode(rawYaml)
        val jsonElement = yamlNodeToJsonElement(yamlNode, rawYaml.lines())
        if (jsonElement !is JsonObject) {
            throw IllegalArgumentException("Mock server YAML root must be a mapping/object")
        }
        return json.decodeFromJsonElement(MockServerDocument.serializer(), jsonElement)
    }

    fun parseAndValidate(
        rawYaml: String,
        validator: MockServerSchemaValidator = MockServerSchemaValidator(),
    ): MockYamlParseResult {
        if (rawYaml.isBlank()) {
            return MockYamlParseResult(
                document = null,
                issues = listOf(
                    MockValidationIssue(
                        path = "$",
                        message = "Mock server YAML cannot be empty.",
                        line = 1,
                        column = 1,
                        severity = MockValidationSeverity.ERROR,
                        keyword = "syntax",
                    )
                ),
            )
        }

        val parsedNode = try {
            kaml.parseToYamlNode(rawYaml)
        } catch (e: YamlException) {
            return MockYamlParseResult(
                document = null,
                issues = listOf(
                    MockValidationIssue(
                        path = e.path.toHumanReadableString().ifBlank { "$" },
                        message = e.message,
                        line = e.line.coerceAtLeast(1),
                        column = e.column.coerceAtLeast(1),
                        severity = MockValidationSeverity.ERROR,
                        keyword = "syntax",
                    )
                ),
            )
        } catch (e: Exception) {
            return MockYamlParseResult(
                document = null,
                issues = listOf(
                    MockValidationIssue(
                        path = "$",
                        message = e.message ?: "Invalid YAML syntax",
                        line = 1,
                        column = 1,
                        severity = MockValidationSeverity.ERROR,
                        keyword = "syntax",
                    )
                ),
            )
        }

        val lineIndex = buildYamlPathLineIndex(parsedNode)
        val schemaIssues = validator.validateYaml(rawYaml).map { issue ->
            if (issue.line != null) {
                issue
            } else {
                val resolvedLine = resolveLineForPath(issue.path, lineIndex)
                issue.copy(line = resolvedLine)
            }
        }

        val hasErrors = schemaIssues.any { it.severity == MockValidationSeverity.ERROR }
        if (hasErrors) {
            return MockYamlParseResult(document = null, issues = schemaIssues)
        }

        val doc = try {
            val jsonEl = yamlNodeToJsonElement(parsedNode, rawYaml.lines())
            json.decodeFromJsonElement(MockServerDocument.serializer(), jsonEl)
        } catch (e: Exception) {
            return MockYamlParseResult(
                document = null,
                issues = schemaIssues + MockValidationIssue(
                    path = "$",
                    message = "Failed to decode mock server document: ${e.message}",
                    line = 1,
                    column = 1,
                    severity = MockValidationSeverity.ERROR,
                    keyword = "decode",
                ),
            )
        }

        val semanticIssues = validateSemantics(doc, lineIndex)
        val allIssues = schemaIssues + semanticIssues
        val validDoc = if (allIssues.none { it.severity == MockValidationSeverity.ERROR }) doc else null
        return MockYamlParseResult(document = validDoc, issues = allIssues)
    }

    internal fun validateSemantics(
        doc: MockServerDocument,
        lineIndex: Map<String, Int> = emptyMap(),
    ): List<MockValidationIssue> {
        val issues = mutableListOf<MockValidationIssue>()
        val seenTargets = mutableMapOf<Pair<String, String>, Int>()

        doc.routes.forEachIndexed { idx, route ->
            val routePathKey = "$.routes[$idx].path"
            val path = route.path.trim()
            val wildcardIdx = path.indexOf('*')
            if (wildcardIdx >= 0) {
                val validTrailing = path == "/*" || (wildcardIdx == path.length - 1 && path.endsWith("/*"))
                if (!validTrailing) {
                    issues.add(
                        MockValidationIssue(
                            path = routePathKey,
                            message = "Wildcard '*' is only permitted as the final trailing segment (e.g. '/files/*').",
                            line = resolveLineForPath(routePathKey, lineIndex),
                            severity = MockValidationSeverity.ERROR,
                            keyword = "wildcard",
                        )
                    )
                }
            }

            if (route.enabled) {
                val normalizedMethod = route.method.trim().uppercase()
                val normalizedPath = normalizePathForDuplicateCheck(path)
                val target = normalizedMethod to normalizedPath
                val firstIdx = seenTargets[target]
                if (firstIdx != null) {
                    issues.add(
                        MockValidationIssue(
                            path = "$.routes[$idx]",
                            message = "Duplicate enabled route '$normalizedMethod $path' (also declared at routes[$firstIdx]); first matching route takes precedence.",
                            line = resolveLineForPath("$.routes[$idx]", lineIndex),
                            severity = MockValidationSeverity.WARNING,
                            keyword = "duplicateRoute",
                        )
                    )
                } else {
                    seenTargets[target] = idx
                }
            }
        }

        return issues
    }

    private fun normalizePathForDuplicateCheck(path: String): String {
        val trimmed = path.trim()
        if (trimmed == "/") return "/"
        return trimmed.trimEnd('/').replace(Regex("\\{([^/}]+)\\}"), ":$1")
    }

    private fun sanitizeForPortableExport(document: MockServerDocument): MockServerDocument =
        document.copy(
            clapiMock = CLAPI_MOCK_SCHEMA_VERSION,
            routes = document.routes.map { r ->
                r.copy(method = r.method.trim().uppercase())
            },
        )

    private fun buildYamlPathLineIndex(node: YamlNode, currentPath: String = "$", out: MutableMap<String, Int> = linkedMapOf()): Map<String, Int> {
        out.putIfAbsent(currentPath, node.location.line.coerceAtLeast(1))
        when (node) {
            is YamlMap -> {
                for ((keyNode, valueNode) in node.entries) {
                    val key = keyNode.content
                    val childPath = "$currentPath.$key"
                    out.putIfAbsent(childPath, keyNode.location.line.coerceAtLeast(1))
                    buildYamlPathLineIndex(valueNode, childPath, out)
                }
            }
            is YamlList -> {
                node.items.forEachIndexed { idx, item ->
                    val itemPath = "$currentPath[$idx]"
                    out.putIfAbsent(itemPath, item.location.line.coerceAtLeast(1))
                    buildYamlPathLineIndex(item, itemPath, out)
                }
            }
            else -> Unit
        }
        return out
    }

    private fun resolveLineForPath(rawPath: String, lineIndex: Map<String, Int>): Int? {
        if (lineIndex.isEmpty()) return null
        val withRoot = if (rawPath.startsWith("/")) {
            "$." + rawPath.removePrefix("/")
        } else {
            rawPath
        }
        val normalized = withRoot
            .replace(Regex("/(\\d+)")) { "[${it.groupValues[1]}]" }
            .replace("/", ".")
            .ifBlank { "$" }
        lineIndex[normalized]?.let { return it }
        // Walk up parent segments until a line is found
        var cursor = normalized
        while (cursor.contains('.') || cursor.contains('[')) {
            cursor = when {
                cursor.endsWith("]") -> cursor.substringBeforeLast('[')
                else -> cursor.substringBeforeLast('.')
            }
            lineIndex[cursor]?.let { return it }
        }
        return lineIndex["$"]
    }

    private fun yamlNodeToJsonElement(node: YamlNode, sourceLines: List<String>): JsonElement {
        return when (node) {
            is YamlScalar -> {
                val content = node.content
                when {
                    isQuotedOrBlockScalar(node, sourceLines) -> JsonPrimitive(content)
                    content.equals("true", ignoreCase = true) -> JsonPrimitive(true)
                    content.equals("false", ignoreCase = true) -> JsonPrimitive(false)
                    content.equals("null", ignoreCase = true) || content == "~" -> JsonNull
                    content.toLongOrNull() != null -> JsonPrimitive(content.toLong())
                    content.toDoubleOrNull() != null -> JsonPrimitive(content.toDouble())
                    else -> JsonPrimitive(content)
                }
            }
            is YamlNull -> JsonNull
            is YamlList -> JsonArray(node.items.map { yamlNodeToJsonElement(it, sourceLines) })
            is YamlMap -> {
                val map = linkedMapOf<String, JsonElement>()
                for ((keyNode, valueNode) in node.entries) {
                    map[keyNode.content] = yamlNodeToJsonElement(valueNode, sourceLines)
                }
                JsonObject(map)
            }
            else -> JsonPrimitive(node.contentToString())
        }
    }

    private fun isQuotedOrBlockScalar(node: YamlScalar, sourceLines: List<String>): Boolean {
        val line = sourceLines.getOrNull(node.location.line - 1) ?: return false
        val ch = line.getOrNull(node.location.column - 1) ?: return false
        return ch == '"' || ch == '\'' || ch == '|' || ch == '>'
    }

    private fun formatYamlObject(obj: JsonObject, indent: Int): String {
        if (obj.isEmpty()) return "{}"
        val indentStr = "  ".repeat(indent)
        val sb = StringBuilder()
        obj.entries.forEachIndexed { idx, (key, value) ->
            if (idx > 0) sb.append('\n')
            sb.append(indentStr).append(key).append(':')
            when (value) {
                is JsonObject -> {
                    if (value.isEmpty()) {
                        sb.append(" {}")
                    } else {
                        sb.append('\n').append(formatYamlObject(value, indent + 1))
                    }
                }
                is JsonArray -> {
                    if (value.isEmpty()) {
                        sb.append(" []")
                    } else {
                        sb.append('\n').append(formatYamlArray(value, indent + 1))
                    }
                }
                is JsonPrimitive -> {
                    sb.append(formatYamlScalarValue(value, indent + 1))
                }
                JsonNull -> sb.append(" null")
            }
        }
        return sb.toString()
    }

    private fun formatYamlArray(arr: JsonArray, indent: Int): String {
        val indentStr = "  ".repeat(indent)
        val sb = StringBuilder()
        arr.forEachIndexed { idx, item ->
            if (idx > 0) sb.append('\n')
            when (item) {
                is JsonObject -> {
                    if (item.isEmpty()) {
                        sb.append(indentStr).append("- {}")
                    } else {
                        val rendered = formatYamlObject(item, indent + 1)
                        val lines = rendered.lines()
                        sb.append(indentStr).append("- ").append(lines.first().trimStart())
                        for (i in 1 until lines.size) {
                            sb.append('\n').append(lines[i])
                        }
                    }
                }
                is JsonArray -> {
                    sb.append(indentStr).append("-")
                    if (item.isEmpty()) sb.append(" []")
                    else sb.append('\n').append(formatYamlArray(item, indent + 1))
                }
                is JsonPrimitive -> {
                    sb.append(indentStr).append('-').append(formatYamlScalarValue(item, indent + 1))
                }
                JsonNull -> sb.append(indentStr).append("- null")
            }
        }
        return sb.toString()
    }

    private fun formatYamlScalarValue(primitive: JsonPrimitive, blockIndent: Int): String {
        if (!primitive.isString) return " ${primitive.content}"
        val s = primitive.content
        if (s.contains('\n')) {
            val blockPrefix = "  ".repeat(blockIndent)
            val chomp = if (s.endsWith('\n')) "|" else "|-"
            val trimmedLines = s.trimEnd('\n').split('\n')
            return buildString {
                append(' ').append(chomp)
                for (line in trimmedLines) {
                    append('\n')
                    if (line.isNotEmpty()) {
                        append(blockPrefix).append(line)
                    }
                }
            }
        }
        val needsQuotes = s.isEmpty() ||
            s.startsWith('{') || s.startsWith('[') ||
            s.startsWith('*') || s.startsWith('&') ||
            s.startsWith('!') || s.startsWith('|') ||
            s.startsWith('>') || s.startsWith('%') ||
            s.startsWith('@') || s.startsWith('`') ||
            s.startsWith("- ") || s.startsWith("? ") ||
            s.startsWith('\'') || s.startsWith('"') ||
            s.contains(": ") || s.endsWith(':') ||
            s.contains('#') || s.contains('"') ||
            s.contains("{{") ||
            s.equals("true", ignoreCase = true) ||
            s.equals("false", ignoreCase = true) ||
            s.equals("null", ignoreCase = true) ||
            s == "~" ||
            s.toLongOrNull() != null || s.toDoubleOrNull() != null ||
            s.trim() != s

        return if (needsQuotes) {
            " \"${escapeYamlDoubleQuoted(s)}\""
        } else {
            " $s"
        }
    }

    private fun escapeYamlDoubleQuoted(value: String): String =
        value
            .replace("\\", "\\\\")
            .replace("\"", "\\\"")
            .replace("\r", "\\r")
            .replace("\n", "\\n")
            .replace("\t", "\\t")
}

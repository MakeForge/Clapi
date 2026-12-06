package io.github.makeforge.clapi.core.storage.mockserver

import com.charleskorn.kaml.Yaml
import com.charleskorn.kaml.YamlException
import com.charleskorn.kaml.YamlList
import com.charleskorn.kaml.YamlMap
import com.charleskorn.kaml.YamlNode
import com.charleskorn.kaml.YamlNull
import com.charleskorn.kaml.YamlScalar
import io.github.makeforge.clapi.core.model.mockserver.CLAPI_MOCK_SCHEMA_VERSION
import io.github.makeforge.clapi.core.model.mockserver.HttpMockMatch
import io.github.makeforge.clapi.core.model.mockserver.MockProtocol
import io.github.makeforge.clapi.core.model.mockserver.MockServerDocument
import io.github.makeforge.clapi.core.model.mockserver.MockValidationIssue
import io.github.makeforge.clapi.core.model.mockserver.MockValidationSeverity
import io.github.makeforge.clapi.core.model.mockserver.SUPPORTED_GRPC_STATUS_CODES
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

    fun starterYaml(
        name: String = "My HTTP Mock",
        port: Int = 0,
        protocol: MockProtocol = MockProtocol.HTTP,
    ): String = when (protocol) {
        MockProtocol.HTTP -> starterHttpYaml(name, port)
        MockProtocol.GRAPHQL -> starterGraphQlYaml(name, port)
        MockProtocol.GRPC -> starterGrpcYaml(name, port)
    }

    private fun starterHttpYaml(name: String, port: Int): String = """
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

    private fun starterGraphQlYaml(name: String, port: Int): String = """
clapiMock: "$CLAPI_MOCK_SCHEMA_VERSION"
protocol: graphql
info:
  name: "${escapeYamlDoubleQuoted(name)}"
  description: "Local GraphQL mock server"
server:
  host: "127.0.0.1"
  port: $port
  cors:
    enabled: true
graphql:
  endpoint: "/graphql"
  schema: |
    type Query {
      user(id: ID!): User
    }
    type Mutation {
      updateUser(id: ID!, name: String!): User
    }
    type User {
      id: ID!
      name: String!
      email: String!
    }
  operations:
    - id: get-user-missing
      name: "Missing user error"
      operationType: query
      operationName: GetUser
      match:
        variables:
          id: "404"
      response:
        status: 200
        errors:
          - message: "User 404 not found"
            path:
              - user
            extensions:
              code: NOT_FOUND
    - id: get-user
      name: "Get user by ID"
      operationType: query
      operationName: GetUser
      response:
        status: 200
        data: |
          {
            "user": {
              "id": "{{req.variables.id | default: '1'}}",
              "name": "{{${'$'}randomFullName}}",
              "email": "{{${'$'}randomEmail}}"
            }
          }
    - id: update-user
      name: "Update user mutation"
      operationType: mutation
      operationName: UpdateUser
      response:
        status: 200
        data: |
          {
            "updateUser": {
              "id": "{{req.variables.id | default: '1'}}",
              "name": "{{req.variables.name | default: 'Updated User'}}",
              "email": "{{${'$'}randomEmail}}"
            }
          }
""".trimIndent() + "\n"

    private fun starterGrpcYaml(name: String, port: Int): String = """
clapiMock: "$CLAPI_MOCK_SCHEMA_VERSION"
protocol: grpc
info:
  name: "${escapeYamlDoubleQuoted(name)}"
  description: "Local gRPC unary mock server"
server:
  host: "127.0.0.1"
  port: $port
grpc:
  reflectionEnabled: true
  inlineProtos:
    - name: users.proto
      content: |
        syntax = "proto3";
        package users;

        service UserService {
          rpc GetUser (GetUserRequest) returns (UserResponse);
        }

        message GetUserRequest {
          string id = 1;
        }

        message UserResponse {
          string id = 1;
          string name = 2;
          string email = 3;
        }
  methods:
    - id: get-user-not-found
      name: "User not found"
      service: users.UserService
      method: GetUser
      match:
        body:
          id: "404"
      response:
        status: NOT_FOUND
        statusMessage: "User {{req.body.id}} does not exist"
        trailers:
          - name: x-error-code
            value: USER_NOT_FOUND
    - id: get-user
      name: "Get user"
      service: users.UserService
      method: GetUser
      response:
        status: OK
        headers:
          - name: x-mock-server
            value: clapi-grpc
        body: |
          {
            "id": "{{req.body.id | default: '1'}}",
            "name": "{{${'$'}randomFullName}}",
            "email": "{{${'$'}randomEmail}}"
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
        if (clean.protocol != MockProtocol.HTTP && clean.routes.isEmpty()) {
            mutable.remove("routes")
        }
        if (clean.graphql == null) {
            mutable.remove("graphql")
        }
        if (clean.grpc == null) {
            mutable.remove("grpc")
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
        val seenTargets = mutableMapOf<Triple<String, String, String>, Int>()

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
                val matchSignature = normalizeMatchForDuplicateCheck(route.match)
                val target = Triple(normalizedMethod, normalizedPath, matchSignature)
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

        when (doc.protocol) {
            MockProtocol.HTTP -> {
                if (doc.graphql != null) {
                    issues.add(
                        MockValidationIssue(
                            path = "$.graphql",
                            message = "'graphql' configuration is only allowed when protocol is 'graphql'.",
                            line = resolveLineForPath("$.graphql", lineIndex),
                            severity = MockValidationSeverity.ERROR,
                            keyword = "protocolMismatch",
                        )
                    )
                }
                if (doc.grpc != null) {
                    issues.add(
                        MockValidationIssue(
                            path = "$.grpc",
                            message = "'grpc' configuration is only allowed when protocol is 'grpc'.",
                            line = resolveLineForPath("$.grpc", lineIndex),
                            severity = MockValidationSeverity.ERROR,
                            keyword = "protocolMismatch",
                        )
                    )
                }
            }
            MockProtocol.GRAPHQL -> {
                if (doc.routes.isNotEmpty()) {
                    issues.add(
                        MockValidationIssue(
                            path = "$.routes",
                            message = "'routes' is only used for 'http' mocks; define GraphQL operations under 'graphql.operations'.",
                            line = resolveLineForPath("$.routes", lineIndex),
                            severity = MockValidationSeverity.ERROR,
                            keyword = "protocolMismatch",
                        )
                    )
                }
                if (doc.grpc != null) {
                    issues.add(
                        MockValidationIssue(
                            path = "$.grpc",
                            message = "'grpc' configuration is not valid when protocol is 'graphql'.",
                            line = resolveLineForPath("$.grpc", lineIndex),
                            severity = MockValidationSeverity.ERROR,
                            keyword = "protocolMismatch",
                        )
                    )
                }
                if (doc.graphql == null) {
                    issues.add(
                        MockValidationIssue(
                            path = "$.graphql",
                            message = "GraphQL mock servers require a 'graphql' section.",
                            line = resolveLineForPath("$.protocol", lineIndex),
                            severity = MockValidationSeverity.ERROR,
                            keyword = "required",
                        )
                    )
                }
            }
            MockProtocol.GRPC -> {
                if (doc.routes.isNotEmpty()) {
                    issues.add(
                        MockValidationIssue(
                            path = "$.routes",
                            message = "'routes' is only used for 'http' mocks; define gRPC methods under 'grpc.methods'.",
                            line = resolveLineForPath("$.routes", lineIndex),
                            severity = MockValidationSeverity.ERROR,
                            keyword = "protocolMismatch",
                        )
                    )
                }
                if (doc.graphql != null) {
                    issues.add(
                        MockValidationIssue(
                            path = "$.graphql",
                            message = "'graphql' configuration is not valid when protocol is 'grpc'.",
                            line = resolveLineForPath("$.graphql", lineIndex),
                            severity = MockValidationSeverity.ERROR,
                            keyword = "protocolMismatch",
                        )
                    )
                }
                val grpcCfg = doc.grpc
                if (grpcCfg == null) {
                    issues.add(
                        MockValidationIssue(
                            path = "$.grpc",
                            message = "gRPC mock servers require a 'grpc' section.",
                            line = resolveLineForPath("$.protocol", lineIndex),
                            severity = MockValidationSeverity.ERROR,
                            keyword = "required",
                        )
                    )
                } else {
                    if (grpcCfg.protoFiles.isEmpty() && grpcCfg.inlineProtos.isEmpty()) {
                        issues.add(
                            MockValidationIssue(
                                path = "$.grpc",
                                message = "gRPC mock servers require at least one entry in 'grpc.protoFiles' or 'grpc.inlineProtos'.",
                                line = resolveLineForPath("$.grpc", lineIndex),
                                severity = MockValidationSeverity.ERROR,
                                keyword = "protoSourceRequired",
                            )
                        )
                    }
                    grpcCfg.methods.forEachIndexed { idx, method ->
                        val status = method.response.status.trim().uppercase()
                        if (status !in SUPPORTED_GRPC_STATUS_CODES) {
                            val statusPath = "$.grpc.methods[$idx].response.status"
                            issues.add(
                                MockValidationIssue(
                                    path = statusPath,
                                    message = "Unsupported gRPC status '$status'.",
                                    line = resolveLineForPath(statusPath, lineIndex),
                                    severity = MockValidationSeverity.ERROR,
                                    keyword = "enum",
                                )
                            )
                        }
                    }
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

    private fun normalizeMatchForDuplicateCheck(match: HttpMockMatch?): String {
        if (match == null) return ""
        val headers = match.headers.entries
            .map { it.key.trim().lowercase() to it.value }
            .sortedBy { it.first }
        val query = match.query.entries
            .map { it.key to it.value }
            .sortedBy { it.first }
        val body = match.body.entries
            .map { it.key to it.value.toString() }
            .sortedBy { it.first }
        val bodyText = match.bodyText
        if (headers.isEmpty() && query.isEmpty() && body.isEmpty() && bodyText == null) return ""
        return "h=$headers|q=$query|b=$body|t=$bodyText"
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

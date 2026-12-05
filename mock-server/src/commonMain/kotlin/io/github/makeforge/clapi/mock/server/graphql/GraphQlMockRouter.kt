package io.github.makeforge.clapi.mock.server.graphql

import io.github.makeforge.clapi.core.model.mockserver.GraphQlMockConfig
import io.github.makeforge.clapi.core.model.mockserver.GraphQlMockOperation
import io.github.makeforge.clapi.core.model.mockserver.MockServerDocument
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.io.File

data class CompiledGraphQlOperation(
    val operation: GraphQlMockOperation,
    val declarationOrder: Int,
    val normalizedType: String,
    val normalizedName: String,
)

data class CompiledGraphQlMockTable(
    val document: MockServerDocument,
    val endpoint: String,
    val sdlSchema: GraphQlSdlSchema?,
    val operations: List<CompiledGraphQlOperation>,
) {
    val activeOperationCount: Int get() = operations.size
}

object GraphQlMockRouter {

    fun compile(
        document: MockServerDocument,
        baseDir: String? = null,
    ): CompiledGraphQlMockTable {
        val cfg = document.graphql ?: GraphQlMockConfig()
        val endpoint = normalizeEndpoint(cfg.endpoint)
        val sdlText = resolveSdlText(cfg, baseDir)
        val parsedSdl = sdlText?.takeIf { it.isNotBlank() }?.let {
            runCatching { GraphQlSdlIntrospector.parseSdl(it) }.getOrNull()
        }
        val compiledOps = cfg.operations.mapIndexedNotNull { idx, op ->
            if (!op.enabled) null
            else CompiledGraphQlOperation(
                operation = op,
                declarationOrder = idx,
                normalizedType = op.operationType.trim().lowercase().ifBlank { "query" },
                normalizedName = op.operationName.trim(),
            )
        }
        return CompiledGraphQlMockTable(
            document = document,
            endpoint = endpoint,
            sdlSchema = parsedSdl,
            operations = compiledOps,
        )
    }

    fun match(
        table: CompiledGraphQlMockTable,
        operationType: String,
        operationName: String,
        rootFields: List<String>,
        variables: JsonElement?,
        headers: Map<String, String>,
    ): CompiledGraphQlOperation? {
        val normType = operationType.trim().lowercase()
        val normName = operationName.trim()

        var best: CompiledGraphQlOperation? = null
        var bestScore = Int.MIN_VALUE

        for (candidate in table.operations) {
            // Check operationType
            val typeScore = when {
                candidate.normalizedType == normType -> 1000
                candidate.normalizedType == "*" -> 0
                else -> continue
            }

            // Check operationName (exact name, exact root field fallback, or '*' wildcard)
            val nameScore = when {
                candidate.normalizedName == normName && normName.isNotEmpty() -> 500
                candidate.normalizedName in rootFields -> 450
                candidate.normalizedName == "*" -> 0
                else -> continue
            }

            // Evaluate optional match predicates
            val matchRule = candidate.operation.match
            var predicateScore = 0
            if (matchRule != null) {
                var allMatched = true
                for ((varPath, expected) in matchRule.variables) {
                    val actual = navigateJsonElement(variables, varPath.split('.').filter { it.isNotEmpty() })
                    if (!jsonValuesMatch(actual, expected)) {
                        allMatched = false
                        break
                    }
                    predicateScore += 10
                }
                if (!allMatched) continue

                for ((headerKey, expectedVal) in matchRule.headers) {
                    val actualHeader = headers.entries.firstOrNull { it.key.equals(headerKey, ignoreCase = true) }?.value
                    if (actualHeader == null || actualHeader != expectedVal) {
                        allMatched = false
                        break
                    }
                    predicateScore += 5
                }
                if (!allMatched) continue
            }

            val totalScore = typeScore + nameScore + predicateScore
            if (totalScore > bestScore) {
                bestScore = totalScore
                best = candidate
            }
        }
        return best
    }

    internal fun normalizeEndpoint(raw: String): String {
        val trimmed = raw.trim().ifBlank { "/graphql" }
        val withSlash = if (trimmed.startsWith("/")) trimmed else "/$trimmed"
        return if (withSlash.length > 1) withSlash.trimEnd('/') else withSlash
    }

    private fun resolveSdlText(cfg: GraphQlMockConfig, baseDir: String?): String? {
        if (!cfg.schema.isNullOrBlank()) return cfg.schema
        val filePath = cfg.schemaFile?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val file = File(filePath).let { f ->
            if (f.isAbsolute || baseDir.isNullOrBlank()) f
            else File(baseDir, filePath.replace('\\', '/').removePrefix("./").trimStart('/'))
        }
        return if (file.isFile) runCatching { file.readText() }.getOrNull() else null
    }

    internal fun navigateJsonElement(root: JsonElement?, segments: List<String>): JsonElement? {
        var current: JsonElement? = root ?: return null
        for (seg in segments) {
            current = when (current) {
                is JsonObject -> current[seg]
                is JsonArray -> seg.toIntOrNull()?.let { current.getOrNull(it) }
                else -> null
            } ?: return null
        }
        return current
    }

    internal fun jsonValuesMatch(actual: JsonElement?, expected: JsonElement): Boolean {
        if (actual == null) return expected is JsonNull
        if (actual == expected) return true
        if (actual is JsonPrimitive && expected is JsonPrimitive) {
            return actual.content == expected.content
        }
        return false
    }
}

package io.github.makeforge.clapi.mock.server.grpc

import io.github.makeforge.clapi.core.model.mockserver.GrpcMockConfig
import io.github.makeforge.clapi.core.model.mockserver.GrpcMockMethod
import io.github.makeforge.clapi.core.model.mockserver.MockServerDocument
import io.github.makeforge.clapi.mock.server.graphql.GraphQlMockRouter
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

data class CompiledGrpcMethod(
    val method: GrpcMockMethod,
    val fullMethodName: String,
    val declarationOrder: Int,
)

data class CompiledGrpcMockTable(
    val document: MockServerDocument,
    val schema: CompiledGrpcSchema,
    val reflectionEnabled: Boolean,
    val methodsByFullName: Map<String, List<CompiledGrpcMethod>>,
) {
    val activeMethodCount: Int
        get() = methodsByFullName.values.sumOf { it.size }
}

object GrpcMockRouter {

    suspend fun compile(
        document: MockServerDocument,
        baseDir: String? = null,
    ): CompiledGrpcMockTable {
        val cfg = document.grpc ?: GrpcMockConfig()
        val schema = GrpcProtoSchemaLoader.load(cfg, baseDir = baseDir)
        val grouped = linkedMapOf<String, MutableList<CompiledGrpcMethod>>()
        cfg.methods.forEachIndexed { idx, m ->
            if (!m.enabled) return@forEachIndexed
            val fullName = "${m.service.trim().removePrefix("/")}/${m.method.trim()}"
            grouped.getOrPut(fullName) { mutableListOf() }.add(
                CompiledGrpcMethod(
                    method = m,
                    fullMethodName = fullName,
                    declarationOrder = idx,
                )
            )
        }
        return CompiledGrpcMockTable(
            document = document,
            schema = schema,
            reflectionEnabled = cfg.reflectionEnabled,
            methodsByFullName = grouped,
        )
    }

    fun match(
        table: CompiledGrpcMockTable,
        fullMethodName: String,
        decodedRequestBody: JsonElement?,
        incomingMetadata: Map<String, String>,
    ): CompiledGrpcMethod? {
        val normalized = fullMethodName.trim().removePrefix("/")
        val candidates = table.methodsByFullName[normalized] ?: return null

        var best: CompiledGrpcMethod? = null
        var bestScore = Int.MIN_VALUE

        for (candidate in candidates) {
            val matchRule = candidate.method.match
            var score = 0
            if (matchRule != null) {
                var allMatched = true
                for ((bodyPath, expected) in matchRule.body) {
                    val actual = lookupProtoJsonField(decodedRequestBody, bodyPath)
                    if (!GraphQlMockRouter.jsonValuesMatch(actual, expected)) {
                        allMatched = false
                        break
                    }
                    score += 10
                }
                if (!allMatched) continue

                for ((metaKey, expectedVal) in matchRule.metadata) {
                    val actualMeta = incomingMetadata.entries
                        .firstOrNull { it.key.equals(metaKey, ignoreCase = true) }?.value
                    if (actualMeta == null || actualMeta != expectedVal) {
                        allMatched = false
                        break
                    }
                    score += 5
                }
                if (!allMatched) continue
            }

            if (score > bestScore) {
                bestScore = score
                best = candidate
            }
        }
        return best
    }

    private fun lookupProtoJsonField(root: JsonElement?, dottedPath: String): JsonElement? {
        val segments = dottedPath.split('.').filter { it.isNotEmpty() }
        GraphQlMockRouter.navigateJsonElement(root, segments)?.let { return it }
        // Fallback: support snake_case <-> camelCase protobuf JSON field names transparently
        var current: JsonElement? = root ?: return null
        for (seg in segments) {
            current = when (current) {
                is JsonObject -> {
                    current[seg]
                        ?: current[snakeToCamel(seg)]
                        ?: current[camelToSnake(seg)]
                }
                else -> GraphQlMockRouter.navigateJsonElement(current, listOf(seg))
            } ?: return null
        }
        return current
    }

    private fun snakeToCamel(s: String): String {
        val parts = s.split('_')
        if (parts.size <= 1) return s
        return parts.first() + parts.drop(1).joinToString("") { p ->
            p.replaceFirstChar { it.uppercaseChar() }
        }
    }

    private fun camelToSnake(s: String): String =
        s.replace(Regex("([a-z0-9])([A-Z])"), "$1_$2").lowercase()
}

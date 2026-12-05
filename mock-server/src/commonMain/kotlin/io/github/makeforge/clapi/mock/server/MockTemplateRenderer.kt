package io.github.makeforge.clapi.mock.server

import io.github.makeforge.clapi.core.model.mockserver.MockHeader
import io.github.makeforge.clapi.core.model.mockserver.MockServerDocument
import io.github.makeforge.clapi.core.model.opencollection.DynamicVariable as UserDynamicVariable
import io.github.makeforge.clapi.core.network.VariableResolver
import io.github.makeforge.clapi.core.scripting.ClapiDynamicVariableEngine
import io.github.makeforge.clapi.core.scripting.DynamicVariableEngine
import io.github.makeforge.clapi.core.scripting.RequestContext
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

data class MockEnvironmentContext(
    val nonSecretVariables: Map<String, String> = emptyMap(),
    val blockedSecretNames: Set<String> = emptySet(),
    val dynamicVariables: List<UserDynamicVariable> = emptyList(),
)

fun interface MockEnvironmentProvider {
    suspend fun resolve(environmentName: String?): MockEnvironmentContext
}

/**
 * Renders `{{...}}` template expressions inside mock response bodies, headers, and status text
 * according to `contracts/template-expression-contract.md`.
 *
 * Precedence:
 * 1. Secret blocklist (`_secret.*`, `@secret{...}`, or `secret: true` names) -> NEVER resolved, emits warning
 * 2. Incoming request context (`req.*`)
 * 3. Mock server `variables`
 * 4. Bound Clapi environment non-secret variables
 * 5. User-defined scriptable dynamic variables (bounded timeout & concurrency semaphore)
 * 6. Built-in dynamic & Faker variables (`VariableResolver.resolveDynamicToken`)
 * 7. Optional `| default: ...` fallback or literal passthrough
 */
class MockTemplateRenderer(
    private val environmentProvider: MockEnvironmentProvider = MockEnvironmentProvider { MockEnvironmentContext() },
    private val dynamicEngine: DynamicVariableEngine = ClapiDynamicVariableEngine(),
    private val scriptTimeoutMs: Long = 1_000L,
    maxConcurrentScripts: Int = 4,
) : MockResponseRenderer {

    private val scriptSemaphore = Semaphore(maxConcurrentScripts.coerceAtLeast(1))
    private val lenientJson = Json { isLenient = true; ignoreUnknownKeys = true }

    companion object {
        private val TEMPLATE_REGEX = Regex("\\{\\{\\s*([^{}]+?)\\s*\\}\\}")
        private val EXTERNAL_SECRET_AT_REGEX = Regex("@secret\\{[^}]+\\}")
        private val DEFAULT_FILTER_REGEX = Regex("^(.+?)\\s*\\|\\s*default\\s*:\\s*(.+)$", RegexOption.IGNORE_CASE)
        private val BRACKET_ACCESS_REGEX = Regex("^([a-zA-Z0-9_.-]+)\\[\\s*['\"]([^'\"]+)['\"]\\s*\\]$")
    }

    override suspend fun render(
        document: MockServerDocument,
        routeMatch: HttpRouteMatch,
        incoming: MockIncomingRequest,
    ): RenderedMockResponse {
        val resp = routeMatch.compiled.route.response
        val envContext = runCatching {
            environmentProvider.resolve(document.server.environment)
        }.getOrElse { MockEnvironmentContext() }

        val mockVars = document.variables
            .filter { !it.disabled && it.name.isNotBlank() }
            .associate { it.name.trim() to it.value }

        val parsedJsonBody: JsonElement? = incoming.body.trim().takeIf { it.isNotEmpty() }?.let { raw ->
            runCatching { lenientJson.parseToJsonElement(raw) }.getOrNull()
        }

        val warnings = mutableListOf<String>()
        val renderedBody = renderString(
            template = resp.body,
            routeName = routeMatch.compiled.route.name ?: routeMatch.compiled.displayPattern,
            incoming = incoming,
            parsedJsonBody = parsedJsonBody,
            mockVars = mockVars,
            envContext = envContext,
            warnings = warnings,
        )
        val renderedHeaders = resp.headers
            .filter { !it.disabled }
            .map { header ->
                MockHeader(
                    name = header.name,
                    value = renderString(
                        template = header.value,
                        routeName = routeMatch.compiled.route.name ?: routeMatch.compiled.displayPattern,
                        incoming = incoming,
                        parsedJsonBody = parsedJsonBody,
                        mockVars = mockVars,
                        envContext = envContext,
                        warnings = warnings,
                    ),
                )
            }
        val renderedStatusText = resp.statusText?.let { st ->
            renderString(
                template = st,
                routeName = routeMatch.compiled.route.name ?: routeMatch.compiled.displayPattern,
                incoming = incoming,
                parsedJsonBody = parsedJsonBody,
                mockVars = mockVars,
                envContext = envContext,
                warnings = warnings,
            )
        }

        return RenderedMockResponse(
            status = resp.status,
            statusText = renderedStatusText,
            mimeType = resp.mimeType,
            headers = renderedHeaders,
            body = renderedBody,
            warnings = warnings.distinct(),
        )
    }

    /**
     * Resolves an arbitrary template string against [document] and [incoming] request context
     * (used by GraphQL and gRPC mock hosts alongside HTTP).
     */
    suspend fun renderTemplate(
        document: MockServerDocument,
        template: String,
        routeName: String,
        incoming: MockIncomingRequest,
        warnings: MutableList<String>,
    ): String {
        val envContext = runCatching {
            environmentProvider.resolve(document.server.environment)
        }.getOrElse { MockEnvironmentContext() }
        val mockVars = document.variables
            .filter { !it.disabled && it.name.isNotBlank() }
            .associate { it.name.trim() to it.value }
        val parsedJsonBody: JsonElement? = incoming.body.trim().takeIf { it.isNotEmpty() }?.let { raw ->
            runCatching { lenientJson.parseToJsonElement(raw) }.getOrNull()
        }
        val parsedGqlVars: JsonElement? = incoming.graphqlVariablesJson?.trim()?.takeIf { it.isNotEmpty() }?.let { raw ->
            runCatching { lenientJson.parseToJsonElement(raw) }.getOrNull()
        }
        return renderString(
            template = template,
            routeName = routeName,
            incoming = incoming,
            parsedJsonBody = parsedJsonBody,
            parsedGraphQlVariables = parsedGqlVars,
            mockVars = mockVars,
            envContext = envContext,
            warnings = warnings,
        )
    }

    internal suspend fun renderString(
        template: String,
        routeName: String,
        incoming: MockIncomingRequest,
        parsedJsonBody: JsonElement?,
        mockVars: Map<String, String>,
        envContext: MockEnvironmentContext,
        warnings: MutableList<String>,
        parsedGraphQlVariables: JsonElement? = null,
    ): String {
        if (template.isEmpty()) return template

        // Block raw @secret{...} syntax outside {{...}}
        var sanitizedTemplate = EXTERNAL_SECRET_AT_REGEX.replace(template) { m ->
            warnings.add("Blocked secret reference '${m.value}' in mock response")
            ""
        }
        if (!sanitizedTemplate.contains("{{")) return sanitizedTemplate

        val activeUserDynMap = envContext.dynamicVariables
            .filter { it.disabled != true && it.name.isNotBlank() }
            .associateBy { it.name.trim() }

        val sb = StringBuilder(sanitizedTemplate.length)
        var lastIndex = 0
        for (match in TEMPLATE_REGEX.findAll(sanitizedTemplate)) {
            sb.append(sanitizedTemplate, lastIndex, match.range.first)
            val inner = match.groupValues[1].trim()
            val replacement = evaluateToken(
                rawMatch = match.value,
                inner = inner,
                routeName = routeName,
                incoming = incoming,
                parsedJsonBody = parsedJsonBody,
                parsedGraphQlVariables = parsedGraphQlVariables,
                mockVars = mockVars,
                envContext = envContext,
                activeUserDynMap = activeUserDynMap,
                warnings = warnings,
            )
            sb.append(replacement)
            lastIndex = match.range.last + 1
        }
        sb.append(sanitizedTemplate, lastIndex, sanitizedTemplate.length)
        return sb.toString()
    }

    private suspend fun evaluateToken(
        rawMatch: String,
        inner: String,
        routeName: String,
        incoming: MockIncomingRequest,
        parsedJsonBody: JsonElement?,
        parsedGraphQlVariables: JsonElement?,
        mockVars: Map<String, String>,
        envContext: MockEnvironmentContext,
        activeUserDynMap: Map<String, UserDynamicVariable>,
        warnings: MutableList<String>,
    ): String {
        val filterMatch = DEFAULT_FILTER_REGEX.find(inner)
        val expr = filterMatch?.groupValues?.get(1)?.trim() ?: inner
        val fallback: String? = filterMatch?.groupValues?.get(2)?.trim()?.let(::unquoteDefaultLiteral)

        // 1. Secret Blocklist (Highest Security Priority)
        if (isBlockedSecretReference(expr, envContext.blockedSecretNames)) {
            warnings.add("Blocked secret variable reference '$expr' in mock response")
            return fallback ?: ""
        }

        // 2. Incoming Request Context (req.*)
        if (expr == "req" || expr.startsWith("req.")) {
            val resolved = resolveRequestExpression(expr, incoming, parsedJsonBody, parsedGraphQlVariables)
            return if (!resolved.isNullOrEmpty()) resolved else (fallback ?: "")
        }

        // 3. Mock server variables
        mockVars[expr]?.let { v ->
            return if (v.isNotEmpty() || fallback == null) v else fallback
        }

        // 4. Bound Clapi environment non-secret variables
        envContext.nonSecretVariables[expr]?.let { v ->
            return if (v.isNotEmpty() || fallback == null) v else fallback
        }

        // 5. User-defined scriptable dynamic variables (with timeout & concurrency guard)
        if (activeUserDynMap.isNotEmpty()) {
            val parsedToken = VariableResolver.parseVariableToken(expr)
            val userDyn = activeUserDynMap[parsedToken.name]
            if (userDyn != null) {
                if (parsedToken.hasMalformedSyntax) {
                    warnings.add("Malformed dynamic variable invocation '$expr'")
                    return fallback ?: ""
                }
                val reqCtx = RequestContext(
                    url = incoming.fullUrl,
                    method = incoming.method,
                    name = routeName,
                    headers = incoming.headers,
                )
                val scriptCtx = VariableResolver.buildScriptContext(userDyn, parsedToken.args, reqCtx)
                val execResult = scriptSemaphore.withPermit {
                    dynamicEngine.executeDynamicVariable(userDyn.script, scriptCtx, scriptTimeoutMs)
                }
                if (!execResult.success) {
                    warnings.add("Dynamic variable '${userDyn.name}' failed: ${execResult.errorMessage ?: "error"}")
                    return fallback ?: ""
                }
                val ret = execResult.returnValue.orEmpty()
                return if (ret.isNotEmpty() || fallback == null) ret else fallback
            }
        }

        // 6. Built-in dynamic & Faker variables
        VariableResolver.resolveDynamicToken(expr)?.let { resolved ->
            return if (resolved.isNotEmpty() || fallback == null) resolved else fallback
        }

        // 7. Fallback or literal passthrough
        return fallback ?: rawMatch
    }

    private fun isBlockedSecretReference(expr: String, blockedNames: Set<String>): Boolean {
        val trimmed = expr.trim()
        if (trimmed.startsWith("_secret.", ignoreCase = true)) return true
        if (trimmed.startsWith("@secret{", ignoreCase = true)) return true
        if (trimmed in blockedNames) return true
        return false
    }

    private fun resolveRequestExpression(
        expr: String,
        incoming: MockIncomingRequest,
        parsedJsonBody: JsonElement?,
        parsedGraphQlVariables: JsonElement? = null,
    ): String? {
        if (expr == "req.method") return incoming.grpcMethod ?: incoming.method
        if (expr == "req.path") return incoming.path
        if (expr == "req.body") return incoming.body
        if (expr == "req.operationName") return incoming.graphqlOperationName
        if (expr == "req.operationType") return incoming.graphqlOperationType
        if (expr == "req.query") return incoming.graphqlQuery
        if (expr == "req.service") return incoming.grpcService

        val bracket = BRACKET_ACCESS_REGEX.find(expr)
        if (bracket != null) {
            val base = bracket.groupValues[1]
            val key = bracket.groupValues[2]
            return when (base) {
                "req.params" -> incoming.pathParams[key]
                "req.query", "req.queryParams" -> incoming.queryParams[key]
                "req.headers" -> lookupHeaderCaseInsensitive(incoming.headers, key)
                "req.metadata" -> lookupHeaderCaseInsensitive(incoming.grpcMetadata.ifEmpty { incoming.headers }, key)
                "req.variables" -> navigateJson(parsedGraphQlVariables, listOf(key))
                "req.body" -> navigateJson(parsedJsonBody, listOf(key))
                else -> null
            }
        }

        return when {
            expr.startsWith("req.params.") -> {
                val key = expr.removePrefix("req.params.")
                incoming.pathParams[key]
            }
            expr.startsWith("req.query.") -> {
                val key = expr.removePrefix("req.query.")
                incoming.queryParams[key]
            }
            expr.startsWith("req.queryParams.") -> {
                val key = expr.removePrefix("req.queryParams.")
                incoming.queryParams[key]
            }
            expr.startsWith("req.headers.") -> {
                val key = expr.removePrefix("req.headers.")
                lookupHeaderCaseInsensitive(incoming.headers, key)
            }
            expr.startsWith("req.metadata.") -> {
                val key = expr.removePrefix("req.metadata.")
                lookupHeaderCaseInsensitive(incoming.grpcMetadata.ifEmpty { incoming.headers }, key)
            }
            expr.startsWith("req.variables.") -> {
                val path = expr.removePrefix("req.variables.").split('.').filter { it.isNotEmpty() }
                navigateJson(parsedGraphQlVariables, path)
            }
            expr.startsWith("req.body.") -> {
                val path = expr.removePrefix("req.body.").split('.').filter { it.isNotEmpty() }
                navigateJson(parsedJsonBody, path)
            }
            else -> null
        }
    }

    private fun lookupHeaderCaseInsensitive(headers: Map<String, String>, key: String): String? =
        headers[key] ?: headers.entries.firstOrNull { it.key.equals(key, ignoreCase = true) }?.value

    private fun navigateJson(root: JsonElement?, segments: List<String>): String? {
        var current: JsonElement? = root ?: return null
        for (segment in segments) {
            current = when (current) {
                is JsonObject -> current[segment]
                is JsonArray -> segment.toIntOrNull()?.let { idx -> current.getOrNull(idx) }
                else -> null
            } ?: return null
        }
        return when (val finalEl = current) {
            null, JsonNull -> null
            is JsonPrimitive -> finalEl.contentOrNull
            else -> finalEl.toString()
        }
    }

    private fun unquoteDefaultLiteral(raw: String): String {
        if ((raw.startsWith("'") && raw.endsWith("'") && raw.length >= 2) ||
            (raw.startsWith("\"") && raw.endsWith("\"") && raw.length >= 2)
        ) {
            return raw.substring(1, raw.length - 1)
        }
        return raw
    }
}

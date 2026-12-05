package io.github.makeforge.clapi.mock.server.graphql

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

data class SdlTypeRef(
    val kind: String, // NON_NULL, LIST, or named kind resolved later
    val name: String? = null,
    val ofType: SdlTypeRef? = null,
)

data class SdlInputValue(
    val name: String,
    val type: SdlTypeRef,
    val defaultValue: String? = null,
    val description: String? = null,
)

data class SdlField(
    val name: String,
    val args: List<SdlInputValue> = emptyList(),
    val type: SdlTypeRef,
    val description: String? = null,
)

data class SdlTypeDef(
    val kind: String, // OBJECT, INPUT_OBJECT, ENUM, INTERFACE, UNION, SCALAR
    val name: String,
    val description: String? = null,
    val fields: List<SdlField> = emptyList(),
    val inputFields: List<SdlInputValue> = emptyList(),
    val enumValues: List<String> = emptyList(),
    val interfaces: List<String> = emptyList(),
    val possibleTypes: List<String> = emptyList(),
)

data class GraphQlSdlSchema(
    val queryTypeName: String? = "Query",
    val mutationTypeName: String? = null,
    val subscriptionTypeName: String? = null,
    val types: Map<String, SdlTypeDef> = emptyMap(),
)

/**
 * Pure-Kotlin GraphQL SDL parser and introspection response builder.
 * Supports `schema`, `type`, `input`, `interface`, `union`, `enum`, and `scalar` definitions
 * and builds standard `__schema` and `__type(name: "...")` JSON payloads.
 */
object GraphQlSdlIntrospector {

    private val BUILTIN_SCALARS = listOf("String", "Int", "Float", "Boolean", "ID").associateWith { name ->
        SdlTypeDef(kind = "SCALAR", name = name, description = "Built-in GraphQL scalar $name")
    }

    fun parseSdl(sdl: String): GraphQlSdlSchema {
        val tokens = tokenizeSdl(sdl)
        var pos = 0
        fun peek(offset: Int = 0): String? = tokens.getOrNull(pos + offset)
        fun next(): String = tokens[pos++]

        var queryType: String? = null
        var mutationType: String? = null
        var subscriptionType: String? = null
        val types = linkedMapOf<String, SdlTypeDef>()
        types.putAll(BUILTIN_SCALARS)

        fun skipDirectives() {
            while (peek() == "@") {
                next()
                if (peek() != null) next()
                if (peek() == "(") {
                    var depth = 0
                    while (peek() != null) {
                        val t = next()
                        if (t == "(") depth++
                        else if (t == ")") {
                            depth--
                            if (depth == 0) break
                        }
                    }
                }
            }
        }

        fun parseTypeRef(): SdlTypeRef {
            val base = if (peek() == "[") {
                next()
                val inner = parseTypeRef()
                if (peek() == "]") next()
                SdlTypeRef(kind = "LIST", ofType = inner)
            } else {
                val typeName = next()
                SdlTypeRef(kind = "NAMED", name = typeName)
            }
            return if (peek() == "!") {
                next()
                SdlTypeRef(kind = "NON_NULL", ofType = base)
            } else {
                base
            }
        }

        fun parseInputValueList(closeToken: String): List<SdlInputValue> {
            val args = mutableListOf<SdlInputValue>()
            while (peek() != null && peek() != closeToken) {
                var desc: String? = null
                if (peek()?.startsWith("\"") == true) {
                    desc = unquote(next())
                }
                if (peek() == closeToken) break
                val argName = next()
                if (peek() == ":") next()
                val argType = parseTypeRef()
                var defaultVal: String? = null
                if (peek() == "=") {
                    next()
                    defaultVal = peek()?.let { next() }
                }
                skipDirectives()
                args.add(SdlInputValue(name = argName, type = argType, defaultValue = defaultVal, description = desc))
            }
            if (peek() == closeToken) next()
            return args
        }

        while (pos < tokens.size) {
            var description: String? = null
            if (peek()?.startsWith("\"") == true) {
                description = unquote(next())
            }
            val keyword = peek() ?: break
            when (keyword) {
                "extend" -> {
                    next() // treat extended types seamlessly
                }
                "schema" -> {
                    next()
                    skipDirectives()
                    if (peek() == "{") {
                        next()
                        while (peek() != null && peek() != "}") {
                            val op = next()
                            if (peek() == ":") next()
                            val tName = next()
                            when (op) {
                                "query" -> queryType = tName
                                "mutation" -> mutationType = tName
                                "subscription" -> subscriptionType = tName
                            }
                        }
                        if (peek() == "}") next()
                    }
                }
                "scalar" -> {
                    next()
                    val name = next()
                    skipDirectives()
                    types[name] = SdlTypeDef(kind = "SCALAR", name = name, description = description)
                }
                "enum" -> {
                    next()
                    val name = next()
                    skipDirectives()
                    val values = mutableListOf<String>()
                    if (peek() == "{") {
                        next()
                        while (peek() != null && peek() != "}") {
                            if (peek()?.startsWith("\"") == true) next()
                            if (peek() == "}") break
                            values.add(next())
                            skipDirectives()
                        }
                        if (peek() == "}") next()
                    }
                    types[name] = SdlTypeDef(kind = "ENUM", name = name, description = description, enumValues = values)
                }
                "union" -> {
                    next()
                    val name = next()
                    skipDirectives()
                    val members = mutableListOf<String>()
                    if (peek() == "=") {
                        next()
                        if (peek() == "|") next()
                        while (peek() != null) {
                            members.add(next())
                            if (peek() == "|") next() else break
                        }
                    }
                    types[name] = SdlTypeDef(kind = "UNION", name = name, description = description, possibleTypes = members)
                }
                "input" -> {
                    next()
                    val name = next()
                    skipDirectives()
                    val fields = if (peek() == "{") {
                        next()
                        parseInputValueList("}")
                    } else emptyList()
                    types[name] = SdlTypeDef(kind = "INPUT_OBJECT", name = name, description = description, inputFields = fields)
                }
                "type", "interface" -> {
                    val kind = if (keyword == "type") "OBJECT" else "INTERFACE"
                    next()
                    val name = next()
                    val ifaces = mutableListOf<String>()
                    if (peek() == "implements") {
                        next()
                        if (peek() == "&") next()
                        while (peek() != null && peek() != "{" && peek() != "@") {
                            ifaces.add(next())
                            if (peek() == "&") next() else break
                        }
                    }
                    skipDirectives()
                    val fields = mutableListOf<SdlField>()
                    if (peek() == "{") {
                        next()
                        while (peek() != null && peek() != "}") {
                            var fDesc: String? = null
                            if (peek()?.startsWith("\"") == true) fDesc = unquote(next())
                            if (peek() == "}") break
                            val fName = next()
                            val fArgs = if (peek() == "(") {
                                next()
                                parseInputValueList(")")
                            } else emptyList()
                            if (peek() == ":") next()
                            val fType = parseTypeRef()
                            skipDirectives()
                            fields.add(SdlField(name = fName, args = fArgs, type = fType, description = fDesc))
                        }
                        if (peek() == "}") next()
                    }
                    types[name] = SdlTypeDef(
                        kind = kind,
                        name = name,
                        description = description,
                        fields = fields,
                        interfaces = ifaces,
                    )
                }
                else -> next()
            }
        }

        val resolvedQuery = queryType ?: if ("Query" in types) "Query" else null
        val resolvedMutation = mutationType ?: if ("Mutation" in types) "Mutation" else null
        val resolvedSubscription = subscriptionType ?: if ("Subscription" in types) "Subscription" else null

        return GraphQlSdlSchema(
            queryTypeName = resolvedQuery,
            mutationTypeName = resolvedMutation,
            subscriptionTypeName = resolvedSubscription,
            types = types,
        )
    }

    fun buildIntrospectionResponse(
        schema: GraphQlSdlSchema,
        rootFields: List<String>,
        requestedTypeName: String?,
    ): JsonObject = buildJsonObject {
        put("data", buildJsonObject {
            if ("__schema" in rootFields) {
                put("__schema", buildSchemaJson(schema))
            }
            if ("__type" in rootFields) {
                val typeDef = requestedTypeName?.let { schema.types[it] }
                put("__type", typeDef?.let { buildFullTypeJson(it, schema) } ?: JsonNull)
            }
        })
    }

    private fun buildSchemaJson(schema: GraphQlSdlSchema): JsonObject = buildJsonObject {
        put("queryType", schema.queryTypeName?.let { buildJsonObject { put("name", it) } } ?: JsonNull)
        put("mutationType", schema.mutationTypeName?.let { buildJsonObject { put("name", it) } } ?: JsonNull)
        put("subscriptionType", schema.subscriptionTypeName?.let { buildJsonObject { put("name", it) } } ?: JsonNull)
        put("types", buildJsonArray {
            schema.types.values.forEach { add(buildFullTypeJson(it, schema)) }
        })
        put("directives", JsonArray(emptyList()))
    }

    private fun buildFullTypeJson(type: SdlTypeDef, schema: GraphQlSdlSchema): JsonObject = buildJsonObject {
        put("kind", type.kind)
        put("name", type.name)
        put("description", type.description?.let { JsonPrimitive(it) } ?: JsonNull)
        if (type.kind == "OBJECT" || type.kind == "INTERFACE") {
            put("fields", buildJsonArray {
                type.fields.forEach { field ->
                    add(buildJsonObject {
                        put("name", field.name)
                        put("description", field.description?.let { JsonPrimitive(it) } ?: JsonNull)
                        put("args", buildJsonArray {
                            field.args.forEach { add(buildInputValueJson(it, schema)) }
                        })
                        put("type", buildTypeRefJson(field.type, schema))
                        put("isDeprecated", false)
                        put("deprecationReason", JsonNull)
                    })
                }
            })
        } else {
            put("fields", JsonNull)
        }
        if (type.kind == "INPUT_OBJECT") {
            put("inputFields", buildJsonArray {
                type.inputFields.forEach { add(buildInputValueJson(it, schema)) }
            })
        } else {
            put("inputFields", JsonNull)
        }
        if (type.kind == "OBJECT") {
            put("interfaces", buildJsonArray {
                type.interfaces.forEach { iface ->
                    add(buildJsonObject {
                        put("kind", "INTERFACE")
                        put("name", iface)
                        put("ofType", JsonNull)
                    })
                }
            })
        } else {
            put("interfaces", JsonNull)
        }
        if (type.kind == "ENUM") {
            put("enumValues", buildJsonArray {
                type.enumValues.forEach { v ->
                    add(buildJsonObject {
                        put("name", v)
                        put("description", JsonNull)
                        put("isDeprecated", false)
                        put("deprecationReason", JsonNull)
                    })
                }
            })
        } else {
            put("enumValues", JsonNull)
        }
        if (type.kind == "UNION" || type.kind == "INTERFACE") {
            val possible = if (type.kind == "UNION") {
                type.possibleTypes
            } else {
                schema.types.values.filter { it.kind == "OBJECT" && type.name in it.interfaces }.map { it.name }
            }
            put("possibleTypes", buildJsonArray {
                possible.forEach { p ->
                    add(buildJsonObject {
                        put("kind", schema.types[p]?.kind ?: "OBJECT")
                        put("name", p)
                        put("ofType", JsonNull)
                    })
                }
            })
        } else {
            put("possibleTypes", JsonNull)
        }
    }

    private fun buildInputValueJson(iv: SdlInputValue, schema: GraphQlSdlSchema): JsonObject = buildJsonObject {
        put("name", iv.name)
        put("description", iv.description?.let { JsonPrimitive(it) } ?: JsonNull)
        put("type", buildTypeRefJson(iv.type, schema))
        put("defaultValue", iv.defaultValue?.let { JsonPrimitive(it) } ?: JsonNull)
    }

    private fun buildTypeRefJson(ref: SdlTypeRef, schema: GraphQlSdlSchema): JsonElement = buildJsonObject {
        if (ref.kind == "NAMED") {
            val resolvedKind = schema.types[ref.name]?.kind ?: "OBJECT"
            put("kind", resolvedKind)
            put("name", ref.name ?: "")
            put("ofType", JsonNull)
        } else {
            put("kind", ref.kind)
            put("name", JsonNull)
            put("ofType", ref.ofType?.let { buildTypeRefJson(it, schema) } ?: JsonNull)
        }
    }

    private fun tokenizeSdl(src: String): List<String> {
        val out = mutableListOf<String>()
        var i = 0
        val n = src.length
        while (i < n) {
            val c = src[i]
            when {
                c.isWhitespace() || c == ',' -> i++
                c == '#' -> while (i < n && src[i] != '\n') i++
                c == '"' && i + 2 < n && src[i + 1] == '"' && src[i + 2] == '"' -> {
                    val start = i
                    i += 3
                    while (i + 2 < n && !(src[i] == '"' && src[i + 1] == '"' && src[i + 2] == '"')) i++
                    i = (i + 3).coerceAtMost(n)
                    out.add(src.substring(start, i))
                }
                c == '"' -> {
                    val start = i
                    i++
                    while (i < n) {
                        if (src[i] == '\\') i += 2
                        else if (src[i] == '"') { i++; break }
                        else i++
                    }
                    out.add(src.substring(start, i))
                }
                c.isLetter() || c == '_' || c.isDigit() || c == '-' -> {
                    val start = i
                    while (i < n && (src[i].isLetterOrDigit() || src[i] == '_' || src[i] == '.')) i++
                    out.add(src.substring(start, i))
                }
                else -> {
                    out.add(c.toString())
                    i++
                }
            }
        }
        return out
    }

    private fun unquote(token: String): String = when {
        token.startsWith("\"\"\"") && token.endsWith("\"\"\"") && token.length >= 6 ->
            token.substring(3, token.length - 3).trim()
        token.startsWith("\"") && token.endsWith("\"") && token.length >= 2 ->
            token.substring(1, token.length - 1)
        else -> token
    }
}

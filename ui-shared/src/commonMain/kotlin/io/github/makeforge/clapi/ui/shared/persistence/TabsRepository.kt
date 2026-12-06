// Modified by MakeForge (2026)
package io.github.makeforge.clapi.ui.shared.persistence

import io.github.makeforge.clapi.core.model.AuthType
import io.github.makeforge.clapi.core.model.BodyType
import io.github.makeforge.clapi.core.model.FormEntryType
import io.github.makeforge.clapi.core.model.HttpMethodType
import io.github.makeforge.clapi.core.model.McpConnectionConfig
import io.github.makeforge.clapi.core.model.RequestKind
import io.github.makeforge.clapi.core.model.opencollection.AmqpAckMode
import io.github.makeforge.clapi.core.model.opencollection.AmqpMessageProperties
import io.github.makeforge.clapi.core.model.opencollection.GraphQLBody
import io.github.makeforge.clapi.core.model.opencollection.GraphQLBodyVariant
import io.github.makeforge.clapi.core.model.opencollection.OAuth2CredentialsPlacement
import io.github.makeforge.clapi.core.model.opencollection.OAuth2Flow
import io.github.makeforge.clapi.core.model.opencollection.RabbitMqConnectionConfig
import io.github.makeforge.clapi.core.model.opencollection.RabbitMqExchangeConfig
import io.github.makeforge.clapi.core.model.opencollection.RabbitMqExchangeType
import io.github.makeforge.clapi.core.model.opencollection.RabbitMqOperationMode
import io.github.makeforge.clapi.core.model.opencollection.RabbitMqQueueConfig
import io.github.makeforge.clapi.core.model.opencollection.RabbitMqReplyStrategy
import io.github.makeforge.clapi.core.model.opencollection.RabbitMqRequestSettings
import io.github.makeforge.clapi.core.model.storage.StorageType
import io.github.makeforge.clapi.ui.shared.platform.PlatformStorage
import io.github.makeforge.clapi.ui.shared.state.AppState
import io.github.makeforge.clapi.ui.shared.state.CollectionNode
import io.github.makeforge.clapi.ui.shared.state.HeaderKind
import io.github.makeforge.clapi.ui.shared.state.MessagePayloadFormat
import io.github.makeforge.clapi.ui.shared.state.MutableFormDataRow
import io.github.makeforge.clapi.ui.shared.state.MutableKeyValue
import io.github.makeforge.clapi.ui.shared.state.RequestTabState
import io.github.makeforge.clapi.ui.shared.state.normalizeApiKeyPlacement
import io.github.makeforge.clapi.ui.shared.state.tab.AuthState
import io.github.makeforge.clapi.ui.shared.state.tab.CollectionTabPayload
import io.github.makeforge.clapi.ui.shared.state.tab.FolderTabPayload
import io.github.makeforge.clapi.ui.shared.state.tab.GraphQlTabPayload
import io.github.makeforge.clapi.ui.shared.state.tab.GrpcTabPayload
import io.github.makeforge.clapi.ui.shared.state.tab.HasAuth
import io.github.makeforge.clapi.ui.shared.state.tab.HasHeaders
import io.github.makeforge.clapi.ui.shared.state.tab.HasParams
import io.github.makeforge.clapi.ui.shared.state.tab.HasScripts
import io.github.makeforge.clapi.ui.shared.state.tab.HasUrl
import io.github.makeforge.clapi.ui.shared.state.tab.HasVariables
import io.github.makeforge.clapi.ui.shared.state.tab.HistorySnapshotTabPayload
import io.github.makeforge.clapi.ui.shared.state.tab.HttpTabPayload
import io.github.makeforge.clapi.ui.shared.state.tab.McpTabPayload
import io.github.makeforge.clapi.ui.shared.state.tab.MessageVariantEntry
import io.github.makeforge.clapi.ui.shared.state.tab.MessageVariantsState
import io.github.makeforge.clapi.ui.shared.state.tab.MockServerTabPayload
import io.github.makeforge.clapi.ui.shared.state.tab.RabbitMqTabPayload
import io.github.makeforge.clapi.ui.shared.state.tab.WebSocketTabPayload
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

/**
 * Saves and restores open workspace tabs using [PlatformStorage].
 * Switches exhaustively on [RequestTabState.payload] while remaining 100% backward-compatible
 * with legacy format-1 and format-2 JSON snapshots.
 */
object TabsRepository {

    private const val STORAGE_KEY = "clapi.tabs"
    internal const val CURRENT_SNAPSHOT_FORMAT = 3

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    // ── Save ───────────────────────────────────────────────────────────────

    fun buildSnapshot(state: AppState): JsonObject {
        val persistableTabs = state.openTabs.filterNot { it.payload is HistorySnapshotTabPayload }
        val activeTab = state.openTabs.getOrNull(state.activeTabIndex)
        val persistableActiveIndex = activeTab?.let { current ->
            persistableTabs.indexOfFirst { it.id == current.id }.takeIf { it >= 0 }
        } ?: 0
        val arr = buildJsonArray {
            persistableTabs.forEach { tab ->
                add(serializeTab(tab))
            }
        }
        return buildJsonObject {
            put("activeIndex", persistableActiveIndex)
            put("tabs", arr)
        }
    }

    private fun serializeTab(tab: RequestTabState): JsonObject = buildJsonObject {
        put("id", tab.id)
        put("requestRef", tab.requestRef ?: "")
        put("name", tab.name)
        put("collectionName", tab.collectionName ?: "")
        put("collectionId", tab.collectionId ?: "")
        put("folderPath", buildJsonArray { tab.folderPath.forEach { add(JsonPrimitive(it)) } })
        put("kind", tab.payload.requestKind.name)
        tab.lastSavedTimestamp?.let { put("lastSavedTimestamp", it) }
        put("savedSnapshot", tab.savedSnapshotForPersistence())
        put("snapshotFormat", CURRENT_SNAPSHOT_FORMAT)
        put("isDirty", tab.isDirty)

        when (val p = tab.payload) {
            is HttpTabPayload -> {
                put("method", p.method.name)
                put("url", p.url)
                put("bodyType", p.body.bodyType.name)
                put("lastRawSubtype", p.body.lastRawSubtype.name)
                put("bodyContent", p.body.bodyContent)
                put("bodyContents", buildJsonObject {
                    p.body.bodyContents.forEach { (k, v) -> if (v.isNotBlank()) put(k.name, v) }
                })
                put("formRows", formRowListJson(p.body.formRows))
                put("urlencodedRows", formRowListJson(p.body.urlencodedRows))
                put("retryEnabled", p.retry.enabled)
                put("retryCount", p.retry.count)
                put("retryDelayMs", p.retry.delayMs)
                put("params", kvListJson(p.params))
                put("headers", kvListJson(p.headers))
                putAuth(p.auth)
                putScripts(p)
            }
            is GrpcTabPayload -> {
                put("url", p.url)
                put("bodyType", BodyType.JSON.name)
                put("bodyContent", p.messageBody)
                put("grpcMetadata", kvListJson(p.metadata))
                put("protoFilePath", p.protoFilePath ?: "")
                put("protoFolderPath", p.protoFolderPath ?: "")
                put("protoSyncToGit", p.protoSyncToGit)
                put("grpcMethod", p.grpcMethod ?: "")
                put("grpcMethodType", p.grpcMethodType)
                putAuth(p.auth)
                putScripts(p)
            }
            is GraphQlTabPayload -> {
                put("url", p.url)
                put("headers", kvListJson(p.headers))
                put("params", kvListJson(p.params))
                put("graphQlMethod", p.httpMethod)
                put("graphQlQuery", p.query)
                put("graphQlVariables", p.variables)
                put("graphQlDocs", p.docs)
                put("graphQlTimeout", p.timeout ?: "inherit")
                put("graphQlEncodeUrl", p.encodeUrl ?: "inherit")
                put("graphQlFollowRedirects", p.followRedirects ?: "inherit")
                put("graphQlForwardAuthHeader", p.forwardAuthHeader ?: "inherit")
                put("graphQlMaxRedirects", p.maxRedirects ?: "inherit")
                put("graphQlVariants", buildJsonArray {
                    p.variants.forEach { v ->
                        add(buildJsonObject {
                            put("title", v.title)
                            put("selected", v.selected == true)
                            put("query", v.body.query)
                            put("variables", v.body.variables ?: "")
                        })
                    }
                })
                putAuth(p.auth)
                putScripts(p)
                put("retryEnabled", p.retry.enabled)
                put("retryCount", p.retry.count)
                put("retryDelayMs", p.retry.delayMs)
            }
            is WebSocketTabPayload -> {
                put("url", p.url)
                put("headers", kvListJson(p.headers))
                put("variables", kvListJson(p.variables))
                put("webSocketTimeout", p.timeout ?: "inherit")
                put("webSocketKeepAliveInterval", p.keepAliveInterval ?: "inherit")
                put("webSocketDocs", p.docs)
                put("webSocketMessageFormat", p.messageVariants.messageFormat.value)
                put("webSocketOutgoingPayload", p.messageVariants.outgoingPayload)
                put("webSocketVariants", messageVariantsJson(p.messageVariants))
                putAuth(p.auth)
                putScripts(p)
            }
            is RabbitMqTabPayload -> {
                put("url", p.url)
                put("headers", kvListJson(p.headers))
                putAuth(p.auth)
                putScripts(p)
                put("rabbitMq", buildJsonObject {
                    put("mode", p.mode.value)
                    put("connection", buildJsonObject {
                        put("host", p.connection.host)
                        p.connection.port?.let { put("port", it) }
                        put("vhost", p.connection.vhost)
                        put("useTls", p.connection.useTls)
                    })
                    put("exchange", buildJsonObject {
                        put("name", p.exchange.name)
                        put("type", p.exchange.type.value)
                        put("durable", p.exchange.durable)
                        put("autoDelete", p.exchange.autoDelete)
                    })
                    put("queue", buildJsonObject {
                        put("name", p.queue.name)
                        put("durable", p.queue.durable)
                        put("exclusive", p.queue.exclusive)
                        put("autoDelete", p.queue.autoDelete)
                    })
                    put("routingKey", p.routingKey)
                    put("replyQueue", p.replyQueue)
                    put("properties", buildJsonObject {
                        p.properties.contentType?.let { put("contentType", it) }
                        p.properties.contentEncoding?.let { put("contentEncoding", it) }
                        p.properties.deliveryMode?.let { put("deliveryMode", it) }
                        p.properties.priority?.let { put("priority", it) }
                        p.properties.correlationId?.let { put("correlationId", it) }
                        p.properties.replyTo?.let { put("replyTo", it) }
                        p.properties.expiration?.let { put("expiration", it) }
                        p.properties.messageId?.let { put("messageId", it) }
                        p.properties.type?.let { put("type", it) }
                        p.properties.appId?.let { put("appId", it) }
                    })
                    put("settings", buildJsonObject {
                        put("connectionTimeoutMs", p.settings.connectionTimeoutMs)
                        put("heartbeatSeconds", p.settings.heartbeatSeconds)
                        put("publisherConfirms", p.settings.publisherConfirms)
                        put("mandatory", p.settings.mandatory)
                        put("declareTopology", p.settings.declareTopology)
                        put("ackMode", p.settings.ackMode.value)
                        put("prefetchCount", p.settings.prefetchCount)
                        put("rpcTimeoutMs", p.settings.rpcTimeoutMs)
                        put("replyStrategy", p.settings.replyStrategy.value)
                        put("useTlsClientCert", p.settings.useTlsClientCert)
                    })
                    put("docs", p.docs)
                    put("messageFormat", p.messageVariants.messageFormat.value)
                    put("outgoingPayload", p.messageVariants.outgoingPayload)
                    put("variants", messageVariantsJson(p.messageVariants))
                })
            }
            is McpTabPayload -> {
                put("url", p.url)
                put("params", kvListJson(p.params))
                putAuth(p.auth)
                put("mcp", json.parseToJsonElement(
                    json.encodeToString(McpConnectionConfig.serializer(), p.mcpConfig),
                ))
            }
            is FolderTabPayload -> {
                put("variables", kvListJson(p.variables))
                put("headers", kvListJson(p.headers))
                putAuth(p.auth)
                putScripts(p)
            }
            is CollectionTabPayload -> {
                put("collectionSummary", p.summary ?: "")
                put("collectionVersion", p.version ?: "")
                put("storageType", p.storageType.name)
                put("gitRemoteUrl", p.gitRemoteUrl)
                put("gitBranch", p.gitBranch)
                put("variables", kvListJson(p.variables))
                put("headers", kvListJson(p.headers))
                putAuth(p.auth)
                putScripts(p)
            }
            is MockServerTabPayload -> {
                put("mockServerId", p.mockServerId)
            }
            is HistorySnapshotTabPayload -> {
                // Filtered out before serialization.
            }
        }
    }

    private fun JsonObjectBuilder.putAuth(auth: AuthState) {
        put("authType", auth.authType.name)
        put("authUsername", auth.username)
        put("authPassword", auth.password)
        put("authToken", auth.token)
        put("authApiKey", auth.apiKey)
        put("authApiValue", auth.apiValue)
        put("authApiPlacement", normalizeApiKeyPlacement(auth.apiPlacement))
        put("authOAuth2", buildJsonObject {
            put("flow", auth.oauth2Flow.name)
            put("accessTokenUrl", auth.oauth2AccessTokenUrl)
            put("refreshTokenUrl", auth.oauth2RefreshTokenUrl)
            put("authorizationUrl", auth.oauth2AuthorizationUrl)
            put("redirectUri", auth.oauth2RedirectUri)
            put("scope", auth.oauth2Scope)
            put("clientId", auth.oauth2ClientId)
            put("clientSecret", auth.oauth2ClientSecret)
            put("credentialsPlacement", auth.oauth2CredentialsPlacement.name)
            put("username", auth.oauth2Username)
            put("password", auth.oauth2Password)
        })
    }

    private fun JsonObjectBuilder.putScripts(scriptsOwner: HasScripts) {
        put("preRequestScript", scriptsOwner.scripts.preRequestScript)
        put("testScript", scriptsOwner.scripts.testScript)
    }

    private fun messageVariantsJson(mv: MessageVariantsState): JsonArray = buildJsonArray {
        mv.variants.forEach { v ->
            add(buildJsonObject {
                put("title", v.title)
                put("selected", v.selected)
                put("type", v.format.value)
                put("data", v.data)
            })
        }
    }

    fun saveSnapshot(snapshot: JsonObject): Boolean =
        runCatching {
            PlatformStorage.putString(STORAGE_KEY, snapshot.toString())
            true
        }.getOrElse { false }

    fun save(state: AppState): Boolean =
        runCatching {
            val root = buildSnapshot(state)
            saveSnapshot(root)
        }.getOrElse { false }

    // ── Load ───────────────────────────────────────────────────────────────

    /** Loads saved tabs into [state]. Call once on startup before the first recomposition. */
    fun load(state: AppState) {
        val stored = PlatformStorage.getString(STORAGE_KEY) ?: return
        runCatching {
            val root = json.parseToJsonElement(stored).jsonObject
            val tabsJson = root["tabs"]?.jsonArray ?: return
            if (tabsJson.isEmpty()) return

            state.openTabs.forEach { it.dispose() }
            state.openTabs.clear()

            tabsJson.forEach { el ->
                val obj = el.jsonObject
                val savedId = obj["id"]?.jsonPrimitive?.content ?: return@forEach
                val savedRequestRef = obj["requestRef"]?.jsonPrimitive?.content?.takeIf { it.isNotEmpty() }
                val parsedCollectionName = obj["collectionName"]?.jsonPrimitive?.content?.takeIf { it.isNotEmpty() }
                val parsedCollectionId = obj["collectionId"]?.jsonPrimitive?.content?.takeIf { it.isNotEmpty() }
                val parsedFolderPath = obj["folderPath"]?.jsonArray?.mapNotNull { it.jsonPrimitive.content } ?: emptyList()
                val reqName = obj["name"]?.jsonPrimitive?.content ?: "Untitled"
                val savedMethod = safeEnum(obj["method"]?.jsonPrimitive?.content, HttpMethodType.GET)
                val savedUrl = obj["url"]?.jsonPrimitive?.content ?: ""

                val savedMockServerId = obj["mockServerId"]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() }
                if (savedMockServerId != null) {
                    val rec = state.mockServerManager.findRecord(savedMockServerId) ?: return@forEach
                    val mockTab = RequestTabState.mockServer(
                        id = savedId,
                        name = rec.displayName,
                        mockServerId = rec.id,
                        protocol = rec.protocol,
                        yamlDraft = rec.rawYaml,
                        revisionSynced = rec.revision,
                    )
                    state.openTabs.add(mockTab)
                    return@forEach
                }

                val savedKind = runCatching {
                    RequestKind.valueOf(obj["kind"]?.jsonPrimitive?.content ?: "HTTP")
                }.getOrDefault(RequestKind.HTTP)

                val (realId, resolvedCollection) = resolveNodeIdentity(
                    state = state,
                    savedKind = savedKind,
                    savedId = savedId,
                    savedRequestRef = savedRequestRef,
                    parsedCollectionId = parsedCollectionId,
                    parsedCollectionName = parsedCollectionName,
                    parsedFolderPath = parsedFolderPath,
                    reqName = reqName,
                    savedMethod = savedMethod,
                    savedUrl = savedUrl,
                ) ?: return@forEach

                val resolvedCollectionId = resolvedCollection?.id ?: parsedCollectionId
                val resolvedCollectionName = resolvedCollection?.name ?: parsedCollectionName

                val tab = RequestTabState(
                    id = realId,
                    requestRef = savedRequestRef,
                    name = reqName,
                    method = savedMethod,
                    url = savedUrl,
                    collectionName = resolvedCollectionName,
                    collectionId = resolvedCollectionId,
                    folderPath = parsedFolderPath,
                    kind = savedKind,
                )
                tab.lastSavedTimestamp = obj["lastSavedTimestamp"]?.jsonPrimitive?.content?.toLongOrNull()

                // Restore shared capability slices present on this payload
                (tab.payload as? HasAuth)?.auth?.let { restoreAuth(it, obj) }
                (tab.payload as? HasScripts)?.scripts?.let { s ->
                    s.preRequestScript = obj["preRequestScript"]?.jsonPrimitive?.content ?: ""
                    s.testScript = obj["testScript"]?.jsonPrimitive?.content ?: ""
                }
                (tab.payload as? HasParams)?.params?.let { params ->
                    obj["params"]?.jsonArray?.forEach { kv -> params.add(kvFromJson(kv.jsonObject)) }
                }
                (tab.payload as? HasVariables)?.variables?.let { vars ->
                    obj["variables"]?.jsonArray?.forEach { kv -> vars.add(kvFromJson(kv.jsonObject)) }
                }
                (tab.payload as? HasHeaders)?.headers?.let { headers ->
                    val savedHeaders = obj["headers"]?.jsonArray?.map { kvFromJson(it.jsonObject) } ?: emptyList()
                    if (savedHeaders.isNotEmpty()) {
                        headers.clear()
                        headers.addAll(savedHeaders)
                    } else if (tab.payload !is HttpTabPayload) {
                        headers.clear()
                    }
                }

                // Restore payload-specific state exhaustively
                when (val p = tab.payload) {
                    is HttpTabPayload -> {
                        p.body.bodyType = safeEnum(obj["bodyType"]?.jsonPrimitive?.content, BodyType.JSON)
                        p.body.lastRawSubtype = safeEnum(obj["lastRawSubtype"]?.jsonPrimitive?.content, BodyType.JSON)
                        obj["bodyContent"]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() }?.let {
                            p.body.bodyContent = it
                        }
                        obj["bodyContents"]?.jsonObject?.forEach { (typeName, contentEl) ->
                            runCatching { BodyType.valueOf(typeName) }.getOrNull()?.let { type ->
                                p.body.bodyContents[type] = contentEl.jsonPrimitive.content
                            }
                        }
                        obj["formRows"]?.jsonArray?.forEach { el -> p.body.formRows.add(formRowFromJson(el.jsonObject)) }
                        obj["urlencodedRows"]?.jsonArray?.forEach { el -> p.body.urlencodedRows.add(formRowFromJson(el.jsonObject)) }
                        p.retry.enabled = obj["retryEnabled"]?.jsonPrimitive?.booleanOrNull ?: false
                        p.retry.count = obj["retryCount"]?.jsonPrimitive?.intOrNull ?: 1
                        p.retry.delayMs = obj["retryDelayMs"]?.jsonPrimitive?.content?.toLongOrNull() ?: 250L
                    }
                    is GrpcTabPayload -> {
                        val savedBody = obj["bodyContent"]?.jsonPrimitive?.content
                            ?: obj["bodyContents"]?.jsonObject?.get(BodyType.JSON.name)?.jsonPrimitive?.content
                            ?: ""
                        p.messageBody = savedBody
                        obj["grpcMetadata"]?.jsonArray?.forEach { kv -> p.metadata.add(kvFromJson(kv.jsonObject)) }
                        p.protoFilePath = obj["protoFilePath"]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() }
                        p.protoFolderPath = obj["protoFolderPath"]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() }
                        p.protoSyncToGit = obj["protoSyncToGit"]?.jsonPrimitive?.booleanOrNull ?: false
                        p.grpcMethod = obj["grpcMethod"]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() }
                        p.grpcMethodType = obj["grpcMethodType"]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() } ?: "unary"
                    }
                    is GraphQlTabPayload -> {
                        obj["graphQlMethod"]?.jsonPrimitive?.content?.let { p.httpMethod = it }
                        obj["graphQlQuery"]?.jsonPrimitive?.content?.let { p.query = it }
                        obj["graphQlVariables"]?.jsonPrimitive?.content?.let { p.variables = it }
                        obj["graphQlDocs"]?.jsonPrimitive?.content?.let { p.docs = it }
                        obj["graphQlTimeout"]?.jsonPrimitive?.content?.let { p.timeout = it }
                        obj["graphQlEncodeUrl"]?.jsonPrimitive?.content?.let { p.encodeUrl = it }
                        obj["graphQlFollowRedirects"]?.jsonPrimitive?.content?.let { p.followRedirects = it }
                        obj["graphQlForwardAuthHeader"]?.jsonPrimitive?.content?.let { p.forwardAuthHeader = it }
                        obj["graphQlMaxRedirects"]?.jsonPrimitive?.content?.let { p.maxRedirects = it }
                        obj["graphQlVariants"]?.jsonArray?.forEach { el ->
                            val vObj = el.jsonObject
                            p.variants.add(
                                GraphQLBodyVariant(
                                    title = vObj["title"]?.jsonPrimitive?.content ?: "Variant",
                                    selected = vObj["selected"]?.jsonPrimitive?.booleanOrNull ?: false,
                                    body = GraphQLBody(
                                        query = vObj["query"]?.jsonPrimitive?.content ?: "",
                                        variables = vObj["variables"]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() },
                                    ),
                                ),
                            )
                        }
                        val sel = p.variants.indexOfFirst { it.selected == true }
                        p.activeVariantIndex = if (sel >= 0) sel else 0
                        p.retry.enabled = obj["retryEnabled"]?.jsonPrimitive?.booleanOrNull ?: false
                        p.retry.count = obj["retryCount"]?.jsonPrimitive?.intOrNull ?: 1
                        p.retry.delayMs = obj["retryDelayMs"]?.jsonPrimitive?.content?.toLongOrNull() ?: 250L
                    }
                    is WebSocketTabPayload -> {
                        p.timeout = obj["webSocketTimeout"]?.jsonPrimitive?.content ?: "inherit"
                        p.keepAliveInterval = obj["webSocketKeepAliveInterval"]?.jsonPrimitive?.content ?: "inherit"
                        p.docs = obj["webSocketDocs"]?.jsonPrimitive?.content ?: ""
                        restoreMessageVariants(
                            target = p.messageVariants,
                            formatStr = obj["webSocketMessageFormat"]?.jsonPrimitive?.content,
                            outgoingPayload = obj["webSocketOutgoingPayload"]?.jsonPrimitive?.content,
                            variantsArray = obj["webSocketVariants"]?.jsonArray,
                        )
                    }
                    is RabbitMqTabPayload -> {
                        val rmqObj = obj["rabbitMq"]?.jsonObject
                        if (rmqObj != null) {
                            rmqObj["mode"]?.jsonPrimitive?.content?.let { raw ->
                                RabbitMqOperationMode.entries.firstOrNull {
                                    it.value.equals(raw, ignoreCase = true) || it.name.equals(raw, ignoreCase = true)
                                }?.let { p.switchMode(it) }
                            }
                            rmqObj["connection"]?.jsonObject?.let { c ->
                                p.connection = RabbitMqConnectionConfig(
                                    host = c["host"]?.jsonPrimitive?.content ?: "localhost",
                                    port = c["port"]?.jsonPrimitive?.intOrNull,
                                    vhost = c["vhost"]?.jsonPrimitive?.content ?: "/",
                                    useTls = c["useTls"]?.jsonPrimitive?.booleanOrNull ?: false,
                                )
                            }
                            rmqObj["exchange"]?.jsonObject?.let { ex ->
                                val exType = ex["type"]?.jsonPrimitive?.content?.let { raw ->
                                    RabbitMqExchangeType.entries.firstOrNull {
                                        it.value.equals(raw, ignoreCase = true) || it.name.equals(raw, ignoreCase = true)
                                    }
                                } ?: RabbitMqExchangeType.TOPIC
                                p.exchange = RabbitMqExchangeConfig(
                                    name = ex["name"]?.jsonPrimitive?.content ?: "",
                                    type = exType,
                                    durable = ex["durable"]?.jsonPrimitive?.booleanOrNull ?: true,
                                    autoDelete = ex["autoDelete"]?.jsonPrimitive?.booleanOrNull ?: false,
                                )
                            }
                            rmqObj["queue"]?.jsonObject?.let { q ->
                                p.queue = RabbitMqQueueConfig(
                                    name = q["name"]?.jsonPrimitive?.content ?: "",
                                    durable = q["durable"]?.jsonPrimitive?.booleanOrNull ?: true,
                                    exclusive = q["exclusive"]?.jsonPrimitive?.booleanOrNull ?: false,
                                    autoDelete = q["autoDelete"]?.jsonPrimitive?.booleanOrNull ?: false,
                                )
                            }
                            p.routingKey = rmqObj["routingKey"]?.jsonPrimitive?.content ?: ""
                            p.replyQueue = rmqObj["replyQueue"]?.jsonPrimitive?.content ?: ""
                            rmqObj["properties"]?.jsonObject?.let { pr ->
                                p.properties = AmqpMessageProperties(
                                    contentType = pr["contentType"]?.jsonPrimitive?.content,
                                    contentEncoding = pr["contentEncoding"]?.jsonPrimitive?.content,
                                    deliveryMode = pr["deliveryMode"]?.jsonPrimitive?.intOrNull,
                                    priority = pr["priority"]?.jsonPrimitive?.intOrNull,
                                    correlationId = pr["correlationId"]?.jsonPrimitive?.content,
                                    replyTo = pr["replyTo"]?.jsonPrimitive?.content,
                                    expiration = pr["expiration"]?.jsonPrimitive?.content,
                                    messageId = pr["messageId"]?.jsonPrimitive?.content,
                                    type = pr["type"]?.jsonPrimitive?.content,
                                    appId = pr["appId"]?.jsonPrimitive?.content,
                                )
                            }
                            rmqObj["settings"]?.jsonObject?.let { st ->
                                val ackMode = st["ackMode"]?.jsonPrimitive?.content?.let { raw ->
                                    AmqpAckMode.entries.firstOrNull {
                                        it.value.equals(raw, ignoreCase = true) || it.name.equals(raw, ignoreCase = true)
                                    }
                                } ?: AmqpAckMode.AUTO
                                val replyStrategy = st["replyStrategy"]?.jsonPrimitive?.content?.let { raw ->
                                    RabbitMqReplyStrategy.entries.firstOrNull {
                                        it.value.equals(raw, ignoreCase = true) || it.name.equals(raw, ignoreCase = true)
                                    }
                                } ?: RabbitMqReplyStrategy.DIRECT_REPLY_TO
                                p.settings = RabbitMqRequestSettings(
                                    connectionTimeoutMs = st["connectionTimeoutMs"]?.jsonPrimitive?.longOrNull ?: 10_000L,
                                    heartbeatSeconds = st["heartbeatSeconds"]?.jsonPrimitive?.intOrNull ?: 30,
                                    publisherConfirms = st["publisherConfirms"]?.jsonPrimitive?.booleanOrNull ?: true,
                                    mandatory = st["mandatory"]?.jsonPrimitive?.booleanOrNull ?: false,
                                    declareTopology = st["declareTopology"]?.jsonPrimitive?.booleanOrNull ?: true,
                                    ackMode = ackMode,
                                    prefetchCount = st["prefetchCount"]?.jsonPrimitive?.intOrNull ?: 50,
                                    rpcTimeoutMs = st["rpcTimeoutMs"]?.jsonPrimitive?.longOrNull ?: 15_000L,
                                    replyStrategy = replyStrategy,
                                    useTlsClientCert = st["useTlsClientCert"]?.jsonPrimitive?.booleanOrNull ?: false,
                                )
                            }
                            p.docs = rmqObj["docs"]?.jsonPrimitive?.content ?: ""
                            restoreMessageVariants(
                                target = p.messageVariants,
                                formatStr = rmqObj["messageFormat"]?.jsonPrimitive?.content,
                                outgoingPayload = rmqObj["outgoingPayload"]?.jsonPrimitive?.content,
                                variantsArray = rmqObj["variants"]?.jsonArray,
                            )
                        } else {
                            // Legacy format-2 fallback where RabbitMQ variants were written under webSocket* keys
                            restoreMessageVariants(
                                target = p.messageVariants,
                                formatStr = obj["webSocketMessageFormat"]?.jsonPrimitive?.content,
                                outgoingPayload = obj["webSocketOutgoingPayload"]?.jsonPrimitive?.content,
                                variantsArray = obj["webSocketVariants"]?.jsonArray,
                            )
                        }
                    }
                    is McpTabPayload -> {
                        obj["mcp"]?.jsonObject?.let { mcpObj ->
                            p.mcpConfig = json.decodeFromJsonElement(
                                McpConnectionConfig.serializer(),
                                mcpObj,
                            )
                        }
                    }
                    is FolderTabPayload -> Unit
                    is CollectionTabPayload -> {
                        val colNode = state.collections.firstOrNull { it.id == realId || it.id == resolvedCollectionId }
                        p.summary = obj["collectionSummary"]?.jsonPrimitive?.content?.takeIf { it.isNotEmpty() } ?: colNode?.summary
                        p.version = obj["collectionVersion"]?.jsonPrimitive?.content?.takeIf { it.isNotEmpty() } ?: colNode?.version
                        p.storageType = safeEnum(obj["storageType"]?.jsonPrimitive?.content, colNode?.storageType ?: StorageType.LOCAL)
                        p.gitRemoteUrl = obj["gitRemoteUrl"]?.jsonPrimitive?.content ?: colNode?.gitRemoteUrl ?: ""
                        p.gitBranch = obj["gitBranch"]?.jsonPrimitive?.content?.takeIf { it.isNotEmpty() } ?: colNode?.gitBranch ?: "main"
                        p.snapshotProvider = { state.collectionProtobufSnapshot() }
                    }
                    is MockServerTabPayload, is HistorySnapshotTabPayload -> Unit
                }

                val legacyDirty = obj["isDirty"]?.jsonPrimitive?.booleanOrNull ?: false
                val snapshotFormat = obj["snapshotFormat"]?.jsonPrimitive?.intOrNull ?: 1
                tab.restoreSavedSnapshot(
                    // Reanchor format < 3 clean tabs so switching to per-payload snapshots never causes false dirty flags.
                    snapshot = if (snapshotFormat >= CURRENT_SNAPSHOT_FORMAT) obj["savedSnapshot"]?.jsonPrimitive?.content else null,
                    legacyDirtyFlag = legacyDirty,
                )

                state.openTabs.add(tab)
            }

            if (state.openTabs.isNotEmpty()) {
                val savedIndex = root["activeIndex"]?.jsonPrimitive?.intOrNull ?: 0
                state.activeTabIndex = savedIndex.coerceIn(0, state.openTabs.size - 1)
            } else {
                state.activeTabIndex = -1
            }
        }
    }

    // ── Helpers ────────────────────────────────────────────────────────────

    private fun restoreAuth(auth: AuthState, obj: JsonObject) {
        auth.authType = safeEnum(obj["authType"]?.jsonPrimitive?.content, AuthType.NONE)
        auth.username = obj["authUsername"]?.jsonPrimitive?.content ?: ""
        auth.password = obj["authPassword"]?.jsonPrimitive?.content ?: ""
        auth.token = obj["authToken"]?.jsonPrimitive?.content ?: ""
        auth.apiKey = obj["authApiKey"]?.jsonPrimitive?.content ?: ""
        auth.apiValue = obj["authApiValue"]?.jsonPrimitive?.content ?: ""
        auth.apiPlacement = normalizeApiKeyPlacement(obj["authApiPlacement"]?.jsonPrimitive?.content)
        obj["authOAuth2"]?.jsonObject?.let { oa ->
            auth.oauth2Flow = safeEnum(oa["flow"]?.jsonPrimitive?.content, OAuth2Flow.CLIENT_CREDENTIALS)
            auth.oauth2AccessTokenUrl = oa["accessTokenUrl"]?.jsonPrimitive?.content ?: ""
            auth.oauth2RefreshTokenUrl = oa["refreshTokenUrl"]?.jsonPrimitive?.content ?: ""
            auth.oauth2AuthorizationUrl = oa["authorizationUrl"]?.jsonPrimitive?.content ?: ""
            auth.oauth2RedirectUri = oa["redirectUri"]?.jsonPrimitive?.content ?: ""
            auth.oauth2Scope = oa["scope"]?.jsonPrimitive?.content ?: ""
            auth.oauth2ClientId = oa["clientId"]?.jsonPrimitive?.content ?: ""
            auth.oauth2ClientSecret = oa["clientSecret"]?.jsonPrimitive?.content ?: ""
            auth.oauth2CredentialsPlacement = safeEnum(
                oa["credentialsPlacement"]?.jsonPrimitive?.content,
                OAuth2CredentialsPlacement.BASIC_AUTH_HEADER,
            )
            auth.oauth2Username = oa["username"]?.jsonPrimitive?.content ?: ""
            auth.oauth2Password = oa["password"]?.jsonPrimitive?.content ?: ""
        }
    }

    private fun restoreMessageVariants(
        target: MessageVariantsState,
        formatStr: String?,
        outgoingPayload: String?,
        variantsArray: JsonArray?,
    ) {
        if (formatStr != null) {
            target.messageFormat = MessagePayloadFormat.fromValue(formatStr)
        }
        target.outgoingPayload = outgoingPayload ?: ""
        target.variants.clear()
        variantsArray?.forEach { el ->
            val vObj = el.jsonObject
            target.variants.add(
                MessageVariantEntry(
                    title = vObj["title"]?.jsonPrimitive?.content ?: "Variant",
                    selected = vObj["selected"]?.jsonPrimitive?.booleanOrNull ?: false,
                    format = MessagePayloadFormat.fromValue(vObj["type"]?.jsonPrimitive?.content),
                    data = vObj["data"]?.jsonPrimitive?.content ?: "",
                ),
            )
        }
        val selectedVarIdx = target.variants.indexOfFirst { it.selected }
        target.activeVariantIndex = if (selectedVarIdx >= 0) selectedVarIdx else 0
    }

    private fun resolveNodeIdentity(
        state: AppState,
        savedKind: RequestKind,
        savedId: String,
        savedRequestRef: String?,
        parsedCollectionId: String?,
        parsedCollectionName: String?,
        parsedFolderPath: List<String>,
        reqName: String,
        savedMethod: HttpMethodType,
        savedUrl: String,
    ): Pair<String, CollectionNode?>? {
        fun findByRequestRef(nodes: List<CollectionNode>, ref: String): CollectionNode? {
            nodes.forEach { node ->
                if (!node.isFolder && node.requestRef == ref) return node
                if (node.isFolder) findByRequestRef(node.children, ref)?.let { return it }
            }
            return null
        }

        var realId = savedId
        val candidateCollections = when {
            parsedCollectionId != null -> state.findFolder(parsedCollectionId)?.let { listOf(it) }
                ?: state.collections.filter { it.id == parsedCollectionId }
            parsedCollectionName != null -> state.collections.filter { it.name == parsedCollectionName }
            else -> emptyList()
        }
        var resolvedCollection: CollectionNode? = null

        if (savedKind == RequestKind.FOLDER) {
            fun findFolder(nodes: List<CollectionNode>): CollectionNode? {
                for (node in nodes) {
                    if (node.isFolder && (node.id == savedId || node.name == reqName)) return node
                    if (node.isFolder) findFolder(node.children)?.let { return it }
                }
                return null
            }
            val folderNode = findFolder(state.collections)
            if (folderNode != null) {
                realId = folderNode.id
            } else if (state.collections.isNotEmpty()) {
                return null
            }
        } else if (savedKind != RequestKind.COLLECTION) {
            var matchingRequestNode: CollectionNode? = null

            if (savedRequestRef != null) {
                val byRef = findByRequestRef(state.collections, savedRequestRef)
                if (byRef != null) {
                    realId = byRef.id
                    matchingRequestNode = byRef
                }
            }

            fun resolveFolderScope(root: CollectionNode): CollectionNode {
                var cursor: CollectionNode = root
                for (folder in parsedFolderPath) {
                    val next = cursor.children.find { it.name == folder && it.isFolder } ?: break
                    cursor = next
                }
                return cursor
            }

            if (matchingRequestNode == null) {
                candidateCollections.forEach { coll ->
                    if (resolvedCollection != null) return@forEach
                    val scope = resolveFolderScope(coll)
                    val bySignature = scope.children.firstOrNull {
                        !it.isFolder && it.name == reqName && it.method == savedMethod && (it.url ?: "") == savedUrl
                    }
                    if (bySignature != null) {
                        realId = bySignature.id
                        resolvedCollection = coll
                        matchingRequestNode = bySignature
                    }
                }
            }

            if (matchingRequestNode == null) {
                candidateCollections.forEach { coll ->
                    if (resolvedCollection != null) return@forEach
                    val scope = resolveFolderScope(coll)
                    val byName = scope.children.firstOrNull { !it.isFolder && it.name == reqName }
                    if (byName != null) {
                        realId = byName.id
                        resolvedCollection = coll
                        matchingRequestNode = byName
                    }
                }
            }

            if (matchingRequestNode == null) {
                fun findRequestById(nodes: List<CollectionNode>, id: String): CollectionNode? {
                    for (n in nodes) {
                        if (!n.isFolder && n.id == id) return n
                        if (n.isFolder) findRequestById(n.children, id)?.let { return it }
                    }
                    return null
                }
                matchingRequestNode = findRequestById(state.collections, realId)
                    ?: findRequestById(state.collections, savedId)
            }

            if (state.collections.isNotEmpty() && matchingRequestNode == null) {
                return null
            }
        }
        return realId to resolvedCollection
    }

    private fun formRowListJson(rows: List<MutableFormDataRow>): JsonArray =
        buildJsonArray {
            rows.forEach { r ->
                add(buildJsonObject {
                    put("key", r.key)
                    put("type", r.type.name)
                    put("value", r.value)
                    put("description", r.description)
                    put("enabled", r.enabled)
                    put("bytesBase64", r.bytesBase64)
                })
            }
        }

    private fun formRowFromJson(obj: JsonObject): MutableFormDataRow =
        MutableFormDataRow(
            key = obj["key"]?.jsonPrimitive?.content ?: "",
            type = safeEnum(obj["type"]?.jsonPrimitive?.content, FormEntryType.TEXT),
            value = obj["value"]?.jsonPrimitive?.content ?: "",
            description = obj["description"]?.jsonPrimitive?.content ?: "",
            enabled = obj["enabled"]?.jsonPrimitive?.booleanOrNull ?: true,
            bytesBase64 = obj["bytesBase64"]?.jsonPrimitive?.content ?: "",
        )

    private fun kvListJson(list: List<MutableKeyValue>): JsonArray =
        buildJsonArray {
            list.forEach { kv ->
                add(buildJsonObject {
                    put("key", kv.key)
                    put("value", kv.value)
                    put("enabled", kv.enabled)
                    put("secret", kv.secret)
                    put("kind", kv.kind.name)
                    put("keyLocked", kv.keyLocked)
                })
            }
        }

    private fun kvFromJson(obj: JsonObject): MutableKeyValue =
        MutableKeyValue(
            key = obj["key"]?.jsonPrimitive?.content ?: "",
            value = obj["value"]?.jsonPrimitive?.content ?: "",
            enabled = obj["enabled"]?.jsonPrimitive?.booleanOrNull ?: true,
            secret = obj["secret"]?.jsonPrimitive?.booleanOrNull ?: false,
            kind = safeEnum(obj["kind"]?.jsonPrimitive?.content, HeaderKind.USER),
            keyLocked = obj["keyLocked"]?.jsonPrimitive?.booleanOrNull ?: false,
        )

    private inline fun <reified T : Enum<T>> safeEnum(name: String?, default: T): T =
        if (name == null) default else runCatching { enumValueOf<T>(name) }.getOrDefault(default)
}

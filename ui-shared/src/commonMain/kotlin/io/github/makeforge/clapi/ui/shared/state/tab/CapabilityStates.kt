package io.github.makeforge.clapi.ui.shared.state.tab

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.makeforge.clapi.core.model.AuthType
import io.github.makeforge.clapi.core.model.BodyType
import io.github.makeforge.clapi.core.model.ResponseDefinition
import io.github.makeforge.clapi.core.model.opencollection.OAuth2CredentialsPlacement
import io.github.makeforge.clapi.core.model.opencollection.OAuth2Flow
import io.github.makeforge.clapi.core.model.opencollection.WebSocketMessage
import io.github.makeforge.clapi.core.model.opencollection.WebSocketMessageType
import io.github.makeforge.clapi.core.model.opencollection.WebSocketMessageVariant
import io.github.makeforge.clapi.editor.core.Json5EditorSupport
import io.github.makeforge.clapi.editor.core.LanguageMode
import io.github.makeforge.clapi.editor.ui.EditorViewModel
import io.github.makeforge.clapi.editor.ui.SyntaxHighlighterRegistry
import io.github.makeforge.clapi.ui.shared.state.MessagePayloadFormat
import io.github.makeforge.clapi.ui.shared.state.MutableFormDataRow
import io.github.makeforge.clapi.ui.shared.state.ResponseTab
import io.github.makeforge.clapi.ui.shared.state.TestResultEntry
import io.github.makeforge.clapi.ui.shared.state.normalizeApiKeyPlacement

/**
 * Reusable observable authentication state slice composed into all tab payloads supporting Auth.
 * Replaces the 23 flat auth properties previously stored directly on RequestTabState.
 */
class AuthState(
    authType: AuthType = AuthType.NONE,
    username: String = "",
    password: String = "",
    token: String = "",
    apiKey: String = "",
    apiValue: String = "",
    apiPlacement: String = "header",
) {
    var authType by mutableStateOf(authType)
    var username by mutableStateOf(username)
    var password by mutableStateOf(password)
    var token by mutableStateOf(token)
    var apiKey by mutableStateOf(apiKey)
    var apiValue by mutableStateOf(apiValue)
    var apiPlacement by mutableStateOf(apiPlacement)

    // OAuth2 configuration (persisted & dirty-tracked)
    var oauth2Flow by mutableStateOf(OAuth2Flow.CLIENT_CREDENTIALS)
    var oauth2AccessTokenUrl by mutableStateOf("")
    var oauth2RefreshTokenUrl by mutableStateOf("")
    var oauth2AuthorizationUrl by mutableStateOf("")
    var oauth2RedirectUri by mutableStateOf("")
    var oauth2Scope by mutableStateOf("")
    var oauth2ClientId by mutableStateOf("")
    var oauth2ClientSecret by mutableStateOf("")
    var oauth2CredentialsPlacement by mutableStateOf(OAuth2CredentialsPlacement.BASIC_AUTH_HEADER)
    var oauth2Username by mutableStateOf("")
    var oauth2Password by mutableStateOf("")

    // OAuth2 runtime state (not dirty-tracked)
    var oauth2AccessToken by mutableStateOf("")
    var oauth2RefreshToken by mutableStateOf("")
    var oauth2IdToken by mutableStateOf("")
    var oauth2ExpiresAtEpochMs by mutableStateOf<Long?>(null)
    var oauth2IsFetching by mutableStateOf(false)
    var oauth2FetchError by mutableStateOf<String?>(null)

    fun dirtySnapshot(): String = listOf(
        authType.name,
        username,
        password,
        token,
        apiKey,
        apiValue,
        normalizeApiKeyPlacement(apiPlacement),
        oauth2Flow.name,
        oauth2AccessTokenUrl,
        oauth2RefreshTokenUrl,
        oauth2AuthorizationUrl,
        oauth2RedirectUri,
        oauth2Scope,
        oauth2ClientId,
        oauth2ClientSecret,
        oauth2CredentialsPlacement.name,
        oauth2Username,
        oauth2Password,
    ).joinToString("|")
}

/**
 * Reusable pre-request and post-request/test script state slice.
 */
class ScriptsState(
    preRequestScript: String = "",
    testScript: String = "",
) {
    var preRequestScript by mutableStateOf(preRequestScript)
    var testScript by mutableStateOf(testScript)

    /**
     * Tracks variable keys injected by the pre-request script so stale keys
     * are cleared before the next execution (fixes M-8). Runtime only.
     */
    val scriptInjectedVarKeys: MutableSet<String> = mutableSetOf()

    fun estimatedBytes(): Int = preRequestScript.length + testScript.length

    fun dirtySnapshot(lightweight: Boolean = false): String =
        "${fingerprintText(preRequestScript, lightweight)}|${fingerprintText(testScript, lightweight)}"
}

/**
 * Reusable HTTP body state slice owning body type selection, per-type body contents,
 * multipart/urlencoded rows, and per-tab EditorViewModel undo caches.
 */
class HttpBodyState(
    bodyType: BodyType = BodyType.NONE,
    lastRawSubtype: BodyType = BodyType.JSON,
) {
    var bodyType by mutableStateOf(bodyType)
    var lastRawSubtype by mutableStateOf(lastRawSubtype)
    val bodyContents = mutableStateMapOf<BodyType, String>()

    var bodyContent: String
        get() = bodyContents[bodyType] ?: ""
        set(value) {
            bodyContents[bodyType] = value
        }

    val formRows = mutableStateListOf<MutableFormDataRow>()
    val urlencodedRows = mutableStateListOf<MutableFormDataRow>()

    // Non-Compose EditorViewModel cache keyed by BodyType so JSON/XML/etc. keep independent undo stacks.
    private val bodyViewModelCache = HashMap<BodyType, EditorViewModel>()
    private var json5EnabledForCachedJsonVm: Boolean? = null

    fun getOrCreateBodyViewModel(
        bodyType: BodyType,
        initialText: String,
        languageMode: LanguageMode,
        allowJson5: Boolean = true,
    ): EditorViewModel {
        if (!SyntaxHighlighterRegistry.hasHighlighter(LanguageMode.PLAIN_TEXT)) {
            SyntaxHighlighterRegistry.registerBuiltinHighlighters()
        }
        if (languageMode == LanguageMode.JSON) {
            val cached = bodyViewModelCache[bodyType]
            if (cached != null && json5EnabledForCachedJsonVm != null && json5EnabledForCachedJsonVm != allowJson5) {
                cached.dispose()
                bodyViewModelCache.remove(bodyType)
            }
            json5EnabledForCachedJsonVm = allowJson5
        }
        return bodyViewModelCache.getOrPut(bodyType) {
            val provider = if (allowJson5 && languageMode == LanguageMode.JSON) Json5EditorSupport else null
            EditorViewModel(initialText, languageMode, provider)
        }
    }

    fun dispose() {
        bodyViewModelCache.values.forEach { it.dispose() }
        bodyViewModelCache.clear()
    }

    fun estimatedBytes(): Int =
        bodyContents.values.sumOf { it.length } +
            formRows.sumOf { it.value.length + it.bytesBase64.length } +
            urlencodedRows.sumOf { it.value.length }

    fun dirtySnapshot(lightweight: Boolean = false): String {
        val contentsSnap = bodyContents.entries
            .sortedBy { it.key.name }
            .joinToString(";") { (k, v) -> "${k.name}=${fingerprintText(v, lightweight)}" }
        val formSnap = if (lightweight) {
            "F:${formRows.size}:${formRows.sumOf { it.key.hashCode() + it.value.length + it.bytesBase64.length }}"
        } else {
            formRows.joinToString(";") { r ->
                "${r.key}|${r.type.name}|${r.value}|${r.description}|${r.enabled}|${r.bytesBase64}"
            }
        }
        val urlencodedSnap = if (lightweight) {
            "U:${urlencodedRows.size}:${urlencodedRows.sumOf { it.key.hashCode() + it.value.length }}"
        } else {
            urlencodedRows.joinToString(";") { r ->
                "${r.key}|${r.value}|${r.description}|${r.enabled}"
            }
        }
        return listOf(bodyType.name, lastRawSubtype.name, contentsSnap, formSnap, urlencodedSnap).joinToString("#")
    }
}

/**
 * Protocol-agnostic message variant item shared by WebSocket and RabbitMQ editors.
 */
data class MessageVariantEntry(
    val title: String,
    val selected: Boolean = false,
    val format: MessagePayloadFormat = MessagePayloadFormat.TEXT,
    val data: String = "",
) {
    fun toWebSocketVariant(): WebSocketMessageVariant = WebSocketMessageVariant(
        title = title,
        selected = selected,
        message = WebSocketMessage(
            type = format.toWebSocketMessageType(),
            data = data,
        ),
    )

    companion object {
        fun fromWebSocketVariant(variant: WebSocketMessageVariant): MessageVariantEntry = MessageVariantEntry(
            title = variant.title,
            selected = variant.selected == true,
            format = variant.message.type.toMessagePayloadFormat(),
            data = variant.message.data,
        )
    }
}

fun MessagePayloadFormat.toWebSocketMessageType(): WebSocketMessageType = when (this) {
    MessagePayloadFormat.TEXT -> WebSocketMessageType.TEXT
    MessagePayloadFormat.JSON -> WebSocketMessageType.JSON
    MessagePayloadFormat.XML -> WebSocketMessageType.XML
    MessagePayloadFormat.BINARY -> WebSocketMessageType.BINARY
}

fun WebSocketMessageType.toMessagePayloadFormat(): MessagePayloadFormat = when (this) {
    WebSocketMessageType.TEXT -> MessagePayloadFormat.TEXT
    WebSocketMessageType.JSON -> MessagePayloadFormat.JSON
    WebSocketMessageType.XML -> MessagePayloadFormat.XML
    WebSocketMessageType.BINARY -> MessagePayloadFormat.BINARY
}

/**
 * Protocol-agnostic multi-variant message payload state shared by WebSocket and RabbitMQ.
 */
class MessageVariantsState(
    outgoingPayload: String = "",
    messageFormat: MessagePayloadFormat = MessagePayloadFormat.TEXT,
) {
    val variants = mutableStateListOf<MessageVariantEntry>()
    var activeVariantIndex by mutableIntStateOf(0)
    var outgoingPayload by mutableStateOf(outgoingPayload)
    var messageFormat by mutableStateOf(messageFormat)

    val activeVariant: MessageVariantEntry?
        get() = variants.getOrNull(activeVariantIndex)

    var effectivePayload: String
        get() = activeVariant?.data ?: outgoingPayload
        set(value) {
            val variant = activeVariant
            if (variant != null && activeVariantIndex in variants.indices) {
                variants[activeVariantIndex] = variant.copy(data = value)
            } else {
                outgoingPayload = value
            }
        }

    var effectiveFormat: MessagePayloadFormat
        get() = activeVariant?.format ?: messageFormat
        set(value) {
            val variant = activeVariant
            if (variant != null && activeVariantIndex in variants.indices) {
                variants[activeVariantIndex] = variant.copy(format = value)
            } else {
                messageFormat = value
            }
        }

    fun selectVariant(index: Int) {
        if (index !in variants.indices) return
        activeVariantIndex = index
        variants.indices.forEach { i ->
            val v = variants[i]
            if (v.selected != (i == index)) {
                variants[i] = v.copy(selected = (i == index))
            }
        }
    }

    fun addDefaultOrNextVariant() {
        if (variants.isEmpty()) {
            variants.add(
                MessageVariantEntry(
                    title = "Default",
                    selected = true,
                    format = messageFormat,
                    data = outgoingPayload,
                ),
            )
            activeVariantIndex = 0
        } else {
            val nextNumber = variants.size + 1
            variants.add(
                MessageVariantEntry(
                    title = "Variant $nextNumber",
                    selected = true,
                    format = effectiveFormat,
                    data = "",
                ),
            )
            selectVariant(variants.lastIndex)
        }
    }

    /** Trims [newTitle] and ignores blank values. */
    fun renameVariant(index: Int, newTitle: String): Boolean {
        val trimmed = newTitle.trim()
        if (trimmed.isEmpty() || index !in variants.indices) return false
        variants[index] = variants[index].copy(title = trimmed)
        return true
    }

    /**
     * Removes variant at [index]. No-op if [variants.size] <= 1 so at least one variant
     * remains once variants are enabled. Clamps [activeVariantIndex] and keeps selection valid.
     */
    fun deleteVariant(index: Int): Boolean {
        if (variants.size <= 1 || index !in variants.indices) return false
        variants.removeAt(index)
        val clamped = activeVariantIndex.coerceIn(0, variants.lastIndex)
        selectVariant(clamped)
        return true
    }

    fun loadFromWebSocketVariants(source: List<WebSocketMessageVariant>) {
        variants.clear()
        variants.addAll(source.map(MessageVariantEntry::fromWebSocketVariant))
        val selectedIdx = variants.indexOfFirst { it.selected }.takeIf { it >= 0 } ?: 0
        activeVariantIndex = if (variants.isEmpty()) 0 else selectedIdx.coerceIn(0, variants.lastIndex)
    }

    fun toWebSocketVariants(): List<WebSocketMessageVariant> =
        variants.map(MessageVariantEntry::toWebSocketVariant)

    fun estimatedBytes(): Int =
        outgoingPayload.length + variants.sumOf { it.data.length }

    fun dirtySnapshot(lightweight: Boolean = false): String {
        val variantsSnap = variants.joinToString(";") { v ->
            "${v.title}|${v.selected}|${v.format.value}|${fingerprintText(v.data, lightweight)}"
        }
        return listOf(
            fingerprintText(outgoingPayload, lightweight),
            messageFormat.value,
            variantsSnap,
        ).joinToString("#")
    }
}

/**
 * Reusable response viewer state slice shared by HTTP, gRPC, GraphQL, and MCP tabs.
 */
class HttpResponseState {
    var response by mutableStateOf<ResponseDefinition?>(null)
    var responseTab by mutableStateOf(ResponseTab.BODY)
    var isLoading by mutableStateOf(false)
    var lastError by mutableStateOf<String?>(null)
    val streamChunks = mutableStateListOf<String>()
    var liveStreamText by mutableStateOf("")
    val testResults = mutableStateListOf<TestResultEntry>()

    fun appendStreamChunk(rawChunk: String) {
        if (streamChunks.size >= MAX_STREAM_CHUNKS) {
            streamChunks.removeRange(0, streamChunks.size - MAX_STREAM_CHUNKS + 1)
        }
        streamChunks.add(rawChunk)
    }

    fun clearForNewExecution() {
        response = null
        lastError = null
        streamChunks.clear()
        liveStreamText = ""
        testResults.clear()
    }

    companion object {
        const val MAX_STREAM_CHUNKS = 5_000
    }
}

/**
 * Reusable retry policy configuration slice (used by HTTP tabs).
 */
class RetryConfigState(
    enabled: Boolean = false,
    count: Int = 1,
    delayMs: Long = 250L,
) {
    var enabled by mutableStateOf(enabled)
    var count by mutableIntStateOf(count)
    var delayMs by mutableStateOf(delayMs)

    fun dirtySnapshot(): String = "$enabled|$count|$delayMs"
}

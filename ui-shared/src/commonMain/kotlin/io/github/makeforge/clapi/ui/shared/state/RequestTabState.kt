package io.github.makeforge.clapi.ui.shared.state

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.runtime.snapshots.SnapshotStateMap
import io.github.makeforge.clapi.core.model.AuthType
import io.github.makeforge.clapi.core.model.BodyType
import io.github.makeforge.clapi.core.model.ExecutionHistoryDetail
import io.github.makeforge.clapi.core.model.HttpMethodType
import io.github.makeforge.clapi.core.model.McpConnectionConfig
import io.github.makeforge.clapi.core.model.RabbitMqConnectionStatus
import io.github.makeforge.clapi.core.model.RabbitMqDeliveryMessage
import io.github.makeforge.clapi.core.model.RabbitMqPublishResult
import io.github.makeforge.clapi.core.model.RabbitMqRpcResult
import io.github.makeforge.clapi.core.model.RequestKind
import io.github.makeforge.clapi.core.model.ResponseDefinition
import io.github.makeforge.clapi.core.model.WebSocketLogMessage
import io.github.makeforge.clapi.core.model.mockserver.MockProtocol
import io.github.makeforge.clapi.core.model.opencollection.AmqpMessageProperties
import io.github.makeforge.clapi.core.model.opencollection.GraphQLBodyVariant
import io.github.makeforge.clapi.core.model.opencollection.OAuth2CredentialsPlacement
import io.github.makeforge.clapi.core.model.opencollection.OAuth2Flow
import io.github.makeforge.clapi.core.model.opencollection.RabbitMqConnectionConfig
import io.github.makeforge.clapi.core.model.opencollection.RabbitMqExchangeConfig
import io.github.makeforge.clapi.core.model.opencollection.RabbitMqOperationMode
import io.github.makeforge.clapi.core.model.opencollection.RabbitMqQueueConfig
import io.github.makeforge.clapi.core.model.opencollection.RabbitMqRequestSettings
import io.github.makeforge.clapi.core.model.opencollection.WebSocketMessageType
import io.github.makeforge.clapi.core.model.opencollection.WebSocketMessageVariant
import io.github.makeforge.clapi.core.model.storage.StorageType
import io.github.makeforge.clapi.core.network.ConnectionState
import io.github.makeforge.clapi.core.network.grpc.ProtoMethodInfo
import io.github.makeforge.clapi.core.network.rabbitmq.RabbitMqSubscriptionSession
import io.github.makeforge.clapi.editor.core.LanguageMode
import io.github.makeforge.clapi.editor.ui.EditorViewModel
import io.github.makeforge.clapi.ui.shared.platform.currentTimeMillis
import io.github.makeforge.clapi.ui.shared.platform.generateUuid
import io.github.makeforge.clapi.ui.shared.state.tab.AuthState
import io.github.makeforge.clapi.ui.shared.state.tab.CollectionTabPayload
import io.github.makeforge.clapi.ui.shared.state.tab.FolderTabPayload
import io.github.makeforge.clapi.ui.shared.state.tab.GraphQlTabPayload
import io.github.makeforge.clapi.ui.shared.state.tab.GrpcTabPayload
import io.github.makeforge.clapi.ui.shared.state.tab.HasAuth
import io.github.makeforge.clapi.ui.shared.state.tab.HasHeaders
import io.github.makeforge.clapi.ui.shared.state.tab.HasMessageVariants
import io.github.makeforge.clapi.ui.shared.state.tab.HasParams
import io.github.makeforge.clapi.ui.shared.state.tab.HasResponse
import io.github.makeforge.clapi.ui.shared.state.tab.HasRetry
import io.github.makeforge.clapi.ui.shared.state.tab.HasScripts
import io.github.makeforge.clapi.ui.shared.state.tab.HasUrl
import io.github.makeforge.clapi.ui.shared.state.tab.HasVariables
import io.github.makeforge.clapi.ui.shared.state.tab.HistorySnapshotTabPayload
import io.github.makeforge.clapi.ui.shared.state.tab.HttpResponseState
import io.github.makeforge.clapi.ui.shared.state.tab.HttpTabPayload
import io.github.makeforge.clapi.ui.shared.state.tab.McpTabPayload
import io.github.makeforge.clapi.ui.shared.state.tab.MessageVariantsState
import io.github.makeforge.clapi.ui.shared.state.tab.MockServerTabPayload
import io.github.makeforge.clapi.ui.shared.state.tab.RabbitMqTabPayload
import io.github.makeforge.clapi.ui.shared.state.tab.ScriptsState
import io.github.makeforge.clapi.ui.shared.state.tab.TabPayload
import io.github.makeforge.clapi.ui.shared.state.tab.WebSocketRuntimeState
import io.github.makeforge.clapi.ui.shared.state.tab.WebSocketTabPayload
import io.github.makeforge.clapi.ui.shared.state.tab.toMessagePayloadFormat
import io.github.makeforge.clapi.ui.shared.state.tab.toWebSocketMessageType
import kotlinx.coroutines.Job

/**
 * Universal per-tab state shell holding tab identity, location, dirty-tracking, and
 * lifecycle metadata alongside an exclusive, strongly-typed [payload] ([TabPayload]).
 *
 * Each open tab allocates ONLY the state structures belonging to its active [TabPayload].
 */
class RequestTabState(
    id: String = generateUuid(),
    name: String = "Untitled",
    collectionName: String? = null,
    collectionId: String? = null,
    folderPath: List<String> = emptyList(),
    requestRef: String? = null,
    payload: TabPayload,
) {
    /**
     * Convenience constructor matching historical signature; builds the exact [TabPayload]
     * for [kind] so no unused protocol state is allocated.
     */
    constructor(
        id: String = generateUuid(),
        name: String = "Untitled",
        method: HttpMethodType = HttpMethodType.GET,
        url: String = "",
        collectionName: String? = null,
        collectionId: String? = null,
        folderPath: List<String> = emptyList(),
        requestRef: String? = null,
        kind: RequestKind = RequestKind.HTTP,
        collectionSummary: String? = null,
        collectionVersion: String? = null,
    ) : this(
        id = id,
        name = name,
        collectionName = collectionName,
        collectionId = collectionId,
        folderPath = folderPath,
        requestRef = requestRef,
        payload = createPayloadForKind(
            kind = kind,
            method = method,
            url = url,
            collectionSummary = collectionSummary,
            collectionVersion = collectionVersion,
        ),
    )

    var id: String by mutableStateOf(id)
    val requestId: String get() = id

    var name by mutableStateOf(name)
    var requestRef by mutableStateOf(requestRef)
    var collectionName by mutableStateOf(collectionName)
    var collectionId by mutableStateOf(collectionId)
    var folderPath by mutableStateOf(folderPath)

    /** Exclusive per-type tab state. */
    var payload: TabPayload by mutableStateOf(payload)

    var isDirty by mutableStateOf(false)
    /** Cheap observable used by autosave; every user-visible mutation advances it. */
    var persistenceRevision by mutableLongStateOf(0L)
        private set
    var lastSavedTimestamp by mutableStateOf<Long?>(null)
    private var savedSnapshot by mutableStateOf("")

    /** Coroutine Job for the currently in-flight request (cancelling aborts the request). */
    var currentJob: Job? = null

    // ── Typed payload & capability accessors ────────────────────────────────

    val httpPayload: HttpTabPayload? get() = payload as? HttpTabPayload
    val grpcPayload: GrpcTabPayload? get() = payload as? GrpcTabPayload
    val graphQlPayload: GraphQlTabPayload? get() = payload as? GraphQlTabPayload
    val webSocketPayload: WebSocketTabPayload? get() = payload as? WebSocketTabPayload
    val rabbitMqPayload: RabbitMqTabPayload? get() = payload as? RabbitMqTabPayload
    val mcpPayload: McpTabPayload? get() = payload as? McpTabPayload
    val folderPayload: FolderTabPayload? get() = payload as? FolderTabPayload
    val collectionPayload: CollectionTabPayload? get() = payload as? CollectionTabPayload
    val mockServerPayload: MockServerTabPayload? get() = payload as? MockServerTabPayload
    val historyPayload: HistorySnapshotTabPayload? get() = payload as? HistorySnapshotTabPayload

    val authOrNull: AuthState? get() = (payload as? HasAuth)?.auth
    val scriptsOrNull: ScriptsState? get() = (payload as? HasScripts)?.scripts
    val responseStateOrNull: HttpResponseState? get() = (payload as? HasResponse)?.responseState
    val messageVariantsOrNull: MessageVariantsState? get() = (payload as? HasMessageVariants)?.messageVariants
    val headersOrNull: SnapshotStateList<MutableKeyValue>? get() = (payload as? HasHeaders)?.headers
    val paramsOrNull: SnapshotStateList<MutableKeyValue>? get() = (payload as? HasParams)?.params
    val variablesOrNull: SnapshotStateList<MutableKeyValue>? get() = (payload as? HasVariables)?.variables

    val isFolderTab: Boolean get() = payload is FolderTabPayload
    val isCollectionTab: Boolean get() = payload is CollectionTabPayload
    val isMockServerTab: Boolean get() = payload is MockServerTabPayload
    var isHistorySnapshotTab: Boolean
        get() = payload is HistorySnapshotTabPayload
        set(value) {
            if (value && payload !is HistorySnapshotTabPayload) {
                payload = HistorySnapshotTabPayload()
            }
        }

    var kind: RequestKind
        get() = payload.requestKind
        set(newKind) {
            if (payload.requestKind != newKind || payload is MockServerTabPayload || payload is HistorySnapshotTabPayload) {
                val currentUrl = (payload as? HasUrl)?.url.orEmpty()
                val currentMethod = (payload as? HttpTabPayload)?.method ?: HttpMethodType.GET
                payload.dispose()
                payload = createPayloadForKind(newKind, currentMethod, currentUrl)
            }
        }

    // ── Dirty tracking, persistence & disposal ──────────────────────────────

    init {
        savedSnapshot = currentSnapshotForDirtyTracking()
    }

    private fun currentSnapshot(lightweight: Boolean = false): String {
        val core = "$name#${payload.snapshotTag}#${payload.dirtySnapshot(lightweight)}"
        return if (lightweight) "LARGE#$core" else core
    }

    fun currentSnapshotForPersistence(): String = currentSnapshot(lightweight = false)

    fun savedSnapshotForPersistence(): String = savedSnapshot

    internal data class SaveCheckpoint(
        val savedSnapshot: String,
        val isDirty: Boolean,
        val lastSavedTimestamp: Long?,
    )

    internal fun captureSaveCheckpoint(): SaveCheckpoint =
        SaveCheckpoint(savedSnapshot, isDirty, lastSavedTimestamp)

    internal fun restoreSaveCheckpoint(checkpoint: SaveCheckpoint) {
        savedSnapshot = checkpoint.savedSnapshot
        isDirty = checkpoint.isDirty
        lastSavedTimestamp = checkpoint.lastSavedTimestamp
    }

    fun restoreSavedSnapshot(snapshot: String?, legacyDirtyFlag: Boolean = false) {
        savedSnapshot = when {
            snapshot != null -> snapshot
            legacyDirtyFlag -> "__legacy-dirty__"
            else -> currentSnapshotForDirtyTracking()
        }
        recomputeDirty()
    }

    fun recomputeDirty() {
        isDirty = currentSnapshotForDirtyTracking() != savedSnapshot
    }

    private fun currentSnapshotForDirtyTracking(): String {
        val lightweight = payload.estimatedPayloadBytes() > LARGE_PAYLOAD_THRESHOLD_BYTES
        return currentSnapshot(lightweight = lightweight)
    }

    fun markDirty() {
        persistenceRevision++
        if (payload.estimatedPayloadBytes() > LARGE_PAYLOAD_THRESHOLD_BYTES) {
            isDirty = true
        } else {
            recomputeDirty()
        }
    }

    fun markSaved() {
        savedSnapshot = currentSnapshotForDirtyTracking()
        isDirty = false
        lastSavedTimestamp = currentTimeMillis()
    }

    /**
     * After a rename, replaces only the leading `name#` prefix of [savedSnapshot] so that
     * dirty tracking still reflects unsaved body/URL/config changes.
     */
    fun reanchorSavedSnapshotAfterRename(oldName: String) {
        val sep = '#'
        val prefixWithSep = "$oldName$sep"
        val largePrefixWithSep = "LARGE#$oldName$sep"
        savedSnapshot = when {
            savedSnapshot.startsWith(prefixWithSep) ->
                "$name$sep${savedSnapshot.removePrefix(prefixWithSep)}"
            savedSnapshot.startsWith(largePrefixWithSep) ->
                "LARGE#$name$sep${savedSnapshot.removePrefix(largePrefixWithSep)}"
            savedSnapshot == oldName ->
                name
            !isDirty ->
                currentSnapshotForDirtyTracking()
            else ->
                savedSnapshot
        }
        recomputeDirty()
    }

    /** Synchronizes HTTP system headers — strictly a no-op for all non-HTTP tab types. */
    fun syncSystemHeaders() {
        (payload as? HttpTabPayload)?.syncSystemHeaders()
    }

    /** Releases all per-tab resources (EditorViewModels, active subscription sessions, in-flight job). */
    fun dispose() {
        currentJob?.cancel()
        currentJob = null
        payload.dispose()
    }

    /** Disposes all cached body EditorViewModels. Call before removing this tab. */
    fun disposeBodyViewModels() {
        payload.dispose()
    }

    // ── Transitional zero-overhead forwarding accessors (delegating strictly to active payload) ──
    // These avoid breaking ~215 call sites mid-migration while allocating ZERO inactive protocol state.

    private val emptyKeyValues: SnapshotStateList<MutableKeyValue> by lazy { mutableStateListOf() }
    private val emptyFormRows: SnapshotStateList<MutableFormDataRow> by lazy { mutableStateListOf() }
    private val emptyBodyContents: SnapshotStateMap<BodyType, String> by lazy { mutableStateMapOf() }
    private val emptyProtoFiles: SnapshotStateList<ProtoFileItemState> by lazy { mutableStateListOf() }
    private val emptyImportPaths: SnapshotStateList<ProtoImportPathState> by lazy { mutableStateListOf() }
    private val emptyWsLogs: SnapshotStateList<WebSocketLogMessage> by lazy { mutableStateListOf() }
    private val emptyGqlVariants: SnapshotStateList<GraphQLBodyVariant> by lazy { mutableStateListOf() }
    private val emptyRmqMessages: SnapshotStateList<RabbitMqDeliveryMessage> by lazy { mutableStateListOf() }
    private val emptyStreamChunks: SnapshotStateList<String> by lazy { mutableStateListOf() }
    private val emptyTestResults: SnapshotStateList<TestResultEntry> by lazy { mutableStateListOf() }
    private val fallbackUndoStack: ArrayDeque<String> by lazy { ArrayDeque(4) }
    private val fallbackInjectedVars: MutableSet<String> by lazy { mutableSetOf() }

    var method: HttpMethodType
        get() = httpPayload?.method ?: HttpMethodType.GET
        set(value) { httpPayload?.method = value }

    var url: String
        get() = (payload as? HasUrl)?.url ?: ""
        set(value) { (payload as? HasUrl)?.url = value }

    val urlUndoStack: ArrayDeque<String>
        get() = (payload as? HasUrl)?.urlUndoStack ?: fallbackUndoStack

    var historyExecutionId: String?
        get() = historyPayload?.executionId
        set(value) {
            if (payload !is HistorySnapshotTabPayload && value != null) payload = HistorySnapshotTabPayload(executionId = value)
            else historyPayload?.executionId = value
        }
    var historySnapshotDetail: ExecutionHistoryDetail?
        get() = historyPayload?.detail
        set(value) { historyPayload?.detail = value }
    var historySnapshotLoading: Boolean
        get() = historyPayload?.isLoading ?: false
        set(value) { historyPayload?.isLoading = value }
    var historySnapshotError: String?
        get() = historyPayload?.error
        set(value) { historyPayload?.error = value }
    var historyExecutedAtEpochMs: Long?
        get() = historyPayload?.executedAtEpochMs
        set(value) { historyPayload?.executedAtEpochMs = value }

    var mockServerId: String?
        get() = mockServerPayload?.mockServerId
        set(value) {
            if (!value.isNullOrBlank()) {
                val existing = mockServerPayload
                if (existing != null) existing.mockServerId = value
                else payload = MockServerTabPayload(mockServerId = value)
            }
        }
    var mockServerProtocol: MockProtocol
        get() = mockServerPayload?.protocol ?: MockProtocol.HTTP
        set(value) { mockServerPayload?.protocol = value }
    var mockServerYamlDraft: String
        get() = mockServerPayload?.yamlDraft ?: ""
        set(value) { mockServerPayload?.yamlDraft = value }
    var mockServerRevisionSynced: Long
        get() = mockServerPayload?.revisionSynced ?: 0L
        set(value) { mockServerPayload?.revisionSynced = value }
    var mockServerSaveAction: (() -> Unit)?
        get() = mockServerPayload?.saveAction
        set(value) { mockServerPayload?.saveAction = value }

    var selectedEditorTab: RequestEditorTab
        get() = when (val p = payload) {
            is HttpTabPayload -> p.selectedTab
            is FolderTabPayload -> when (p.selectedTab) {
                FolderEditorTab.VARIABLES -> RequestEditorTab.VARIABLES
                FolderEditorTab.HEADERS -> RequestEditorTab.HEADERS
                FolderEditorTab.AUTH -> RequestEditorTab.AUTH
                FolderEditorTab.PRE_REQUEST -> RequestEditorTab.PRE_REQUEST
                FolderEditorTab.TESTS -> RequestEditorTab.TESTS
            }
            else -> RequestEditorTab.PARAMS
        }
        set(value) {
            when (val p = payload) {
                is HttpTabPayload -> p.selectedTab = value
                is FolderTabPayload -> p.selectedTab = when (value) {
                    RequestEditorTab.VARIABLES -> FolderEditorTab.VARIABLES
                    RequestEditorTab.HEADERS -> FolderEditorTab.HEADERS
                    RequestEditorTab.AUTH -> FolderEditorTab.AUTH
                    RequestEditorTab.PRE_REQUEST -> FolderEditorTab.PRE_REQUEST
                    RequestEditorTab.TESTS -> FolderEditorTab.TESTS
                    else -> FolderEditorTab.VARIABLES
                }
                else -> Unit
            }
        }

    var selectedCollectionEditorTab: CollectionEditorTab
        get() = collectionPayload?.selectedTab ?: CollectionEditorTab.INFO
        set(value) { collectionPayload?.selectedTab = value }
    var collectionSnapshotProvider: (() -> String)?
        get() = collectionPayload?.snapshotProvider
        set(value) { collectionPayload?.snapshotProvider = value }

    val params: SnapshotStateList<MutableKeyValue> get() = paramsOrNull ?: emptyKeyValues
    val variables: SnapshotStateList<MutableKeyValue> get() = variablesOrNull ?: emptyKeyValues
    val headers: SnapshotStateList<MutableKeyValue> get() = headersOrNull ?: emptyKeyValues

    var bodyType: BodyType
        get() = httpPayload?.body?.bodyType ?: if (payload is GrpcTabPayload) BodyType.JSON else BodyType.NONE
        set(value) { httpPayload?.body?.bodyType = value }
    var lastRawSubtype: BodyType
        get() = httpPayload?.body?.lastRawSubtype ?: BodyType.JSON
        set(value) { httpPayload?.body?.lastRawSubtype = value }
    val bodyContents: SnapshotStateMap<BodyType, String>
        get() = httpPayload?.body?.bodyContents ?: emptyBodyContents
    var bodyContent: String
        get() = httpPayload?.body?.bodyContent ?: grpcPayload?.messageBody ?: ""
        set(value) {
            when (val p = payload) {
                is HttpTabPayload -> p.body.bodyContent = value
                is GrpcTabPayload -> p.messageBody = value
                else -> Unit
            }
        }
    val formRows: SnapshotStateList<MutableFormDataRow>
        get() = httpPayload?.body?.formRows ?: emptyFormRows
    val urlencodedRows: SnapshotStateList<MutableFormDataRow>
        get() = httpPayload?.body?.urlencodedRows ?: emptyFormRows

    var authType: AuthType
        get() = authOrNull?.authType ?: AuthType.NONE
        set(value) { authOrNull?.authType = value }
    var authUsername: String
        get() = authOrNull?.username ?: ""
        set(value) { authOrNull?.username = value }
    var authPassword: String
        get() = authOrNull?.password ?: ""
        set(value) { authOrNull?.password = value }
    var authToken: String
        get() = authOrNull?.token ?: ""
        set(value) { authOrNull?.token = value }
    var authApiKey: String
        get() = authOrNull?.apiKey ?: ""
        set(value) { authOrNull?.apiKey = value }
    var authApiValue: String
        get() = authOrNull?.apiValue ?: ""
        set(value) { authOrNull?.apiValue = value }
    var authApiPlacement: String
        get() = authOrNull?.apiPlacement ?: "header"
        set(value) { authOrNull?.apiPlacement = value }
    var authOAuth2Flow: OAuth2Flow
        get() = authOrNull?.oauth2Flow ?: OAuth2Flow.CLIENT_CREDENTIALS
        set(value) { authOrNull?.oauth2Flow = value }
    var authOAuth2AccessTokenUrl: String
        get() = authOrNull?.oauth2AccessTokenUrl ?: ""
        set(value) { authOrNull?.oauth2AccessTokenUrl = value }
    var authOAuth2RefreshTokenUrl: String
        get() = authOrNull?.oauth2RefreshTokenUrl ?: ""
        set(value) { authOrNull?.oauth2RefreshTokenUrl = value }
    var authOAuth2AuthorizationUrl: String
        get() = authOrNull?.oauth2AuthorizationUrl ?: ""
        set(value) { authOrNull?.oauth2AuthorizationUrl = value }
    var authOAuth2RedirectUri: String
        get() = authOrNull?.oauth2RedirectUri ?: ""
        set(value) { authOrNull?.oauth2RedirectUri = value }
    var authOAuth2Scope: String
        get() = authOrNull?.oauth2Scope ?: ""
        set(value) { authOrNull?.oauth2Scope = value }
    var authOAuth2ClientId: String
        get() = authOrNull?.oauth2ClientId ?: ""
        set(value) { authOrNull?.oauth2ClientId = value }
    var authOAuth2ClientSecret: String
        get() = authOrNull?.oauth2ClientSecret ?: ""
        set(value) { authOrNull?.oauth2ClientSecret = value }
    var authOAuth2CredentialsPlacement: OAuth2CredentialsPlacement
        get() = authOrNull?.oauth2CredentialsPlacement ?: OAuth2CredentialsPlacement.BASIC_AUTH_HEADER
        set(value) { authOrNull?.oauth2CredentialsPlacement = value }
    var authOAuth2Username: String
        get() = authOrNull?.oauth2Username ?: ""
        set(value) { authOrNull?.oauth2Username = value }
    var authOAuth2Password: String
        get() = authOrNull?.oauth2Password ?: ""
        set(value) { authOrNull?.oauth2Password = value }
    var authOAuth2AccessToken: String
        get() = authOrNull?.oauth2AccessToken ?: ""
        set(value) { authOrNull?.oauth2AccessToken = value }
    var authOAuth2RefreshToken: String
        get() = authOrNull?.oauth2RefreshToken ?: ""
        set(value) { authOrNull?.oauth2RefreshToken = value }
    var authOAuth2IdToken: String
        get() = authOrNull?.oauth2IdToken ?: ""
        set(value) { authOrNull?.oauth2IdToken = value }
    var authOAuth2ExpiresAtEpochMs: Long?
        get() = authOrNull?.oauth2ExpiresAtEpochMs
        set(value) { authOrNull?.oauth2ExpiresAtEpochMs = value }
    var authOAuth2IsFetching: Boolean
        get() = authOrNull?.oauth2IsFetching ?: false
        set(value) { authOrNull?.oauth2IsFetching = value }
    var authOAuth2FetchError: String?
        get() = authOrNull?.oauth2FetchError
        set(value) { authOrNull?.oauth2FetchError = value }

    var preRequestScript: String
        get() = scriptsOrNull?.preRequestScript ?: ""
        set(value) { scriptsOrNull?.preRequestScript = value }
    var testScript: String
        get() = scriptsOrNull?.testScript ?: ""
        set(value) { scriptsOrNull?.testScript = value }
    val scriptInjectedVarKeys: MutableSet<String>
        get() = scriptsOrNull?.scriptInjectedVarKeys ?: fallbackInjectedVars

    var collectionSummary: String?
        get() = collectionPayload?.summary
        set(value) { collectionPayload?.summary = value }
    var collectionVersion: String?
        get() = collectionPayload?.version
        set(value) { collectionPayload?.version = value }
    var storageType: StorageType
        get() = collectionPayload?.storageType ?: StorageType.LOCAL
        set(value) { collectionPayload?.storageType = value }
    var gitRemoteUrl: String
        get() = collectionPayload?.gitRemoteUrl ?: ""
        set(value) { collectionPayload?.gitRemoteUrl = value }
    var gitBranch: String
        get() = collectionPayload?.gitBranch ?: "main"
        set(value) { collectionPayload?.gitBranch = value }
    var storageError: String?
        get() = collectionPayload?.storageError
        set(value) { collectionPayload?.storageError = value }
    var isSavingStorage: Boolean
        get() = collectionPayload?.isSavingStorage ?: false
        set(value) { collectionPayload?.isSavingStorage = value }
    val collectionProtoFiles: SnapshotStateList<ProtoFileItemState>
        get() = collectionPayload?.protoFiles ?: emptyProtoFiles
    val collectionImportPaths: SnapshotStateList<ProtoImportPathState>
        get() = collectionPayload?.importPaths ?: emptyImportPaths

    var mcpConfig: McpConnectionConfig
        get() = mcpPayload?.mcpConfig ?: McpConnectionConfig()
        set(value) { mcpPayload?.mcpConfig = value }

    fun mcpClientFingerprint(): String = mcpPayload?.mcpClientFingerprint().orEmpty()

    var protoFilePath: String?
        get() = grpcPayload?.protoFilePath
        set(value) { grpcPayload?.protoFilePath = value }
    var protoFolderPath: String?
        get() = grpcPayload?.protoFolderPath
        set(value) { grpcPayload?.protoFolderPath = value }
    var protoSyncToGit: Boolean
        get() = grpcPayload?.protoSyncToGit ?: false
        set(value) { grpcPayload?.protoSyncToGit = value }
    var grpcMethod: String?
        get() = grpcPayload?.grpcMethod
        set(value) { grpcPayload?.grpcMethod = value }
    var grpcMethodType: String
        get() = grpcPayload?.grpcMethodType ?: "unary"
        set(value) { grpcPayload?.grpcMethodType = value }
    var availableMethods: List<ProtoMethodInfo>
        get() = grpcPayload?.availableMethods ?: emptyList()
        set(value) { grpcPayload?.availableMethods = value }
    var protoLoadError: String?
        get() = grpcPayload?.protoLoadError
        set(value) { grpcPayload?.protoLoadError = value }
    var isProtoLoading: Boolean
        get() = grpcPayload?.isProtoLoading ?: false
        set(value) { grpcPayload?.isProtoLoading = value }
    val grpcMetadata: SnapshotStateList<MutableKeyValue>
        get() = grpcPayload?.metadata ?: emptyKeyValues
    var selectedGrpcTab: GrpcEditorTab
        get() = grpcPayload?.selectedTab ?: GrpcEditorTab.MESSAGE
        set(value) { grpcPayload?.selectedTab = value }
    var grpcMessageBody: String
        get() = grpcPayload?.messageBody ?: ""
        set(value) { grpcPayload?.messageBody = value }

    var selectedWebSocketTab: WebSocketEditorTab
        get() = webSocketPayload?.selectedTab ?: WebSocketEditorTab.MESSAGE
        set(value) { webSocketPayload?.selectedTab = value }
    var webSocketTimeout: String?
        get() = webSocketPayload?.timeout ?: "inherit"
        set(value) { webSocketPayload?.timeout = value }
    var webSocketKeepAliveInterval: String?
        get() = webSocketPayload?.keepAliveInterval ?: "inherit"
        set(value) { webSocketPayload?.keepAliveInterval = value }
    var webSocketDocs: String
        get() = webSocketPayload?.docs ?: ""
        set(value) { webSocketPayload?.docs = value }
    var webSocketConnectionState: ConnectionState
        get() = webSocketPayload?.runtime?.connectionState ?: ConnectionState.DISCONNECTED
        set(value) { webSocketPayload?.runtime?.connectionState = value }
    val webSocketLogMessages: SnapshotStateList<WebSocketLogMessage>
        get() = webSocketPayload?.runtime?.logMessages ?: emptyWsLogs

    var activeWebSocketVariantIndex: Int
        get() = messageVariantsOrNull?.activeVariantIndex ?: 0
        set(value) { messageVariantsOrNull?.activeVariantIndex = value }
    var webSocketMessageFormat: WebSocketMessageType
        get() = messageVariantsOrNull?.messageFormat?.toWebSocketMessageType() ?: WebSocketMessageType.TEXT
        set(value) { messageVariantsOrNull?.messageFormat = value.toMessagePayloadFormat() }
    var webSocketOutgoingPayload: String
        get() = messageVariantsOrNull?.outgoingPayload ?: ""
        set(value) { messageVariantsOrNull?.outgoingPayload = value }
    var webSocketOutgoingMessage: String
        get() = messageVariantsOrNull?.effectivePayload ?: ""
        set(value) { messageVariantsOrNull?.effectivePayload = value }
    var effectiveWebSocketFormat: WebSocketMessageType
        get() = messageVariantsOrNull?.effectiveFormat?.toWebSocketMessageType() ?: WebSocketMessageType.TEXT
        set(value) { messageVariantsOrNull?.effectiveFormat = value.toMessagePayloadFormat() }

    /**
     * Snapshot-backed view of message variants in legacy [WebSocketMessageVariant] format
     * for transitional callers; prefers [messageVariantsOrNull] directly in refactored code.
     */
    val webSocketMessageVariants: MutableList<WebSocketMessageVariant>
        get() {
            val mv = messageVariantsOrNull ?: return mutableListOf()
            return object : AbstractMutableList<WebSocketMessageVariant>() {
                override val size: Int get() = mv.variants.size
                override fun get(index: Int): WebSocketMessageVariant = mv.variants[index].toWebSocketVariant()
                override fun add(index: Int, element: WebSocketMessageVariant) {
                    mv.variants.add(index, io.github.makeforge.clapi.ui.shared.state.tab.MessageVariantEntry.fromWebSocketVariant(element))
                }
                override fun removeAt(index: Int): WebSocketMessageVariant = mv.variants.removeAt(index).toWebSocketVariant()
                override fun set(index: Int, element: WebSocketMessageVariant): WebSocketMessageVariant =
                    mv.variants.set(index, io.github.makeforge.clapi.ui.shared.state.tab.MessageVariantEntry.fromWebSocketVariant(element)).toWebSocketVariant()
            }
        }

    var selectedGraphQLTab: GraphQLEditorTab
        get() = graphQlPayload?.selectedTab ?: GraphQLEditorTab.BODY
        set(value) { graphQlPayload?.selectedTab = value }
    var graphQlMethod: String
        get() = graphQlPayload?.httpMethod ?: "POST"
        set(value) { graphQlPayload?.httpMethod = value }
    var graphQlQuery: String
        get() = graphQlPayload?.query ?: "query {\n  \n}"
        set(value) { graphQlPayload?.query = value }
    var graphQlVariables: String
        get() = graphQlPayload?.variables ?: "{\n  \n}"
        set(value) { graphQlPayload?.variables = value }
    val graphQlVariants: SnapshotStateList<GraphQLBodyVariant>
        get() = graphQlPayload?.variants ?: emptyGqlVariants
    var activeGraphQLVariantIndex: Int
        get() = graphQlPayload?.activeVariantIndex ?: 0
        set(value) { graphQlPayload?.activeVariantIndex = value }
    var graphQlDocs: String
        get() = graphQlPayload?.docs ?: ""
        set(value) { graphQlPayload?.docs = value }
    var graphQlTimeout: String?
        get() = graphQlPayload?.timeout ?: "inherit"
        set(value) { graphQlPayload?.timeout = value }
    var graphQlEncodeUrl: String?
        get() = graphQlPayload?.encodeUrl ?: "inherit"
        set(value) { graphQlPayload?.encodeUrl = value }
    var graphQlFollowRedirects: String?
        get() = graphQlPayload?.followRedirects ?: "inherit"
        set(value) { graphQlPayload?.followRedirects = value }
    var graphQlForwardAuthHeader: String?
        get() = graphQlPayload?.forwardAuthHeader ?: "inherit"
        set(value) { graphQlPayload?.forwardAuthHeader = value }
    var graphQlMaxRedirects: String?
        get() = graphQlPayload?.maxRedirects ?: "inherit"
        set(value) { graphQlPayload?.maxRedirects = value }
    val activeGraphQLVariant: GraphQLBodyVariant?
        get() = graphQlPayload?.activeVariant
    var effectiveGraphQlQuery: String
        get() = graphQlPayload?.effectiveQuery ?: "query {\n  \n}"
        set(value) { graphQlPayload?.effectiveQuery = value }
    var effectiveGraphQlVariables: String
        get() = graphQlPayload?.effectiveVariables ?: "{\n  \n}"
        set(value) { graphQlPayload?.effectiveVariables = value }

    var selectedRabbitMqTab: RabbitMqEditorTab
        get() = rabbitMqPayload?.selectedTab ?: RabbitMqEditorTab.MESSAGE
        set(value) { rabbitMqPayload?.selectedTab = value }
    var rabbitMqMode: RabbitMqOperationMode
        get() = rabbitMqPayload?.mode ?: RabbitMqOperationMode.PUBLISH
        set(value) { rabbitMqPayload?.switchMode(value) }
    var rabbitMqConnection: RabbitMqConnectionConfig
        get() = rabbitMqPayload?.connection ?: RabbitMqConnectionConfig()
        set(value) { rabbitMqPayload?.connection = value }
    var rabbitMqExchange: RabbitMqExchangeConfig
        get() = rabbitMqPayload?.exchange ?: RabbitMqExchangeConfig()
        set(value) { rabbitMqPayload?.exchange = value }
    var rabbitMqQueue: RabbitMqQueueConfig
        get() = rabbitMqPayload?.queue ?: RabbitMqQueueConfig()
        set(value) { rabbitMqPayload?.queue = value }
    var rabbitMqRoutingKey: String
        get() = rabbitMqPayload?.routingKey ?: ""
        set(value) { rabbitMqPayload?.routingKey = value }
    var rabbitMqReplyQueue: String
        get() = rabbitMqPayload?.replyQueue ?: ""
        set(value) { rabbitMqPayload?.replyQueue = value }
    var rabbitMqProperties: AmqpMessageProperties
        get() = rabbitMqPayload?.properties ?: AmqpMessageProperties()
        set(value) { rabbitMqPayload?.properties = value }
    var rabbitMqSettings: RabbitMqRequestSettings
        get() = rabbitMqPayload?.settings ?: RabbitMqRequestSettings()
        set(value) { rabbitMqPayload?.settings = value }
    var rabbitMqDocs: String
        get() = rabbitMqPayload?.docs ?: ""
        set(value) { rabbitMqPayload?.docs = value }
    var rabbitMqConnectionStatus: RabbitMqConnectionStatus
        get() = rabbitMqPayload?.runtime?.connectionStatus ?: RabbitMqConnectionStatus.DISCONNECTED
        set(value) { rabbitMqPayload?.runtime?.connectionStatus = value }
    var rabbitMqError: String?
        get() = rabbitMqPayload?.runtime?.error
        set(value) { rabbitMqPayload?.runtime?.error = value }
    val rabbitMqMessages: SnapshotStateList<RabbitMqDeliveryMessage>
        get() = rabbitMqPayload?.runtime?.messages ?: emptyRmqMessages
    var rabbitMqTimelineFilter: String
        get() = rabbitMqPayload?.runtime?.timelineFilter ?: ""
        set(value) { rabbitMqPayload?.runtime?.timelineFilter = value }
    var rabbitMqLastPublishResult: RabbitMqPublishResult?
        get() = rabbitMqPayload?.runtime?.lastPublishResult
        set(value) { rabbitMqPayload?.runtime?.lastPublishResult = value }
    var rabbitMqLastRpcResult: RabbitMqRpcResult?
        get() = rabbitMqPayload?.runtime?.lastRpcResult
        set(value) { rabbitMqPayload?.runtime?.lastRpcResult = value }
    var rabbitMqIsExecuting: Boolean
        get() = rabbitMqPayload?.runtime?.isExecuting ?: false
        set(value) { rabbitMqPayload?.runtime?.isExecuting = value }
    var rabbitMqActiveSession: RabbitMqSubscriptionSession?
        get() = rabbitMqPayload?.runtime?.activeSession
        set(value) { rabbitMqPayload?.runtime?.activeSession = value }

    var retryEnabled: Boolean
        get() = (payload as? HasRetry)?.retry?.enabled ?: false
        set(value) { (payload as? HasRetry)?.retry?.enabled = value }
    var retryCount: Int
        get() = (payload as? HasRetry)?.retry?.count ?: 1
        set(value) { (payload as? HasRetry)?.retry?.count = value }
    var retryDelayMs: Long
        get() = (payload as? HasRetry)?.retry?.delayMs ?: 250L
        set(value) { (payload as? HasRetry)?.retry?.delayMs = value }

    fun getOrCreateBodyViewModel(
        bodyType: BodyType,
        initialText: String,
        languageMode: LanguageMode,
        allowJson5: Boolean = true,
    ): EditorViewModel = when (val p = payload) {
        is HttpTabPayload -> p.body.getOrCreateBodyViewModel(bodyType, initialText, languageMode, allowJson5)
        is GrpcTabPayload -> p.getOrCreateMessageViewModel(initialText, allowJson5)
        else -> EditorViewModel(initialText, languageMode)
    }

    var response: ResponseDefinition?
        get() = responseStateOrNull?.response
        set(value) { responseStateOrNull?.response = value }
    var responseTab: ResponseTab
        get() = responseStateOrNull?.responseTab ?: ResponseTab.BODY
        set(value) { responseStateOrNull?.responseTab = value }
    var isLoading: Boolean
        get() = responseStateOrNull?.isLoading ?: false
        set(value) { responseStateOrNull?.isLoading = value }
    var lastError: String?
        get() = responseStateOrNull?.lastError
        set(value) { responseStateOrNull?.lastError = value }
    val streamChunks: SnapshotStateList<String>
        get() = responseStateOrNull?.streamChunks ?: emptyStreamChunks
    var liveStreamText: String
        get() = responseStateOrNull?.liveStreamText ?: ""
        set(value) { responseStateOrNull?.liveStreamText = value }
    val testResults: SnapshotStateList<TestResultEntry>
        get() = responseStateOrNull?.testResults ?: rabbitMqPayload?.runtime?.testResults ?: emptyTestResults

    fun appendStreamChunk(rawChunk: String) {
        responseStateOrNull?.appendStreamChunk(rawChunk)
    }

    fun appendWebSocketLogMessage(message: WebSocketLogMessage) {
        webSocketPayload?.runtime?.appendLogMessage(message)
    }

    companion object {
        const val MAX_WEBSOCKET_LOGS = WebSocketRuntimeState.MAX_WEBSOCKET_LOGS
        const val MAX_STREAM_CHUNKS = HttpResponseState.MAX_STREAM_CHUNKS
        const val LARGE_PAYLOAD_THRESHOLD_BYTES = 100_000

        private fun createPayloadForKind(
            kind: RequestKind,
            method: HttpMethodType = HttpMethodType.GET,
            url: String = "",
            collectionSummary: String? = null,
            collectionVersion: String? = null,
        ): TabPayload = when (kind) {
            RequestKind.HTTP -> HttpTabPayload(method = method, url = url)
            RequestKind.GRPC -> GrpcTabPayload(url = url)
            RequestKind.GRAPHQL -> GraphQlTabPayload(url = url)
            RequestKind.WEBSOCKET -> WebSocketTabPayload(url = url)
            RequestKind.RABBITMQ -> RabbitMqTabPayload(url = url)
            RequestKind.MCP -> McpTabPayload(url = url)
            RequestKind.FOLDER -> FolderTabPayload()
            RequestKind.COLLECTION -> CollectionTabPayload(summary = collectionSummary, version = collectionVersion)
        }

        fun http(
            id: String = generateUuid(),
            name: String = "Untitled",
            method: HttpMethodType = HttpMethodType.GET,
            url: String = "",
            collectionName: String? = null,
            collectionId: String? = null,
            folderPath: List<String> = emptyList(),
            requestRef: String? = null,
        ): RequestTabState = RequestTabState(
            id = id, name = name, collectionName = collectionName, collectionId = collectionId,
            folderPath = folderPath, requestRef = requestRef,
            payload = HttpTabPayload(method = method, url = url),
        )

        fun grpc(
            id: String = generateUuid(),
            name: String = "Untitled gRPC",
            url: String = "",
            collectionName: String? = null,
            collectionId: String? = null,
            folderPath: List<String> = emptyList(),
            requestRef: String? = null,
        ): RequestTabState = RequestTabState(
            id = id, name = name, collectionName = collectionName, collectionId = collectionId,
            folderPath = folderPath, requestRef = requestRef,
            payload = GrpcTabPayload(url = url),
        )

        fun graphQl(
            id: String = generateUuid(),
            name: String = "Untitled GraphQL",
            url: String = "https://",
            collectionName: String? = null,
            collectionId: String? = null,
            folderPath: List<String> = emptyList(),
            requestRef: String? = null,
        ): RequestTabState = RequestTabState(
            id = id, name = name, collectionName = collectionName, collectionId = collectionId,
            folderPath = folderPath, requestRef = requestRef,
            payload = GraphQlTabPayload(url = url),
        )

        fun webSocket(
            id: String = generateUuid(),
            name: String = "Untitled WebSocket",
            url: String = "ws://",
            collectionName: String? = null,
            collectionId: String? = null,
            folderPath: List<String> = emptyList(),
            requestRef: String? = null,
        ): RequestTabState = RequestTabState(
            id = id, name = name, collectionName = collectionName, collectionId = collectionId,
            folderPath = folderPath, requestRef = requestRef,
            payload = WebSocketTabPayload(url = url),
        )

        fun rabbitMq(
            id: String = generateUuid(),
            name: String = "Untitled RabbitMQ",
            url: String = "",
            collectionName: String? = null,
            collectionId: String? = null,
            folderPath: List<String> = emptyList(),
            requestRef: String? = null,
        ): RequestTabState = RequestTabState(
            id = id, name = name, collectionName = collectionName, collectionId = collectionId,
            folderPath = folderPath, requestRef = requestRef,
            payload = RabbitMqTabPayload(url = url),
        )

        fun mcp(
            id: String = generateUuid(),
            name: String = "Untitled MCP",
            url: String = "",
            mcpConfig: McpConnectionConfig = McpConnectionConfig(),
            collectionName: String? = null,
            collectionId: String? = null,
            folderPath: List<String> = emptyList(),
            requestRef: String? = null,
        ): RequestTabState = RequestTabState(
            id = id, name = name, collectionName = collectionName, collectionId = collectionId,
            folderPath = folderPath, requestRef = requestRef,
            payload = McpTabPayload(url = url, mcpConfig = mcpConfig),
        )

        fun folder(
            id: String = generateUuid(),
            name: String = "Folder",
            collectionName: String? = null,
            collectionId: String? = null,
            folderPath: List<String> = emptyList(),
        ): RequestTabState = RequestTabState(
            id = id, name = name, collectionName = collectionName, collectionId = collectionId,
            folderPath = folderPath, payload = FolderTabPayload(),
        )

        fun collection(
            id: String = generateUuid(),
            name: String = "Collection",
            collectionName: String? = null,
            collectionId: String? = null,
            summary: String? = null,
            version: String? = null,
        ): RequestTabState = RequestTabState(
            id = id, name = name, collectionName = collectionName, collectionId = collectionId,
            payload = CollectionTabPayload(summary = summary, version = version),
        )

        fun mockServer(
            id: String = generateUuid(),
            name: String = "Mock Server",
            mockServerId: String,
            protocol: MockProtocol = MockProtocol.HTTP,
            yamlDraft: String = "",
            revisionSynced: Long = 0L,
        ): RequestTabState = RequestTabState(
            id = id, name = name,
            payload = MockServerTabPayload(
                mockServerId = mockServerId,
                protocol = protocol,
                yamlDraft = yamlDraft,
                revisionSynced = revisionSynced,
            ),
        )

        fun historySnapshot(
            id: String = generateUuid(),
            name: String = "History",
            executionId: String? = null,
            executedAtEpochMs: Long? = null,
        ): RequestTabState = RequestTabState(
            id = id, name = name,
            payload = HistorySnapshotTabPayload(
                executionId = executionId,
                executedAtEpochMs = executedAtEpochMs,
            ),
        )
    }
}

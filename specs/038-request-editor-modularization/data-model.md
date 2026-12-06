# Data Model: Request Tab State & Editor Modularization

**Feature**: `038-request-editor-modularization`  
**Date**: 2026-12-06

## 1. Universal Tab Shell

### `RequestTabState` (`ui.shared.state`)
Thin observable container representing one open tab in `AppState.openTabs`. Holds only universal metadata, lifecycle/dirty tracking, and the typed `payload`.

| Field / Property | Type | Lifecycle | Notes |
|---|---|---|---|
| `id` | `String` (`mutableStateOf`) | Persisted | Unique tab/request ID (`requestId` alias) |
| `name` | `String` (`mutableStateOf`) | Persisted | Display name in tab bar & sidebar |
| `requestRef` | `String?` (`mutableStateOf`) | Persisted | Stable reference for collection sync |
| `collectionName` | `String?` (`mutableStateOf`) | Persisted | Owning collection name |
| `collectionId` | `String?` (`mutableStateOf`) | Persisted | Owning collection ID |
| `folderPath` | `List<String>` (`mutableStateOf`) | Persisted | Parent folder path |
| `payload` | `TabPayload` (`mutableStateOf`) | Mixed (by subtype) | Exclusive state for this tab's type |
| `kind` | `RequestKind` (derived from `payload`) | Derived | Read-only view for sidebar/export compatibility |
| `isDirty` | `Boolean` (`mutableStateOf`) | Ephemeral | `currentSnapshotForDirtyTracking() != savedSnapshot` |
| `persistenceRevision` | `Long` (`mutableLongStateOf`) | Ephemeral | Monotonically incremented on every edit for debounced autosave |
| `lastSavedTimestamp` | `Long?` (`mutableStateOf`) | Persisted | Epoch ms of last save |
| `savedSnapshot` | `String` (`private mutableStateOf`) | Persisted | Baseline dirty-tracking snapshot |
| `currentJob` | `Job?` | Runtime | Active coroutine job for cancelable execution |

**Key invariants**:
- `markDirty()` increments `persistenceRevision`, computes `isDirty` via `payload.dirtySnapshot(lightweight = payload.estimatedPayloadBytes() > 100_000)`.
- `markSaved()` captures `savedSnapshot = currentSnapshotForDirtyTracking()`, sets `isDirty = false`, updates `lastSavedTimestamp`.
- `reanchorSavedSnapshotAfterRename(oldName)` updates only the leading `$oldName#` prefix of `savedSnapshot` and calls `recomputeDirty()`.
- `dispose()` cancels `currentJob` and delegates to `payload.dispose()`.

---

## 2. Reusable Capability State Slices (`ui.shared.state.tab`)

Composed into only the `TabPayload` subtypes that need them.

### `AuthState`
Replaces the 23 flat `auth*` / `authOAuth2*` fields.
- `authType: AuthType` (default `AuthType.NONE`)
- Basic: `username: String`, `password: String`
- Bearer/JWT: `token: String`
- API Key: `apiKey: String`, `apiValue: String`, `apiPlacement: String` (`"header"` | `"query"`)
- OAuth2 config (persisted & dirty-tracked): `oauth2Flow: OAuth2Flow`, `oauth2AccessTokenUrl`, `oauth2RefreshTokenUrl`, `oauth2AuthorizationUrl`, `oauth2RedirectUri`, `oauth2Scope`, `oauth2ClientId`, `oauth2ClientSecret`, `oauth2CredentialsPlacement: OAuth2CredentialsPlacement`, `oauth2Username`, `oauth2Password`
- OAuth2 runtime (not dirty-tracked): `oauth2AccessToken`, `oauth2RefreshToken`, `oauth2IdToken`, `oauth2ExpiresAtEpochMs: Long?`, `oauth2IsFetching: Boolean`, `oauth2FetchError: String?`
- Methods: `dirtySnapshot(): String`

### `ScriptsState`
- `preRequestScript: String`
- `testScript: String`
- `scriptInjectedVarKeys: MutableSet<String>` (runtime only, not dirty-tracked)
- Methods: `dirtySnapshot(lightweight: Boolean): String`, `estimatedBytes(): Int`

### `HttpBodyState`
- `bodyType: BodyType` (default `BodyType.NONE`)
- `lastRawSubtype: BodyType` (default `BodyType.JSON`)
- `bodyContents: SnapshotStateMap<BodyType, String>`
- `bodyContent: String` (computed getter/setter over `bodyContents[bodyType]`)
- `formRows: SnapshotStateList<MutableFormDataRow>`
- `urlencodedRows: SnapshotStateList<MutableFormDataRow>`
- `private bodyViewModelCache: HashMap<BodyType, EditorViewModel>` + `json5EnabledForCachedJsonVm: Boolean?`
- Methods: `getOrCreateBodyViewModel(...)`, `dispose()`, `estimatedBytes(): Int`, `dirtySnapshot(lightweight: Boolean): String`

### `MessageVariantsState`
Protocol-agnostic message payload + variants slice shared by **WebSocket** and **RabbitMQ** (eliminating RabbitMQ's dependency on `webSocket*` fields).
- `variants: SnapshotStateList<MessageVariantEntry>` (`title: String`, `selected: Boolean`, `format: MessagePayloadFormat`, `data: String`) — mapped cleanly to/from `WebSocketMessageVariant` / `RabbitMqMessageVariant` at the OpenCollection persistence boundary.
- `activeVariantIndex: Int`
- `outgoingPayload: String` (fallback when `variants.isEmpty()`)
- `messageFormat: MessagePayloadFormat` (`TEXT`, `JSON`, `XML`, `BINARY`)
- Computed `activeVariant`, `effectivePayload` (get/set), `effectiveFormat` (get/set)
- Methods: `addVariant(...)`, `renameVariant(index, title)`, `deleteVariant(index)`, `selectVariant(index)`, `estimatedBytes(): Int`, `dirtySnapshot(lightweight: Boolean): String`
- **Validation rules**:
  - `deleteVariant(index)` is a no-op if `variants.size <= 1`; always clamps `activeVariantIndex` to `0..variants.lastIndex` and ensures exactly one `selected = true` entry.
  - `renameVariant(index, title)` ignores blank titles and trims whitespace.

### `HttpResponseState`
Shared execution output state for HTTP, gRPC, GraphQL, and MCP response viewer panels.
- `response: ResponseDefinition?`
- `responseTab: ResponseTab` (default `ResponseTab.BODY`)
- `isLoading: Boolean`
- `lastError: String?`
- `streamChunks: SnapshotStateList<String>` (bounded at `MAX_STREAM_CHUNKS = 5_000`)
- `liveStreamText: String`
- `testResults: SnapshotStateList<TestResultEntry>`
- Methods: `appendStreamChunk(rawChunk: String)`, `clearForNewExecution()`

### `RetryConfigState`
- `enabled: Boolean`, `count: Int`, `delayMs: Long`
- Methods: `dirtySnapshot(): String`

---

## 3. Capability Interfaces (`ui.shared.state.tab`)

Used by cross-cutting infrastructure (variable resolution, inherited auth/headers, `KeyValueEditor`, `AuthEditor`, `ResponseViewer`, `RequestSaver`) without needing concrete subtype checks everywhere:

| Interface | Members | Implemented By |
|---|---|---|
| `HasUrl` | `var url: String`, `val urlUndoStack: ArrayDeque<String>` | HTTP, gRPC, GraphQL, WebSocket, RabbitMQ, MCP |
| `HasHeaders` | `val headers: SnapshotStateList<MutableKeyValue>` | HTTP, GraphQL, WebSocket, RabbitMQ, Folder, Collection |
| `HasParams` | `val params: SnapshotStateList<MutableKeyValue>` | HTTP, GraphQL, MCP |
| `HasVariables` | `val variables: SnapshotStateList<MutableKeyValue>` | WebSocket, Folder, Collection |
| `HasAuth` | `val auth: AuthState` | HTTP, gRPC, GraphQL, WebSocket, RabbitMQ, MCP, Folder, Collection |
| `HasScripts` | `val scripts: ScriptsState` | HTTP, gRPC, GraphQL, WebSocket, RabbitMQ, Folder, Collection |
| `HasResponse` | `val responseState: HttpResponseState` | HTTP, gRPC, GraphQL, MCP |
| `HasMessageVariants` | `val messageVariants: MessageVariantsState` | WebSocket, RabbitMQ |

---

## 4. `sealed interface TabPayload` — The 10 Concrete Tab Payloads

| Concrete Payload | `snapshotTag` | Own Persisted / UI / Runtime State | Composed Slices |
|---|---|---|---|
| `HttpTabPayload` | `"HTTP"` | `method`, `url`, `urlUndoStack`, `params`, `headers` (seeded with HTTP system headers), `retry: RetryConfigState`, `selectedTab: RequestEditorTab` | `body: HttpBodyState`, `auth: AuthState`, `scripts: ScriptsState`, `responseState: HttpResponseState` |
| `GrpcTabPayload` | `"GRPC"` | `url`, `urlUndoStack`, `protoFilePath`, `protoFolderPath`, `protoSyncToGit`, `grpcMethod`, `grpcMethodType`, `availableMethods` (runtime), `protoLoadError` (runtime), `isProtoLoading` (runtime), `metadata: SnapshotStateList<MutableKeyValue>`, `messageBody: String` + single `EditorViewModel` cache, `selectedTab: GrpcEditorTab` | `auth: AuthState`, `scripts: ScriptsState`, `responseState: HttpResponseState` |
| `GraphQlTabPayload` | `"GRAPHQL"` | `url` (default `"https://"`), `urlUndoStack`, `httpMethod` (`"POST"`/`"GET"`), `headers`, `params`, `query`, `variables`, `variants: SnapshotStateList<GraphQLBodyVariant>`, `activeVariantIndex`, `effectiveQuery`, `effectiveVariables`, `docs`, `timeout`, `encodeUrl`, `followRedirects`, `forwardAuthHeader`, `maxRedirects`, `selectedTab: GraphQLEditorTab` | `auth: AuthState`, `scripts: ScriptsState`, `responseState: HttpResponseState` |
| `WebSocketTabPayload` | `"WEBSOCKET"` | `url` (default `"ws://"`), `urlUndoStack`, `headers`, `variables`, `timeout`, `keepAliveInterval`, `docs`, `selectedTab: WebSocketEditorTab`, `runtime: WebSocketRuntimeState` (`connectionState`, `logMessages` bounded at 1,000) | `messageVariants: MessageVariantsState`, `auth: AuthState`, `scripts: ScriptsState` |
| `RabbitMqTabPayload` | `"RABBITMQ"` | `url`, `urlUndoStack`, `mode: RabbitMqOperationMode`, `connection: RabbitMqConnectionConfig`, `exchange: RabbitMqExchangeConfig`, `queue: RabbitMqQueueConfig`, `routingKey`, `replyQueue`, `properties: AmqpMessageProperties`, `settings: RabbitMqRequestSettings`, `headers`, `docs`, `selectedTab: RabbitMqEditorTab`, `runtime: RabbitMqRuntimeState` (`connectionStatus`, `error`, `messages`, `timelineFilter`, `lastPublishResult`, `lastRpcResult`, `isExecuting`, `activeSession`, `testResults`) | `messageVariants: MessageVariantsState`, `auth: AuthState`, `scripts: ScriptsState` |
| `McpTabPayload` | `"MCP"` | `url`, `urlUndoStack`, `params`, `mcpConfig: McpConnectionConfig` (live session lives in `AppState.mcpSessions[tabId]`) | `auth: AuthState`, `responseState: HttpResponseState` |
| `FolderTabPayload` | `"FOLDER"` | `variables`, `headers`, `selectedTab: FolderEditorTab` (dedicated enum: `VARIABLES`, `HEADERS`, `AUTH`, `PRE_REQUEST`, `TESTS` — makes invalid tab states unrepresentable) | `auth: AuthState`, `scripts: ScriptsState` |
| `CollectionTabPayload` | `"COLLECTION"` | `summary`, `version`, `storageType`, `gitRemoteUrl`, `gitBranch`, `storageError` (runtime), `isSavingStorage` (runtime), `protoFiles`, `importPaths`, `variables`, `headers`, `snapshotProvider: (() -> String)?`, `selectedTab: CollectionEditorTab` | `auth: AuthState`, `scripts: ScriptsState` |
| `MockServerTabPayload` | `"MOCK_SERVER"` | `mockServerId`, `protocol: MockProtocol`, `yamlDraft`, `revisionSynced`, `saveAction: (() -> Unit)?` | None |
| `HistorySnapshotTabPayload` | `"HISTORY"` | `executionId`, `detail: ExecutionHistoryDetail?`, `isLoading`, `error`, `executedAtEpochMs` (read-only; never persisted in `TabsRepository`) | None |

---

## 5. State Transitions & Lifecycle Rules

1. **System Headers Rule**:
   - `syncSystemHeaders()` is an operation on `HttpTabPayload` ONLY (called automatically on HTTP body-type switches and initialization). No other payload ever inserts `Content-Type`, `Accept`, or `User-Agent`.
2. **RabbitMQ Mode Transition**:
   - Switching `RabbitMqTabPayload.mode` to `SUBSCRIBE` while `selectedTab` is `MESSAGE` or `HEADERS` transitions `selectedTab` to `AMQP` via an explicit method `RabbitMqTabPayload.setMode(newMode)` (never via a composition-pass mutation).
3. **RabbitMQ Broker URL Sync**:
   - Editing Host/Port/VHost/TLS in `RabbitMqAmqpTab` updates `payload.connection` and `payload.url = formatAmqpUrl(payload.connection)` directly in the event handler, and `RabbitMqConnectionBar` observes `payload.connection` via `LaunchedEffect` rather than mutating state during composition.
4. **Tab Disposal**:
   - `HttpTabPayload.dispose()` disposes all `EditorViewModel` instances in `body.bodyViewModelCache`.
   - `GrpcTabPayload.dispose()` disposes its cached JSON `EditorViewModel`.
   - `RabbitMqTabPayload.dispose()` closes/cancels `runtime.activeSession` if active.
   - `WebSocketTabPayload.dispose()` disconnects any active socket session if still connected (coordinated via `AppState.closeTab`).
5. **Backward-Compatible `TabsRepository` Schema**:
   - Existing top-level keys remain identical for HTTP, gRPC, GraphQL, WebSocket, MCP, Folder, Collection, and Mock Server.
   - New optional JSON key `"rabbitMq"` on `RabbitMqTabPayload` entries stores: `mode`, `connection` (`host`, `port`, `vhost`, `useTls`), `exchange` (`name`, `type`, `durable`, `autoDelete`), `queue` (`name`, `durable`, `exclusive`, `autoDelete`), `routingKey`, `replyQueue`, `properties`, `settings`, `docs`, `messageFormat`, `outgoingPayload`, `variants`.
   - New optional JSON key `"authOAuth2"` on `HasAuth` entries stores OAuth2 configuration fields (`flow`, `accessTokenUrl`, `refreshTokenUrl`, `authorizationUrl`, `redirectUri`, `scope`, `clientId`, `clientSecret`, `credentialsPlacement`, `username`, `password`).

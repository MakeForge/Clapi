# Contract: Tab State & Capability Slices (`ui.shared.state`)

**Feature**: `038-request-editor-modularization`  
**Package**: `io.github.makeforge.clapi.ui.shared.state` & `io.github.makeforge.clapi.ui.shared.state.tab`

## 1. `TabPayload` Sealed Contract

```kotlin
sealed interface TabPayload {
    /** Stable discriminator included in dirty-tracking snapshots (e.g., "HTTP", "RABBITMQ"). */
    val snapshotTag: String

    /** Maps to legacy RequestKind for sidebar/collection/export interoperability. */
    val requestKind: RequestKind

    /**
     * Produces a deterministic string representing all persisted user-editable state
     * owned by this payload. When [lightweight] is true (payload > 100 KB), large body
     * blobs are replaced with length+hash fingerprints while preserving all metadata fields.
     */
    fun dirtySnapshot(lightweight: Boolean = false): String

    /** Estimated total size of large text/binary payloads owned by this tab. */
    fun estimatedPayloadBytes(): Int = 0

    /** Releases non-GC resources (EditorViewModels, active subscription handles). */
    fun dispose() {}
}
```

### Mandatory Exhaustive Consumers
Every one of these boundaries MUST switch exhaustively on `tab.payload` (`when (val p = tab.payload)`) without an `else` catch-all:
1. `WorkspaceTabContent` (`components/editor/WorkspaceTabContent.kt`) — editor rendering & split-pane selection.
2. `TabsRepository.buildSnapshot()` — session tab persistence.
3. `RequestTabState.currentSnapshotForDirtyTracking()` — delegates directly to `payload.dirtySnapshot(...)`.
4. `RequestTabState.dispose()` — delegates directly to `payload.dispose()`.
5. `RequestSaver` / `RequestExecutor` — save and execute dispatch.

## 2. `RequestTabState` Shell Contract

```kotlin
class RequestTabState(
    id: String = generateUuid(),
    name: String = "Untitled",
    collectionName: String? = null,
    collectionId: String? = null,
    folderPath: List<String> = emptyList(),
    requestRef: String? = null,
    payload: TabPayload = HttpTabPayload(),
) {
    // Universal chrome state
    var id: String
    val requestId: String
    var name: String
    var requestRef: String?
    var collectionName: String?
    var collectionId: String?
    var folderPath: List<String>

    // Exclusive per-type payload
    var payload: TabPayload

    // Derived discriminators (for ergonomic checks without boolean flags)
    val kind: RequestKind get() = payload.requestKind
    val isFolderTab: Boolean get() = payload is FolderTabPayload
    val isCollectionTab: Boolean get() = payload is CollectionTabPayload
    val isMockServerTab: Boolean get() = payload is MockServerTabPayload
    val isHistorySnapshotTab: Boolean get() = payload is HistorySnapshotTabPayload

    // Dirty & persistence tracking
    var isDirty: Boolean
    var persistenceRevision: Long // private set
    var lastSavedTimestamp: Long?
    var currentJob: Job?

    fun markDirty()
    fun markSaved()
    fun recomputeDirty()
    fun restoreSavedSnapshot(snapshot: String?, legacyDirtyFlag: Boolean = false)
    fun reanchorSavedSnapshotAfterRename(oldName: String)
    fun currentSnapshotForPersistence(): String
    fun savedSnapshotForPersistence(): String
    fun dispose()
}
```

### Factory Methods for Clean Construction
Provide named factories on `RequestTabState.Companion` so tests and `AppState` construct typed tabs without leaking unrelated parameters:
- `RequestTabState.http(...)`
- `RequestTabState.grpc(...)`
- `RequestTabState.graphQl(...)`
- `RequestTabState.webSocket(...)`
- `RequestTabState.rabbitMq(...)`
- `RequestTabState.mcp(...)`
- `RequestTabState.folder(...)`
- `RequestTabState.collection(...)`
- `RequestTabState.mockServer(...)`
- `RequestTabState.historySnapshot(...)`

## 3. Capability Interface Contracts

```kotlin
interface HasUrl {
    var url: String
    val urlUndoStack: ArrayDeque<String>
}
interface HasHeaders { val headers: SnapshotStateList<MutableKeyValue> }
interface HasParams { val params: SnapshotStateList<MutableKeyValue> }
interface HasVariables { val variables: SnapshotStateList<MutableKeyValue> }
interface HasAuth { val auth: AuthState }
interface HasScripts { val scripts: ScriptsState }
interface HasResponse { val responseState: HttpResponseState }
interface HasMessageVariants { val messageVariants: MessageVariantsState }
```

### Invariants
- `AuthEditor` accepts `auth: AuthState` (plus inheritance context `(state: AppState, tab: RequestTabState)` for `AuthType.INHERIT`), NEVER mutating flat `tab.auth*` properties.
- `BodyEditor` accepts `body: HttpBodyState` + `onBodyTypeChanged: () -> Unit` (for `syncSystemHeaders()`), NEVER reading unrelated protocol fields.
- `PayloadMessagePane` accepts `variantsState: MessageVariantsState`, `testTagPrefix: String`, `onDirty: () -> Unit`, and optional send button config—never importing WebSocket-specific tab fields.
- `HttpTabPayload.syncSystemHeaders()` is the sole place managing `Content-Type`, `Accept`, and `User-Agent` system headers.

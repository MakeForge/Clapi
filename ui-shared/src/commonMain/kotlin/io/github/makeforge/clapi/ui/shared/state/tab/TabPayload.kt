package io.github.makeforge.clapi.ui.shared.state.tab

import androidx.compose.runtime.snapshots.SnapshotStateList
import io.github.makeforge.clapi.core.model.RequestKind
import io.github.makeforge.clapi.ui.shared.state.HeaderKind
import io.github.makeforge.clapi.ui.shared.state.MutableKeyValue

/**
 * Closed per-tab state contract. Every open tab in [io.github.makeforge.clapi.ui.shared.state.RequestTabState]
 * owns exactly one [TabPayload], eliminating unused protocol allocations and enabling
 * compiler-exhaustive handling across UI dispatch, dirty tracking, persistence, and disposal.
 */
sealed interface TabPayload {
    /** Stable discriminator included in dirty-tracking snapshots (e.g. "HTTP", "RABBITMQ"). */
    val snapshotTag: String

    /** Domain request kind for sidebar/collection/export interoperability. */
    val requestKind: RequestKind

    /**
     * Produces a deterministic string representing all persisted user-editable state owned by this
     * payload. When [lightweight] is true (payload > 100 KB), large body blobs are replaced with
     * length+hash fingerprints while preserving all protocol metadata fields.
     */
    fun dirtySnapshot(lightweight: Boolean = false): String

    /** Estimated total size (in chars/bytes) of large text/binary payloads owned by this tab. */
    fun estimatedPayloadBytes(): Int = 0

    /** Releases non-GC resources (e.g. cached EditorViewModels, active subscription sessions). */
    fun dispose() {}
}

// ── Cross-cutting capability interfaces ──────────────────────────────────

interface HasUrl {
    var url: String
    val urlUndoStack: ArrayDeque<String>
}

interface HasHeaders {
    val headers: SnapshotStateList<MutableKeyValue>
}

interface HasParams {
    val params: SnapshotStateList<MutableKeyValue>
}

interface HasVariables {
    val variables: SnapshotStateList<MutableKeyValue>
}

interface HasAuth {
    val auth: AuthState
}

interface HasScripts {
    val scripts: ScriptsState
}

interface HasResponse {
    val responseState: HttpResponseState
}

interface HasMessageVariants {
    val messageVariants: MessageVariantsState
}

interface HasRetry {
    val retry: RetryConfigState
}

// ── Shared snapshot serialization helpers ────────────────────────────────

internal fun snapshotKeyValues(entries: List<MutableKeyValue>): String =
    entries
        .filter { it.kind != HeaderKind.INHERITED }
        .joinToString(";") { entry -> "${entry.key}|${entry.value}|${entry.enabled}|${entry.secret}" }

internal fun snapshotHeaders(entries: List<MutableKeyValue>): String =
    entries
        .filter { it.kind != HeaderKind.INHERITED }
        .joinToString(";") { h -> "${h.key}|${h.value}|${h.enabled}|${h.secret}|${h.kind}|${h.keyLocked}" }

internal fun fingerprintText(value: String, lightweight: Boolean): String =
    if (lightweight) "L:${value.length}:${value.hashCode()}" else value

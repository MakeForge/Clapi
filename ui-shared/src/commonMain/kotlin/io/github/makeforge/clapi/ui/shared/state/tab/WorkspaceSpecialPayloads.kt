package io.github.makeforge.clapi.ui.shared.state.tab

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.makeforge.clapi.core.model.ExecutionHistoryDetail
import io.github.makeforge.clapi.core.model.RequestKind
import io.github.makeforge.clapi.core.model.mockserver.MockProtocol

/**
 * Exclusive per-tab state for Mock Server YAML editor tabs.
 */
class MockServerTabPayload(
    mockServerId: String,
    protocol: MockProtocol = MockProtocol.HTTP,
    yamlDraft: String = "",
    revisionSynced: Long = 0L,
) : TabPayload {

    override val snapshotTag: String = "MOCK_SERVER"
    override val requestKind: RequestKind = RequestKind.HTTP

    var mockServerId by mutableStateOf(mockServerId)
    var protocol by mutableStateOf(protocol)
    var yamlDraft by mutableStateOf(yamlDraft)
    var revisionSynced by mutableLongStateOf(revisionSynced)
    var saveAction: (() -> Unit)? = null

    override fun estimatedPayloadBytes(): Int = yamlDraft.length

    override fun dirtySnapshot(lightweight: Boolean): String = listOf(
        mockServerId,
        protocol.name,
        fingerprintText(yamlDraft, lightweight),
    ).joinToString("#")
}

/**
 * Exclusive per-tab state for read-only Execution History snapshot tabs.
 */
class HistorySnapshotTabPayload(
    executionId: String? = null,
    executedAtEpochMs: Long? = null,
) : TabPayload {

    override val snapshotTag: String = "HISTORY"
    override val requestKind: RequestKind = RequestKind.HTTP

    var executionId by mutableStateOf(executionId)
    var detail by mutableStateOf<ExecutionHistoryDetail?>(null)
    var isLoading by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)
    var executedAtEpochMs by mutableStateOf(executedAtEpochMs)

    override fun dirtySnapshot(lightweight: Boolean): String = executionId.orEmpty()
}

package io.github.makeforge.clapi.core.model.mockserver

import io.github.makeforge.clapi.core.model.storage.StorageExtension
import io.github.makeforge.clapi.core.model.storage.StorageType
import kotlinx.serialization.Serializable

@Serializable
enum class MockServerLifecycleStatus {
    STOPPED,
    STARTING,
    RUNNING,
    STOPPING,
    ERROR,
}

@Serializable
enum class MockValidationSeverity {
    ERROR,
    WARNING,
}

@Serializable
data class MockValidationIssue(
    val path: String = "$",
    val message: String,
    val line: Int? = null,
    val column: Int? = null,
    val severity: MockValidationSeverity = MockValidationSeverity.ERROR,
    val keyword: String? = null,
)

@Serializable
data class MockServerRuntimeState(
    val mockId: String,
    val status: MockServerLifecycleStatus = MockServerLifecycleStatus.STOPPED,
    val boundHost: String? = null,
    val boundPort: Int? = null,
    val endpointUrl: String? = null,
    val lastError: String? = null,
    val validationIssues: List<MockValidationIssue> = emptyList(),
    val hasUnappliedInvalidEdits: Boolean = false,
    val activeRouteCount: Int = 0,
) {
    val isRunning: Boolean
        get() = status == MockServerLifecycleStatus.RUNNING
}

@Serializable
data class MockTrafficEntry(
    val id: String,
    val mockId: String,
    val timestampEpochMs: Long,
    val protocol: MockProtocol = MockProtocol.HTTP,
    val clientAddress: String = "127.0.0.1",
    val method: String,
    val path: String,
    val queryString: String = "",
    val operationLabel: String? = null,
    val requestHeaders: List<MockHeader> = emptyList(),
    val requestBodyPreview: String = "",
    val requestBodyTruncated: Boolean = false,
    val isMatched: Boolean = false,
    val matchedRouteId: String? = null,
    val matchedRoutePattern: String? = null,
    val responseStatus: Int,
    val responseStatusLabel: String? = null,
    val responseHeaders: List<MockHeader> = emptyList(),
    val responseTrailers: List<MockHeader> = emptyList(),
    val responseBodyPreview: String = "",
    val responseBodyTruncated: Boolean = false,
    val durationMs: Long = 0L,
    val warnings: List<String> = emptyList(),
)

@Serializable
data class StoredMockServerRecord(
    val id: String,
    val rawYaml: String,
    val document: MockServerDocument? = null,
    val storage: StorageExtension = StorageExtension(type = StorageType.LOCAL),
    val localPortOverride: Int? = null,
    val localEnvironmentOverride: String? = null,
    val revision: Long = 1L,
) {
    val displayName: String
        get() = document?.info?.name?.takeIf { it.isNotBlank() } ?: "Mock Server"

    val protocol: MockProtocol
        get() = document?.protocol ?: MockProtocol.HTTP

    val totalRuleCount: Int
        get() = when (protocol) {
            MockProtocol.HTTP -> document?.routes?.size ?: 0
            MockProtocol.GRAPHQL -> document?.graphql?.operations?.size ?: 0
            MockProtocol.GRPC -> document?.grpc?.methods?.size ?: 0
        }

    val activeRuleCount: Int
        get() = when (protocol) {
            MockProtocol.HTTP -> document?.routes?.count { it.enabled } ?: 0
            MockProtocol.GRAPHQL -> document?.graphql?.operations?.count { it.enabled } ?: 0
            MockProtocol.GRPC -> document?.grpc?.methods?.count { it.enabled } ?: 0
        }

    val gitRemoteUrl: String
        get() = storage.git?.remoteUrl.orEmpty()

    val gitBranch: String
        get() = storage.git?.branch ?: "main"
}

package io.github.makeforge.clapi.core.model.mockserver

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

const val CLAPI_MOCK_SCHEMA_VERSION = "1.0.0"

@Serializable
enum class MockProtocol(val value: String) {
    @SerialName("http")
    HTTP("http"),

    @SerialName("graphql")
    GRAPHQL("graphql"),

    @SerialName("grpc")
    GRPC("grpc");

    override fun toString(): String = value

    companion object {
        fun fromValue(value: String?): MockProtocol? =
            entries.firstOrNull { it.value.equals(value?.trim(), ignoreCase = true) }
    }
}

val SUPPORTED_MOCK_HTTP_METHODS: Set<String> = setOf(
    "GET", "POST", "PUT", "PATCH", "DELETE", "HEAD", "OPTIONS", "QUERY",
)

val SUPPORTED_GRPC_STATUS_CODES: Set<String> = setOf(
    "OK", "CANCELLED", "UNKNOWN", "INVALID_ARGUMENT", "DEADLINE_EXCEEDED",
    "NOT_FOUND", "ALREADY_EXISTS", "PERMISSION_DENIED", "RESOURCE_EXHAUSTED",
    "FAILED_PRECONDITION", "ABORTED", "OUT_OF_RANGE", "UNIMPLEMENTED",
    "INTERNAL", "UNAVAILABLE", "DATA_LOSS", "UNAUTHENTICATED",
)

@Serializable
data class MockServerInfo(
    val name: String,
    val description: String? = null,
)

@Serializable
data class MockCorsConfig(
    val enabled: Boolean = true,
    val allowOrigin: String = "*",
    val allowMethods: String = "GET, POST, PUT, PATCH, DELETE, HEAD, OPTIONS, QUERY",
    val allowHeaders: String = "*",
    val exposeHeaders: String? = null,
    val maxAgeSeconds: Int? = 600,
)

@Serializable
data class MockServerConfig(
    val host: String = "127.0.0.1",
    val port: Int = 0,
    val basePath: String = "",
    val cors: MockCorsConfig = MockCorsConfig(),
    val environment: String? = null,
)

@Serializable
data class MockVariable(
    val name: String,
    val value: String = "",
    val disabled: Boolean = false,
)

@Serializable
data class MockHeader(
    val name: String,
    val value: String = "",
    val disabled: Boolean = false,
)

@Serializable
data class HttpMockResponse(
    val status: Int = 200,
    val statusText: String? = null,
    val mimeType: String = "application/json",
    val headers: List<MockHeader> = emptyList(),
    val body: String = "",
)

@Serializable
data class HttpMockMatch(
    val headers: Map<String, String> = emptyMap(),
    val query: Map<String, String> = emptyMap(),
    val body: Map<String, JsonElement> = emptyMap(),
    val bodyText: String? = null,
)

@Serializable
data class HttpMockRoute(
    val id: String? = null,
    val name: String? = null,
    val enabled: Boolean = true,
    val method: String = "GET",
    val path: String = "/",
    val match: HttpMockMatch? = null,
    val delayMs: Long = 0L,
    val response: HttpMockResponse = HttpMockResponse(),
)

// ── GraphQL Mock Models ──────────────────────────────────────────────────

@Serializable
data class GraphQlMockMatch(
    val variables: Map<String, JsonElement> = emptyMap(),
    val headers: Map<String, String> = emptyMap(),
)

@Serializable
data class GraphQlMockError(
    val message: String,
    val path: List<String> = emptyList(),
    val extensions: Map<String, JsonElement> = emptyMap(),
)

@Serializable
data class GraphQlMockResponse(
    val status: Int = 200,
    val headers: List<MockHeader> = emptyList(),
    val data: String? = null,
    val errors: List<GraphQlMockError> = emptyList(),
)

@Serializable
data class GraphQlMockOperation(
    val id: String? = null,
    val name: String? = null,
    val enabled: Boolean = true,
    val operationType: String = "query",
    val operationName: String,
    val match: GraphQlMockMatch? = null,
    val delayMs: Long = 0L,
    val response: GraphQlMockResponse = GraphQlMockResponse(),
)

@Serializable
data class GraphQlMockConfig(
    val endpoint: String = "/graphql",
    val schema: String? = null,
    val schemaFile: String? = null,
    val operations: List<GraphQlMockOperation> = emptyList(),
)

// ── gRPC Mock Models ─────────────────────────────────────────────────────

@Serializable
data class InlineProtoFile(
    val name: String,
    val content: String,
)

@Serializable
data class GrpcMockMatch(
    val body: Map<String, JsonElement> = emptyMap(),
    val metadata: Map<String, String> = emptyMap(),
)

@Serializable
data class GrpcMockResponse(
    val status: String = "OK",
    val statusMessage: String? = null,
    val headers: List<MockHeader> = emptyList(),
    val trailers: List<MockHeader> = emptyList(),
    val body: String = "{}",
)

@Serializable
data class GrpcMockMethod(
    val id: String? = null,
    val name: String? = null,
    val enabled: Boolean = true,
    val service: String,
    val method: String,
    val match: GrpcMockMatch? = null,
    val delayMs: Long = 0L,
    val response: GrpcMockResponse = GrpcMockResponse(),
)

@Serializable
data class GrpcMockConfig(
    val protoFiles: List<String> = emptyList(),
    val importPaths: List<String> = emptyList(),
    val inlineProtos: List<InlineProtoFile> = emptyList(),
    val reflectionEnabled: Boolean = true,
    val methods: List<GrpcMockMethod> = emptyList(),
)

// ── Root Document ────────────────────────────────────────────────────────

@Serializable
data class MockServerDocument(
    val clapiMock: String = CLAPI_MOCK_SCHEMA_VERSION,
    val protocol: MockProtocol = MockProtocol.HTTP,
    val info: MockServerInfo,
    val server: MockServerConfig = MockServerConfig(),
    val variables: List<MockVariable> = emptyList(),
    val routes: List<HttpMockRoute> = emptyList(),
    val graphql: GraphQlMockConfig? = null,
    val grpc: GrpcMockConfig? = null,
    val extensions: Map<String, JsonElement> = emptyMap(),
)

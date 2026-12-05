package io.github.makeforge.clapi.core.model.mockserver

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

const val CLAPI_MOCK_SCHEMA_VERSION = "1.0.0"

@Serializable
enum class MockProtocol(val value: String) {
    @SerialName("http")
    HTTP("http");

    override fun toString(): String = value

    companion object {
        fun fromValue(value: String?): MockProtocol? =
            entries.firstOrNull { it.value.equals(value?.trim(), ignoreCase = true) }
    }
}

val SUPPORTED_MOCK_HTTP_METHODS: Set<String> = setOf(
    "GET", "POST", "PUT", "PATCH", "DELETE", "HEAD", "OPTIONS", "QUERY",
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
data class HttpMockRoute(
    val id: String? = null,
    val name: String? = null,
    val enabled: Boolean = true,
    val method: String = "GET",
    val path: String = "/",
    val delayMs: Long = 0L,
    val response: HttpMockResponse = HttpMockResponse(),
)

@Serializable
data class MockServerDocument(
    val clapiMock: String = CLAPI_MOCK_SCHEMA_VERSION,
    val protocol: MockProtocol = MockProtocol.HTTP,
    val info: MockServerInfo,
    val server: MockServerConfig = MockServerConfig(),
    val variables: List<MockVariable> = emptyList(),
    val routes: List<HttpMockRoute> = emptyList(),
    val extensions: Map<String, JsonElement> = emptyMap(),
)

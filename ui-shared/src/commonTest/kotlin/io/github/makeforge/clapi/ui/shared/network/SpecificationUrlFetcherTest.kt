// Modified by MakeForge (2026)
package io.github.makeforge.clapi.ui.shared.network

import io.github.makeforge.clapi.core.model.HttpMethodType
import io.github.makeforge.clapi.core.model.RequestDefinition
import io.github.makeforge.clapi.core.model.ResponseDefinition
import io.github.makeforge.clapi.core.model.ResponseMetrics
import io.github.makeforge.clapi.core.model.importers.ImportSourceState
import io.github.makeforge.clapi.core.model.importers.ImportSourceType
import io.github.makeforge.clapi.core.network.ApiClient
import io.github.makeforge.clapi.core.network.NetworkError
import io.github.makeforge.clapi.core.network.NetworkEvent
import io.github.makeforge.clapi.core.network.NetworkLogger
import io.github.makeforge.clapi.ui.shared.state.AppSettings
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SpecificationUrlFetcherTest {

    private val noopLogger = object : NetworkLogger {
        override fun debug(message: String) = Unit
        override fun info(message: String) = Unit
        override fun error(message: String, throwable: Throwable?) = Unit
    }

    private fun testResponse(
        requestId: String,
        statusCode: Int,
        statusText: String,
        bodyText: String,
    ) = ResponseDefinition(
        requestId = requestId,
        statusCode = statusCode,
        statusText = statusText,
        headers = emptyList(),
        cookies = emptyList(),
        bodyText = bodyText,
        contentType = "application/yaml",
        executedAtEpochMillis = 0L,
        metrics = ResponseMetrics(
            statusCode = statusCode,
            responseTimeMs = 12L,
            responseSizeBytes = bodyText.length.toLong(),
        ),
    )

    @Test
    fun validateUrl_acceptsValidHttpAndHttpsUrls() {
        assertEquals(
            "https://api.example.com/v1/openapi.yaml?raw=1",
            SpecificationUrlFetcher.validateUrl("  https://api.example.com/v1/openapi.yaml?raw=1  ").getOrThrow(),
        )
        assertEquals(
            "http://localhost:8080/openapi.json",
            SpecificationUrlFetcher.validateUrl("http://localhost:8080/openapi.json").getOrThrow(),
        )
        assertEquals(
            "http://[::1]:8080/openapi.yaml",
            SpecificationUrlFetcher.validateUrl("http://[::1]:8080/openapi.yaml").getOrThrow(),
        )
    }

    @Test
    fun validateUrl_rejectsBlankAndUnsupportedSchemes() {
        assertTrue(SpecificationUrlFetcher.validateUrl("").isFailure)
        assertTrue(SpecificationUrlFetcher.validateUrl("   ").isFailure)
        assertTrue(SpecificationUrlFetcher.validateUrl("example.com/openapi.yaml").isFailure)
        assertTrue(SpecificationUrlFetcher.validateUrl("ftp://example.com/openapi.yaml").isFailure)
        assertTrue(SpecificationUrlFetcher.validateUrl("file:///etc/passwd").isFailure)
        assertTrue(SpecificationUrlFetcher.validateUrl("https://example.com/my spec.yaml").isFailure)
        assertTrue(SpecificationUrlFetcher.validateUrl("https://").isFailure)
        assertTrue(SpecificationUrlFetcher.validateUrl("https:///openapi.yaml").isFailure)
        assertTrue(SpecificationUrlFetcher.validateUrl("https://:8080/openapi.yaml").isFailure)
    }

    @Test
    fun importSourceState_urlModeValidity() {
        assertFalse(ImportSourceState(type = ImportSourceType.URL).isValidScanSource)
        assertFalse(ImportSourceState(type = ImportSourceType.URL, sourceUrl = "   ").isValidScanSource)
        assertTrue(
            ImportSourceState(
                type = ImportSourceType.URL,
                sourceUrl = "https://example.com/spec.yaml",
            ).isValidScanSource,
        )
    }

    @Test
    fun fetch_downloadsContentWithGetAndNoVariableLayers() = runTest {
        var capturedRequest: RequestDefinition? = null
        var capturedLayers: List<Map<String, String>>? = null
        var closed = false

        val fakeClient = object : ApiClient {
            override fun execute(
                request: RequestDefinition,
                variableLayers: List<Map<String, String>>,
            ): Flow<NetworkEvent> = flow {
                capturedRequest = request
                capturedLayers = variableLayers
                emit(NetworkEvent.Success(testResponse(request.id, 200, "OK", "openapi: 3.0.3")))
            }

            override fun close() {
                closed = true
            }
        }

        val result = SpecificationUrlFetcher.fetch(
            rawUrl = "  https://example.com/openapi.yaml ",
            settings = AppSettings(),
            logger = noopLogger,
            clientFactory = { _, _, _ -> fakeClient },
        )

        assertTrue(result.isSuccess)
        assertEquals("openapi: 3.0.3", result.getOrThrow())
        assertEquals(HttpMethodType.GET, capturedRequest?.method)
        assertEquals("https://example.com/openapi.yaml", capturedRequest?.url)
        assertTrue(capturedRequest?.headers?.any { it.key == "Accept" && it.enabled } == true)
        assertEquals(emptyList(), capturedLayers)
        assertTrue(closed)
    }

    @Test
    fun fetch_failsOnNon2xxHttpStatus() = runTest {
        var closed = false
        val fakeClient = object : ApiClient {
            override fun execute(
                request: RequestDefinition,
                variableLayers: List<Map<String, String>>,
            ): Flow<NetworkEvent> = flow {
                emit(NetworkEvent.Success(testResponse(request.id, 404, "Not Found", "missing")))
            }

            override fun close() {
                closed = true
            }
        }

        val result = SpecificationUrlFetcher.fetch(
            rawUrl = "https://example.com/missing.yaml",
            settings = AppSettings(),
            logger = noopLogger,
            clientFactory = { _, _, _ -> fakeClient },
        )

        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull()?.message?.contains("HTTP 404") == true)
        assertTrue(closed)
    }

    @Test
    fun fetch_failsOnBlankResponseBody() = runTest {
        val fakeClient = object : ApiClient {
            override fun execute(
                request: RequestDefinition,
                variableLayers: List<Map<String, String>>,
            ): Flow<NetworkEvent> = flow {
                emit(NetworkEvent.Success(testResponse(request.id, 200, "OK", "   \n  ")))
            }
        }

        val result = SpecificationUrlFetcher.fetch(
            rawUrl = "https://example.com/empty.yaml",
            settings = AppSettings(),
            logger = noopLogger,
            clientFactory = { _, _, _ -> fakeClient },
        )

        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull()?.message?.contains("empty", ignoreCase = true) == true)
    }

    @Test
    fun fetch_failsOnNetworkFailureEvent() = runTest {
        val fakeClient = object : ApiClient {
            override fun execute(
                request: RequestDefinition,
                variableLayers: List<Map<String, String>>,
            ): Flow<NetworkEvent> = flow {
                emit(
                    NetworkEvent.Failure(
                        NetworkError(
                            requestId = request.id,
                            message = "Connection refused",
                        )
                    )
                )
            }
        }

        val result = SpecificationUrlFetcher.fetch(
            rawUrl = "https://unreachable.invalid/spec.yaml",
            settings = AppSettings(),
            logger = noopLogger,
            clientFactory = { _, _, _ -> fakeClient },
        )

        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull()?.message?.contains("Connection refused") == true)
    }
}

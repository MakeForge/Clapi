// Modified by MakeForge (2026)
package io.github.makeforge.clapi.ui.shared.network

import io.github.makeforge.clapi.core.model.HttpMethodType
import io.github.makeforge.clapi.core.model.KeyValueEntry
import io.github.makeforge.clapi.core.model.RequestDefinition
import io.github.makeforge.clapi.core.network.ApiClient
import io.github.makeforge.clapi.core.network.NetworkEvent
import io.github.makeforge.clapi.core.network.NetworkLogger
import io.github.makeforge.clapi.core.network.RetryPolicy
import io.github.makeforge.clapi.ui.shared.state.AppSettings
import io.ktor.http.URLProtocol
import io.ktor.http.Url
import kotlinx.coroutines.CancellationException

/**
 * Exception thrown when validating or downloading an import specification from a URL fails.
 */
class ImportUrlFetchException(
    message: String,
    cause: Throwable? = null,
) : Exception(message, cause)

/**
 * Validates HTTP(S) URLs and downloads remote API specification / collection payloads
 * using the application's configured [NetworkClientFactory] (respecting proxy, redirects,
 * and timeout settings without resolving environment variables).
 */
object SpecificationUrlFetcher {

    internal const val MAX_DOWNLOAD_CHARS: Int = 25 * 1024 * 1024

    private const val ACCEPT_HEADER_VALUE =
        "application/yaml, application/x-yaml, text/yaml, application/json, text/plain, */*"

    /**
     * Validates and normalizes [rawUrl], ensuring it is a well-formed HTTP or HTTPS URL
     * with a non-blank host and no embedded whitespace.
     */
    fun validateUrl(rawUrl: String): Result<String> {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty()) {
            return Result.failure(ImportUrlFetchException("Please enter a URL to import."))
        }
        if (trimmed.any { it.isWhitespace() }) {
            return Result.failure(ImportUrlFetchException("Invalid URL: URL must not contain whitespace."))
        }
        val hasHttpScheme = trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true)
        if (!hasHttpScheme) {
            return Result.failure(
                ImportUrlFetchException("Invalid URL: URL must start with http:// or https://.")
            )
        }

        val afterScheme = trimmed.substringAfter("://")
        val authority = afterScheme
            .substringBefore('/')
            .substringBefore('?')
            .substringBefore('#')
        val hostPort = authority.substringAfterLast('@')
        val rawHost = if (hostPort.startsWith("[")) {
            hostPort.substringBefore(']', missingDelimiterValue = "").removePrefix("[")
        } else {
            hostPort.substringBefore(':')
        }
        if (rawHost.isBlank()) {
            return Result.failure(
                ImportUrlFetchException("Invalid URL: missing host name.")
            )
        }

        val parsed = runCatching { Url(trimmed) }.getOrElse { error ->
            return Result.failure(
                ImportUrlFetchException("Invalid URL: ${error.message ?: "malformed address"}", error)
            )
        }
        val isSupportedProtocol = parsed.protocol == URLProtocol.HTTP || parsed.protocol == URLProtocol.HTTPS
        if (!isSupportedProtocol || parsed.host.isBlank()) {
            return Result.failure(
                ImportUrlFetchException("Invalid URL: missing host name.")
            )
        }

        return Result.success(trimmed)
    }

    /**
     * Downloads the raw specification text from [rawUrl] using [settings] and [logger].
     *
     * Environment variables are intentionally NOT interpolated into the URL or headers to
     * avoid leaking secrets when importing third-party URLs.
     */
    suspend fun fetch(
        rawUrl: String,
        settings: AppSettings,
        logger: NetworkLogger,
        clientFactory: (AppSettings, NetworkLogger, RetryPolicy) -> ApiClient = { s, l, r ->
            NetworkClientFactory.build(settings = s, logger = l, retryPolicy = r)
        },
    ): Result<String> {
        val normalizedUrl = validateUrl(rawUrl).getOrElse { return Result.failure(it) }

        val request = RequestDefinition(
            id = "import-url-download",
            name = "Import from URL",
            method = HttpMethodType.GET,
            url = normalizedUrl,
            headers = listOf(
                KeyValueEntry(key = "Accept", value = ACCEPT_HEADER_VALUE, enabled = true),
            ),
            createdAtEpochMillis = 0L,
            updatedAtEpochMillis = 0L,
        )

        val client = try {
            clientFactory(settings, logger, RetryPolicy(maxAttempts = 1))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            return Result.failure(
                ImportUrlFetchException("Failed to initialize HTTP client: ${e.message ?: "unknown error"}", e)
            )
        }

        return try {
            var downloadResult: Result<String>? = null
            client.execute(request = request, variableLayers = emptyList()).collect { event ->
                when (event) {
                    is NetworkEvent.Success -> {
                        val response = event.response
                        if (response.statusCode !in 200..299) {
                            val statusDetail = buildString {
                                append("HTTP ")
                                append(response.statusCode)
                                if (response.statusText.isNotBlank()) {
                                    append(' ')
                                    append(response.statusText.trim())
                                }
                            }
                            downloadResult = Result.failure(
                                ImportUrlFetchException("Failed to download URL ($statusDetail).")
                            )
                        } else if (response.bodyText.isBlank()) {
                            downloadResult = Result.failure(
                                ImportUrlFetchException("Downloaded response from URL is empty.")
                            )
                        } else if (response.bodyText.length > MAX_DOWNLOAD_CHARS) {
                            downloadResult = Result.failure(
                                ImportUrlFetchException("Downloaded response exceeds the 25 MB import size limit.")
                            )
                        } else {
                            downloadResult = Result.success(response.bodyText)
                        }
                    }

                    is NetworkEvent.Failure -> {
                        val detail = event.error.message.ifBlank { "network request failed" }
                        downloadResult = Result.failure(
                            ImportUrlFetchException("Failed to download URL: $detail", event.error.cause)
                        )
                    }

                    else -> Unit
                }
            }
            downloadResult ?: Result.failure(
                ImportUrlFetchException("Failed to download URL: no response received.")
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Result.failure(
                ImportUrlFetchException("Failed to download URL: ${e.message ?: "unknown error"}", e)
            )
        } finally {
            runCatching { client.close() }
        }
    }
}

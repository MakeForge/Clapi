package io.github.makeforge.clapi.mock.server

import io.github.makeforge.clapi.core.model.mockserver.MockProtocol

/**
 * Unified lifecycle contract for embedded local mock servers across HTTP, GraphQL, and gRPC.
 */
interface MockServerHost {
    val mockId: String
    val protocol: MockProtocol
    val host: String
    val requestedPort: Int
    val actualPort: Int
    val isRunning: Boolean
    val endpointUrl: String

    fun start()
    fun stop(gracePeriodMillis: Long = 100, timeoutMillis: Long = 500)
}

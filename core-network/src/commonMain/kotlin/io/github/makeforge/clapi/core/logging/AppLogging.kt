package io.github.makeforge.clapi.core.logging

import io.github.oshai.kotlinlogging.KLogger
import io.github.oshai.kotlinlogging.KMarkerFactory
import io.github.oshai.kotlinlogging.KotlinLogging
import io.github.oshai.kotlinlogging.Marker

/**
 * Common logging facade for Clapi components and modules.
 * Delegates to kotlin-logging (and SLF4J / Tinylog on JVM desktop).
 */
object AppLogging {
    /** Tinylog / SLF4J marker tag isolating MCP server logs to their own file and UI tab. */
    const val MCP_SERVER_TAG: String = "MCP_SERVER"

    val mcpServerMarker: Marker = KMarkerFactory.getMarker(MCP_SERVER_TAG)

    fun logger(name: String): KLogger = KotlinLogging.logger(name)
    inline fun <reified T : Any> logger(): KLogger = KotlinLogging.logger(T::class.simpleName ?: "App")
}

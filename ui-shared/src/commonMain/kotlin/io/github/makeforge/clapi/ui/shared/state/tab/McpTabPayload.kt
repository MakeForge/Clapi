package io.github.makeforge.clapi.ui.shared.state.tab

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.makeforge.clapi.core.model.McpConnectionConfig
import io.github.makeforge.clapi.core.model.RequestKind
import io.github.makeforge.clapi.ui.shared.state.MutableKeyValue
import io.github.makeforge.clapi.ui.shared.state.normalizeApiKeyPlacement

/**
 * Exclusive per-tab state for MCP requests (`RequestKind.MCP`).
 * Live MCP session state is maintained separately in `AppState.mcpSessions`.
 * Does NOT seed HTTP system headers.
 */
class McpTabPayload(
    url: String = "",
    mcpConfig: McpConnectionConfig = McpConnectionConfig(),
) : TabPayload, HasUrl, HasParams, HasAuth, HasResponse {

    override val snapshotTag: String = "MCP"
    override val requestKind: RequestKind = RequestKind.MCP

    override var url by mutableStateOf(url)
    override val urlUndoStack: ArrayDeque<String> = ArrayDeque(32)

    var mcpConfig by mutableStateOf(mcpConfig)
    override val params = mutableStateListOf<MutableKeyValue>()
    override val auth = AuthState()
    override val responseState = HttpResponseState()

    /** Compact fingerprint of Client-tab MCP settings for dirty tracking and auto-save. */
    fun mcpClientFingerprint(): String {
        val headers = mcpConfig.headers.joinToString(";") {
            "${it.key}|${it.value}|${it.enabled}|${it.secret}"
        }
        val authParams = mcpConfig.auth.params.entries.sortedBy { it.key }
            .joinToString(";") { "${it.key}=${it.value}" }
        val oauth = mcpConfig.oauth?.let {
            listOf(
                it.authServerUrl, it.clientId, it.clientSecret, it.scopes.joinToString(","),
                it.redirectPort, it.redirectUri, it.useDcr, it.useDiscovery, it.grantType,
                it.accessToken, it.refreshToken, it.tokenType, it.expiresAtEpochMillis, it.resource,
            ).joinToString("|")
        }.orEmpty()
        val args = mcpConfig.args.joinToString("\u001f")
        val env = mcpConfig.env.entries.sortedBy { it.key }.joinToString(";") { "${it.key}=${it.value}" }
        val roots = mcpConfig.roots.joinToString(";") { "${it.uri}|${it.name.orEmpty()}" }
        return listOf(
            mcpConfig.url,
            mcpConfig.transport.name,
            mcpConfig.httpMode.name,
            mcpConfig.command,
            args,
            env,
            mcpConfig.workingDir.orEmpty(),
            headers,
            mcpConfig.auth.type.name,
            normalizeApiKeyPlacement(mcpConfig.auth.placement ?: mcpConfig.auth.params["placement"]),
            authParams,
            oauth,
            mcpConfig.samplingMode.name,
            mcpConfig.samplingForwardUrl.orEmpty(),
            mcpConfig.samplingForwardToken.orEmpty(),
            mcpConfig.samplingMaxTokens?.toString().orEmpty(),
            mcpConfig.autoRespondElicitation.toString(),
            roots,
        ).joinToString("#")
    }

    override fun dirtySnapshot(lightweight: Boolean): String = listOf(
        url,
        snapshotKeyValues(params),
        auth.dirtySnapshot(),
        mcpClientFingerprint(),
    ).joinToString("#")
}

package io.github.makeforge.clapi.ui.shared.platform

/**
 * Centralized helper for building Clapi documentation URLs.
 *
 * - Production base URL: [PRODUCTION_BASE_URL] (`https://makeforge.github.io/Clapi-Desktop`)
 * - Local development (`jvmDev`) base URL: [LOCAL_DEV_BASE_URL] (`http://localhost:5173`)
 */
object DocsLinks {
    const val PRODUCTION_BASE_URL: String = "https://makeforge.github.io/Clapi-Desktop"
    const val LOCAL_DEV_BASE_URL: String = "http://localhost:5173"

    /**
     * Resolves the active documentation base URL based on explicit override or runtime mode.
     */
    val baseUrl: String
        get() {
            val override = platformDocsBaseUrlOverride()?.trim()?.trimEnd('/')
            if (!override.isNullOrEmpty()) return override
            return if (isLocalDevMode()) LOCAL_DEV_BASE_URL else PRODUCTION_BASE_URL
        }

    /**
     * Builds a full documentation URL for [path] against [base] (defaults to [baseUrl]).
     */
    fun url(path: String, base: String = baseUrl): String {
        val cleanBase = base.trim().trimEnd('/')
        val cleanPath = path.trim().trimStart('/')
        return if (cleanPath.isEmpty()) cleanBase else "$cleanBase/$cleanPath"
    }

    /** Workspaces & Collections documentation page. */
    val collections: String
        get() = url("/organization/workspace/collections")

    /** Folders and Request Defaults documentation page. */
    val folders: String
        get() = url("/organization/workspace/request-defaults")

    /** Protobuf Settings documentation page. */
    val protobufSettings: String
        get() = url("/organization/workspace/protobuf-settings")

    /** Git Sync Overview documentation page. */
    val gitSync: String
        get() = url("/organization/collaboration/git-sync-overview")

    /** Git Operations documentation page. */
    val gitOperations: String
        get() = url("/organization/collaboration/git-operations")

    /** Dedicated documentation subpage for Built-in & User-Defined Dynamic Variables. */
    val dynamicVariables: String
        get() = url("/organization/environments/dynamic-variables")

    /** Variable Scopes & Syntax documentation page. */
    val variables: String
        get() = url("/organization/environments/variables")

    /** Environments documentation page. */
    val environments: String
        get() = url("/organization/environments/environments")

    /** Secret Managers documentation page. */
    val secretManagers: String
        get() = url("/organization/environments/secret-managers")

    /** HTTP Requests documentation page. */
    val http: String
        get() = url("/protocols/http/")

    /** GraphQL Requests documentation page. */
    val graphql: String
        get() = url("/protocols/graphql/")

    /** gRPC Requests documentation page. */
    val grpc: String
        get() = url("/protocols/grpc/")

    /** WebSocket Requests documentation page. */
    val websocket: String
        get() = url("/protocols/websocket/")

    val rabbitmq: String
        get() = url("/protocols/rabbitmq/")

    /** MCP (Model Context Protocol) client documentation page. */
    val mcp: String
        get() = url("/protocols/mcp/")

    /** Embedded & CLI MCP Server documentation page. */
    val mcpServer: String
        get() = url("/automation/mcp-server/")

    /** Local Mock Servers overview documentation page. */
    val mockServers: String
        get() = url("/automation/mock-servers/")

    /** HTTP Mock Server documentation page. */
    val mockServersHttp: String
        get() = url("/automation/mock-servers/http")

    /** Mock Servers YAML Schema Reference documentation page. */
    val mockServersYaml: String
        get() = url("/automation/mock-servers/yaml-reference")

    /** GraphQL Mock Server documentation page. */
    val mockServersGraphql: String
        get() = url("/automation/mock-servers/graphql")

    /** gRPC Mock Server documentation page. */
    val mockServersGrpc: String
        get() = url("/automation/mock-servers/grpc")

    /** Mock Servers MCP Automation documentation page. */
    val mockServersMcp: String
        get() = url("/automation/mcp-server/tools")

    /** Realtime Streaming documentation page. */
    val realtime: String
        get() = url("/protocols/realtime/")

    /** Scripting Engine Architecture documentation page. */
    val scriptingArchitecture: String
        get() = url("/automation/engine-architecture")

    /** Pre-Request Scripting documentation page. */
    val preRequestScripting: String
        get() = url("/automation/pre-request")

    /** Post-Response Assertions documentation page. */
    val postResponseTests: String
        get() = url("/automation/post-response-tests")

    /** Scripting API Reference documentation page. */
    val scriptingApiReference: String
        get() = url("/automation/api-reference")

    /** Keyboard Shortcuts reference page. */
    val shortcuts: String
        get() = url("/settings/shortcuts")

    /** Application Settings reference page. */
    val settings: String
        get() = url("/settings/settings")

    /** Network & Proxy section of the Application Settings documentation page. */
    val settingsNetworkProxy: String
        get() = url("/settings/settings#_2-network-proxy")

    /** Import documentation page. */
    val importDocs: String
        get() = url("/settings/import-export/import")

    /** Export documentation page. */
    val exportDocs: String
        get() = url("/settings/import-export/export")

    /** Zero-Telemetry documentation page. */
    val zeroTelemetry: String
        get() = url("/settings/about/zero-telemetry")

    /** Encrypted Credentials (KSafe) documentation page. */
    val ksafeEncryption: String
        get() = url("/settings/about/encrypted-credentials")

    /** Techstack documentation page. */
    val techstack: String
        get() = url("/settings/about/techstack")

    /** SBOM & Vulnerabilities documentation page. */
    val sbomVulnerabilities: String
        get() = url("/settings/about/sbom-vulnerabilities")
}

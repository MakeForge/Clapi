---
title: MCP Server Overview & Setup
description: Connect AI coding assistants to Clapi via the built-in Model Context Protocol (MCP) Server over Headless CLI Stdio or Embedded Desktop HTTP with zero-exfiltration secret sanitization.
---

# Clapi Model Context Protocol (MCP) Server

<p class="badges">
  <span class="badge badge-protocol">MCP 2025-06-18</span>
  <span class="badge badge-security">Loopback Enforced</span>
  <span class="badge badge-security">SecretSanitizer</span>
</p>

Clapi includes a built-in **Model Context Protocol (MCP) Server** (`2025-06-18` Streamable HTTP & Stdio, plus `2024-11-05` Legacy SSE) that allows AI coding assistants (such as Claude Code, Claude Desktop, Cursor, Windsurf, and custom MCP agents) to browse collections, author multi-protocol requests (HTTP, gRPC, GraphQL, WebSocket, RabbitMQ), manage environments and typed variables, execute API calls and test suites, inspect execution history, create and hot-reload local **HTTP, GraphQL, and gRPC Mock Servers**, and import/export specifications—all protected by a **Zero-Exfiltration Secret Sanitization Pipeline**.

- **[MCP Resources](/automation/mcp-server/resources)** — Read-only `clapi://` URIs for workspace trees, requests, environments, execution history, logs, and mock servers.
- **[MCP Tools](/automation/mcp-server/tools)** — Actionable `clapi_*` tools for authoring requests, running test suites, syncing Git, and automating HTTP/GraphQL/gRPC mock servers.

## 1. Operating Modes

### A. Headless CLI Mode (`--mcp` over Stdio)

Use headless mode when connecting terminal-based or editor-spawned MCP clients directly to your Clapi workspace storage directory (`~/.clapi` by default, or any custom directory via `--dir`).

```bash
# Using the installed native binary:
Clapi --mcp

# With a custom workspace directory:
Clapi --mcp --dir /path/to/workspace

# Using the standalone fat JAR:
java -jar Clapi-<version>-linux-x86_64.jar --mcp --dir /path/to/workspace
```

Example MCP client configuration (`claude_desktop_config.json` / `.mcp.json`):

```json
{
  "mcpServers": {
    "clapi": {
      "command": "Clapi",
      "args": ["--mcp"]
    }
  }
}
```

> **Stdio Framing Guarantee**: In `--mcp` mode, Clapi captures `stdout` exclusively for newline-delimited JSON-RPC 2.0 protocol frames and logs startup readiness (`Clapi MCP server (headless stdio) is ready and listening on stdio ...`) along with all diagnostic logs to `stderr` (and `<storageDir>/logs/clapi.log`).

### B. Headless HTTP Mode (`--mcp-http-headless` over `127.0.0.1`)

Use headless HTTP mode when you want a local HTTP/SSE MCP server without opening the desktop GUI (for example, in CI, scripts, or terminal-first workflows):

```bash
# Bind to port 3333 (or omit --mcp-port / pass 0 for an automatic ephemeral port):
Clapi --mcp-http-headless --mcp-port 3333

# With a custom workspace directory:
Clapi --mcp-http-headless --mcp-port 3333 --dir /path/to/workspace
```

### C. Embedded Desktop HTTP Mode (`127.0.0.1`)

Use embedded mode when you want to collaborate interactively with an AI agent while watching collections, requests, environments, mock servers, and console logs update live in the Clapi Desktop GUI:

1. Open **Settings → MCP Server** in Clapi Desktop.
2. Enable **Enable Embedded MCP Server** (default port: `3333`, bound strictly to `127.0.0.1`).
3. Copy the client configuration snippet:
   ```json
   {
     "mcpServers": {
       "clapi": {
         "url": "http://127.0.0.1:3333/mcp"
       }
     }
   }
   ```

When connected to the Embedded Desktop MCP Server, every collection, request, environment, and mock server created, patched, started, or stopped by an agent synchronizes live with the Clapi Desktop GUI.

## 2. Dual Identifier Resolution (UUID & Slash Paths)

Every tool and resource template that targets a collection, folder, or request accepts **either**:
- **Exact UUID**: `"550e8400-e29b-41d4-a716-446655440000"`
- **Human-Readable Slash Path**: `"Payments API/Invoices/Create Invoice"` (literal slashes in item names can be escaped as `\/`)

If a slash path matches multiple items with the same name, Clapi returns a disambiguation error listing each candidate's UUID, method, and path. Mock server resources and tools similarly accept either a mock UUID or a case-insensitive mock display name.

## 3. Built-In MCP Prompts

- **`debug_api_failure(requestId)`**: Assembles sanitized request config, latest execution snapshot, failed assertions, and console logs to diagnose API failures.
- **`generate_api_tests(requestId)`**: Inspects request and latest response structure to author `clapi.test` and `clapi.expect` post-request assertions.
- **`curl_to_clapi_request(curlCommand, targetCollection, targetFolder?)`**: Guides conversion of a raw cURL command into a structured Clapi request while extracting hardcoded credentials into write-only secret variables.
- **`create_mock_from_collection(collectionId, mockName?, port?, protocol?)`**: Guides an agent to inspect an existing Clapi Collection (via `clapi://collections/{collectionId}` and `clapi://mocks/schema`) and synthesize a schema-valid `clapiMock: "1.0.0"` HTTP, GraphQL, or gRPC mock server covering its endpoints.
- **`mock_unmatched_traffic(mockId)`**: Inspects the target mock server's protocol (`http`, `graphql`, or `grpc`) and recorded unmatched traffic (HTTP 404, GraphQL `UNMATCHED_OPERATION`, or gRPC `UNIMPLEMENTED`), guiding the agent to patch missing rules live via `clapi_patch_mock_route`.

## 4. Zero-Exfiltration Security Model & Guardrails

Clapi's MCP server enforces an immutable **`SecretSanitizer`** pipeline and strict safety guardrails across all outputs:

1. **Write-Only Secret Variables**: Setting a variable with `kind = "secret"` stores the value internally for request execution, but reading any resource or tool output always returns `"value": "********", "secret": true, "isSet": true`.
2. **Masked Authentication Credentials**: Passwords, Bearer/JWT tokens, API key values, and OAuth 2.0 client secrets are always masked as `"********"`. Passing `"********"` back during a `clapi_upsert_request` update preserves the stored credential without overwriting it.
3. **Protected External Secret Managers**: Master credentials for HashiCorp Vault, AWS Secrets Manager, Azure Key Vault, GCP Secret Manager, Keeper Security, and KeePassXC are never accessible via MCP; only declaration metadata (`name`, `providerType`, `path`, `targetField`) is exposed.
4. **Header, Metadata & Full-Text Echo Redaction**: Sensitive HTTP headers and gRPC metadata/trailers (`Authorization`, `Proxy-Authorization`, `X-Api-Key`, `Api-Key`, `Token`, `Cookie`, `Set-Cookie`, `X-Auth-Token`) are masked, and every resolved secret value (length ≥ 4 characters, including URL-encoded and Basic Auth Base64 variants) is scrubbed (`"[REDACTED_SECRET]"`) from response bodies, mock traffic logs, headers, script logs, and error messages **before** returning data to the LLM.
5. **Loopback-Only Mock Server Binding**: `clapi_control_mock_server` strictly binds to `127.0.0.1` regardless of any non-loopback `server.host` specified in YAML, preventing remote network exposure by automated agents across HTTP, GraphQL, and gRPC.
6. **Destructive Confirmation**: Destructive tools (`clapi_manage_collection`, `clapi_manage_folder`, `clapi_delete_request`, `clapi_delete_environment`, and `clapi_delete_mock_server`) reject delete calls without explicit `confirm: true`.

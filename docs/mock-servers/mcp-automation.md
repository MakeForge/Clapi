---
title: MCP Automation for Mock Servers
description: Automate HTTP mock server creation, route patching, lifecycle control, and live unmatched-traffic debugging from AI coding assistants via Clapi's MCP Server.
---

# MCP Automation for AI Agents

<p class="badges">
  <span class="badge badge-protocol">MCP 2025-06-18</span>
  <span class="badge badge-security">Loopback Enforced</span>
  <span class="badge badge-security">SecretSanitizer</span>
</p>

Clapi's local HTTP mock servers are built **agent-first**: AI coding assistants (Claude Code, Claude Desktop, Cursor, Windsurf, or custom MCP clients) can read the exact schema, create or hot-reload mock servers, patch individual routes without rewriting entire files, start/stop local servers, and inspect live unmatched traffic—over both **Headless CLI (`Clapi --mcp`)** and **Embedded Desktop HTTP (`http://127.0.0.1:3333/mcp`)**.

When connected to the Embedded Desktop MCP Server, every mock server created, patched, started, or stopped by an agent synchronizes live with the Clapi Desktop GUI.

## MCP Resources

| Resource URI / Template | Description |
| :--- | :--- |
| `clapi://mocks` | Summary list of all mock servers (`id`, `name`, `protocol`, `status`, `boundHost`, `boundPort`, `endpointUrl`, `routeCount`, `enabledRouteCount`, `storageType`). |
| `clapi://mocks/schema` | Complete `clapiMock: "1.0.0"` Draft-07 JSON Schema, template expression cheat sheet, and starter YAML example so agents generate valid YAML on the first try. |
| `clapi://mocks/{mockId}` | Full mock server definition (`rawYaml`, `revision`, summary status, and any `validationIssues`). Accepts UUID or case-insensitive display name. |
| `clapi://mocks/{mockId}/traffic` | Recent sanitized incoming HTTP traffic entries (newest-first, headers and bodies scrubbed by `SecretSanitizer`). |

## MCP Tools

| Tool Name | Purpose |
| :--- | :--- |
| `clapi_list_mock_servers` | List mock servers with optional `runningOnly` and `query` filters. |
| `clapi_get_mock_server` | Fetch a mock server's full `rawYaml`, runtime status, and validation issues by ID or name. |
| `clapi_upsert_mock_server` | Create, validate (`validateOnly: true`), or replace a mock server from YAML. Automatically **hot-reloads** running servers when valid. |
| `clapi_patch_mock_route` | Granularly `upsert` or `delete` a single route (by `routeId` or `method` + `path`) without rewriting the whole YAML file, with automatic live hot-reload. |
| `clapi_control_mock_server` | `start`, `stop`, or `restart` a mock server (with optional `portOverride`). Returns live `endpointUrl` and `boundPort`. |
| `clapi_delete_mock_server` | Permanently delete a mock server (`confirm: true` required; stops the server if running). |
| `clapi_get_mock_traffic` | Query recorded traffic with `unmatchedOnly`, `method`, `pathContains`, `limit` (`1..200`), and `includeBodies` filters. |
| `clapi_clear_mock_traffic` | Clear the in-memory traffic buffer for a mock server. |

## Built-In MCP Prompts

- **`create_mock_from_collection(collectionId, mockName?)`**: Guides an agent to inspect an existing Clapi Collection (via `clapi://collections/{collectionId}` and `clapi://mocks/schema`) and synthesize a schema-valid HTTP mock server covering its endpoints.
- **`mock_unmatched_traffic(mockId)`**: Guides an agent to read `clapi://mocks/{mockId}/traffic` (filtering `unmatchedOnly: true`) and call `clapi_patch_mock_route` to stub every missing route the client application hit, verifying live hot-reload immediately.

## Security Guardrails

1. **Loopback-Only Binding**: `clapi_control_mock_server` strictly binds to `127.0.0.1` regardless of any non-loopback `server.host` specified in YAML, preventing remote network exposure by automated agents.
2. **Traffic Redaction**: All traffic returned by `clapi://mocks/{mockId}/traffic` and `clapi_get_mock_traffic` passes through Clapi's `SecretSanitizer`—masking sensitive headers (`Authorization`, `Cookie`, `X-Api-Key`, etc.) and scrubbing known workspace secret values before returning data to the LLM.
3. **Destructive Confirmation**: `clapi_delete_mock_server` rejects calls without `confirm: true`.

## End-to-End Walkthrough: Mock Unmatched Traffic

Here is the typical autonomous feedback loop an AI agent runs when developing a frontend against a missing backend API:

1. **Discover schema**: Read `clapi://mocks/schema` to inspect exact fields and template syntax.
2. **Create & start mock server**: Call `clapi_upsert_mock_server` with a starter YAML definition, then `clapi_control_mock_server(mockId, action: "start")` to receive `endpointUrl` (e.g., `http://127.0.0.1:42100`).
3. **Run the app or test suite** pointed at `http://127.0.0.1:42100`.
4. **Inspect 404s**: Call `clapi_get_mock_traffic(mockId, unmatchedOnly: true)` to see every missing endpoint (e.g., `GET /api/invoices/inv_42`).
5. **Patch missing routes live**: Call `clapi_patch_mock_route` to add `GET /api/invoices/:id` returning dynamic JSON:

```yaml
clapiMock: "1.0.0"
protocol: http
info:
  name: "Billing Mock"
server:
  host: "127.0.0.1"
  port: 0
routes:
  - id: get-invoice
    method: GET
    path: /api/invoices/:id
    response:
      status: 200
      body: |
        {
          "id": "{{req.params.id}}",
          "customer": "{{$randomFullName}}",
          "amount": "{{$randomPrice}}",
          "status": "paid"
        }
```

6. **Verify**: The running server hot-reloads on the same port with zero restart; re-running the frontend request now returns `200 OK`!

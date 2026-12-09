---
title: Mock Servers
description: Run local, zero-restart hot-reloading HTTP, GraphQL, and gRPC mock servers in Clapi with YAML definitions, live traffic inspection, Git sync, and MCP automation.
---

# Local Mock Servers (HTTP, GraphQL & gRPC)

<p class="badges">
  <span class="badge badge-protocol">HTTP</span>
  <span class="badge badge-protocol">GraphQL</span>
  <span class="badge badge-protocol">gRPC</span>
  <span class="badge badge-protocol">YAML-First</span>
  <span class="badge badge-security">Loopback Default</span>
</p>

## Overview

Clapi includes built-in **Local Mock Servers** for **HTTP**, **GraphQL**, and **gRPC (unary)** that run directly on your machine—no cloud account, no external daemon, and no Docker container required. Mock servers are defined in a single portable, versioned YAML schema (`clapiMock: "1.0.0"`), hot-reload live without restarting when edited, record bounded protocol-aware incoming traffic in real time, synchronize cleanly via Git alongside your Collections, and expose full automation through Clapi's **Model Context Protocol (MCP) Server**.

| Protocol | YAML Discriminator | Highlights | Guide |
| :--- | :--- | :--- | :--- |
| **HTTP / REST** | `protocol: http` | `:param`/`{param}`/`*` specificity routing, conditional `match` predicates (`body`, `bodyText`, `query`, `headers`), CORS, custom headers, delays | [HTTP Mock Server](/automation/mock-servers/http) |
| **GraphQL** | `protocol: graphql` | `POST`/`GET`/batch, operation & root-field matching, variable/header predicates, `errors`, automatic SDL introspection | [GraphQL Mock Server](/automation/mock-servers/graphql) |
| **gRPC** | `protocol: grpc` | Disk/Git-relative `.proto` or `inlineProtos`, JSON ↔ Protobuf binary encoding, all 17 status codes, metadata & trailers, live Server Reflection (`v1`/`v1alpha`) | [gRPC Mock Server](/automation/mock-servers/grpc) |

## Quickstart

::: tip Best Practice: Let LLM Agents Manage Mock Servers via MCP
The fastest way to work with Clapi's mock servers is to leverage Clapi's built-in **[MCP Server](/automation/mcp-server/)** so your AI coding assistant or LLM agent can create, patch, hot-reload, and inspect mock servers for you automatically—see the [Mock Server MCP Tools](/automation/mcp-server/tools#mock-servers-http-graphql-grpc) to get started.
:::

To create and run a mock server manually in the Desktop UI:

1. Open the **Mock Servers** section in Clapi's left sidebar, click **`+` (New Mock Server)**, and pick **HTTP Mock Server**, **GraphQL Mock Server**, or **gRPC Mock Server**.
2. Clapi opens a starter `clapiMock: "1.0.0"` YAML definition in the split-pane **Mock Server Editor** with syntax highlighting and live schema validation.
3. Click **Start** in the editor toolbar (or the play icon next to the mock server in the sidebar).
4. Copy the live endpoint URL (for example, `http://127.0.0.1:41235`, `http://127.0.0.1:41235/graphql`, or `127.0.0.1:50051`) and send requests to it from Clapi, `curl`, `grpcurl`, or your application under test.
5. Watch protocol-aware requests appear immediately in the **Live Traffic** panel on the right.
6. Edit any route, GraphQL operation, gRPC method, `.proto` schema, or SDL in the YAML editor and press **`Ctrl+S` / `Cmd+S`** (or click **Apply & Save**) to **live hot-reload** the running server with zero restart and zero port change.

### Minimal Example

```yaml
clapiMock: "1.0.0"
protocol: http
info:
  name: "Users API Mock"
  description: "Local HTTP mock server for frontend development"
server:
  host: "127.0.0.1"
  port: 0
  basePath: "/api/v1"
routes:
  - id: health
    method: GET
    path: /health
    response:
      status: 200
      body: '{"status": "ok", "timestamp": "{{$isoTimestamp}}"}'

  - id: get-user
    method: GET
    path: /users/:id
    response:
      status: 200
      headers:
        - name: X-Request-Id
          value: "{{$guid}}"
      body: |
        {
          "id": "{{req.params.id}}",
          "name": "{{$randomFullName}}",
          "email": "{{$randomEmail}}",
          "role": "{{req.query.role | default: 'member'}}"
        }
```

## Minimal YAML-First Workspace UI

Clapi intentionally starts with a fast, transparent **YAML-first editor** designed for both developers and AI coding assistants:

- **YAML Syntax Highlighting & Folding**: Powered by Clapi's native `YamlMode` lexer with distinct coloring for keys, strings, block scalars (`|` / `>`), numbers, booleans, comments, and `{{...}}` template expressions.
- **Live Inline Diagnostics**: Edits are validated continuously against `clapiMock: "1.0.0"`. Errors appear as inline gutter indicators, a toolbar validation pill, and a compact diagnostics strip.
- **Safe Hot-Reload**: If you introduce an invalid edit while the mock server is running, Clapi preserves your draft and keeps the running server serving the **last valid configuration** until the error is fixed.
- **Non-Destructive External Sync**: If an MCP agent or `git pull` updates a mock server while you have unsaved edits in the editor, Clapi shows a reload banner (**Reload Latest** / **Keep Draft**) instead of overwriting your work.

## Live Traffic Inspector

The right-hand **Live Traffic** panel streams every incoming request in real time (newest-first, bounded to the 200 most recent entries with a 64 KB body preview cap):

- Inspect protocol-aware rows: **HTTP** method + path + status code; **GraphQL** `QUERY`/`MUT` + operation name + HTTP status; **gRPC** `gRPC` + `Service/Method` + gRPC status label (`OK`, `NOT_FOUND`, `UNIMPLEMENTED`).
- Requests that do not match any rule (HTTP `404`, GraphQL `UNMATCHED_OPERATION`, or gRPC `UNIMPLEMENTED`) are highlighted with an **`Unmatched`** badge.
- Toggle **Unmatched only** to spot missing endpoints, operations, or RPCs your client is calling, or click **Clear** to reset the buffer.
- Click any row to inspect full **Request** and **Response** headers/metadata, gRPC trailers, and bodies.

## Security & Network Scope

- **Loopback by Default**: New mock servers bind strictly to `127.0.0.1`.
- **Explicit Non-Loopback Warning**: If you manually configure `server.host` to a non-loopback interface (such as `0.0.0.0`) in the Desktop UI, Clapi displays a prominent warning banner because other devices on your network may reach the server.
- **Strict MCP Loopback Guardrail**: Starting a mock server via MCP tools always enforces `127.0.0.1`.
- **Zero Secret Exfiltration**: Environment `secret: true` variables and external vault secrets (`AWS`, `Azure`, `GCP`, `HashiCorp Vault`, `Keeper`, `KeePassXC`) are **never** resolved inside mock responses.

## Next Steps

- [HTTP Mock Server](/automation/mock-servers/http) — Path specificity (`:param`/`{param}`/`*`), conditional `match` predicates (`body`, `bodyText`, `query`, `headers`), `basePath`, CORS, delays, and custom headers.
- [GraphQL Mock Server](/automation/mock-servers/graphql) — Operation matching, variable/header predicates, error envelopes, and automatic SDL introspection.
- [gRPC Mock Server](/automation/mock-servers/grpc) — `.proto` / `inlineProtos` compilation, JSON ↔ Protobuf encoding, status codes, trailers, and live Server Reflection.
- [YAML Schema Reference](/automation/mock-servers/yaml-reference) — Every field across `http`, `graphql`, and `grpc`, specificity rules, CORS, and delays.
- [Dynamic Responses & Faker](/automation/mock-servers/dynamic-responses) — Request introspection (`req.*`), fallback defaults, built-in Faker tokens, and V8 dynamic variables.
- [Storage & Git Sync](/automation/mock-servers/git-sync) — Standalone storage, sharing a Git repository with Collections & relative `.proto` files, and live pull hot-reload.
- [MCP Server Automation](/automation/mcp-server/tools#mock-servers-http-graphql-grpc) — Automating mock servers via [MCP Resources](/automation/mcp-server/resources#mock-servers-http-graphql-grpc) and [MCP Tools](/automation/mcp-server/tools#mock-servers-http-graphql-grpc) across HTTP, GraphQL, and gRPC.

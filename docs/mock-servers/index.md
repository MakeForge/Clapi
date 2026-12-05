---
title: HTTP Mock Servers
description: Run local, zero-restart hot-reloading HTTP mock servers in Clapi with YAML definitions, live traffic inspection, Git sync, and MCP automation.
---

# Local HTTP Mock Servers

<p class="badges">
  <span class="badge badge-protocol">HTTP</span>
  <span class="badge badge-protocol">YAML-First</span>
  <span class="badge badge-security">Loopback Default</span>
</p>

## Overview

Clapi includes built-in **Local HTTP Mock Servers** that run directly on your machine—no cloud account, no external daemon, and no Docker container required. Mock servers are defined in a clean, versioned YAML schema (`clapiMock: "1.0.0"`), hot-reload live without restarting when edited, record bounded incoming HTTP traffic in real time, synchronize cleanly via Git alongside your Collections, and expose full automation through Clapi's **Model Context Protocol (MCP) Server**.

> [!NOTE]
> Version `1.0.0` focuses on **HTTP mock servers** (`protocol: http`). The `protocol` discriminator in the schema reserves clean extensibility for GraphQL and gRPC mock servers in future releases.

## Quickstart

1. Open the **Mock Servers** section in Clapi's left sidebar and click **`+` (New Mock Server)**.
2. Clapi opens a starter `clapiMock: "1.0.0"` YAML definition in the split-pane **Mock Server Editor** with syntax highlighting and live schema validation.
3. Click **Start** in the editor toolbar (or the play icon next to the mock server in the sidebar).
4. Copy the live endpoint URL (for example, `http://127.0.0.1:41235`) and send requests to it from Clapi, `curl`, your browser, or your application under test.
5. Watch requests appear immediately in the **Live Traffic** panel on the right.
6. Edit any route, status code, header, or body in the YAML editor and press **`Ctrl+S` / `Cmd+S`** (or click **Apply & Save**) to **live hot-reload** the running server with zero restart and zero port change.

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

- Inspect **HTTP method**, **path + query**, **status code**, **latency (`ms`)**, and **matched route ID**.
- Requests that do not match any route receive a `404 Not Found` JSON diagnostic response and are highlighted with an **`Unmatched`** badge.
- Toggle **Unmatched only** to spot missing endpoints your frontend or test suite is calling, or click **Clear** to reset the buffer.
- Click any row to inspect full **Request** and **Response** headers and bodies.

## Security & Network Scope

- **Loopback by Default**: New mock servers bind strictly to `127.0.0.1`.
- **Explicit Non-Loopback Warning**: If you manually configure `server.host` to a non-loopback interface (such as `0.0.0.0`) in the Desktop UI, Clapi displays a prominent warning banner because other devices on your network may reach the server.
- **Strict MCP Loopback Guardrail**: Starting a mock server via MCP tools always enforces `127.0.0.1`.
- **Zero Secret Exfiltration**: Environment `secret: true` variables and external vault secrets (`AWS`, `Azure`, `GCP`, `HashiCorp Vault`, `Keeper`, `KeePassXC`) are **never** resolved inside mock responses.

## Next Steps

- [YAML Schema Reference](/mock-servers/yaml-reference) — Every field, route specificity rule, CORS setting, and delay option.
- [Dynamic Responses & Faker](/mock-servers/dynamic-responses) — Request introspection (`req.*`), fallback defaults, built-in Faker tokens, and V8 dynamic variables.
- [Storage & Git Sync](/mock-servers/git-sync) — Standalone storage, sharing a Git repository with Collections, and live pull hot-reload.
- [MCP Automation for AI Agents](/mock-servers/mcp-automation) — Resources, tools, prompts, and the "mock unmatched traffic" agent workflow.

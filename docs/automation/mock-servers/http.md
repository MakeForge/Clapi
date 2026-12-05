---
title: HTTP Mock Server
description: Run local, zero-restart hot-reloading HTTP/REST mock servers in Clapi with deterministic path specificity, CORS, custom headers, artificial delays, and dynamic templates.
---

# HTTP Mock Server

<p class="badges">
  <span class="badge badge-protocol">HTTP / REST</span>
  <span class="badge badge-protocol">YAML-First</span>
  <span class="badge badge-security">Loopback Default</span>
</p>

## Overview

Clapi's **HTTP Mock Server** (`protocol: http`) runs an embedded Ktor Netty HTTP server locally with zero external dependencies. Define routes in portable `clapiMock: "1.0.0"` YAML, inspect live incoming HTTP traffic, and edit routes, status codes, headers, or response bodies with **zero-restart live hot-reload**.

## Quickstart

1. Open the **Mock Servers** section in Clapi's left sidebar, click **`+` (New Mock Server)**, and choose **HTTP Mock Server**.
2. Clapi opens a starter `protocol: http` YAML definition with `/health` and `/users/:id` routes.
3. Click **Start** in the editor toolbar and copy the live endpoint URL (for example, `http://127.0.0.1:41235`).
4. Send requests from Clapi's HTTP tab, `curl`, your browser, or your application under test.
5. Watch incoming requests appear in real time in **Live Traffic** (method, path + query, status code, latency, headers, and body preview).
6. Edit any route in YAML and press **`Ctrl+S` / `Cmd+S`** (or **Apply & Save**) to hot-reload live without restarting or changing the bound port.

### Starter Example

```yaml
clapiMock: "1.0.0"
protocol: http
info:
  name: "Users HTTP Mock"
  description: "Local HTTP/REST mock server with dynamic path parameters and Faker data"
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

## Path Matching & Route Specificity

Every route declares an HTTP `method` (`GET`, `POST`, `PUT`, `PATCH`, `DELETE`, `HEAD`, `OPTIONS`, or `QUERY`) and a `path` pattern starting with `/`. When an incoming request arrives, Clapi selects the matching enabled route deterministically using this precedence hierarchy:

1. **Exact static segments** (highest priority, e.g., `/users/me`)
2. **Named path parameters** (`:param` or `{param}`, e.g., `/users/:id` or `/users/{userId}/orders/:orderId`)
3. **Trailing wildcard** (`*`, e.g., `/assets/*` matching `/assets/images/logo.svg`)
4. **Declaration order** (tie-breaker when two routes share identical specificity)

Trailing slashes on incoming paths are normalized automatically (except `/`). Requests that do not match any enabled route receive a `404 Not Found` JSON diagnostic response and are flagged **`Unmatched`** in **Live Traffic**.

## Base Path, CORS, Delays & Custom Headers

- **`server.basePath`**: Prepends a common prefix (e.g., `"/v1"`) to every route path.
- **`server.cors`**: Enabled by default (`allowOrigin: "*"`) with automatic `204 No Content` `OPTIONS` preflight handling so browser apps can talk directly to your local mock without CORS errors.
- **`delayMs`**: Simulate slow networks, loading spinners, or client timeouts per route (`0..300000` ms).
- **`enabled: false`**: Temporarily disable a route without deleting it from YAML.
- **`mimeType` & `headers`**: Default `Content-Type` is `application/json`; override via `mimeType` (e.g., `text/plain`, `application/xml`) or explicit `response.headers` (which also support `{{...}}` templates).

### Full HTTP Features Example

```yaml
clapiMock: "1.0.0"
protocol: http
info:
  name: "Payments & Assets HTTP Mock"
server:
  host: "127.0.0.1"
  port: 0
  basePath: "/v1"
  cors:
    enabled: true
    allowOrigin: "http://localhost:3000"
    allowMethods: "GET, POST, PUT, DELETE, OPTIONS"
    allowHeaders: "Content-Type, Authorization, X-Correlation-Id"
    exposeHeaders: "X-Request-Id"
    maxAgeSeconds: 300
routes:
  # Exact static route beats /users/:id for GET /v1/users/me
  - id: current-user
    method: GET
    path: /users/me
    response:
      status: 200
      body: '{"id": "self", "role": "admin"}'

  # Mixed {param} and :param syntax with artificial delay
  - id: get-order
    method: GET
    path: /users/{userId}/orders/:orderId
    delayMs: 120
    response:
      status: 200
      headers:
        - name: X-Request-Id
          value: "{{$guid}}"
      body: |
        {
          "userId": "{{req.params.userId}}",
          "orderId": "{{req.params.orderId}}",
          "total": "{{$randomPrice}}"
        }

  # Trailing wildcard catch-all with custom MIME type
  - id: static-assets
    method: GET
    path: /assets/*
    response:
      status: 200
      mimeType: "text/plain"
      body: "Mock asset served for {{req.path}}"
```

## Dynamic Templates in HTTP Responses

| Expression | Resolves To |
| :--- | :--- |
| `{{req.method}}` | Incoming HTTP method in uppercase (e.g., `POST`). |
| `{{req.path}}` | Incoming request path (e.g., `/api/v1/users/42`). |
| `{{req.params.id}}` | Named path parameter captured from `:id` or `{id}`. |
| `{{req.query.page}}` | Query parameter value. |
| `{{req.headers.x-correlation-id}}` | Incoming HTTP header (case-insensitive). |
| `{{req.body}}` / `{{req.body.user.email}}` | Raw request body or dotted JSON path lookup. |

See [Dynamic Responses & Faker](/automation/mock-servers/dynamic-responses) for fallback defaults (`| default:`), built-in Faker tokens, V8 dynamic variables, and zero-secret-exfiltration guarantees, and [YAML Schema Reference](/automation/mock-servers/yaml-reference) for the complete schema table.

---
title: Mock Server YAML Reference
description: Complete schema reference for clapiMock 1.0.0 definitions, routing specificity, CORS, headers, delays, and variables.
---

# Mock Server YAML Reference (`clapiMock: "1.0.0"`)

<p class="badges">
  <span class="badge badge-protocol">Schema v1.0.0</span>
  <span class="badge badge-protocol">Draft-07 JSON Schema</span>
</p>

Every Clapi mock server (HTTP, GraphQL, or gRPC) is stored as a portable, Git-friendly YAML document validated against the embedded Draft-07 schema (`clapiMock: "1.0.0"`). Unknown properties are rejected (`additionalProperties: false`) so typos are caught immediately in the editor and by MCP validation.

## Top-Level Structure

| Field | Type | Required | Default | Description |
| :--- | :--- | :---: | :--- | :--- |
| `clapiMock` | `string` | Yes | — | Must be `"1.0.0"`. |
| `protocol` | `"http" \| "graphql" \| "grpc"` | No | `"http"` | Protocol discriminator selecting the HTTP, GraphQL, or gRPC mock runtime. |
| `info` | `MockServerInfo` | Yes | — | Display metadata (`name`, optional `description`). |
| `server` | `MockServerConfig` | No | `{}` | Bind host/port, `basePath` (HTTP/GraphQL), CORS settings (HTTP/GraphQL), and optional bound `environment`. |
| `variables` | `MockVariable[]` | No | `[]` | Non-secret mock-scoped variables usable in templates. |
| `routes` | `HttpMockRoute[]` | No | `[]` | Ordered list of HTTP mock routes (used when `protocol: http`). |
| `graphql` | `GraphQlMockConfig` | When `protocol: graphql` | — | GraphQL endpoint, optional inline `schema` / `schemaFile` SDL, and `operations` rules. See [GraphQL Mock Servers](/automation/mock-servers/graphql). |
| `grpc` | `GrpcMockConfig` | When `protocol: grpc` | — | Protobuf sources (`protoFiles`, `importPaths`, `inlineProtos`), `reflectionEnabled`, and unary `methods` rules. See [gRPC Mock Servers](/automation/mock-servers/grpc). |
| `extensions` | `object` | No | — | Free-form metadata object preserved across serialization. |

## `info`

| Field | Type | Required | Description |
| :--- | :--- | :---: | :--- |
| `name` | `string` (1–120 chars) | Yes | Display name shown in the Sidebar, tab bar, MCP, and Git directory name. |
| `description` | `string` | No | Optional summary describing what the mock server simulates. |

## `server`

| Field | Type | Default | Description |
| :--- | :--- | :--- | :--- |
| `host` | `string` | `"127.0.0.1"` | Bind address. Defaults to loopback (`127.0.0.1`). |
| `port` | `integer` (`0..65535`) | `0` | TCP port. `0` automatically assigns an available ephemeral port on start. |
| `basePath` | `string` | `""` | Optional prefix prepended to all routes (e.g. `"/api/v1"`). Must start with `/` and omit a trailing `/`. |
| `cors` | `MockCorsConfig` | enabled (`*`) | Automatic CORS response headers and `OPTIONS` preflight handling. |
| `environment` | `string` | — | Optional Clapi environment name bound for non-secret variable resolution. |

### `server.cors`

| Field | Type | Default | Description |
| :--- | :--- | :--- | :--- |
| `enabled` | `boolean` | `true` | Enables automatic CORS headers and `204` `OPTIONS` preflight responses. |
| `allowOrigin` | `string` | `"*"` | Value for `Access-Control-Allow-Origin`. |
| `allowMethods` | `string` | `"GET, POST, PUT, PATCH, DELETE, HEAD, OPTIONS, QUERY"` | Value for `Access-Control-Allow-Methods`. |
| `allowHeaders` | `string` | `"*"` | Value for `Access-Control-Allow-Headers`. |
| `exposeHeaders` | `string` | — | Optional `Access-Control-Expose-Headers` value. |
| `maxAgeSeconds` | `integer` (`>= 0`) | `600` | Preflight cache duration (`Access-Control-Max-Age`). |

## `variables`

Mock-scoped variables are plain, non-secret key-value pairs checked right after `req.*` and before bound environment variables:

```yaml
clapiMock: "1.0.0"
protocol: http
info:
  name: "Storefront Mock"
variables:
  - name: currency
    value: "USD"
  - name: apiVersion
    value: "2026-01"
  - name: deprecatedFlag
    value: "unused"
    disabled: true
routes:
  - id: get-config
    method: GET
    path: /config
    response:
      status: 200
      body: '{"currency": "{{currency}}", "version": "{{apiVersion}}"}'
```

## `routes`

Each item in `routes` defines one HTTP endpoint:

| Field | Type | Required | Default | Description |
| :--- | :--- | :---: | :--- | :--- |
| `id` | `string` | No | — | Stable identifier for MCP route patching (`clapi_patch_mock_route`) and traffic attribution. |
| `name` | `string` | No | — | Optional human-readable label. |
| `enabled` | `boolean` | No | `true` | Set to `false` to temporarily disable a route without deleting it. |
| `method` | enum | Yes | — | One of `GET`, `POST`, `PUT`, `PATCH`, `DELETE`, `HEAD`, `OPTIONS`, `QUERY`. |
| `path` | `string` (`^/.*`) | Yes | — | Path pattern starting with `/`. Supports `:param`, `{param}`, and trailing `*` wildcards. |
| `match` | `HttpMockMatch` | No | — | Optional request predicates (`headers`, `query`, `body`, `bodyText`) that must all match for this route to be selected. |
| `delayMs` | `integer` (`0..300000`) | No | `0` | Optional artificial latency in milliseconds to simulate slow networks or timeouts. |
| `response` | `HttpMockResponse` | Yes | — | HTTP status, headers, MIME type, and body template. |

### `match`

| Field | Type | Description |
| :--- | :--- | :--- |
| `headers` | `Record<string, string>` | Incoming HTTP headers matched case-insensitively by name and exactly by value. |
| `query` | `Record<string, string>` | Incoming query string parameters matched by exact key and value. |
| `body` | `Record<string, any>` | Dotted JSON paths (e.g., `text`, `user.role`, `items.0.sku`) or nested YAML objects (subset-matched) evaluated against the incoming JSON request body. |
| `bodyText` | `string` | Exact match against the raw UTF-8 incoming request body string. |

### `response`

| Field | Type | Default | Description |
| :--- | :--- | :--- | :--- |
| `status` | `integer` (`100..599`) | `200` | HTTP status code. |
| `statusText` | `string` | standard phrase | Optional custom HTTP reason phrase (supports templates). |
| `mimeType` | `string` | `"application/json"` | Default `Content-Type` header (overridden if an explicit `Content-Type` header is listed in `headers`). |
| `headers` | `MockHeader[]` | `[]` | List of `{ name, value, disabled? }` headers. Header values support `{{...}}` templates. |
| `body` | `string` | `""` | Static text or template-interpolated response body. |

## Path Matching & Route Specificity

When an incoming HTTP request arrives, Clapi selects the matching enabled route deterministically using the following specificity hierarchy:

1. **Exact static segments** (highest priority, e.g., `/users/me`)
2. **Named path parameters** (`:id` or `{id}`, e.g., `/users/:id` or `/users/{id}`)
3. **Trailing wildcard** (`*`, e.g., `/files/*` matching `/files/a/b/c.png`)
4. **Request match predicates (`match`)** — routes with more specific `match.bodyText`, `match.body`, `match.query`, and `match.headers` conditions take precedence over less specific or unconstrained fallback routes on the same path
5. **Declaration order** (tie-breaker when two routes have identical path and predicate specificity)

Trailing slashes on incoming paths are normalized automatically (except root `/`). When no enabled route matches, the server returns `404 Not Found` with a structured JSON diagnostic payload listing the unmatched method and path.

## `graphql` (when `protocol: graphql`)

| Field | Type | Default | Description |
| :--- | :--- | :--- | :--- |
| `endpoint` | `string` (`^/.*`) | `"/graphql"` | HTTP path serving GraphQL `POST` and `GET` requests. |
| `schema` | `string` | — | Optional inline GraphQL SDL enabling automatic `__schema` / `__type` introspection. |
| `schemaFile` | `string` | — | Optional relative path to a `.graphql` SDL file (resolved relative to the mock's Git folder or workspace). |
| `operations` | `GraphQlMockOperation[]` | `[]` | Ordered list of query/mutation mock rules (`operationType`, `operationName`, `match.variables`, `match.headers`, `delayMs`, `response`). |

See [GraphQL Mock Servers](/automation/mock-servers/graphql) for complete examples and specificity rules.

## `grpc` (when `protocol: grpc`)

| Field | Type | Default | Description |
| :--- | :--- | :--- | :--- |
| `protoFiles` | `string[]` | `[]` | Relative or absolute `.proto` file paths compiled into descriptors. |
| `importPaths` | `string[]` | `[]` | Additional Protobuf include directories for resolving `import` statements. |
| `inlineProtos` | `InlineProtoFile[]` | `[]` | Embedded `{ name, content }` `.proto` sources for self-contained mocks. |
| `reflectionEnabled` | `boolean` | `true` | Enables live gRPC Server Reflection (`v1` and `v1alpha`). |
| `methods` | `GrpcMockMethod[]` | `[]` | Ordered list of unary RPC rules (`service`, `method`, `match.body`, `match.metadata`, `delayMs`, `response`). |

See [gRPC Mock Servers](/automation/mock-servers/grpc) for full examples, status codes, and Protobuf type encoding.

## Annotated Full HTTP Example

```yaml
clapiMock: "1.0.0"
protocol: http
info:
  name: "Payments & Files Mock"
  description: "Demonstrates basePath, CORS, path params, wildcards, delays, and custom headers"
server:
  host: "127.0.0.1"
  port: 4010
  basePath: "/v1"
  cors:
    enabled: true
    allowOrigin: "http://localhost:3000"
    allowMethods: "GET, POST, PUT, DELETE, OPTIONS"
    allowHeaders: "Content-Type, Authorization, X-Correlation-Id"
    exposeHeaders: "X-Request-Id"
    maxAgeSeconds: 300
routes:
  # 1. Exact static route beats /users/:id when requesting /v1/users/me
  - id: current-user
    name: "Current authenticated user"
    method: GET
    path: /users/me
    response:
      status: 200
      body: '{"id": "self", "role": "admin"}'

  # 2. Express-style :param and OpenAPI-style {param} are both supported
  - id: get-order
    method: GET
    path: /users/{userId}/orders/:orderId
    delayMs: 120
    response:
      status: 200
      headers:
        - name: X-Request-Id
          value: "{{$guid}}"
        - name: Cache-Control
          value: "no-store"
      body: |
        {
          "userId": "{{req.params.userId}}",
          "orderId": "{{req.params.orderId}}",
          "total": "{{$randomPrice}}"
        }

  # 3. Trailing wildcard catch-all for nested paths
  - id: static-assets
    method: GET
    path: /assets/*
    response:
      status: 200
      mimeType: "text/plain"
      body: "Mock asset served for {{req.path}}"

  # 4. Disabled route (ignored while serving traffic)
  - id: legacy-endpoint
    enabled: false
    method: DELETE
    path: /users/:id
    response:
      status: 204
      body: ""
```

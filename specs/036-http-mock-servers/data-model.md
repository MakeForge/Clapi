# Data Model: Local HTTP Mock Servers

**Feature**: `036-http-mock-servers` | **Date**: 2026-12-05

This document defines the canonical domain entities, validation rules, runtime state models, and persistence separation for Clapi's HTTP Mock Servers.

---

## 1. Portable Persisted Entities (`core-model`: `io.github.makeforge.clapi.core.model.mockserver`)

These entities represent the clean, portable YAML/JSON specification persisted locally and synchronized via Git (`mock.clapi.yaml`). **No runtime or machine-local state is stored here.**

### 1.1 `MockProtocol` (Enum)
- `HTTP` (`@SerialName("http")`) — supported in v1.
- Reserved for future specifications: `graphql`, `grpc`.

### 1.2 `MockServerDocument`
Top-level schema-validated document (`clapiMock: "1.0.0"`).

| Field | Type | Required | Default | Constraints / Notes |
| :--- | :--- | :---: | :--- | :--- |
| `clapiMock` | `String` | Yes | `"1.0.0"` | Must equal `"1.0.0"` (validated strictly). |
| `protocol` | `MockProtocol` | No | `MockProtocol.HTTP` | Defaults to `http`. |
| `info` | `MockServerInfo` | Yes | — | Display name and optional description. |
| `server` | `MockServerConfig` | No | `MockServerConfig()` | Host, port hint, base path, CORS, optional environment binding. |
| `variables` | `List<MockVariable>` | No | `emptyList()` | Non-secret mock-server-scoped variables. |
| `routes` | `List<HttpMockRoute>` | No | `emptyList()` | Ordered list of HTTP mock routes. |
| `extensions` | `Map<String, JsonElement>` | No | `emptyMap()` | Free-form metadata (e.g., `id` for local identity; stripped or preserved cleanly). |

### 1.3 `MockServerInfo`
| Field | Type | Required | Default | Constraints |
| :--- | :--- | :---: | :--- | :--- |
| `name` | `String` | Yes | — | Non-blank string (1..120 chars). |
| `description` | `String?` | No | `null` | Optional human/agent summary. |

### 1.4 `MockServerConfig`
| Field | Type | Required | Default | Constraints |
| :--- | :--- | :---: | :--- | :--- |
| `host` | `String` | No | `"127.0.0.1"` | Loopback by default. MCP `start` always overrides/restricts to `127.0.0.1`. |
| `port` | `Int` | No | `0` | `0..65535`. `0` assigns an available OS ephemeral port at start. |
| `basePath` | `String` | No | `""` | Optional prefix prepended to all route paths (if non-empty, must start with `/` and have no trailing `/`). |
| `cors` | `MockCorsConfig` | No | `MockCorsConfig()` | Server-level CORS behavior. |
| `environment` | `String?` | No | `null` | Optional Clapi Environment name to bind for non-secret variable resolution. |

### 1.5 `MockCorsConfig`
| Field | Type | Required | Default | Constraints |
| :--- | :--- | :---: | :--- | :--- |
| `enabled` | `Boolean` | No | `true` | Auto-handles `OPTIONS` preflight & attaches CORS headers when true. |
| `allowOrigin` | `String` | No | `"*"` | Value for `Access-Control-Allow-Origin`. |
| `allowMethods` | `String` | No | `"GET, POST, PUT, PATCH, DELETE, HEAD, OPTIONS, QUERY"` | Value for `Access-Control-Allow-Methods`. |
| `allowHeaders` | `String` | No | `"*"` | Value for `Access-Control-Allow-Headers`. |
| `exposeHeaders` | `String?` | No | `null` | Optional `Access-Control-Expose-Headers`. |
| `maxAgeSeconds` | `Int?` | No | `600` | `>= 0`. Value for `Access-Control-Max-Age`. |

### 1.6 `MockVariable`
| Field | Type | Required | Default | Constraints |
| :--- | :--- | :---: | :--- | :--- |
| `name` | `String` | Yes | — | Non-blank identifier (`^[a-zA-Z_][a-zA-Z0-9_.-]*$`). |
| `value` | `String` | Yes | `""` | Non-secret string value (may not store secrets). |
| `disabled` | `Boolean` | No | `false` | Excluded from resolution when `true`. |

### 1.7 `HttpMockRoute`
| Field | Type | Required | Default | Constraints |
| :--- | :--- | :---: | :--- | :--- |
| `id` | `String?` | No | `null` | Optional stable route identifier for granular MCP patching (`clapi_patch_mock_route`) and traffic attribution. |
| `name` | `String?` | No | `null` | Optional human-readable label (e.g., `"Get user by ID"`). |
| `enabled` | `Boolean` | No | `true` | Ignored by router when `false`. |
| `method` | `String` | Yes | `"GET"` | Enum: `GET`, `POST`, `PUT`, `PATCH`, `DELETE`, `HEAD`, `OPTIONS`, `QUERY` (normalized uppercase). |
| `path` | `String` | Yes | `"/"` | Must begin with `/`. Supports static segments, `:param` / `{param}` path parameters, and trailing `*` wildcard. |
| `delayMs` | `Long` | No | `0L` | `0..300_000` (max 5 minutes). Artificial delay before writing response. |
| `response` | `HttpMockResponse` | Yes | — | Response specification for this route. |

### 1.8 `HttpMockResponse`
| Field | Type | Required | Default | Constraints |
| :--- | :--- | :---: | :--- | :--- |
| `status` | `Int` | No | `200` | `100..599` valid HTTP status code. |
| `statusText` | `String?` | No | `null` | Optional custom HTTP reason phrase (falls back to standard reason for `status`). |
| `mimeType` | `String` | No | `"application/json"` | Response `Content-Type` (overridden if explicit `Content-Type` header is set in `headers`). |
| `headers` | `List<MockHeader>` | No | `emptyList()` | Additional HTTP response headers (support `{{...}}` interpolation). |
| `body` | `String` | No | `""` | Raw response body text (supports `{{...}}` interpolation). |

### 1.9 `MockHeader`
| Field | Type | Required | Default | Constraints |
| :--- | :--- | :---: | :--- | :--- |
| `name` | `String` | Yes | — | Non-blank HTTP header name. |
| `value` | `String` | Yes | `""` | Header value (supports `{{...}}` interpolation). |
| `disabled` | `Boolean` | No | `false` | Omitted from response when `true`. |

---

## 2. Local Workspace Wrapper & Machine-Local State

To prevent Git noise, local identity, storage binding, and ephemeral runtime overrides are stored **outside** the Git-committed `mock.clapi.yaml`.

### 2.1 `StoredMockServerRecord` (Local Registry: `<baseStorageDir>/mock-servers.json`)
| Field | Type | Notes |
| :--- | :--- | :--- |
| `id` | `String` | Stable UUID for workspace, tabs, and MCP lookups. |
| `rawYaml` | `String` | Last saved raw YAML text (preserves user comments/formatting). |
| `document` | `MockServerDocument?` | Last known valid parsed document (null only if never valid). |
| `storage` | `StorageExtension` | Reuses `core-model`'s `StorageExtension` (`LOCAL` vs `GIT` with `remoteUrl`, `branch`, `credentials`). |
| `localPortOverride` | `Int?` | Machine-local port override (never written to Git). |
| `localEnvironmentOverride` | `String?` | Machine-local environment override (never written to Git). |
| `revision` | `Long` | Monotonic revision counter for UI ↔ MCP buffer synchronization. |

---

## 3. Ephemeral Runtime & Traffic Entities (`mock-server` module, In-Memory Only)

### 3.1 `MockServerLifecycleStatus` (Enum)
- `STOPPED`
- `STARTING`
- `RUNNING`
- `STOPPING`
- `ERROR`

**State Transitions**:
```text
STOPPED ──start()──▶ STARTING ──bind ok──▶ RUNNING ──stop()──▶ STOPPING ──▶ STOPPED
                        │                     │
                     bind err            hotReload() (stays RUNNING; invalid YAML keeps last valid table)
                        ▼
                      ERROR ──start()/clear──▶ STARTING / STOPPED
```

### 3.2 `MockServerRuntimeState`
| Field | Type | Notes |
| :--- | :--- | :--- |
| `mockId` | `String` | Matches `StoredMockServerRecord.id`. |
| `status` | `MockServerLifecycleStatus` | Current lifecycle state. |
| `boundHost` | `String?` | Active bound host when `RUNNING`. |
| `boundPort` | `Int?` | Actual bound port (resolved if requested port was `0`). |
| `endpointUrl` | `String?` | `"http://$boundHost:$boundPort${basePath}"` when `RUNNING`. |
| `lastError` | `String?` | Startup/bind error message, if any. |
| `validationIssues` | `List<MockValidationIssue>` | Latest YAML syntax/schema validation issues (with `line`, `column`, `path`, `message`). |
| `hasUnappliedInvalidEdits` | `Boolean` | True when server is running an older valid config while current editor YAML has errors. |
| `activeRouteCount` | `Int` | Number of enabled routes currently served. |

### 3.3 `MockTrafficEntry`
Stored in a bounded per-server FIFO buffer (`maxEntries = 200`, `maxBodyPreviewBytes = 65_536`).

| Field | Type | Notes |
| :--- | :--- | :--- |
| `id` | `String` | Unique entry UUID. |
| `mockId` | `String` | Owning mock server UUID. |
| `timestampEpochMs` | `Long` | Request arrival time (UTC epoch ms). |
| `clientAddress` | `String` | Remote host IP (e.g., `127.0.0.1`). |
| `method` | `String` | Incoming HTTP method. |
| `path` | `String` | Incoming request path (without query string). |
| `queryString` | `String` | Raw query string (empty if none). |
| `requestHeaders` | `List<MockHeader>` | Captured incoming headers (sanitized before exposure to MCP). |
| `requestBodyPreview` | `String` | UTF-8 preview truncated to `maxBodyPreviewBytes`. |
| `requestBodyTruncated` | `Boolean` | True if incoming body exceeded preview cap. |
| `isMatched` | `Boolean` | True if an enabled route (or CORS preflight) handled the request; `false` on unmatched 404. |
| `matchedRouteId` | `String?` | Route `id` or synthetic index label when matched. |
| `matchedRoutePattern` | `String?` | Matched `"METHOD /path"` pattern. |
| `responseStatus` | `Int` | HTTP status code returned. |
| `responseHeaders` | `List<MockHeader>` | Headers sent in response. |
| `responseBodyPreview` | `String` | Rendered response body preview (truncated to cap). |
| `responseBodyTruncated` | `Boolean` | True if response body exceeded preview cap. |
| `durationMs` | `Long` | Total elapsed handling time (including `delayMs`). |
| `warnings` | `List<String>` | Non-fatal template/security diagnostics (e.g., blocked secret variable reference). |

---

## 4. Validation Rules Summary

1. `clapiMock` MUST equal `"1.0.0"`.
2. `protocol` MUST equal `"http"` (for v1).
3. `info.name` MUST be non-blank.
4. `server.port` MUST be in `0..65535`.
5. `server.basePath`, if non-empty, MUST start with `/` and MUST NOT end with `/`.
6. Every route `method` MUST be one of `GET`, `POST`, `PUT`, `PATCH`, `DELETE`, `HEAD`, `OPTIONS`, `QUERY`.
7. Every route `path` MUST start with `/`; wildcard `*` (if present) MUST appear only as the final trailing segment.
8. Every route `delayMs` MUST be in `0..300_000`.
9. Every route `response.status` MUST be in `100..599`.
10. Duplicate enabled `(method, normalizedPath)` pairs emit a non-fatal validation warning (first declared route wins among identical specificity).
11. `additionalProperties: false` on schema objects (except top-level `extensions`) catches typos immediately in both the YAML editor and MCP `validateOnly` calls.

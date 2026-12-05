# Contract: MCP Server Mock Server Surface

**Feature**: `036-http-mock-servers` | **Module**: `:mcp-server`

Defines the MCP Resources, Tools, Prompts, and Security invariants exposed by `ClapiMcpServer` for LLM agents managing HTTP Mock Servers.

---

## 1. MCP Resources (`McpResourceRegistry`)

### Static Resources
1. **`clapi://mocks`** (`application/json`)
   - Returns `List<MockServerSummaryDto>`:
     ```json
     [
       {
         "id": "uuid",
         "name": "Orders Mock",
         "protocol": "http",
         "status": "RUNNING",
         "boundHost": "127.0.0.1",
         "boundPort": 4010,
         "endpointUrl": "http://127.0.0.1:4010/api",
         "routeCount": 4,
         "enabledRouteCount": 4,
         "storageType": "git",
         "lastError": null
       }
     ]
     ```
2. **`clapi://mocks/schema`** (`application/json`)
   - Returns an agent-friendly bundle containing:
     - `schemaVersion`: `"1.0.0"`
     - `jsonSchema`: embedded Draft-07 schema (`clapi-mock-v1.0.0.schema.json`)
     - `templateSyntax`: concise summary of `req.*`, `| default: ...`, mock/env variables, built-in Faker tokens, and secret-isolation note
     - `exampleYaml`: minimal copyable multi-route HTTP mock YAML (static route, `:id` param route, `POST` echo route with delay & Faker variables).

### Resource Templates
3. **`clapi://mocks/{mockId}`** (`application/json`)
   - Resolves `mockId` by UUID or case-insensitive mock server name.
   - Returns `MockServerDetailDto`: summary metadata + `rawYaml` + `validationIssues` + `storageType`.
4. **`clapi://mocks/{mockId}/traffic`** (`application/json`)
   - Returns the 50 most recent **sanitized** incoming traffic entries (`MockTrafficListDto`).

---

## 2. MCP Tools (`MockServerTools : McpToolProvider`)

All tools follow Clapi's `clapi_*` naming convention and return JSON-encoded text content (`isError = true` on validation/lookup/runtime failures).

### 2.1 `clapi_list_mock_servers`
- **Arguments**:
  - `runningOnly` (`boolean`, optional, default `false`)
  - `query` (`string`, optional): case-insensitive substring filter on name or description.
- **Returns**: `{ "servers": MockServerSummaryDto[] }`.

### 2.2 `clapi_get_mock_server`
- **Arguments**:
  - `mockId` (`string`, required): UUID or name.
- **Returns**: `MockServerDetailDto` (includes `rawYaml`, runtime status, `endpointUrl`, `validationIssues`).

### 2.3 `clapi_upsert_mock_server`
- **Arguments**:
  - `yaml` (`string`, required): Complete `clapiMock: "1.0.0"` YAML document.
  - `mockId` (`string`, optional): Existing mock server UUID or name to update; if omitted, creates a new mock server (or matches by name only when `overwriteByName = true`).
  - `validateOnly` (`boolean`, optional, default `false`): Dry-run syntax & schema validation without persisting or hot-reloading.
- **Behavior**:
  - Parses YAML (`kaml`) and validates against `clapi_mock_v1.0.0.json` + semantic rules.
  - If invalid: returns `{ "valid": false, "issues": [{ "line", "column", "path", "message", "severity" }] }` (`isError = true` when `validateOnly = false`, `isError = false` when `validateOnly = true`).
  - If valid and `validateOnly = false`: persists definition, hot-reloads running server immediately (if active), syncs Git YAML if Git-backed, and returns `{ "valid": true, "hotReloaded": true|false, "server": MockServerSummaryDto }`.

### 2.4 `clapi_patch_mock_route`
- **Arguments**:
  - `mockId` (`string`, required): UUID or name.
  - `action` (`"upsert" | "delete"`, required).
  - `routeId` (`string`, optional): Target route `id`. If omitted on `upsert`, matches existing route by `(method, path)` or appends a new route.
  - `route` (`object`, required when `action = "upsert"`): `{ id?, name?, enabled?, method, path, delayMs?, response: { status?, statusText?, mimeType?, headers?, body? } }`.
  - `method` (`string`, optional for `delete` when `routeId` omitted) + `path` (`string`, optional for `delete` when `routeId` omitted).
- **Behavior**: Applies atomic route mutation to the mock server document, re-serializes canonical YAML, validates, persists, and hot-reloads the running server if active.

### 2.5 `clapi_control_mock_server`
- **Arguments**:
  - `mockId` (`string`, required): UUID or name.
  - `action` (`"start" | "stop" | "restart"`, required).
  - `port` (`integer`, optional, `0..65535`): Optional local port override for `start`/`restart`.
- **Security Rule**: **Strictly enforces `host = "127.0.0.1"`** regardless of what the YAML `server.host` field specifies.
- **Returns**: `{ "server": MockServerSummaryDto, "endpointUrl": "http://127.0.0.1:..." }`.

### 2.6 `clapi_delete_mock_server`
- **Arguments**:
  - `mockId` (`string`, required): UUID or name.
  - `confirm` (`boolean`, required): Must be `true` to delete (safety guard matching `clapi_manage_collection`).
- **Behavior**: Stops server if running, removes from local storage, closes any open UI tab, returns `DeleteResultDto`.

### 2.7 `clapi_get_mock_traffic`
- **Arguments**:
  - `mockId` (`string`, required): UUID or name.
  - `limit` (`integer`, optional, default `25`, max `200`).
  - `method` (`string`, optional): Filter by HTTP method (e.g., `"POST"`).
  - `statusCode` (`integer`, optional): Filter by HTTP response status code (e.g., `404`).
  - `unmatchedOnly` (`boolean`, optional, default `false`): Return only unmatched incoming requests (`isMatched == false`).
  - `maxBodyLength` (`integer`, optional, default `4096`, max `65536`).
- **Security Rule**: Every entry's `requestHeaders`, `responseHeaders`, `requestBodyPreview`, and `responseBodyPreview` are passed through `SecretSanitizer`.
- **Returns**: `{ "mockId", "totalBuffered", "returnedCount", "entries": SanitizedMockTrafficEntryDto[] }`.

### 2.8 `clapi_clear_mock_traffic`
- **Arguments**:
  - `mockId` (`string`, required): UUID or name.
- **Returns**: `{ "mockId", "clearedCount": Int }`.

---

## 3. MCP Prompts (`McpPromptRegistry`)

1. **`create_mock_from_collection`**
   - Arguments: `collectionId` (required), `mockName` (optional), `port` (optional).
   - Injects the sanitized collection (`clapi://collections/{collectionId}`) and `clapi://mocks/schema`, instructing the agent to craft an HTTP mock server YAML covering the collection's HTTP endpoints, validate via `clapi_upsert_mock_server(validateOnly=true)`, save, and start it.
2. **`mock_unmatched_traffic`**
   - Arguments: `mockId` (required).
   - Injects the mock server's current YAML (`clapi://mocks/{mockId}`), `clapi://mocks/schema`, and recent unmatched traffic (`unmatchedOnly=true`), instructing the agent to add realistic routes via `clapi_patch_mock_route` for the missing endpoints.

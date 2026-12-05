# Contract: MCP Server Execution History Tools & Resources

**Feature**: `035-request-execution-history`  
**Module**: `:mcp-server` (implemented by both `AppStateWorkspaceBackend` and `HeadlessWorkspaceBackend`)

All history MCP endpoints are **strictly read-only** and enforce Clapi's **Zero-Exfiltration Secret Sanitization** and **UTF-8 Response Body Budgeting** invariants.

---

## 1. Tool: `clapi_list_history`

Returns a newest-first, paginated list of sanitized execution history summaries matching optional filters.

### Input Schema (JSON Schema)
```json
{
  "type": "object",
  "properties": {
    "collection": {
      "type": "string",
      "description": "Optional collection UUID or display name filter."
    },
    "requestId": {
      "type": "string",
      "description": "Optional originating request UUID or slash path (e.g., 'Collection/Folder/RequestName')."
    },
    "kind": {
      "type": "string",
      "enum": ["http", "graphql", "grpc", "rabbitmq", "websocket", "mcp"],
      "description": "Optional request protocol filter."
    },
    "method": {
      "type": "string",
      "description": "Optional HTTP method filter (e.g., 'GET', 'POST')."
    },
    "statusCategory": {
      "type": "string",
      "enum": ["success", "redirect", "client_error", "server_error", "network_error", "cancelled", "2xx", "3xx", "4xx", "5xx", "error"],
      "description": "Optional outcome category filter ('error' matches 4xx, 5xx, and network_error)."
    },
    "statusCode": {
      "type": "integer",
      "description": "Optional exact numeric status code filter (e.g., 200, 404, 500)."
    },
    "source": {
      "type": "string",
      "enum": ["ui", "test_suite", "mcp"],
      "description": "Optional execution trigger source filter."
    },
    "query": {
      "type": "string",
      "description": "Optional case-insensitive substring match against request name, sanitized URL, slashPath, or operation label."
    },
    "sinceEpochMs": {
      "type": "integer",
      "description": "Optional inclusive lower bound execution timestamp in epoch milliseconds."
    },
    "untilEpochMs": {
      "type": "integer",
      "description": "Optional inclusive upper bound execution timestamp in epoch milliseconds."
    },
    "limit": {
      "type": "integer",
      "description": "Maximum number of entries to return (default 25, clamped to 1..100)."
    },
    "offset": {
      "type": "integer",
      "description": "Zero-based pagination offset into matching entries (default 0)."
    }
  }
}
```

### Output Payload (`HistoryListResultDto`)
```json
{
  "totalCount": 42,
  "returnedCount": 25,
  "offset": 0,
  "limit": 25,
  "hasMore": true,
  "entries": [
    {
      "executionId": "c8f1a2d0-...",
      "originRequestId": "aedf73c0-...",
      "isAdHoc": false,
      "collectionId": "af2a4926-...",
      "collectionName": "DummyApiServer",
      "slashPath": "DummyApiServer/List Users",
      "source": "mcp",
      "kind": "http",
      "method": "GET",
      "operationLabel": null,
      "name": "List Users",
      "sanitizedUrl": "http://127.0.0.1:40589/users",
      "executedAtEpochMs": 1796470212588,
      "statusCode": 200,
      "statusText": "OK",
      "outcome": "success",
      "durationMs": 274,
      "responseSizeBytes": 278,
      "contentType": "application/json",
      "assertionTotal": 2,
      "assertionPassed": 2,
      "hasPayload": true,
      "payloadTruncated": false,
      "responseBinary": false
    }
  ]
}
```

---

## 2. Tool: `clapi_inspect_history`

Retrieves the full sanitized snapshot for a single historical execution by `executionId`, supporting optional JSONPath extraction and UTF-8 byte-offset pagination on the response body.

### Input Schema (JSON Schema)
```json
{
  "type": "object",
  "required": ["executionId"],
  "properties": {
    "executionId": {
      "type": "string",
      "description": "Unique execution UUID returned by clapi_list_history or clapi_execute_request."
    },
    "jsonPath": {
      "type": "string",
      "description": "Optional JSONPath expression applied to the captured JSON response body (e.g., '$.items[0].id')."
    },
    "byteOffset": {
      "type": "integer",
      "description": "UTF-8 byte offset into the response body or JSONPath result (default 0)."
    },
    "maxBodyLength": {
      "type": "integer",
      "description": "Maximum UTF-8 bytes returned for requestBodyPreview and responseBodyPreview (default 4096, clamped to 256..65536)."
    }
  }
}
```

### Output Payload (`HistoryInspectResultDto`)
```json
{
  "executionId": "c8f1a2d0-...",
  "originRequestId": "aedf73c0-...",
  "isAdHoc": false,
  "collectionId": "af2a4926-...",
  "collectionName": "DummyApiServer",
  "slashPath": "DummyApiServer/List Users",
  "source": "ui",
  "kind": "http",
  "method": "GET",
  "name": "List Users",
  "executedAtEpochMs": 1796470212588,
  "hasPayload": true,
  "payloadUnavailableReason": null,
  "request": {
    "url": "http://127.0.0.1:40589/users",
    "method": "GET",
    "kind": "http",
    "queryParams": [],
    "headers": [
      { "key": "Authorization", "value": "Bearer ********", "enabled": true, "secret": true, "description": "" }
    ],
    "authType": "BEARER",
    "authSummary": "Bearer (masked)",
    "bodyType": "NONE",
    "bodyPreview": "",
    "bodyOriginalBytes": 0,
    "bodyTruncated": false,
    "protocolExtras": {}
  },
  "response": {
    "statusCode": 200,
    "statusText": "OK",
    "errorMessage": null,
    "contentType": "application/json",
    "headers": [
      { "key": "Content-Type", "value": "application/json", "enabled": true, "secret": false, "description": "" }
    ],
    "bodyPreview": "[{\"id\":1,\"name\":\"Alice\"}]",
    "jsonPath": null,
    "byteOffset": 0,
    "returnedBytes": 25,
    "storedBytes": 25,
    "originalBytes": 25,
    "storedTruncated": false,
    "previewTruncated": false,
    "hasMore": false,
    "binary": false,
    "metrics": {
      "statusCode": 200,
      "responseTimeMs": 274,
      "responseSizeBytes": 278
    },
    "assertions": [],
    "scriptLogs": [],
    "scriptError": null
  }
}
```

### Error Behavior
- Missing `executionId` → structured tool error (`isError = true`, message `"Missing required argument 'executionId'."`).
- Unknown or evicted `executionId` → structured tool error (`isError = true`, message `"Execution history entry not found: <executionId>"`), never exposing stack traces or file paths.
- `jsonPath` requested on non-JSON, binary, or unavailable response body → structured tool error explaining why JSONPath cannot be evaluated.

---

## 3. MCP Resources (`McpResourceRegistry`)

- **Static resource**: `clapi://history` (`application/json`) — returns `HistoryListResultDto` for the 25 most recent sanitized executions.
- **Resource template**: `clapi://history/{executionId}` (`application/json`) — returns `HistoryInspectResultDto` with default body budgeting (`maxBodyLength = 4096`). Unknown `executionId` throws `NodeNotFoundException` mapped to JSON-RPC error `-32002` (Resource Not Found).

---

## 4. Backward-Compatible Extension to `ExecutionResultDto`

- Add optional nullable field `executionId: String? = null` to `ExecutionResultDto` returned by `clapi_execute_request` so MCP callers can immediately pass the recorded ID to `clapi_inspect_history`.

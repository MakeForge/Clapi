# MCP Multi-Protocol Mock Server Contract (`037-graphql-grpc-mock-servers`)

All extensions are strictly **additive** to `036-http-mock-servers`. Existing HTTP MCP tool names, resource URIs, and prompt names remain unchanged.

## 1. Resources (Unchanged URIs, Enriched Content)

| URI | Extension |
| :--- | :--- |
| `clapi://mocks` | `protocol` now reports `"http"`, `"graphql"`, or `"grpc"`; `routeCount` / `enabledRouteCount` reflect active routes (HTTP), operations (GraphQL), or methods (gRPC). |
| `clapi://mocks/schema` | Returns the updated multi-protocol JSON Schema, template reference covering HTTP/GraphQL/gRPC `req.*` tokens, and `examples` map containing copyable starter YAML for `http`, `graphql`, and `grpc` (keeping `exampleYaml` for HTTP backward compatibility). |
| `clapi://mocks/{mockId}` | Returns full YAML, revision, runtime status (`endpointUrl` is `http://127.0.0.1:<port>/graphql` for GraphQL, `127.0.0.1:<port>` for gRPC), and validation/proto compile issues. |
| `clapi://mocks/{mockId}/traffic` | Traffic entries include `protocol`, `operationLabel`, `responseStatusLabel`, and `responseTrailers`, with sensitive HTTP headers and gRPC metadata scrubbed via `SecretSanitizer`. |

## 2. Tools (Additive Parameters)

- **`clapi_list_mock_servers`**:
  - Adds optional `protocol: "http" | "graphql" | "grpc"` filter alongside `runningOnly` and `query`.
- **`clapi_upsert_mock_server`**:
  - Accepts `http`, `graphql`, and `grpc` YAML documents; validates schema + protocol semantic rules (and compiles `.proto` descriptors when `validateOnly: true` on gRPC mocks to catch proto errors early!).
- **`clapi_patch_mock_route`**:
  - Continues accepting HTTP `route` (`action: "upsert" | "delete"`, `routeId`, `method`, `path`).
  - Adds optional `graphqlOperation` (for `protocol: graphql`: `{ id?, name?, enabled?, operationType?, operationName, match?, delayMs?, response: { status?, headers?, data?, errors? } }`; `delete` matches by `routeId` or `operationName`).
  - Adds optional `grpcMethod` (for `protocol: grpc`: `{ id?, name?, enabled?, service, method, match?, delayMs?, response: { status?, statusMessage?, headers?, trailers?, body? } }`; `delete` matches by `routeId` or `service` + `method`).
  - Automatically hot-reloads the running HTTP, GraphQL, or gRPC server on valid patch.
- **`clapi_control_mock_server`**:
  - `start` / `stop` / `restart` works uniformly for HTTP, GraphQL, and gRPC servers; strictly enforces `127.0.0.1` loopback binding across all protocols; returns clear `.proto` compilation or port bind errors in `lastError`.
- **`clapi_get_mock_traffic`**:
  - Returns `protocol`, `operationLabel`, `responseStatusLabel`, `responseTrailers`, and `warnings` per entry; `pathContains` matches HTTP path, GraphQL operation name, or gRPC `Service/Method`; `SecretSanitizer` scrubs all HTTP headers, gRPC metadata, and known workspace secrets.
- **`clapi_get_mock_server`**, **`clapi_delete_mock_server`**, **`clapi_clear_mock_traffic`**:
  - Work uniformly across `http`, `graphql`, and `grpc`.

## 3. Prompts (Protocol-Aware)

- **`create_mock_from_collection(collectionId, mockName?, protocol?)`**:
  - Inspects requests in the collection; detects HTTP, GraphQL, or gRPC requests (or honors explicit `protocol`) and instructs the agent to generate the matching `clapiMock: "1.0.0"` YAML (including `.proto` references for gRPC collections).
- **`mock_unmatched_traffic(mockId)`**:
  - Reads the mock server's `protocol` and unmatched traffic (`404` for HTTP, GraphQL unmatched error for GraphQL, `UNIMPLEMENTED` for gRPC) and instructs the agent to patch missing routes, GraphQL operations, or gRPC methods via `clapi_patch_mock_route`.

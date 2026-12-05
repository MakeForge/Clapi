# Data Model: Local GraphQL and gRPC Mock Servers (`037-graphql-grpc-mock-servers`)

**Date**: 2026-12-05
**Feature**: [spec.md](./spec.md)

## 1. Portable YAML Domain Models (`:core-model`)

All models live in `io.github.makeforge.clapi.core.model.mockserver` and serialize cleanly with `kaml` (YAML) and `kotlinx.serialization` (JSON).

### `MockProtocol` (Extended)
```kotlin
enum class MockProtocol(val value: String) {
    @SerialName("http") HTTP("http"),
    @SerialName("graphql") GRAPHQL("graphql"),
    @SerialName("grpc") GRPC("grpc"),
}
```

### `MockServerDocument` (Extended Additively)
| Field | Type | Default | Applies To | Notes |
| :--- | :--- | :--- | :--- | :--- |
| `clapiMock` | `String` | `"1.0.0"` | All | Must be `"1.0.0"`. |
| `protocol` | `MockProtocol` | `HTTP` | All | `"http"`, `"graphql"`, or `"grpc"`. |
| `info` | `MockServerInfo` | required | All | `name` (1..120 chars), optional `description`. |
| `server` | `MockServerConfig` | default | All | `host` (default `"127.0.0.1"`), `port` (`0..65535`), `basePath` (HTTP), `cors` (HTTP/GraphQL), `environment` (optional env name). |
| `variables` | `List<MockVariable>` | `emptyList()` | All | Non-secret mock-scoped variables. |
| `routes` | `List<HttpMockRoute>` | `emptyList()` | `HTTP` | HTTP routes (unchanged from `036`). |
| `graphql` | `GraphQlMockConfig?` | `null` | `GRAPHQL` | GraphQL endpoint, optional SDL schema, and operation mocks. |
| `grpc` | `GrpcMockConfig?` | `null` | `GRPC` | Protobuf schema sources, reflection toggle, and RPC method mocks. |
| `extensions` | `Map<String, JsonElement>` | `emptyMap()` | All | Optional custom metadata. |

### GraphQL Mock Entities

#### `GraphQlMockConfig`
| Field | Type | Default | Validation |
| :--- | :--- | :--- | :--- |
| `endpoint` | `String` | `"/graphql"` | Must start with `/` (`^/.*`). |
| `schema` | `String?` | `null` | Optional inline GraphQL SDL for automatic `__schema`/`__type` introspection. |
| `schemaFile` | `String?` | `null` | Optional path to a `.graphql`/`.gql` SDL file (relative to synced repo mock dir or absolute). |
| `operations` | `List<GraphQlMockOperation>` | `emptyList()` | Ordered GraphQL operation mock rules. |

#### `GraphQlOperationType`
Values: `"query"`, `"mutation"`, `"*"` (case-insensitive normalized to lowercase).

#### `GraphQlMockMatch`
| Field | Type | Default | Description |
| :--- | :--- | :--- | :--- |
| `variables` | `Map<String, JsonElement>` | `emptyMap()` | Dotted variable path → expected scalar/JSON value (e.g., `"id": "404"`, `"filter.active": true`). All specified entries must match. |
| `headers` | `Map<String, String>` | `emptyMap()` | Case-insensitive incoming HTTP header name → expected value. |

#### `GraphQlMockError`
| Field | Type | Default | Description |
| :--- | :--- | :--- | :--- |
| `message` | `String` | required | Error message (supports `{{...}}` templates). |
| `path` | `List<String>` | `emptyList()` | Optional GraphQL error path segments. |
| `extensions` | `Map<String, JsonElement>` | `emptyMap()` | Optional GraphQL `extensions` payload (e.g., `code: "NOT_FOUND"`). |

#### `GraphQlMockResponse`
| Field | Type | Default | Validation |
| :--- | :--- | :--- | :--- |
| `status` | `Int` | `200` | `100..599` HTTP status code override. |
| `headers` | `List<MockHeader>` | `emptyList()` | Additional HTTP response headers (templated values). |
| `data` | `String?` | `null` | JSON object/value string for the GraphQL `"data"` field (supports `{{...}}` templates). Null omits or sets `"data": null`. |
| `errors` | `List<GraphQlMockError>` | `emptyList()` | Optional GraphQL `"errors"` array entries. |

#### `GraphQlMockOperation`
| Field | Type | Default | Validation |
| :--- | :--- | :--- | :--- |
| `id` | `String?` | `null` | Optional stable identifier for MCP patching & traffic attribution. |
| `name` | `String?` | `null` | Optional human-readable label. |
| `enabled` | `Boolean` | `true` | Disabled operations are skipped during routing. |
| `operationType` | `String` | `"query"` | `"query"`, `"mutation"`, or `"*"`. |
| `operationName` | `String` | required | Explicit operation name, root field name (for anonymous queries), or `"*"` wildcard. |
| `match` | `GraphQlMockMatch?` | `null` | Optional variable & header match predicates. |
| `delayMs` | `Long` | `0L` | `0..300000` ms artificial latency. |
| `response` | `GraphQlMockResponse` | default | Configured GraphQL response envelope. |

### gRPC Mock Entities

#### `InlineProtoFile`
| Field | Type | Validation | Description |
| :--- | :--- | :--- | :--- |
| `name` | `String` | Non-blank, ends with `.proto` | Virtual filename (e.g., `"users.proto"`), allowing cross-imports between inline protos. |
| `content` | `String` | Non-blank | Raw Protocol Buffers v2/v3 schema source text. |

#### `GrpcMockConfig`
| Field | Type | Default | Validation |
| :--- | :--- | :--- | :--- |
| `protoFiles` | `List<String>` | `emptyList()` | Local or Git-relative `.proto` file paths. |
| `importPaths` | `List<String>` | `emptyList()` | Optional `.proto` import search directories. |
| `inlineProtos` | `List<InlineProtoFile>` | `emptyList()` | Optional inline `.proto` definitions embedded directly in YAML. |
| `reflectionEnabled` | `Boolean` | `true` | Enables live hot-reloadable gRPC Server Reflection (`v1` & `v1alpha`). |
| `methods` | `List<GrpcMockMethod>` | `emptyList()` | Ordered unary RPC mock rules. |

*Semantic rule*: At least one entry in `protoFiles` or `inlineProtos` is required when `protocol == GRPC`.

#### `GrpcMockMatch`
| Field | Type | Default | Description |
| :--- | :--- | :--- | :--- |
| `body` | `Map<String, JsonElement>` | `emptyMap()` | Dotted JSON field path on incoming decoded protobuf message → expected value (e.g., `"user_id": "404"`). |
| `metadata` | `Map<String, String>` | `emptyMap()` | Case-insensitive incoming gRPC metadata key → expected value. |

#### `GrpcMockResponse`
| Field | Type | Default | Validation |
| :--- | :--- | :--- | :--- |
| `status` | `String` | `"OK"` | Standard gRPC status code enum (`OK`, `CANCELLED`, `UNKNOWN`, `INVALID_ARGUMENT`, `DEADLINE_EXCEEDED`, `NOT_FOUND`, `ALREADY_EXISTS`, `PERMISSION_DENIED`, `RESOURCE_EXHAUSTED`, `FAILED_PRECONDITION`, `ABORTED`, `OUT_OF_RANGE`, `UNIMPLEMENTED`, `INTERNAL`, `UNAVAILABLE`, `DATA_LOSS`, `UNAUTHENTICATED`). |
| `statusMessage` | `String?` | `null` | Optional gRPC status description (supports `{{...}}` templates). |
| `headers` | `List<MockHeader>` | `emptyList()` | Initial gRPC response metadata headers (templated values). |
| `trailers` | `List<MockHeader>` | `emptyList()` | Trailing gRPC response metadata (templated values). |
| `body` | `String` | `"{}"` | JSON representation of the protobuf response message (supports `{{...}}` templates). |

#### `GrpcMockMethod`
| Field | Type | Default | Validation |
| :--- | :--- | :--- | :--- |
| `id` | `String?` | `null` | Optional stable identifier for MCP patching & traffic attribution. |
| `name` | `String?` | `null` | Optional human-readable label. |
| `enabled` | `Boolean` | `true` | Disabled method rules are skipped during routing. |
| `service` | `String` | required | Fully qualified proto service name (e.g., `"users.UserService"`). |
| `method` | `String` | required | Unary RPC method name (e.g., `"GetUser"`). |
| `match` | `GrpcMockMatch?` | `null` | Optional request field & incoming metadata predicates. |
| `delayMs` | `Long` | `0L` | `0..300000` ms artificial latency. |
| `response` | `GrpcMockResponse` | default | Configured gRPC response status, metadata, and JSON message payload. |

## 2. Runtime & Traffic Models (`:core-model`)

### `MockTrafficEntry` (Extended Additively)
Existing fields remain 100% backward-compatible; additive fields default for HTTP:
- `protocol: MockProtocol = MockProtocol.HTTP`
- `operationLabel: String? = null` — e.g., `"GetUser"` (GraphQL) or `"users.UserService/GetUser"` (gRPC)
- `responseStatusLabel: String? = null` — e.g., `"200"` (HTTP/GraphQL) or `"OK"` / `"NOT_FOUND"` / `"UNIMPLEMENTED"` (gRPC)
- `responseTrailers: List<MockHeader> = emptyList()` — gRPC trailing metadata

### `StoredMockServerRecord` (Computed Helpers)
- `val protocol: MockProtocol get() = document?.protocol ?: MockProtocol.HTTP`
- `val activeRuleCount: Int`:
  - `HTTP` → `document.routes.count { it.enabled }`
  - `GRAPHQL` → `document.graphql?.operations?.count { it.enabled } ?: 0`
  - `GRPC` → `document.grpc?.methods?.count { it.enabled } ?: 0`

## 3. Compiled Hot-Reload Tables (`:mock-server`)

- `CompiledGraphQlMockTable`: immutable snapshot holding normalized `endpoint`, `cors`, `environment`, `variables`, optional parsed `GraphQlSdlSchema`, and specificity-ordered `List<CompiledGraphQlOperation>`. Stored in `AtomicReference<CompiledGraphQlMockTable>` inside `KtorGraphQlMockServerHost`.
- `CompiledGrpcMockTable`: immutable snapshot holding `environment`, `variables`, `reflectionEnabled`, compiled `List<Descriptors.FileDescriptor>`, `Map<String, Descriptors.MethodDescriptor>` (keyed by `"package.Service/Method"`), `JsonFormat.TypeRegistry`, raw serialized `Map<String, ByteArray>` descriptor protos (for Server Reflection), and specificity-ordered `Map<String, List<CompiledGrpcMethod>>`. Stored in `AtomicReference<CompiledGrpcMockTable>` inside `GrpcMockServerHost`.

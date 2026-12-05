---
title: gRPC Mock Server
description: Run local, zero-restart hot-reloading gRPC unary mock servers in Clapi with .proto or inlineProtos schemas, JSON-to-Protobuf encoding, status codes, metadata/trailers, and live Server Reflection.
---

# gRPC Mock Server

<p class="badges">
  <span class="badge badge-protocol">gRPC Unary</span>
  <span class="badge badge-protocol">Live Reflection v1/v1alpha</span>
  <span class="badge badge-security">Loopback Default</span>
</p>

## Overview

Clapi's **gRPC Mock Servers** (`protocol: grpc`) spin up a real Netty HTTP/2 gRPC server directly from `.proto` files or inline Protobuf definitions—no code generation, no external binaries, and no Docker required. Write human-readable JSON response templates in `mock.clapi.yaml`, and Clapi dynamically compiles your Protobuf descriptors, converts JSON templates into genuine wire-format Protobuf binary frames, exposes **live gRPC Server Reflection (`v1` & `v1alpha`)**, and hot-reloads both mock rules and `.proto` schemas with zero restart.

> [!NOTE]
> gRPC mock servers in `clapiMock: "1.0.0"` support **unary RPCs** and **live Server Reflection (`v1` and `v1alpha`)**. Server-streaming, client-streaming, and bidirectional streaming RPCs are planned for a future release.

## Quickstart

1. Open the **Mock Servers** section in Clapi's left sidebar, click **`+` (New Mock Server)**, and choose **gRPC Mock Server**.
2. Clapi creates a ready-to-run `protocol: grpc` starter YAML with an embedded `users.proto` under `grpc.inlineProtos` and sample `GetUser` unary method rules.
3. Click **Start** in the editor toolbar and copy the live `host:port` endpoint (for example, `127.0.0.1:50051`).
4. Open a gRPC request tab in Clapi (or use `grpcurl` / any standard gRPC client), discover services automatically via **Server Reflection**, and invoke `users.UserService/GetUser`.
5. Inspect incoming RPC calls in **Live Traffic** (`gRPC` badge, `Service/Method`, status code label such as `OK` / `NOT_FOUND` / `UNIMPLEMENTED`, request/response metadata, trailers, and JSON bodies).
6. Edit response bodies, status codes, trailers, or `.proto` definitions and press **`Ctrl+S` / `Cmd+S`** (or **Apply & Save**) to hot-reload live on the same port.

### Self-Contained Inline Proto Example

```yaml
clapiMock: "1.0.0"
protocol: grpc
info:
  name: "Greeter gRPC Mock"
  description: "Self-contained unary gRPC mock using inlineProtos and live Server Reflection"
server:
  host: "127.0.0.1"
  port: 0
grpc:
  reflectionEnabled: true
  inlineProtos:
    - name: greeter.proto
      content: |
        syntax = "proto3";
        package greeter;

        service Greeter {
          rpc SayHello (HelloRequest) returns (HelloReply);
        }

        message HelloRequest {
          string name = 1;
        }

        message HelloReply {
          string message = 1;
          int32 score = 2;
          bool verified = 3;
        }
  methods:
    - id: say-hello
      service: greeter.Greeter
      method: SayHello
      response:
        status: OK
        headers:
          - name: x-mock-server
            value: "clapi"
        trailers:
          - name: x-request-id
            value: "{{$guid}}"
        body: |
          {
            "message": "Hello, {{req.body.name | default: 'World'}}!",
            "score": {{$randomInt(1, 100)}},
            "verified": {{$randomBoolean}}
          }
```

## Protobuf Schema Sources: `protoFiles` vs `inlineProtos`

You can supply Protobuf schemas in two ways (and even combine them):

1. **`grpc.inlineProtos`**: Embed `.proto` files directly inside `mock.clapi.yaml`. Ideal for self-contained mocks, quick prototyping, and AI coding agents creating mocks via MCP without touching the filesystem.
2. **`grpc.protoFiles` + `grpc.importPaths`**: Reference `.proto` files on disk or committed alongside `mock.clapi.yaml` in a Git repository.
   - Relative paths (for example, `protos/billing.proto`) resolve relative to the mock server's Git directory (`<git-repo>/<sanitizedMockName>/`) for Git-synced mocks, or the workspace directory for local mocks.
   - Standard well-known types (`google/protobuf/timestamp.proto`, `google/protobuf/empty.proto`, `google/protobuf/struct.proto`, etc.) are automatically available via Clapi's bundled `protoc-jar` compiler.

```yaml
clapiMock: "1.0.0"
protocol: grpc
info:
  name: "Billing gRPC Mock"
server:
  host: "127.0.0.1"
  port: 0
grpc:
  reflectionEnabled: true
  protoFiles:
    - protos/billing.proto
  importPaths:
    - protos
  methods:
    - id: get-invoice
      service: billing.BillingService
      method: GetInvoice
      response:
        status: OK
        body: |
          {
            "invoice_id": "{{req.body.invoice_id}}",
            "status": "PAID"
          }
```

> [!TIP]
> **Strict Protobuf Type Fidelity**: Notice `"score": {{$randomInt(1, 100)}}` and `"verified": {{$randomBoolean}}` are unquoted JSON primitives. After template rendering, Clapi parses the rendered JSON into a typed `DynamicMessage` using `JsonFormat.parser()` so `int32`, `int64`, `bool`, `double`, `enum`, and nested messages are encoded accurately on the wire.

## Matching Rules, Status Codes & Metadata/Trailers

Enabled rules under `grpc.methods` match incoming unary RPCs on `(service, method)` with deterministic specificity:

1. Exact `service` and `method` match.
2. Rules with more `match.body` (dotted JSON paths into the decoded request message) and case-insensitive `match.metadata` predicates win over default fallback rules.
3. Declaration order breaks ties.
4. Unmatched RPCs return gRPC status **`UNIMPLEMENTED`** and are flagged **`Unmatched`** in **Live Traffic**.

### Supported gRPC Status Codes

`OK`, `CANCELLED`, `UNKNOWN`, `INVALID_ARGUMENT`, `DEADLINE_EXCEEDED`, `NOT_FOUND`, `ALREADY_EXISTS`, `PERMISSION_DENIED`, `RESOURCE_EXHAUSTED`, `FAILED_PRECONDITION`, `ABORTED`, `OUT_OF_RANGE`, `UNIMPLEMENTED`, `INTERNAL`, `UNAVAILABLE`, `DATA_LOSS`, `UNAUTHENTICATED`.

### Metadata Predicates, Error Status & Trailers Example

```yaml
clapiMock: "1.0.0"
protocol: grpc
info:
  name: "Users gRPC Mock"
server:
  host: "127.0.0.1"
  port: 0
grpc:
  reflectionEnabled: true
  inlineProtos:
    - name: users.proto
      content: |
        syntax = "proto3";
        package users;

        service UserService {
          rpc GetUser (GetUserRequest) returns (UserResponse);
        }

        message GetUserRequest {
          string user_id = 1;
        }

        message UserResponse {
          string id = 1;
          string name = 2;
        }
  methods:
    - id: user-not-found
      service: users.UserService
      method: GetUser
      match:
        body:
          user_id: "404"
      response:
        status: NOT_FOUND
        statusMessage: "User 404 does not exist"
        trailers:
          - name: x-error-code
            value: "USER_NOT_FOUND"

    - id: user-vip
      service: users.UserService
      method: GetUser
      match:
        metadata:
          x-tier: vip
      response:
        status: OK
        headers:
          - name: x-served-by
            value: "clapi-vip-mock"
        trailers:
          - name: x-caller
            value: "{{req.metadata.x-caller | default: 'anonymous'}}"
        body: |
          {
            "id": "{{req.body.user_id}}",
            "name": "VIP {{$randomFullName}}"
          }

    - id: user-default
      service: users.UserService
      method: GetUser
      response:
        status: OK
        body: |
          {
            "id": "{{req.body.user_id | default: '1'}}",
            "name": "{{$randomFullName}}"
          }
```

## Live gRPC Server Reflection (`v1` & `v1alpha`)

When `grpc.reflectionEnabled: true` (the default), Clapi serves both `grpc.reflection.v1.ServerReflection/ServerReflectionInfo` and `grpc.reflection.v1alpha.ServerReflection/ServerReflectionInfo` directly from the live hot-reloadable descriptor table:

- Test immediately with `grpcurl -plaintext 127.0.0.1:<port> list` or `grpcurl -plaintext 127.0.0.1:<port> describe greeter.Greeter`.
- In Clapi's own gRPC request tab, enable **Server Reflection** and point at `127.0.0.1:<port>` (TLS off) to browse services and auto-generate sample payloads.
- Hot-reloading an edited `.proto` immediately updates reflection results on the running server without restarting.
- Set `grpc.reflectionEnabled: false` to disable reflection on a mock server.

## Dynamic Templates in gRPC Responses

| Expression | Resolves To |
| :--- | :--- |
| `{{req.service}}` | Fully-qualified gRPC service name (e.g., `users.UserService`). |
| `{{req.method}}` | Unary RPC method name (e.g., `GetUser`). |
| `{{req.body}}` | Full decoded JSON representation of the incoming Protobuf request. |
| `{{req.body.user_id}}` | Dotted JSON path lookup into the decoded Protobuf request (supports nested messages and repeated indices like `req.body.items.0.sku`). |
| `{{req.metadata.x-caller}}` | Incoming gRPC request metadata value (matched case-insensitively). |

See [Dynamic Responses & Faker](/automation/mock-servers/dynamic-responses) for fallback defaults (`| default:`), Faker tokens, V8 dynamic variables, and secret isolation.

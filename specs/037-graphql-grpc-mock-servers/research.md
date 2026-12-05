# Research: Local GraphQL and gRPC Mock Servers (`037-graphql-grpc-mock-servers`)

**Date**: 2026-12-05
**Feature**: [spec.md](./spec.md)

## 1. Schema Evolution Strategy (`clapiMock: "1.0.0"`)

- **Decision**: Extend the existing `clapiMock: "1.0.0"` schema additively rather than introducing a breaking `2.0.0` version. Expand `protocol` enum from `["http"]` to `["http", "graphql", "grpc"]` (defaulting to `"http"` when omitted) and add optional top-level `graphql` and `grpc` configuration blocks alongside `routes`.
- **Rationale**:
  - Preserves 100% backward compatibility for every existing HTTP mock definition created under `036-http-mock-servers` (`clapiMock: "1.0.0"`).
  - Keeps OpenCollection v1.0.0 (`workspace.json`) completely untouched.
  - Allows semantic cross-field validation in `MockServerSerializer` (e.g., warning/rejecting `graphql` block on `protocol: grpc`, requiring at least one `.proto` file or inline proto on `protocol: grpc`) alongside Draft-07 JSON Schema structural validation.
- **Alternatives considered**:
  - *Bumping to `clapiMock: "2.0.0"`*: Rejected because it would split documentation, require dual schema loaders, and force migration on existing `1.0.0` HTTP mocks unnecessarily.
  - *Multi-protocol single document (HTTP + GraphQL + gRPC on one mock)*: Rejected because HTTP/1.1 + plaintext HTTP/2 (`h2c`) port multiplexing is fragile across clients and blurs port/lifecycle semantics in the UI and MCP tools.

## 2. GraphQL Mock Server Runtime & Introspection Engine

- **Decision**: Build `KtorGraphQlMockServerHost` on Clapi's existing `ktor-server-core` + `ktor-server-netty` dependencies inside `:mock-server`, paired with lightweight, pure-Kotlin `GraphQlDocumentParser` and `GraphQlSdlIntrospector` utilities (zero new external dependencies).
- **Rationale**:
  - GraphQL over HTTP (`POST /graphql` with `application/json` or `application/graphql`, `GET /graphql?query=...`, JSON batch arrays `[op1, op2]`, and CORS preflight) runs natively on Ktor Netty with identical lifecycle, loopback binding, and `AtomicReference<CompiledGraphQlMockTable>` hot-reload mechanics as `KtorHttpMockServerHost`.
  - Avoiding heavy third-party GraphQL Java frameworks (`graphql-java`, ~4 MB + ANTLR4 transitive dependencies) keeps Clapi's desktop fat JAR lean, startup instant, and avoids reflection/native-packaging headaches while supporting 100% of required mocking features:
    - Parsing operation type (`query`/`mutation`), operation name, and anonymous root selection field.
    - Detecting multi-operation ambiguity when `operationName` is omitted.
    - Parsing GraphQL SDL (`type`, `input`, `enum`, `interface`, `union`, `scalar`, `schema`, fields, arguments, non-null `!`, list `[...]`, descriptions) into standard `__schema` and `__type(name: "...")` introspection JSON compatible with Clapi's GraphQL client, GraphiQL, and Apollo tools.
- **Alternatives considered**:
  - *Adding `com.graphql-java:graphql-java`*: Rejected due to binary size bloat (~4 MB + ANTLR runtime) and overkill when we only need operation extraction and SDL introspection, not a full GraphQL resolver runtime.
  - *Regex-only operation name extraction*: Rejected because comments (`#`), string literals, fragments, and nested braces easily break naive regexes; a small lexer + recursive-descent parser (~250 LOC) is deterministic and easy to unit-test.

## 3. gRPC Mock Server Runtime (`grpc-netty-shaded` + Dynamic `FallbackHandlerRegistry`)

- **Decision**: Build `GrpcMockServerHost` on Clapi's already-shipped `grpc-netty-shaded` (`1.85.1`), `grpc-protobuf`, `grpc-stub`, `protobuf-java` (`4.36.2`), `protobuf-java-util`, and `protoc-jar` (`3.11.4`) inside `:mock-server`. Bind `NettyServerBuilder.forAddress(InetSocketAddress(host, port))` with a custom dynamic `HandlerRegistry` backed by `AtomicReference<CompiledGrpcMockTable>`.
- **Rationale**:
  - `NettyServerBuilder` + `fallbackHandlerRegistry` is the standard, battle-tested mechanism in gRPC-Java for serving dynamic protobuf services without code generation.
  - Reusing `ProtocJarParser` (extending it cleanly with a `parseProtoSources(protoFiles, inlineProtos, importPaths, baseDir)` helper) compiles both disk/Git-relative `.proto` files and inline `.proto` blocks (staged into a temporary directory so inline protos can even `import` sibling inline or disk protos!) into `DescriptorProtos.FileDescriptorSet` → `List<Descriptors.FileDescriptor>` + `JsonFormat.TypeRegistry`.
  - Every incoming unary RPC dynamically looks up its `MethodDescriptor` in the live `AtomicReference<CompiledGrpcMockTable>`, decodes the incoming `DynamicMessage` to JSON via `JsonFormat.printer().preservingProtoFieldNames()`, matches predicates (`match.body`, `match.metadata`), renders the templated JSON response via `MockTemplateRenderer`, parses the JSON back into `DynamicMessage` via `JsonFormat.parser().usingTypeRegistry(typeRegistry)`, attaches configured initial headers and trailing metadata via a `ServerInterceptor`, and completes with any standard `io.grpc.Status.Code`.
  - Swapping `AtomicReference<CompiledGrpcMockTable>` hot-reloads response bodies, delays, metadata, status codes, AND newly compiled `.proto` schemas on the exact same bound TCP port with zero server restart!
- **Alternatives considered**:
  - *Serving gRPC through Ktor*: Rejected — Ktor lacks native HTTP/2 trailing headers (`grpc-status`, `grpc-message`) and `application/grpc` length-prefixed framing.
  - *Static `ServerServiceDefinition` per start*: Rejected because static service definitions cannot hot-reload `.proto` schema changes without restarting the gRPC Netty server and dropping connections.

## 4. Live Hot-Reloadable gRPC Server Reflection

- **Decision**: Implement a lightweight dynamic gRPC Server Reflection handler (`grpc.reflection.v1.ServerReflection/ServerReflectionInfo` and `grpc.reflection.v1alpha.ServerReflection/ServerReflectionInfo`) directly inside `GrpcMockServerHost`'s `HandlerRegistry` reading from the live `AtomicReference<CompiledGrpcMockTable>` (enabled by default, toggleable via `grpc.reflectionEnabled: true | false`).
- **Rationale**:
  - Official `grpc-services` `ProtoReflectionService` queries `Server.getImmutableServices()`, which is static at server startup and **cannot see** services served dynamically via `fallbackHandlerRegistry` or hot-reloaded `.proto` schemas!
  - The reflection wire protocol (`ServerReflectionRequest` / `ServerReflectionResponse`) has only a handful of protobuf fields (`list_services`, `file_by_filename`, `file_containing_symbol`, returning `file_descriptor_proto` bytes already produced by `ProtocJarParser`). Implementing a clean bidirectional-streaming `ServerCallHandler` with `CodedInputStream`/`CodedOutputStream` (~160 LOC) requires **zero** new dependencies and reflects live hot-reloaded `.proto` descriptors immediately for `grpcurl`, Postman, and Clapi clients!
- **Alternatives considered**:
  - *Adding `io.grpc:grpc-services`*: Rejected because it does not support dynamic `fallbackHandlerRegistry` services or live hot-reload without restarting the server.

## 5. Unified Host Abstraction, Relative Schema Path Resolution & Template Context

- **Decision**:
  - Introduce a common `MockServerHost` interface implemented by `KtorHttpMockServerHost`, `KtorGraphQlMockServerHost`, and `GrpcMockServerHost`.
  - Provide an optional `mockBaseDirectoryProvider: (StoredMockServerRecord) -> String?` hook on `MockServerManager` so Git-synced mocks resolve relative `.proto`, `importPaths`, and `.graphql` schema paths against `<git-repo>/<sanitizedMockName>/` (and local mocks resolve relative to the workspace storage directory).
  - Extend `MockRequestTemplateContext` with protocol-specific fields (`graphqlOperationName`, `graphqlOperationType`, `graphqlQuery`, `graphqlVariablesJson`, `grpcService`, `grpcMethod`, `grpcMetadata`) inside `MockTemplateRenderer`, keeping the exact same `| default:` filter, precedence order, V8 dynamic variable semaphore/timeout, and zero-secret-exfiltration blocklist across all three protocols.
- **Rationale**: Single source of truth for lifecycle, templating, secret isolation, traffic logging, and Git sync across HTTP, GraphQL, and gRPC.

## 6. MCP Server & Desktop UI Continuity

- **Decision**:
  - Keep all 8 existing MCP tool names, 4 resource URIs, and 2 prompt names unchanged, extending them additively with `protocol` filtering (`clapi_list_mock_servers`), GraphQL/gRPC starter schemas in `clapi://mocks/schema`, GraphQL operation / gRPC method patching in `clapi_patch_mock_route`, and protocol-aware sanitized traffic fields in `clapi_get_mock_traffic` & `clapi://mocks/{mockId}/traffic`.
  - Keep the minimal YAML-first Desktop UI: upgrade Sidebar `+ New Mock Server` to offer **HTTP**, **GraphQL**, and **gRPC** starter templates, render distinct `HTTP` / `GQL` / `gRPC` badges, and render protocol-aware rows in `MockTrafficPanel`.
- **Rationale**: Zero breaking changes for existing HTTP mock users or MCP agents, minimal UI complexity, and uniform developer/agent ergonomics.

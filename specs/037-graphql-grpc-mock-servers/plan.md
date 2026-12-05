# Implementation Plan: Local GraphQL and gRPC Mock Servers

**Branch**: `037-graphql-grpc-mock-servers` | **Date**: 2026-12-05 | **Spec**: [spec.md](./spec.md)

**Input**: Feature specification from `/specs/037-graphql-grpc-mock-servers/spec.md`

## Summary

Extend Clapi's standalone local mock server engine (`036-http-mock-servers`) additively to support **GraphQL** (`protocol: graphql`) and **gRPC unary** (`protocol: grpc`) mock servers alongside HTTP (`protocol: http`) under the unified `clapiMock: "1.0.0"` YAML schema — with **zero new external dependencies**:
- **GraphQL**: Runs on Clapi's existing Ktor Netty engine (`KtorGraphQlMockServerHost`) with a lightweight pure-Kotlin GraphQL document & SDL parser supporting `POST`/`GET`, batch requests, explicit/inferred `operationName` & root-field matching, variable/header match predicates, GraphQL `data`/`errors` envelopes, automatic `__schema`/`__type` introspection from optional SDL, CORS, delays, and atomic zero-restart hot-reload.
- **gRPC**: Runs on Clapi's existing `grpc-netty-shaded`, `protobuf-java`, `protobuf-java-util`, and `protoc-jar` stack (`GrpcMockServerHost`) using a dynamic `HandlerRegistry` backed by `AtomicReference<CompiledGrpcMockTable>`, compiling local/Git-relative `.proto` files and/or inline YAML `.proto` definitions, decoding/encoding `DynamicMessage` ↔ JSON transparently, supporting all standard gRPC status codes, initial/trailing metadata, body/metadata predicates, live hot-reloadable gRPC Server Reflection (`v1` & `v1alpha`), and zero-restart hot-reload.
- **Unified Templating, MCP, UI, Git Sync & Docs**: Reuses `MockTemplateRenderer` (extended with GraphQL `req.variables.*`/`req.operationName` and gRPC `req.body.*`/`req.metadata.*`/`req.service`/`req.method`, preserving strict zero-secret-exfiltration), extends existing MCP resources/tools/prompts additively, adds a protocol selector (`HTTP` / `GraphQL` / `gRPC`) & protocol-aware traffic inspector to the minimal YAML-first UI, resolves relative `.proto`/`.graphql` paths inside Git-synced repos, and ships schema-verified VitePress guides for GraphQL and gRPC mock servers.

## Technical Context

**Language/Version**: Kotlin `2.4.10` (KMP targeting `jvm("desktop")`), JDK 25 toolchain
**Primary Dependencies**: Existing repo dependencies ONLY — Ktor Server Netty `3.6.1` (`ktor-server-core`, `ktor-server-netty`), gRPC `1.85.1` (`grpc-netty-shaded`, `grpc-protobuf`, `grpc-stub`), Protobuf `4.36.2` (`protobuf-java`, `protobuf-java-util`), `protoc-jar` `3.11.4`, `kaml` `0.104.0`, `networknt-json-schema` `3.0.9`, `javet` `6.0.3`, `kotlinx.serialization` `1.8.1`, Compose Multiplatform `1.13.0`
**Storage**: Standalone `mock-servers.json` (`DefaultMockServerRepository`), `private-state.json` (local overrides), and Git-synced `<repo>/<sanitizedMockName>/mock.clapi.yaml` (+ optional relative `.proto`/`.graphql` files); OpenCollection v1.0.0 `workspace.json` untouched
**Testing**: `kotlin-test`, `kotlinx-coroutines-test`, `ktor-server-test-host`, `NettyDynamicGrpcClient` / gRPC client integration tests, Compose Desktop `createComposeRule`, VitePress build, and `verifyPackagedRuntime`
**Target Platform**: Desktop JVM (Linux, macOS, Windows) + headless CLI (`--mcp`)
**Project Type**: Multi-module Kotlin Multiplatform desktop application
**Performance Goals**: Atomic hot-reload < 1s; GraphQL/gRPC mock response overhead < 25ms (excluding configured `delayMs` and cold `.proto` compile); bounded traffic memory (200 entries, 64 KB preview cap)
**Constraints**: Zero new third-party dependencies; 100% backward compatibility for existing `protocol: http` mock servers; 100% OpenCollection v1.0.0 compliance; loopback (`127.0.0.1`) default & strict MCP loopback enforcement; zero secret exfiltration (`secret: true` and external vaults blocked)
**Scale/Scope**: Additive changes across `:core-model`, `:core-network`, `:core-storage`, `:mock-server`, `:mcp-server`, `:ui-shared`, `:ui-desktop`, `:qa-tests`, and `docs/`

## Constitution Check

*GATE: Passed pre-research and re-verified post-design.*

1. **Library-First & Module Separation**: All GraphQL and gRPC mock server engines, parsers, reflection, and routing live inside the headless `:mock-server` module with zero UI dependencies; `:core-model` owns pure serializable models; `:core-storage` owns schema validation & serialization.
2. **CLI / Headless & MCP First-Class Parity**: Every GraphQL and gRPC capability works identically in headless `--mcp` CLI mode (`HeadlessWorkspaceBackend`) and Desktop GUI (`AppStateWorkspaceBackend`) via the shared `MockServerManager` + `MockServerMcpBridge`.
3. **Test-First & Integration Coverage**: Dedicated unit + live network integration tests for GraphQL (`GraphQlDocumentParserTest`, `GraphQlMockServerHostTest`), gRPC (`GrpcProtoSchemaLoaderTest`, `GrpcMockServerHostTest` including reflection & hot-reload), MCP (`MockServerMcpToolsTest`, `MockServerDocsValidationTest`), Desktop UI (`MockServerUiTest`), and Git Sync (`MockServerGitSyncIntegrationTest`).
4. **Security & Zero-Secret-Exfiltration**: Enforced uniformly across HTTP, GraphQL, and gRPC in `MockTemplateRenderer`, `MockServerManager` (`enforceLoopback`), and `SecretSanitizer`.
5. **Simplicity / YAGNI**: Zero new dependencies (pure-Kotlin GraphQL parser/introspector & lightweight dynamic gRPC reflection over `CodedInputStream`/`CodedOutputStream`); minimal YAML-first UI extended cleanly without premature visual form builders.

## Project Structure

### Documentation (this feature)

```text
specs/037-graphql-grpc-mock-servers/
├── plan.md                                                    # This file
├── spec.md                                                    # Feature specification
├── research.md                                                # Phase 0 technical decisions
├── data-model.md                                              # Multi-protocol domain & runtime models
├── quickstart.md                                              # End-to-end validation guide
├── checklists/
│   └── requirements.md                                        # Spec quality checklist (16/16 PASS)
└── contracts/
    ├── clapi-mock-v1.0.0-multi-protocol.schema.json           # Additive Draft-07 schema
    ├── mcp-multi-protocol-mock-contract.md                    # Additive MCP resources/tools/prompts contract
    └── template-and-matching-contract.md                      # GraphQL/gRPC matching & templating spec
```

### Source Code (repository root)

```text
core-model/src/commonMain/kotlin/io/github/makeforge/clapi/core/model/mockserver/
├── MockServerModels.kt                    # Extend MockProtocol (HTTP, GRAPHQL, GRPC) + GraphQlMock* & GrpcMock* models
└── MockRuntimeModels.kt                   # Extend MockTrafficEntry (protocol, operationLabel, responseStatusLabel, responseTrailers)

core-network/src/desktopMain/kotlin/io/github/makeforge/clapi/core/network/grpc/
└── ProtocJarParser.kt                     # Add parseProtoSources(protoFiles, inlineProtos, importPaths, baseDir)

core-storage/
├── src/commonMain/resources/mockserver/
│   └── clapi_mock_v1.0.0.json             # Update embedded Draft-07 schema additively with graphql & grpc defs
└── src/commonMain/kotlin/io/github/makeforge/clapi/core/storage/mockserver/
    └── MockServerSerializer.kt            # Protocol-aware semantic validation + starterYaml(name, port, protocol)

mock-server/
├── build.gradle.kts                       # Add existing grpc-netty-shaded, grpc-protobuf, grpc-stub, protobuf-java, protobuf-java-util, protoc-jar
├── src/commonMain/kotlin/io/github/makeforge/clapi/mock/server/
│   ├── MockServerHost.kt                  # Unified host interface (HTTP, GraphQL, gRPC)
│   ├── MockTemplateRenderer.kt            # Extend MockRequestTemplateContext for GraphQL req.variables.*/operation* & gRPC req.body.*/metadata.*
│   ├── MockServerManager.kt               # Multi-protocol start/stop/hot-reload, patchGraphQlOperation, patchGrpcMethod, baseDir resolver
│   ├── graphql/
│   │   ├── GraphQlDocumentParser.kt       # Pure-Kotlin GraphQL operation & root-field extractor
│   │   ├── GraphQlSdlIntrospector.kt      # Pure-Kotlin SDL parser -> __schema & __type introspection JSON
│   │   ├── GraphQlMockRouter.kt           # CompiledGraphQlMockTable & deterministic variable/header specificity matching
│   │   └── KtorGraphQlMockServerHost.kt   # Ktor Netty host (POST JSON/batch/raw, GET, CORS, delays, hot-reload)
│   └── grpc/
│       ├── GrpcProtoSchemaLoader.kt       # Compiles disk/Git-relative & inline .proto files into FileDescriptors + TypeRegistry
│       ├── GrpcMockRouter.kt              # CompiledGrpcMockTable & body/metadata specificity matching
│       ├── GrpcDynamicReflectionHandler.kt # Live hot-reloadable ServerReflection v1 & v1alpha handler
│       └── GrpcMockServerHost.kt          # NettyServerBuilder + FallbackHandlerRegistry + Metadata interceptor + DynamicMessage <-> JSON
└── src/commonTest/kotlin/io/github/makeforge/clapi/mock/server/
    ├── GraphQlDocumentParserTest.kt
    ├── GraphQlMockServerHostTest.kt
    └── GrpcMockServerHostTest.kt

mcp-server/src/commonMain/kotlin/io/github/makeforge/clapi/mcp/server/
├── backend/
│   ├── McpWorkspaceBackend.kt             # Additive protocol filter, GraphQL/gRPC patch inputs, multi-protocol schema examples & traffic fields
│   ├── MockServerMcpBridge.kt             # Multi-protocol schema resource, GraphQL/gRPC patch & metadata sanitization
│   └── HeadlessWorkspaceBackend.kt        # Wire mockBaseDirectoryProvider for Git/local relative schema paths
├── tools/MockServerTools.kt               # Expose protocol filter & graphqlOperation/grpcMethod patch schemas
└── prompts/McpPromptRegistry.kt           # Protocol-aware create_mock_from_collection & mock_unmatched_traffic

ui-shared/src/commonMain/
├── kotlin/io/github/makeforge/clapi/ui/shared/
│   ├── state/AppState.kt                  # Wire mockBaseDirectoryProvider for Git-synced relative .proto/.graphql paths
│   ├── platform/DocsLinks.kt              # Add mockServersGraphql & mockServersGrpc helpers
│   └── components/
│       ├── RequestTabsBar.kt              # Protocol-specific tab badges (HTTP / GQL / gRPC)
│       ├── sidebar/SidebarMockServersSection.kt # Protocol picker menu (+ New HTTP / GraphQL / gRPC Mock) & protocol badges
│       └── mockserver/
│           ├── MockServerEditor.kt        # Protocol badge, protocol-aware docs link, schema/proto error banner
│           └── MockTrafficPanel.kt        # Protocol-aware rows (HTTP method/path, GQL opType/opName, gRPC Service/Method + status label + trailers)
└── resources/i18n/{en,de,es,fr}.json      # Localized protocol creation & traffic labels (exact 4-locale parity)

ui-desktop/src/desktopTest/kotlin/io/github/makeforge/clapi/ui/desktop/
└── MockServerUiTest.kt                    # Extend with GraphQL & gRPC creation, start, traffic inspection, and hot-reload tests

qa-tests/src/jvmTest/kotlin/io/github/makeforge/clapi/qa/
└── MockServerGitSyncIntegrationTest.kt    # Extend with Git-synced gRPC mock + relative .proto file & live pull hot-reload test
```

**Structure Decision**: Reuse the existing multi-module KMP layout established in `036-http-mock-servers` (`:core-model` → `:core-storage` / `:core-network` → `:mock-server` → `:mcp-server` / `:ui-shared` → `:ui-desktop`), grouping GraphQL and gRPC engine implementations into clean `graphql/` and `grpc/` packages inside `:mock-server`.

### Documentation Impact (`docs/`)

- **Impact**: Add + Extend — Adds two major user-facing mock server protocols (GraphQL and gRPC) that directly expand the existing `/mock-servers/` documentation section.
- **Pages**:
  - **Add**: `docs/mock-servers/graphql.md` (GraphQL mock setup, `POST`/`GET`/batch, operation matching, variable predicates, error simulation, SDL introspection, dynamic `req.variables.*`)
  - **Add**: `docs/mock-servers/grpc.md` (gRPC mock setup, `.proto` file & inline proto definitions, unary RPC matching, gRPC status codes & headers/trailers, dynamic `req.body.*`/`req.metadata.*`, Server Reflection)
  - **Extend**: `docs/.vitepress/config.mts` (register GraphQL & gRPC pages in top nav & `/mock-servers/` sidebar)
  - **Extend**: `docs/mock-servers/index.md`, `docs/mock-servers/yaml-reference.md`, `docs/mock-servers/dynamic-responses.md`, `docs/mock-servers/git-sync.md`, `docs/mock-servers/mcp-automation.md`, `docs/automation/mcp-server.md`, `FEATURES.md`
  - **Automated Verification**: `MockServerDocsValidationTest` automatically validates every `clapiMock` YAML block in the new and updated pages against `MockServerSchemaValidator` and verifies `cd docs && npm run docs:build`.

## Complexity Tracking

No Constitution violations — zero new dependencies, zero breaking changes, clean separation across existing modules.

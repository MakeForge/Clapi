---

description: "Executable task list for Local GraphQL and gRPC Mock Servers (037-graphql-grpc-mock-servers)"
---

# Tasks: Local GraphQL and gRPC Mock Servers

**Input**: Design documents from `/specs/037-graphql-grpc-mock-servers/`
**Prerequisites**: [plan.md](./plan.md), [spec.md](./spec.md), [research.md](./research.md), [data-model.md](./data-model.md), [contracts/](./contracts/), [quickstart.md](./quickstart.md)

**Tests**: Unit, integration, MCP contract, Compose Desktop UI, Git sync, and automated documentation validation tests are included to verify every user story independently and guarantee zero HTTP regressions.

**Organization**: Tasks are grouped by user story in priority order. Each story is independently implementable and testable.

## Format: `[ID] [P?] [Story] Description`

- **[P]**: Can run in parallel (different files, no dependencies on incomplete tasks)
- **[Story]**: Maps directly to user stories in `spec.md` (`[US1]`–`[US6]`)

---

## Phase 1: Setup (Shared Build & Schema Infrastructure)

**Purpose**: Wire existing gRPC/Protobuf dependencies into `:mock-server` and update the embedded Draft-07 multi-protocol schema.

- [X] T001 Add existing catalog dependencies (`libs.grpc.netty.shaded`, `libs.grpc.protobuf`, `libs.grpc.stub`, `libs.protobuf.java`, `libs.protobuf.java.util`, `libs.protoc.jar`, `libs.coroutines.guava`) to `commonMain.dependencies` in `mock-server/build.gradle.kts` (zero new external libraries)
- [X] T002 [P] Update the embedded Draft-07 JSON Schema additively to allow `protocol: ["http", "graphql", "grpc"]` plus `graphql` (`GraphQlMockConfig`, `GraphQlMockOperation`, `GraphQlMockMatch`, `GraphQlMockError`, `GraphQlMockResponse`) and `grpc` (`GrpcMockConfig`, `InlineProtoFile`, `GrpcMockMethod`, `GrpcMockMatch`, `GrpcMockResponse`) matching `contracts/clapi-mock-v1.0.0-multi-protocol.schema.json` in `core-storage/src/commonMain/resources/mockserver/clapi_mock_v1.0.0.json`

---

## Phase 2: Foundational (Blocking Multi-Protocol Core Models, Serialization & Host Abstraction)

**Purpose**: Establish shared multi-protocol domain models, validation, starter YAML generators, host abstraction, template context, and multi-source `.proto` compilation before implementing GraphQL and gRPC engines.

**⚠️ CRITICAL**: Must complete before User Stories 1–6.

- [X] T003 [P] Extend `MockProtocol` with `GRAPHQL("graphql")` and `GRPC("grpc")` and add serializable models `GraphQlMockConfig` (`endpoint` default `"/graphql"`, `schema`, `schemaFile`, `operations`), `GraphQlMockOperation` (`operationType` in `["query", "mutation", "*"]`, `operationName`, `match`, `delayMs` `0..300000`, `response`), `GraphQlMockMatch`, `GraphQlMockError`, `GraphQlMockResponse` (`status` `100..599`), `InlineProtoFile` (`name` ending in `.proto`, `content`), `GrpcMockConfig` (`protoFiles`, `importPaths`, `inlineProtos`, `reflectionEnabled` default `true`, `methods`), `GrpcMockMethod`, `GrpcMockMatch`, and `GrpcMockResponse` (`status` standard gRPC status code enum, `statusMessage`, `headers`, `trailers`, `body` default `"{}"`) to `MockServerDocument` in `core-model/src/commonMain/kotlin/io/github/makeforge/clapi/core/model/mockserver/MockServerModels.kt`
- [X] T004 [P] Extend `MockTrafficEntry` additively with `protocol: MockProtocol = MockProtocol.HTTP`, `operationLabel: String? = null`, `responseStatusLabel: String? = null`, `responseTrailers: List<MockHeader> = emptyList()`, and add `protocol` & `activeRuleCount` helpers to `StoredMockServerRecord` in `core-model/src/commonMain/kotlin/io/github/makeforge/clapi/core/model/mockserver/MockRuntimeModels.kt`
- [X] T005 Update `MockServerSerializer` with protocol-specific semantic validation (rejecting mismatched protocol blocks, requiring at least one `protoFiles` or `inlineProtos` entry for `protocol: grpc`, validating gRPC status codes) and `starterYaml(name, port, protocol: MockProtocol = MockProtocol.HTTP)` generating valid HTTP, GraphQL, and gRPC starter YAML documents in `core-storage/src/commonMain/kotlin/io/github/makeforge/clapi/core/storage/mockserver/MockServerSerializer.kt`
- [X] T006 [P] Extract a unified `MockServerHost` interface (`actualPort`, `endpointUrl`, `isRunning`, `start()`, `stop(gracePeriodMillis, timeoutMillis)`) in `mock-server/src/commonMain/kotlin/io/github/makeforge/clapi/mock/server/MockServerHost.kt` and have `KtorHttpMockServerHost` implement it in `mock-server/src/commonMain/kotlin/io/github/makeforge/clapi/mock/server/KtorHttpMockServerHost.kt`
- [X] T007 [P] Extend `MockRequestTemplateContext` and `MockTemplateRenderer` with GraphQL (`req.operationName`, `req.operationType`, `req.query`, `req.variables.<path>`, `req.headers.<name>`) and gRPC (`req.service`, `req.method`, `req.body`, `req.body.<path>`, `req.metadata.<name>`) resolution while preserving `| default:` fallback, precedence order, and strict `secret: true` / `_secret.*` blocking in `mock-server/src/commonMain/kotlin/io/github/makeforge/clapi/mock/server/MockTemplateRenderer.kt`
- [X] T008 [P] Add `parseProtoSources(protoFiles: List<String>, inlineProtos: List<Pair<String, String>>, includePaths: List<String>, baseDir: String?)` to `ProtocJarParser` (staging inline `.proto` files alongside disk/Git-relative `.proto` files and compiling them together into a combined `DescriptorProtos.FileDescriptorSet`) in `core-network/src/desktopMain/kotlin/io/github/makeforge/clapi/core/network/grpc/ProtocJarParser.kt`, and extend `core-storage/src/commonTest/kotlin/io/github/makeforge/clapi/core/storage/mockserver/MockServerStorageTest.kt` to verify GraphQL, gRPC, and backward-compatible HTTP schema validation

**Checkpoint**: Foundation compiles and passes `rtk gradlew :core-model:allTests :core-network:allTests :core-storage:allTests`.

---

## Phase 3: User Story 1 - Define, Run, and Live-Reload a Local GraphQL Mock Server (Priority: P1) 🎯 MVP

**Goal**: Run embedded local GraphQL mock servers over HTTP (`POST` JSON/batch/raw & `GET`), parse explicit or anonymous operations, match variable/header predicates deterministically, answer `__schema`/`__type` introspection from optional SDL, and support atomic zero-restart hot-reload.

**Independent Test**: Start a GraphQL mock server from YAML with queries, mutations, variable predicates, GraphQL `errors`, optional SDL schema, and CORS; execute `POST` (single + batch + `application/graphql`) and `GET` calls; verify deterministic matching, introspection answers, unmatched error responses, traffic logging, and live hot-reload on YAML update.

### Implementation for User Story 1

- [X] T009 [P] [US1] Implement pure-Kotlin `GraphQlDocumentParser` (lexing comments/strings/braces, extracting all `query`/`mutation` operation definitions, explicit operation names, anonymous root selection fields, detecting multi-operation ambiguity when `operationName` is omitted, and detecting `__schema`/`__type` introspection selections) in `mock-server/src/commonMain/kotlin/io/github/makeforge/clapi/mock/server/graphql/GraphQlDocumentParser.kt`
- [X] T010 [P] [US1] Implement pure-Kotlin `GraphQlSdlIntrospector` (parsing GraphQL SDL `type`, `input`, `enum`, `interface`, `union`, `scalar`, `schema` definitions into standard `__schema` and `__type(name: "...")` JSON introspection responses compatible with Clapi's GraphQL client and standard GraphQL tooling) in `mock-server/src/commonMain/kotlin/io/github/makeforge/clapi/mock/server/graphql/GraphQlSdlIntrospector.kt`
- [X] T011 [US1] Implement `GraphQlMockRouter` (`CompiledGraphQlMockTable`, loading optional `schemaFile` relative to mock base dir or inline `schema`, specificity scoring: exact `operationType` +1000, exact `operationName` +500, matched `match.variables` dotted predicates +10 each, matched `match.headers` case-insensitive predicates +5 each, declaration order tie-break) in `mock-server/src/commonMain/kotlin/io/github/makeforge/clapi/mock/server/graphql/GraphQlMockRouter.kt`
- [X] T012 [US1] Implement `KtorGraphQlMockServerHost : MockServerHost` using `AtomicReference<CompiledGraphQlMockTable>`, handling `POST` (`application/json` single & batch arrays, `application/graphql`), `GET` (`query`, `operationName`, `variables`), CORS preflight, automatic SDL introspection fallback, `delayMs`, templated `data`/`errors`/headers, unmatched GraphQL error envelopes, and `MockTrafficBuffer` recording with `protocol = GRAPHQL` in `mock-server/src/commonMain/kotlin/io/github/makeforge/clapi/mock/server/graphql/KtorGraphQlMockServerHost.kt`
- [X] T013 [US1] Wire `MockProtocol.GRAPHQL` compilation, start/stop, atomic live hot-reload, `createFromStarter(protocol = MockProtocol.GRAPHQL)`, and `patchGraphQlOperation(idOrName, action, operationId, operation, operationName)` into `mock-server/src/commonMain/kotlin/io/github/makeforge/clapi/mock/server/MockServerManager.kt`

### Tests for User Story 1

- [X] T014 [P] [US1] Add unit tests covering named/anonymous queries, mutations, comments/fragments, multi-operation ambiguity detection, and SDL `__schema`/`__type` introspection in `mock-server/src/commonTest/kotlin/io/github/makeforge/clapi/mock/server/GraphQlDocumentParserTest.kt`
- [X] T015 [P] [US1] Add live Ktor Netty integration tests covering `POST`/`GET`/batch GraphQL requests, variable & header predicate precedence, GraphQL `errors` simulation, SDL introspection, CORS, `delayMs`, unmatched operation logging, invalid edit retention, and zero-restart hot-reload in `mock-server/src/commonTest/kotlin/io/github/makeforge/clapi/mock/server/GraphQlMockServerHostTest.kt`

**Checkpoint**: User Story 1 passes `rtk gradlew :mock-server:allTests`.

---

## Phase 4: User Story 2 - Define, Run, and Live-Reload a Local gRPC Mock Server (Priority: P1)

**Goal**: Run embedded plaintext HTTP/2 (`h2c`) gRPC unary mock servers compiled dynamically from local/Git-relative `.proto` files and/or inline YAML `.proto` definitions, converting JSON mock payloads to binary `DynamicMessage` wire format with custom status codes, initial/trailing metadata, live hot-reloadable Server Reflection (`v1` & `v1alpha`), and zero-restart hot-reload.

**Independent Test**: Start a gRPC mock server backed by inline and file-based `.proto` definitions; invoke unary RPCs with `NettyDynamicGrpcClient`; verify binary protobuf responses, custom status codes (`OK`, `NOT_FOUND`, `UNAUTHENTICATED`), initial headers and trailing metadata, body/metadata predicates, `UNIMPLEMENTED` on unmocked methods, Server Reflection queries (`v1` and `v1alpha`), and zero-restart hot-reload of responses and `.proto` changes.

### Implementation for User Story 2

- [X] T016 [P] [US2] Implement `GrpcProtoSchemaLoader` compiling `GrpcMockConfig.protoFiles` (resolved relative to mock base dir when non-absolute), `importPaths`, and `inlineProtos` via `ProtocJarParser.parseProtoSources` into `List<Descriptors.FileDescriptor>`, `Map<String, Descriptors.MethodDescriptor>`, `JsonFormat.TypeRegistry`, and serialized file descriptor proto bytes (for Server Reflection) in `mock-server/src/commonMain/kotlin/io/github/makeforge/clapi/mock/server/grpc/GrpcProtoSchemaLoader.kt`
- [X] T017 [P] [US2] Implement `GrpcMockRouter` (`CompiledGrpcMockTable`, matching incoming `package.Service/Method` calls with specificity scoring: `match.body` dotted JSON predicates +10 each, `match.metadata` case-insensitive predicates +5 each, declaration order tie-break) in `mock-server/src/commonMain/kotlin/io/github/makeforge/clapi/mock/server/grpc/GrpcMockRouter.kt`
- [X] T018 [P] [US2] Implement `GrpcDynamicReflectionHandler` serving live hot-reloadable gRPC Server Reflection (`grpc.reflection.v1.ServerReflection/ServerReflectionInfo` and `grpc.reflection.v1alpha.ServerReflection/ServerReflectionInfo`: `list_services`, `file_by_filename`, `file_containing_symbol`) directly from `AtomicReference<CompiledGrpcMockTable>` via Protobuf `CodedInputStream`/`CodedOutputStream` in `mock-server/src/commonMain/kotlin/io/github/makeforge/clapi/mock/server/grpc/GrpcDynamicReflectionHandler.kt`
- [X] T019 [US2] Implement `GrpcMockServerHost : MockServerHost` using `NettyServerBuilder.forAddress(InetSocketAddress(host, port))`, dynamic `HandlerRegistry` (`fallbackHandlerRegistry`) backed by `AtomicReference<CompiledGrpcMockTable>`, metadata `ServerInterceptor` capturing incoming metadata and attaching initial response headers, `DynamicMessage` ↔ `JsonFormat` conversion, custom gRPC `Status.Code` + `statusMessage` + trailing `Metadata`, `delayMs`, `UNIMPLEMENTED` fallback, `INTERNAL` error handling on invalid response JSON, and `MockTrafficBuffer` recording with `protocol = GRPC` in `mock-server/src/commonMain/kotlin/io/github/makeforge/clapi/mock/server/grpc/GrpcMockServerHost.kt`
- [X] T020 [US2] Wire `MockProtocol.GRPC` compilation, `mockBaseDirectoryProvider: (StoredMockServerRecord) -> String?`, start/stop, atomic live hot-reload (preserving last valid compiled table if `.proto` compilation fails during hot-reload), `createFromStarter(protocol = MockProtocol.GRPC)`, and `patchGrpcMethod(idOrName, action, methodId, grpcMethod, service, method)` into `mock-server/src/commonMain/kotlin/io/github/makeforge/clapi/mock/server/MockServerManager.kt`

### Tests for User Story 2

- [X] T021 [P] [US2] Add unit tests verifying `.proto` file loading, relative baseDir resolution, cross-importing inline `.proto` definitions, and clear `ProtoParseException` reporting on syntax/missing-file errors in `mock-server/src/commonTest/kotlin/io/github/makeforge/clapi/mock/server/GrpcProtoSchemaLoaderTest.kt`
- [X] T022 [P] [US2] Add live gRPC integration tests (invoking `GrpcMockServerHost` via `NettyDynamicGrpcClient` and raw reflection channels) covering unary `OK` binary round-trip, `NOT_FOUND`/`UNAUTHENTICATED` status codes + trailers, initial response headers, `match.body`/`match.metadata` predicates, `delayMs`, `UNIMPLEMENTED` traffic capture, invalid response JSON → `INTERNAL`, live gRPC Server Reflection (`v1` & `v1alpha`), and zero-restart hot-reload of responses and `.proto` updates in `mock-server/src/commonTest/kotlin/io/github/makeforge/clapi/mock/server/GrpcMockServerHostTest.kt`

**Checkpoint**: Both User Story 1 (GraphQL) and User Story 2 (gRPC) pass `rtk gradlew :mock-server:allTests` alongside all existing HTTP mock tests.

---

## Phase 5: User Story 3 - Dynamic Templating, Faker Variables & Secret Isolation (Priority: P2)

**Goal**: Guarantee GraphQL and gRPC mock responses and headers/metadata support full `req.*` introspection, `| default:` fallback, unquoted JSON numeric/boolean interpolation for typed protobuf fields, built-in Faker tokens, user V8 dynamic variables, and zero secret exfiltration.

**Independent Test**: Run automated templating and end-to-end GraphQL/gRPC server tests referencing `req.variables.*`, `req.body.*`, `req.metadata.*`, Faker tokens, user dynamic variables, non-secret env vars, `secret: true` env vars, and `_secret.*` vault refs; assert non-secrets resolve and 100% of secrets are blocked.

### Tests & Verification for User Story 3

- [X] T023 [P] [US3] Extend `mock-server/src/commonTest/kotlin/io/github/makeforge/clapi/mock/server/MockTemplateRendererTest.kt` with GraphQL (`req.variables.*`, `req.operationName`, `req.operationType`, `req.headers.*`) and gRPC (`req.service`, `req.method`, `req.body.*`, `req.metadata.*`) interpolation, `| default:` fallbacks, Faker tokens, user dynamic variables, and strict `secret: true` / `_secret.*` blocking tests
- [X] T024 [P] [US3] Add end-to-end secret-isolation and typed dynamic-response assertions (echoing numeric/boolean Faker values into protobuf int32/bool fields and GraphQL JSON data while verifying bound environment secrets never appear in GraphQL or gRPC responses/headers/trailers) in `mock-server/src/commonTest/kotlin/io/github/makeforge/clapi/mock/server/GraphQlMockServerHostTest.kt` and `mock-server/src/commonTest/kotlin/io/github/makeforge/clapi/mock/server/GrpcMockServerHostTest.kt`

**Checkpoint**: User Story 3 passes `rtk gradlew :mock-server:allTests`.

---

## Phase 6: User Story 4 - First-Class MCP Server Automation for GraphQL & gRPC Mocks (Priority: P1)

**Goal**: Enable AI coding assistants via Clapi's MCP Server (headless CLI & embedded Desktop HTTP) to inspect multi-protocol schemas/examples, filter by protocol, create/validate/patch GraphQL operations and gRPC methods, start/stop loopback-enforced servers, inspect sanitized GraphQL/gRPC unmatched traffic, and use protocol-aware prompts.

**Independent Test**: Connect to `ClapiMcpServer`, read `clapi://mocks/schema` confirming HTTP/GraphQL/gRPC starter examples, create and start GraphQL and gRPC mocks (verifying loopback enforcement), send unmatched GraphQL and gRPC calls with `Authorization` headers/metadata, call `clapi_get_mock_traffic(unmatchedOnly = true)` verifying secret redaction, patch missing operation/RPC via `clapi_patch_mock_route`, and verify retried calls succeed immediately.

### Implementation for User Story 4

- [X] T025 [US4] Extend Mock Server DTOs and `McpWorkspaceBackend` additively (`protocol: String?` filter on `listMockServers`, `examples: Map<String, String>` on `MockSchemaResourceDto`, optional `graphqlOperation` & `grpcMethod` payloads on `PatchMockRouteInput`, and `protocol`, `operationLabel`, `responseStatusLabel`, `responseTrailers` on `MockTrafficEntryDto`) in `mcp-server/src/commonMain/kotlin/io/github/makeforge/clapi/mcp/server/backend/McpWorkspaceBackend.kt`
- [X] T026 [US4] Update `MockServerMcpBridge` to populate HTTP/GraphQL/gRPC starter examples & template docs in `getMockSchema()`, filter by `protocol`, dispatch `patchMockRoute` for HTTP routes / GraphQL operations / gRPC methods, validate `.proto` compilation when `validateOnly = true` on gRPC upserts, and redact sensitive HTTP headers & gRPC metadata + trailers via `SecretSanitizer` in `mcp-server/src/commonMain/kotlin/io/github/makeforge/clapi/mcp/server/backend/MockServerMcpBridge.kt`
- [X] T027 [US4] Update `MockServerTools` schemas (`protocol` parameter on `clapi_list_mock_servers`, `graphqlOperation` & `grpcMethod` parameters on `clapi_patch_mock_route`), wire `mockBaseDirectoryProvider` in `HeadlessWorkspaceBackend`, and make `create_mock_from_collection` and `mock_unmatched_traffic` protocol-aware in `mcp-server/src/commonMain/kotlin/io/github/makeforge/clapi/mcp/server/tools/MockServerTools.kt`, `mcp-server/src/commonMain/kotlin/io/github/makeforge/clapi/mcp/server/backend/HeadlessWorkspaceBackend.kt`, and `mcp-server/src/commonMain/kotlin/io/github/makeforge/clapi/mcp/server/prompts/McpPromptRegistry.kt`

### Tests for User Story 4

- [X] T028 [P] [US4] Update `AppStateWorkspaceBackend.listMockServers` signature if needed in `ui-shared/src/commonMain/kotlin/io/github/makeforge/clapi/ui/shared/mcp/server/AppStateWorkspaceBackend.kt` and verify `ClapiMcpServerProtocolTest` remains green
- [X] T029 [P] [US4] Extend `mcp-server/src/commonTest/kotlin/io/github/makeforge/clapi/mcp/server/MockServerMcpToolsTest.kt` with full GraphQL and gRPC MCP lifecycle tests (`clapi://mocks/schema` multi-protocol examples, `protocol` filter, GraphQL operation patch + live hot-reload, inline-proto gRPC create + start + loopback enforcement + live RPC call + `clapi_patch_mock_route` + sanitized metadata traffic inspection + protocol-aware prompts)

**Checkpoint**: User Story 4 passes `rtk gradlew :mcp-server:allTests`.

---

## Phase 7: User Story 5 - Protocol-Aware Minimal YAML-First UI & Git Sync (Priority: P2)

**Goal**: Let users create HTTP, GraphQL, or gRPC mock servers from the Sidebar with distinct protocol badges (`HTTP`, `GQL`, `gRPC`), inspect protocol-aware Live Traffic rows, resolve Git-relative `.proto`/`.graphql` files seamlessly across machines, and hot-reload running GraphQL/gRPC servers on Git Pull.

**Independent Test**: In Compose Desktop UI tests, create GraphQL and gRPC mocks from the Sidebar protocol picker, verify `GQL` and `gRPC` badges, start both, invoke them, verify GraphQL operation & gRPC `Service/Method` + status labels in Live Traffic, and verify Git Sync with a relative `.proto` file commits cleanly (0 dirty files after traffic) and hot-reloads live on Git Pull.

### Implementation for User Story 5

- [X] T030 [US5] Wire `mockBaseDirectoryProvider` in `AppState.mockServerManager` (returning `<git-repo>/<sanitizedMockName>` for Git-synced mocks and workspace storage dir for local mocks) in `ui-shared/src/commonMain/kotlin/io/github/makeforge/clapi/ui/shared/state/AppState.kt` and verify `WorkspaceRepository.reloadMockServersFromGitRepository` hot-reloads running GraphQL and gRPC mocks on Git Pull in `ui-shared/src/commonMain/kotlin/io/github/makeforge/clapi/ui/shared/persistence/WorkspaceRepository.kt`
- [X] T031 [P] [US5] Upgrade `+ New Mock Server` in `SidebarMockServersSection.kt` to open a compact protocol creation menu (**HTTP Mock Server**, **GraphQL Mock Server**, **gRPC Mock Server** using `MockServerManager.createFromStarter(protocol = ...)`), and render distinct colored protocol badges (`HTTP` / `GQL` / `gRPC`) per row in `ui-shared/src/commonMain/kotlin/io/github/makeforge/clapi/ui/shared/components/sidebar/SidebarMockServersSection.kt`
- [X] T032 [P] [US5] Update `RequestTabsBar.kt` and `MockServerEditor.kt` to render distinct protocol badges (`HTTP` / `GQL` / `gRPC`), protocol-appropriate endpoint URL pills, and protocol-specific Docs links (`DocsLinks.mockServersYaml` / `DocsLinks.mockServersGraphql` / `DocsLinks.mockServersGrpc`) in `ui-shared/src/commonMain/kotlin/io/github/makeforge/clapi/ui/shared/components/RequestTabsBar.kt` and `ui-shared/src/commonMain/kotlin/io/github/makeforge/clapi/ui/shared/components/mockserver/MockServerEditor.kt`
- [X] T033 [P] [US5] Upgrade `MockTrafficPanel.kt` to render protocol-aware rows and detail tabs (HTTP method + path + status code; GraphQL `QUERY`/`MUTATION` + `operationLabel` + HTTP status; gRPC `gRPC` badge + `Service/Method` + gRPC status label `OK`/`NOT_FOUND`/`UNIMPLEMENTED` + trailing metadata section in Response detail) in `ui-shared/src/commonMain/kotlin/io/github/makeforge/clapi/ui/shared/components/mockserver/MockTrafficPanel.kt`
- [X] T034 [P] [US5] Add localized protocol picker and GraphQL/gRPC traffic labels with exact key parity across `ui-shared/src/commonMain/resources/i18n/en.json`, `ui-shared/src/commonMain/resources/i18n/de.json`, `ui-shared/src/commonMain/resources/i18n/es.json`, and `ui-shared/src/commonMain/resources/i18n/fr.json`

### Tests for User Story 5

- [X] T035 [P] [US5] Extend `ui-desktop/src/desktopTest/kotlin/io/github/makeforge/clapi/ui/desktop/MockServerUiTest.kt` to test creating, starting, inspecting live traffic, and hot-reloading GraphQL and gRPC mock servers from the Desktop UI
- [X] T036 [P] [US5] Extend `qa-tests/src/jvmTest/kotlin/io/github/makeforge/clapi/qa/MockServerGitSyncIntegrationTest.kt` to test Git-syncing a gRPC mock server with a relative `.proto` file in `<repo>/<mockDir>/protos/service.proto` (0 dirty files after running & 20 RPC calls, and live hot-reload on Git Pull)

**Checkpoint**: User Story 5 passes `rtk gradlew :ui-shared:desktopTest :ui-desktop:desktopTest --tests "*MockServerUiTest*"` and `rtk gradlew :qa-tests:jvmTest -PexternalDockerCompose=true --tests "*MockServerGitSyncIntegrationTest*"`.

---

## Phase 8: User Story 6 - Comprehensive Documentation for GraphQL & gRPC Mock Servers (Priority: P3)

**Goal**: Deliver schema-verified VitePress user and AI-agent documentation for GraphQL and gRPC mock servers integrated into Clapi's docs site and linked from the desktop UI.

**Independent Test**: Run `MockServerDocsValidationTest` asserting zero schema errors across every `clapiMock` YAML example in `docs/mock-servers/*.md` (including `graphql.md` and `grpc.md`) and run `cd docs && npm run docs:build` with zero broken links.

### Implementation for User Story 6

- [X] T037 [P] [US6] Add `mockServersGraphql` (`/mock-servers/graphql`) and `mockServersGrpc` (`/mock-servers/grpc`) helpers to `ui-shared/src/commonMain/kotlin/io/github/makeforge/clapi/ui/shared/platform/DocsLinks.kt`
- [X] T038 [P] [US6] Author `docs/mock-servers/graphql.md` (GraphQL mock quickstart, `POST`/`GET`/batch, explicit & anonymous operation matching, variable & header predicates, GraphQL `errors`, optional SDL automatic introspection, dynamic `req.variables.*`, and annotated `clapiMock` YAML examples)
- [X] T039 [P] [US6] Author `docs/mock-servers/grpc.md` (gRPC unary mock quickstart, disk/Git-relative `.proto` files + `importPaths` vs `inlineProtos`, JSON ↔ protobuf binary encoding, gRPC status codes, initial headers & trailing metadata, `match.body`/`match.metadata`, dynamic `req.body.*`/`req.metadata.*`, live Server Reflection, and annotated `clapiMock` YAML examples)
- [X] T040 [US6] Register GraphQL & gRPC pages in `docs/.vitepress/config.mts`, and extend `docs/mock-servers/index.md`, `docs/mock-servers/yaml-reference.md`, `docs/mock-servers/dynamic-responses.md`, `docs/mock-servers/git-sync.md`, `docs/mock-servers/mcp-automation.md`, `docs/automation/mcp-server.md`, and `FEATURES.md`

### Tests for User Story 6

- [X] T041 [P] [US6] Extend `mcp-server/src/commonTest/kotlin/io/github/makeforge/clapi/mcp/server/MockServerDocsValidationTest.kt` to assert `graphql.md` and `grpc.md` exist and every `http`, `graphql`, and `grpc` YAML example across all `docs/mock-servers/*.md` files passes `MockServerSchemaValidator` + semantic validation with zero errors
- [X] T042 [US6] Run `cd docs && npm run docs:build` and verify zero broken links or Vue template interpolation errors

**Checkpoint**: User Story 6 passes both `MockServerDocsValidationTest` and VitePress production build.

---

## Phase 9: Polish & Cross-Cutting Concerns

**Purpose**: End-to-end regression verification, packaged runtime smoke check, and changelog update.

- [X] T043 Run full multi-module automated verification suite (`rtk gradlew :core-model:allTests :core-network:allTests :core-storage:allTests :editor-core:desktopTest :editor-ui:desktopTest :mock-server:allTests :mcp-server:allTests :ui-shared:desktopTest :ui-desktop:desktopTest` plus `MockServerGitSyncIntegrationTest`) confirming zero regressions across HTTP, GraphQL, and gRPC
- [X] T044 Run packaged desktop release runtime verification (`rtk gradlew :ui-desktop:verifyPackagedRuntime`) confirming GraphQL and gRPC mock engines introduce no startup regressions
- [X] T045 Update `CHANGELOG.md` under `## [1.1.0] - TBD` → `### New Features` (and verify `appVersion=1.1.0` in `gradle.properties` matches per the Changelog & Versioning Policy in `AGENTS.md`)

---

## Dependencies & Execution Order

### Phase Dependencies

- **Phase 1 (Setup)** → **Phase 2 (Foundational)** → **BLOCKS all user stories**
- **After Phase 2 completes**:
  - **Phase 3 (US1 — GraphQL Engine, P1)** and **Phase 4 (US2 — gRPC Engine, P1)** can run **completely in parallel**!
  - **Phase 5 (US3 — Templating & Secret Isolation, P2)** runs after US1 & US2 hosts exist.
  - **Phase 6 (US4 — MCP Automation, P1)** runs after US1 & US2 `MockServerManager` hooks exist.
  - **Phase 7 (US5 — UI & Git Sync, P2)** runs after US1, US2, and US4 backend wiring.
  - **Phase 8 (US6 — Documentation, P3)** authoring (`T038`–`T040`) can start anytime after Phase 2 schema stabilizes; validation (`T041`–`T042`) completes after US4.
  - **Phase 9 (Polish)** runs last after all stories complete.

### Parallel Execution Examples

```bash
# After Phase 2 (Foundational) completes, GraphQL and gRPC engines can run in parallel:
Stream A (US1 GraphQL): T009 (GraphQlDocumentParser) + T010 (GraphQlSdlIntrospector) -> T011 -> T012 -> T013 -> T014/T015
Stream B (US2 gRPC):    T016 (GrpcProtoSchemaLoader) + T017 (GrpcMockRouter) + T018 (GrpcDynamicReflectionHandler) -> T019 -> T020 -> T021/T022
```

### Implementation Strategy

1. **MVP Increment (Phases 1–4 + 6)**: Deliver full headless GraphQL and gRPC mock server engines + MCP Server automation so both developers and AI agents can immediately create, run, reflect, and hot-reload GraphQL and gRPC mocks.
2. **Full Product Increment (Phases 5, 7, 8, 9)**: Complete templating/secret verification, minimal YAML-first protocol picker & protocol-aware traffic inspector, Git-relative `.proto` sync, comprehensive VitePress documentation, full regression suite, packaged runtime verification, and changelog entry.

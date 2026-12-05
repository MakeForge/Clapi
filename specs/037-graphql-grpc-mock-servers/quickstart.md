# Quickstart Validation Guide: Local GraphQL and gRPC Mock Servers (`037-graphql-grpc-mock-servers`)

## Prerequisites
- JDK 25 (configured via Gradle toolchain)
- Node.js / npm (for VitePress documentation build)
- Git CLI (for Git Sync integration tests)

## 1. Run Core Model, Storage & Multi-Protocol Mock Server Tests
```bash
rtk gradlew :core-model:allTests :core-storage:allTests :mock-server:allTests
```
**Expected**:
- GraphQL and gRPC YAML serialization & Draft-07 schema validation tests pass, while all existing HTTP `clapiMock: "1.0.0"` tests remain green.
- `GraphQlMockServerHostTest` validates `POST`/`GET`, anonymous query extraction, variable predicates, GraphQL `errors` responses, SDL-driven `__schema`/`__type` introspection, batch arrays, CORS, delays, dynamic `req.variables.*` + Faker templating, secret isolation, and live hot-reload.
- `GrpcMockServerHostTest` validates file-based and inline `.proto` compilation, unary RPC round-trip via `NettyDynamicGrpcClient`, custom status codes (`OK`, `NOT_FOUND`, `UNAUTHENTICATED`), initial headers & trailing metadata, `match.body`/`match.metadata` predicates, dynamic `req.body.*`/`req.metadata.*` + Faker templating, secret isolation, live gRPC Server Reflection (`v1` & `v1alpha`), and zero-restart hot-reload.

## 2. Run MCP Multi-Protocol Mock Automation & Docs Validation Tests
```bash
rtk gradlew :mcp-server:allTests
```
**Expected**:
- `clapi://mocks/schema` exposes valid HTTP, GraphQL, and gRPC examples.
- `clapi_upsert_mock_server`, `clapi_patch_mock_route`, `clapi_control_mock_server` (loopback-enforced), `clapi_get_mock_traffic` (redacting `Authorization` headers and gRPC metadata), and prompts pass for both GraphQL and gRPC mock servers.
- `MockServerDocsValidationTest` validates every `clapiMock` YAML block across `docs/mock-servers/*.md` (including GraphQL and gRPC guides) with zero schema errors.

## 3. Run Desktop UI & Git Sync Integration Tests
```bash
rtk gradlew :ui-shared:desktopTest :ui-desktop:desktopTest --tests "*MockServerUiTest*"
rtk gradlew :qa-tests:jvmTest -PexternalDockerCompose=true --tests "*MockServerGitSyncIntegrationTest*"
```
**Expected**:
- Creating GraphQL (`GQL` badge) and gRPC (`gRPC` badge) mock servers from Sidebar, starting them, inspecting protocol-aware Live Traffic rows, and hot-reloading edits pass in Compose Desktop tests.
- Syncing a gRPC mock server with a relative `.proto` file in Git commits cleanly with 0 dirty files after running/traffic/stopping and hot-reloads on Git Pull.

## 4. Build Documentation & Verify Packaged Runtime
```bash
cd docs && npm run docs:build
cd .. && rtk gradlew :ui-desktop:verifyPackagedRuntime
```
**Expected**: Zero VitePress broken links or template errors; all 4 packaged runtime smoke tests pass.

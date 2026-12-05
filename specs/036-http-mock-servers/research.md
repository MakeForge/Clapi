# Phase 0 Research: Local HTTP Mock Servers

**Feature**: `036-http-mock-servers` | **Date**: 2026-12-05

This document records the technical research and architectural decisions resolving all design questions for Clapi's local HTTP Mock Servers feature.

---

## R1. Gradle Module Placement (`:mock-server`)

- **Decision**: Create a dedicated headless Kotlin Multiplatform (`jvm("desktop")`) module `:mock-server` in `settings.gradle.kts`, mirroring `:mcp-server`.
  - Dependencies: `api(project(":core-model"))`, `implementation(project(":core-network"))`, `implementation(project(":core-storage"))`, `implementation(project(":core-scripting"))`, `ktor-server-core`, `ktor-server-netty`, `coroutines-core`, `serialization-json`, `kotlinx-datetime`, `kotlin-logging`.
  - Test dependencies: `kotlin-test`, `coroutines-test`, `ktor-server-test-host`, `ktor-client-core`, `ktor-client-cio`.
  - Both `:mcp-server` and `:ui-shared` depend on `:mock-server` (or `:mcp-server` integrates via `McpWorkspaceBackend` + `:mock-server` so headless CLI MCP and Desktop UI share the exact same mock runtime).
- **Rationale**:
  - Follows Clapi's module architecture rule (`DEVELOPMENT.md`): core modules do not depend on feature or UI modules; feature modules depend only on core modules; `ui-shared` composes feature and core modules.
  - `ktor-server-core` and `ktor-server-netty` are already bundled in the desktop distribution via `:mcp-server`, so adding `:mock-server` adds negligible release artifact size.
  - Keeps the mock server engine 100% headless and fast-testable using `ktor-server-test-host` without launching Compose Desktop, and enables future GraphQL/gRPC protocols and standalone CLI execution (`clapi --mock ...`).
- **Alternatives Considered**:
  - *Placing mock server runtime inside `:core-network`*: Rejected because `:core-network` is currently a client-only module and pulling `ktor-server-netty` into `:core-network` would pollute core client dependencies.
  - *Placing runtime directly in `:ui-shared`*: Rejected because `:mcp-server`'s `HeadlessWorkspaceBackend` (CLI stdio mode) could not start/stop mock servers without depending on UI code.

---

## R2. Embedded HTTP Server Engine & Zero-Restart Hot Reload

- **Decision**: Implement `KtorHttpMockServerHost` in `:mock-server` using Ktor 3.6.1 `embeddedServer(Netty, ...)` modeled directly on [KtorMcpServerHost.kt](file:///home/user/IdeaProjects/Clapi/mcp-server/src/commonMain/kotlin/io/github/makeforge/clapi/mcp/server/transport/KtorMcpServerHost.kt).
  - Lightweight Netty thread pools (`connectionGroupSize = 1`, `workerGroupSize = 2`, `callGroupSize = 4`, `SO_REUSEADDR = true`) matching `KtorMcpServerHost`.
  - Register a single catch-all Ktor route handler (`route("{...}") { handle { ... } }`) backed by an `AtomicReference<CompiledHttpMockTable>`.
  - On YAML save / MCP upsert / route patch / Git pull, recompile `CompiledHttpMockTable` and call `activeTable.set(newTable)` atomically — zero socket teardown, zero port drops, sub-millisecond hot-reload.
  - Bind strictly to `127.0.0.1` by default; support `port = 0` for OS-assigned ephemeral ports, resolving the actual bound port via `srv.engine.resolvedConnectors().firstOrNull()?.port`.
  - Register `mockServerManager.stopAll()` inside `AppState.dispose()` so every running Netty server shuts down cleanly on desktop window close.
- **Rationale**:
  - Ktor's built-in DSL `routing { get(...) }` is static after startup; a single catch-all handler delegating to an `AtomicReference<CompiledHttpMockTable>` gives true zero-restart hot reload, deterministic custom specificity scoring, unified traffic logging, and automatic CORS handling in one place.
  - Reuses the proven Netty connector/bind-retry/shutdown patterns already battle-tested in `KtorMcpServerHost` and `EmbeddedMcpServerController`.
- **Alternatives Considered**:
  - *Restarting Ktor Netty on every edit*: Rejected — causes transient connection refused errors, port-rebind races on Windows/macOS, and slower feedback (>500ms).
  - *Using JDK `com.sun.net.httpserver.HttpServer`*: Rejected — weaker async/coroutine ergonomics, no HTTP/2 or streaming extensibility, and Ktor Netty is already in the classpath.

---

## R3. Dedicated YAML/JSON Schema (`clapiMock: "1.0.0"`) & Validation

- **Decision**: Define a standalone, versioned mock server schema (`clapiMock: "1.0.0"`) completely separate from OpenCollection v1.0.0:
  - Embedded Draft-07 JSON Schema resource at `core-storage/src/commonMain/resources/mockserver/clapi_mock_v1.0.0.json`, validated with Clapi's existing `com.networknt:json-schema-validator` (supporting both JSON and YAML input via `InputFormat.JSON` / `InputFormat.YAML`, mirroring `OpenCollectionSchemaValidator.kt`).
  - Serialized/deserialized with `com.charleskorn.kaml:kaml` + `kotlinx.serialization.json` (producing clean, human-readable, deterministic YAML with multi-line block scalars for JSON/XML/text bodies when appropriate).
  - Include `protocol: http` (default `"http"`) at top-level so future `graphql` and `grpc` specs extend the schema cleanly without breaking v1 files.
  - Provide line/column mapping from `kaml` parse exceptions (`Location.line`, `Location.column`) and JSON-pointer-to-line lookup for schema validation issues so `:editor-ui` can render exact inline gutter diagnostics (`InlineEditorError`).
- **Rationale**:
  - OpenCollection v1.0.0 enforces `"additionalProperties": false` on almost all definitions; keeping mock servers separate preserves 100% OpenCollection compatibility with external tools (e.g., Bruno).
  - Draft-07 JSON Schema + `networknt` validator is already a core dependency of `:core-storage`, providing identical validation fidelity in the UI editor, persistence layer, and MCP `validateOnly` dry-run tool.
- **Alternatives Considered**:
  - *Adding a new `ItemType.MOCK_SERVER` into `opencollection_v1.0.0.json`*: Rejected — breaks OpenCollection standard interoperability and forces server concepts into a client request tree.
  - *Embedding mock servers inside `OpenCollectionDocument.extensions["clapi"]`*: Rejected — couples mock servers to collections, bloats `collection.opencollection.yaml`, and creates noisy Git diffs.

---

## R4. Route Matching Specificity & CORS Handling

- **Decision**: Compile each enabled `HttpMockRoute` path pattern (combined with optional `server.basePath`) into normalized path segments:
  - Segment kinds & specificity weights:
    1. `Static(literal)` — highest priority
    2. `Param(name)` — matches `:param` or `{param}` (single non-empty path segment)
    3. `Wildcard` — matches trailing `*` (zero or more remaining segments, captured as `req.params['*']`)
  - Compare candidate routes matching the request HTTP method lexicographically by segment specificity vector (static > param > wildcard), preferring more specific segment counts, with ties broken by declaration order in YAML.
  - **CORS**: When `server.cors.enabled` is `true` (default):
    - On `OPTIONS` requests: if an explicit enabled `OPTIONS` route matches, execute it; otherwise automatically respond `204 No Content` with configured `Access-Control-Allow-Origin`, `Access-Control-Allow-Methods`, `Access-Control-Allow-Headers`, `Access-Control-Max-Age`.
    - On all other responses (including `404` unmatched): attach CORS headers unless the route explicitly sets the same header name.
  - **Unmatched requests**: Return `404 Not Found` with `Content-Type: application/json` body `{"error":"Mock route not found","method":"...","path":"..."}` and record in traffic log with `isMatched = false`.
- **Rationale**:
  - Express/OpenAPI developers use both `:id` (Insomnia/Express) and `{id}` (OpenAPI/Ktor); supporting both avoids friction and makes LLM-authored routes work regardless of which convention the model prefers.
  - Deterministic specificity prevents `/users/:id` from shadowing `/users/me` regardless of YAML ordering.
- **Alternatives Considered**:
  - *Pure first-match order only*: Rejected — brittle when routes are appended by MCP `clapi_patch_mock_route` or edited manually.

---

## R5. Dynamic Template Resolution, Faker Expansion & Secret Isolation

- **Decision**: Build a dedicated `MockTemplateRenderer` in `:mock-server` layered on top of Clapi's [VariableResolver.kt](file:///home/user/IdeaProjects/Clapi/core-network/src/commonMain/kotlin/io/github/makeforge/clapi/core/network/VariableResolver.kt) and [DynamicVariable.kt](file:///home/user/IdeaProjects/Clapi/core-network/src/commonMain/kotlin/io/github/makeforge/clapi/core/network/DynamicVariable.kt):
  1. **Expanded Built-in Faker Variables in `:core-network` (`DynamicVariable.kt`)**:
     Add lightweight, pure-Kotlin zero-dependency Faker dynamic variables to `VariableResolver.dynamicVariables` so **both** HTTP client requests and Mock Servers benefit:
     - Existing: `$timestamp`, `$timestampMsFromNow(offsetMs)`, `$timestampMsBeforeNow(offsetMs)`, `$isoTimestamp`, `$isoTimestampFromNowMs(offsetMs)`, `$isoTimestampBeforeNowMs(offsetMs)`, `$randomInt`, `$randomInt(min, max)`, `$guid` / `$uuid`.
     - New built-in Faker tokens: `$randomBoolean`, `$randomFirstName`, `$randomLastName`, `$randomFullName`, `$randomEmail`, `$randomUserName`, `$randomPrice`, `$randomRecentDate`, `$randomDatePast`, `$randomDateFuture`, `$randomCity`, `$randomCountry`, `$randomCompanyName`, `$randomJobTitle`, `$randomPhoneNumber`, `$randomColor`, `$randomHexColor`, `$randomUrl`, `$randomIP`, `$randomLoremWord`, `$randomLoremSentence`.
  2. **Request Introspection (`req.*`) + Default Fallback Filter**:
     - Support `{{req.method}}`, `{{req.path}}`, `{{req.params.<name>}}`, `{{req.query.<name>}}`, `{{req.headers.<name>}}` (case-insensitive, also supporting bracket form `req.headers['x-trace-id']`), `{{req.body}}` (raw string), and dotted/indexed JSON navigation `{{req.body.user.name}}` / `{{req.body.items.0.id}}`.
     - Support default fallback syntax: `{{expr | default: 'fallback'}}` or `{{expr | default: 10}}` when the resolved value is missing/blank.
     - Malformed/non-JSON request bodies gracefully yield `null` for `req.body.<field>`, falling back to the declared default or empty string.
  3. **Resolution Precedence**:
     1. `req.*` incoming request context
     2. Mock server `variables`
     3. Bound Clapi environment's **non-secret** `RegularVariable`s (resolved with environment `extends` inheritance)
     4. User-defined scriptable `DynamicVariable`s (executed via `ClapiDynamicVariableEngine` with bounded timeout e.g. `1000ms` and a concurrency semaphore to prevent V8 thread starvation, receiving incoming request method/path/headers in `RequestContext`)
     5. Built-in dynamic & Faker variables (`$guid`, `$randomEmail`, etc.)
  4. **Strict Secret Isolation**:
     - Before passing environment variables to `MockTemplateRenderer`, **strip** all `SecretVariable`s (`secret = true`), all external secret declarations (`_secret.*`, `@secret{...}`), and collect their names in a `blockedSecretNames` set.
     - If a mock template references any name in `blockedSecretNames` or starts with `_secret.` / `@secret{`, do **not** resolve it — emit an empty string (or leave unresolved placeholder) and attach a warning diagnostic to the traffic log entry.
- **Rationale**:
  - Reuses Clapi's exact `{{...}}` syntax and existing Javet dynamic variables without adding a heavy third-party Liquid or JavaFaker JAR dependency (keeping desktop installer size lean per spec `022-release-artifact-size-optimization`).
  - Guarantees zero secret exfiltration across both HTTP responses and MCP logs.
- **Alternatives Considered**:
  - *Adding DataFaker / JavaFaker JVM library*: Rejected — adds several MB of locale YAML data to the desktop fat JAR; a clean curated Kotlin Faker provider covers all common API mocking fields in <15 KB with zero extra transitive dependencies.
  - *Embedding a full Liquid template engine*: Rejected — Liquid introduces a foreign syntax inconsistent with Clapi's `{{...}}` variables and adds maintenance overhead; `| default:` covers the main ergonomic benefit while staying idiomatic to Clapi.

---

## R6. Bounded Traffic Log & MCP Sanitization

- **Decision**:
  - Each running/defined mock server holds an in-memory `MockTrafficBuffer(maxEntries = 200, maxBodyPreviewBytes = 65_536)` backed by a synchronized `ArrayDeque<MockTrafficEntry>` and exposed as a `StateFlow<List<MockTrafficEntry>>` for instant UI updates (newest first).
  - For MCP (`clapi://mocks/{mockId}/traffic` and `clapi_get_mock_traffic`), every `MockTrafficEntry` passes through Clapi's existing [SecretSanitizer](file:///home/user/IdeaProjects/Clapi/mcp-server/src/commonMain/kotlin/io/github/makeforge/clapi/mcp/server/security/SecretSanitizer.kt) to redact sensitive headers (`Authorization`, `Proxy-Authorization`, `Cookie`, `Set-Cookie`, `X-Api-Key`, `X-Auth-Token`) and enforce body preview budgets (`DEFAULT_MAX_BODY_LENGTH = 4096`, configurable up to `65536`).
- **Rationale**:
  - Instant push updates via `StateFlow` eliminate polling latency (unlike Insomnia's 10s polling).
  - Bounded FIFO eviction + body truncation guarantees O(1) memory ceiling even under 500+ rapid requests.

---

## R7. Persistence & Git Synchronization Architecture

- **Decision**:
  - **Local Persistence (`MockServerRepository` in `:core-storage`)**:
    - Canonical local store: `<baseStorageDir>/mock-servers.json` (same directory as `workspace.json`, e.g., `~/.clapi/storage/mock-servers.json` or `.clapi-dev/storage/mock-servers.json`).
    - Ephemeral/machine-local settings (local port overrides, last selected environment override, sidebar expanded state) stored in `PrivateStateRepository` (`private-state.json`).
  - **Git Sync Persistence**:
    - Reuse `StorageExtension` (`StorageType.LOCAL` | `StorageType.GIT`, `GitStorageConfig(remoteUrl, branch, credentials)`) stored on each `MockServerDocument`'s metadata (or local registry mapping, keeping Git YAML clean).
    - When `storageType == StorageType.GIT`, write the clean portable YAML (omitting ephemeral runtime fields) to `<repoDir>/<sanitizedMockName>/mock.clapi.yaml` using `GitRepositoryManager.getCollectionDirectory(remoteUrl, mockName)` (generalized as `getResourceDirectory`).
    - Extend `WorkspaceRepository` and `GitSyncDialog` so:
      - `saveAsync` / `save` exports Git-synced mock servers alongside Git-synced collections.
      - `reloadFromGitRepository` scans both `collection.opencollection.yaml` and `mock.clapi.yaml` files on Git Pull, updating UI state and hot-reloading any running mock server automatically.
      - `GitSyncDialog` resolves display names for both Collections and Mock Servers when grouping changed files by top-level directory.
- **Rationale**:
  - Teams can place mock servers in the same Git repo as their API collections (`Orders_API/collection.opencollection.yaml` + `Orders_Mock/mock.clapi.yaml`) OR in a dedicated mocks repository, reusing 100% of Clapi's Git CLI execution, credential handling, branch tracking, and conflict detection.
- **Alternatives Considered**:
  - *Storing one file per route in Git*: Rejected for v1 because the minimal UI is a single YAML editor per mock server; a single `mock.clapi.yaml` per mock server maps 1:1 to the editor buffer and MCP `clapi_upsert_mock_server` tool.

---

## R8. YAML Code Editor (`YamlMode`) & UI/MCP State Reconciliation

- **Decision**:
  - Add `LanguageMode.YAML` and `YamlMode : LanguageModeProvider` to `:editor-core` and register it in [LanguageRegistry.kt](file:///home/user/IdeaProjects/Clapi/editor-core/src/commonMain/kotlin/io/github/makeforge/clapi/editor/core/LanguageRegistry.kt):
    - Tokenizes YAML keys, colons, quoted strings, block scalar indicators (`|`, `>`), numbers, booleans/null, `#` comments, list markers (`-`), and `{{...}}` template spans.
    - Supports indentation-based fold regions (collapsing `routes:` or individual route entries).
  - Minimal Desktop UI in `:ui-shared`:
    - Add `SidebarMockServersSection.kt` in `components/sidebar/` (collapsible section in `Sidebar.kt` alongside Collections, Environments, History).
    - Add `MockServerTabState` (or `RequestKind.MOCK_SERVER` tab support with dedicated `MockServerEditor.kt` panel in `MainScreen.kt`) containing:
      - Toolbar: Name, Start/Stop toggle, Copy URL button, validation status pill, Git/Storage settings button, Help button (`DocsLinks.mockServers`).
      - Left/Top pane: `:editor-ui` `CodeEditor` in `LanguageMode.YAML` with debounced (~250ms) live schema validation and inline `InlineEditorError` gutter diagnostics; valid edits auto-apply (or apply on save / Ctrl+S) and hot-reload the running mock server.
      - Right/Bottom pane: `MockTrafficPanel.kt` showing live incoming traffic entries (matched/unmatched badge, method, path, status, duration) with click-to-inspect request/response details and Clear button.
  - **UI ↔ MCP Synchronization**:
    - `AppState` owns a single `MockServerManager` (backed by `:mock-server`) shared between the Desktop UI and `AppStateWorkspaceBackend` (for embedded MCP).
    - When MCP modifies a mock server (`clapi_upsert_mock_server` or `clapi_patch_mock_route`), `MockServerManager` emits the updated canonical YAML and revision; the open `MockServerEditor` updates its buffer automatically if clean, or surfaces a non-destructive reload banner if the user has invalid/unapplied local keystrokes.
- **Rationale**:
  - Keeps UI scope minimal and fast to ship while giving users and agents a seamless shared live workbench.

---

## R9. Documentation Site Integration (`docs/`)

- **Decision**: Add a dedicated `/mock-servers/` documentation section in VitePress (`docs/mock-servers/`) with 5 focused pages and register it in [docs/.vitepress/config.mts](file:///home/user/IdeaProjects/Clapi/docs/.vitepress/config.mts), update [docs/automation/mcp-server.md](file:///home/user/IdeaProjects/Clapi/docs/automation/mcp-server.md), [docs/organization/environments/dynamic-variables.md](file:///home/user/IdeaProjects/Clapi/docs/organization/environments/dynamic-variables.md), [docs/guide/core-concepts.md](file:///home/user/IdeaProjects/Clapi/docs/guide/core-concepts.md), and [FEATURES.md](file:///home/user/IdeaProjects/Clapi/FEATURES.md), and expose links via [DocsLinks.kt](file:///home/user/IdeaProjects/Clapi/ui-shared/src/commonMain/kotlin/io/github/makeforge/clapi/ui/shared/platform/DocsLinks.kt).
- **Rationale**:
  - The user explicitly prioritized comprehensive mock server documentation, and because v1 is YAML-first and MCP-first, clear docs (with schema-verified YAML examples and MCP agent guides) are critical to product usability.
  - Note: `docs/.vitepress/config.mts` already installs a `v-pre` transformer on code blocks and inline code containing `{{` / `}}`, so Clapi template syntax (`{{req.params.id}}`, `{{$randomEmail}}`) renders cleanly in VitePress without Vue interpolation conflicts!

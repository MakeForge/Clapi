---

description: "Actionable, dependency-ordered task list for Local HTTP Mock Servers (036-http-mock-servers)"
---

# Tasks: Local HTTP Mock Servers

**Input**: Design documents from `/specs/036-http-mock-servers/`

**Prerequisites**: [plan.md](plan.md), [spec.md](spec.md), [research.md](research.md), [data-model.md](data-model.md), [contracts/](contracts/), [quickstart.md](quickstart.md)

**Organization**: Tasks are grouped by user story (P1 → P2 → P3) so each story can be implemented, tested, and verified independently.

## Format: `[ID] [P?] [Story?] Description`

- **[P]**: Can run in parallel (different files, no dependencies on incomplete tasks)
- **[Story]**: Maps to user stories in [spec.md](spec.md) (`US1`–`US6`)
- All file paths are relative to repository root (`/home/user/IdeaProjects/Clapi`)

---

## Phase 1: Setup (Shared Infrastructure)

**Purpose**: Register the new `:mock-server` module, wire module dependencies, and embed the `clapiMock: "1.0.0"` Draft-07 JSON Schema.

- [X] T001 Register `:mock-server` module in `settings.gradle.kts`
- [X] T002 Create `mock-server/build.gradle.kts` targeting `jvm("desktop")` with dependencies on `:core-model`, `:core-network`, `:core-storage`, `:core-scripting`, `ktor-server-core`, `ktor-server-netty`, `coroutines-core`, `serialization-json`, `kotlinx-datetime`, `kotlin-logging`, and test dependencies (`kotlin-test`, `coroutines-test`, `ktor-server-test-host`, `ktor-client-core`, `ktor-client-cio`)
- [X] T003 [P] Add `implementation(project(":mock-server"))` to `mcp-server/build.gradle.kts` and `api(project(":mock-server"))` to `ui-shared/build.gradle.kts`
- [X] T004 [P] Copy and embed the Draft-07 JSON Schema from `specs/036-http-mock-servers/contracts/clapi-mock-v1.0.0.schema.json` into `core-storage/src/commonMain/resources/mockserver/clapi_mock_v1.0.0.json`

---

## Phase 2: Foundational (Blocking Prerequisites)

**Purpose**: Core mock server domain models, YAML/JSON serializer, Draft-07 schema validator, local persistence repository, and bounded traffic buffer that ALL user stories depend on.

**⚠️ CRITICAL**: No user story phase may begin until this phase is complete.

- [X] T005 [P] Create portable persisted models (`MockProtocol` enum with `HTTP("http")`, `MockServerDocument` with `clapiMock = "1.0.0"`, `MockServerInfo` with `name` 1..120 non-blank, `MockServerConfig` with `host = "127.0.0.1"`, `port` 0..65535 default 0, `basePath` matching `^(|/([^/]+(/[^/]+)*))$`, `MockCorsConfig` defaults, `MockVariable` name matching `^[a-zA-Z_][a-zA-Z0-9_.-]*$`, `HttpMockRoute` with methods `GET|POST|PUT|PATCH|DELETE|HEAD|OPTIONS|QUERY`, `path` starting with `/`, `delayMs` 0..300000, `HttpMockResponse` with `status` 100..599 and `mimeType = "application/json"`, `MockHeader`) in `core-model/src/commonMain/kotlin/io/github/makeforge/clapi/core/model/mockserver/MockServerModels.kt`
- [X] T006 [P] Create ephemeral runtime & diagnostic models (`MockServerLifecycleStatus` enum `STOPPED|STARTING|RUNNING|STOPPING|ERROR`, `MockValidationSeverity`, `MockValidationIssue` with `line`, `column`, `path`, `message`, `severity`, `MockServerRuntimeState`, `MockTrafficEntry`, `StoredMockServerRecord` wrapping `id`, `rawYaml`, `document`, `StorageExtension`, `localPortOverride`, `localEnvironmentOverride`, `revision`) in `core-model/src/commonMain/kotlin/io/github/makeforge/clapi/core/model/mockserver/MockRuntimeModels.kt`
- [X] T007 Implement `MockServerSerializer` (YAML `kaml` parse/serialize with multi-line block scalars for bodies, JSON parse/serialize, `kaml` `Location.line`/`Location.column` syntax error mapping, and HTTP starter YAML template generator) in `core-storage/src/commonMain/kotlin/io/github/makeforge/clapi/core/storage/mockserver/MockServerSerializer.kt`
- [X] T008 Define `expect class MockServerSchemaValidator` in `core-storage/src/commonMain/kotlin/io/github/makeforge/clapi/core/storage/mockserver/MockServerSchemaValidator.kt` and implement `actual class MockServerSchemaValidator` using `networknt-json-schema` against `/mockserver/clapi_mock_v1.0.0.json` plus semantic checks (strict `clapiMock == "1.0.0"`, trailing-only `*` wildcard validation, duplicate enabled `(method, normalizedPath)` warning, and YAML line-number resolution for JSON pointer paths) in `core-storage/src/desktopMain/kotlin/io/github/makeforge/clapi/core/storage/mockserver/MockServerSchemaValidator.kt`
- [X] T009 [P] Implement `MockServerRepository` and `DefaultMockServerRepository` persisting `List<StoredMockServerRecord>` atomically to `<baseStorageDir>/mock-servers.json` (and in-memory fallback for tests) without touching `workspace.json` in `core-storage/src/commonMain/kotlin/io/github/makeforge/clapi/core/storage/mockserver/MockServerRepository.kt`
- [X] T010 [P] Implement bounded FIFO `MockTrafficBuffer` (`maxEntries = 200`, `maxBodyPreviewBytes = 65_536`, newest-first `StateFlow<List<MockTrafficEntry>>`, `record()`, `snapshot()`, `clear()`) in `mock-server/src/commonMain/kotlin/io/github/makeforge/clapi/mock/server/MockTrafficBuffer.kt`
- [X] T011 [P] Add unit tests for `MockServerModels`, `MockServerSerializer`, `MockServerSchemaValidator` (valid YAML, syntax errors with line numbers, invalid `status` 999, invalid `basePath`, non-trailing `*`, duplicate route warning, `additionalProperties: false` typo rejection), and `MockServerRepository` round-trips in `core-storage/src/commonTest/kotlin/io/github/makeforge/clapi/core/storage/mockserver/MockServerStorageTest.kt`

**Checkpoint**: Foundation compiles and passes `:core-model:allTests :core-storage:allTests`; all user stories can now proceed.

---

## Phase 3: User Story 1 - Define, Run, and Hot-Reload a Local HTTP Mock Server via YAML (Priority: P1) 🎯 MVP

**Goal**: Compile HTTP mock routes with deterministic specificity & CORS, run an embedded Ktor Netty HTTP mock server bound to loopback by default, hot-reload live edits without restart, and coordinate multiple concurrent mock servers cleanly.

**Independent Test**: Start a mock server from YAML via `MockServerManager`, send HTTP requests covering all methods, `:param`/`{param}`/`*` routes, delays, CORS preflight, and unmatched 404s; update the YAML live while running and verify immediate response change without restart; submit invalid YAML while running and verify last valid config continues serving; test concurrent load and port conflicts.

### Implementation for User Story 1

- [X] T012 [P] [US1] Implement `HttpMockRouter` and `CompiledHttpMockTable` (normalizing `server.basePath` + route `path`, supporting `:param`, `{param}`, and trailing `*` wildcards, lexicographic specificity scoring static > parameterized > wildcard > declaration order, disabled route skipping, CORS preflight/header helper, and structured `404 Not Found` unmatched diagnostic response) in `mock-server/src/commonMain/kotlin/io/github/makeforge/clapi/mock/server/HttpMockRouter.kt`
- [X] T013 [US1] Implement `KtorHttpMockServerHost` using Ktor Netty (`connectionGroupSize = 1`, `workerGroupSize = 2`, `callGroupSize = 4`, `SO_REUSEADDR = true`, port `0` resolution, catch-all route delegating to `AtomicReference<CompiledHttpMockTable>` for zero-restart hot reload, per-route `delay(delayMs)`, traffic recording into `MockTrafficBuffer`, and graceful `stop()`) in `mock-server/src/commonMain/kotlin/io/github/makeforge/clapi/mock/server/KtorHttpMockServerHost.kt`
- [X] T014 [US1] Implement `MockServerManager` coordinating CRUD (`create`, `createFromStarter`, `updateYaml`, `patchRoute`, `duplicate`, `delete`), lifecycle (`start` with optional port override and `enforceLoopback` flag, `stop`, `restart`, `stopAll`), live hot-reload preserving last known valid table on invalid YAML, `StateFlow` runtime states, and monotonic revision increments in `mock-server/src/commonMain/kotlin/io/github/makeforge/clapi/mock/server/MockServerManager.kt`

### Tests for User Story 1

- [X] T015 [P] [US1] Add router unit tests (all 8 HTTP methods, `:param` & `{param}` extraction, `*` wildcard capture, static vs param vs wildcard specificity precedence, `basePath` prefixing, disabled routes, CORS preflight & custom `OPTIONS` override, duplicate route tie-breaking) in `mock-server/src/commonTest/kotlin/io/github/makeforge/clapi/mock/server/HttpMockRouterTest.kt`
- [X] T016 [P] [US1] Add live HTTP integration tests for `KtorHttpMockServerHost` and `MockServerManager` (start/stop, port `0` ephemeral bind, port-in-use bind error recovery, `delayMs` verification, live hot-reload <500ms without restart, invalid YAML keeps previous valid routes active, 100 concurrent HTTP requests with bounded 200-entry traffic buffer, delete stops active server, `stopAll` releases all ports) in `mock-server/src/commonTest/kotlin/io/github/makeforge/clapi/mock/server/KtorHttpMockServerHostTest.kt`

**Checkpoint**: User Story 1 is independently runnable and passes `rtk gradlew :mock-server:allTests` (Core HTTP Mock Server MVP ready).

---

## Phase 4: User Story 2 - Author, Control, and Debug Mock Servers via MCP for LLM Agents (Priority: P1)

**Goal**: Expose full Mock Server MCP resources (`clapi://mocks*`), 8 `clapi_*_mock_*` tools (including `validateOnly`, granular route patching, loopback-locked start/stop, and `unmatchedOnly` sanitized traffic inspection), and 2 agent prompts across both CLI and embedded Desktop MCP servers.

**Independent Test**: Connect to `ClapiMcpServer`, read `clapi://mocks/schema`, validate invalid YAML with `validateOnly: true`, upsert valid YAML, start server (confirming `127.0.0.1` enforcement even if YAML specifies `0.0.0.0`), trigger a matched and an unmatched request carrying `Authorization: Bearer secret`, call `clapi_get_mock_traffic(unmatchedOnly=true)` verifying header redaction, patch the missing route with `clapi_patch_mock_route`, verify 200 response, and verify `confirm=true` delete guard.

### Implementation for User Story 2

- [X] T017 [US2] Add Mock Server MCP DTOs (`MockServerSummaryDto`, `MockServerDetailDto`, `MockValidationIssueDto`, `UpsertMockServerInput`, `UpsertMockServerResultDto`, `PatchMockRouteInput`, `ControlMockServerInput`, `GetMockTrafficInput`, `SanitizedMockTrafficEntryDto`, `MockTrafficListDto`, `ClearMockTrafficResultDto`) and mock server methods (with default `UnsupportedOperationException` stubs so `:ui-shared`'s `AppStateWorkspaceBackend` compiles cleanly until T032 overrides them) to `McpWorkspaceBackend` in `mcp-server/src/commonMain/kotlin/io/github/makeforge/clapi/mcp/server/backend/McpWorkspaceBackend.kt`
- [X] T018 [P] [US2] Implement mock server backend operations (wrapping `MockServerManager`, enforcing `enforceLoopback = true` on start/restart, sanitizing traffic headers and bodies via `SecretSanitizer`, and formatting `clapi://mocks/schema` bundle with JSON schema + template summary + copyable starter YAML) in `mcp-server/src/commonMain/kotlin/io/github/makeforge/clapi/mcp/server/backend/HeadlessWorkspaceBackend.kt`
- [X] T019 [P] [US2] Register static resources (`clapi://mocks`, `clapi://mocks/schema`) and resource templates (`clapi://mocks/{mockId}`, `clapi://mocks/{mockId}/traffic`) in `mcp-server/src/commonMain/kotlin/io/github/makeforge/clapi/mcp/server/resources/McpResourceRegistry.kt`
- [X] T020 [P] [US2] Implement `MockServerTools : McpToolProvider` exposing `clapi_list_mock_servers`, `clapi_get_mock_server`, `clapi_upsert_mock_server` (with `validateOnly`), `clapi_patch_mock_route` (`upsert`/`delete`), `clapi_control_mock_server` (`start`/`stop`/`restart`, loopback-only), `clapi_delete_mock_server` (`confirm: true` guard), `clapi_get_mock_traffic` (`limit`, `method`, `statusCode`, `unmatchedOnly`, `maxBodyLength`), and `clapi_clear_mock_traffic` in `mcp-server/src/commonMain/kotlin/io/github/makeforge/clapi/mcp/server/tools/MockServerTools.kt`
- [X] T021 [P] [US2] Add `create_mock_from_collection` and `mock_unmatched_traffic` MCP prompts in `mcp-server/src/commonMain/kotlin/io/github/makeforge/clapi/mcp/server/prompts/McpPromptRegistry.kt`
- [X] T022 [US2] Wire `MockServerTools` into `ClapiMcpServer.allTools()` and `handleToolsCall()` in `mcp-server/src/commonMain/kotlin/io/github/makeforge/clapi/mcp/server/ClapiMcpServer.kt`

### Tests for User Story 2

- [X] T023 [P] [US2] Add end-to-end MCP protocol & security tests verifying all 4 resources, 8 tools, 2 prompts, `validateOnly` dry-run, `unmatchedOnly` traffic workflow, `0.0.0.0` → `127.0.0.1` loopback enforcement, `confirm=true` delete protection, and `SecretSanitizer` redaction of `Authorization`/`Cookie`/`X-Api-Key` headers in `mcp-server/src/commonTest/kotlin/io/github/makeforge/clapi/mcp/server/MockServerMcpToolsTest.kt`

**Checkpoint**: User Story 2 passes `rtk gradlew :mcp-server:allTests`; LLM agents can fully author, run, and debug HTTP mock servers via MCP.

---

## Phase 5: User Story 3 - Dynamic and Request-Aware Mock Responses (Priority: P2)

**Goal**: Enable dynamic per-request template interpolation (`req.*`, `| default:`, mock variables, non-secret bound environment variables, user-defined scriptable dynamic variables, and expanded built-in Faker variables) with hard secret-isolation invariants.

**Independent Test**: Send requests to mock routes containing `req.params.*`, `req.query.* | default: ...`, `req.headers.*`, `req.body.nested.field`, malformed JSON body, mock variables, bound environment non-secret variables, user-defined JS dynamic variables, built-in Faker tokens, and a `secret: true` / `_secret.*` reference; verify accurate resolution, fresh per-request Faker values, bounded script timeout, and 0% secret leakage with warning recorded on traffic entry.

### Implementation for User Story 3

- [X] T024 [P] [US3] Implement pure-Kotlin built-in Faker dynamic variables (`$randomBoolean`, `$randomFirstName`, `$randomLastName`, `$randomFullName`, `$randomEmail`, `$randomUserName`, `$randomPrice`, `$randomRecentDate`, `$randomDatePast`, `$randomDateFuture`, `$randomCity`, `$randomCountry`, `$randomCompanyName`, `$randomJobTitle`, `$randomPhoneNumber`, `$randomColor`, `$randomHexColor`, `$randomUrl`, `$randomIP`, `$randomLoremWord`, `$randomLoremSentence`) in `core-network/src/commonMain/kotlin/io/github/makeforge/clapi/core/network/FakerDynamicVariables.kt`
- [X] T025 [US3] Register the expanded `FakerDynamicVariables` in `VariableResolver.dynamicVariables` so both regular Clapi requests and mock servers share them in `core-network/src/commonMain/kotlin/io/github/makeforge/clapi/core/network/VariableResolver.kt`
- [X] T026 [US3] Implement `MockTemplateRenderer` (implementing `specs/036-http-mock-servers/contracts/template-expression-contract.md`: `req.method`/`path`/`params`/`query`/`headers` case-insensitive + bracket form/`body` dotted & indexed JSON navigation, `| default:` fallback filter, 5-layer resolution precedence, `ClapiDynamicVariableEngine` integration with 1000ms timeout and concurrency semaphore max 4, and strict secret blocklist for `secret: true`, `_secret.*`, and `@secret{...}` emitting warnings) in `mock-server/src/commonMain/kotlin/io/github/makeforge/clapi/mock/server/MockTemplateRenderer.kt`
- [X] T027 [US3] Wire `MockTemplateRenderer` and an environment variable provider callback (supplying only non-secret regular variables + inherited parent non-secret variables + blocked secret names + enabled user dynamic variables) into `KtorHttpMockServerHost`, `MockServerManager`, and `HeadlessWorkspaceBackend` (for standalone CLI MCP) for rendering response body, response headers, and custom status text in `mock-server/src/commonMain/kotlin/io/github/makeforge/clapi/mock/server/KtorHttpMockServerHost.kt`, `mock-server/src/commonMain/kotlin/io/github/makeforge/clapi/mock/server/MockServerManager.kt`, and `mcp-server/src/commonMain/kotlin/io/github/makeforge/clapi/mcp/server/backend/HeadlessWorkspaceBackend.kt`

### Tests for User Story 3

- [X] T028 [P] [US3] Add unit tests for all new built-in Faker tokens in `core-network/src/commonTest/kotlin/io/github/makeforge/clapi/core/network/FakerDynamicVariablesTest.kt`
- [X] T029 [P] [US3] Add unit and live HTTP tests for `MockTemplateRenderer` (precedence ordering, `req.*` extraction including malformed JSON graceful fallback, `| default:` syntax, user JS dynamic variables with timeout protection, and zero-leakage verification for `secret: true`, `_secret.*`, and `@secret{...}` with traffic entry warning) in `mock-server/src/commonTest/kotlin/io/github/makeforge/clapi/mock/server/MockTemplateRendererTest.kt`

**Checkpoint**: User Story 3 passes `rtk gradlew :core-network:allTests :mock-server:allTests`.

---

## Phase 6: User Story 4 - Live Incoming Traffic Inspection and Minimal Workspace UI (Priority: P2)

**Goal**: Provide a clean, minimal YAML-first Desktop UI (YAML syntax highlighting with inline schema diagnostics, Sidebar Mock Servers section, Mock Server tab with toolbar + YAML editor + Live Traffic Log panel, UI ↔ MCP live sync, and clean shutdown on app exit).

**Independent Test**: Launch desktop UI test harness, create a mock server from Sidebar, verify YAML syntax highlighting and gutter error diagnostics on invalid edit, click Start, verify sidebar running dot & port badge, send HTTP requests and verify real-time traffic rows + request/response inspector + Clear button, apply an MCP edit and verify open editor syncs, and verify `AppState.disposeAndAwait()` stops all running mock servers.

### Implementation for User Story 4

- [X] T030 [P] [US4] Add `LanguageMode.YAML` to `editor-core/src/commonMain/kotlin/io/github/makeforge/clapi/editor/core/LanguageMode.kt`, implement `YamlMode : LanguageModeProvider` (tokenizing keys, colons, strings, block scalars `|`/`>`, numbers, booleans/null, `#` comments, `-` list markers, `{{...}}` templates, and indentation-based folding) in `editor-core/src/commonMain/kotlin/io/github/makeforge/clapi/editor/core/YamlMode.kt`, and register it in `editor-core/src/commonMain/kotlin/io/github/makeforge/clapi/editor/core/LanguageRegistry.kt`
- [X] T031 [US4] Integrate `MockServerManager` into `AppState` (exposing observable mock server list, `mockServersExpanded` sidebar state, open mock server tab helpers, environment lookup provider wiring non-secret vars + secret blocklist + dynamic vars, and calling `mockServerManager.stopAll()` inside `AppState.dispose()`) in `ui-shared/src/commonMain/kotlin/io/github/makeforge/clapi/ui/shared/state/AppState.kt`
- [X] T032 [US4] Implement `McpWorkspaceBackend` mock server operations inside `AppStateWorkspaceBackend` delegating to `AppState.mockServerManager` so embedded Desktop MCP and UI share live state seamlessly in `ui-shared/src/commonMain/kotlin/io/github/makeforge/clapi/ui/shared/mcp/server/AppStateWorkspaceBackend.kt`
- [X] T033 [P] [US4] Create `SidebarMockServersSection.kt` (collapsible header, `+ New Mock Server` starter creation, server rows with HTTP badge, running status dot, bound port badge `:port`, quick Start/Stop icon button, context menu for Rename/Duplicate/Delete/Storage, desktop `PointerIcon.Hand` and hover states) in `ui-shared/src/commonMain/kotlin/io/github/makeforge/clapi/ui/shared/components/sidebar/SidebarMockServersSection.kt` and render it inside `ui-shared/src/commonMain/kotlin/io/github/makeforge/clapi/ui/shared/components/sidebar/Sidebar.kt`
- [X] T034 [P] [US4] Create `MockTrafficPanel.kt` displaying real-time newest-first traffic rows (timestamp, method badge, path, matched route / `Unmatched` badge, status code pill, latency ms), Unmatched-only filter toggle, Clear button, and split/expandable request & response headers/body inspector with vertical scrollbar in `ui-shared/src/commonMain/kotlin/io/github/makeforge/clapi/ui/shared/components/mockserver/MockTrafficPanel.kt`
- [X] T035 [US4] Add `DocsLinks.mockServers` in `ui-shared/src/commonMain/kotlin/io/github/makeforge/clapi/ui/shared/platform/DocsLinks.kt` and create `MockServerEditor.kt` (minimal split-pane workspace view: top toolbar with editable name, Start/Stop toggle, endpoint URL + Copy URL button, live validation pill, Storage/Git badge button, Docs help button wired to `DocsLinks.mockServers`, and explicit non-loopback bind warning banner when `server.host` is not `127.0.0.1`/`localhost`; primary `:editor-ui` `CodeEditor` in `LanguageMode.YAML` with debounced ~250ms validation, inline `InlineEditorError` gutter diagnostics, Ctrl/Cmd+S apply & live hot-reload, and non-destructive MCP revision sync banner; secondary `MockTrafficPanel`) in `ui-shared/src/commonMain/kotlin/io/github/makeforge/clapi/ui/shared/components/mockserver/MockServerEditor.kt`
- [X] T036 [US4] Wire Mock Server tabs using a dedicated `mockServerId: String?` tab discriminator on `RequestTabState` (keeping existing `RequestKind` exhaustive `when` branches untouched) in `ui-shared/src/commonMain/kotlin/io/github/makeforge/clapi/ui/shared/state/RequestTabState.kt`, `ui-shared/src/commonMain/kotlin/io/github/makeforge/clapi/ui/shared/components/RequestTabsBar.kt`, and `ui-shared/src/commonMain/kotlin/io/github/makeforge/clapi/ui/shared/MainScreen.kt` (including i18n strings in `ui-shared/src/commonMain/resources/i18n/en.json` and fallback locales)

### Tests for User Story 4

- [X] T037 [P] [US4] Add unit tests for `YamlMode` tokenization, `{{var}}` recognition, and indentation folding in `editor-core/src/commonTest/kotlin/io/github/makeforge/clapi/editor/core/YamlModeTest.kt`
- [X] T038 [P] [US4] Add Compose Desktop UI & lifecycle tests verifying sidebar mock server creation/start/stop, YAML validation diagnostics, live traffic row rendering & clear, UI ↔ embedded MCP sync, and `AppState.disposeAndAwait()` port cleanup in `ui-desktop/src/desktopTest/kotlin/io/github/makeforge/clapi/ui/desktop/MockServerUiTest.kt`

**Checkpoint**: User Story 4 passes `rtk gradlew :editor-core:desktopTest :ui-shared:desktopTest :ui-desktop:desktopTest`.

---

## Phase 7: User Story 5 - Standalone Storage and Git Synchronization (Priority: P3)

**Goal**: Persist mock servers standalone without altering OpenCollection v1.0.0 files, support Git synchronization (`<repo>/<sanitizedMockName>/mock.clapi.yaml`) standalone or shared alongside collections, keep ephemeral runtime state out of Git, and hot-reload running servers on Git Pull.

**Independent Test**: Save a local mock server and restart workspace verifying persistence & OpenCollection v1.0.0 validity; attach mock server to a local bare Git repo shared with a collection, commit/push `mock.clapi.yaml`, run server & send 50 requests & stop verifying 0 dirty Git files, push external edit to `mock.clapi.yaml`, pull in Clapi while running, and verify editor & live server hot-reload automatically.

### Implementation for User Story 5

- [X] T039 [US5] Generalize resource directory & display-name registration in `core-storage/src/commonMain/kotlin/io/github/makeforge/clapi/core/storage/git/GitRepositoryManager.kt` so both collections and mock servers share repository clones cleanly without name collisions
- [X] T040 [US5] Extend `WorkspaceRepository` to load/save `MockServerRepository` (`mock-servers.json`), persist machine-local mock settings (`localPortOverride`, `localEnvironmentOverride`, `mockServersExpanded`) in `PrivateStateRepository`, export Git-synced portable `mock.clapi.yaml` (omitting ephemeral runtime state), and reload + hot-reload Git-synced mock servers on Git Pull in `ui-shared/src/commonMain/kotlin/io/github/makeforge/clapi/ui/shared/persistence/WorkspaceRepository.kt` and `ui-shared/src/commonMain/kotlin/io/github/makeforge/clapi/ui/shared/persistence/PrivateStateRepository.kt`
- [X] T041 [P] [US5] Create `MockServerStorageDialog.kt` (reusing `StorageExtension` Local vs Git configuration with remote URL, branch, and system credentials validation) in `ui-shared/src/commonMain/kotlin/io/github/makeforge/clapi/ui/shared/components/mockserver/MockServerStorageDialog.kt`
- [X] T042 [US5] Extend `GitSyncDialog.kt` and `SidebarGitStatusIndicator.kt` to recognize Git-synced Mock Servers (both when selected standalone and when sharing a Git repo with Collections, displaying mock server names and triggering `WorkspaceRepository` mock reload on Pull) in `ui-shared/src/commonMain/kotlin/io/github/makeforge/clapi/ui/shared/components/GitSyncDialog.kt` and `ui-shared/src/commonMain/kotlin/io/github/makeforge/clapi/ui/shared/components/sidebar/SidebarGitStatusIndicator.kt`

### Tests for User Story 5

- [X] T043 [P] [US5] Add integration tests verifying local persistence across reloads, 100% OpenCollection v1.0.0 schema compliance on `workspace.json`, Git export/commit/push/pull of `mock.clapi.yaml` alongside a collection in a shared bare Git repo, 0 dirty Git changes after running/traffic/stopping, and live hot-reload on Git Pull in `qa-tests/src/jvmTest/kotlin/io/github/makeforge/clapi/qa/MockServerGitSyncIntegrationTest.kt`

**Checkpoint**: User Story 5 passes `rtk gradlew :core-storage:allTests :qa-tests:jvmTest`.

---

## Phase 8: User Story 6 - Comprehensive Product and Agent Documentation (Priority: P3)

**Goal**: Deliver complete, accurate, schema-verified user and LLM-agent documentation integrated into Clapi's VitePress documentation site and linked from the desktop UI.

**Independent Test**: Run automated test validating every YAML code block in `docs/mock-servers/` against `MockServerSchemaValidator`, verify all documented MCP names match `MockServerTools`/`McpResourceRegistry`/`McpPromptRegistry`, verify `DocsLinks.mockServers` links in UI, and run `cd docs && npm run docs:build` with zero errors or broken links.

### Implementation for User Story 6

- [X] T044 [P] [US6] Add `mockServersYaml` and `mockServersMcp` URL helpers to `ui-shared/src/commonMain/kotlin/io/github/makeforge/clapi/ui/shared/platform/DocsLinks.kt` and verify all in-app Mock Server help buttons (editor toolbar & sidebar header) resolve cleanly against the new `/mock-servers/` routes
- [X] T045 [P] [US6] Author `docs/mock-servers/index.md` (overview, quickstart, minimal YAML UI, live hot-reload, and traffic inspection) and `docs/mock-servers/yaml-reference.md` (complete `clapiMock: "1.0.0"` schema reference with annotated examples for static routes, `:param`/`{param}`, `*` wildcards, `basePath`, `delayMs`, CORS, headers, and status codes)
- [X] T046 [P] [US6] Author `docs/mock-servers/dynamic-responses.md` (`req.*` introspection, `| default:` fallback, precedence order, mock & bound environment variables, expanded built-in Faker tokens, user dynamic variables, and secret isolation rules) and `docs/mock-servers/git-sync.md` (dedicated storage layout, standalone vs shared repo with collections, portable vs runtime state)
- [X] T047 [P] [US6] Author `docs/mock-servers/mcp-automation.md` documenting all 4 `clapi://mocks*` resources, all 8 `clapi_*_mock_*` tools, 2 agent prompts, loopback/sanitization security guardrails, and an end-to-end "mock unmatched traffic" LLM agent walkthrough
- [X] T048 [US6] Register `Mock Servers` in top navigation and `/mock-servers/` sidebar in `docs/.vitepress/config.mts`, and extend `docs/automation/mcp-server.md`, `docs/organization/environments/dynamic-variables.md`, `docs/guide/core-concepts.md`, and `FEATURES.md` to reference HTTP Mock Servers and the new built-in Faker tokens

### Tests for User Story 6

- [X] T049 [P] [US6] Add automated documentation validation test that extracts all `clapiMock` YAML code blocks from `docs/mock-servers/*.md` and asserts zero schema validation errors via `MockServerSchemaValidator`, plus asserts all documented MCP tool/resource/prompt identifiers exist in `ClapiMcpServer` in `mcp-server/src/commonTest/kotlin/io/github/makeforge/clapi/mcp/server/MockServerDocsValidationTest.kt`
- [X] T050 [US6] Verify documentation site builds cleanly (`cd docs && npm run docs:build`) with zero broken links or Vue template interpolation errors

**Checkpoint**: User Story 6 passes both schema/MCP docs validation tests and VitePress production build.

---

## Phase 9: Polish & Cross-Cutting Concerns

**Purpose**: End-to-end validation, regression safety, release footprint check, and changelog/versioning update.

- [X] T051 Run full automated verification suite (`rtk gradlew :core-model:allTests :core-network:allTests :core-storage:allTests :editor-core:desktopTest :mock-server:allTests :mcp-server:allTests :ui-shared:desktopTest :ui-desktop:desktopTest :qa-tests:jvmTest`) and validate all scenarios in `specs/036-http-mock-servers/quickstart.md`
- [X] T052 Verify desktop packaging and release runtime smoke test (`rtk gradlew :ui-desktop:verifyPackagedRuntime`) confirming `:mock-server` introduces no startup regressions or unexpected artifact bloat
- [X] T053 Update `CHANGELOG.md` (adding a concise entry under `### New Features` — creating a new SemVer-bumped `## [X.Y.Z] - TBD` section if the topmost version is already released/tagged `v*` — and keeping `appVersion` in `gradle.properties` in sync per the Changelog & Versioning Policy in `AGENTS.md`)

---

## Dependencies & Execution Order

### Phase Dependencies

- **Phase 1 (Setup)**: No dependencies — start immediately.
- **Phase 2 (Foundational)**: Depends on Phase 1 — **BLOCKS** all user stories.
- **Phase 3 (US1 — Core HTTP Mock Engine, P1)**: Depends on Phase 2.
- **Phase 4 (US2 — MCP Server Integration, P1)**: Depends on Phase 3 (`MockServerManager` & `KtorHttpMockServerHost`).
- **Phase 5 (US3 — Dynamic Templates & Faker, P2)**: Depends on Phase 3 (can run **in parallel** with Phase 4!).
- **Phase 6 (US4 — Minimal YAML UI & Traffic Inspector, P2)**: Depends on Phase 3 & Phase 4 (`AppStateWorkspaceBackend` wiring; `YamlMode` T030 can run in parallel earlier!).
- **Phase 7 (US5 — Standalone Storage & Git Sync, P3)**: Depends on Phase 6 (UI storage dialog + `WorkspaceRepository` / `GitSyncDialog` integration).
- **Phase 8 (US6 — Product & Agent Documentation, P3)**: `docs/` authoring (T045–T047) can start after Phase 2 contracts stabilize; validation test T049 & `DocsLinks` T044 complete after Phases 4–7.
- **Phase 9 (Polish)**: Depends on all desired user stories being complete.

### Parallel Opportunities

- **Phase 2**: T005, T006, T009, T010 can all execute in parallel; T007 and T008 follow T005/T006.
- **After Phase 3 (MVP)**:
  - **Stream A (US2)**: MCP backend, resources, tools, prompts (T017–T023)
  - **Stream B (US3)**: Faker dynamic variables + `MockTemplateRenderer` (T024–T029)
  - **Stream C (US4 prep)**: `YamlMode` lexer in `:editor-core` (T030, T037)
  - **Stream D (US6 drafting)**: Docs pages in `docs/mock-servers/` (T045–T047)
- Within each story, all tasks marked `[P]` touch independent files and can run concurrently.

---

## Parallel Example: After Phase 3 Completes

```bash
# Run US2 (MCP), US3 (Templating/Faker), and US4 Editor Prep concurrently:
Task T019: "Register clapi://mocks* resources in mcp-server/.../McpResourceRegistry.kt"
Task T020: "Implement MockServerTools in mcp-server/.../MockServerTools.kt"
Task T024: "Implement FakerDynamicVariables in core-network/.../FakerDynamicVariables.kt"
Task T030: "Implement YamlMode in editor-core/.../YamlMode.kt"
```

---

## Implementation Strategy

### MVP First (Phases 1–4: US1 + US2)
1. Complete **Phase 1 (Setup)** + **Phase 2 (Foundational)**.
2. Complete **Phase 3 (US1)** → Locally runnable, hot-reloading HTTP mock server engine verified with automated tests.
3. Complete **Phase 4 (US2)** → Full MCP Server integration so LLM agents can immediately create, run, debug, and hot-reload mock servers!
4. **STOP & VALIDATE**: Test US1 + US2 end-to-end before layering UI and Git sync.

### Incremental Delivery
5. Add **Phase 5 (US3)** → Dynamic `req.*` templating, expanded Faker tokens, user dynamic variables, and secret isolation.
6. Add **Phase 6 (US4)** → Minimal YAML-first Desktop UI with `YamlMode`, gutter diagnostics, Sidebar controls, and live Traffic Inspector.
7. Add **Phase 7 (US5)** → Standalone Git Sync (`mock.clapi.yaml`) alongside collections.
8. Add **Phase 8 (US6)** → Complete VitePress documentation & automated YAML-example schema verification.
9. Finish **Phase 9 (Polish)** → Full regression suite, packaged runtime check, and `CHANGELOG.md` update.

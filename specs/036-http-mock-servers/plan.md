# Implementation Plan: Local HTTP Mock Servers

**Branch**: `036-http-mock-servers` | **Date**: 2026-12-05 | **Spec**: [spec.md](spec.md)

**Input**: Feature specification from `/specs/036-http-mock-servers/spec.md`

---

## Summary

Add first-class, zero-dependency **Local HTTP Mock Servers** to Clapi — stored in a dedicated, Git-syncable `clapiMock: "1.0.0"` YAML format (completely decoupled from OpenCollection v1.0.0), executed locally via an embedded Ktor Netty engine in a new `:mock-server` module with zero-restart live hot-reload, integrated with Clapi's variable/dynamic variable system (plus expanded built-in Faker tokens and strict secret isolation), operated through a minimal YAML-first desktop UI with a live traffic log, fully controllable by LLM agents via Clapi's `:mcp-server` (resources, tools, prompts), and backed by comprehensive VitePress documentation.

---

## Technical Context

**Language/Version**: Kotlin 2.4.10 (KMP with single `jvm("desktop")` target), JDK 25 (Temurin 25)

**Primary Dependencies**:
- Ktor Server 3.6.1 (`ktor-server-core`, `ktor-server-netty`, `ktor-server-test-host`) — already in [gradle/libs.versions.toml](file:///home/user/IdeaProjects/Clapi/gradle/libs.versions.toml)
- `kotlinx-serialization-json` 1.8.1, `kotlinx-coroutines-core` 1.10.2, `kotlinx-datetime` 0.6.2
- `com.charleskorn.kaml:kaml` 0.104.0 (YAML parsing/serialization)
- `com.networknt:json-schema-validator` 3.0.9 (Draft-07 JSON/YAML schema validation)
- `com.caoccao.javet:javet` 6.0.3 (existing V8 engine for user-defined dynamic variables via `:core-scripting`)
- Compose Multiplatform 1.13.0 (`:ui-shared`, `:ui-desktop`, `:editor-core`, `:editor-ui`)
- VitePress (`docs/`)

**Storage**:
- Local canonical registry: `~/.clapi/storage/mock-servers.json` (or `.clapi-dev/storage/mock-servers.json` in dev mode) managed by `MockServerRepository` in `:core-storage`.
- Git-synced portable definitions: `<gitRepo>/<sanitizedMockName>/mock.clapi.yaml` managed via existing `GitRepositoryManager` & `StorageExtension`.
- Ephemeral runtime state & traffic log: strictly in-memory (`StateFlow` + bounded 200-entry FIFO buffer); machine-local overrides in `PrivateStateRepository` (`private-state.json`).

**Testing**: `kotlin-test`, `junit4`, `coroutines-test`, `ktor-server-test-host`, `compose-ui-test-junit4-desktop`, Roborazzi desktop preview verification (where applicable), and VitePress `npm run docs:build`.

**Target Platform**: Desktop JVM (macOS, Linux, Windows).

**Project Type**: Multi-module Kotlin Multiplatform Desktop Application.

**Performance Goals**:
- Live hot-reload of valid YAML edits into running server in `<500ms` (target `<50ms` via atomic `CompiledHttpMockTable` swap).
- Sustain `>=100` concurrent incoming HTTP requests with bounded memory (`200` traffic entries max, `64 KB` body preview cap) and zero UI thread blocking.
- Debounced live YAML validation in editor (`~250ms`) with smooth virtualized scrolling.

**Constraints**:
- Zero external server dependencies (no Docker, Redis, or cloud accounts).
- Strict loopback default (`127.0.0.1`); MCP server tools strictly locked to `127.0.0.1`.
- Strict zero-secret-exfiltration: never resolve `secret: true` variables or external vault secrets inside mock responses; sanitize all MCP traffic logs via `SecretSanitizer`.
- Zero breakage to OpenCollection v1.0.0 schema compliance (`opencollection_v1.0.0.json` untouched).
- Zero unnecessary release artifact bloat (reuses already-bundled Ktor Netty, kaml, networknt, and pure-Kotlin Faker generators).

**Scale/Scope**:
- Single-user desktop workbench supporting multiple concurrent mock servers (typically 1–10 active, 10–200 routes per server) and real-time LLM agent automation via MCP.
- HTTP protocol only in v1 (`protocol: http`; `graphql` and `grpc` deferred to later specs).

---

## Constitution Check

*GATE: Must pass before Phase 0 research. Re-check after Phase 1 design.*

> **Note**: `.specify/memory/constitution.md` currently contains the uninitialized Spec Kit template placeholders. In accordance with repository governance ([DEVELOPMENT.md](file:///home/user/IdeaProjects/Clapi/DEVELOPMENT.md) and [AGENTS.md](file:///home/user/IdeaProjects/Clapi/AGENTS.md)), the following active architectural and operational gates are enforced:

| Gate | Requirement | Pre-Design Status | Post-Design Status |
| :--- | :--- | :---: | :---: |
| **Module Layering** | `ui-desktop` → `ui-shared` → feature modules (`:mock-server`, `:mcp-server`) → core modules (`:core-*`). Core modules never depend on feature or UI modules. | PASS | PASS — `:mock-server` depends only on `:core-model`, `:core-network`, `:core-storage`, `:core-scripting`. |
| **KMP `commonMain` Placement** | Business logic and UI composables live in `commonMain`; JVM-specific actuals live in `desktopMain`. | PASS | PASS — Models, serializer, validation contracts, MCP tools, and UI live in `commonMain`; schema validator actual & Ktor Netty host follow existing desktop patterns. |
| **Zero Secret Exfiltration** | Secret variables (`secret: true`) and external vault secrets never leak into mock responses or MCP outputs. | PASS | PASS — Secret blocklist in `MockTemplateRenderer` + `SecretSanitizer` on all MCP traffic DTOs + loopback-only MCP bind. |
| **OpenCollection Compliance** | OpenCollection v1.0.0 collections remain 100% compliant with `opencollection_v1.0.0.json`. | PASS | PASS — Mock servers use dedicated `clapiMock: "1.0.0"` format and separate `mock-servers.json` / `mock.clapi.yaml`. |
| **Release Size Discipline** | Avoid heavy new third-party dependencies. | PASS | PASS — Zero new Gradle dependencies required; reuses Ktor Netty, kaml, networknt, Javet, and pure-Kotlin Faker tokens. |
| **Changelog & Versioning Policy** | Update `CHANGELOG.md` and `gradle.properties` upon feature implementation (`AGENTS.md`). | PASS | PASS — Tracked for implementation tasks. |

---

## Project Structure

### Documentation (this feature)

```text
specs/036-http-mock-servers/
├── spec.md                                     # Feature specification
├── plan.md                                     # This file (/speckit-plan output)
├── research.md                                 # Phase 0 architectural decisions
├── data-model.md                               # Phase 1 domain & runtime entities
├── quickstart.md                               # Phase 1 end-to-end validation guide
├── contracts/
│   ├── clapi-mock-v1.0.0.schema.json           # Draft-07 JSON Schema for clapiMock v1.0.0
│   ├── mcp-mock-server-contract.md             # MCP resources, tools, prompts & security contract
│   └── template-expression-contract.md         # Template precedence, req.*, Faker & secret rules
├── checklists/
│   └── requirements.md                         # Spec quality checklist
└── tasks.md                                    # Phase 2 output (/speckit-tasks - NOT created here)
```

### Source Code (repository root)

```text
settings.gradle.kts                             # Register new ':mock-server' module

core-model/
└── src/commonMain/kotlin/io/github/makeforge/clapi/core/model/mockserver/
    ├── MockServerModels.kt                     # MockServerDocument, MockServerConfig, HttpMockRoute, HttpMockResponse, MockCorsConfig, MockHeader, MockVariable, MockProtocol
    └── MockRuntimeModels.kt                    # MockServerRuntimeState, MockServerLifecycleStatus, MockTrafficEntry, MockValidationIssue

core-network/
└── src/commonMain/kotlin/io/github/makeforge/clapi/core/network/
    ├── VariableResolver.kt                     # Register expanded Faker dynamic variables in VariableResolver.dynamicVariables
    └── FakerDynamicVariables.kt                # Pure-Kotlin built-in Faker tokens ($randomEmail, $randomFullName, $randomBoolean, $randomPrice, etc.)

core-storage/
├── src/commonMain/resources/mockserver/
│   └── clapi_mock_v1.0.0.json                  # Embedded Draft-07 JSON Schema
├── src/commonMain/kotlin/io/github/makeforge/clapi/core/storage/
│   ├── git/GitRepositoryManager.kt             # Generalize resource directory & display-name tracking for collections + mock servers
│   └── mockserver/
│       ├── MockServerSerializer.kt             # YAML (kaml) & JSON serialization, starter templates, line-aware error mapping
│       ├── MockServerSchemaValidator.kt        # expect class validating YAML/JSON against clapi_mock_v1.0.0.json + semantic checks
│       └── MockServerRepository.kt             # Local persistence (mock-servers.json) + StoredMockServerRecord
└── src/desktopMain/kotlin/io/github/makeforge/clapi/core/storage/mockserver/
    └── MockServerSchemaValidator.kt            # actual JVM implementation using networknt-json-schema

mock-server/                                    # NEW dedicated headless KMP (jvm("desktop")) module
├── build.gradle.kts
├── src/commonMain/kotlin/io/github/makeforge/clapi/mock/server/
│   ├── HttpMockRouter.kt                       # CompiledHttpMockTable, :param/{param}/* specificity matcher, CORS preflight & header synthesis
│   ├── MockTemplateRenderer.kt                 # req.* introspection, | default: filter, precedence layers, Javet semaphore/timeout, strict secret blocklist
│   ├── MockTrafficBuffer.kt                    # Bounded FIFO ring buffer (max 200 entries, 64KB body cap) + StateFlow
│   ├── KtorHttpMockServerHost.kt               # Embedded Ktor Netty server with AtomicReference<CompiledHttpMockTable> hot-reload & loopback enforcement
│   └── MockServerManager.kt                    # Multi-server lifecycle coordinator (CRUD, start/stop/restart/stopAll, hot-reload, revision tracking)
└── src/commonTest/kotlin/io/github/makeforge/clapi/mock/server/
    ├── HttpMockRouterTest.kt                   # Specificity, :param/{param}/*, methods, CORS, unmatched 404
    ├── MockTemplateRendererTest.kt             # req.*, defaults, Faker, user dynamic vars, secret blocking
    └── KtorHttpMockServerHostTest.kt           # Live HTTP requests, delayMs, hot-reload, concurrency (100 reqs), port 0/bind conflicts, MockServerManager lifecycle

mcp-server/
├── build.gradle.kts                            # Add implementation(project(":mock-server"))
└── src/commonMain/kotlin/io/github/makeforge/clapi/mcp/server/
    ├── backend/McpWorkspaceBackend.kt          # Add Mock Server DTOs & backend operations (with safe default stubs until all backends implement them)
    ├── backend/HeadlessWorkspaceBackend.kt     # Wire MockServerManager + MockServerRepository + environment variable provider for standalone CLI MCP
    ├── resources/McpResourceRegistry.kt        # Add clapi://mocks, clapi://mocks/schema, clapi://mocks/{mockId}, clapi://mocks/{mockId}/traffic
    ├── tools/MockServerTools.kt                # Implement all 8 clapi_*_mock_* tools with loopback & SecretSanitizer guards
    ├── prompts/McpPromptRegistry.kt            # Add create_mock_from_collection & mock_unmatched_traffic prompts
    └── ClapiMcpServer.kt                       # Register MockServerTools in default tool list

editor-core/
└── src/commonMain/kotlin/io/github/makeforge/clapi/editor/core/
    ├── LanguageMode.kt                         # Add LanguageMode.YAML
    ├── YamlMode.kt                             # YAML lexer (keys, strings, block scalars, numbers, booleans, comments, {{var}}) & indent folding
    └── LanguageRegistry.kt                     # Register YamlMode builtin

ui-shared/
├── build.gradle.kts                            # Add api(project(":mock-server"))
└── src/commonMain/kotlin/io/github/makeforge/clapi/ui/shared/
    ├── MainScreen.kt                           # Render MockServerEditor when active tab is a Mock Server tab
    ├── platform/DocsLinks.kt                   # Add mockServers, mockServersYaml, mockServersMcp links
    ├── state/AppState.kt                       # Own MockServerManager, sidebar expanded state, open mock server tabs, stopAll() in dispose()
    ├── state/RequestTabState.kt                # Add dedicated mockServerId: String? tab discriminator (keeps RequestKind enum untouched)
    ├── persistence/WorkspaceRepository.kt      # Persist/load mock servers, export Git-synced mock.clapi.yaml, reload on Git Pull
    ├── persistence/PrivateStateRepository.kt   # Persist machine-local mock settings (localPortOverride, localEnvironmentOverride, mockServersExpanded)
    ├── mcp/server/AppStateWorkspaceBackend.kt  # Implement McpWorkspaceBackend mock server operations against AppState's MockServerManager
    └── components/
        ├── RequestTabsBar.kt                   # Render Mock Server tab badge & title
        ├── GitSyncDialog.kt                    # Support Git-synced Mock Servers alongside Collections
        ├── sidebar/Sidebar.kt                  # Render SidebarMockServersSection
        ├── sidebar/SidebarGitStatusIndicator.kt # Track Git status for Git-synced Mock Servers
        ├── sidebar/SidebarMockServersSection.kt # Collapsible Mock Servers list, status dot, port badge, Start/Stop, + New
        └── mockserver/
            ├── MockServerEditor.kt             # Minimal split-pane tab: toolbar (incl. non-loopback warning banner) + YAML editor + Live Traffic panel
            ├── MockTrafficPanel.kt             # Live traffic table, unmatched badge, request/response inspector, Clear button
            └── MockServerStorageDialog.kt      # Local vs Git storage configuration dialog (reusing StorageExtension)
```

**Structure Decision**: Introduce a dedicated headless `:mock-server` module following the exact architectural pattern established by `:mcp-server` (`specs/029-mcp-server`). Models live in `:core-model`, serialization/schema validation/persistence live in `:core-storage`, shared built-in Faker variables live in `:core-network`, YAML highlighting lives in `:editor-core`, MCP tools/resources/prompts live in `:mcp-server`, and the minimal YAML-first desktop UI lives in `:ui-shared`. This keeps every layer independently testable and ready for future GraphQL/gRPC mock servers and CLI execution.

---

### Documentation Impact (`docs/`)

- **Impact**: **Add & Extend** — HTTP Mock Servers is a major new user-facing subsystem with a YAML-first authoring model and MCP agent automation surface (explicitly requested in FR-030 and FR-031).
- **Pages**:
  - **Add** `docs/mock-servers/index.md` — Overview, Quickstart, minimal YAML UI & Live Traffic Inspection guide.
  - **Add** `docs/mock-servers/yaml-reference.md` — Complete `clapiMock: "1.0.0"` YAML Schema Reference with validated examples (server config, routes, `:param`/`{param}`/`*`, delays, CORS, headers, status codes).
  - **Add** `docs/mock-servers/dynamic-responses.md` — Request introspection (`req.*`), default fallbacks, mock & environment variables, built-in Faker & user dynamic variables, and secret isolation rules.
  - **Add** `docs/mock-servers/git-sync.md` — Dedicated storage layout & Git synchronization (standalone vs. shared repo with collections, portable vs. ephemeral runtime state).
  - **Add** `docs/mock-servers/mcp-automation.md` — LLM agent workflow guide documenting `clapi://mocks*` resources, all 8 `clapi_*_mock_*` tools, prompts, security guardrails, and an end-to-end "mock unmatched traffic" example.
  - **Update** `docs/.vitepress/config.mts` — Register `Mock Servers` in top navigation (under **Automation** alongside MCP Server) and add the `/mock-servers/` sidebar section.
  - **Extend** `docs/automation/mcp-server.md` — Add the Mock Server resources, tools, and prompts summary with cross-links to `/mock-servers/mcp-automation`.
  - **Extend** `docs/organization/environments/dynamic-variables.md` — Document the newly added built-in Faker dynamic variables (`$randomEmail`, `$randomFullName`, `$randomBoolean`, `$randomPrice`, etc.).
  - **Extend** `docs/guide/core-concepts.md` — Briefly introduce Mock Servers alongside Collections, Environments, and MCP Server.
  - **Update** `FEATURES.md` — Add Local HTTP Mock Servers section (and update `CHANGELOG.md` / `gradle.properties` during implementation per `AGENTS.md`).

---

## Complexity Tracking

No constitution or architectural gate violations exist. The dedicated `:mock-server` module mirrors `:mcp-server` cleanly, adds zero external dependencies, and preserves strict module layering and OpenCollection v1.0.0 schema compliance.

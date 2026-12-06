<!-- Modified by MakeForge (2026) -->
# Changelog

All notable changes to Clapi are documented here.

---

## [1.1.0] - TBD

### New Features

- **Windows Microsoft Store MSIX Packaging & CI Submission**: Configured Nucleus `TargetFormat.AppX` with the Microsoft Partner Center identity (`MakeForge.Clapi`, Store ID `9N7ZLTZR3Z0Z`), added Windows MSIX packaging and manifest verification (`Clapi-<version>-windows-x64.msix`) alongside the NSIS `.exe` installer in `.github/workflows/release.yml`, and added an automated `publish-microsoft-store` job via Microsoft Store Developer CLI (`msstore`) that runs on tag releases when Partner Center secrets are configured.
- **macOS Homebrew Tap Distribution**: Added the `MakeForge/homebrew-tap` Cask (`brew install --cask makeforge/tap/clapi`), automated cask version and SHA256 updates in `.github/workflows/release.yml` on tag releases, and updated macOS installation documentation.
- **Request Execution History & MCP History Inspection**: Replaced the deduplicated MRU history list with a full chronological, date-grouped, filterable execution history (recording saved, unsaved/ad-hoc, test-suite, and MCP runs), added a per-request response history dropdown button directly adjacent to the response pane `...` overflow menu, introduced detached read-only **History Snapshot** tabs with **Restore to Request**, **Save as New Request**, **Re-send**, and **Delete** actions that never overwrite live edits, added configurable memory/disk/body retention bounds and live footprint stats in **Settings → Data** with lazy local persistence and zero-exfiltration secret redaction, and exposed read-only MCP history tools (`clapi_list_history`, `clapi_inspect_history`) and resources (`clapi://history`, `clapi://history/{executionId}`).
- **Local HTTP Mock Servers, Faker Dynamic Variables & MCP Mock Automation**: Added standalone, YAML-first (`clapiMock: "1.0.0"`) local HTTP mock servers powered by an embedded Ktor Netty engine (`:mock-server`) with zero-restart live hot-reload, `:param`/`{param}`/`*` specificity routing, `basePath`, artificial delays, and CORS; expanded built-in dynamic variables with 21 offline Faker generators (`$randomFullName`, `$randomEmail`, `$randomPrice`, etc.) alongside `req.*` introspection, `| default:` fallbacks, and user V8 dynamic variables with strict zero-secret-exfiltration isolation; added native `YamlMode` highlighting/folding in `:editor-core`, a collapsible Sidebar **Mock Servers** section, split-pane YAML editor with inline schema gutter diagnostics and real-time bounded **Live Traffic** inspection, standalone storage (`mock-servers.json`) and Git Sync (`mock.clapi.yaml`) alongside Collections with live pull hot-reload, full MCP Server automation (4 `clapi://mocks*` resources, 8 `clapi_*_mock_*` tools, 2 agent prompts, loopback-only enforcement, and `SecretSanitizer` redaction), and complete VitePress documentation under `/automation/mock-servers/`.
- **Local GraphQL & gRPC Mock Servers**: Extended `clapiMock: "1.0.0"` additively with `protocol: graphql` and `protocol: grpc` (zero new external dependencies). Added an embedded **GraphQL mock engine** supporting HTTP `POST` (`application/json` single & batched arrays, `application/graphql`) and `GET`, explicit & anonymous root-field operation matching, variable & header predicates, `data`/`errors` envelopes, optional SDL-driven `__schema`/`__type` introspection, and `req.variables.*` templating. Added an embedded **gRPC unary mock engine** with disk/Git-relative `.proto` and `inlineProtos` compilation, dynamic JSON ↔ Protobuf binary encoding, all 17 gRPC status codes, initial headers & trailing metadata, `match.body`/`match.metadata` predicates, live hot-reloadable Server Reflection (`v1` & `v1alpha`), and `req.body.*`/`req.metadata.*` templating with strict zero-secret-exfiltration isolation. Upgraded MCP mock tools/resources/prompts (`protocol` filtering, multi-protocol `clapi://mocks/schema` examples, GraphQL/gRPC `clapi_patch_mock_route`, and sanitized metadata/trailer traffic), the Sidebar protocol creation menu (`HTTP`, `GQL`, `gRPC` badges), protocol-aware Live Traffic & editor Docs links, Git-relative `.proto` hot-reload on Pull, and schema-verified GraphQL & gRPC documentation (`/automation/mock-servers/graphql`, `/automation/mock-servers/grpc`).
- **Bundled MCP Reference Documentation (`clapi_docs` & `clapi://docs`)**: Added a build-time cacheable Gradle task (`generateMcpDocsIndex`) in `:mcp-server` that filters and cleans `docs/**/*.md` (stripping VitePress badges, Vue screenshot/install tags, and `v-pre` wrappers) into a classpath resource without Node.js or committed generated files, and exposed the progressive-disclosure `clapi_docs` tool (`list`, ranked `search`, and full/section-scoped `read`) alongside `clapi://docs` (`application/json`) and `clapi://docs/{slug}` (`text/markdown`) MCP resources.
- **Import Specifications from URL**: Added a **URL** source tab to the Import Specification dialog (`ImportSourceType.URL`) as an alternative to local file selection and clipboard import, validating and downloading remote HTTP/HTTPS OpenAPI 3.0+, OpenCollection, and Insomnia v5 specifications via `SpecificationUrlFetcher` (respecting configured proxy, redirect, and timeout settings without interpolating environment variables).

### Fixes

- **Linux Startup `StackOverflowError` / `CompositionErrorContextKt` Crash**: Increased the packaged JVM thread stack size from `-Xss256k` to `-Xss1m` so Compose 1.13 + Nucleus Tao layout placement and JDK 25 `LambdaMetafactory` classfile generation no longer exhaust the `main` thread stack on Linux.
- **Crash Dialog Restart Button**: Fixed `GlobalCrashHandler.restartApplication()` so packaged native installers (`.deb`, `.rpm`, `.dmg`, `.exe`) relaunch the native `Clapi` executable via `jpackage.app-path` / `ProcessHandle` even when started with zero CLI arguments, preserving original launch arguments and inheriting standard I/O instead of falling back to a non-existent `lib/runtime/bin/java`.
- **Global Settings Documentation Buttons**: Kept **Open Help & About** exclusively on the **General** settings pane, replaced it with section-specific **Open Docs** buttons linking directly to the relevant documentation page on documented panes (Network, Proxy, Secrets Manager, Scripts, and MCP Server), and removed the button on settings panes without dedicated documentation (Editor, Theme, Language, and Data).
- **Embedded MCP Server Compatibility & Shutdown Lifecycle**: Fixed Streamable HTTP compatibility with external MCP clients (such as Antigravity / Gemini) by immediately flushing `GET /mcp` SSE response headers instead of hanging, negotiating MCP protocol version `2025-03-26` alongside `2025-06-18` and `2024-11-05`, supporting JSON-RPC batch payloads, and adding required JSON Schema `items` definitions to all 10 array tool parameters. Hardened shutdown and restart lifecycle by closing active SSE channels on `KtorMcpServerHost.stop()`, enabling `SO_REUSEADDR`, stopping the embedded MCP server immediately on exit/restart/JVM shutdown hook, and retrying transient `Address already in use` bind errors on startup.
- **Embedded MCP Server Live UI Sync**: Synchronized embedded MCP mutations and executions live into the Clapi Desktop UI inside Compose mutable snapshots—automatically expanding the sidebar and opening/focusing tabs when MCP creates or updates collections, folders, or requests (while preserving unrelated unsaved drafts and closing deleted tabs), showing a live loading indicator and full response/assertions in the active request tab on `clapi_execute_request` and `clapi_subscribe_rabbitmq`, and recording History, Network Logs, Console, and standalone Test Results.

---

## [1.0.1] - 2026-12-04

### New Features

- **Linux RPM Package & Standardized Release Naming**: Added Linux `.rpm` release builds (`Clapi-<version>-linux-x86_64.rpm`) and standardized all release artifact filenames with explicit OS and architecture qualifiers (`windows-x64.exe`, `macos-arm64.dmg`, `linux-amd64.deb`, `linux-x86_64.rpm`, `linux-x86_64.jar`).
- **Smart Documentation Downloads**: Added an OS-aware Download split-button and dynamic latest-version install commands (with a direct download button on Windows) on the documentation site.

### Fixes

- **Documentation & In-App Help Links**: Fixed broken documentation links, VitePress sidebar/nav routes, and 18 stale in-app documentation URLs in `DocsLinks`.
- **Packaged Smoke Test & UI Test Stability**: Fixed packaged smoke-test timeout handling and macOS headless launcher clean exit, and stabilized desktop editor Compose UI tests with `MainDispatcherRule`.
- **Release CI & macOS Builds**: Migrated macOS `.dmg` builds to Codemagic (`mac_mini_m2`) and deduplicated redundant `Quality Check` / `Quality Gate` runs on identical commits.
- **Dependencies & Security Tooling**: Upgraded Nucleus to stable `3.0.2` (`window-runtime` / `window-material3`) and updated Compose Multiplatform (`1.12.2`), FileKit (`0.17.1`), Keeper Secrets Manager (`17.4.0`), Logback (`1.6.8`), SLF4J (`2.0.20`), CycloneDX (`3.6.1`), and `github/codeql-action` (`v4`).

---

## [1.0.0] - 2026-11-23

### New Features

- **Core API Client & Protocols**: Desktop-native multi-protocol API client with HTTP/REST, Server-Sent Events (SSE), LLM streaming, GraphQL ([#30](https://github.com/MakeForge/Clapi/issues/30)), WebSocket ([#29](https://github.com/MakeForge/Clapi/issues/29)), gRPC with collection-level Protobuf management and proto folder workflow ([#21](https://github.com/MakeForge/Clapi/issues/21), [#23](https://github.com/MakeForge/Clapi/issues/23)), and RabbitMQ messaging (Publish/Subscribe & RPC).
- **OpenCollection Data Model & Multiple Collections**: Canonical OpenCollection storage format with support for managing multiple collections and folder-level settings/request defaults inheritance ([#7](https://github.com/MakeForge/Clapi/issues/7), [#19](https://github.com/MakeForge/Clapi/issues/19), [#24](https://github.com/MakeForge/Clapi/issues/24)).
- **Collection Import**: Import collections and environments from OpenAPI, OpenCollection, Postman, and Insomnia v5 ([#20](https://github.com/MakeForge/Clapi/issues/20), [#41](https://github.com/MakeForge/Clapi/issues/41)).
- **Git-Native Sync**: Built-in Git collection synchronization workflow ([#25](https://github.com/MakeForge/Clapi/issues/25)).
- **Authentication & OAuth2**: Support for Basic, Bearer, API Key, and OAuth2 authentication flows with dynamic OAuth2 access token variables ([#26](https://github.com/MakeForge/Clapi/issues/26), [#27](https://github.com/MakeForge/Clapi/issues/27)).
- **External Secret Managers**: External secret variable resolution ([#22](https://github.com/MakeForge/Clapi/issues/22)) with integrations for KeePassXC ([#28](https://github.com/MakeForge/Clapi/issues/28)), AWS Secrets Manager ([#31](https://github.com/MakeForge/Clapi/issues/31)), Azure Key Vault ([#32](https://github.com/MakeForge/Clapi/issues/32)), GCP Secret Manager ([#33](https://github.com/MakeForge/Clapi/issues/33)), and Keeper Security Cloud ([#34](https://github.com/MakeForge/Clapi/issues/34)).
- **Environments & Dynamic Variables**: Environment inheritance, visual customization, import/export enhancements ([#42](https://github.com/MakeForge/Clapi/issues/42)), user-defined scriptable dynamic variables ([#43](https://github.com/MakeForge/Clapi/issues/43)), and typed dynamic variables with modernized variable editor UI ([#44](https://github.com/MakeForge/Clapi/issues/44)).
- **Built-in MCP Server & Client**: Embedded Model Context Protocol (MCP) server for AI agent integration alongside MCP client request support ([#45](https://github.com/MakeForge/Clapi/issues/45)).
- **Scripting & Code Editor**: Javet V8 JavaScript pre/post-request scripting engine and custom Compose code editor with syntax highlighting, find/replace, go-to-line, folding, and diagnostics.
- **Desktop Workspace UX**: Drag-and-drop request tab reordering, collapsible/detachable response viewer, desktop UI polish ([#37](https://github.com/MakeForge/Clapi/issues/37)), native window titlebar integration, and JDK 25 AOT-cached native installers (macOS `.dmg`, Linux `.deb`, Windows `.exe`, and universal Fat JAR).
- **Undoable Action Snackbar**: Bottom-right action snackbar with one-click Undo for deleting (requests, folders with nested contents, collections, environments, history items), moving, and renaming items, enforcing single-snackbar replacement with a configurable auto-dismiss duration (1–60 seconds, default 5s) in General Global Settings.
- **Persistent Logging & Documentation**: Asynchronous persistent file and diagnostics logging ([#46](https://github.com/MakeForge/Clapi/issues/46)) and VitePress documentation site ([#40](https://github.com/MakeForge/Clapi/issues/40)).

### Fixes

---

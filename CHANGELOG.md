<!-- Modified by MakeForge (2026) -->
# Changelog

All notable changes to Clapi are documented here.

---

## [1.1.1] - 2026-12-11

### New Features

### Fixes

- **Git Sync Reliability & Diff Viewer**: Fixed YAML round-trip and save diffs, added pending-push commit counts, remote add/delete pull discovery, per-file `+/-` line stats, and read-only file diffs.
- **Kotlin 2.5 Build Compatibility**: Migrated timestamp and clock usage to Kotlin's standard time API to resolve CI compilation failures after dependency upgrades.
- **Repository Rename URLs**: Updated in-app documentation, crash-report, license, GitHub Pages, and release links to target `MakeForge/Clapi-Desktop`.
- **Full-Journey Desktop UX E2E Tests**: Added end-to-end UI tests covering collection, folder, request, external secret manager setup, live execution, redaction, and reload persistence.

---

## [1.1.0] - 2026-12-06

### New Features

- **Local Mock Servers (HTTP, GraphQL & gRPC)**: Added YAML-first local mock servers with live hot-reload, conditional request matching, Faker templates, traffic inspection, Git sync, and MCP automation.
- **Request Execution History**: Added chronological execution history, per-request response history dropdowns, read-only snapshot tabs with restore/re-send actions, retention settings, and MCP inspection.
- **Import Specifications from URL**: Added direct URL import for remote OpenAPI 3.0+, OpenCollection, and Insomnia v5 specifications.
- **Top Toolbar MCP Server Quick Control**: Added an MCP Server status icon next to Global Variables with a live green/red indicator, quick enable/disable toggle, and settings shortcut.
- **MCP Server Logs & Async Log File**: Added structured MCP server logging to a dedicated bottom-bar **MCP Logs** view and an asynchronous rolling `mcp-server.log` file.
- **Bundled MCP Reference Documentation**: Exposed searchable Clapi documentation to AI agents via the `clapi_docs` MCP tool and `clapi://docs` resources.
- **Windows Microsoft Store & macOS Homebrew Distribution**: Added Microsoft Store MSIX packaging and publishing alongside a macOS Homebrew Cask (`brew install --cask makeforge/tap/clapi`).

### Fixes

- **Linux Startup Crash**: Fixed a Linux startup `StackOverflowError` by increasing the packaged JVM thread stack size.
- **Crash Dialog Restart**: Fixed the crash dialog restart button so packaged installers relaunch the native Clapi executable reliably.
- **Embedded MCP Server Compatibility & Live UI Sync**: Fixed Streamable HTTP/SSE compatibility, batch JSON-RPC handling, shutdown port cleanup, and live Desktop UI updates during MCP calls.
- **Headless MCP Readiness & Version Sync**: Added startup readiness logs with endpoint addresses in headless MCP modes and synced MCP version reporting with the app version.
- **Editor & RabbitMQ Reliability**: Fixed RabbitMQ dirty tracking and tab persistence, stopped HTTP header leakage on non-HTTP tabs, and resolved editor scroll/layout issues.
- **Sidebar Context Menus & Section Order**: Positioned sidebar right-click menus at the mouse cursor, labeled HTTP request creation as "HTTP Request", and moved Mock Servers below Environments.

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

- **Core API Client & Protocols**: Desktop-native multi-protocol API client with HTTP/REST, Server-Sent Events (SSE), LLM streaming, GraphQL ([#30](https://github.com/MakeForge/Clapi-Desktop/issues/30)), WebSocket ([#29](https://github.com/MakeForge/Clapi-Desktop/issues/29)), gRPC with collection-level Protobuf management and proto folder workflow ([#21](https://github.com/MakeForge/Clapi-Desktop/issues/21), [#23](https://github.com/MakeForge/Clapi-Desktop/issues/23)), and RabbitMQ messaging (Publish/Subscribe & RPC).
- **OpenCollection Data Model & Multiple Collections**: Canonical OpenCollection storage format with support for managing multiple collections and folder-level settings/request defaults inheritance ([#7](https://github.com/MakeForge/Clapi-Desktop/issues/7), [#19](https://github.com/MakeForge/Clapi-Desktop/issues/19), [#24](https://github.com/MakeForge/Clapi-Desktop/issues/24)).
- **Collection Import**: Import collections and environments from OpenAPI, OpenCollection, Postman, and Insomnia v5 ([#20](https://github.com/MakeForge/Clapi-Desktop/issues/20), [#41](https://github.com/MakeForge/Clapi-Desktop/issues/41)).
- **Git-Native Sync**: Built-in Git collection synchronization workflow ([#25](https://github.com/MakeForge/Clapi-Desktop/issues/25)).
- **Authentication & OAuth2**: Support for Basic, Bearer, API Key, and OAuth2 authentication flows with dynamic OAuth2 access token variables ([#26](https://github.com/MakeForge/Clapi-Desktop/issues/26), [#27](https://github.com/MakeForge/Clapi-Desktop/issues/27)).
- **External Secret Managers**: External secret variable resolution ([#22](https://github.com/MakeForge/Clapi-Desktop/issues/22)) with integrations for KeePassXC ([#28](https://github.com/MakeForge/Clapi-Desktop/issues/28)), AWS Secrets Manager ([#31](https://github.com/MakeForge/Clapi-Desktop/issues/31)), Azure Key Vault ([#32](https://github.com/MakeForge/Clapi-Desktop/issues/32)), GCP Secret Manager ([#33](https://github.com/MakeForge/Clapi-Desktop/issues/33)), and Keeper Security Cloud ([#34](https://github.com/MakeForge/Clapi-Desktop/issues/34)).
- **Environments & Dynamic Variables**: Environment inheritance, visual customization, import/export enhancements ([#42](https://github.com/MakeForge/Clapi-Desktop/issues/42)), user-defined scriptable dynamic variables ([#43](https://github.com/MakeForge/Clapi-Desktop/issues/43)), and typed dynamic variables with modernized variable editor UI ([#44](https://github.com/MakeForge/Clapi-Desktop/issues/44)).
- **Built-in MCP Server & Client**: Embedded Model Context Protocol (MCP) server for AI agent integration alongside MCP client request support ([#45](https://github.com/MakeForge/Clapi-Desktop/issues/45)).
- **Scripting & Code Editor**: Javet V8 JavaScript pre/post-request scripting engine and custom Compose code editor with syntax highlighting, find/replace, go-to-line, folding, and diagnostics.
- **Desktop Workspace UX**: Drag-and-drop request tab reordering, collapsible/detachable response viewer, desktop UI polish ([#37](https://github.com/MakeForge/Clapi-Desktop/issues/37)), native window titlebar integration, and JDK 25 AOT-cached native installers (macOS `.dmg`, Linux `.deb`, Windows `.exe`, and universal Fat JAR).
- **Undoable Action Snackbar**: Bottom-right action snackbar with one-click Undo for deleting (requests, folders with nested contents, collections, environments, history items), moving, and renaming items, enforcing single-snackbar replacement with a configurable auto-dismiss duration (1–60 seconds, default 5s) in General Global Settings.
- **Persistent Logging & Documentation**: Asynchronous persistent file and diagnostics logging ([#46](https://github.com/MakeForge/Clapi-Desktop/issues/46)) and VitePress documentation site ([#40](https://github.com/MakeForge/Clapi-Desktop/issues/40)).

### Fixes

---

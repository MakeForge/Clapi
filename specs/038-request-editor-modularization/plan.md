# Implementation Plan: Request Tab State & Editor Modularization

**Branch**: `038-request-editor-modularization` | **Date**: 2026-12-06 | **Spec**: [spec.md](./spec.md)

**Input**: Feature specification from `/specs/038-request-editor-modularization/spec.md`

## Summary

Decompose Clapi's monolithic `RequestTabState` god-class into a thin universal tab shell backed by a `sealed interface TabPayload` (10 per-type state payloads) and 5 composable capability slices (`AuthState`, `ScriptsState`, `HttpBodyState`, `MessageVariantsState`, `HttpResponseState`). Consolidate duplicated request editor chrome into 8 shared desktop building blocks under `components/editor/`, split 5 oversized single-file editors into focused feature subpackages, separate execution/resolution logic from UI presentation, and fix high-severity bugs (broken RabbitMQ dirty tracking & persistence, leaked HTTP system headers, RabbitMQ Headers & Props nested-scroll crash hazard, render-pass state mutations, missing desktop scrollbars, and timeline list-copying overhead).

## Technical Context

**Language/Version**: Kotlin 2.1.21 (Kotlin Multiplatform, `jvm("desktop")` target, JDK 25)  
**Primary Dependencies**: Compose Multiplatform 1.8.1 (Material 3, Foundation Desktop Scrollbars, Compose Resources), Ktor 3.1.2, `kotlinx.serialization.json`, `kotlinx.coroutines`, `editor-core`, `editor-ui`, `core-model`, `core-network`, `core-storage`, `core-scripting`  
**Storage**: `PlatformStorage` (`TabsRepository` JSON key `"clapi.tabs"`, `WorkspaceRepository`), OpenCollection YAML/JSON files (`core-storage`)  
**Testing**: `kotlin.test` / JUnit (`:ui-shared:desktopTest`), Compose Desktop UI & E2E tests (`:ui-desktop:desktopTest`), Roborazzi screenshot tests (`:ui-desktop:verifyRoborazziDesktop`), JVM E2E suite (`:qa-tests:jvmTest`)  
**Target Platform**: Desktop JVM (macOS, Linux, Windows — no Android/iOS/Web targets)  
**Project Type**: Desktop API Client & MCP Workbench (`ui-shared` + thin `ui-desktop` launcher)  
**Performance Goals**: Zero UI-thread freezes on > 100 KB payload edits during dirty checking; zero full-list copies on unrelated recompositions for 1,000-message WebSocket/RabbitMQ timelines; minimal per-tab memory allocation (only active protocol's collections allocated)  
**Constraints**: 100% backward compatibility with existing saved `clapi.tabs` JSON snapshots, workspaces, and OpenCollection YAML/JSON files; preserve UI test tags where applicable; all 4 i18n bundles (`en`, `de`, `es`, `fr`) must stay complete (`I18nCompletenessTest`); strict adherence to `create-compose-ui-kmp-desktop` guidelines  
**Scale/Scope**: ~215 `RequestTabState` references across `ui-shared`, ~272 constructor sites across `ui-shared`/`ui-desktop`/`qa-tests`, 10 tab archetypes, 7 sub-tab bar implementations, 5 address bars, 5 oversized editor files (640–921 lines each)

## Constitution Check

*GATE: Must pass before Phase 0 research. Re-check after Phase 1 design.*

Note: `.specify/memory/constitution.md` currently contains the uncustomized template placeholders; therefore, governance gates are evaluated against the project's documented architectural & coding standards in `DEVELOPMENT.md`, `AGENTS.md`, `.github/copilot-instructions.md`, and `.agents/skills/create-compose-ui-kmp-desktop/SKILL.md`:

| Gate | Status | Verification |
|---|---|---|
| **Module Dependency Boundaries** (`ui-desktop` → `ui-shared` → `editor-*`/`core-*`; no reverse deps) | PASS | All state and editor changes stay inside `ui-shared/src/commonMain`; previews/tests remain in `ui-desktop/src/desktopTest` and `ui-shared/src/commonTest`. |
| **No Android ViewModels / DI / Android APIs** | PASS | Uses plain Compose observable state holders (`RequestTabState`, `TabPayload`, capability slices) coordinated by `AppState`. |
| **Compose Desktop Ergonomics** (scrollbars, `handPointerHover()`, `Modifier` first optional param, zero backwards writes, `Strings` i18n) | PASS | Directly remediates every existing violation (nested scroll, backwards writes, missing scrollbars, missing modifiers, hardcoded strings). |
| **Backward Compatibility & Testability** | PASS | `TabsRepository` preserves existing format-2 JSON keys; exhaustive `sealed interface TabPayload` enables isolated unit tests per tab type. |
| **Changelog & Versioning Policy** (`AGENTS.md`) | PASS | During implementation, `CHANGELOG.md` (and `gradle.properties` if bumping) will be updated under the active unreleased section. |

*Post-Phase 1 Re-Check*: All Phase 1 contracts (`tab-state-contract.md`, `shared-editor-components-contract.md`) and `data-model.md` comply with every gate above without introducing new modules, external dependencies, or architectural violations.

## Project Structure

### Documentation (this feature)

```text
specs/038-request-editor-modularization/
├── plan.md                                      # This file
├── research.md                                  # Phase 0 architectural decisions
├── data-model.md                                # Phase 1 tab shell, capability slices & 10 payloads
├── quickstart.md                                # Phase 1 validation & test guide
├── checklists/
│   └── requirements.md                          # Spec quality checklist (16/16 passed)
├── contracts/
│   ├── tab-state-contract.md                    # TabPayload & capability interfaces contract
│   └── shared-editor-components-contract.md     # Shared editor UI building blocks contract
└── tasks.md                                     # Phase 2 output (/speckit-tasks)
```

### Source Code (repository root)

```text
ui-shared/src/commonMain/kotlin/io/github/makeforge/clapi/ui/shared/
├── MainScreen.kt                                # Delegates active tab rendering to WorkspaceTabContent
├── state/
│   ├── RequestTabState.kt                       # Thin universal tab shell + dirty tracking + factories
│   ├── Enums.kt                                 # Adds FolderEditorTab; keeps per-protocol tab enums
│   ├── UrlQuerySync.kt                          # Extracted pure URL <-> Params sync helpers
│   └── tab/                                     # NEW: Isolated tab state & capability slices
│       ├── TabPayload.kt                        # sealed interface TabPayload + capability interfaces
│       ├── CapabilityStates.kt                  # AuthState, ScriptsState, HttpBodyState, MessageVariantsState, HttpResponseState, RetryConfigState
│       ├── HttpTabPayload.kt                    # HTTP payload + system header sync
│       ├── GrpcTabPayload.kt                    # gRPC payload + single body EditorViewModel cache
│       ├── GraphQlTabPayload.kt                 # GraphQL payload + variant helpers
│       ├── WebSocketTabPayload.kt               # WebSocket payload + WebSocketRuntimeState
│       ├── RabbitMqTabPayload.kt                # RabbitMQ payload + RabbitMqRuntimeState
│       ├── McpTabPayload.kt                     # MCP payload
│       ├── FolderAndCollectionPayloads.kt       # FolderTabPayload, CollectionTabPayload
│       └── WorkspaceSpecialPayloads.kt          # MockServerTabPayload, HistorySnapshotTabPayload
├── persistence/
│   ├── TabsRepository.kt                        # Exhaustive TabPayload save/load + RabbitMQ & OAuth2 support
│   └── OpenCollectionModelMapping.kt            # Updated to map typed TabPayloads & MessageVariantsState
└── components/
    ├── editor/                                  # NEW: Cross-protocol reusable editor building blocks
    │   ├── EditorSubTabBar.kt                   # Unified scrollable desktop sub-tab bar (replaces 7 bars)
    │   ├── RequestUrlField.kt                   # Variable-aware URL field + Resolved URL Preview popup
    │   ├── EditorActionControls.kt              # SendStopButton, SaveButton, ConnectionActionButton, ConnectionStatusPill
    │   ├── DualScriptEditorPane.kt              # Unified Pre/Post & single-phase ScriptEditor wrapper
    │   ├── MessageVariantStrip.kt               # Shared variant chips + draggable RenameVariantDialog
    │   ├── PayloadMessagePane.kt                # Protocol-agnostic message composer (WS + RabbitMQ)
    │   ├── RequestDocsPane.kt                   # Unified Markdown docs editor (GraphQL + WS + RabbitMQ)
    │   ├── EditorFormControls.kt                # CompactCodeField, LabeledCodeField, LabeledCheckbox, CompactDropdownField
    │   └── WorkspaceTabContent.kt               # Single exhaustive tab dispatch + WorkspaceSplitLayout
    ├── auth/                                    # NEW: Split from AuthEditor.kt (778 lines)
    │   ├── AuthEditor.kt
    │   ├── OAuth2EditorSection.kt
    │   ├── AuthInheritPanel.kt
    │   └── AuthFormFields.kt
    ├── body/                                    # NEW: Split from BodyEditor.kt (863 lines)
    │   ├── BodyEditor.kt
    │   ├── RawBodyEditor.kt
    │   ├── FormDataBodyEditor.kt
    │   └── BinaryBodyEditor.kt
    ├── grpc/                                    # NEW: Split from GrpcRequestEditor.kt (921 lines)
    │   ├── GrpcRequestEditor.kt
    │   ├── GrpcRequestBar.kt
    │   └── GrpcMessageEditor.kt
    ├── graphql/                                 # EXTENDED: Split from GraphQLRequestEditor.kt (832 lines)
    │   ├── GraphQLRequestEditor.kt
    │   ├── GraphQLAddressBar.kt
    │   ├── GraphQLBodyPane.kt
    │   └── GraphQLSettingsPane.kt
    ├── requestbar/                              # NEW: Split from RequestBar.kt (640 lines)
    │   ├── RequestBar.kt
    │   ├── RetryConfigDialog.kt
    │   └── CopyFormatButton.kt
    ├── rabbitmq/                                # UPDATED: Fix nested scroll, backwards write, scrollbars, reuse editor/
    │   ├── RabbitMqRequestEditor.kt             # Moved from components/ root (with re-export if needed)
    │   ├── RabbitMqConnectionBar.kt
    │   ├── RabbitMqAmqpTab.kt
    │   ├── RabbitMqHeadersPropsTab.kt           # VerticalSplitPane separating properties & KeyValueEditor
    │   ├── RabbitMqSettingsTab.kt               # Extracted from RabbitMqRequestEditor.kt + scrollbar
    │   ├── RabbitMqTimelinePane.kt              # derivedStateOf filtering + PlatformLazyVerticalScrollbar
    │   └── RabbitMqRpcReplyPane.kt              # PlatformColumnVerticalScrollbar
    ├── websocket/                               # UPDATED: Reuse editor/ building blocks & derivedStateOf filtering
    │   ├── WebSocketRequestEditor.kt
    │   ├── WebSocketAddressBar.kt
    │   ├── WebSocketSettingsPane.kt
    │   └── WebSocketTimelinePane.kt
    ├── executor/
    │   ├── GrpcRequestExecutor.kt               # Absorbs resolveGrpcCallRequest & resolveGrpcIncludePaths
    │   ├── RequestCommandExporter.kt            # Absorbs buildCopyFormats from RequestEditor.kt
    │   └── ...                                  # Updated to read typed TabPayloads & capability interfaces
    ├── RequestEditor.kt                         # Focused HTTP editor only (dead WS branch & non-UI helpers removed)
    ├── FolderEditor.kt                          # Uses FolderTabPayload + EditorSubTabBar (backwards write removed)
    ├── CollectionEditor.kt                      # Uses CollectionTabPayload + EditorSubTabBar (shadowed state removed)
    └── KeyValueEditor.kt                        # Adds modifier: Modifier = Modifier

ui-shared/src/commonMain/resources/i18n/
├── en.json, de.json, es.json, fr.json           # New localized keys kept 100% in sync across all 4 locales

ui-shared/src/commonTest/kotlin/io/github/makeforge/clapi/ui/shared/
├── state/TabPayloadIsolationAndDirtyTest.kt     # NEW: Per-type state isolation, RabbitMQ & large-body dirty checks, system header isolation
└── persistence/TabsRepositoryRabbitMqTest.kt    # NEW: RabbitMQ & legacy format-2 snapshot round-trip persistence

ui-desktop/src/desktopTest/kotlin/io/github/makeforge/clapi/ui/desktop/
└── components/SharedEditorComponentsUiTest.kt   # NEW: RabbitMQ Headers & Props scroll safety, unified sub-tab bar, URL preview, RenameVariantDialog hotkeys
```

**Structure Decision**: Keep all shared state and Compose UI inside `ui-shared/src/commonMain`, extending the existing feature-subpackage convention (`components/websocket/`, `components/rabbitmq/`, `components/mcp/`, `components/sidebar/`) with `state/tab/`, `components/editor/`, `components/auth/`, `components/body/`, `components/grpc/`, and `components/requestbar/`. Legacy standalone `GraphQLPanel.kt` and `RealtimePanel.kt` remain untouched per spec assumptions.

### Documentation Impact (`docs/`)

- **Impact**: Update
- **Pages**:
  - `docs/settings/architecture.md` — Update the `RequestTabState` bullet under `## State Management` to reflect the modular `TabPayload` and reusable capability slices architecture. No new pages or `docs/.vitepress/config.mts` navigation changes are warranted since user-facing protocol workflows and file formats remain backward-compatible.

## Execution Phases (Implementation Order)

To keep the build and tests green at every milestone:
1. **Milestone 1 (Foundational State & Immediate Correctness Fixes — US1 + US2)**:
   - Implement `state/tab/` (`TabPayload`, capability interfaces, 5 capability slices, 10 concrete payloads).
   - Refactor `RequestTabState` to wrap `payload: TabPayload`, delegating `dirtySnapshot()`, `dispose()`, and `HttpTabPayload.syncSystemHeaders()`.
   - Update `TabsRepository` (adding RabbitMQ & OAuth2 persistence while preserving format-2 JSON compatibility), `AppState`, `OpenCollectionModelMapping`, and `components/executor/` to use typed payloads and capability interfaces.
   - Fix `RabbitMqHeadersPropsTab` nested scroll (`VerticalSplitPane`), `FolderEditor` backwards write (`FolderEditorTab`), `RabbitMqConnectionBar` backwards write (`LaunchedEffect`), and RabbitMQ scrollbars.
   - Verify `:ui-shared:desktopTest` and `:ui-desktop:desktopTest`.
2. **Milestone 2 (Shared Editor Building Blocks — US3)**:
   - Create `components/editor/` (`EditorSubTabBar`, `RequestUrlField`, `EditorActionControls`, `DualScriptEditorPane`, `MessageVariantStrip` + `RenameVariantDialog`, `PayloadMessagePane`, `RequestDocsPane`, `EditorFormControls`, `WorkspaceTabContent` + `WorkspaceSplitLayout`).
   - Migrate HTTP, Folder, Collection, gRPC, GraphQL, WebSocket, RabbitMQ, and MCP editors to reuse these shared components; remove dead `WebSocket` dispatch from `RequestEditor.kt` and shadowed state from `CollectionEditor.kt`; add `modifier: Modifier = Modifier` to `KeyValueEditor` and public editors.
3. **Milestone 3 (Bloated File Splits, Ergonomics, Localization & Polish — US4)**:
   - Split `GrpcRequestEditor.kt`, `GraphQLRequestEditor.kt`, `AuthEditor.kt`, `BodyEditor.kt`, and `RequestBar.kt` into focused subpackages; move `resolveGrpcCallRequest`/`resolveGrpcIncludePaths`, `buildCopyFormats`, and URL query sync out of UI files.
   - Replace `messages.toList()` remember keys with `derivedStateOf` in WebSocket & RabbitMQ timelines; audit `handPointerHover()` and add missing localization keys across `en.json`, `de.json`, `es.json`, `fr.json`.
   - Update `docs/settings/architecture.md` and `CHANGELOG.md`; run full verification (`desktopTest`, `verifyRoborazziDesktop`, `qa-tests:jvmTest`).

## Complexity Tracking

No constitution/guideline violations require justification. The refactoring strictly reduces architectural complexity by replacing a 688-line flat god-class and 7 duplicated UI chrome patterns with focused, single-responsibility modules.

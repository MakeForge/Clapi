# Feature Specification: Request Tab State & Editor Modularization

**Feature Branch**: `038-request-editor-modularization`

**Created**: 2026-12-06

**Status**: Draft

**Input**: User description: "Analyze RequestTabState and the different request type editors (like RabbitMqRequestEditor etc.) for best practices, component reuse, bloated components, and god-like state objects, and specify the modularization, reuse consolidation, and bug fixes."

## User Scenarios & Testing *(mandatory)*

### User Story 1 - Reliable Editing, Unsaved-Change Tracking & Scrolling Across All Request Types (Priority: P1)

As an API client user working across HTTP, gRPC, GraphQL, WebSocket, RabbitMQ, MCP, Folder, and Collection tabs, I want every edit I make to be accurately tracked as unsaved, safely persisted across restarts, free of default headers from unrelated protocols, and rendered with stable, scrollable desktop layouts so I never lose work or hit broken screens.

**Why this priority**: Silent failure to track unsaved changes or persist edits in RabbitMQ causes direct data loss, leaking HTTP headers onto non-HTTP requests corrupts outgoing payloads, and nested-scrolling layout errors in RabbitMQ Headers & Properties can crash or render the editor unusable. These correctness issues must be resolved first.

**Independent Test**: Open a RabbitMQ request tab, edit broker connection settings, exchange, queue, routing key, AMQP properties, request settings, and documentation; verify the unsaved indicator appears for each edit, survives switching tabs and restarting the application, contains no stray HTTP headers by default, and renders both AMQP properties and custom headers cleanly with visible desktop scrollbars.

**Acceptance Scenarios**:

1. **Given** an open RabbitMQ request tab in a saved state, **When** the user modifies any RabbitMQ-specific setting (operation mode, broker connection, exchange, queue, routing key, reply queue, AMQP properties, execution settings, or documentation), **Then** the tab is immediately marked as having unsaved changes, and reverting the edit restores the clean state.
2. **Given** an open RabbitMQ request tab with unsaved or saved configuration, **When** the application restarts and restores open tabs, **Then** all RabbitMQ configuration fields are restored accurately without data loss.
3. **Given** a newly created RabbitMQ or MCP request tab, **When** the user opens its Headers view, **Then** no default HTTP system headers (such as Content-Type, Accept, or User-Agent) are pre-populated unless explicitly added by the user.
4. **Given** an open RabbitMQ tab on the Headers & Properties sub-tab with many custom headers, **When** the user views and scrolls both the AMQP properties section and the custom headers table, **Then** the layout renders without errors, both sections remain reachable and usable, and visible desktop scrollbars appear whenever content overflows.
5. **Given** a RabbitMQ tab whose broker host, port, virtual host, or TLS setting is edited in the AMQP sub-tab, **When** the user views the top connection bar, **Then** the formatted broker address stays synchronized smoothly without flicker, cursor jumps, or render-loop instability.
6. **Given** a Folder tab whose active sub-tab was previously set to an unsupported section, **When** the Folder editor opens, **Then** it transitions cleanly to the default Variables tab without state instability during rendering.

---

### User Story 2 - Isolated, Type-Specific Tab State Architecture (Priority: P1)

As a product maintainer extending Clapi with new request protocols and workspace tab types, I want each tab type to own only its own configuration, navigation, and runtime state—composing reusable cross-cutting capabilities like authentication, scripts, and message variants—so that tabs do not allocate unused state for unrelated protocols and new protocols cannot silently omit dirty tracking, persistence, or rendering.

**Why this priority**: A single flat state container shared across 10 tab archetypes (8 request/collection kinds plus History Snapshot and Mock Server) directly causes silent omissions (like RabbitMQ dirty tracking and persistence), cross-protocol field hijacking (RabbitMQ reusing WebSocket message fields), and unnecessary memory/serialization overhead on every keystroke.

**Independent Test**: Create tabs of every supported type (HTTP, gRPC, GraphQL, WebSocket, RabbitMQ, MCP, Folder, Collection, Mock Server, History Snapshot), edit and save each type, inspect their dirty-change detection and session restore behavior, and verify that editing one protocol's message variants or settings operates solely on that protocol's own state with no cross-protocol leakage.

**Acceptance Scenarios**:

1. **Given** an open tab of any specific type (e.g., HTTP, gRPC, GraphQL, WebSocket, RabbitMQ, MCP, Folder, Collection, Mock Server, or History Snapshot), **When** the tab is instantiated, **Then** it maintains only the universal tab identity/lifecycle metadata plus the state specific to that tab's type, without allocating collections or configuration fields belonging to unrelated tab types.
2. **Given** a tab type that supports a cross-cutting capability (authentication, pre/post scripts, headers/parameters/variables, or multi-variant message payloads), **When** the user edits that capability, **Then** the editor operates strictly on that capability's dedicated state slice rather than requiring access to every unrelated protocol field on the tab.
3. **Given** a RabbitMQ tab and a WebSocket tab both using multi-variant message payloads, **When** the user adds, renames, switches, or edits message variants in RabbitMQ, **Then** RabbitMQ uses a protocol-agnostic message-variant capability rather than WebSocket-specific state fields or WebSocket-branded identifiers.
4. **Given** any tab type with unsaved-change detection, **When** a user edits a field on a small or large (> 100 KB) payload, **Then** dirty-change tracking evaluates only the state belonging to that tab's type without serializing fields from unrelated protocols or silently ignoring non-HTTP protocol changes.
5. **Given** a developer adding a new tab type in the future, **When** they define the new tab type, **Then** the system requires explicit handling for dirty-change snapshots, session persistence, header synchronization, and workspace rendering rather than falling through silently.

---

### User Story 3 - Unified, Reusable Editor Controls Across All Request Types (Priority: P2)

As an API client user switching between HTTP, gRPC, GraphQL, WebSocket, RabbitMQ, MCP, Folder, and Collection tabs, I want sub-tab bars, address/connection bars, script editors, message variant controls, documentation editors, settings forms, and split-pane layouts to look and behave consistently everywhere so that desktop conveniences like scrollbars, hover states, resolved-URL preview, and keyboard shortcuts work uniformly across protocols.

**Why this priority**: Currently, sub-tab bars are re-implemented 7 different ways, address bars 5 ways, script switchers 4 ways, and docs panes 3 ways. Consolidating them removes hundreds of lines of duplicated UI, eliminates subtle UX drift (missing scrollbars, missing variable autocomplete in scripts, inconsistent rename dialogs), and brings features like resolved-URL preview to every protocol.

**Independent Test**: Open one tab each of HTTP, gRPC, GraphQL, WebSocket, RabbitMQ, MCP, Folder, and Collection. Verify consistent sub-tab bar scrolling/hover/badges, consistent URL input with resolved-URL preview, consistent Pre/Post script switching with variable suggestions, consistent variant rename dialog with Escape/Save shortcuts, consistent Markdown docs editing, and consistent split-pane layout behavior.

**Acceptance Scenarios**:

1. **Given** any request, folder, or collection editor whose sub-tabs overflow the available pane width, **When** the user hovers over tabs or scrolls horizontally with a mouse wheel or scrollbar, **Then** all editors use the same unified sub-tab bar behavior with consistent height, active indicator, hover highlight, hand cursor, count badges, and horizontal desktop scrollbar.
2. **Given** an HTTP, gRPC, GraphQL, WebSocket, or RabbitMQ tab containing `{{variable}}` tokens in its endpoint/broker address, **When** the user interacts with the top address bar, **Then** the address field supports consistent variable highlighting, undo history, and an on-demand resolved-URL preview popup, alongside consistent primary action (Send/Stop/Connect/Publish/Subscribe), Save, and documentation help controls.
3. **Given** a WebSocket or RabbitMQ tab showing a live connection status, **When** the connection transitions between disconnected, connecting, connected, disconnecting, and error states, **Then** both editors display a consistent connection status indicator pill.
4. **Given** a gRPC, GraphQL, WebSocket, or RabbitMQ tab on its Scripts sub-tab, **When** the user edits Pre-request or Post-request/On-message scripts, **Then** the script editor uses a unified script pane with consistent phase switching, variable autocomplete suggestions, and cursor-position indicator support matching the application setting.
5. **Given** a GraphQL, WebSocket, or RabbitMQ tab with message/query variants, **When** the user adds, selects, deletes, or renames a variant, **Then** all three editors use a consistent variant strip and a draggable rename dialog that supports Escape to cancel and the Save shortcut to confirm.
6. **Given** a GraphQL, WebSocket, or RabbitMQ tab on its Docs sub-tab, **When** the user writes Markdown documentation, **Then** all three editors render the same unified documentation editor with consistent framing and scrolling.
7. **Given** any request tab in the main workspace, **When** the workspace selects the active editor and applies the user's side-by-side vs. stacked response layout preference, **Then** tab routing is handled in a single unified location with no dead/duplicate dispatch paths, and split-pane layout and collapse behavior operate consistently.

---

### User Story 4 - Focused Editor Modules & Desktop Ergonomics Compliance (Priority: P3)

As a desktop user and maintainer, I want large multi-section editors to be broken into focused, clearly organized modules with presentation separated from execution logic, full desktop ergonomics (scrollbars, hover cursors, responsive timeline filtering), and properly localized labels so the UI remains fast, accessible, and easy to evolve.

**Why this priority**: Monolithic 600–900+ line editor files that mix UI rendering with request-building logic slow down maintenance and obscure desktop ergonomics defects (hardcoded English labels, missing hover cursors, redundant list copies on timeline recomposition).

**Independent Test**: Inspect all request editor areas in the desktop UI: verify visible scrollbars on every scrollable pane, pointer hand cursors and hover states on all interactive controls, localized labels when switching application languages, smooth scrolling/filtering on a 1,000-message WebSocket or RabbitMQ timeline, and modular organization with execution helpers separated from visual components.

**Acceptance Scenarios**:

1. **Given** every scrollable pane across RabbitMQ, WebSocket, GraphQL, gRPC, HTTP, Folder, and Collection editors (including settings, AMQP topology, headers/properties, RPC reply, and message timelines), **When** content exceeds the viewport, **Then** a visible, draggable desktop scrollbar is present.
2. **Given** a WebSocket or RabbitMQ message timeline containing 1,000 messages, **When** the user types a filter query or new messages stream in, **Then** filtering updates smoothly without redundant full-list cloning on unrelated UI refreshes.
3. **Given** any clickable button, chip, tab, dropdown trigger, or icon control in any request editor, **When** the user hovers over it with a mouse, **Then** the cursor changes to a pointer hand and provides appropriate hover feedback.
4. **Given** the user switches the application display language, **When** viewing any request editor, dialog, or settings pane refactored under this feature, **Then** all user-visible headings, placeholders, tooltips, and action labels resolve from the centralized localization catalog rather than hardcoded English strings.
5. **Given** any reusable editor panel or leaf component, **When** embedded in a parent layout or automated UI test, **Then** it accepts and applies caller layout constraints cleanly on its root container without shadowing or duplicating parent-owned tab selection state.
6. **Given** the gRPC, GraphQL, Authentication, Body, and HTTP Request Bar editors, **When** maintainers inspect or modify a sub-feature (e.g., OAuth2 settings, multipart form body, gRPC call resolution, GraphQL body pane), **Then** each sub-feature resides in its own focused, consistently organized module with request-resolution/execution logic separated from UI presentation.

---

### Edge Cases

- **Backward compatibility with existing saved data**: Existing saved workspaces, open-tab snapshots, and OpenCollection YAML/JSON files saved prior to this refactoring MUST load cleanly with zero data loss or migration errors.
- **Large payload dirty tracking (> 100 KB)**: Editing a large JSON/GraphQL/gRPC/WebSocket/RabbitMQ payload must still mark the tab dirty without freezing the UI thread, and saving must accurately reset the dirty state.
- **RabbitMQ Subscribe mode tab visibility**: Switching a RabbitMQ tab into Subscribe mode while viewing the Message or Headers & Props tab must transition cleanly to a visible tab (e.g., AMQP) without state-mutation loops or invalid tab index errors.
- **Renaming tabs while dirty**: Renaming any tab type (request, folder, collection, mock server) must preserve its dirty status accurately without corrupting its saved baseline snapshot.
- **Closing tabs with active connections or in-flight work**: Closing an HTTP, gRPC, GraphQL, WebSocket, RabbitMQ, or MCP tab must cleanly dispose only that tab's active resources (cached editor models, in-flight requests, subscriptions/sessions).
- **Empty or single variant edge cases**: Deleting a variant must never leave an out-of-bounds active variant index, and users must not be able to leave a variant list with zero active selections when variants are enabled.
- **Extreme window/pane narrowing**: Narrowing any editor pane must allow the unified sub-tab bar to scroll horizontally and keep top bar controls usable without clipping or crashing.

## Requirements *(mandatory)*

### Functional Requirements

#### State Isolation, Dirty Tracking & Persistence
- **FR-001**: The system MUST decompose per-tab state so that universal tab metadata (identity, name, location, dirty status, persistence revision, save baseline) is separated from protocol- and tab-type-specific state.
- **FR-002**: Each of the 10 tab types (HTTP, gRPC, GraphQL, WebSocket, RabbitMQ, MCP, Folder, Collection, Mock Server, History Snapshot) MUST maintain only the configuration, UI navigation, and runtime state relevant to that type, without allocating unused state structures for unrelated types.
- **FR-003**: Reusable cross-cutting state capabilities (authentication configuration, pre/post scripts, HTTP body state, multi-variant message payloads, and HTTP/RPC response state) MUST be modeled as self-contained slices composed only into tab types that support them.
- **FR-004**: RabbitMQ message payloads and variants MUST use a protocol-agnostic message-variant capability rather than sharing WebSocket-named fields or WebSocket-specific identifiers.
- **FR-005**: Unsaved-change detection MUST delegate to each tab type's own state representation so that every mutable configuration field—explicitly including all RabbitMQ fields—is accurately tracked when modified or reverted.
- **FR-006**: Session tab persistence MUST save and restore full configuration for all editable tab types, explicitly including RabbitMQ tabs, while preserving full backward compatibility with previously saved tab snapshots and collection files.
- **FR-007**: Default HTTP system headers (Content-Type, Accept, User-Agent) MUST only be initialized and synchronized for HTTP tabs, never leaking onto RabbitMQ, MCP, gRPC, GraphQL, WebSocket, Folder, or Collection tabs.
- **FR-008**: Tab disposal MUST clean up each tab type's own live resources (cached editor instances, in-flight operations, active subscriptions) through a uniform tab-type lifecycle contract.

#### Shared Reusable Editor Components
- **FR-009**: All request, folder, and collection editors MUST use a single unified sub-tab bar component supporting horizontal scrolling, mouse-wheel scrolling, a visible horizontal desktop scrollbar when overflowing, hover styling, pointer cursor icons, optional tab icons, and optional count badges.
- **FR-010**: Top address/connection bars across HTTP, gRPC, GraphQL, WebSocket, and RabbitMQ editors MUST share a reusable URL/endpoint input component featuring variable highlighting, per-tab undo history, and an on-demand resolved-URL preview popup.
- **FR-011**: Primary execution/connection buttons (Send/Stop, Connect/Disconnect, Publish/Subscribe/Send RPC), Save buttons, and live connection status pills MUST be extracted into shared reusable controls rather than duplicated across individual protocol editors.
- **FR-012**: Pre-request and Post-request/On-message script editing across gRPC, GraphQL, WebSocket, and RabbitMQ editors MUST reuse a unified script pane component that consistently wires available variable suggestions and the cursor-position indicator preference.
- **FR-013**: Multi-variant payload/query management across WebSocket, RabbitMQ, and GraphQL MUST reuse a unified variant selector strip and a unified draggable rename dialog supporting Escape to cancel and Save shortcut to confirm.
- **FR-014**: Request documentation editing across GraphQL, WebSocket, and RabbitMQ MUST reuse a unified Markdown documentation editor component.
- **FR-015**: Labeled single-line form fields and checkboxes used across RabbitMQ, GraphQL, and WebSocket settings/configuration tabs MUST use shared form-control components.
- **FR-016**: Workspace tab routing and responsive side-by-side vs. stacked split-pane layout handling MUST be unified into a single dispatch point, eliminating dead or duplicated routing branches and ensuring consistent layout behavior across editors.

#### Desktop Correctness, Ergonomics & Modularity
- **FR-017**: The RabbitMQ Headers & Properties tab MUST eliminate nested unbounded vertical scrolling so that both AMQP basic properties and the custom headers table render and scroll reliably without layout exceptions or collapsed content.
- **FR-018**: All state synchronization in editors (including Folder default-tab fallback and RabbitMQ address-bar synchronization) MUST happen via side-effect/event handlers rather than mutating observable state directly during rendering.
- **FR-019**: All scrollable editor panes across every request type (including RabbitMQ AMQP, Headers & Properties, Settings, Timeline, and RPC Reply panes) MUST provide visible, mouse-interactive desktop scrollbars.
- **FR-020**: Every public or reusable editor panel and leaf control MUST accept external layout and sizing constraints applied directly to its outermost container and MUST NOT mirror or shadow parent-owned tab selection state unnecessarily.
- **FR-021**: High-volume message timelines (WebSocket and RabbitMQ) MUST compute filtered message views reactively without copying the entire message list as a cache key on unrelated UI updates.
- **FR-022**: All clickable controls across the refactored editors MUST display pointer hand cursors on hover and consistent hover styling, and all user-facing strings introduced or touched in these editors MUST be served through the centralized localization catalog.
- **FR-023**: Oversized multi-responsibility editors (gRPC, GraphQL, Authentication, Body, and HTTP Request Bar) MUST be organized into focused, single-purpose feature modules, with request-resolution and command-export logic separated from visual editor components.

### Key Entities

- **Tab Shell**: Universal metadata and lifecycle wrapper for any open workspace tab (identifier, display name, collection/folder hierarchy reference, dirty flag, persistence revision, saved baseline snapshot).
- **Tab Type Payload**: Closed set of 10 distinct per-type state models (HTTP, gRPC, GraphQL, WebSocket, RabbitMQ, MCP, Folder, Collection, Mock Server, History Snapshot), each owning its own persisted fields, UI sub-tab selection, dirty-snapshot computation, and resource cleanup.
- **Reusable Capability Slices**: Composable state units shared across applicable tab types—Authentication Configuration, Scripts Configuration, HTTP Body Configuration, Message Variants, and Execution Response State.
- **Shared Editor Building Blocks**: Cross-protocol UI components (Sub-Tab Bar, Address/URL Field with Preview, Action & Status Controls, Dual Script Pane, Variant Strip & Rename Dialog, Docs Pane, Form Controls, Workspace Split Layout).

## Success Criteria *(mandatory)*

### Measurable Outcomes

- **SC-001**: 100% of editable configuration fields across all 10 tab types—including every RabbitMQ field—trigger accurate unsaved-change detection on edit, revert cleanly when undone, and round-trip cleanly across application restart.
- **SC-002**: 0 default HTTP system headers appear on newly created RabbitMQ, MCP, gRPC, GraphQL, WebSocket, Folder, or Collection tabs.
- **SC-003**: 0 layout exceptions, nested-scroll crashes, or render-pass state-mutation defects occur when navigating every sub-tab of all 10 tab types.
- **SC-004**: 100% of scrollable panes across all request editors display visible, mouse-interactive desktop scrollbars when content overflows.
- **SC-005**: The number of distinct sub-tab bar implementations is reduced from 7 to 1, docs pane implementations from 3 to 1, variant rename dialogs from 2 to 1, and duplicate send/save/status-pill implementations are consolidated into shared controls.
- **SC-006**: 0 protocol editors read or mutate state fields named for a different protocol (specifically eliminating RabbitMQ's reliance on WebSocket fields and WebSocket-specific identifiers).
- **SC-007**: All 5 oversized multi-responsibility editors (gRPC, GraphQL, Authentication, Body, and HTTP Request Bar) are decomposed into focused, single-responsibility feature units, with 0 request-resolution or command-export routines remaining inside visual editor modules.
- **SC-008**: 100% of existing unit, UI, persistence, and integration test suites pass with zero regressions on previously saved workspaces, collections, and OpenCollection files, alongside new tests covering per-type state isolation, RabbitMQ dirty tracking/persistence, and shared editor components.

## Assumptions

- **Legacy standalone workspace modes out of scope**: Standalone `GraphQL` and `Realtime` top-level workspace modes (separate from collection/tab-based `GraphQL` and `WebSocket` request tabs) are out of scope for this specification and remain untouched unless explicitly prioritized in a separate follow-up.
- **External file format compatibility**: Existing OpenCollection YAML/JSON collection formats, Postman/Insomnia importers, and previously persisted user tab snapshots remain fully compatible; refactoring applies to internal in-memory state and UI component architecture.
- **Visual design continuity**: Consolidating shared components preserves Clapi's existing dark/light theme design language and desktop ergonomics while harmonizing inconsistencies (such as differing sub-tab bar heights, missing scrollbars, and missing resolved-URL previews).
- **No new protocol features**: This specification focuses on state modularization, component reuse, file organization, and fixing existing bugs/ergonomics gaps—not adding new network protocol capabilities.
- **Desktop target only**: Clapi targets desktop platforms exclusively; mobile/web layout adaptations are not applicable.

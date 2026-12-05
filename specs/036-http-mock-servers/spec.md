# Feature Specification: Local HTTP Mock Servers

**Feature Branch**: `036-http-mock-servers`

**Created**: 2026-12-05

**Status**: Draft

**Input**: User description: "Define and run local HTTP mock servers in Clapi (similar to Insomnia/Postman, focusing on HTTP for now with GraphQL and gRPC deferred to later phases), stored in a dedicated Git-syncable YAML format separate from OpenCollection, integrated with Clapi's variable and dynamic variable system, operated through a minimal YAML-editor UI and live traffic inspector, exposed via first-class MCP Server resources, tools, and prompts so LLM agents can author and maintain mock servers, and accompanied by comprehensive user and agent documentation."

## User Scenarios & Testing *(mandatory)*

### User Story 1 - Define, Run, and Hot-Reload a Local HTTP Mock Server via YAML (Priority: P1)

As a developer building or testing an application, I want to create a local HTTP mock server in Clapi, define its routes and responses directly in a clean YAML editor, start the server on a local port, and have my edits take effect immediately without restarting the server or relying on external cloud services or containers.

**Why this priority**: Running a local HTTP mock server from a clean, validated YAML definition is the core value proposition. Every other capability (MCP automation, dynamic templating, traffic inspection, and Git sync) builds directly on this foundation.

**Independent Test**: Can be fully tested by creating a mock server with starter YAML, editing routes (including static paths, parameterized paths, status codes, custom headers, MIME types, delays, and bodies), starting the server, sending HTTP requests to the bound loopback URL from Clapi or any HTTP client, verifying exact responses, editing the YAML while running, and confirming subsequent requests reflect the updated response without restart.

**Acceptance Scenarios**:

1. **Given** a user opens Clapi, **When** they create a new HTTP mock server from the sidebar, **Then** a new mock server is added with a valid starter YAML definition and opens in a mock server workspace tab showing the YAML editor, server controls, and live traffic area.
2. **Given** an HTTP mock server defines routes for multiple HTTP methods (`GET`, `POST`, `PUT`, `PATCH`, `DELETE`, `HEAD`, `OPTIONS`, `QUERY`), static paths, parameterized paths (e.g., `/users/:id` or `/users/{id}`), and wildcards (e.g., `/files/*`), **When** the server is started and a client sends matching requests, **Then** the server returns the configured HTTP status code, status text, response headers, content type, and response body.
3. **Given** a route configures an artificial latency delay (in milliseconds), **When** a client calls that route, **Then** the server waits at least the configured delay before sending the response.
4. **Given** a mock server is currently running, **When** the user modifies the YAML definition to change a response body, status code, or add a new route and saves valid YAML, **Then** the running server immediately serves the updated routes without needing to be stopped and restarted.
5. **Given** a mock server has CORS enabled (the default), **When** a browser or client sends a preflight `OPTIONS` request or cross-origin request, **Then** the mock server responds with permissive CORS headers automatically unless overridden by an explicit `OPTIONS` route.
6. **Given** a user edits the YAML definition and introduces a syntax or schema error, **When** validation runs, **Then** clear inline error diagnostics identify the line/field problem and, if the server is already running, it continues serving the last known valid configuration until the error is fixed.

---

### User Story 2 - Author, Control, and Debug Mock Servers via MCP for LLM Agents (Priority: P1)

As a developer collaborating with an LLM coding agent, I want the agent to discover Clapi's mock server schema, create or modify HTTP mock servers, start and stop them locally, and inspect incoming traffic (especially unmatched requests) through Clapi's MCP Server so the agent can set up and maintain mocks on my behalf.

**Why this priority**: A primary workflow for mock servers is agent-driven setup and maintenance during active development. Making the MCP surface first-class from day one unlocks high-leverage workflows even with a minimal human UI.

**Independent Test**: Can be fully tested by connecting an MCP client to Clapi's MCP Server, reading the schema and mock list resources, creating a mock server from YAML via MCP tool, starting it, sending a matched and an unmatched HTTP request, querying unmatched traffic via MCP, patching the missing route via MCP, and confirming the previously failing request now succeeds.

**Acceptance Scenarios**:

1. **Given** an LLM agent is connected to Clapi's MCP Server, **When** the agent reads the mock schema resource (`clapi://mocks/schema`), **Then** it receives a concise, authoritative specification of the HTTP mock server YAML structure, supported fields, dynamic template expressions, and minimal working examples.
2. **Given** an LLM agent invokes the upsert mock server tool with a YAML definition, **When** `validateOnly` is true, **Then** the tool validates syntax and schema without modifying state and returns structured errors if invalid; **When** `validateOnly` is false and the YAML is valid, **Then** the mock server is created or updated and immediately hot-reloaded if running.
3. **Given** an existing mock server with many routes, **When** an LLM agent invokes the granular route patch tool to add, update, or remove a single route, **Then** only that route is modified without needing to rewrite the entire YAML file, and any running server reflects the change immediately.
4. **Given** a mock server exists, **When** an LLM agent invokes the mock server control tool with `start`, `stop`, or `restart` (with an optional port), **Then** the mock server transitions cleanly, binds strictly to loopback (`127.0.0.1`), and returns the active endpoint URL or a clear error message if startup fails.
5. **Given** a running mock server has received both matched and unmatched requests, **When** an LLM agent queries the traffic tool with `unmatchedOnly: true`, **Then** it receives only the unmatched incoming requests (with sensitive headers such as `Authorization`, `Cookie`, and `X-Api-Key` redacted) so it can identify and add missing routes.
6. **Given** an LLM agent invokes the delete mock server tool without explicit confirmation, **When** `confirm` is false or omitted, **Then** the tool refuses to delete the mock server; **When** `confirm` is true, **Then** the server is stopped (if running) and deleted.

---

### User Story 3 - Dynamic and Request-Aware Mock Responses (Priority: P2)

As a developer or LLM agent, I want mock responses to go beyond static payloads by interpolating incoming request data, mock-server variables, non-secret environment variables, built-in Faker/dynamic variables, and Clapi's existing user-defined scriptable dynamic variables without ever risking secret leakage.

**Why this priority**: Real frontend and integration testing frequently needs echoed IDs, realistic randomized fields (UUIDs, emails, names, timestamps), and reuse of existing Clapi variables, matching and surpassing Insomnia's dynamic mock experience.

**Independent Test**: Can be fully tested by configuring routes whose response bodies and headers contain `{{req.params.*}}`, `{{req.query.*}}`, `{{req.headers.*}}`, `{{req.body.*}}`, built-in dynamic/Faker tokens, mock variables, non-secret environment variables, a secret variable, and a user-defined scriptable dynamic variable; sending requests; and verifying every allowed token resolves accurately while secret variables are never leaked.

**Acceptance Scenarios**:

1. **Given** a route `POST /users/:userId` has a response referencing `{{req.params.userId}}`, `{{req.query.role | default: 'member'}}`, `{{req.headers.x-trace-id}}`, and `{{req.body.profile.name}}`, **When** a client sends a matching request with path, query, header, and JSON body values, **Then** the response body and headers dynamically reflect the incoming values (or the declared default when absent).
2. **Given** a route references built-in Clapi dynamic variables (`{{$guid}}`, `{{$timestamp}}`, `{{$isoTimestamp}}`, `{{$randomInt}}`, `{{$randomInt(1, 100)}}`) and Faker variables (such as `{{$randomEmail}}`, `{{$randomFullName}}`, `{{$randomBoolean}}`, `{{$randomPrice}}`, `{{$randomRecentDate}}`), **When** two requests hit the route, **Then** each response receives freshly generated values appropriate to each token.
3. **Given** a mock server defines mock-level variables and optionally binds to a Clapi environment containing both regular and user-defined scriptable dynamic variables, **When** a request hits a route referencing those variables, **Then** values resolve according to clear precedence (incoming request context > mock variables > bound environment non-secret variables > user-defined dynamic variables > built-in dynamic/Faker variables).
4. **Given** a bound Clapi environment contains `secret: true` variables or external secret manager references, **When** a mock response template references those secret names, **Then** the mock server NEVER resolves or emits the secret values and records a diagnostic warning.

---

### User Story 4 - Live Incoming Traffic Inspection and Minimal Workspace UI (Priority: P2)

As a developer running a local mock server, I want a clean, lightweight UI in Clapi's sidebar and workspace tab so I can start/stop mock servers at a glance, copy their URLs, edit their YAML with readable formatting, and watch incoming requests in real time to troubleshoot client behavior.

**Why this priority**: Even when an LLM agent authors the mock YAML, humans still need quick visibility into running servers, bound ports, validation status, and live incoming traffic to verify what their application is actually sending.

**Independent Test**: Can be fully tested by creating and starting a mock server in the desktop UI, verifying sidebar status badges and port display, sending requests from another tab or external tool, observing entries appear immediately in the live traffic panel, clicking an entry to inspect headers/body, and clearing the log.

**Acceptance Scenarios**:

1. **Given** one or more mock servers exist in the workspace, **When** the user views the sidebar, **Then** a collapsible **Mock Servers** section displays each mock server with its name, running/stopped indicator, bound port (when running), and a quick Start/Stop control.
2. **Given** a mock server tab is open, **When** the user views the tab toolbar, **Then** they can see the server's endpoint URL, copy it with one click, toggle Start/Stop, view live YAML validation status, and see its storage/Git sync badge.
3. **Given** a mock server is running and receives incoming HTTP requests, **When** the user views the traffic log pane, **Then** each request appears immediately (newest first) showing timestamp, HTTP method, path, matched route (or "Unmatched"), response status code, and duration, and clicking an entry reveals the full request and response headers and body.
4. **Given** the traffic log contains entries, **When** the user clicks Clear, **Then** all captured entries for that mock server are cleared without affecting the running server.

---

### User Story 5 - Standalone Storage and Git Synchronization (Priority: P3)

As a developer working on a team, I want mock server definitions to be stored in their own dedicated format separate from OpenCollection collections and synchronized via Git so my team can version-control and share mock servers without breaking OpenCollection compatibility or polluting Git history with runtime state.

**Why this priority**: Team-shared, Git-versioned mocks are a core requirement, and keeping them cleanly decoupled from OpenCollection prevents schema lock-in and noisy diffs.

**Independent Test**: Can be fully tested by creating a local mock server, restarting Clapi to verify persistence, configuring Git storage (either in a standalone repo or alongside an existing Git-synced collection), committing/pushing the mock YAML, modifying the file externally and pulling, and confirming the workspace and running server reload cleanly while OpenCollection files remain untouched and spec-compliant.

**Acceptance Scenarios**:

1. **Given** a user creates or edits a mock server stored locally, **When** Clapi restarts, **Then** the mock server definition (name, configuration, YAML routes) is restored intact and existing OpenCollection collection files remain unmodified and strictly compliant with OpenCollection v1.0.0.
2. **Given** a user configures a mock server with Git storage pointing to a repository (standalone or shared with collections), **When** the mock server is saved, **Then** its portable YAML definition is written to its dedicated folder inside the repository and appears in Clapi's Git Sync dialog grouped cleanly alongside any synced collections.
3. **Given** a Git-synced mock server is started, receives traffic, and is stopped, **When** checking Git status, **Then** no uncommitted changes are created by ephemeral runtime state (running status, traffic logs, or machine-local port overrides).
4. **Given** a teammate updates a Git-synced mock server's YAML remotely, **When** the user performs a Git Pull in Clapi, **Then** the mock server definition reloads in the editor and hot-reloads the running mock server if it is active and valid.

---

### User Story 6 - Comprehensive Product and Agent Documentation (Priority: P3)

As a Clapi user or developer configuring an AI coding agent, I want clear, structured documentation for HTTP Mock Servers covering quickstart setup, the complete YAML reference, dynamic templating, Git sync, and MCP agent integration so I can adopt mock servers quickly without guessing syntax or behavior.

**Why this priority**: Because v1 intentionally uses a YAML-first editor and MCP-driven workflows rather than a heavy form UI, high-quality documentation is essential for discoverability, schema comprehension, and onboarding.

**Independent Test**: Can be fully tested by reviewing the documentation pages, verifying every YAML example validates against the mock server schema, verifying every documented MCP resource/tool/prompt matches the actual MCP server definitions, confirming navigation links and in-app help links resolve without broken links, and confirming the documentation site builds cleanly.

**Acceptance Scenarios**:

1. **Given** a user visits Clapi's documentation site, **When** they browse the navigation, **Then** a dedicated **Mock Servers** guide is prominently discoverable and covers: overview & quickstart, YAML schema reference (server config, routes, path params, wildcards, headers, status, delays, CORS), dynamic & Faker variables (including secret isolation), live traffic inspection, and Git synchronization.
2. **Given** a user wants an LLM agent to manage mock servers via MCP, **When** they open the Mock Servers MCP documentation (and Clapi's existing MCP Server docs), **Then** all mock server MCP resources, tools, prompts, security guardrails, and an end-to-end agent workflow example (including fixing unmatched requests) are accurately documented.
3. **Given** a user is in Clapi's Mock Server editor or sidebar, **When** they click the documentation help button, **Then** it opens the Mock Servers documentation page directly.

---

### Edge Cases

- **Port already in use**: When starting a mock server on a port occupied by another process or another running mock server, startup fails gracefully with a clear actionable error (identifying the conflicting port) and keeps the server stopped rather than crashing; configuring port `0` (or auto-assign) binds an available ephemeral port and displays the actual port.
- **Invalid YAML edited while running**: If a user saves syntactically invalid YAML or schema-invalid content while a mock server is running, validation errors are displayed with exact locations, and the running server continues serving the previous valid configuration.
- **Overlapping / ambiguous routes**: When multiple routes could match an incoming request (e.g., `/users/me`, `/users/:id`, and `/users/*`), the router resolves matches deterministically by specificity (exact static segments > parameterized segments > wildcard segments > declaration order).
- **Duplicate route targets**: If two enabled routes define the same HTTP method and identical path pattern without distinguishing match criteria, validation warns the user (or uses deterministic first-match order) clearly.
- **Unmatched requests**: Requests whose path/method do not match any enabled route receive a clear `404 Not Found` JSON diagnostic response and are recorded in the traffic log marked as unmatched so both humans and MCP agents can inspect them.
- **Malformed incoming request body**: If a route template references `{{req.body.user.name}}` but the incoming client sends empty or non-JSON content, the template resolves gracefully to an empty string or configured default value without returning a 500 error.
- **Traffic log memory bounds**: Under high request volume or large request/response bodies, the in-memory traffic log enforces a bounded maximum entry count (FIFO eviction) and body preview size cap so memory usage and UI responsiveness remain stable.
- **Application shutdown**: Closing Clapi cleanly stops all running mock servers and releases all bound ports so no background server processes or ports remain orphaned.
- **Deleting a running mock server**: Deleting an active mock server stops it cleanly first and closes its open tab(s).
- **Secret leakage attempts**: Any attempt to interpolate `secret: true` environment variables or external secret references inside mock responses or expose raw sensitive headers through MCP traffic logs is blocked/redacted automatically.
- **Conflicting edits between UI and MCP**: When an MCP agent updates a mock server that is currently open in the UI editor, the UI reflects the updated YAML cleanly without corrupting state (and alerts or reconciles if the user has unsaved local edits).

## Requirements *(mandatory)*

### Functional Requirements

#### Core HTTP Mock Server Engine & Routing

- **FR-001**: System MUST allow users to create, rename, edit, duplicate, and delete standalone HTTP Mock Server definitions independent of OpenCollection request collections.
- **FR-002**: System MUST run each started HTTP Mock Server locally on the user's machine with zero external cloud accounts, containers, or third-party server dependencies.
- **FR-003**: System MUST bind mock servers to loopback (`127.0.0.1`) by default; binding to non-loopback interfaces MUST require explicit user configuration in the UI and MUST NOT be permitted via MCP tools.
- **FR-004**: System MUST support multiple HTTP mock servers running concurrently on distinct ports, including automatic ephemeral port assignment when port `0` is configured, and MUST cleanly stop all running mock servers on application exit.
- **FR-005**: System MUST support all standard HTTP methods (`GET`, `POST`, `PUT`, `PATCH`, `DELETE`, `HEAD`, `OPTIONS`, `QUERY`) on mock routes.
- **FR-006**: System MUST support exact static paths, named path parameters (both `:param` and `{param}` syntax), and trailing wildcards (`*`), resolving overlapping routes deterministically by specificity (static > parameterized > wildcard > declaration order).
- **FR-007**: Each mock route MUST support configuring: enabled/disabled state, HTTP method, path pattern, optional base path prefix (inherited from server config), HTTP status code, optional custom status text, response content type / MIME type, custom response headers, response body text, and optional artificial delay in milliseconds (`delayMs`).
- **FR-008**: System MUST support server-level CORS configuration (enabled by default), automatically responding to `OPTIONS` preflight requests and adding appropriate CORS response headers unless overridden by an explicit user-defined route.
- **FR-009**: System MUST support live hot-reloading of a running mock server's route table and configuration whenever a valid YAML change is saved (from the UI, MCP, or Git pull) without requiring a server restart.
- **FR-010**: System MUST validate mock server YAML definitions against a versioned schema (`clapiMock: "1.0.0"`), reporting clear line/path error messages on invalid syntax or fields and preserving the last known valid running configuration when a live server encounters an invalid edit.

#### Dynamic Responses, Variables & Security

- **FR-011**: System MUST support dynamic template interpolation (`{{...}}`) in mock response bodies, response headers, and status text using Clapi's variable syntax.
- **FR-012**: System MUST expose incoming HTTP request data to response templates via the `req` namespace: `req.method`, `req.path`, `req.params.<name>`, `req.query.<name>`, `req.headers.<name>` (case-insensitive header lookup), and `req.body` (raw text and dotted field access for JSON payloads), with optional default fallback syntax (e.g., `{{req.query.limit | default: '10'}}`).
- **FR-013**: System MUST resolve mock response variables in deterministic precedence order: (1) incoming request context (`req.*`), (2) mock-server-scoped variables, (3) non-secret variables from an optionally bound Clapi environment, (4) user-defined scriptable dynamic variables (with incoming request context available), and (5) built-in dynamic and Faker variables.
- **FR-014**: System MUST expand Clapi's built-in dynamic variable set with common Faker-style generators (including UUID/GUID, timestamps, random integers/ranges, random booleans, random full names, random emails, random prices, and random recent ISO dates) usable in both mock responses and regular Clapi requests.
- **FR-015**: System MUST enforce strict secret isolation inside mock servers: variables marked `secret: true` and external secret manager references MUST NEVER be resolved or returned in mock responses, and any referenced secret token MUST leave a safe diagnostic warning instead of emitting secret material.
- **FR-016**: System MUST enforce bounded execution timeouts when evaluating user-defined scriptable dynamic variables inside mock responses so slow or failing scripts cannot hang incoming HTTP requests or freeze the desktop interface.

#### Live Traffic Inspection

- **FR-017**: System MUST capture a real-time, bounded log (automatically evicting oldest entries once full) of incoming HTTP requests per mock server recording: timestamp, client address, HTTP method, full path + query string, request headers, truncated request body preview, matched route identifier (or unmatched status), response status code, response headers, truncated response body preview, and elapsed latency in milliseconds.
- **FR-018**: System MUST allow users to filter/inspect captured traffic entries in real time and clear the traffic log without restarting the mock server.

#### Minimal YAML-First UI

- **FR-019**: System MUST display a collapsible **Mock Servers** section in the sidebar listing all mock servers with running/stopped indicators, bound port badges, quick Start/Stop actions, and a "New Mock Server" creation flow offering a ready-to-run HTTP starter YAML template.
- **FR-020**: System MUST provide a minimal Mock Server editor tab featuring: a top toolbar (name, Start/Stop toggle, Copy URL button, validation status indicator, Git/storage indicator, and documentation help link), a YAML code editor with YAML syntax highlighting and inline schema validation diagnostics, and an integrated Live Traffic Log panel.
- **FR-021**: System MUST provide a dedicated YAML syntax-highlighting mode in the built-in code editor so mock server definitions are cleanly highlighted, readable, and template-aware.

#### MCP Server Integration (LLM Agent Workflow)

- **FR-022**: System MUST expose Mock Server MCP resources under the `clapi://` scheme:
  - `clapi://mocks` (static): summary list of all mock servers and runtime status.
  - `clapi://mocks/schema` (static): concise `clapiMock` YAML schema, supported dynamic template expressions, and minimal working HTTP examples.
  - `clapi://mocks/{mockId}` (template): full YAML definition and runtime/validation status for a specific mock server by ID or name.
  - `clapi://mocks/{mockId}/traffic` (template): recent sanitized incoming traffic entries for a specific mock server.
- **FR-023**: System MUST expose Mock Server MCP tools following Clapi's naming and safety conventions:
  - `clapi_list_mock_servers`: list mock servers with optional running/query filters.
  - `clapi_get_mock_server`: retrieve a mock server's YAML definition and runtime status.
  - `clapi_upsert_mock_server`: create or replace a mock server from a raw YAML string, supporting `validateOnly: true` dry-run mode and returning structured validation errors or hot-reload confirmation.
  - `clapi_patch_mock_route`: add, update, or remove a single HTTP route without rewriting the entire mock server YAML.
  - `clapi_control_mock_server`: start, stop, or restart a mock server (strictly loopback-only, with optional port override) and return the bound endpoint URL or startup error.
  - `clapi_delete_mock_server`: delete a mock server with mandatory `confirm: true` guard (stopping it first if running).
  - `clapi_get_mock_traffic`: retrieve recent sanitized traffic logs with filtering (`limit`, `method`, `statusCode`, and `unmatchedOnly: true`).
  - `clapi_clear_mock_traffic`: clear the captured traffic log for a mock server.
- **FR-024**: System MUST expose Mock Server MCP prompts to guide common agent workflows, including generating an HTTP mock server from an existing Clapi collection (`create_mock_from_collection`) and adding missing routes from captured unmatched traffic (`mock_unmatched_traffic`).
- **FR-025**: System MUST sanitize all incoming request headers and bodies returned via MCP mock resources and tools (redacting sensitive headers such as `Authorization`, `Cookie`, `Set-Cookie`, `X-Api-Key`, `X-Auth-Token`, and `Proxy-Authorization`) to maintain Clapi's zero-exfiltration security invariant.

#### Dedicated Storage & Git Synchronization

- **FR-026**: System MUST persist mock server definitions in a dedicated, versioned YAML/JSON format separate from OpenCollection documents, preserving 100% OpenCollection v1.0.0 schema compliance for all collections.
- **FR-027**: System MUST support Git synchronization for mock server definitions reusing Clapi's system-credentials Git sync workflow, allowing a mock server to live either in its own Git repository or alongside collections in a shared Git repository (with each mock server serialized to a deterministic YAML file inside its repository directory).
- **FR-028**: System MUST strictly separate portable mock server definitions (persisted to Git) from ephemeral/machine-local runtime state (running status, traffic history, local port overrides, active environment selection) so running or testing a mock server never creates dirty Git diffs.
- **FR-029**: System MUST reload updated Git-synced mock server definitions automatically on Git Pull and hot-reload any affected running mock servers.

#### Documentation

- **FR-030**: System MUST include comprehensive documentation in Clapi's documentation site covering: HTTP Mock Servers overview and quickstart, complete YAML schema reference with validated examples, dynamic templating and Faker variables (including secret isolation), live traffic inspection, Git synchronization, and an MCP Server mock-automation guide (resources, tools, prompts, security rules, and end-to-end agent workflows).
- **FR-031**: System MUST wire in-app documentation help links in the Mock Server UI to the new Mock Servers documentation pages and update Clapi's feature overview and MCP Server documentation to reference the new mock capabilities.

### Key Entities *(include if feature involves data)*

- **Mock Server Definition**: A standalone, versioned (`clapiMock: "1.0.0"`) portable configuration representing a local HTTP mock server. Key attributes: unique identifier, display name, optional description, protocol (`http` for v1, extensible to `graphql`/`grpc` later), default port hint, optional base path prefix, CORS configuration, non-secret mock-scoped variables, optional bound environment name, storage/Git configuration, and an ordered list of HTTP mock routes.
- **HTTP Mock Route**: A single endpoint rule within a mock server. Key attributes: optional route identifier/name, enabled flag, HTTP method, path pattern (static, `:param`/`{param}`, or `*`), optional artificial delay (`delayMs`), and response definition (HTTP status code, optional status text, content type/MIME type, response headers, and response body template).
- **Mock Server Runtime State** *(ephemeral, never synced to Git)*: Live operational state of a mock server: running/stopped status, actual bound host and port, endpoint URL, last startup/validation error, and active compiled route table.
- **Mock Traffic Entry** *(ephemeral, bounded in memory)*: A captured record of a single incoming HTTP exchange against a running mock server: unique entry ID, timestamp, client address, HTTP method, request path and query string, request headers, truncated request body, matched route ID (or null if unmatched), response status code, response headers, truncated response body, and duration in milliseconds.

## Success Criteria *(mandatory)*

### Measurable Outcomes

- **SC-001**: A user can create a new HTTP mock server from the starter template, start it locally, and receive a valid HTTP response from it in under 30 seconds without installing external software or configuring cloud accounts.
- **SC-002**: Saving a valid YAML edit updates a running mock server's live responses in under 500 milliseconds without restarting the server or dropping the bound port.
- **SC-003**: An LLM agent connected to Clapi's MCP Server can read `clapi://mocks/schema`, create and start a valid multi-route HTTP mock server, inspect unmatched incoming requests, and patch a missing route with zero manual UI intervention.
- **SC-004**: 100% of dynamic template variables (`req.*`, mock variables, non-secret environment variables, built-in Faker tokens, and user-defined dynamic variables) resolve accurately per request, while 0% of `secret: true` variables or external vault secrets are ever leaked in mock responses or MCP traffic logs.
- **SC-005**: Running, stopping, and sending 500 requests to a Git-synced mock server produces 0 unintended Git working-tree changes, and 100% of existing OpenCollection collections continue to pass OpenCollection v1.0.0 schema validation unmodified.
- **SC-006**: The local mock server sustains at least 100 concurrent incoming HTTP requests with bounded memory usage (traffic log capped cleanly) and zero UI freezes.
- **SC-007**: All documented YAML examples validate cleanly against the mock server schema, all documented MCP resources/tools/prompts match live server behavior, and the documentation site builds with zero broken links.

## Assumptions

- **Protocol Scope for v1**: Only HTTP mock servers are in scope for this specification. GraphQL and gRPC mock servers (along with WebSocket/SSE mocks) will be addressed in subsequent specifications; however, the YAML schema includes a `protocol` field (defaulting to `http`) and top-level structure designed to extend cleanly to GraphQL and gRPC without breaking v1 files.
- **Minimal UI Scope for v1**: Editing mock routes and responses in v1 is intentionally handled via the YAML text editor and MCP tools. Rich visual form builders, Response-to-Mock extraction buttons in the HTTP response viewer, "Generate Collection from Mock Server", Insomnia `mock.insomnia.rest/5.0` import/export, OpenAPI-to-mock generation, conditional multi-variant response matchers, proxy/passthrough fallback, and per-route custom JS handler scripts are explicitly out of scope for v1 and deferred to later iterations.
- **Loopback Security Default**: Binding to `127.0.0.1` is the default for all locally started mock servers and is strictly enforced for MCP-initiated starts.
- **Traffic Log Retention**: Incoming mock traffic is stored only in memory per session (bounded to a sensible default such as 200 entries and 64 KB per body preview) and is not persisted to disk or Git.
- **Existing Infrastructure Reuse**: Git synchronization reuses Clapi's existing system Git credentials and Git Sync dialog model; dynamic variables reuse Clapi's existing variable resolution and sandboxed script evaluation model; MCP integration extends Clapi's existing local MCP server.

# Feature Specification: Local GraphQL and gRPC Mock Servers

**Feature Branch**: `037-graphql-grpc-mock-servers`

**Created**: 2026-12-05

**Status**: Draft

**Input**: User description: "mock server for graphQL and gRPC"

## User Scenarios & Testing *(mandatory)*

### User Story 1 - Define, Run, and Live-Reload a Local GraphQL Mock Server (Priority: P1)

As an API or frontend developer, I want to define a local GraphQL mock server in portable YAML, start it on my machine, match incoming queries and mutations by operation name, operation type, and input variables, and edit responses with zero-restart live hot-reload so I can develop and test GraphQL clients offline without a live backend.

**Why this priority**: GraphQL mocking is the immediate natural extension of Clapi's local mock server capability, enabling frontend teams and GraphQL consumers to stub queries, mutations, GraphQL errors, and schema introspection locally with zero external infrastructure.

**Independent Test**: Create a GraphQL mock server YAML definition with a query operation, a mutation operation, variable-conditional responses, and an error response; start the server on loopback; execute GraphQL requests over HTTP `POST` and `GET` (including requests with and without explicit `operationName`); verify deterministic operation matching, GraphQL response envelopes (`data` and `errors`), CORS preflight handling, artificial latency simulation, and zero-restart live hot-reload when editing the YAML.

**Acceptance Scenarios**:

1. **Given** a valid GraphQL mock server definition configured with a `/graphql` endpoint and operations for `GetUser` (query) and `UpdateUser` (mutation), **When** the user starts the server and sends a `POST /graphql` request with `operationName: "GetUser"`, **Then** the server responds with `200 OK` and a valid GraphQL JSON envelope containing the configured `data` payload.
2. **Given** a running GraphQL mock server with an operation defined for `GetUser`, **When** a client sends a GraphQL request omitting the top-level `operationName` field (e.g., `query GetUser { user(id: "42") { name } }` or an anonymous query selecting a root field `user`), **Then** the server extracts the operation name or root selection field from the query document and matches the configured operation deterministically.
3. **Given** a GraphQL mock server with two response rules for `GetUser`—one matching variable `id == "404"` returning a GraphQL `errors` array and a default rule returning user data—**When** clients send `variables: { "id": "404" }` versus `variables: { "id": "7" }`, **Then** the first receives the configured GraphQL `errors` response and the second receives the default `data` response.
4. **Given** a running GraphQL mock server configured with an optional GraphQL schema definition (SDL), **When** a GraphQL client sends a standard introspection query (`__schema` / `__type`), **Then** the mock server answers the introspection query automatically without requiring a manually authored mock operation.
5. **Given** a running GraphQL mock server, **When** the user modifies an operation's response body or adds a new mutation and saves valid YAML, **Then** the running server updates immediately on the same port without restarting, and if an invalid edit is introduced, the running server keeps serving the last valid configuration while surfacing clear line-level diagnostics.
6. **Given** a running GraphQL mock server receiving an operation that matches no enabled mock rule, **When** the request arrives, **Then** the server returns a GraphQL error envelope clearly identifying the unmatched operation name and type and marks the request as unmatched in the live traffic log.

---

### User Story 2 - Define, Run, and Live-Reload a Local gRPC Mock Server (Priority: P1)

As a backend or microservices developer, I want to define a local gRPC mock server backed by `.proto` service definitions (referenced from disk/Git or embedded inline in YAML), start it on a local port, return human-readable JSON payloads serialized transparently to binary wire messages along with custom response metadata and gRPC status codes, and hot-reload mock behaviors live without restarting the server.

**Why this priority**: gRPC services are heavily used across internal microservices, yet standard mock tools lack embedded gRPC mock servers. Enabling zero-dependency local gRPC mocking unlocks full offline development and contract testing for gRPC clients (including Clapi's own gRPC client and external CLI/SDK clients).

**Independent Test**: Create a gRPC mock server YAML referencing a `.proto` file (or containing an inline proto definition) with unary RPC mocks for success (`OK`), error (`NOT_FOUND` / `PERMISSION_DENIED`), custom headers/trailers, and latency delay; start the server on loopback; invoke it from a standard gRPC client; verify binary protobuf round-tripping, response headers/trailers, status codes, optional gRPC server reflection discovery, and live hot-reload of responses and status codes without server restart.

**Acceptance Scenarios**:

1. **Given** a valid gRPC mock server definition referencing a `.proto` service (`users.UserService`) with a unary RPC mock for `GetUser`, **When** the user starts the server and invokes `users.UserService/GetUser` from a gRPC client, **Then** the server accepts the binary request, returns status `OK`, and delivers the configured JSON response encoded into a valid binary protobuf message conforming to the `.proto` response type.
2. **Given** a gRPC mock server with a route configured to return a non-OK gRPC status (such as `NOT_FOUND` or `UNAUTHENTICATED`), a custom status message, and custom trailing metadata, **When** a client invokes that RPC, **Then** the client receives the exact configured gRPC status code, status description, and trailing metadata.
3. **Given** a gRPC mock server with conditional rules matching incoming request message fields (e.g., `id == "missing"`) or incoming call metadata (e.g., `x-tenant == "acme"`), **When** clients send matching versus non-matching calls, **Then** the server selects the most specific matching rule deterministically and falls back to the default RPC response otherwise.
4. **Given** a running gRPC mock server with server reflection enabled, **When** a gRPC client queries standard server reflection without local `.proto` files, **Then** the mock server advertises its loaded services and message descriptors so clients can discover and invoke mocked methods automatically.
5. **Given** a running gRPC mock server, **When** the user edits a response payload, metadata, delay, or status code in YAML and applies valid changes, **Then** subsequent RPC calls immediately reflect the updated behavior on the same port without restarting; if a `.proto` schema fails to compile or a JSON response does not conform to the `.proto` message schema, the system reports clear diagnostic errors before applying the invalid change.
6. **Given** a running gRPC mock server receiving a call to an unmocked RPC method, **When** the call arrives, **Then** the server responds with gRPC status `UNIMPLEMENTED`, includes a descriptive message naming the service and method, and records the call as unmatched in the live traffic log.

---

### User Story 3 - Dynamic Templating, Faker Variables, and Secret Isolation for GraphQL & gRPC (Priority: P2)

As a developer or QA engineer, I want GraphQL and gRPC mock responses and metadata to support dynamic template interpolation—echoing incoming GraphQL variables, gRPC request fields, headers/metadata, built-in Faker generators, mock/environment non-secret variables, and user dynamic variables—while guaranteeing workspace secrets can never leak into mock outputs.

**Why this priority**: Static fixtures break quickly when clients assert echoed IDs, request-scoped correlation tokens, timestamps, or unique generated values. Reusing Clapi's unified templating and secret-isolation guarantees ensures consistency across HTTP, GraphQL, and gRPC mocks.

**Independent Test**: Configure a GraphQL mock echoing incoming GraphQL variables (`req.variables.*`), headers, and Faker tokens, and a gRPC mock echoing incoming protobuf request fields (`req.body.*`), call metadata (`req.metadata.*`), fallback defaults, and non-secret environment variables; bind an environment containing both non-secret and secret variables; invoke both servers and verify dynamic interpolation succeeds while secret variables and external vault secrets are never resolved or exposed.

**Acceptance Scenarios**:

1. **Given** a GraphQL mock operation referencing `{{req.variables.id}}`, `{{req.operationName}}`, `{{req.headers.x-trace-id | default: 'none'}}`, and `{{$randomFullName}}`, **When** a client sends a query with `variables: { "id": "u-9" }`, **Then** the returned GraphQL `data` payload interpolates `"u-9"`, the operation name, the header or fallback, and a freshly generated random name.
2. **Given** a gRPC mock RPC referencing `{{req.body.user_id}}`, `{{req.metadata.x-request-id | default: 'auto'}}`, `{{$guid}}`, and a mock-scoped variable, **When** a client calls the RPC with `{ "user_id": "42" }`, **Then** the response message and response metadata contain the interpolated values encoded cleanly into the protobuf response type (preserving numeric and boolean protobuf field types when unquoted template expressions resolve to numbers or booleans).
3. **Given** a GraphQL or gRPC mock server bound to an environment containing both a regular variable (`region=eu-west`) and a secret variable (`apiKey`, `secret: true`) plus an external vault secret, **When** a mock response references all three, **Then** `region` resolves to `eu-west` while the secret variable and external vault secret are strictly blocked from resolution and never appear in responses or metadata.

---

### User Story 4 - First-Class MCP Server Automation for GraphQL & gRPC Mocks (Priority: P1)

As an AI coding assistant operating through Clapi's MCP Server, I want to discover the GraphQL and gRPC mock schema, create or patch individual GraphQL operations or gRPC RPC methods, start and stop local loopback-bound mock servers, inspect sanitized live and unmatched GraphQL/gRPC traffic, and synthesize mocks from existing Clapi collections so I can autonomously stand up and iterate on backend stubs during development and debugging.

**Why this priority**: AI agents are primary authors and maintainers of YAML mock servers. Making GraphQL and gRPC mocking first-class across MCP resources, tools, and prompts lets agents create realistic stubs directly from `.proto` files, GraphQL collections, or live unmatched traffic logs.

**Independent Test**: Connect an MCP client to Clapi's MCP Server (both headless CLI and embedded desktop modes); read the mock schema resource and confirm HTTP, GraphQL, and gRPC examples are present; create a GraphQL mock and a gRPC mock (using inline proto schema) via MCP; start both and verify loopback-only enforcement; send unmatched GraphQL and gRPC calls; inspect unmatched traffic via MCP verifying sensitive headers/metadata are redacted; patch the missing operation/RPC live; and verify subsequent calls succeed immediately.

**Acceptance Scenarios**:

1. **Given** an MCP client reads the mock schema resource (`clapi://mocks/schema`), **When** inspecting the returned schema and examples, **Then** it receives the complete schema covering `http`, `graphql`, and `grpc` protocols, template expression syntax for all three protocols, and valid copyable starter YAML examples for each protocol.
2. **Given** an MCP client invokes mock creation and control tools with a valid GraphQL or gRPC YAML definition (including an inline `.proto` definition for gRPC), **When** starting the server via MCP, **Then** the server binds strictly to loopback (`127.0.0.1`) regardless of any non-loopback host in YAML and returns the live bound endpoint address and protocol metadata.
3. **Given** a running GraphQL or gRPC mock server with recorded traffic containing an `Authorization` header/metadata and an unmatched operation or RPC, **When** an MCP client queries mock traffic with `unmatchedOnly: true`, **Then** the agent receives the unmatched GraphQL operation/variables or gRPC service/method/request payload with all sensitive credentials and known workspace secrets redacted.
4. **Given** an MCP client invokes the granular route/operation patch tool on a running GraphQL or gRPC mock server, **When** upserting or deleting a single GraphQL operation or gRPC RPC method, **Then** the YAML definition updates cleanly and the running server hot-reloads immediately without rewriting unrelated routes.
5. **Given** an MCP client invokes `create_mock_from_collection` on a collection containing GraphQL or gRPC requests (or `mock_unmatched_traffic` on a GraphQL/gRPC mock server), **When** the prompt is retrieved, **Then** it includes protocol-appropriate guidance and context for generating valid GraphQL or gRPC mock definitions.

---

### User Story 5 - Protocol-Aware Minimal YAML-First Desktop UI, Live Traffic & Git Sync (Priority: P2)

As a Clapi Desktop user, I want to create HTTP, GraphQL, or gRPC mock servers from the Sidebar, recognize each server's protocol at a glance (`HTTP`, `GQL`, `gRPC`), edit YAML with protocol-aware live schema validation, inspect GraphQL operations and gRPC RPC calls in the Live Traffic panel, and synchronize GraphQL and gRPC mocks (including companion `.proto` / `.graphql` schema files) via Git alongside Collections.

**Why this priority**: Extending the existing minimal YAML-first UI and Git Sync flow keeps the desktop workspace clean and consistent while avoiding bespoke form builders until needed.

**Independent Test**: Create a GraphQL mock server and a gRPC mock server from the Sidebar creation menu; verify `GQL` and `gRPC` protocol badges in the Sidebar and tab bar; start each server and verify protocol-appropriate endpoint URL display (`http://127.0.0.1:<port>/graphql` and `127.0.0.1:<port>`); send requests and verify GraphQL operation names/types and gRPC service/method/status labels appear in Live Traffic; attach a gRPC mock to a Git repository, verify `mock.clapi.yaml` commits cleanly with zero runtime noise, pull an external edit while running, and verify live hot-reload.

**Acceptance Scenarios**:

1. **Given** the user clicks **`+ New Mock Server`** in the Sidebar, **When** choosing a protocol from the quick picker (**HTTP**, **GraphQL**, or **gRPC**), **Then** Clapi creates a valid starter YAML definition for that protocol, opens it in the YAML editor tab with the corresponding protocol badge (`HTTP`, `GQL`, or `gRPC`), and validates it live.
2. **Given** a running GraphQL or gRPC mock server receiving live calls, **When** the user views the **Live Traffic** panel, **Then** GraphQL rows display operation type (`QUERY`/`MUTATION`), operation name, HTTP status, matched/unmatched badge, and variables/response inspection, while gRPC rows display `gRPC`, `Service/Method`, gRPC status code (`OK`, `UNIMPLEMENTED`, `NOT_FOUND`, etc.), metadata, and JSON-decoded request/response message inspection.
3. **Given** a GraphQL or gRPC mock server synced to a Git repository (standalone or shared with Collections), **When** the user runs the server, sends traffic, and stops it, **Then** the Git repository reports zero dirty files; when a teammate pushes updates to `mock.clapi.yaml` and the user pulls while the server is running, the editor and running server hot-reload automatically.
4. **Given** a gRPC mock server configured with relative `.proto` file paths inside a Git-synced repository, **When** another team member clones/pulls that repository on a different machine, **Then** the `.proto` paths resolve relative to the synced mock directory so the gRPC mock server starts cleanly without machine-specific absolute paths.

---

### User Story 6 - Comprehensive Documentation for GraphQL and gRPC Mock Servers (Priority: P3)

As a Clapi user or AI agent operator, I want complete, schema-verified documentation covering GraphQL and gRPC mock server setup, YAML syntax, `.proto` schema loading, dynamic templating, Git sync, and MCP automation so I can adopt multi-protocol mocking without guesswork.

**Why this priority**: GraphQL and gRPC mocking introduce protocol-specific concepts (operation matching, introspection SDL, `.proto` resolution, gRPC status codes, server reflection). Clear, automatically validated documentation prevents configuration mistakes and ensures in-app help links stay accurate.

**Independent Test**: Verify dedicated documentation pages for GraphQL and gRPC mock servers exist in the documentation site, every YAML example in the new documentation validates with zero schema errors, all documented MCP capabilities match the running MCP server, in-app help buttons resolve cleanly, and the documentation site builds with zero broken links.

**Acceptance Scenarios**:

1. **Given** the Clapi documentation site, **When** a user navigates to the **Mock Servers** section, **Then** dedicated guides for **GraphQL Mock Servers** and **gRPC Mock Servers** are available alongside updated YAML Reference, Dynamic Responses, Git Sync, and MCP Automation pages.
2. **Given** all `clapiMock` YAML code blocks across the GraphQL and gRPC documentation pages, **When** automated documentation validation runs, **Then** every example passes strict schema validation with zero errors.
3. **Given** the documentation site is built for production, **When** the build completes, **Then** there are zero broken internal links or template rendering errors.

---

### Edge Cases

- **Backward compatibility with existing HTTP mocks**: Existing `clapiMock: "1.0.0"` HTTP mock definitions (with or without explicit `protocol: http`) MUST continue to load, validate, run, sync, and hot-reload identically without any migration step.
- **Malformed GraphQL request payloads**: Incoming HTTP requests to a GraphQL mock endpoint with invalid JSON, missing `query` string, or syntactically invalid GraphQL syntax MUST return a valid GraphQL error response (`errors: [...]`) without crashing the server and log cleanly in Live Traffic.
- **Anonymous or multi-operation GraphQL documents**: When a GraphQL request contains a single unnamed query (`{ viewer { id } }`), matching MUST gracefully fall back to the root field name or a wildcard/default rule; when a document contains multiple named operations without specifying `operationName`, the server MUST return a clear GraphQL error instead of matching arbitrarily.
- **GraphQL batched requests**: When a client sends a JSON array of GraphQL operations in a single HTTP `POST` request, the server SHOULD evaluate each operation in order and return a matching JSON array of GraphQL responses (recording traffic cleanly).
- **Invalid or missing `.proto` files for gRPC**: If a referenced `.proto` file does not exist, fails to compile, or contains syntax/import errors, starting the gRPC mock server MUST transition to an `ERROR` state with the compiler error message clearly surfaced in the UI banner and MCP tool output—never crashing the host application.
- **Response JSON mismatch with `.proto` message schema**: If a gRPC mock response template resolves to JSON containing unknown fields or invalid field types for the target protobuf response message, the mock server MUST fail that RPC cleanly with gRPC status `INTERNAL` and a clear diagnostic message (and record the warning in Live Traffic) rather than dropping the connection silently.
- **Invalid `.proto` edit while gRPC server is running**: Just like HTTP mocks, saving an invalid YAML or uncompilable `.proto` edit while a gRPC server is running MUST preserve the running server's last valid compiled handler table and warn the user about unapplied invalid edits.
- **Port conflict or non-loopback binding**: Binding to an occupied TCP port MUST report a clear actionable error (suggesting `port: 0` auto-assignment). Binding a GraphQL or gRPC mock server to a non-loopback address in Desktop UI MUST display the explicit network-exposure warning banner; MCP control tools MUST strictly enforce `127.0.0.1`.
- **Clean shutdown on exit and delete**: Deleting a running GraphQL or gRPC mock server or closing Clapi MUST stop all bound HTTP and gRPC listeners promptly and release all ports with no orphaned background threads.
- **Oversized traffic payloads**: Large incoming/outgoing GraphQL or gRPC payloads MUST respect the existing bounded traffic log limits (200 entries FIFO, 64 KB body preview cap) so memory usage remains strictly bounded.

## Requirements *(mandatory)*

### Functional Requirements

#### Multi-Protocol Schema & Validation
- **FR-001**: System MUST extend the standalone mock server YAML schema (`clapiMock: "1.0.0"` or backward-compatible schema evolution accepting all existing `1.0.0` HTTP mock files) to support three protocols: `protocol: http`, `protocol: graphql`, and `protocol: grpc`.
- **FR-002**: System MUST enforce strict validation (rejecting unknown keys and invalid field values with line/path diagnostics) tailored to each protocol: `routes` for `http`, `graphql` configuration and `operations` for `graphql`, and `grpc` configuration (proto sources + reflection option) and `methods` for `grpc`.
- **FR-003**: System MUST preserve 100% compatibility with existing OpenCollection v1.0.0 workspace storage—GraphQL and gRPC mock definitions MUST remain stored in standalone mock server persistence (`mock-servers.json`) and dedicated Git files (`mock.clapi.yaml`).

#### GraphQL Mock Server Engine
- **FR-004**: System MUST run local GraphQL mock servers on a configurable loopback-default host and port (supporting port `0` auto-assignment) with a configurable endpoint path (default `/graphql`) and automatic CORS support.
- **FR-005**: System MUST accept standard GraphQL over HTTP `POST` (`application/json` body with `query`, optional `operationName`, optional `variables`, and `application/graphql` raw query body) and `GET` (`query`, `operationName`, JSON-encoded `variables` query parameters).
- **FR-006**: System MUST resolve the target GraphQL operation by matching explicit `operationName`, or when omitted, parsing the operation type (`query` / `mutation`) and operation name (or root selection field for anonymous operations) from the GraphQL document.
- **FR-007**: System MUST support multiple mock rules per GraphQL operation with deterministic matching precedence: operation type + operation name + matching variable predicates (most variable predicates matched wins) > operation type + operation name default > wildcard/fallback operation > declaration order.
- **FR-008**: System MUST allow each GraphQL mock response to specify `data` (JSON/object or templated JSON string), optional `errors` (array of GraphQL error objects with `message`, optional `path`, optional `extensions`), optional HTTP `status` override (default `200`), custom HTTP `headers`, and optional `delayMs`.
- **FR-009**: When an optional GraphQL SDL schema is configured on a GraphQL mock server (inline text or file path), the system MUST automatically answer standard GraphQL introspection queries (`__schema` / `__type`) from that schema unless explicitly overridden by a user-defined mock operation.
- **FR-010**: System MUST support zero-restart atomic hot-reload of GraphQL operations, schema SDL, variables, and CORS settings when valid YAML is saved or pulled via Git.

#### gRPC Mock Server Engine
- **FR-011**: System MUST run local plaintext HTTP/2 (`h2c`) gRPC mock servers on a configurable loopback-default host and port (supporting port `0` auto-assignment).
- **FR-012**: System MUST load protobuf service and message schemas for a gRPC mock server from one or more configured sources: local or Git-relative `.proto` file paths (with optional import search directories) and/or inline `.proto` schema definitions embedded directly in the YAML file.
- **FR-013**: System MUST dynamically handle incoming unary gRPC calls for any service/method defined in the loaded `.proto` schemas, decoding incoming binary protobuf messages to JSON for inspection/matching/templating and encoding mocked JSON responses back into valid binary protobuf wire format.
- **FR-014**: System MUST support deterministic matching for gRPC mock methods by fully qualified `service` and `method` name, with optional request-field and incoming-metadata match predicates (most specific predicate match wins, then default method mock, then declaration order).
- **FR-015**: System MUST allow each gRPC mock response to configure `status` (any standard gRPC status code name such as `OK`, `INVALID_ARGUMENT`, `NOT_FOUND`, `ALREADY_EXISTS`, `PERMISSION_DENIED`, `UNAUTHENTICATED`, `RESOURCE_EXHAUSTED`, `UNAVAILABLE`, `DEADLINE_EXCEEDED`, `INTERNAL`, `UNIMPLEMENTED`), optional `statusMessage`, JSON `body` (response message payload), optional initial response `headers`, optional `trailers` metadata, and optional `delayMs`.
- **FR-016**: System MUST support optional gRPC Server Reflection (enabled by default when schemas are loaded, configurable via YAML) so standard gRPC clients can introspect mocked services and descriptors dynamically.
- **FR-017**: System MUST support zero-restart atomic hot-reload of gRPC method responses, metadata, status codes, delays, and recompiled `.proto` definitions on the same bound port when valid YAML is saved or pulled via Git.

#### Dynamic Templating & Security Guardrails
- **FR-018**: System MUST evaluate `{{...}}` templates across GraphQL response `data`/`errors`/headers and gRPC response JSON `body`/headers/trailers/`statusMessage`, supporting:
  - GraphQL request context: `req.operationName`, `req.operationType`, `req.query`, `req.variables.<path>`, `req.headers.<name>`.
  - gRPC request context: `req.service`, `req.method`, `req.body`, `req.body.<path>`, `req.metadata.<name>`.
  - Default fallback filter (`| default: ...`), mock-scoped variables, bound environment non-secret variables (with inheritance), user dynamic variables, and all built-in + Faker dynamic variables.
- **FR-019**: System MUST enforce the same zero-secret-exfiltration boundary across GraphQL and gRPC mock servers: `secret: true` variables and external vault secrets MUST never resolve inside mock responses or metadata; MCP control actions MUST strictly bind to `127.0.0.1`; and Desktop UI MUST warn when binding to non-loopback hosts.

#### Live Traffic, Desktop UI, MCP & Git Sync
- **FR-020**: System MUST record incoming GraphQL and gRPC calls in the existing bounded FIFO traffic buffer (200 entries, 64 KB preview cap), capturing protocol-specific details (GraphQL operation type/name/variables; gRPC service/method/status/metadata/JSON-decoded payloads), matched/unmatched status, latency, and warnings.
- **FR-021**: Desktop UI MUST allow creating new **HTTP**, **GraphQL**, or **gRPC** mock servers from starter YAML templates in the Sidebar, display distinct protocol badges (`HTTP`, `GQL`, `gRPC`) in the Sidebar, tab bar, and editor toolbar, display protocol-appropriate endpoint URLs, and render protocol-aware rows and details in the Live Traffic panel.
- **FR-022**: MCP Server MUST support `http`, `graphql`, and `grpc` across all mock resources (`clapi://mocks`, `clapi://mocks/schema`, `clapi://mocks/{mockId}`, `clapi://mocks/{mockId}/traffic`), tools (`clapi_list_mock_servers` with optional `protocol` filter, `clapi_get_mock_server`, `clapi_upsert_mock_server`, `clapi_patch_mock_route` extended for GraphQL operations and gRPC methods, `clapi_control_mock_server`, `clapi_delete_mock_server`, `clapi_get_mock_traffic`, `clapi_clear_mock_traffic`), and prompts (`create_mock_from_collection`, `mock_unmatched_traffic`), redacting sensitive HTTP headers and gRPC metadata via secret sanitization.
- **FR-023**: Git Sync MUST export and reload GraphQL and gRPC `mock.clapi.yaml` definitions identically to HTTP mocks, resolve relative `.proto` / `.graphql` paths against the synced repository directory, keep all runtime state out of Git, and automatically hot-reload running GraphQL and gRPC servers upon Git Pull.
- **FR-024**: System MUST cleanly stop all running HTTP, GraphQL, and gRPC mock servers when deleted or when Clapi exits.

#### Documentation
- **FR-025**: Product documentation MUST include dedicated guides for GraphQL Mock Servers and gRPC Mock Servers, updated YAML reference, dynamic response syntax, Git sync behavior, and MCP automation examples, with automated validation confirming all documented YAML examples pass schema validation and all documented MCP capabilities exist.

### Key Entities

- **GraphQL Mock Configuration**: Endpoint path (default `/graphql`), optional inline or file-referenced GraphQL SDL schema for automatic introspection, and ordered list of GraphQL mock operations.
- **GraphQL Mock Operation**: Optional stable ID, enabled flag, operation type (`query`, `mutation`, or wildcard), operation name (or root field match), optional variable matching predicates, optional artificial delay, and GraphQL mock response (`data`, `errors`, optional HTTP status override, headers).
- **gRPC Mock Configuration**: Protobuf schema sources (list of `.proto` file paths, optional import search directories, and/or inline `.proto` definitions), reflection enabled toggle, and ordered list of gRPC mock methods.
- **gRPC Mock Method**: Optional stable ID, enabled flag, fully qualified service name, RPC method name, optional request-field and metadata matching predicates, optional artificial delay, and gRPC mock response (status code, optional status message, JSON response payload, initial headers, trailing metadata).
- **Multi-Protocol Traffic Entry**: Protocol-tagged record extending live traffic entries with protocol (`http` / `graphql` / `grpc`), operation/RPC identifier, request metadata/variables/decoded payload preview, matched rule identifier, HTTP or gRPC status label, response metadata/payload preview, latency, and any diagnostic warnings.

## Success Criteria *(mandatory)*

### Measurable Outcomes

- **SC-001**: Developers can create, start, and receive a live mocked GraphQL response (query, mutation, or error) from a starter template in under 60 seconds with zero external services or Docker containers.
- **SC-002**: Developers can create, start, and invoke a local gRPC unary mock server (using either an inline or file-based `.proto` definition) from a standard gRPC client and receive a valid binary-encoded response in under 90 seconds.
- **SC-003**: Saving a valid YAML edit or pulling an updated `mock.clapi.yaml` from Git hot-reloads a running GraphQL or gRPC mock server on the same bound port within 1 second with zero dropped connections or server restarts.
- **SC-004**: 100% of `secret: true` environment variables and external vault secrets remain unexposed across GraphQL responses, gRPC responses/metadata, and MCP traffic inspection outputs under automated security testing.
- **SC-005**: An AI agent connected via MCP can autonomously create a GraphQL or gRPC mock server, detect an unmatched operation/RPC via traffic inspection, patch the missing mock live, and confirm the retried client request succeeds on the first attempt without human intervention.
- **SC-006**: Existing HTTP mock servers (`protocol: http` from `036-http-mock-servers`) pass 100% of existing automated regression tests unchanged, and 100% of YAML examples in the new GraphQL and gRPC documentation pass automated schema validation with zero documentation build errors.

## Assumptions

- **gRPC RPC Scope for v1**: Initial gRPC mocking targets **unary RPCs** (matching Clapi's current gRPC client capabilities). Server-streaming, client-streaming, and bidirectional streaming gRPC mocks are deferred to a subsequent iteration while keeping the YAML method structure cleanly extensible.
- **GraphQL Subscriptions**: GraphQL over HTTP (`query` and `mutation`, plus introspection and optional JSON batch arrays) is in scope for v1; WebSocket GraphQL subscriptions are deferred to a future specification.
- **Transport Security**: Local GraphQL mock servers serve HTTP on loopback (`127.0.0.1`) and local gRPC mock servers serve plaintext HTTP/2 (`h2c`) on loopback (`127.0.0.1`) by default; custom local TLS certificates for mock servers are deferred to a future iteration.
- **One Protocol per Mock Server Definition**: Each mock server definition declares a single `protocol` (`http`, `graphql`, or `grpc`) and binds its own local port, avoiding fragile HTTP/1.1 + cleartext HTTP/2 port multiplexing while keeping YAML definitions concise and readable.
- **Minimal YAML-First UI Continuity**: Consistent with `036-http-mock-servers`, GraphQL and gRPC mock servers use the split-pane YAML editor + Live Traffic inspector as the primary desktop interface; dedicated visual form builders for GraphQL operations and gRPC methods remain deferred to a future UI enhancement.
- **Schema Versioning**: Extending the `clapiMock: "1.0.0"` schema additively with `protocol: "graphql" | "grpc"` and optional `graphql` / `grpc` top-level blocks preserves 100% backward compatibility for all existing `protocol: http` definitions.

# Feature Specification: Request Execution History

**Feature Branch**: `035-request-execution-history`

**Created**: 2026-12-05

**Status**: Draft

**Input**: User description: "I would like to have a similar history feature as postman. Also in any request's response tab next to the "..." for collapse, detach etc. there should be a history icon, when clicked, a dropdown shows all previous execution of that request. Upon clicking one of them it opens that request, shows its response etc. (how to ensure if its opened in the same request tab that it does not immediately overwrite the previous request settings? Or should we show a special request history tab for this so its detached from the current request settings?). Ensure MCP Server also provides features to read the history properly. Also I do not want the history to take up too much memory, there have to be clear bounds to its maximum memory usage, limits etc."

## User Scenarios & Testing *(mandatory)*

### User Story 1 - Chronological Global Execution History (Priority: P1)

As an API developer, I want a Postman-style History panel in the sidebar that records every request execution in chronological order (including repeated runs of the same request and unsaved ad-hoc requests), so that I can trace what I called, see when it ran and whether it succeeded, and revisit or save any past call.

**Why this priority**: This transforms History from a minimal recently-opened list into a genuine execution timeline, delivering the core Postman-like workflow for both collection requests and ad-hoc debugging calls.

**Independent Test**: Can be fully tested by executing several saved and unsaved requests (including running the same request multiple times), verifying each execution appears as its own timestamped entry grouped by date with status outcome, filtering/searching the list, and saving an unsaved history entry into a collection.

**Acceptance Scenarios**:

1. **Given** a user executes the same saved `GET /users` request three times, **When** they open the sidebar History panel, **Then** three separate timestamped entries appear in newest-first order under today's date group, each showing its method/protocol, name or URL, status outcome, and execution time.
2. **Given** a user runs an unsaved ad-hoc request that does not belong to any collection, **When** execution finishes, **Then** the execution is recorded in the sidebar History panel and offers an action to save it into an existing or new collection.
3. **Given** the sidebar History panel contains executions across multiple days, methods, and status codes, **When** the user types a search query or applies a filter, **Then** only matching execution entries are shown while preserving reverse-chronological grouping.
4. **Given** a request is executed via an automated flow (such as a test suite run or an external MCP tool invocation), **When** execution finishes, **Then** the run is also recorded in the History panel with an indicator of how it was triggered.

---

### User Story 2 - Per-Request Response History Dropdown (Priority: P1)

As an API developer, I want a history icon in any request's response pane toolbar right next to the existing overflow ("...") actions (collapse, detach, etc.) that opens a dropdown listing all previous executions of that specific request, so that I can quickly inspect or compare earlier responses for the endpoint I am working on.

**Why this priority**: Directly provides fast, contextual access to a single request's past runs right where the user is already examining responses, without leaving the active workspace or hunting through global history.

**Independent Test**: Can be fully tested by executing a single request multiple times (e.g., returning different payloads or status codes), clicking the history icon next to the "..." menu in the response pane, verifying all prior executions for that request appear newest-first with status, timestamp, and duration/size, and selecting an earlier entry to view its captured request and response details.

**Acceptance Scenarios**:

1. **Given** a user has a request open in the workspace, **When** they look at the response pane action bar next to the "..." menu (collapse, detach, etc.), **Then** a history icon button is visible with a tooltip indicating request execution history.
2. **Given** the request has been executed 4 times previously, **When** the user clicks the response pane history icon, **Then** a dropdown opens listing all 4 previous executions ordered newest-first, each displaying its status code (or error indicator), timestamp, and response time/size summary.
3. **Given** the request has never been executed (or its history was cleared), **When** the user clicks the response pane history icon, **Then** the dropdown shows a clear empty-state message indicating no previous executions exist for this request.
4. **Given** the user selects an earlier execution from the dropdown, **When** it opens, **Then** the user can view that execution's captured request details, response body, response headers, timing metrics, and test assertion outcomes.

---

### User Story 3 - Safe Inspection Without Overwriting Live Request Settings (Priority: P1)

As an API developer, when I click a historical execution (from either the global History panel or the per-request response history dropdown), I want to inspect the exact sent request and received response without accidentally overwriting my current request tab's settings or unsaved edits, while still having an explicit way to restore or re-run that historical state if I choose.

**Why this priority**: Preventing accidental loss of in-progress edits is essential for trust—users will avoid clicking history items if doing so silently destroys their current headers, parameters, or body drafts.

**Independent Test**: Can be fully tested by editing a request's URL, headers, or body without saving, clicking an older execution in either the global History panel or the response pane history dropdown, confirming the live request's unsaved edits remain intact, and then verifying that an explicit "Restore to Request" action copies the snapshot when requested.

**Acceptance Scenarios**:

1. **Given** a user has unsaved edits in an open request tab (e.g., modified query parameter and request body), **When** they click a previous execution of that request in the response history dropdown or sidebar History, **Then** a dedicated, clearly badged read-only **History Snapshot tab** opens detached from the live request tab showing that execution's captured sent request details and received response, and the live request tab's unsaved edits remain completely untouched.
2. **Given** the user clicks the same historical execution entry again while its History Snapshot tab is already open, **When** they select it, **Then** Clapi focuses the existing History Snapshot tab rather than opening duplicate snapshot tabs for the same execution.
3. **Given** the user is inspecting a historical execution in a History Snapshot tab, **When** they explicitly choose **Restore to Request**, **Then** the captured request configuration is applied to the originating live request (with protection against silently losing unsaved edits, such as confirmation or undo).
4. **Given** the user is inspecting a historical execution whose originating collection request has since been deleted, **When** they view its History Snapshot tab, **Then** all captured request/response snapshot details remain readable and the user can save it as a new request in a collection or re-send it as a new temporary request.

---

### User Story 4 - Bounded Memory and Storage Governance (Priority: P2)

As an API developer running long sessions or hitting endpoints with large payloads, I want strict, predictable limits on how much memory and storage execution history can consume, so that Clapi stays fast and responsive without memory bloat.

**Why this priority**: Storing full request and response snapshots without strict bounds would rapidly exhaust memory on large JSON/binary responses or repeated test-suite runs.

**Independent Test**: Can be fully tested by executing hundreds of requests including multi-megabyte and binary responses, verifying that entry counts, per-entry payload sizes, and total memory consumption never exceed configured bounds, oldest entries are deterministically evicted, oversized payloads show clear truncation metadata, and clearing history immediately reclaims memory.

**Acceptance Scenarios**:

1. **Given** execution history is configured with a maximum total entry count (default 500) and a maximum per-request entry count (default 50), **When** additional executions exceed either limit, **Then** the oldest entries beyond the cap are automatically evicted while keeping the newest executions intact.
2. **Given** a request receives a very large text response (e.g., 10 MB JSON), **When** the execution is recorded in history, **Then** the stored body is truncated to the per-entry body cap (default 256 KB), the original total byte size is preserved, and the UI clearly displays that the stored snapshot was truncated.
3. **Given** a request receives a binary response (e.g., an image, PDF, or archive), **When** the execution is recorded in history, **Then** the raw binary bytes are not retained in history; only metadata (content type, byte size, headers, status, timing) and a binary-excluded indicator are stored.
4. **Given** many medium-sized responses accumulate toward the total history memory budget (default 25 MB), **When** a new execution would push total retained history over the budget, **Then** oldest entries (or their stored bodies) are automatically evicted until total usage is back within budget.
5. **Given** the user wants to manage history footprint manually, **When** they delete a single entry, clear history for one request, clear all history, or adjust retention bounds (including disabling response body capture), **Then** the corresponding entries are removed and memory is reclaimed immediately.

---

### User Story 5 - MCP Server History Read Access (Priority: P2)

As an AI assistant or automation client connected to Clapi's MCP server, I want to query and inspect past request executions through dedicated read-only MCP history capabilities, so that I can diagnose failures, compare recent runs, and review historical responses without re-executing side-effecting endpoints or exposing secrets.

**Why this priority**: Gives MCP-connected agents observability over recent API interactions executed by either the user or the agent while preserving Clapi's zero-exfiltration security guarantees.

**Independent Test**: Can be fully tested by executing several requests (some containing secret variables/tokens), calling the MCP history list capability with filters (request, collection, status, time range, limit), and calling the MCP history inspection capability on a specific execution ID to verify accurate metadata, budgeted response body, and complete secret redaction.

**Acceptance Scenarios**:

1. **Given** multiple requests have been executed in Clapi, **When** an MCP client invokes the history listing capability with optional filters (such as collection, request, protocol/method, status range, search text, or max results), **Then** it receives a newest-first list of matching execution summaries containing unique execution IDs, timestamps, request identifiers, methods, sanitized URLs, status outcomes, and timing/size metrics.
2. **Given** an MCP client has an execution ID from the history list, **When** it invokes the history detail inspection capability (with an optional response body length budget), **Then** it receives the execution's sanitized sent request snapshot, sanitized response headers, budgeted response body with truncation indicators, timing metrics, and test assertion results.
3. **Given** a historical execution originally used secret environment variables, bearer tokens, basic credentials, or sensitive headers, **When** an MCP client lists or inspects that history entry, **Then** all secret values are redacted and never returned in raw form.
4. **Given** an MCP client requests a nonexistent or evicted execution ID, **When** the detail capability is called, **Then** it returns a clear, structured not-found error without crashing or exposing internal state.

---

### Edge Cases

- **Failed or aborted network executions**: When a request fails before receiving a response (DNS error, connection refused, timeout, TLS failure, or user cancellation), the execution is still recorded in history with an error outcome, error summary message, elapsed duration, and sent request snapshot.
- **Modified, renamed, or deleted collection requests**: Historical entries remain readable and retain their point-in-time name, method, and sanitized URL even if the originating collection request is later edited, moved, renamed, or deleted; per-request history stays linked to the request's stable identifier across renames/moves.
- **Rapid burst executions (e.g., collection/folder test suite runs)**: Executing dozens or hundreds of requests in quick succession applies the retention and memory bounds smoothly without freezing the UI or dropping the most recent entries.
- **Secret leakage across every snapshot field**: Secret variable values, authentication credentials (Bearer, Basic, API key, OAuth2 tokens, JWT), and sensitive headers (`Authorization`, `Cookie`, `Set-Cookie`, custom secret-marked headers) are redacted before history persistence and before any MCP response—even if a secret value was interpolated into a URL query parameter or request body.
- **Streaming and non-HTTP protocols**: Request-response executions across HTTP, GraphQL, gRPC (unary/collected response), and RabbitMQ (publish/RPC) are recorded with protocol-appropriate metadata; long-lived bidirectional/streaming sessions (such as WebSocket connections) record bounded connection metadata rather than unbounded frame histories.
- **Concurrent executions from UI and MCP**: Executions triggered via MCP appear immediately in both the global History sidebar and the corresponding request's response history dropdown without requiring an app restart.
- **Oversized response bodies vs. response pane responsiveness**: Opening a history entry with a truncated response clearly displays both the captured preview size and the original full response size, and never stalls rendering.
- **Persistence across restarts**: Full bounded execution snapshots (metadata plus captured request/response payloads) persist locally across application restarts within a bounded local storage cap (default 100 MB), while startup only loads lightweight execution metadata into memory and loads full request/response payloads on demand when an entry is opened or inspected via MCP. If persisted history storage becomes corrupted or unreadable, Clapi recovers gracefully without blocking startup and notifies the user.

## Requirements *(mandatory)*

### Functional Requirements

- **FR-001**: System MUST record each individual request execution as a distinct chronological history entry rather than deduplicating multiple executions of the same request into a single entry.
- **FR-002**: System MUST record executions for both saved collection requests and unsaved/ad-hoc requests, regardless of whether the execution was triggered manually in the UI, by a collection/folder test run, or via the MCP server.
- **FR-003**: Each execution history entry MUST capture an immutable point-in-time snapshot containing: a unique execution identifier, execution timestamp, execution source (UI, test run, or MCP), protocol kind, HTTP method (or protocol operation), request display name, originating collection/request reference (when applicable), sanitized target URL/endpoint, sanitized sent request details (headers, query parameters, body type, bounded body content, authentication type without secrets), response outcome (status code and status text, or transport error message), sanitized response headers, bounded response body (with original byte count, truncation flag, and binary flag), timing and size metrics, and post-request test assertion results.
- **FR-004**: System MUST display a global History view in the sidebar ordered newest-first and grouped chronologically by date (e.g., Today, Yesterday, and calendar dates), displaying for each entry its protocol/method badge, name or URL, status outcome indicator, and execution timestamp.
- **FR-005**: Users MUST be able to search and filter global History entries by text (name or URL), protocol/method, and status outcome (e.g., success, client/server error, network failure).
- **FR-006**: Users MUST be able to save an unsaved/ad-hoc history entry into a collection, delete an individual history entry (with undo support where applicable), or clear all history.
- **FR-007**: System MUST display a history icon button in every request's response pane action bar directly adjacent to the existing overflow ("...") actions menu (collapse, detach, etc.).
- **FR-008**: Clicking the response pane history icon MUST open a dropdown listing all retained previous executions for that specific request ordered newest-first, showing at minimum each entry's status code (or error badge), execution timestamp, and response duration/size summary, plus an explicit empty state when no prior executions exist and an option to clear that request's history.
- **FR-009**: Selecting a historical execution from either the global History panel or the per-request response history dropdown MUST open a dedicated, clearly badged, read-only **History Snapshot tab** detached from any live request tab (reusing and focusing that snapshot tab if already open for the same execution ID), displaying the captured sent request details, response body, headers, timing metrics, and test results without overwriting or modifying the active request tab's saved or unsaved settings.
- **FR-010**: Within a History Snapshot tab, users MUST be provided explicit actions to: (a) restore/apply the captured request settings into the live request (with confirmation or undo protection if unsaved edits exist), (b) save the historical request as a new request in a collection, (c) re-execute the historical request, and (d) remove the entry from history.
- **FR-011**: System MUST enforce explicit, deterministic bounds on execution history resource consumption:
  - A maximum total number of retained execution entries globally (default: 500 entries) with automatic oldest-first (FIFO) eviction.
  - A maximum number of retained execution entries per individual request (default: 50 entries) with automatic oldest-first eviction.
  - A maximum stored payload size per captured request body and per captured response body (default: 256 KB each), truncating oversized text payloads while recording the original byte length and a truncation flag.
  - Exclusion of raw binary payloads from inline body storage, retaining only content type, byte length, headers, status, and a binary-excluded indicator.
  - A hard upper bound on resident memory consumed by execution history (default: 25 MB), keeping only lightweight index metadata resident at startup, loading heavy payloads lazily on demand, and automatically evicting oldest cached payloads whenever adding or loading a snapshot would exceed the memory budget.
  - A hard upper bound on local persisted history storage size (default: 100 MB), automatically evicting the oldest persisted snapshots whenever adding a new execution would exceed the storage cap.
- **FR-012**: Users MUST be able to configure key history retention bounds (such as enabling/disabling response body capture, adjusting max entry count, per-entry body size cap, resident memory budget, and local storage cap within safe minimum and maximum limits) and clear history on demand to immediately reclaim both memory and local storage.
- **FR-013**: Execution history (both lightweight metadata and bounded request/response snapshots) MUST persist locally across application restarts with lazy on-demand payload loading so startup stays fast and resident memory remains low; execution history MUST always remain strictly local and excluded from collection Git synchronization.
- **FR-014**: System MUST sanitize and redact all sensitive credentials and secret variable values (authentication tokens, passwords, API keys, secret-marked headers, `Authorization`/`Cookie`/`Set-Cookie` values, and resolved secret variables) before storing any execution snapshot and before serving history over MCP.
- **FR-015**: The MCP server MUST expose a read-only capability to list and filter execution history entries (supporting filters for collection, request ID or slash path, protocol/method, status code or outcome category, substring search, time range, and result limit/offset), returning lightweight execution summaries newest-first.
- **FR-016**: The MCP server MUST expose a read-only capability to retrieve the full sanitized details of a single execution history entry by its execution ID, including sent request snapshot, response headers, timing metrics, test assertion outcomes, and a length-budgeted response body with truncation metadata (consistent with existing response inspection budgeting and zero-exfiltration guarantees).

### Key Entities *(include if feature involves data)*

- **Execution History Entry**: Represents a single completed or failed invocation of a request. Key attributes: unique execution ID, originating request ID (optional for ad-hoc runs), originating collection ID (optional), execution source (UI, test runner, MCP), timestamp, protocol kind, method/operation, display name, sanitized URL/target, status outcome or error message, elapsed duration, total response byte size, and references to its Request Snapshot, Response Snapshot, and Test Result Summary.
- **Request Snapshot**: Immutable, sanitized point-in-time capture of the outgoing request parameters: resolved target URL/endpoint, method/operation, headers, query parameters, body type, bounded body preview/content, original body byte size, truncation flag, and authentication type (without raw secret values).
- **Response Snapshot**: Immutable, sanitized point-in-time capture of the incoming response: status code and status text (or transport error details), response headers, content type, bounded body text (omitted for binary payloads), original byte size, truncation flag, binary flag, and timing/transfer metrics.
- **History Retention Policy**: User-visible configuration and hard safety guardrails defining max global entries, max entries per request, max stored body size per entry, total resident memory budget, total local persisted storage cap, binary payload handling, and whether response bodies are captured.

## Success Criteria *(mandatory)*

### Measurable Outcomes

- **SC-001**: Users can locate and inspect any recent execution's sent parameters and captured response in at most 2 clicks from either the global History sidebar or the request's response pane history dropdown.
- **SC-002**: 100% of active request tabs retain their exact saved and unsaved settings untouched when users open or switch between historical executions, unless the user explicitly triggers a restore action.
- **SC-003**: After 1,000 consecutive request executions (including responses exceeding 5 MB and binary payloads), resident memory attributed to execution history remains strictly at or below the configured memory budget (default 25 MB), persisted local history stays within its configured storage cap (default 100 MB), and opening either the global History panel or the per-request history dropdown completes in under 200 milliseconds.
- **SC-004**: 100% of secret credentials, sensitive auth headers, and resolved secret variable values are masked in both stored history snapshots and MCP server history responses, with zero raw secret exposure verified across automated security checks.
- **SC-005**: Connected MCP clients can discover a past execution via filtered history listing and inspect its full sanitized request/response details in at most 2 tool calls, seeing executions triggered from both the UI and MCP.
- **SC-006**: Users can execute the same request at least 10 times in a row and individually inspect any of those 10 executions from the response pane history dropdown without earlier runs being overwritten.

## Assumptions

- **Default Retention Bounds**: Unless changed by the user in settings, reasonable defaults are 500 global entries, 50 entries per request, 256 KB max stored body size per request/response body, a 25 MB maximum resident memory budget, and a 100 MB maximum local persisted storage cap.
- **Protocol Coverage**: All request-response protocols supported by Clapi (HTTP, GraphQL, gRPC unary/collected responses, and RabbitMQ publish/RPC) are included in execution history. Long-lived WebSocket sessions record connection/session metadata rather than storing every streamed message frame in execution history.
- **Privacy & Sync Boundary**: Execution history is strictly local user state; it is never committed or synchronized via collection Git sync.
- **Existing Secret Redaction Semantics**: Secret detection and masking reuse Clapi's existing zero-exfiltration redaction rules so UI history and MCP history behave consistently.
- **MCP Scope**: MCP history access is strictly read-only for this feature (listing, filtering, and inspecting past executions); deleting or mutating history remains a user-initiated UI action.

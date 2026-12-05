# Contract: UI History Components & Interactions

**Feature**: `035-request-execution-history`  
**Modules**: `:ui-shared`, `:ui-desktop`

---

## 1. Per-Request Response History Dropdown (`ResponseHistoryDropdownButton`)

### Placement
- Rendered immediately to the **left** of `ResponseMoreActionsButton` (`...` for collapse/detach/reattach/close) in:
  - `ResponseViewer.kt` → `EmptyResponseHeader` and `ResponseStatusBar` (covers HTTP, GraphQL, gRPC, MCP).
  - `RabbitMqRpcReplyPane.kt` / `RabbitMqTimelinePane.kt` response header bar.
- Hidden inside read-only History Snapshot tabs (a snapshot tab already represents a fixed execution).

### Visual & Interaction Contract
- Icon: `Res.drawable.ic_history` (18 dp, consistent with `ResponseMoreActionsButton` 28 dp icon button).
- Tooltip: `"Request history"` (or `"Request history (<N>)"` when entries exist).
- Test tags:
  - Button: `response-history-button`
  - Dropdown menu: `response-history-menu`
  - Entry row: `response-history-item-<executionId>`
  - Empty state: `response-history-empty`
  - Clear request history item: `response-history-clear`
- Dropdown contents:
  - Header showing count (e.g., `"Execution History (4)"`) and `"Clear"` action when non-empty.
  - Scrollable list (max height ~360 dp) of all retained executions for the current request (`originRequestId` = saved request ID or ephemeral tab ID), ordered newest-first.
  - Each row shows: status pill (e.g., `200`, `404`, `ERR`) colored by `HistoryOutcome`, formatted timestamp, duration (`124 ms`), and size (`1.2 KB`), plus subtle source badge (`MCP` / `Suite`) when non-UI.
  - Clicking a row closes the dropdown and calls `state.openHistoryExecution(entry.executionId)` → opens/focuses the detached read-only History Snapshot tab without modifying the live request tab.

---

## 2. Read-Only History Snapshot Tab (`HistorySnapshotView`)

### Tab Bar Representation
- Rendered in `RequestTabsBar` with a subtle `ic_history` badge + method badge + `<name> · <HH:mm:ss>` label, visually distinct from editable live tabs (never displays an unsaved dirty dot).
- Test tag on tab: `tab-history-<executionId>`.
- Deduplicated by `historyExecutionId`: clicking the same history entry again focuses the existing snapshot tab.

### Content Layout
- Top read-only banner (`testTag("history-snapshot-banner")`):
  - Displays `"History Snapshot"`, formatted timestamp, execution source (`UI` / `Test Suite` / `MCP`), status badge, duration, and truncation/binary notices if applicable.
  - Action buttons:
    - **Restore to Request** (`testTag("history-snapshot-restore")`): Enabled when originating collection request still exists. If the live request tab has `isDirty == true`, shows confirmation dialog before applying; applies non-secret fields (preferring `rawUrlTemplate` when available, never overwriting existing credentials with `"********"`) and shows undoable snackbar.
    - **Save as New Request** (`testTag("history-snapshot-save-new")`): Opens Save-to-Collection picker to create a new saved request from the snapshot.
    - **Re-send** (`testTag("history-snapshot-resend")`): Opens a new detached ad-hoc tab populated from the snapshot and executes it immediately without touching the originating saved request.
    - **Delete** (`testTag("history-snapshot-delete")`): Removes the execution from history and closes the snapshot tab.
- Split view (respecting `state.settings.responseLayout` RIGHT/BOTTOM):
  - **Left/Top pane**: Read-only Sent Request Inspector (URL, Method/Protocol, Params, Headers with masked secret indicators, Auth summary, Body with truncation notice if truncated).
  - **Right/Bottom pane**: Read-only Response Inspector (Status, Metrics, Pretty/Raw/Preview Body with truncation or binary-excluded banner, Headers, Assertions, Script Logs / Error).

---

## 3. Global Sidebar History Panel (`SidebarHistorySection` & `SidebarHistoryRow`)

- Header shows `History` title, total count badge, inline filter toggle, and `Clear History` button (`testTag("sidebar-history-clear")`) with confirmation dialog.
- Inline filter bar (`testTag("sidebar-history-filters")`):
  - Respects sidebar search query (matches name, sanitized URL, slashPath).
  - Filter chips for outcome (`All`, `2xx`, `4xx/5xx`, `Errors`) and protocol/method.
- Chronological date grouping headers: `"Today"`, `"Yesterday"`, and `"YYYY-MM-DD"` (`testTag("history-date-group-<label>")`).
- Each row (`testTag("history-row-<executionId>")`):
  - Method/protocol badge, request name (or URL for ad-hoc), compact status pill (`200` / `ERR`), and timestamp.
  - Row click → `state.openHistoryExecution(entry.executionId)` (opens read-only History Snapshot tab).
  - Row overflow/context menu: `Open Snapshot`, `Save to Collection` (for ad-hoc or deleted requests), `Go to Collection` (when originating saved request exists), `Remove from History` (with undo snackbar).

---

## 4. Settings UI (`DataSettingsPane`)

Under **Settings → Data**, add a **Request Execution History** section above `Clear History`:
- Toggle: `Capture response bodies` (`testTag("setting-history-capture-bodies")`).
- Numeric inputs (clamped to policy min/max):
  - `Max total entries` (50–5,000, default 500)
  - `Max entries per request` (5–500, default 50)
  - `Max body size (KB)` (16–4,096 KB, default 256 KB)
  - `Max memory budget (MB)` (5–256 MB, default 25 MB)
  - `Max local disk storage (MB)` (10–1,024 MB, default 100 MB)
- Live footprint summary line (e.g., `"42 entries · 1.4 MB in memory · 3.8 MB on disk"`).
- Existing `Clear History` action clears `ExecutionHistoryStore` (freeing both RAM and disk) and closes any open History Snapshot tabs.

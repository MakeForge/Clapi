# Quickstart Validation Guide: Request Execution History

**Feature**: `035-request-execution-history`  
**References**: [spec.md](spec.md) · [data-model.md](data-model.md) · [MCP Contract](contracts/mcp-history-tools.md) · [Store Contract](contracts/history-store-api.md) · [UI Contract](contracts/ui-history-components.md)

## Prerequisites

- JDK 17+ / Gradle wrapper (`./gradlew`) available in repository root.
- For interactive desktop verification: local Clapi desktop build (`./gradlew :ui-desktop:run`) and optional `DummyApiServer` or local HTTP server.

## 1. Automated Unit, Storage, MCP & UI Verification

Run targeted Gradle test suites covering each layer:

```bash
# Core history models & serialization
./gradlew :core-model:desktopTest --tests "*ExecutionHistory*"

# Bounded ExecutionHistoryStore (FIFO/LRU eviction, memory/disk caps, truncation, binary exclusion, restart persistence, corruption recovery)
./gradlew :core-storage:desktopTest --tests "*ExecutionHistoryStore*"

# MCP server history tools (clapi_list_history, clapi_inspect_history), resources, and secret sanitization
./gradlew :mcp-server:desktopTest --tests "*History*"

# Desktop UI tests (sidebar chronological history, response pane dropdown, History Snapshot tab, non-overwriting restore, settings bounds)
./gradlew :ui-desktop:desktopTest --tests "*History*"
```

## 2. End-to-End Validation Scenarios

### Scenario A — Chronological Global History & Unsaved Requests
1. Launch Clapi (`./gradlew :ui-desktop:run`).
2. Execute the same saved HTTP request 3 times (e.g., `GET /users`).
3. Open a new unsaved tab (`+`), enter a URL, and execute it without saving.
4. **Expected**:
   - Sidebar **History** displays 4 separate entries under **Today** (newest-first), each with method badge, status code pill, and timestamp.
   - Searching or filtering by status/method narrows entries while keeping date groups intact.
   - The unsaved ad-hoc entry offers **Save to Collection** in its context menu.

### Scenario B — Per-Request Response History Dropdown & Non-Destructive Snapshot Tab
1. Open a saved request tab that has multiple prior runs.
2. Modify the request's URL or body **without saving** (tab shows dirty indicator).
3. Click the **History** icon button (`response-history-button`) directly next to the `...` overflow menu in the response pane header.
4. **Expected**:
   - Dropdown lists all previous executions for that request newest-first with status, timestamp, duration, and size.
   - Clicking an earlier execution opens a detached, clearly badged read-only **History Snapshot tab** showing the captured sent request and response.
   - Switching back to the live request tab confirms all unsaved edits remain 100% untouched.
   - Clicking the same history entry again focuses the existing snapshot tab instead of opening a duplicate.
   - Clicking **Restore to Request** prompts before overwriting dirty edits and applies non-secret fields safely.

### Scenario C — Memory/Disk Bounds, Truncation, Binary Exclusion & Restart Persistence
1. Execute requests returning: (a) >5 MB JSON text, (b) a binary payload (`application/octet-stream` / image), and (c) bursts exceeding configured limits (verified both via Settings → Data bounds and automated stress test of 1,000 executions).
2. **Expected**:
   - Oversized text body is truncated to `maxBodyBytes` (default 256 KB) with original byte count and a clear truncation banner.
   - Binary payload omits inline body bytes and shows a binary-excluded indicator with content type and original byte size.
   - Settings → Data reports resident memory `<= maxMemoryBytes` (default 25 MB) and disk usage `<= maxDiskBytes` (default 100 MB).
   - Restarting Clapi preserves the history timeline and lazily loads full snapshot payloads when clicked.

### Scenario D — MCP Server History Read Access & Zero-Exfiltration
1. Execute a request configured with a Bearer token and a secret environment variable interpolated into headers/query/body.
2. From an MCP client (either Embedded Desktop HTTP or Headless CLI `--mcp`), call `clapi_list_history` with filters (e.g., `requestId`, `statusCategory`, `limit`).
3. Call `clapi_inspect_history` with an `executionId` from step 2 (and test `jsonPath` + `byteOffset`/`maxBodyLength` pagination).
4. **Expected**:
   - Both UI-triggered and MCP-triggered executions appear in `clapi_list_history`.
   - `clapi_inspect_history` returns sanitized request/response headers, budgeted body preview, metrics, and test assertions.
   - Zero raw secret values appear anywhere in `~/.clapi/storage/history/` or in any MCP tool/resource response (`Authorization: Bearer ********`, scrubbed values replaced with `[REDACTED_SECRET]`).

### Scenario E — Documentation Build Verification
```bash
cd docs && npm run docs:build
```
- **Expected**: VitePress builds cleanly with zero broken links or sidebar/nav config errors, including the new `Execution History` guide and updated Response Viewer, MCP Server, and Settings pages.

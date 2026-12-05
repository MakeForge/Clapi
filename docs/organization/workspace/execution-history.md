---
title: Request Execution History
description: Chronological execution timeline, per-request response history dropdowns, read-only History Snapshot tabs, and bounded memory/storage retention in Clapi.
---

# Request Execution History

<p class="badges">
  <span class="badge badge-protocol">Workspace</span>
  <span class="badge badge-protocol">Local-Only</span>
</p>

## Overview

Clapi records every request execution as an immutable, timestamped snapshot—covering saved collection requests, unsaved ad-hoc tabs, collection test suite runs, and executions triggered through the MCP server.

Execution history combines two complementary workflows:
- **Global Chronological History (Sidebar)**: A Postman-style reverse-chronological timeline grouped by date (`Today`, `Yesterday`, `YYYY-MM-DD`) with inline search and outcome filters.
- **Per-Request Response History Dropdown**: An Insomnia-style contextual dropdown directly inside every request's response pane toolbar (next to the `...` overflow menu) showing every retained execution of that specific request.

## Global Sidebar History

Expand the **History** section in the left sidebar to browse past runs across your workspace:
- **Distinct Runs**: Running the same endpoint multiple times records each invocation separately with its own status badge (`200`, `404`, `500`, `ERR`, `CAN`), execution timestamp, and non-UI source indicator (`MCP`, `Suite`).
- **Ad-Hoc Requests**: Requests executed from unsaved tabs are captured too and can be saved into a collection at any time via the row context menu (**Save to Collection**).
- **Filtering & Search**: Filter by status outcome (**All**, **2xx**, **4xx/5xx**, **Errors**) and narrow entries with the sidebar search bar.
- **Cleanup**: Delete individual entries with **Undo** support, or clear all history from the section header or **Settings → Data**.

## Per-Request Response History Dropdown

Every request's response pane displays a **History** icon immediately to the left of the overflow (`...`) actions button (Collapse / Detach / Reattach).

Clicking the history icon opens a dropdown listing all retained executions for that request ordered newest-first, showing:
- Status code or error badge
- Execution timestamp and trigger source (`MCP` / `Suite` when applicable)
- Roundtrip duration (`ms`) and response size (`B` / `KB` / `MB`)
- A **Clear** action to remove history solely for that request

## Read-Only History Snapshot Tabs

Clicking any entry from either the global History panel or a request's response history dropdown opens a **dedicated, read-only History Snapshot tab** detached from your live request tabs:

- **Zero Risk to Live Drafts**: Your open request tabs—including unsaved URL, header, parameter, or body edits—are never overwritten when browsing past runs.
- **Deduplicated Tabs**: Clicking the same execution ID again focuses the already-open snapshot tab rather than creating duplicates.
- **Inspect Sent & Received State**: Review the exact sanitized URL, headers, query parameters, body, response payload, response headers, timing metrics, test assertion outcomes, and script logs.
- **Explicit Actions**:
  - **Restore to Request**: Copies the historical request configuration into the originating live request (prompting for confirmation if unsaved changes exist, supporting **Undo**, and preserving existing secret credentials rather than overwriting them with masks).
  - **Save as New Request**: Saves the captured request configuration as a new request in a collection (also works when the original request was deleted).
  - **Re-send**: Opens a detached ad-hoc tab populated from the snapshot and runs it immediately without touching the saved request.
  - **Delete**: Removes the execution from history (with **Undo** support) and closes the snapshot tab.

## Memory, Storage Bounds & Secret Redaction

Execution history is strictly **local-only** (never committed or pushed via Git Sync) and engineered with hard resource limits:

| Limit | Default | Configurable Range | Behavior |
|---|---|---|---|
| **Capture response bodies** | Enabled | On / Off | When disabled, lightweight metadata is kept without response body text. |
| **Max total entries** | `500` | `50 – 5,000` | Oldest entries evicted FIFO automatically. |
| **Max entries per request** | `50` | `5 – 500` | Oldest runs for a given request evicted FIFO. |
| **Max stored body size** | `256 KB` | `16 KB – 4 MB` | Oversized text bodies are truncated cleanly with a visible banner preserving original byte size. |
| **Binary responses** | Excluded | Always excluded | Images, PDFs, archives, and binary streams store metadata (MIME type + byte size) without retaining raw bytes. |
| **Resident memory budget** | `25 MB` | `5 MB – 256 MB` | Startup loads only the lightweight metadata index; full payloads load lazily into a bounded LRU cache. |
| **Local disk storage cap** | `100 MB` | `10 MB – 1,024 MB` | Oldest persisted snapshots are evicted FIFO to stay within the local storage cap. |

### Zero-Exfiltration Secret Protection
Before any execution snapshot is written to memory or disk—and before any MCP client reads history—Clapi redacts sensitive headers (`Authorization`, `Proxy-Authorization`, `X-API-Key`, `Cookie`, `Set-Cookie`, secret-flagged headers) and scrubs resolved secret variable values (including URL-encoded and Base64 Basic Auth variants) with `[REDACTED_SECRET]`.

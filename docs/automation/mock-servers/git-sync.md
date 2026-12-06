---
title: Mock Server Storage & Git Sync
description: Persist mock servers standalone without altering OpenCollection files, sync mock.clapi.yaml via Git standalone or alongside Collections, and hot-reload on Git Pull.
---

# Storage & Git Synchronization

<p class="badges">
  <span class="badge badge-protocol">Git Sync</span>
  <span class="badge badge-protocol">OpenCollection Safe</span>
</p>

## Dedicated Standalone Storage (Local JSON vs. Git YAML)

Clapi separates **local desktop persistence** (JSON files under `~/.clapi/storage/`) from **portable Git-synced definitions** (YAML files inside your Git repository), and keeps mock servers completely separate from OpenCollection v1.0.0 files:

| Layer | Location | File(s) | Format & Purpose |
| :--- | :--- | :--- | :--- |
| **Local Collections** | `~/.clapi/storage/` | `workspace.json` | Local OpenCollection v1.0.0 workspace—never polluted with mock server metadata. |
| **Local Mock Servers** | `~/.clapi/storage/` | `mock-servers.json` | Standalone local store holding each mock server's storage binding and `clapiMock: "1.0.0"` YAML definition. |
| **Machine-Local State** | `~/.clapi/storage/` | `private-state.json` | Local-only UI state (`mockServersExpanded`), per-machine port/environment overrides, and history—**never** written to Git. Live traffic stays in RAM only. |
| **Git-Synced Collections** | `<git-repo>/<sanitizedCollectionName>/` | `collection.opencollection.yaml` | Portable OpenCollection v1.0.0 YAML file committed to Git. |
| **Git-Synced Mock Servers** | `<git-repo>/<sanitizedMockName>/` | `mock.clapi.yaml` | Portable `clapiMock: "1.0.0"` YAML file committed to Git (alongside optional relative `.proto` / `.graphql` schema files). |

> [!NOTE]
> Local workspace files (`workspace.json`, `mock-servers.json`, `private-state.json`) are stored as **JSON** in `~/.clapi/storage/` for fast app persistence. When you enable Git Sync, Clapi exports clean, diff-friendly **YAML** (`mock.clapi.yaml` and `collection.opencollection.yaml`) into your Git repository (cloned locally under `~/.clapi/storage/<repoId>/`).

## Git Repository Layout

A Git-synced mock server exports a single clean, human-readable YAML file inside the repository:

```text
<git-repo>/
├── Payments_API/
│   └── collection.opencollection.yaml    # OpenCollection v1.0.0 Collection
├── Payments_Mock/
│   └── mock.clapi.yaml                   # Portable HTTP or GraphQL mock
└── Billing_gRPC_Mock/
    ├── mock.clapi.yaml                   # References protos/billing.proto
    └── protos/
        └── billing.proto                 # Relative .proto resolved inside mock folder
```

Relative `.proto` files (`grpc.protoFiles`, `grpc.importPaths`) and GraphQL SDL files (`graphql.schemaFile`) resolve relative to `<git-repo>/<sanitizedMockName>/` so teammates and CI pipelines can clone the same repository on any OS without absolute paths.

You can choose either workflow:
- **Shared Repository**: Point a Collection and one or more Mock Servers at the exact same Git remote URL and branch so API requests and their mock counterparts evolve together in the same pull requests.
- **Standalone Repository**: Store Mock Servers in their own dedicated Git repository with zero Collections attached.

## Enabling Git Sync on a Mock Server

1. Open your Mock Server tab and click the **Storage** button in the toolbar (or right-click the mock server in the Sidebar → **Storage**).
2. Switch **Storage Type** from **Local** to **Git**.
3. Enter your **Git Remote URL** (HTTPS or SSH) and **Branch** (default `main`).
4. Click **Save Settings**. Clapi clones or checks out the repository using your system Git credentials and immediately exports `<sanitizedMockName>/mock.clapi.yaml`.

## Committing, Pushing, and Live Pull Hot-Reload

Once configured for Git Sync:

- The **Sidebar Git Status Indicator** shows the active branch and a dirty indicator dot whenever `mock.clapi.yaml` has uncommitted edits.
- Starting the mock server, serving hundreds of HTTP, GraphQL, or gRPC requests, inspecting traffic, and stopping the server produces **zero dirty Git files** because runtime traffic and bound ephemeral ports are never written into the repository.
- Click the Git status bar to open the **Git Sync Dialog**, review changed files (grouped by Collection and Mock Server name), commit, push, or pull.
- **Live Hot-Reload on Pull**: When you pull remote changes to `mock.clapi.yaml` (or relative `.proto` / `.graphql` schema files) while a mock server is running, Clapi automatically reloads the definition, updates the open editor (or prompts if you have unsaved edits), and **hot-reloads the running HTTP, GraphQL, or gRPC server** without restarting it.

### Example Portable `mock.clapi.yaml`

```yaml
clapiMock: "1.0.0"
protocol: http
info:
  name: "Payments Mock"
  description: "Shared team mock synced alongside Payments API collection"
server:
  host: "127.0.0.1"
  port: 0
routes:
  - id: payment-status
    method: GET
    path: /payments/:id
    response:
      status: 200
      body: '{"paymentId": "{{req.params.id}}", "state": "settled"}'
```

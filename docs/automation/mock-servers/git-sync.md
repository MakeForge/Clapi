---
title: Mock Server Storage & Git Sync
description: Persist mock servers standalone without altering OpenCollection files, sync mock.clapi.yaml via Git standalone or alongside Collections, and hot-reload on Git Pull.
---

# Storage & Git Synchronization

<p class="badges">
  <span class="badge badge-protocol">Git Sync</span>
  <span class="badge badge-protocol">OpenCollection Safe</span>
</p>

## Dedicated Standalone Storage

Clapi keeps mock server definitions (HTTP, GraphQL, and gRPC) completely separate from OpenCollection v1.0.0 documents:

- **Workspace Collections**: Stored in `workspace.json` (100% OpenCollection v1.0.0 schema compliant—never polluted with mock server metadata).
- **Local Mock Servers**: Stored in a dedicated sibling file, `mock-servers.json`, in your Clapi workspace directory (`~/.clapi/mock-servers.json` by default).
- **Machine-Local State**: Sidebar expansion (`mockServersExpanded`), local port/environment overrides, and in-memory traffic buffers stay strictly local (`private-state.json` / RAM) and are **never** written to Git.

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

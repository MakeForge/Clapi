---
title: MCP Server Tools
description: Complete reference of Clapi MCP Server tools for workspace authoring, multi-protocol execution, execution history, Git sync, and live HTTP/GraphQL/gRPC mock server automation.
---

# MCP Server Tools

<p class="badges">
  <span class="badge badge-protocol">MCP Tools</span>
  <span class="badge badge-security">Loopback Enforced</span>
  <span class="badge badge-security">SecretSanitizer</span>
</p>

Clapi's MCP Server exposes structured tools covering workspace management, multi-protocol request authoring and execution, read-only execution history, specification import/export, Git synchronization, and full lifecycle automation for local HTTP, GraphQL, and gRPC mock servers.

## Workspace, Collections & Folders

- **`clapi_list_tree`**: Browse the workspace hierarchy with optional `collection`, `kind` (`http`, `grpc`, `graphql`, `websocket`, `rabbitmq`), and `query` filters.
- **`clapi_manage_collection`**: `create`, `update`, or `delete` (`confirm: true` required) a collection, including collection-level auth, headers, scripts, and `.proto` files/import paths.
- **`clapi_manage_folder`**: `create`, `update` (including moving to a new `parentId`), or `delete` (`confirm: true` required) a folder and its folder-level defaults.

## Multi-Protocol Request Authoring

- **`clapi_get_request`**: Retrieve a sanitized request definition by UUID or slash path.
- **`clapi_upsert_request`**: Create or update an `http`, `grpc`, `graphql`, `websocket`, or `rabbitmq` request (headers, query params, auth, body types, form-data entries, pre-request & test scripts, gRPC service/method/metadata/proto path, GraphQL variants, WebSocket variants, RabbitMQ connection/exchange/queue/routing key/properties/RPC reply strategy).
- **`clapi_delete_request`**: Delete a request (`confirm: true` required).

## Environments & Scoped Typed Variables

- **`clapi_list_environments`**: List all environments, active selection, inheritance chains, and sanitized variable projections.
- **`clapi_set_active_environment`**: Switch or clear the active environment.
- **`clapi_upsert_environment`**: Create or update an environment (`name`, `newName`, `color`, `extends`, `description`, `externalSecrets`), with automatic cycle detection on `extends`.
- **`clapi_delete_environment`**: Delete an environment (`confirm: true` required).
- **`clapi_set_variable`**: Create, update, or delete a variable across `global`, `environment`, `collection`, or `folder` scopes with explicit `kind` (`regular`, `secret`, `dynamic`) and `variableType` (`string`, `number`, `boolean`, `object`), including JavaScript generator scripts and parameters for dynamic variables.

## Execution, Test Suites & Response Inspection

- **`clapi_execute_request`**: Execute an HTTP, gRPC, GraphQL, or RabbitMQ (`publish` / `rpc`) request with optional `environmentName`, `transientVariables`, and `maxBodyLength` (default `4096` bytes). Returns the recorded `executionId` alongside status, metrics, headers, and preview.
- **`clapi_subscribe_rabbitmq`**: Perform a bounded RabbitMQ subscription on a saved Subscribe request, collecting up to `maxMessages` (`1..100`) within `timeoutMs` (`250..30000`), then cleanly unsubscribing and returning secret-scrubbed messages.
- **`clapi_inspect_response`**: Query the cached sanitized response of a previously executed request using `jsonPath` (e.g., `$.data.items[0].id`, `$.users[*]`) and/or UTF-8 `byteOffset` and `length` slicing without re-executing the network request.
- **`clapi_run_test_suite`**: Sequentially execute all requests in a collection or folder (including RabbitMQ Publish & RPC; indefinite RabbitMQ Subscribe items are skipped) and return the aggregated test assertion pass/fail report.

## Execution History (Read-Only)

- **`clapi_list_history`**: List and filter past request executions newest-first across UI, test suite, and MCP runs (`collection`, `requestId` UUID or slash path, `kind`, `method`, `statusCategory` [`2xx`/`3xx`/`4xx`/`5xx`/`error`/`network_error`/`cancelled`], `statusCode`, `source`, `query`, `sinceEpochMs`, `untilEpochMs`, `limit` default `25` max `100`, `offset`).
- **`clapi_inspect_history`**: Retrieve the full sanitized sent-request snapshot, response headers, budgeted response body (with optional `jsonPath`, `byteOffset`, and `maxBodyLength` clamped `256..65536`), timing metrics, and test assertion results for a specific `executionId`.

## Specification Import, Export & Git Sync

- **`clapi_import_specification`**: Import OpenAPI 3.0+, OpenCollection 1.0.0 (YAML/JSON), or Insomnia v4/v5 specifications from `rawContent` or `filePath`.
- **`clapi_export_collection`**: Export a collection to sanitized `opencollection-yaml`, `opencollection-json`, `openapi-yaml`, or `openapi-json`.
- **`clapi_git_sync`**: Execute `status`, `commit`, `pull`, or `push` on a Git-backed collection.

## Bundled Reference Documentation

- **`clapi_docs`**: Browse (`action: "list"`), search (`action: "search"` with ranked keyword scoring, matched headings, and snippets), or read (`action: "read"` with optional `section` heading extraction) bundled Clapi reference documentation covering the `clapi.*` scripting API, built-in and V8 dynamic/Faker variables, `clapiMock: "1.0.0"` YAML templates, environment inheritance, secret managers, Git sync, and protocol specifics.

## Mock Servers (HTTP, GraphQL & gRPC)

Clapi's local [Mock Servers](/automation/mock-servers/) are designed **agent-first**: AI coding assistants can inspect the exact `clapiMock: "1.0.0"` schema and protocol examples (`clapi://mocks/schema`), create or validate mock servers, patch individual HTTP routes, GraphQL operations, or gRPC unary methods without rewriting whole files, control server lifecycle strictly on `127.0.0.1`, and inspect sanitized unmatched traffic in real time.

| Tool Name | Purpose |
| :--- | :--- |
| `clapi_list_mock_servers` | List mock servers with optional `runningOnly`, `protocol` (`"http"`, `"graphql"`, `"grpc"`), and `query` filters. |
| `clapi_get_mock_server` | Fetch a mock server's full `rawYaml`, runtime status, and validation issues by UUID or display name. |
| `clapi_upsert_mock_server` | Create, validate (`validateOnly: true`, including `.proto` compilation for gRPC), or replace a mock server from YAML. Automatically **hot-reloads** running servers when valid. |
| `clapi_patch_mock_route` | Granularly `upsert` or `delete` a single HTTP `route`, GraphQL `graphqlOperation`, or gRPC `grpcMethod` without rewriting the whole YAML file, with automatic live hot-reload. |
| `clapi_control_mock_server` | `start`, `stop`, or `restart` a mock server (with optional `portOverride`). Strictly binds to `127.0.0.1` and returns live `endpointUrl` and `boundPort`. |
| `clapi_delete_mock_server` | Permanently delete a mock server (`confirm: true` required; stops the server if running). |
| `clapi_get_mock_traffic` | Query sanitized recorded HTTP/GraphQL/gRPC traffic with `unmatchedOnly`, `method`, `pathContains`, `limit` (`1..200`), and `includeBodies` filters. |
| `clapi_clear_mock_traffic` | Clear the in-memory traffic buffer for a mock server. |

### End-to-End Walkthrough: Mock Unmatched Traffic

Here is the typical autonomous feedback loop an AI agent runs when developing a client or test suite against a missing backend API:

1. **Discover schema & starter examples**: Read `clapi://mocks/schema` (see [MCP Resources](/automation/mcp-server/resources#mock-servers-http-graphql-grpc)) to inspect exact fields, template syntax, and starter YAML for `http`, `graphql`, and `grpc`.
2. **Create & start mock server**: Call `clapi_upsert_mock_server` with a starter YAML definition (optionally dry-running with `validateOnly: true`), then `clapi_control_mock_server(mockId, action: "start")` to receive `endpointUrl` (e.g., `http://127.0.0.1:42100`).
3. **Run the app or test suite** pointed at the local loopback endpoint.
4. **Inspect unmatched traffic**: Call `clapi_get_mock_traffic(mockId, unmatchedOnly: true)` to see every missing HTTP endpoint (`404`), GraphQL operation (`UNMATCHED_OPERATION`), or gRPC unary RPC (`UNIMPLEMENTED`)—with sensitive headers/metadata automatically scrubbed by `SecretSanitizer`.
5. **Patch missing rules live**: Call `clapi_patch_mock_route` with `route`, `graphqlOperation`, or `grpcMethod` to stub the missing endpoint with dynamic templates:

```yaml
clapiMock: "1.0.0"
protocol: http
info:
  name: "Billing Mock"
server:
  host: "127.0.0.1"
  port: 0
routes:
  - id: get-invoice
    method: GET
    path: /api/invoices/:id
    response:
      status: 200
      body: |
        {
          "id": "{{req.params.id}}",
          "customer": "{{$randomFullName}}",
          "amount": "{{$randomPrice}}",
          "status": "paid"
        }
```

6. **Verify**: The running server hot-reloads on the same port with zero restart; re-running the client request immediately succeeds!

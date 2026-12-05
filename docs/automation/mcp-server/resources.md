---
title: MCP Server Resources
description: Complete reference of read-only clapi:// MCP resources and URI templates for workspace trees, requests, environments, execution history, logs, and local mock servers.
---

# MCP Server Resources

<p class="badges">
  <span class="badge badge-protocol">clapi:// URIs</span>
  <span class="badge badge-security">SecretSanitizer</span>
</p>

Clapi exposes read-only `clapi://` resources and URI templates so AI coding assistants can inspect workspace structure, request definitions, environment projections, execution history, console logs, and local HTTP/GraphQL/gRPC mock servers without risking secret exfiltration.

## Workspace, Collections & Requests

| Resource URI / Template | Description |
| :--- | :--- |
| `clapi://tree` | Compact hierarchical overview of all collections, folders, and requests (`id`, `name`, `kind`, `method`, `url`, `slashPath`). |
| `clapi://collections/{collectionId}` | Sanitized collection details, default auth, headers, variables, scripts, `.proto` files/import paths, and Git config. Accepts UUID or collection name. |
| `clapi://requests/{requestId}` | Complete sanitized request configuration across HTTP, gRPC, GraphQL, WebSocket, or RabbitMQ protocols. Accepts UUID or slash path. |

## Environments & Variables

| Resource URI / Template | Description |
| :--- | :--- |
| `clapi://environments` | Active environment selection, sanitized global variables, and environment list with `extends` inheritance links. |
| `clapi://environments/{envName}` | Effective variable projection for an environment (including inherited/overridden indicators and external secret declarations) with all secret values masked. |

## Responses, Execution History & Console Logs

| Resource URI / Template | Description |
| :--- | :--- |
| `clapi://responses/{requestId}/latest` | Latest cached execution response snapshot (sanitized headers, budgeted body preview, timing metrics, and test assertion results). |
| `clapi://history` | Newest-first summary list of the 25 most recent sanitized request executions across UI, test suite, and MCP runs. |
| `clapi://history/{executionId}` | Full sanitized sent-request and budgeted response snapshot for a specific historical `executionId`. |
| `clapi://logs/console` | Recent sanitized pre-request and post-request script console output and execution diagnostics. |

## Mock Servers (HTTP, GraphQL & gRPC)

| Resource URI / Template | Description |
| :--- | :--- |
| `clapi://mocks` | Summary list of all local HTTP, GraphQL, and gRPC mock servers (`id`, `name`, `protocol`, `status`, `boundHost`, `boundPort`, `endpointUrl`, `routeCount`, `enabledRouteCount`, `storageType`). |
| `clapi://mocks/schema` | Complete `clapiMock: "1.0.0"` Draft-07 JSON Schema, multi-protocol template syntax cheat sheet, and starter YAML `examples` for `http`, `graphql`, and `grpc` so agents generate valid YAML on the first try. |
| `clapi://mocks/{mockId}` | Full mock server YAML definition (`rawYaml`, `revision`, summary status, and any `validationIssues`). Accepts UUID or case-insensitive display name. |
| `clapi://mocks/{mockId}/traffic` | Recent sanitized incoming HTTP, GraphQL, or gRPC traffic entries recorded by the mock server (newest-first; sensitive HTTP headers, gRPC metadata/trailers, and known secret values scrubbed by `SecretSanitizer`). |

## Reference Documentation

| Resource URI / Template | Description |
| :--- | :--- |
| `clapi://docs` | Compact JSON catalog of bundled Clapi reference documentation pages (`slug`, `title`, `description`, `category`, `headings`, and `charCount`), compiled at build time directly from `docs/`. |
| `clapi://docs/{slug}` | Cleaned Markdown content (`text/markdown`) of a specific Clapi documentation page (for example, `clapi://docs/automation/api-reference` or `clapi://docs/organization/environments/dynamic-variables`). |

## Next Steps

- See [MCP Server Tools](/automation/mcp-server/tools) for write, execution, Git sync, and mock server automation tools.
- See [MCP Server Overview & Setup](/automation/mcp-server/) for Headless CLI and Embedded Desktop connection instructions and security guardrails.

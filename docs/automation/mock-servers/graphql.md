---
title: GraphQL Mock Server
description: Run local, zero-restart hot-reloading GraphQL mock servers in Clapi with operation matching, variable/header predicates, GraphQL error envelopes, SDL introspection, and dynamic templates.
---

# GraphQL Mock Server

<p class="badges">
  <span class="badge badge-protocol">GraphQL</span>
  <span class="badge badge-protocol">SDL Introspection</span>
  <span class="badge badge-security">Loopback Default</span>
</p>

## Overview

Clapi's **GraphQL Mock Servers** (`protocol: graphql`) let you stub GraphQL queries and mutations locally with zero external dependencies. Every server runs on Ktor Netty, hot-reloads live when edited (or when pulled from Git / patched via MCP), records operation-aware entries in **Live Traffic**, and supports optional **SDL-driven `__schema` / `__type` introspection** so GraphQL clients, code generators, and Clapi's own GraphQL editor get full schema autocomplete out of the box.

> [!NOTE]
> GraphQL mock servers in `clapiMock: "1.0.0"` support HTTP `POST` (`application/json` single & batched arrays, `application/graphql`) and HTTP `GET` queries. WebSocket subscriptions (`graphql-transport-ws`) are planned for a future release.

## Quickstart

1. Open the **Mock Servers** section in Clapi's left sidebar, click **`+` (New Mock Server)**, and choose **GraphQL Mock Server**.
2. Clapi opens a starter `protocol: graphql` YAML definition with a sample `GetUser` query and inline SDL schema.
3. Click **Start** in the editor toolbar and copy the endpoint URL (for example, `http://127.0.0.1:41235/graphql`).
4. Send GraphQL queries from Clapi's GraphQL tab, Apollo Client, urql, Relay, or `curl`.
5. Watch live `QUERY` / `MUTATION` rows appear in **Live Traffic** with operation names, matched rule IDs, and response payloads.
6. Edit any operation rule, response payload, error, or SDL schema and press **`Ctrl+S` / `Cmd+S`** (or **Apply & Save**) to hot-reload live without restarting.

### Starter Example

```yaml
clapiMock: "1.0.0"
protocol: graphql
info:
  name: "Users GraphQL Mock"
  description: "Local GraphQL mock with SDL introspection and dynamic responses"
server:
  host: "127.0.0.1"
  port: 0
graphql:
  endpoint: /graphql
  schema: |
    type Query {
      user(id: ID!): User
      users: [User!]!
    }

    type Mutation {
      createUser(input: CreateUserInput!): User!
    }

    input CreateUserInput {
      name: String!
      email: String!
    }

    type User {
      id: ID!
      name: String!
      email: String!
      active: Boolean!
    }
  operations:
    - id: get-user
      operationType: query
      operationName: GetUser
      response:
        data: |
          {
            "user": {
              "id": "{{req.variables.id | default: '1'}}",
              "name": "{{$randomFullName}}",
              "email": "{{$randomEmail}}",
              "active": true
            }
          }

    - id: create-user
      operationType: mutation
      operationName: CreateUser
      response:
        headers:
          - name: X-Request-Id
            value: "{{$guid}}"
        data: |
          {
            "createUser": {
              "id": "usr-{{$randomInt(1000, 9999)}}",
              "name": "{{req.variables.input.name | default: 'New User'}}",
              "email": "{{req.variables.input.email | default: 'user@example.com'}}",
              "active": true
            }
          }
```

## Supported HTTP Transports

| Transport | Details |
| :--- | :--- |
| **`POST` (`application/json`)** | Standard `{ "query": "...", "operationName": "...", "variables": { ... } }` single requests. |
| **Batched `POST` (`application/json`)** | JSON array of GraphQL operation objects `[ {...}, {...} ]`; returns a JSON array of GraphQL envelopes in matching order and records each operation in Live Traffic. |
| **`POST` (`application/graphql`)** | Raw GraphQL query document in the request body. |
| **`GET` with query parameters** | `?query=...&operationName=...&variables={...}` for persisted or cacheable queries (mutations over `GET` are rejected per GraphQL-over-HTTP conventions). |

## Operation Matching & Specificity

Clapi parses every incoming GraphQL document to determine the operation type (`query` or `mutation`), explicit operation name (e.g. `query GetUser`), and top-level root selection fields (e.g. `user`, `users`).

Enabled rules under `graphql.operations` are matched deterministically using the following precedence:

1. **Operation Type**: Exact match (`query` / `mutation`) beats wildcard `any`.
2. **Operation Name / Root Field**:
   - Exact match on explicit `operationName` (highest priority)
   - Root selection field name match (supports anonymous shorthand queries like `{ user(id: "42") { id } }` matching `operationName: user`)
   - Wildcard `operationName: "*"` catch-all
3. **Predicate Specificity**: Rules with more `match.variables` and `match.headers` conditions take precedence over less specific rules.
4. **Declaration Order**: Earlier rules break ties.

### Variable & Header Predicates + GraphQL Errors

Use `match.variables` (supports dotted paths like `input.role` or top-level keys) and case-insensitive `match.headers` to simulate authorization failures, validation errors, or edge-case records alongside happy paths:

```yaml
clapiMock: "1.0.0"
protocol: graphql
info:
  name: "Orders GraphQL Mock"
server:
  host: "127.0.0.1"
  port: 0
graphql:
  endpoint: /graphql
  operations:
    # Higher-specificity error rule when id == "missing"
    - id: order-not-found
      operationType: query
      operationName: GetOrder
      match:
        variables:
          id: "missing"
      response:
        status: 200
        errors:
          - message: "Order 'missing' was not found"
            path:
              - order
            extensions:
              code: "NOT_FOUND"

    # Header-gated admin query
    - id: order-admin
      operationType: query
      operationName: GetOrder
      match:
        headers:
          x-role: admin
      response:
        data: |
          {
            "order": {
              "id": "{{req.variables.id}}",
              "total": "{{$randomPrice}}",
              "internalNotes": "Priority account"
            }
          }

    # Default fallback for GetOrder
    - id: order-default
      operationType: query
      operationName: GetOrder
      response:
        data: |
          {
            "order": {
              "id": "{{req.variables.id | default: 'ord-1'}}",
              "total": "{{$randomPrice}}"
            }
          }
```

When an incoming operation does not match any enabled rule (and is not handled by automatic introspection), Clapi returns HTTP `200` with a standard GraphQL error envelope containing `extensions.code: "UNMATCHED_OPERATION"` and flags the entry as **`Unmatched`** in **Live Traffic**.

## Optional SDL Introspection

Provide a GraphQL Schema Definition Language (SDL) schema either inline via `graphql.schema` or from a relative file via `graphql.schemaFile` (resolved relative to the mock server's Git folder or workspace directory):

- Incoming `__schema` and `__type(name: "...")` introspection queries are answered automatically with a spec-compliant introspection JSON envelope (`__Schema`, `types`, `fields`, `args`, `inputFields`, `enumValues`, `interfaces`, `possibleTypes`).
- Any explicit operation rule targeting `__schema` or `IntrospectionQuery` overrides automatic introspection if you need custom introspection responses.
- Editing the inline SDL or pulling an updated `schemaFile` hot-reloads the introspection schema live without restarting.

## Dynamic Templates in GraphQL Responses

In addition to all built-in Faker tokens, mock variables, non-secret environment variables, and V8 dynamic variables, GraphQL mocks expose:

| Expression | Resolves To |
| :--- | :--- |
| `{{req.operationName}}` | Matched explicit operation name or primary root field name. |
| `{{req.operationType}}` | `query` or `mutation`. |
| `{{req.query}}` | Raw GraphQL query document string. |
| `{{req.variables.id}}` | Top-level or nested GraphQL variable (e.g., `req.variables.input.email`, `req.variables.items.0.id`). |
| `{{req.headers.x-tenant}}` | Incoming HTTP request header (case-insensitive). |

See [Dynamic Responses & Faker](/automation/mock-servers/dynamic-responses) for fallback defaults (`| default:`) and Clapi's strict zero-secret-exfiltration guarantee.

---
title: Dynamic Mock Responses & Faker
description: Echo request parameters, headers, and JSON body fields, generate realistic Faker data, and run user dynamic variables safely inside HTTP mock responses.
---

# Dynamic Responses, Faker & Secret Isolation

<p class="badges">
  <span class="badge badge-protocol">Templating</span>
  <span class="badge badge-security">Zero Secret Exfiltration</span>
</p>

Mock response `body` / `data`, `headers[].value`, `trailers[].value`, `statusMessage`, and `statusText` fields support `{{...}}` template interpolation evaluated fresh on every incoming HTTP, GraphQL, or gRPC request.

## Request Introspection (`req.*`)

Reference data from the live incoming request directly in your mock responses:

### HTTP Mock Expressions

| Expression | Resolves To |
| :--- | :--- |
| <code v-pre>{{req.method}}</code> | Incoming HTTP method in uppercase (e.g., `POST`). |
| <code v-pre>{{req.path}}</code> | Incoming request path (e.g., `/api/v1/users/42`). |
| <code v-pre>{{req.params.id}}</code> | Named path parameter captured from `:id` or `{id}`. |
| <code v-pre>{{req.query.page}}</code> | Query parameter value (first value when repeated). |
| <code v-pre>{{req.headers.x-correlation-id}}</code> | Incoming request header (matched case-insensitively). |
| <code v-pre>{{req.body}}</code> | Raw UTF-8 incoming request body string. |
| <code v-pre>{{req.body.user.email}}</code> | Dotted JSON path lookup into a JSON request body (supports array indices like `req.body.items.0.sku`). |

### GraphQL Mock Expressions

| Expression | Resolves To |
| :--- | :--- |
| <code v-pre>{{req.operationName}}</code> | Matched explicit operation name or primary root field name. |
| <code v-pre>{{req.operationType}}</code> | `query` or `mutation`. |
| <code v-pre>{{req.query}}</code> | Raw GraphQL query document string. |
| <code v-pre>{{req.variables.id}}</code> | Dotted lookup into the GraphQL `variables` object (e.g., `req.variables.input.email`). |
| <code v-pre>{{req.headers.x-tenant}}</code> | Incoming HTTP request header (case-insensitive). |

### gRPC Mock Expressions

| Expression | Resolves To |
| :--- | :--- |
| <code v-pre>{{req.service}}</code> | Fully-qualified gRPC service name (e.g., `users.UserService`). |
| <code v-pre>{{req.method}}</code> | Unary RPC method name (e.g., `GetUser`). |
| <code v-pre>{{req.body}}</code> | Full decoded JSON representation of the incoming Protobuf message. |
| <code v-pre>{{req.body.user_id}}</code> | Dotted JSON path lookup into the decoded Protobuf request message. |
| <code v-pre>{{req.metadata.x-caller}}</code> | Incoming gRPC request metadata value (case-insensitive). |

> [!TIP]
> **Unquoted Primitives for Typed JSON & Protobuf**: Write `"count": {{$randomInt(1, 50)}}` or `"active": {{$randomBoolean}}` without surrounding quotes so GraphQL JSON data and gRPC `JsonFormat` Protobuf serialization preserve native integer and boolean types.

### Default Fallback Filter (`| default:`)

Provide a fallback value whenever a request parameter, header, query string, or JSON field is missing or empty:

- Single-quoted string: <code v-pre>{{req.query.role | default: 'member'}}</code>
- Double-quoted string: <code v-pre>{{req.headers.x-region | default: "eu-central"}}</code>
- Unquoted number or literal: <code v-pre>{{req.query.limit | default: 25}}</code>

## Resolution Precedence Order

When evaluating `{{expr}}`, Clapi checks sources in strict top-to-bottom order:

1. **Incoming Request (`req.*`)** — path params, query, headers, method, path, JSON body fields.
2. **Mock Server Variables (`variables:` in YAML)** — enabled non-secret variables declared on the mock server.
3. **Bound Environment Non-Secret Variables** — non-secret variables from `server.environment` (or the workspace's active environment when omitted), including `extends` parent inheritance.
4. **User-Defined Dynamic Variables** — JavaScript generators defined in your workspace/environment (executed in Clapi's sandboxed V8 engine with a **1,000 ms** timeout and bounded concurrency).
5. **Built-in Dynamic & Faker Variables (`$...`)** — deterministic pure-Kotlin generators that work offline everywhere.

Unresolved expressions stay intact as literal text unless a `| default:` fallback is supplied.

## Built-in Dynamic & Faker Variables

In addition to Clapi's core built-in variables (<code v-pre>{{$guid}}</code>, <code v-pre>{{$timestamp}}</code>, <code v-pre>{{$isoTimestamp}}</code>, <code v-pre>{{$randomInt}}</code>, <code v-pre>{{$randomInt(min, max)}}</code>, <code v-pre>{{$randomAlphaNumeric}}</code>), Clapi includes 21 built-in Faker tokens usable in both **Mock Servers** and **standard API requests**:

| Category | Tokens |
| :--- | :--- |
| **People & Accounts** | <code v-pre>{{$randomFirstName}}</code>, <code v-pre>{{$randomLastName}}</code>, <code v-pre>{{$randomFullName}}</code>, <code v-pre>{{$randomEmail}}</code>, <code v-pre>{{$randomUserName}}</code>, <code v-pre>{{$randomPhoneNumber}}</code> |
| **Commerce & Companies** | <code v-pre>{{$randomPrice}}</code>, <code v-pre>{{$randomCompanyName}}</code>, <code v-pre>{{$randomJobTitle}}</code> |
| **Locations** | <code v-pre>{{$randomCity}}</code>, <code v-pre>{{$randomCountry}}</code> |
| **Dates & Primitives** | <code v-pre>{{$randomBoolean}}</code>, <code v-pre>{{$randomRecentDate}}</code>, <code v-pre>{{$randomDatePast}}</code>, <code v-pre>{{$randomDateFuture}}</code> |
| **Web & Network** | <code v-pre>{{$randomUrl}}</code>, <code v-pre>{{$randomIP}}</code> |
| **Colors & Text** | <code v-pre>{{$randomColor}}</code>, <code v-pre>{{$randomHexColor}}</code>, <code v-pre>{{$randomLoremWord}}</code>, <code v-pre>{{$randomLoremSentence}}</code> |

See [Dynamic Variables](/organization/environments/dynamic-variables) for the complete reference table and user-defined JavaScript dynamic variable authoring guide.

## Dynamic Example

```yaml
clapiMock: "1.0.0"
protocol: http
info:
  name: "Dynamic Orders Mock"
server:
  host: "127.0.0.1"
  port: 0
  environment: "Development"
variables:
  - name: defaultCurrency
    value: "EUR"
routes:
  - id: create-order
    method: POST
    path: /orders
    response:
      status: 201
      headers:
        - name: X-Correlation-Id
          value: "{{req.headers.x-correlation-id | default: 'generated'}}"
        - name: X-Request-Id
          value: "{{$guid}}"
      body: |
        {
          "orderId": "ord-{{$randomInt(10000, 99999)}}",
          "customerName": "{{req.body.customer.name | default: 'Guest'}}",
          "customerEmail": "{{$randomEmail}}",
          "currency": "{{req.query.currency | default: 'EUR'}}",
          "amount": "{{$randomPrice}}",
          "paid": {{$randomBoolean}},
          "createdAt": "{{$isoTimestamp}}"
        }
```

## Secret Isolation Guarantee

> [!WARNING]
> **Secrets are strictly isolated from Mock Servers.**

Even when a mock server binds an environment (`server.environment: "Staging"`) or inherits the active workspace environment:

1. Any environment or global variable marked **`secret: true`** is placed on an explicit blocklist and will **never** be interpolated into a mock response body, header, or status line.
2. External secret manager references (`{{_secret.*}}` from AWS Secrets Manager, Azure Key Vault, GCP Secret Manager, HashiCorp Vault, Keeper, or KeePassXC) are **never** fetched or exposed by the mock engine.
3. Attempting to reference a secret token (e.g., `{{apiSecret}}` or `{{_secret.dbPassword}}`) leaves the placeholder unresolved (or uses an explicit literal `| default:` fallback) and records a warning on the traffic entry rather than leaking credentials.

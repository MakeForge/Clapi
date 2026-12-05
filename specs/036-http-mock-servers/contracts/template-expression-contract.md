# Contract: Mock Response Template Expressions & Variable Resolution

**Feature**: `036-http-mock-servers` | **Modules**: `:core-network`, `:mock-server`

Defines how `{{...}}` expressions inside mock response bodies, response headers, and custom status text are parsed, resolved, and secured.

---

## 1. Expression Syntax

Template tokens match `{{ ... }}` (whitespace inside braces trimmed):

- **Simple variable / built-in / Faker**: `{{baseUrl}}`, `{{$guid}}`, `{{$randomEmail}}`
- **Parameterized dynamic variable**: `{{$randomInt(10, 50)}}`, `{{secondsFromNow(60)}}`
- **Request introspection**:
  - `{{req.method}}` — Uppercase incoming HTTP method (`GET`, `POST`, etc.)
  - `{{req.path}}` — Incoming request path without query string (e.g., `/users/42`)
  - `{{req.params.<name>}}` — Captured path parameter (`:id` or `{id}`), or `req.params['*']` / `req.params.*` for trailing wildcard
  - `{{req.query.<name>}}` — First query parameter value for `<name>`
  - `{{req.headers.<name>}}` or `{{req.headers['<name>']}}` — Case-insensitive incoming request header lookup
  - `{{req.body}}` — Raw UTF-8 incoming request body string
  - `{{req.body.<path>}}` — Dotted JSON property & array index navigation (e.g., `{{req.body.user.name}}`, `{{req.body.items.0.id}}`); returns string value for primitives or compact JSON for objects/arrays; gracefully yields unresolved/null if body is empty or non-JSON
- **Default fallback filter**:
  - `{{ <expr> | default: '<fallback>' }}`
  - `{{ <expr> | default: "<fallback>" }}`
  - `{{ <expr> | default: <number|boolean> }}`
  - Used whenever `<expr>` resolves to `null` or empty string.

---

## 2. Deterministic Resolution Precedence

For each `{{ <expr> [| default: <fallback>] }}` token:

1. **Secret Blocklist Check (Highest Security Priority)**:
   - If `<expr>` starts with `_secret.` or `@secret{`, OR matches any `secret: true` variable name in the bound environment (or its inherited parent environments):
     - **DO NOT RESOLVE**.
     - Emit empty string `""` (or `<fallback>` if explicitly specified) and record a diagnostic warning (`"Blocked secret variable reference '<expr>' in mock response"`) on the `MockTrafficEntry`.
2. **Incoming Request Context (`req.*`)**:
   - Evaluate `req.method`, `req.path`, `req.params.*`, `req.query.*`, `req.headers.*`, `req.body*`.
3. **Mock Server Variables**:
   - Enabled entries in `MockServerDocument.variables`.
4. **Bound Environment Non-Secret Variables**:
   - Enabled `RegularVariable` entries from the bound Clapi Environment (including `extends` parent inheritance chain).
5. **User-Defined Scriptable Dynamic Variables**:
   - Enabled `DynamicVariable` entries from the bound Environment / global scope, evaluated via `ClapiDynamicVariableEngine` with:
     - `RequestContext(url = fullIncomingUrl, method = req.method, name = matchedRouteName, headers = req.headers)`
     - Bounded timeout (`1000 ms` default) and bounded concurrency semaphore (max `4` concurrent V8 evaluations per mock server).
   - On script error or timeout, emit empty string (or `<fallback>`) and record a warning on `MockTrafficEntry` (never crash the HTTP server).
6. **Built-in Dynamic & Faker Variables** (shared with `VariableResolver` in `:core-network`):
   - Existing: `$timestamp`, `$timestampMsFromNow(offsetMs)`, `$timestampMsBeforeNow(offsetMs)`, `$isoTimestamp`, `$isoTimestampFromNowMs(offsetMs)`, `$isoTimestampBeforeNowMs(offsetMs)`, `$randomInt`, `$randomInt(min, max)`, `$guid` / `$uuid`.
   - Expanded Faker catalog:
     - `$randomBoolean` (`true` / `false`)
     - `$randomFirstName`, `$randomLastName`, `$randomFullName`
     - `$randomEmail`, `$randomUserName`
     - `$randomPrice` (e.g., `"49.99"`)
     - `$randomRecentDate`, `$randomDatePast`, `$randomDateFuture` (ISO-8601)
     - `$randomCity`, `$randomCountry`, `$randomCompanyName`, `$randomJobTitle`
     - `$randomPhoneNumber`
     - `$randomColor`, `$randomHexColor`
     - `$randomUrl`, `$randomIP`
     - `$randomLoremWord`, `$randomLoremSentence`
7. **Fallback / Unresolved**:
   - If a `| default:` fallback was supplied, emit the fallback value; otherwise leave the original `{{...}}` literal untouched (matching Clapi's `VariableResolver` behavior).

---

## 3. Non-Exfiltration Invariants

- External secret managers (AWS, Azure, GCP, Keeper, KeePassXC, HashiCorp Vault) are **never invoked** during mock request handling.
- `SecretVariable` values are **never passed** into `MockTemplateRenderer` layers.
- Raw incoming `Authorization`, `Cookie`, `Set-Cookie`, `X-Api-Key`, `X-Auth-Token`, and `Proxy-Authorization` headers remain available to local `{{req.headers.*}}` matching/templating if explicitly referenced by a route, but are **always redacted** before returning traffic logs to MCP clients.

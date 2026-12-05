# Quickstart & Validation Guide: Local HTTP Mock Servers

**Feature**: `036-http-mock-servers` | **Contracts**: [clapi-mock-v1.0.0.schema.json](contracts/clapi-mock-v1.0.0.schema.json), [mcp-mock-server-contract.md](contracts/mcp-mock-server-contract.md), [template-expression-contract.md](contracts/template-expression-contract.md)

Use these end-to-end validation scenarios after implementation to prove all 6 user stories work as specified.

---

## Prerequisites

- JDK 25 installed (`java -version`)
- Node.js / npm installed (for VitePress docs build verification)
- Run all Gradle commands via `rtk gradlew ...` (per `.github/copilot-instructions.md`)

---

## 1. Automated Verification Suite

Run the targeted module and E2E test suites:

```bash
# Core model, Faker dynamic variables, storage schema & YAML serialization, and YamlMode editor
rtk gradlew :core-model:allTests :core-network:allTests :core-storage:allTests :editor-core:desktopTest

# Mock server HTTP engine, specificity router, hot-reload, templating, traffic buffer, and concurrency
rtk gradlew :mock-server:allTests

# MCP server mock resources, tools, prompts, and zero-leakage sanitization
rtk gradlew :mcp-server:allTests

# Desktop UI sidebar, YAML editor diagnostics, traffic panel, and shutdown lifecycle
rtk gradlew :ui-shared:desktopTest :ui-desktop:desktopTest
```

**Expected**: All tests pass with zero skipped assertions or port leaks.

---

## 2. Scenario A — Local HTTP Mock Server, YAML Editing & Live Hot-Reload (US1 & US4)

1. Launch Clapi in isolated development mode:
   ```bash
   rtk gradlew :ui-desktop:runDev
   ```
2. In the Sidebar, expand **Mock Servers** and click **+ New Mock Server**.
   - **Expected**: A new mock server opens with valid starter YAML (syntax-highlighted in YAML mode) and a `Valid` badge.
3. Click **Start** in the toolbar (or sidebar) and click **Copy URL** (e.g., `http://127.0.0.1:<port>`).
4. Test routes from a terminal:
   ```bash
   curl -i http://127.0.0.1:<port>/health
   curl -i http://127.0.0.1:<port>/users/42
   curl -i -X OPTIONS http://127.0.0.1:<port>/users/42
   ```
   - **Expected**: Configured status, headers, CORS headers, and bodies are returned; each request appears immediately in the Live Traffic Log pane.
5. While the server stays **Running**, edit a route's response body or add a new route in the YAML editor and save.
   - **Expected**: Subsequent `curl` calls return the updated response within `<500ms` without restarting the server or changing ports.
6. Introduce a deliberate YAML syntax error (e.g., invalid status `999`).
   - **Expected**: Inline gutter diagnostics flag the error, and `curl` continues receiving the last known valid response.

---

## 3. Scenario B — Dynamic Templates, Faker Variables & Secret Isolation (US3)

1. Add a route `POST /users/:userId` referencing `{{req.params.userId}}`, `{{req.query.role | default: 'member'}}`, `{{req.headers.x-trace-id}}`, `{{req.body.profile.name}}`, `{{$guid}}`, `{{$randomEmail}}`, and a `secret: true` environment variable name (e.g., `{{apiSecret}}`).
2. Bind a Clapi environment containing both a regular variable and `apiSecret` (`secret: true`).
3. Send:
   ```bash
   curl -i -X POST "http://127.0.0.1:<port>/users/99" \
     -H "Content-Type: application/json" \
     -H "X-Trace-Id: trace-abc" \
     -d '{"profile":{"name":"Ada"}}'
   ```
   - **Expected**:
     - `userId` = `"99"`, `role` = `"member"`, `traceId` = `"trace-abc"`, `name` = `"Ada"`, fresh UUID and email generated on each call.
     - `apiSecret` is **never** emitted in the response; a diagnostic warning appears on the traffic entry.

---

## 4. Scenario C — MCP Agent End-to-End Workflow (US2)

1. Enable Clapi's embedded MCP Server in Settings (e.g., `http://127.0.0.1:3333/mcp`) or run via CLI stdio.
2. Execute the MCP lifecycle against `ClapiMcpServer`:
   - Read resource `clapi://mocks/schema` → verify Draft-07 schema + example YAML returned.
   - Call `clapi_upsert_mock_server` with `validateOnly: true` on invalid YAML → verify structured errors returned and no state changed.
   - Call `clapi_upsert_mock_server` with valid YAML → verify created.
   - Call `clapi_control_mock_server(action="start")` → verify `127.0.0.1` loopback URL returned.
   - Send an HTTP request to an unconfigured path with header `Authorization: Bearer super-secret-token` → receives `404`.
   - Call `clapi_get_mock_traffic(mockId=..., unmatchedOnly=true)` → verify the 404 entry is returned with `Authorization` redacted.
   - Call `clapi_patch_mock_route(action="upsert", ...)` to add the missing route.
   - Re-send the same HTTP request → receives `200` immediately.
   - Call `clapi_delete_mock_server(confirm=false)` → refused; call with `confirm=true` → stops server and deletes cleanly.

---

## 5. Scenario D — Standalone Storage & Git Synchronization (US5)

1. Configure a mock server to use **Git** storage pointing to a local bare Git test repository (shared with an existing OpenCollection collection).
2. Save the mock server, open **Git Sync**, commit and push.
   - **Expected**: `<repo>/<MockName>/mock.clapi.yaml` is committed; `collection.opencollection.yaml` remains untouched and valid OpenCollection v1.0.0.
3. Start the mock server, send 50 requests, stop the mock server, and check Git status.
   - **Expected**: Working tree is completely clean (`0` modified files).
4. Push a remote edit to `mock.clapi.yaml`, then trigger **Git Pull** in Clapi while the mock server is running.
   - **Expected**: Editor updates and running server hot-reloads the new route automatically.

---

## 6. Scenario E — Documentation Verification (US6)

```bash
cd docs && npm run docs:build
```

**Expected**:
- VitePress production build succeeds with zero broken links or Vue template interpolation errors.
- All YAML snippets in `docs/mock-servers/` pass `MockServerSchemaValidator` (covered by an automated docs-example validation test).
- In-app help link from the Mock Server toolbar opens `/mock-servers/`.

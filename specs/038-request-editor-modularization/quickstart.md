# Quickstart Validation Guide: Request Tab State & Editor Modularization

**Feature**: `038-request-editor-modularization`  
**References**: [spec.md](./spec.md) | [data-model.md](./data-model.md) | [tab-state-contract.md](./contracts/tab-state-contract.md) | [shared-editor-components-contract.md](./contracts/shared-editor-components-contract.md)

## Prerequisites

- JDK 25 installed (per `DEVELOPMENT.md`)
- Run all Gradle commands via `rtk gradlew ...` from the repository root

---

## 1. Automated Verification Suite

### Fast Compilation Check
```bash
rtk gradlew :ui-shared:compileKotlinDesktop :ui-desktop:compileKotlinDesktop
```

### Unit, State, Persistence & Localization Tests (`ui-shared`)
Verifies per-type `TabPayload` isolation, dirty tracking (including RabbitMQ & large payloads), `TabsRepository` round-trip persistence (including legacy format-2 snapshots), `I18nCompletenessTest`, and request executors:
```bash
rtk gradlew :ui-shared:desktopTest
```

### Desktop Compose UI & E2E Tests (`ui-desktop`)
Verifies all protocol editors (HTTP, gRPC, GraphQL, WebSocket, RabbitMQ, MCP, Folder, Collection, Mock Server, History Snapshot), sub-tab bars, scrollbars, and test tags:
```bash
rtk gradlew :ui-desktop:desktopTest
```

### Screenshot Regression Check (Roborazzi)
```bash
rtk gradlew :ui-desktop:verifyRoborazziDesktop
```
*(If intentional visual improvements such as unified sub-tab bars or added desktop scrollbars update golden baselines, inspect diffs carefully and update via `rtk gradlew :ui-desktop:recordRoborazziDesktop`.)*

### Full Integration & Workspace Gate
```bash
rtk gradlew :core-storage:allTests :ui-shared:desktopTest :ui-desktop:desktopTest :qa-tests:jvmTest
```

---

## 2. End-to-End Manual Validation Scenarios (`runDev`)

Launch Clapi with isolated dev storage:
```bash
rtk gradlew :ui-desktop:runDev
```

| Scenario | Steps | Expected Outcome (Maps to SC) |
|---|---|---|
| **RabbitMQ dirty tracking & persistence** | Create a RabbitMQ tab → verify Headers tab has **0** default HTTP headers → edit Host, Exchange, Queue, Routing Key, AMQP Properties, Settings, and Docs → observe dirty dot → save (`Ctrl/Cmd+S`) → restart `runDev`. | Every edit triggers dirty dot; reverting clears it; restart restores all RabbitMQ fields accurately (SC-001, SC-002). |
| **RabbitMQ Headers & Props scrolling** | Open RabbitMQ **Headers & Props** tab → add 15+ custom AMQP headers → resize split divider and scroll both AMQP Basic Properties and Custom AMQP Headers. | No crash, no collapsed table; both panes scroll smoothly with visible desktop scrollbars (SC-003, SC-004). |
| **RabbitMQ & Folder state stability** | Edit Host/Port/VHost/TLS in RabbitMQ AMQP tab and watch top broker URL bar; switch between Publish / Subscribe / RPC modes; open a Folder tab. | Broker URL syncs cleanly without cursor jumps or flicker; Subscribe mode cleanly switches away from hidden Message/Headers tabs (SC-003). |
| **Unified sub-tab bar & URL preview** | Open HTTP, gRPC, GraphQL, WebSocket, RabbitMQ, MCP, Folder, Collection tabs → narrow window width → scroll sub-tabs horizontally with mouse wheel and scrollbar → click eye icon in address bar with `{{var}}`. | All editors share identical 36dp sub-tab bar with hover, pointer hand cursor, and horizontal scrollbar; resolved-URL preview popup works across all 5 request bars (SC-004, SC-005). |
| **Unified variants, scripts & docs** | Add/rename/delete variants in WebSocket, RabbitMQ, and GraphQL (test `Escape` & `Ctrl/Cmd+S` in rename dialog); edit Pre/Post scripts and Docs across protocols. | Consistent draggable rename dialog, variable autocomplete & cursor position in scripts, unified Markdown docs editor, zero WebSocket state leakage into RabbitMQ (SC-005, SC-006). |
| **Language switch & hover ergonomics** | Switch language in Settings (`EN` → `DE` / `ES` / `FR`) and inspect refactored editors; hover interactive controls. | Localized labels update with zero untranslated placeholders; pointer hand cursor appears on all clickable controls (SC-004, SC-008). |

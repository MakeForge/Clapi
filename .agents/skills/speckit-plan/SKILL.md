---
name: "speckit-plan"
description: "Execute the implementation planning workflow using the plan template to generate design artifacts."
compatibility: "Requires spec-kit project structure with .specify/ directory"
metadata:
  author: "github-spec-kit"
  source: "templates/commands/plan.md"
---


## User Input

```text
$ARGUMENTS
```

You **MUST** consider the user input before proceeding (if not empty).

## Pre-Execution Checks

**Check for extension hooks (before planning)**:
- Check if `.specify/extensions.yml` exists in the project root.
- If it exists, read it and look for entries under the `hooks.before_plan` key
- If the YAML cannot be parsed or is invalid, do not skip silently: tell the user that `.specify/extensions.yml` could not be read (include the parser error) and that no hooks were checked, including any mandatory (`optional: false`) hooks registered there, then continue normally
- Filter out hooks where `enabled` is explicitly `false`. Treat hooks without an `enabled` field as enabled by default.
- For each remaining hook, do **not** attempt to interpret or evaluate hook `condition` expressions:
  - If the hook has no `condition` field, or it is null/empty, treat the hook as executable
  - If the hook defines a non-empty `condition`, skip the hook and leave condition evaluation to the HookExecutor implementation
- When constructing command invocations from hook command names, replace dots (`.`) with hyphens (`-`). For example, `speckit.git.commit` → `/speckit-git-commit`.
- For each executable hook, output the following based on its `optional` flag:
  - **Optional hook** (`optional: true`):
    ```
    ## Extension Hooks

    **Optional Pre-Hook**: {extension}
    Command: `/{command}`
    Description: {description}

    Prompt: {prompt}
    To execute: `/{command}`
    ```
  - **Mandatory hook** (`optional: false`):
    ```
    ## Extension Hooks

    **Automatic Pre-Hook**: {extension}
    Executing: `/{command}`
    EXECUTE_COMMAND: {command}

    Wait for the result of the hook command before proceeding to the Outline.
    ```
    After emitting the block above you MUST actually invoke the hook and wait for it to finish before continuing. Run it the same way you would run the command yourself in this agent/session (the invocation may differ from the literal `{command}` id shown above, e.g. a skills-mode agent runs it as `/skill:speckit-...` or `$speckit-...`). Emitting the block alone does not run the hook.
- If no hooks are registered or `.specify/extensions.yml` does not exist, skip silently

## Outline

1. **Setup**: Run `python3 .specify/scripts/python/setup_plan.py --json` from repo root and parse JSON for FEATURE_SPEC, IMPL_PLAN, FEATURE_DIR, BRANCH. For single quotes in args like "I'm Groot", use escape syntax: e.g 'I'\''m Groot' (or double-quote if possible: "I'm Groot").

2. **Load context**: Read FEATURE_SPEC and `.specify/memory/constitution.md`. Load IMPL_PLAN template (already copied).

3. **Execute plan workflow**: Follow the structure in IMPL_PLAN template to:
   - Fill Technical Context (mark unknowns as "NEEDS CLARIFICATION")
   - Fill Constitution Check section from constitution
   - Evaluate gates (ERROR if violations unjustified)
   - Phase 0: Generate research.md (resolve all NEEDS CLARIFICATION)
   - Phase 1: Generate data-model.md, contracts/, quickstart.md
   - Phase 1 (MCP Server Impact): Inspect `mcp-server/` (and `docs/automation/mcp-server/`) and evaluate whether existing Clapi MCP Server tools, `clapi://` resources, prompts, or `SecretSanitizer` rules must be adjusted, or whether new tools/resources/prompts are useful to add (skip for UI-only or internal changes with no MCP surface)
   - Phase 1 (Documentation Impact): Inspect `docs/.vitepress/config.mts` and evaluate whether any `docs/` pages should be updated, extended, or added (only when clearly warranted by the current docs scope — skip for minor/small changes)
   - Re-evaluate Constitution Check post-design

## Mandatory Post-Execution Hooks

**You MUST complete this section before reporting completion to the user.**

Check if `.specify/extensions.yml` exists in the project root.
- If it does not exist, or no hooks are registered under `hooks.after_plan`, skip to the Completion Report.
- If it exists, read it and look for entries under the `hooks.after_plan` key.
- If the YAML cannot be parsed or is invalid, do not skip silently: tell the user that `.specify/extensions.yml` could not be read (include the parser error) and that no hooks were checked, including any mandatory (`optional: false`) hooks registered there, then continue to the Completion Report.
- Filter out hooks where `enabled` is explicitly `false`. Treat hooks without an `enabled` field as enabled by default.
- For each remaining hook, do **not** attempt to interpret or evaluate hook `condition` expressions:
  - If the hook has no `condition` field, or it is null/empty, treat the hook as executable
  - If the hook defines a non-empty `condition`, skip the hook and leave condition evaluation to the HookExecutor implementation
- When constructing command invocations from hook command names, replace dots (`.`) with hyphens (`-`). For example, `speckit.git.commit` → `/speckit-git-commit`.
- For each executable hook, output the following based on its `optional` flag:
  - **Mandatory hook** (`optional: false`) — **You MUST emit `EXECUTE_COMMAND:` for each mandatory hook**:
    ```
    ## Extension Hooks

    **Automatic Hook**: {extension}
    Executing: `/{command}`
    EXECUTE_COMMAND: {command}
    ```
    After emitting the block above you MUST actually invoke the hook and wait for it to finish before continuing. Run it the same way you would run the command yourself in this agent/session (the invocation may differ from the literal `{command}` id shown above, e.g. a skills-mode agent runs it as `/skill:speckit-...` or `$speckit-...`). Emitting the block alone does not run the hook.
  - **Optional hook** (`optional: true`):
    ```
    ## Extension Hooks

    **Optional Hook**: {extension}
    Command: `/{command}`
    Description: {description}

    Prompt: {prompt}
    To execute: `/{command}`
    ```

## Completion Report

Command ends after Phase 1 design. Report branch, IMPL_PLAN path, and generated artifacts.

## Phases

### Phase 0: Outline & Research

1. **Extract unknowns from Technical Context** above:
   - For each NEEDS CLARIFICATION → research task
   - For each dependency → best practices task
   - For each integration → patterns task

2. **Generate and dispatch research agents**:

   ```text
   For each unknown in Technical Context:
     Task: "Research {unknown} for {feature context}"
   For each technology choice:
     Task: "Find best practices for {tech} in {domain}"
   ```

3. **Consolidate findings** in `research.md` using format:
   - Decision: [what was chosen]
   - Rationale: [why chosen]
   - Alternatives considered: [what else evaluated]

**Output**: research.md with all NEEDS CLARIFICATION resolved

### Phase 1: Design & Contracts

**Prerequisites:** `research.md` complete

1. **Extract entities from feature spec** → `data-model.md`:
   - Entity name, fields, relationships
   - Validation rules from requirements
   - State transitions if applicable

2. **Define interface contracts** (if project has external interfaces) → `/contracts/`:
   - Identify what interfaces the project exposes to users or other systems
   - Document the contract format appropriate for the project type
   - Examples: public APIs for libraries, command schemas for CLI tools, endpoints for web services, grammars for parsers, UI contracts for applications
   - Skip if project is purely internal (build scripts, one-off tools, etc.)

3. **Create quickstart validation guide** → `quickstart.md`:
   - Document runnable validation scenarios that prove the feature works end-to-end
   - Include prerequisites, setup commands, test/run commands, and expected outcomes
   - Use links or references to contracts and data model details instead of duplicating them
   - Do not include full implementation code, model/service/controller bodies, migrations, or complete test suites
   - Keep this artifact as a validation/run guide; implementation details belong in `tasks.md` and the implementation phase

4. **Evaluate MCP Server impact** → `MCP Server Impact (:mcp-server)` section in `plan.md`:
   - Inspect `mcp-server/` (and `docs/automation/mcp-server/`) to review the current `clapi_*` tools, `clapi://` resources, prompts, and `SecretSanitizer` rules
   - Decide whether this feature requires **adjusting** existing `:mcp-server` behavior or **adding** new tools, resources, or prompts:
     - **Adjust existing tools/resources/sanitization** whenever the feature adds or changes protocols, request/collection/folder fields, auth methods, variables/environments, execution/history fields, mock server schemas, import/export formats, Git sync, or other workspace capabilities exposed by `:mcp-server` (and ensure any new secret or credential fields are masked by `SecretSanitizer`)
     - **Add new tools, `clapi://` resources, or prompts** when the feature introduces a substantive capability that is genuinely useful for AI agents to inspect or automate via MCP (preserving loopback-only binding and `confirm: true` on destructive tools)
     - **Skip `:mcp-server` changes** for purely visual UI tweaks, desktop-only layout/theme changes, or internal refactors with no MCP surface — default to `None` unless relevant
   - Record the explicit decision in `plan.md` under `### MCP Server Impact (:mcp-server)`: either `None — <brief rationale>` or the exact tools/resources/prompts/sanitization changes to make (and reflect any resulting `docs/automation/mcp-server/` updates in the Documentation Impact step below)

5. **Evaluate documentation impact** → `Documentation Impact` section in `plan.md`:
   - Inspect `docs/.vitepress/config.mts` (and relevant existing pages under `docs/`) to understand the current scope and structure of the documentation site
   - Decide whether this feature genuinely warrants **updating**, **extending**, or **adding** any page in `docs/`:
     - **Update/extend existing page(s)** only when the feature changes documented behavior or adds a substantial user-facing capability that clearly belongs on an existing page (e.g., new protocol capability, auth method, secret manager, scripting API, import/export format, setting, or keyboard shortcut)
     - **Add a new page** (and register it in `docs/.vitepress/config.mts` nav/sidebar) only for a major new user-facing subsystem, protocol/request type, or workflow that fits the current `docs/` taxonomy
     - **Skip `docs/` changes** for tiny changes, minor UI tweaks/polish, bug fixes, internal refactors, or small feature additions that do not fit the current scope of `docs/` — default to no docs changes unless clearly warranted
   - Record the explicit decision in `plan.md` under `### Documentation Impact (docs/)`: either `None — <brief rationale>` or the exact `docs/` file path(s) to update/extend/add (plus `docs/.vitepress/config.mts` if adding a new page)

**Output**: data-model.md, /contracts/*, quickstart.md, updated plan.md (including MCP Server Impact and Documentation Impact)

## Key rules

- Use absolute paths for filesystem operations; use project-relative paths for references in documentation
- ERROR on gate failures or unresolved clarifications

## Done When

- [ ] Plan workflow executed and design artifacts generated
- [ ] MCP Server impact evaluated against `:mcp-server` and recorded in `plan.md`
- [ ] Documentation impact evaluated against current `docs/` scope and recorded in `plan.md`
- [ ] Extension hooks dispatched or skipped according to the rules in Mandatory Post-Execution Hooks above
- [ ] Completion reported to user with branch, plan path, and generated artifacts

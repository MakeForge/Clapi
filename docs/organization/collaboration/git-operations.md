---
title: In-App Git Operations
description: Using the Git Sync dialog, reviewing dirty status, committing, pushing, and pulling in Clapi.
---

# In-App Git Operations

<p class="badges">
  <span class="badge badge-protocol">Collaboration</span>
</p>

## Overview

Clapi includes a simple integrated Git UI, allowing you to perform essential version control operations without switching back and forth between terminal windows.

## Sidebar Git Status Indicator

<ThemedScreenshot
  light="/generated/screenshots/GitSyncPreviewsKt.SidebarGitStatusIndicatorPreviewLight.W260dp_H36dp.png"
  dark="/generated/screenshots/GitSyncPreviewsKt.SidebarGitStatusIndicatorPreviewDark.W260dp_H36dp.png"
  alt="Clapi Sidebar Git Status Indicator (Modified State)"
  :crop="false"
  :expandable="false"
  max-width="260px"
/>

When an active collection is linked to a Git repository:
- The sidebar displays a branch pill (e.g. `main` or `feature/user-api`).
- **Status Badges**:
  - `Clean`: All local modifications are committed.
  - `Modified`: Changes are detected in requests, folders, or proto files.
  - `Ahead / Behind`: Indicates unpushed local commits or incoming remote commits.
- Click the status indicator to open the **Git Sync Dialog**.

## In-App Git Sync Dialog

<ThemedScreenshot
  light="/generated/screenshots/GitSyncPreviewsKt.GitSyncDialogPreviewLight.W620dp_H520dp.png"
  dark="/generated/screenshots/GitSyncPreviewsKt.GitSyncDialogPreviewDark.W620dp_H520dp.png"
  alt="Clapi In-App Git Sync Dialog"
  :crop="false"
  max-width="620px"
/>

1. **Changed Files Review & File Diff**: Inspect modified requests, newly added endpoints, and changed `.proto` definitions. Click the **View diff** icon on any changed file to open a read-only unified diff viewer.
2. **Pending Local Commits**: After committing locally, both the sidebar Git indicator (`↑N`) and the Git Sync dialog display how many local commits are ready to push.
3. **Commit Message**: Enter a descriptive commit message (e.g. `feat(users): add user profile endpoint`).
4. **Commit**: Commits changes locally to the active Git branch.
5. **Push**: Pushes local commits to the upstream remote repository.
6. **Pull**: Fetches and merges incoming changes from teammates, automatically discovering added or deleted collections, mock servers, and environments in the repository.

---
title: Importing Specifications
description: Importing OpenAPI v3+, OpenCollection, Postman, and Insomnia files into Clapi.
---

# Importing Specifications

<p class="badges">
  <span class="badge badge-protocol">Import / Export</span>
</p>

## Overview

Clapi provides a streamlined import dialog to bring existing API specifications and collections from other tools into your workspace without manual data re-entry.

## Supported Import Formats

| Format | Extensions | Capabilities & Notes |
|---|---|---|
| **OpenAPI v3.0 / v3.1** | `.json`, `.yaml`, `.yml` | Full endpoint extraction, parameter mapping, JSON schemas, server variables, and tag-based folder grouping. *(Note: Swagger 2.0 specs are rejected with an upgrade notification).* |
| **OpenCollection** | `.yaml`, `.yml`, `.json` | Native lossless format preserving nested folders, all protocols, scripts, and variables. |
| **Postman Collections** | `.json` (v2.1) | Imports requests, nested folders, pre-request scripts, test assertions, and environment variables. |
| **Insomnia Workspaces** | `.json` (v4/v5) | Imports workspace trees, environments, and HTTP/GraphQL requests. |

## Import Workflow

<ThemedScreenshot
  light="/generated/screenshots/ImportSpecificationDialogPreviewsKt.ImportSpecificationDialogPreviewLight.W640dp_H560dp.png"
  dark="/generated/screenshots/ImportSpecificationDialogPreviewsKt.ImportSpecificationDialogPreviewDark.W640dp_H560dp.png"
  alt="Clapi Import Specification Dialog"
  :crop="false"
  max-width="640px"
/>

1. Click the **Import** button in the sidebar (or press `⌘ + O` / `Ctrl + O`).
2. Select your input method:
   - **File Import**: Drag and drop `.json` or `.yaml` files into the dropzone or click **Choose Files**.
   - **Clipboard Import**: Switch to the **Clipboard** tab and click **Scan** to import raw specification text copied to your clipboard.
   - **URL Import**: Switch to the **URL** tab, enter an `http://` or `https://` specification URL, and click **Download & Scan** (or press `Enter`) to fetch and parse the remote specification using your configured network/proxy settings.
3. Review the parsed folders and environments in the summary preview.
4. Click **Import** to add the selected items to your workspace.

---
title: Application Settings & Configuration
description: Configuring visual themes, font sizes, HTTP proxies, and SSL/TLS verification in Clapi.
---

# Application Settings & Configuration

<p class="badges">
  <span class="badge badge-protocol">Preferences</span>
</p>

## Overview

<ThemedScreenshot
  light="/generated/screenshots/SettingsDialogPreviewsKt.SettingsDialogPreviewLight.W760dp_H640dp.png"
  dark="/generated/screenshots/SettingsDialogPreviewsKt.SettingsDialogPreviewDark.W760dp_H640dp.png"
  alt="Clapi Application Settings & Preferences"
  :crop="false"
  max-width="760px"
/>

Access the settings modal by clicking the gear icon in the top toolbar or pressing `⌘ + ,` / `Ctrl + ,`.

## Configuration Tabs

### 1. General & Appearance
- **Theme**: Select between **System Default**, **Material 3 Light**, or **Material 3 Dark**.
- **Editor Font**: Choose your preferred monospace coding font (e.g. JetBrains Mono, Fira Code, Source Code Pro).
- **Font Size & Ligatures**: Customize editor font size and toggle font ligatures.
- **Snackbar Auto-Dismiss Duration**: Configure how long bottom-right action snackbars (with **Undo** for deleting, moving, or renaming items) stay visible before auto-dismissing (default: `5` seconds, valid range: `1–60` seconds).

### 2. Network & Proxy
- **System Proxy**: Automatically detect OS proxy settings.
- **Custom HTTP/HTTPS/SOCKS5 Proxy**: Specify host, port, username, and password for corporate proxies.
- **Connection Timeout**: Custom connection and socket read timeouts (default: 30 seconds).

### 3. SSL / TLS Certificates
- **Validate SSL Certificates**: Toggle strict certificate checking (useful when testing against self-signed local services).
- **Custom CA Certificates**: Add custom root Certificate Authority `.pem` or `.crt` files.

### 4. Data & Request Execution History
- **Live Footprint Summary**: Displays current retained entry count, resident memory usage, and local disk footprint.
- **Capture Response Bodies**: Toggle whether bounded text response bodies are stored alongside execution metadata (default: enabled).
- **Retention Limits**: Configure **Max total history entries** (`50–5,000`, default `500`), **Max entries per request** (`5–500`, default `50`), **Max stored body size** (`16–4,096 KB`, default `256 KB`), **Max memory budget** (`5–256 MB`, default `25 MB`), and **Max local disk storage** (`10–1,024 MB`, default `100 MB`).
- **Clear History & Logs**: Immediately reclaim memory and local disk space by clearing execution history or console logs. See [Request Execution History](/organization/workspace/execution-history) for eviction and secret-redaction details.

---
title: Installation & Setup
description: How to download, install, and run Clapi on macOS, Linux, and Windows.
---

# Installation & Setup

<p class="badges">
  <span class="badge badge-protocol">Windows</span>
  <span class="badge badge-protocol">Linux</span>
  <span class="badge badge-protocol">macOS</span>
</p>

## Installation by Platform

### Windows (`x64`)

#### WinGet / Microsoft Store (Recommended)

Install Clapi from the Microsoft Store via WinGet (or open [Clapi on the Microsoft Store](https://apps.microsoft.com/detail/9N7ZLTZR3Z0Z)):

<InstallCommand target="windows" />

Updates are delivered automatically through the Microsoft Store, or you can upgrade anytime via WinGet:

```shell
winget upgrade --name Clapi --exact --source msstore
```

#### Manual `.exe` Installer

Download and run the latest NSIS installer, then follow the setup wizard:

<InstallCommand target="windows-exe" />

### Linux (`amd64` / `x86_64`)

#### Debian / Ubuntu / Linux Mint (`.deb`)

<InstallCommand target="linux-deb" />

#### Fedora / RHEL / openSUSE (`.rpm`)

<InstallCommand target="linux-rpm" />

### macOS (Apple Silicon `arm64`)

#### Homebrew (Recommended)

Install Clapi from the official MakeForge Homebrew tap (or use the direct `.dmg` download link below):

<InstallCommand target="macos" />

Upgrade to new releases anytime with:

```bash
brew upgrade --cask clapi
```

#### Manual `.dmg` Download

Download and open the latest `.dmg` from Terminal, then drag **Clapi** into `/Applications`:

<InstallCommand target="macos-dmg" />

::: tip macOS First Launch Note
Clapi is distributed without a paid Apple Developer certificate, so macOS Gatekeeper will warn you on first launch. To allow it, run:

```bash
xattr -dr com.apple.quarantine /Applications/Clapi.app
```

Alternatively, attempt to launch Clapi once and allow it under **System Settings → Privacy & Security → Open Anyway**.
:::

## Standalone Fat JAR (Linux `x86_64`)

If you prefer running Clapi with a system JVM on Linux `x86_64` (requires **JDK 25+**):

<InstallCommand target="linux-jar" />


## System Requirements

| Operating System | Architecture | Minimum |
|---|---|---|
| **macOS** | Apple Silicon (`arm64` — M1/M2/M3/M4) | macOS 12 (Monterey) |
| **Linux** | `x86_64` / `amd64` | Ubuntu 20.04+, Fedora 38+, openSUSE, Debian |
| **Windows** | `x64` | Windows 10 |

Clapi ships as a self-contained desktop application with its own bundled runtime — **no external JDK or JRE installation is required** when installing via Microsoft Store / WinGet or the native installers (`.exe`, `.dmg`, `.deb`, or `.rpm`).

## Release Artifacts

| Platform | Architecture | Format | Filename / Store ID |
|---|---|---|---|
| **Windows (Microsoft Store / WinGet)** | `x64` | MSIX (Microsoft Store) | `9N7ZLTZR3Z0Z` ([Microsoft Store](https://apps.microsoft.com/detail/9N7ZLTZR3Z0Z)) |
| **Windows (Direct)** | `x64` | NSIS Installer (`.exe`) | `Clapi-<version>-windows-x64.exe` |
| **macOS** | Apple Silicon (`arm64`) | Disk Image (`.dmg`) | `Clapi-<version>-macos-arm64.dmg` |
| **Linux (Debian / Ubuntu)** | `amd64` | Debian Package (`.deb`) | `Clapi-<version>-linux-amd64.deb` |
| **Linux (Fedora / RHEL / openSUSE)** | `x86_64` | RPM Package (`.rpm`) | `Clapi-<version>-linux-x86_64.rpm` |
| **Linux (Standalone JAR)** | `x86_64` | Runnable Fat JAR (`.jar`) | `Clapi-<version>-linux-x86_64.jar` |

All GitHub release artifacts are published on [GitHub Releases](https://github.com/MakeForge/Clapi-Desktop/releases/latest). The commands above automatically resolve to the latest published version.

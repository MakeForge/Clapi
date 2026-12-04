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

## System Requirements

| Operating System | Architecture | Minimum |
|---|---|---|
| **macOS** | Apple Silicon (`arm64` — M1/M2/M3/M4) | macOS 12 (Monterey) |
| **Linux** | `x86_64` / `amd64` | Ubuntu 20.04+, Fedora 38+, openSUSE, Debian |
| **Windows** | `x64` | Windows 10 |

Clapi ships as a self-contained desktop application with its own bundled runtime — **no external JDK or JRE installation is required** when using the native installers (`.exe`, `.dmg`, `.deb`, or `.rpm`).

## Release Artifacts

| Platform | Architecture | Format | Filename |
|---|---|---|---|
| **Windows** | `x64` | NSIS Installer (`.exe`) | `Clapi-<version>-windows-x64.exe` |
| **macOS** | Apple Silicon (`arm64`) | Disk Image (`.dmg`) | `Clapi-<version>-macos-arm64.dmg` |
| **Linux (Debian / Ubuntu)** | `amd64` | Debian Package (`.deb`) | `Clapi-<version>-linux-amd64.deb` |
| **Linux (Fedora / RHEL / openSUSE)** | `x86_64` | RPM Package (`.rpm`) | `Clapi-<version>-linux-x86_64.rpm` |
| **Linux (Standalone JAR)** | `x86_64` | Runnable Fat JAR (`.jar`) | `Clapi-<version>-linux-x86_64.jar` |

All release artifacts are published on [GitHub Releases](https://github.com/MakeForge/Clapi/releases/latest).

## Installation by Platform

### Windows (`x64`)
1. Download `Clapi-<version>-windows-x64.exe` from [GitHub Releases](https://github.com/MakeForge/Clapi/releases/latest).
2. Run the NSIS setup wizard and choose your installation directory and shortcuts.
3. Launch **Clapi** from the Start Menu or Desktop shortcut.

### Linux (`amd64` / `x86_64`)
Download the native package matching your distribution from [GitHub Releases](https://github.com/MakeForge/Clapi/releases/latest):

#### Debian / Ubuntu / Linux Mint (`.deb`)
```bash
sudo apt install ./Clapi-<version>-linux-amd64.deb
```
*(Alternatively: `sudo dpkg -i Clapi-<version>-linux-amd64.deb && sudo apt-get install -f`)*

#### Fedora / RHEL / openSUSE (`.rpm`)
```bash
sudo dnf install ./Clapi-<version>-linux-x86_64.rpm
```
*(Alternatively: `sudo rpm -i Clapi-<version>-linux-x86_64.rpm`)*

### macOS (Apple Silicon `arm64`)
1. Download `Clapi-<version>-macos-arm64.dmg` from [GitHub Releases](https://github.com/MakeForge/Clapi/releases/latest).
2. Open the `.dmg` file and drag **Clapi** into your `/Applications` directory.
3. Launch Clapi from Spotlight (`⌘ + Space`) or Finder.

::: tip macOS First Launch Note
If macOS reports that the app cannot be opened because Apple cannot check it for malicious software, right-click **Clapi** in `/Applications` → **Open** → **Open**, or allow it under **System Settings → Privacy & Security → Open Anyway**.
:::

## Standalone Fat JAR (Linux `x86_64`)

If you prefer running Clapi with a system JVM on Linux `x86_64` (requires **JDK 25+**):

```bash
java -jar Clapi-<version>-linux-x86_64.jar
```

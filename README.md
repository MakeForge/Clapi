<!-- Modified by MakeForge (2026) -->
<h1 align="center">
  <img src="ui-desktop/src/desktopMain/resources/icons/clapi-icon-128.png" alt="Clapi" width="100" />
  <br/>
  <a href="https://makeforge.github.io/Clapi-Desktop/" target="_blank">Clapi</a>
  <br/>
  <a href="https://makeforge.github.io/Clapi-Desktop/protocols/http/" title="HTTP / REST"><picture><source media="(prefers-color-scheme: dark)" srcset="docs/public/icons/request-types/http-light.svg" /><img src="docs/public/icons/request-types/http.svg" alt="HTTP / REST" width="32" height="32" /></picture></a>
  &nbsp;&nbsp;
  <a href="https://makeforge.github.io/Clapi-Desktop/protocols/graphql/" title="GraphQL"><img src="docs/public/icons/request-types/graphql.svg" alt="GraphQL" width="32" height="32" /></a>
  &nbsp;&nbsp;
  <a href="https://makeforge.github.io/Clapi-Desktop/protocols/websocket/" title="WebSocket"><picture><source media="(prefers-color-scheme: dark)" srcset="docs/public/icons/request-types/websocket-light.svg" /><img src="docs/public/icons/request-types/websocket.svg" alt="WebSocket" width="32" height="32" /></picture></a>
  &nbsp;&nbsp;
  <a href="https://makeforge.github.io/Clapi-Desktop/protocols/grpc/" title="gRPC"><img src="docs/public/icons/request-types/grpc.svg" alt="gRPC" width="44" /></a>
  &nbsp;&nbsp;
  <a href="https://makeforge.github.io/Clapi-Desktop/protocols/rabbitmq/" title="RabbitMQ (AMQP)"><img src="docs/public/icons/request-types/rabbitmq.svg" alt="RabbitMQ (AMQP)" width="32" height="32" /></a>
  &nbsp;&nbsp;
  <a href="https://makeforge.github.io/Clapi-Desktop/protocols/mcp/" title="Model Context Protocol (MCP)"><picture><source media="(prefers-color-scheme: dark)" srcset="docs/public/icons/request-types/mcp-server-light.svg" /><img src="docs/public/icons/request-types/mcp-server.svg" alt="Model Context Protocol (MCP)" width="32" height="32" /></picture></a>
  &nbsp;&nbsp;
  <a href="https://makeforge.github.io/Clapi-Desktop/protocols/realtime/" title="Server-Sent Events (SSE)"><picture><source media="(prefers-color-scheme: dark)" srcset="docs/public/icons/request-types/sse-light.svg" /><img src="docs/public/icons/request-types/sse.svg" alt="Server-Sent Events (SSE)" width="32" height="32" /></picture></a>
  <br/>
  <a href="https://makeforge.github.io/Clapi-Desktop"><img src="https://img.shields.io/badge/-Documentation-3A7BD5?style=for-the-badge" alt="Official Documentation" /></a>
  <a href="https://github.com/MakeForge/Clapi-Desktop/releases/latest"><img src="https://img.shields.io/badge/-Latest%20Release-1E335E?style=for-the-badge" alt="Download Latest Release" /></a>
  <br/>
</h1>

<p align="center">
  <strong>The Bullshit-Free API Client</strong><br/>
<p align="center">
  Open-Source multi-protocol (HTTP, GraphQL, WebSocket, gRPC, RabbitMQ, MCP, SSE) Desktop API development tool with zero telemetry or cloud lock-in, extensive Secret Manager support, Git-native sync, Mock Servers, built-in MCP Server for Windows, Linux, macOS for free.
</p>

<p align="center">
  <a href="LICENSE"><img src="https://img.shields.io/badge/license-Apache%202.0-blue.svg" alt="License" /></a>
  <img src="https://img.shields.io/badge/platform-macOS%20%7C%20Linux%20%7C%20Windows-lightgrey.svg" alt="Platform" />
  <a href="https://github.com/MakeForge/Clapi-Desktop/actions"><img src="https://github.com/MakeForge/Clapi-Desktop/actions/workflows/release.yml/badge.svg" alt="Build" /></a>
</p>

---

<p align="center">
  <img src="docs/public/generated/screenshots/MainScreenHttpPreviewDark-styled.png" alt="Clapi — dark theme" width="100%" />
</p>


## Quick Start

Clapi ships as a self-contained desktop application (based on Compose Multiplatform backed by rust-based [Nucleus Tao Backend](https://github.com/NucleusFramework/Nucleus)) with native installers. Download the latest release from [GitHub Releases](https://github.com/MakeForge/Clapi-Desktop/releases/latest) or view the full [Installation Guide](https://makeforge.github.io/Clapi-Desktop/quickstart/installation).

### Windows (`x64`)

- **WinGet / Microsoft Store (Recommended)**:
  ```powershell
  winget install --name Clapi --exact --source msstore
  ```
  Or install directly from the [Microsoft Store](https://apps.microsoft.com/detail/9N7ZLTZR3Z0Z). Updates are delivered automatically via the Microsoft Store (or with `winget upgrade --name Clapi --exact --source msstore`).
- **Manual `.exe` Installer**:
  1. Download `Clapi-<version>-windows-x64.exe` from [GitHub Releases](https://github.com/MakeForge/Clapi-Desktop/releases/latest).
  2. Run the installer and follow the setup wizard.

### Linux (`amd64` / `x86_64`)

Download the native package matching your distribution from [GitHub Releases](https://github.com/MakeForge/Clapi-Desktop/releases/latest):

- **Debian / Ubuntu / Linux Mint (`.deb`)**:
  ```bash
  sudo apt install ./Clapi-<version>-linux-amd64.deb
  ```
- **Fedora / RHEL / openSUSE (`.rpm`)**:
  ```bash
  sudo dnf install ./Clapi-<version>-linux-x86_64.rpm
  ```

### macOS (Apple Silicon `arm64`)

- **Homebrew (Recommended)**:
  ```bash
  brew install --cask makeforge/tap/clapi
  ```
  Upgrade later with `brew upgrade --cask clapi`.
- **Manual `.dmg` Download**:
  1. Download `Clapi-<version>-macos-arm64.dmg` from [GitHub Releases](https://github.com/MakeForge/Clapi-Desktop/releases/latest).
  2. Open the `.dmg` file and drag **Clapi** into `/Applications`.
  3. Launch Clapi from Spotlight (`⌘ + Space`) or Finder.

> **macOS First Launch Note:** Clapi is not signed with a paid Apple Developer certificate, so macOS Gatekeeper will warn you on first launch. Run `xattr -dr com.apple.quarantine /Applications/Clapi.app`, or go to **System Settings → Privacy & Security → Open Anyway** after attempting to launch.

For system requirements, standalone Fat JAR instructions (`Clapi-<version>-linux-x86_64.jar`, JDK 25+), and full setup details, see the [Installation Guide](https://makeforge.github.io/Clapi-Desktop/quickstart/installation).

---

## Continuous Integration

Clapi uses [GitHub Actions](https://github.com/features/actions) for CI. Push to `main` runs the quality gate; tags matching `v*` run the full desktop, network, web, and QA test gate, then build and publish a GitHub Release.

See the workflow: [`.github/workflows/release.yml`](https://github.com/MakeForge/Clapi-Desktop/actions)

## License

Apache 2.0 — see [LICENSE](LICENSE) and [NOTICE](NOTICE).

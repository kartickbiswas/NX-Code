<div align="center">
  <img src="app/src/main/ic_launcher-playstore.png" alt="NX Code" width="128" />

  # NX Code

  **A professional, local-first development environment built for Android.**

  [![Android](https://img.shields.io/badge/Platform-Android-3DDC84?logo=android&logoColor=white)](https://developer.android.com/)
  [![Java](https://img.shields.io/badge/Language-Java%2017-ED8B00?logo=openjdk&logoColor=white)](https://www.java.com/)
  [![API](https://img.shields.io/badge/API-26%2B-2F80ED)](https://developer.android.com/studio/releases/platforms)
  [![License](https://img.shields.io/badge/License-Apache%202.0-667085)](LICENSE.md)
  [![GitHub](https://img.shields.io/github/stars/kartickbiswas/NX-Code?style=social)](https://github.com/kartickbiswas/NX-Code)

  Project management, file editing, terminal access, preview, plugins, and AI-assisted workflows in a mobile-first IDE.

  [![CI](https://github.com/kartickbiswas/NX-Code/actions/workflows/ci.yml/badge.svg)](https://github.com/kartickbiswas/NX-Code/actions/workflows/ci.yml)

  [Features](#core-features) · [Quick Start](#quick-start) · [Documentation](docs/README.md) · [Architecture](#architecture) · [Contributing](CONTRIBUTING.md) · [Security](SECURITY.md)
</div>

---

## Why NX Code

NX Code is designed around one principle: **the core development workspace should work locally, without an account or mandatory cloud service**.

It combines the controls developers expect from an IDE with the interaction model of a modern Android application. Storage is user-selected, workspaces persist independently of project folders, and optional integrations remain isolated from core functionality.

## Core Features

| Area | Capabilities |
| --- | --- |
| **Workspaces** | Room-backed registry, stable IDs, project metadata, missing/offline recovery |
| **Storage** | Android SAF, persisted URI permissions, configurable storage roots |
| **Explorer** | Create, rename, move, copy, delete, refresh, and open project files |
| **Editor** | Multi-tab editing, unsaved state, undo/redo, find/replace, diagnostics, mobile toolbar |
| **Terminal** | Session switching, command input, output, clear, and process lifecycle |
| **Preview** | Project-aware web preview and browser controls |
| **Plugins** | Versioned APIs, lifecycle management, permissions, themes, commands, and project types |
| **AI** | Separate assistant and agent workflows with explicit permission boundaries |

## Technology

```text
Android Views + XML
Java 17
MVVM + Repository
Room
Android Navigation Component
Material Components
Storage Access Framework
Gradle
```

## Requirements

| Tool | Requirement |
| --- | --- |
| Android Studio | Current stable release recommended |
| JDK | Java 17 |
| Android SDK | API 37 |
| Target device | Android 8.0 / API 26 or newer |
| Build system | Gradle wrapper included |

## Quick Start

### 1. Clone and open

```bash
git clone https://github.com/kartickbiswas/NX-Code.git
cd NX-Code
```

Open the repository in Android Studio and set the project JDK to Java 17.

### 2. Configure Firebase if needed

Firebase integrations are optional. For local development, copy the example configuration:

```bash
cp app/google-services.json.example app/google-services.json
```

Replace it with your own Firebase configuration if you enable cloud integrations.

> Never commit private signing keys, Firebase service credentials, access tokens, or environment secrets.

### 3. Build

```bash
./gradlew assembleDebug
```

Run the `app` configuration on an API 26+ emulator or physical device.

## Verification

```bash
# Unit tests
./gradlew testDebugUnitTest

# Android lint
./gradlew lintDebug

# Debug APK
./gradlew assembleDebug
```

The repository includes a [.github/workflows/ci.yml](.github/workflows/ci.yml) workflow for unit tests, Android lint, and debug assembly.

## Project Structure

```text
app/
├── src/main/java/        Application and feature implementation
├── src/main/res/         Views, resources, themes, and icons
└── src/test/             JVM unit tests

docs/
├── architecture/         Subsystem architecture
└── decisions/            Architecture decision records

.github/                  CI and repository templates
gradle/                   Dependency catalog and wrapper configuration
```

## Architecture

```mermaid
flowchart TD
    A[Activity] --> B[Fragment]
    B --> C[ViewModel]
    C --> D[Repository]
    D --> E[Data source]
    E --> F[Room database]
    E --> G[Storage Access Framework]
```

Core components remain independent from the plugin platform. Plugins interact through versioned APIs and `PluginContext`, with explicit lifecycle and permission boundaries.

See the [architecture overview](docs/architecture/overview.md) for subsystem details.

## Documentation

| Guide | Description |
| --- | --- |
| [Documentation index](docs/README.md) | Start here for repository documentation |
| [Workspace model](docs/architecture/workspace.md) | Workspace registry and lifecycle |
| [Storage architecture](docs/architecture/storage.md) | SAF and persisted permissions |
| [Editor architecture](docs/architecture/editor.md) | Tabs, documents, and editor state |
| [Plugin core](docs/architecture/plugin-core.md) | Plugin discovery and extension APIs |
| [AI architecture](docs/architecture/ai-core.md) | Assistant and agent boundaries |
| [Architecture decisions](docs/decisions/README.md) | Recorded technical decisions |

## Contributing

Contributions are welcome. Before submitting a change:

1. Read [CONTRIBUTING.md](CONTRIBUTING.md).
2. Review [AGENTS.md](AGENTS.md) for project-specific constraints.
3. Keep changes focused and preserve local-first behavior.
4. Add or update tests for behavioral changes.
5. Run the relevant unit, lint, and build checks.

## Security

Please report suspected vulnerabilities privately through [SECURITY.md](SECURITY.md). Do not disclose private paths, credentials, proof of exploitation, or sensitive details in public issues.

## License

NX Code is licensed under the [Apache License 2.0](LICENSE.md).

Third-party components, source attributions, and dependency licenses are documented in [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).

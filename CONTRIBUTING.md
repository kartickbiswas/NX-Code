# Contributing to NX Code

Thank you for contributing to NX Code.

## Before You Start

- Read [AGENTS.md](AGENTS.md) for project-specific architecture rules.
- Review [open issues](https://github.com/kartickbiswas/NX-Code/issues) and [pull requests](https://github.com/kartickbiswas/NX-Code/pulls).
- Keep pull requests focused and scoped to one concern.
- Do not commit machine-specific paths, credentials, signing keys, or build outputs.

## Getting the Source

```bash
git clone https://github.com/kartickbiswas/NX-Code.git
cd NX-Code
```

## Development Setup

1. Install JDK 17 and Android Studio.
2. Install Android SDK Platform 37.
3. Open the repository and allow Gradle sync.
4. Run the `app` module on an API 26+ emulator or physical device.

## Validation

Run the smallest relevant test suite first, then validate the build:

```bash
./gradlew testDebugUnitTest
./gradlew lintDebug
./gradlew assembleDebug
```

For changes to storage, workspaces, plugins, or editor state, include targeted tests that cover the affected behavior and recovery paths.

## Pull Requests

A useful pull request includes:

- A concise problem statement
- The implementation approach
- Tests performed
- Known limitations or follow-up work
- Screenshots for visible UI changes
- No unrelated formatting or refactoring

## Code Expectations

- Android Views and XML
- Java 17
- MVVM and repository boundaries
- Resource-based strings, colors, dimensions, themes, and styles
- Explicit and recoverable error handling
- Small, named classes and interfaces at subsystem boundaries
- No raw filesystem paths or core plugin bypasses

# NX Code Documentation

Welcome to the NX Code developer documentation.

The source is hosted at
[github.com/kartickbiswas/NX-Code](https://github.com/kartickbiswas/NX-Code).

## System Architecture

- [Architecture overview](architecture/overview.md)
- [Workspace registry](architecture/workspace.md)
- [Storage and SAF](architecture/storage.md)
- [File and editor systems](architecture/editor.md)
- [Plugin core](architecture/plugin-core.md)
- [AI core](architecture/ai-core.md)
- [AI context](architecture/ai-context.md)
- [AI agent](architecture/ai-agent.md)
- [Local AI provider](architecture/local-ai-provider.md)

## Project Decisions

- [Architecture Decision Records](decisions/README.md)

## Development

- [Contributing](../CONTRIBUTING.md)
- [Security policy](../SECURITY.md)
- [Third-party notices](../THIRD_PARTY_NOTICES.md)

## Local-First Principles

NX Code core features must remain useful without an account or external AI service. Persistent workspace state is application-owned, project files use the Storage Access Framework, and external integrations are optional capabilities.

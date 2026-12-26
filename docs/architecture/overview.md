# Architecture Overview

NX Code follows a layered MVVM architecture with repository boundaries and Android Views.

```text
Activity
  -> Fragment
  -> ViewModel
  -> Repository
  -> Data source / Room / Storage
```

## Core Boundaries

- **UI:** Android Activities and Fragments
- **State:** Android ViewModels
- **Data:** Repositories
- **Persistence:** Room and user-selected Storage Access Framework roots
- **IDE systems:** File explorer, editor, terminal, preview, and AI subsystems
- **Extension platform:** Plugin APIs, registry, lifecycle, permissions, and extension points

## Design Rules

- Keep core functionality independent of plugins.
- Keep database and filesystem logic out of Activities and Fragments.
- Use content `content://` URIs for project storage.
- Keep plugin access behind `PluginContext` and versioned APIs.
- Handle missing storage, revoked permissions, and unavailable plugins explicitly.
- Preserve behavior across light and dark themes.

## Subsystem Documentation

- [Workspace registry](workspace.md)
- [Storage](storage.md)
- [Editor](editor.md)
- [Plugin core](plugin-core.md)
- [AI core](ai-core.md)

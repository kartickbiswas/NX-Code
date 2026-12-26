# NX Code — Project Master Specification


## 1. Project Identity


Project name: NX Code


NX Code is a professional local-first mobile development environment for Android.


The goal is to provide developers with a serious coding workspace on a smartphone, combining:


- Project management
- File explorer
- Code editor
- Terminal
- Web preview
- AI assistant
- AI coding agent
- Plugin/extension platform
- Project Store / Explore
- Project settings
- Global settings


NX Code should feel like a mobile IDE, not a generic chatbot and not a file manager.


---

# 2. Technology Stack


Platform:
- Android


Language:
- Java
- Java language level: 17


UI:
- Android Views
- XML layouts


Architecture:
- MVVM
- Repository pattern
- Local-first architecture


Storage:
- Android Storage Access Framework (SAF)
- content:// URIs
- Persisted URI permissions


Database:
- Room


Navigation:
- Android Navigation Component


UI:
- Material Components
- Reusable XML components
- Resource-based dimensions/colors/styles


Minimum Android version:
- API 26


Compile SDK:
- API 37


Target SDK:
- API 37


Do not migrate the project to Kotlin or Jetpack Compose unless explicitly requested.


---

# 3. Core Product Principle


NX Code must work locally.


Do not make authentication, registration, cloud storage, or an external AI API mandatory for the application to function.


The application must remain useful without an account.


Cloud and AI integrations are optional capabilities.


---

# 4. Core Features vs Plugins


The following are CORE features.


They must NOT depend on the plugin system:


1. Project management
2. Workspace registry
3. File explorer
4. Code editor
5. Terminal
6. Storage / SAF
7. Navigation
8. Basic project creation
9. Project settings
10. Global settings
11. Core UI framework


If a plugin is disabled, these features must continue working.


Plugins are for extending NX Code.


Examples of plugin functionality:


- Additional languages
- Themes
- Project types
- Commands
- Editor extensions
- AI providers/integrations
- Preview extensions
- Development tools


---

# 5. Startup Flow


First launch:


Splash
↓
Storage Setup
↓
User selects storage folder
↓
NX Code creates/reuses the NX Code root folder
↓
Projects Home


Do NOT add:


- Mandatory login
- Mandatory registration
- Onboarding carousel


unless explicitly requested.


Storage configuration should persist across application restarts.


If storage permission is revoked, NX Code must detect this and show the storage setup/recovery state.


---

# 6. Storage Architecture


Use Android Storage Access Framework.


Use:


ACTION_OPEN_DOCUMENT_TREE


Required behavior:


- Request READ permission
- Request WRITE permission where supported
- Request persistable URI permission
- Store the selected content:// URI
- Reuse the permission after restart
- Detect revoked permissions
- Allow changing the storage folder
- Never depend on raw filesystem paths


The NX Code root folder should be:


NX Code/


If it already exists, reuse it.


Do not create duplicate NX Code folders.


---

# 7. Workspace Architecture


A workspace is NOT simply a folder.


A workspace is a persistent application-level record.


Use Room to maintain the workspace registry.


Every created workspace must have:


- Workspace number
- Stable unique workspace ID
- Name
- Optional description
- Project/development type
- Project type/plugin ID where applicable
- Root content:// URI
- Configuration/settings
- Created timestamp
- Updated timestamp
- Last opened timestamp
- Current status


Example statuses:


ACTIVE
MISSING
OFFLINE
INVALID


If the user deletes the workspace folder externally:


DO NOT delete the workspace record.


Instead show the workspace in Home with an appropriate missing/offline state.


Do NOT scan every folder inside the NX Code directory and automatically treat it as a workspace.


Only explicitly registered workspaces are workspaces.


---

# 8. Workspace Creation


Create Workspace must support:


Required:
- Project name


Optional:
- Description


Required:
- Development/project type


The project type determines additional configuration fields.


Examples:


Android App:
- Application name
- Package name
- Minimum SDK
- Target SDK
- Language
- Build configuration


Website:
- Project name
- Framework
- Language
- Package manager
- Entry file


Other project types can define their own configuration.


The UI must dynamically show project-type-specific configuration.


Every workspace receives:


- Human-readable workspace number
- Stable unique ID
- Persistent configuration


---

# 9. Project Home


Home must show actual registered workspaces.


Each workspace card/list item should support:


- Open
- Rename
- Edit description
- Settings
- Project information
- Clone
- Export
- Delete/unregister
- Recover missing workspace where possible


A missing workspace should remain visible.


Home must not treat arbitrary folders as projects.


---

# 10. IDE Workspace


The main IDE workspace contains:


- Project/file explorer
- Editor
- Tabs
- Terminal
- Preview
- AI tools


The editor, explorer and terminal are core systems.


Do not turn them into plugins.


---

# 11. File Explorer


The explorer must operate through the Storage abstraction.


It should support:


- Files
- Directories
- Create file
- Create folder
- Rename
- Delete
- Copy
- Move
- Refresh
- Open in editor


Do not expose raw filesystem paths as the primary abstraction.


Use content:// URIs.


---

# 12. Code Editor


The code editor is a CORE component.


Required capabilities:


- Multiple tabs
- Open files
- Close tabs
- Unsaved state
- Save
- Save all
- Undo
- Redo
- Cursor
- Selection
- Line numbers
- Syntax highlighting
- Current-line highlighting
- Find
- Replace
- Find next/previous
- Diagnostics
- Errors
- Warnings
- Read-only mode
- Accessory toolbar
- Keyboard-aware layout


Accessory toolbar should provide quick coding characters such as:


{}
()
[]
<>
""
=
;
/


The editor must work well on a mobile device.


Do not simply shrink a desktop IDE.


---

# 13. Editor Mobile UX


Design for approximately:


360dp–412dp width.


Touch targets:
44–48dp minimum wherever practical.


The keyboard must not cover:


- Editor controls
- Find/replace controls
- Diagnostics
- Important actions


When the keyboard opens:


- Resize/pin content correctly
- Keep cursor visible
- Keep active editor line visible
- Keep accessory toolbar accessible


Avoid overlapping UI.


---

# 14. Terminal


Terminal is CORE.


It must support:


- Terminal sessions
- Commands
- Output
- Input
- Clear
- New session
- Session switching
- Process lifecycle


Keep terminal implementation behind a clean abstraction.


Do not hard-code terminal behavior into Activity classes.


---

# 15. Web Preview


Web preview should be treated as a separate subsystem.


Possible capabilities:


- Local preview server
- WebView/browser preview
- Refresh
- Open external
- Preview status
- Port/status information


Do not assume every project is a website.


Preview behavior must depend on project type/capabilities.


---

# 16. Plugin Platform


NX Code has a formal plugin architecture.


Core components:


PluginManager
PluginRegistry
ManifestValidator
CompatibilityChecker
PermissionManager
ExtensionRegistry
PluginContext


Plugin types:


BUILT_IN
COMMUNITY
LOCAL


Plugin lifecycle must support:


- Discovery
- Validation
- Compatibility checking
- Permission handling
- Loading
- Activation
- Deactivation
- Unloading
- Persistence


A plugin must not directly access unrestricted application internals.


Plugins interact through PluginContext and defined APIs.


---

# 17. Plugin APIs


Existing core API boundaries include:


WorkspaceApi
FileHandle
DirectoryHandle
FileMetadata
EditorApi
TerminalApi
CommandApi
UIExtensionApi
AIApi
DevelopmentApi
NxCodeApi
PluginApiVersion


Current API version:


v1


Workspace permission mapping:


workspace.read
workspace.write
workspace.create


Keep APIs versioned and backward-compatible.


---

# 18. Plugin Extension Points


Supported extension points include:


ProjectType
Editor
Theme
Command
AI


Future extension points may be added through the plugin architecture.


Do not bypass ExtensionRegistry.


---

# 19. Plugin Settings


Plugins may expose settings.


Plugin settings must be isolated from:


Appearance
Editor
AI Assistant


Global settings should have dedicated sections.


Do not mix plugin management into unrelated settings screens.


---

# 20. Plugin Fallback


If a core extension provider/plugin becomes unavailable:


NX Code should use the default implementation where possible.


Core application functionality must remain usable.


A disabled optional plugin must not break the application.


---

# 21. Explore / Project Store


Explore is implemented as a local-first catalog.


It contains categories for:


- Plugins
- Website scripts
- Apps
- Coding resources
- Other development resources


Explore uses:


ExploreItem
ExploreCategory
ExploreSection
InstallationState
ItemType


Architecture:


ExploreCatalogDataSource
↓
ExploreRepository
↓
ExploreViewModel
↓
ExploreFragment


Installed state must synchronize with Plugin Core where applicable.


---

# 22. AI Assistant


AI Assistant is separate from the AI Agent.


AI Assistant:
- Explain code
- Answer questions
- Suggest code
- Explain errors
- Help with documentation
- Discuss the current project


AI Agent:
- Inspect project
- Plan changes
- Modify files
- Run commands
- Debug
- Test
- Perform multi-step development tasks


Agent actions must be permission-controlled.


---

# 23. AI Permissions


The AI agent must not silently perform dangerous actions.


Potential permission categories:


- Read project
- Write files
- Create files
- Delete files
- Run terminal commands
- Install dependencies
- Modify configuration
- Execute builds
- Network access


The permission UI must clearly explain what the agent is requesting.


---

# 24. Settings


Global settings should include:


Appearance
- Theme
- Light
- Dark
- System default


Editor
- Font size
- Tab size
- Word wrap
- Line numbers
- Syntax highlighting
- Editor behavior


AI Assistant
- Provider/model
- Agent behavior
- Permissions
- Context settings


Plugins
- Installed plugins
- Enabled/disabled
- Plugin settings
- Permissions


Storage
- Current storage location
- Change location
- Storage status


---

# 25. UI Design System


NX Code has a professional technical visual identity.


Design principles:


- Clean
- Professional
- Minimal
- Developer-focused
- No unnecessary decoration
- No excessive gradients
- No excessive shadows
- Strong hierarchy
- Consistent spacing
- Consistent touch targets


Two themes are required:


Dark
Light


Dark is optimized for coding.


Light must use the same information architecture and component system.


Do not create completely different layouts between themes.


---

# 26. Architecture Rules


Use:


Activity
↓
Fragment
↓
ViewModel
↓
Repository
↓
Data Source / Database / Storage


Do not:


- Put database logic in Activities
- Put filesystem logic directly in UI
- Put business logic inside XML
- Put plugin logic inside Activities
- Put large amounts of logic inside adapters
- Create giant classes
- Duplicate storage code


Keep responsibilities separated.


---

# 27. Error Handling


Errors must be explicit and recoverable.


Examples:


Storage permission revoked
→ show recovery UI


Workspace folder missing
→ keep workspace record and show missing state


File cannot be opened
→ show error with recovery action


Build fails
→ show diagnostics and relevant output


Plugin incompatible
→ prevent activation and explain why


AI operation denied
→ show permission state


Never silently swallow important errors.


---

# 28. Testing


Every major subsystem must be testable.


Priority:


1. Workspace registry
2. Storage/SAF
3. Project creation
4. Navigation
5. Editor state
6. Plugin lifecycle
7. Permissions
8. Explore
9. AI agent
10. Terminal


When implementing a feature:


- Write/update tests
- Run tests
- Fix failures
- Then continue


Never claim a feature is complete without verifying the relevant tests.


---

# 29. Build Verification


After significant changes run appropriate checks.


Examples:


./gradlew test
./gradlew assembleDebug


Also check:


- Gradle sync
- Java compilation
- XML resources
- Manifest
- Navigation
- Room schema
- Lint where practical


If a build fails, investigate the actual error instead of guessing.


---

# 30. Git Safety


Before large architectural changes:


- Inspect git status
- Inspect existing changes
- Do not overwrite unrelated user work
- Do not reset or delete user changes without explicit permission


Make small, logically grouped commits when requested.


---

# 31. Coding Style


Prefer:


- Small classes
- Clear names
- Interfaces at boundaries
- Immutable models where practical
- Explicit error handling
- Dependency injection where useful
- Reusable components
- No unnecessary abstraction


Avoid:


- Premature frameworks
- Giant utility classes
- Static global state
- Hardcoded UI strings
- Hardcoded colors
- Hardcoded dimensions
- Raw filesystem assumptions


Use Android resources for:


- strings
- colors
- dimensions
- styles
- themes


---

# 32. Implementation Strategy


Do not implement the entire application in one huge change.


Implement in phases.


Phase 1:
- Gradle foundation
- Application class
- Theme
- Navigation
- Base UI


Phase 2:
- SAF
- Storage setup
- NX Code root


Phase 3:
- Room
- Workspace registry
- Home
- Create workspace


Phase 4:
- File explorer
- File operations


Phase 5:
- Editor foundation
- Tabs
- Documents
- Save/load
- Syntax highlighting


Phase 6:
- Terminal


Phase 7:
- Preview


Phase 8:
- Plugin Core


Phase 9:
- Explore


Phase 10:
- Settings


Phase 11:
- AI Assistant


Phase 12:
- AI Agent


Phase 13:
- Testing
- Performance
- Accessibility
- Error handling
- Release preparation


---

# 33. Important Agent Behavior


Before changing architecture:


1. Inspect the existing code.
2. Understand what already exists.
3. Reuse existing implementations.
4. Do not recreate working systems.
5. Identify dependencies.
6. Make the smallest safe change.


When uncertain:


- Search the repository.
- Read the relevant files.
- Check Android documentation.
- Check official library documentation.
- Then implement.


Do not invent APIs or dependencies.


---

# 34. Definition of Done


A feature is NOT complete merely because the code compiles.


A feature is complete when:


- UI works
- State works
- Persistence works where required
- Errors are handled
- Edge cases are handled
- Tests pass
- Build succeeds
- No unrelated functionality is broken
- Architecture remains consistent


---

# 35. Current Development Goal


Build NX Code V1 as a serious mobile IDE.


Prioritize:


1. Stable foundation
2. Workspace persistence
3. Storage
4. Explorer
5. Editor
6. Terminal
7. Plugin architecture
8. AI agent
9. Professional UX


Do not rush features at the expense of architecture.


When implementing something, explain briefly what you are changing, why, and which files are affected.

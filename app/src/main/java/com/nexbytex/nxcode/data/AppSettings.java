package com.nexbytex.nxcode.data;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.nexbytex.nxcode.ai.AiPerformanceLevel;
import com.nexbytex.nxcode.ai.context.AiAutoContext;
import com.nexbytex.nxcode.data.model.SortMode;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Application-wide settings backed by the same {@code SharedPreferences} file the theme
 * already uses ({@link #PREFS_NAME}), so the app keeps exactly one settings store.
 *
 * <p>Values are stored as strings and sanitised on read: a missing, malformed or
 * out-of-range stored value falls back to (or clamps towards) the documented default
 * instead of crashing or silently adopting garbage.
 *
 * <p>All reads/writes go through {@link Store}, which is a two-method interface so JVM
 * unit tests can exercise defaults, persistence and reload without Android SharedPreferences.
 */
public final class AppSettings {

    /** Shared with {@link ThemePrefs} — one preferences file for the whole app. */
    public static final String PREFS_NAME = "nx_settings_prefs";

    /**
     * Agent permission grants live in their own file so the Android auto-backup rules
     * can exclude them: a restored grant must never re-authorise workspace reads on
     * another device. Everything else stays in {@link #PREFS_NAME}.
     */
    public static final String PERMISSION_PREFS_NAME = "nx_ai_permissions";

    /** Editor text size in sp. Bounds match the Settings stepper. */
    public static final int EDITOR_FONT_SIZE_DEFAULT = 13;
    public static final int EDITOR_FONT_SIZE_MIN = 10;
    public static final int EDITOR_FONT_SIZE_MAX = 24;

    /** Terminal text size in sp. */
    public static final int TERMINAL_FONT_SIZE_DEFAULT = 13;
    public static final int TERMINAL_FONT_SIZE_MIN = 10;
    public static final int TERMINAL_FONT_SIZE_MAX = 20;

    /** Cursor shapes; the values match the vendored emulator's cursor style constants. */
    public static final int TERMINAL_CURSOR_STYLE_BLOCK = 0;
    public static final int TERMINAL_CURSOR_STYLE_UNDERLINE = 1;
    public static final int TERMINAL_CURSOR_STYLE_BAR = 2;
    public static final int TERMINAL_CURSOR_STYLE_DEFAULT = TERMINAL_CURSOR_STYLE_BLOCK;

    /** Off by default: the renderer's existing cursor is steady, not animated. */
    public static final boolean TERMINAL_CURSOR_BLINK_DEFAULT = false;

    /** Scrollback rows used when a session is created; existing sessions keep their buffer. */
    public static final int TERMINAL_SCROLLBACK_DEFAULT = 5000;
    public static final int TERMINAL_SCROLLBACK_MIN = 500;
    public static final int TERMINAL_SCROLLBACK_MAX = 10000;

    /** Accent choices map to the matching ThemeOverlay.NXCode.Accent.* style. */
    public static final String ACCENT_BLUE = "blue";
    public static final String ACCENT_TEAL = "teal";
    public static final String ACCENT_GREEN = "green";
    public static final String ACCENT_INDIGO = "indigo";
    public static final String ACCENT_ORANGE = "orange";
    public static final String ACCENT_DEFAULT = ACCENT_BLUE;

    /**
     * Defaults mirror today's engine behaviour: lines scroll horizontally (no wrap),
     * the gutter shows line numbers, and syntax colouring is on.
     */
    public static final boolean EDITOR_WORD_WRAP_DEFAULT = false;
    public static final boolean EDITOR_LINE_NUMBERS_DEFAULT = true;
    public static final boolean EDITOR_SYNTAX_HIGHLIGHT_DEFAULT = true;

    /**
     * Indentation width offered on the Settings screen. Only the three offered widths
     * (2, 4 and 8) are valid; anything else falls back to the default rather than
     * clamping to a neighbouring width, so a hand-edited preference cannot silently
     * re-indent code.
     */
    public static final int EDITOR_TAB_SIZE_DEFAULT = 4;
    public static final int EDITOR_TAB_SIZE_MIN = 2;
    public static final int EDITOR_TAB_SIZE_MAX = 8;

    /**
     * The behaviour defaults mirror today's engine: no character is ever inserted or
     * indented for the user, so every behaviour starts off and the editor keeps typing
     * exactly what the keyboard sends until the user opts in.
     */
    public static final boolean EDITOR_INDENT_WITH_TABS_DEFAULT = false;
    public static final boolean EDITOR_AUTO_INDENT_DEFAULT = false;
    public static final boolean EDITOR_AUTO_CLOSE_BRACKETS_DEFAULT = false;
    public static final boolean EDITOR_AUTO_CLOSE_QUOTES_DEFAULT = false;
    public static final boolean EDITOR_HIGHLIGHT_CURRENT_LINE_DEFAULT = false;
    public static final boolean EDITOR_SHOW_WHITESPACE_DEFAULT = false;

    /**
     * Workspace defaults mirror the pre-settings behaviour: the last workspace reopens,
     * editor tabs restore, missing records stay visible, and startup verification runs.
     */
    public static final boolean REMEMBER_LAST_WORKSPACE_DEFAULT = true;
    public static final boolean RESTORE_OPEN_FILES_DEFAULT = true;
    public static final boolean SHOW_MISSING_WORKSPACES_DEFAULT = true;
    public static final boolean VALIDATE_WORKSPACES_ON_STARTUP_DEFAULT = true;
    public static final SortMode WORKSPACE_SORT_DEFAULT = SortMode.RECENTLY_OPENED;

    /**
     * AI defaults are conservative: the assistant is off, context sharing is off, every
     * tool permission is denied, and confirmations are required. Turning the master
     * switch on never makes a request executable without a registered, available
     * provider and a granted tool permission.
     */
    public static final boolean AI_ENABLED_DEFAULT = false;
    public static final String AI_MODE_CHAT = "chat";
    public static final String AI_MODE_AGENT = "agent";
    public static final String AI_MODE_DEFAULT = AI_MODE_CHAT;
    public static final String AI_PROVIDER_NONE = "";
    public static final String AI_MODEL_NONE = "";
    public static final String AI_PERFORMANCE_DEFAULT = "balanced";
    public static final boolean AI_PROJECT_CONTEXT_DEFAULT = false;
    public static final boolean AI_INCLUDE_OPEN_FILE_DEFAULT = false;
    public static final boolean AI_INCLUDE_PROJECT_FILES_DEFAULT = false;
    public static final boolean AI_REQUIRE_CONFIRMATION_DEFAULT = true;

    /**
     * Notifications default on so a finished AI reply can reach the user when they
     * leave the app; nothing is posted while the AI panel is visible and the app is
     * in the foreground. Android still decides whether anything is shown: the
     * preference never overrides a denied permission or a disabled channel.
     */
    public static final boolean NOTIFICATIONS_ENABLED_DEFAULT = true;
    /** The only event source with a real notification is the AI chat/agent reply. */
    public static final boolean NOTIFICATIONS_AI_DEFAULT = true;

    static final String KEY_EDITOR_FONT_SIZE = "editor_font_size";
    static final String KEY_EDITOR_WORD_WRAP = "editor_word_wrap";
    static final String KEY_EDITOR_LINE_NUMBERS = "editor_line_numbers";
    static final String KEY_EDITOR_SYNTAX_HIGHLIGHT = "editor_syntax_highlight";
    static final String KEY_EDITOR_TAB_SIZE = "editor_tab_size";
    static final String KEY_EDITOR_INDENT_WITH_TABS = "editor_indent_with_tabs";
    static final String KEY_EDITOR_AUTO_INDENT = "editor_auto_indent";
    static final String KEY_EDITOR_AUTO_CLOSE_BRACKETS = "editor_auto_close_brackets";
    static final String KEY_EDITOR_AUTO_CLOSE_QUOTES = "editor_auto_close_quotes";
    static final String KEY_EDITOR_HIGHLIGHT_CURRENT_LINE = "editor_highlight_current_line";
    static final String KEY_EDITOR_SHOW_WHITESPACE = "editor_show_whitespace";
    static final String KEY_TERMINAL_FONT_SIZE = "terminal_font_size";
    static final String KEY_TERMINAL_CURSOR_STYLE = "terminal_cursor_style";
    static final String KEY_TERMINAL_CURSOR_BLINK = "terminal_cursor_blink";
    static final String KEY_TERMINAL_SCROLLBACK = "terminal_scrollback";
    static final String KEY_ACCENT_COLOR = "appearance_accent_color";
    static final String KEY_DYNAMIC_COLOR = "appearance_dynamic_color";
    static final String KEY_REDUCE_MOTION = "appearance_reduce_motion";
    static final String KEY_REMEMBER_LAST_WORKSPACE = "workspace_remember_last";
    static final String KEY_RESTORE_OPEN_FILES = "workspace_restore_open_files";
    static final String KEY_SHOW_MISSING_WORKSPACES = "workspace_show_missing";
    static final String KEY_VALIDATE_WORKSPACES_ON_STARTUP = "workspace_validate_on_startup";
    static final String KEY_WORKSPACE_SORT = "workspace_sort_mode";
    static final String KEY_AI_ENABLED = "ai_enabled";
    static final String KEY_AI_DEFAULT_MODE = "ai_default_mode";
    static final String KEY_AI_PROVIDER = "ai_provider_id";
    static final String KEY_AI_MODEL = "ai_model_id";
    static final String KEY_AI_DEFAULT_PERFORMANCE = "ai_default_performance";
    static final String KEY_AI_PROJECT_CONTEXT = "ai_project_context";
    static final String KEY_AI_INCLUDE_OPEN_FILE = "ai_include_open_file";
    static final String KEY_AI_INCLUDE_PROJECT_FILES = "ai_include_project_files";
    static final String KEY_AI_REQUIRE_CONFIRMATION = "ai_require_confirmation";
    static final String KEY_AI_PROJECT_FILES_PREFIX = "ai_project_files:";
    static final String KEY_AI_PERMISSION_PREFIX = "ai_permission_";
    static final String KEY_NOTIFICATIONS_ENABLED = "notifications_enabled";
    static final String KEY_NOTIFICATIONS_AI = "notifications_ai";

    /** Minimal key/value abstraction over the backing store. */
    public interface Store {
        @Nullable
        String read(@NonNull String key);

        void write(@NonNull String key, @NonNull String value);
    }

    private final Store store;

    public AppSettings(@NonNull Store store) {
        this.store = store;
    }

    /**
     * Settings persisted across {@link #PREFS_NAME} and {@link #PERMISSION_PREFS_NAME}.
     * Permission grants written by older builds are migrated out of the settings file
     * the first time they are read, so the auto-backup exclusion applies retroactively.
     */
    @NonNull
    public static AppSettings persisted(@NonNull Context context) {
        Context appContext = context.getApplicationContext();
        SharedPreferences prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        SharedPreferences permissions = appContext.getSharedPreferences(
                PERMISSION_PREFS_NAME, Context.MODE_PRIVATE);
        return new AppSettings(new Store() {
            @Nullable
            @Override
            public String read(@NonNull String key) {
                try {
                    if (key.startsWith(KEY_AI_PERMISSION_PREFIX)) {
                        if (permissions.contains(key)) {
                            return permissions.getString(key, null);
                        }
                        String legacy = prefs.getString(key, null);
                        if (legacy != null) {
                            permissions.edit().putString(key, legacy).apply();
                            prefs.edit().remove(key).apply();
                        }
                        return legacy;
                    }
                    return prefs.getString(key, null);
                } catch (ClassCastException e) {
                    // Legacy value written with an unexpected type: treat as unset.
                    return null;
                }
            }

            @Override
            public void write(@NonNull String key, @NonNull String value) {
                if (key.startsWith(KEY_AI_PERMISSION_PREFIX)) {
                    permissions.edit().putString(key, value).apply();
                } else {
                    prefs.edit().putString(key, value).apply();
                }
            }
        });
    }

    /** In-memory settings for tests; a second instance over the same map reloads them. */
    @NonNull
    public static AppSettings inMemory(@NonNull Map<String, String> backing) {
        return new AppSettings(new Store() {
            @Nullable
            @Override
            public String read(@NonNull String key) {
                return backing.get(key);
            }

            @Override
            public void write(@NonNull String key, @NonNull String value) {
                backing.put(key, value);
            }
        });
    }

    /** Convenience constructor for tests that want a private map. */
    @NonNull
    public static AppSettings inMemory() {
        return inMemory(new HashMap<>());
    }

    // ------------------------------------------------------------------- editor

    public int editorFontSize() {
        return sanitizedInt(read(KEY_EDITOR_FONT_SIZE),
                EDITOR_FONT_SIZE_MIN, EDITOR_FONT_SIZE_MAX, EDITOR_FONT_SIZE_DEFAULT);
    }

    public void editorFontSize(int sp) {
        write(KEY_EDITOR_FONT_SIZE, String.valueOf(
                clamp(sp, EDITOR_FONT_SIZE_MIN, EDITOR_FONT_SIZE_MAX)));
    }

    public boolean editorWordWrap() {
        return sanitizedBoolean(read(KEY_EDITOR_WORD_WRAP), EDITOR_WORD_WRAP_DEFAULT);
    }

    public void editorWordWrap(boolean enabled) {
        write(KEY_EDITOR_WORD_WRAP, String.valueOf(enabled));
    }

    public boolean editorLineNumbers() {
        return sanitizedBoolean(read(KEY_EDITOR_LINE_NUMBERS), EDITOR_LINE_NUMBERS_DEFAULT);
    }

    public void editorLineNumbers(boolean enabled) {
        write(KEY_EDITOR_LINE_NUMBERS, String.valueOf(enabled));
    }

    public boolean editorSyntaxHighlight() {
        return sanitizedBoolean(read(KEY_EDITOR_SYNTAX_HIGHLIGHT),
                EDITOR_SYNTAX_HIGHLIGHT_DEFAULT);
    }

    public void editorSyntaxHighlight(boolean enabled) {
        write(KEY_EDITOR_SYNTAX_HIGHLIGHT, String.valueOf(enabled));
    }

    public int editorTabSize() {
        return sanitizedTabSize(read(KEY_EDITOR_TAB_SIZE));
    }

    public void editorTabSize(int spaces) {
        write(KEY_EDITOR_TAB_SIZE,
                String.valueOf(sanitizedTabSize(String.valueOf(spaces))));
    }

    public boolean editorIndentWithTabs() {
        return sanitizedBoolean(read(KEY_EDITOR_INDENT_WITH_TABS),
                EDITOR_INDENT_WITH_TABS_DEFAULT);
    }

    public void editorIndentWithTabs(boolean enabled) {
        write(KEY_EDITOR_INDENT_WITH_TABS, String.valueOf(enabled));
    }

    public boolean editorAutoIndent() {
        return sanitizedBoolean(read(KEY_EDITOR_AUTO_INDENT), EDITOR_AUTO_INDENT_DEFAULT);
    }

    public void editorAutoIndent(boolean enabled) {
        write(KEY_EDITOR_AUTO_INDENT, String.valueOf(enabled));
    }

    public boolean editorAutoCloseBrackets() {
        return sanitizedBoolean(read(KEY_EDITOR_AUTO_CLOSE_BRACKETS),
                EDITOR_AUTO_CLOSE_BRACKETS_DEFAULT);
    }

    public void editorAutoCloseBrackets(boolean enabled) {
        write(KEY_EDITOR_AUTO_CLOSE_BRACKETS, String.valueOf(enabled));
    }

    public boolean editorAutoCloseQuotes() {
        return sanitizedBoolean(read(KEY_EDITOR_AUTO_CLOSE_QUOTES),
                EDITOR_AUTO_CLOSE_QUOTES_DEFAULT);
    }

    public void editorAutoCloseQuotes(boolean enabled) {
        write(KEY_EDITOR_AUTO_CLOSE_QUOTES, String.valueOf(enabled));
    }

    public boolean editorHighlightCurrentLine() {
        return sanitizedBoolean(read(KEY_EDITOR_HIGHLIGHT_CURRENT_LINE),
                EDITOR_HIGHLIGHT_CURRENT_LINE_DEFAULT);
    }

    public void editorHighlightCurrentLine(boolean enabled) {
        write(KEY_EDITOR_HIGHLIGHT_CURRENT_LINE, String.valueOf(enabled));
    }

    public boolean editorShowWhitespace() {
        return sanitizedBoolean(read(KEY_EDITOR_SHOW_WHITESPACE),
                EDITOR_SHOW_WHITESPACE_DEFAULT);
    }

    public void editorShowWhitespace(boolean enabled) {
        write(KEY_EDITOR_SHOW_WHITESPACE, String.valueOf(enabled));
    }

    // ------------------------------------------------------------------ terminal

    public int terminalFontSize() {
        return sanitizedInt(read(KEY_TERMINAL_FONT_SIZE),
                TERMINAL_FONT_SIZE_MIN, TERMINAL_FONT_SIZE_MAX, TERMINAL_FONT_SIZE_DEFAULT);
    }

    public void terminalFontSize(int sp) {
        write(KEY_TERMINAL_FONT_SIZE, String.valueOf(
                clamp(sp, TERMINAL_FONT_SIZE_MIN, TERMINAL_FONT_SIZE_MAX)));
    }

    public int terminalCursorStyle() {
        return sanitizedCursorStyle(read(KEY_TERMINAL_CURSOR_STYLE));
    }

    public void terminalCursorStyle(int style) {
        write(KEY_TERMINAL_CURSOR_STYLE,
                String.valueOf(sanitizedCursorStyle(String.valueOf(style))));
    }

    public boolean terminalCursorBlink() {
        return sanitizedBoolean(read(KEY_TERMINAL_CURSOR_BLINK),
                TERMINAL_CURSOR_BLINK_DEFAULT);
    }

    public void terminalCursorBlink(boolean enabled) {
        write(KEY_TERMINAL_CURSOR_BLINK, String.valueOf(enabled));
    }

    /** One of the offered scrollback sizes; applied only when a new session is created. */
    public int terminalScrollbackRows() {
        return sanitizedScrollback(read(KEY_TERMINAL_SCROLLBACK));
    }

    public void terminalScrollbackRows(int rows) {
        write(KEY_TERMINAL_SCROLLBACK, String.valueOf(sanitizedScrollback(String.valueOf(rows))));
    }

    // --------------------------------------------------------------- appearance

    @NonNull
    public String accentColor() {
        return sanitizedAccent(read(KEY_ACCENT_COLOR));
    }

    public void accentColor(@Nullable String accent) {
        write(KEY_ACCENT_COLOR, sanitizedAccent(accent));
    }

    public boolean dynamicColor() {
        return sanitizedBoolean(read(KEY_DYNAMIC_COLOR), false);
    }

    public void dynamicColor(boolean enabled) {
        write(KEY_DYNAMIC_COLOR, String.valueOf(enabled));
    }

    /**
     * When enabled, NX Code skips its own splash fade and entrance animations.
     * System animation settings are untouched.
     */
    public boolean reduceMotion() {
        return sanitizedBoolean(read(KEY_REDUCE_MOTION), false);
    }

    public void reduceMotion(boolean enabled) {
        write(KEY_REDUCE_MOTION, String.valueOf(enabled));
    }

    // ------------------------------------------------------------------ workspace

    public boolean rememberLastWorkspace() {
        return sanitizedBoolean(read(KEY_REMEMBER_LAST_WORKSPACE),
                REMEMBER_LAST_WORKSPACE_DEFAULT);
    }

    public void rememberLastWorkspace(boolean enabled) {
        write(KEY_REMEMBER_LAST_WORKSPACE, String.valueOf(enabled));
    }

    /**
     * Restores the previous editor tab set on open. Unsaved draft recovery is a separate
     * safety mechanism and stays active when this is off.
     */
    public boolean restoreOpenFiles() {
        return sanitizedBoolean(read(KEY_RESTORE_OPEN_FILES), RESTORE_OPEN_FILES_DEFAULT);
    }

    public void restoreOpenFiles(boolean enabled) {
        write(KEY_RESTORE_OPEN_FILES, String.valueOf(enabled));
    }

    /** Hides MISSING records from lists only; the registry record is never deleted. */
    public boolean showMissingWorkspaces() {
        return sanitizedBoolean(read(KEY_SHOW_MISSING_WORKSPACES),
                SHOW_MISSING_WORKSPACES_DEFAULT);
    }

    public void showMissingWorkspaces(boolean enabled) {
        write(KEY_SHOW_MISSING_WORKSPACES, String.valueOf(enabled));
    }

    /** Runs registry reconciliation during application startup. */
    public boolean validateWorkspacesOnStartup() {
        return sanitizedBoolean(read(KEY_VALIDATE_WORKSPACES_ON_STARTUP),
                VALIDATE_WORKSPACES_ON_STARTUP_DEFAULT);
    }

    public void validateWorkspacesOnStartup(boolean enabled) {
        write(KEY_VALIDATE_WORKSPACES_ON_STARTUP, String.valueOf(enabled));
    }

    @NonNull
    public SortMode workspaceSortMode() {
        String raw = read(KEY_WORKSPACE_SORT);
        if (raw == null) {
            return WORKSPACE_SORT_DEFAULT;
        }
        try {
            return SortMode.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return WORKSPACE_SORT_DEFAULT;
        }
    }

    public void workspaceSortMode(@NonNull SortMode mode) {
        write(KEY_WORKSPACE_SORT, mode.name());
    }

    // ------------------------------------------------------------------------- AI

    /** Saved intent only; a request is still impossible without an available provider. */
    public boolean aiEnabled() {
        return sanitizedBoolean(read(KEY_AI_ENABLED), AI_ENABLED_DEFAULT);
    }

    public void aiEnabled(boolean enabled) {
        write(KEY_AI_ENABLED, String.valueOf(enabled));
    }

    /** {@link #AI_MODE_CHAT} or {@link #AI_MODE_AGENT}; malformed values fall back. */
    @NonNull
    public String aiDefaultMode() {
        return sanitizedAiMode(read(KEY_AI_DEFAULT_MODE));
    }

    public void aiDefaultMode(@Nullable String mode) {
        write(KEY_AI_DEFAULT_MODE, sanitizedAiMode(mode));
    }

    /**
     * Registered provider id selected by the user, or {@link #AI_PROVIDER_NONE}.
     * The selection is never assumed to exist: callers must resolve it against the
     * provider registry before treating AI as available.
     */
    @NonNull
    public String aiProviderId() {
        return sanitizedAiIdentifier(read(KEY_AI_PROVIDER));
    }

    public void aiProviderId(@Nullable String providerId) {
        write(KEY_AI_PROVIDER, sanitizedAiIdentifier(providerId));
    }

    /** Provider-specific model id, or {@link #AI_MODEL_NONE}. */
    @NonNull
    public String aiModelId() {
        return sanitizedAiIdentifier(read(KEY_AI_MODEL));
    }

    public void aiModelId(@Nullable String modelId) {
        write(KEY_AI_MODEL, sanitizedAiIdentifier(modelId));
    }

    /**
     * App-wide default effort level used when a workspace has not chosen one.
     * Providers that do not support performance levels ignore it.
     */
    @NonNull
    public AiPerformanceLevel aiDefaultPerformance() {
        return AiPerformanceLevel.parse(read(KEY_AI_DEFAULT_PERFORMANCE));
    }

    public void aiDefaultPerformance(@Nullable AiPerformanceLevel level) {
        write(KEY_AI_DEFAULT_PERFORMANCE,
                (level == null ? AiPerformanceLevel.BALANCED : level).getId());
    }

    /** When on, AI requests may carry the current workspace name as context. */
    public boolean aiProjectContext() {
        return sanitizedBoolean(read(KEY_AI_PROJECT_CONTEXT), AI_PROJECT_CONTEXT_DEFAULT);
    }

    public void aiProjectContext(boolean enabled) {
        write(KEY_AI_PROJECT_CONTEXT, String.valueOf(enabled));
    }

    /** Saved only; no open-file context source is connected and backups exclude it. */
    public boolean aiIncludeOpenFile() {
        return sanitizedBoolean(read(KEY_AI_INCLUDE_OPEN_FILE), AI_INCLUDE_OPEN_FILE_DEFAULT);
    }

    public void aiIncludeOpenFile(boolean enabled) {
        write(KEY_AI_INCLUDE_OPEN_FILE, String.valueOf(enabled));
    }

    /** Saved only; no project-file context source is connected and backups exclude it. */
    public boolean aiIncludeProjectFiles() {
        return sanitizedBoolean(read(KEY_AI_INCLUDE_PROJECT_FILES),
                AI_INCLUDE_PROJECT_FILES_DEFAULT);
    }

    public void aiIncludeProjectFiles(boolean enabled) {
        write(KEY_AI_INCLUDE_PROJECT_FILES, String.valueOf(enabled));
    }

    /**
     * Workspace-relative files the user picked with the assistant's project-file
     * picker. Paths are stored raw per workspace; the AI context layer validates
     * them again before reading, so a damaged entry is skipped rather than read.
     */
    @NonNull
    public List<String> aiProjectContextFiles(@Nullable String workspaceId) {
        String raw = read(projectFilesKey(workspaceId));
        if (raw == null || raw.isEmpty()) {
            return Collections.emptyList();
        }
        List<String> paths = new ArrayList<>();
        for (String line : raw.split("\n")) {
            String path = line.trim();
            if (!path.isEmpty() && paths.size() < AiAutoContext.MAX_PROJECT_FILES) {
                paths.add(path);
            }
        }
        return paths;
    }

    public void aiProjectContextFiles(@Nullable String workspaceId,
                                      @NonNull List<String> relativePaths) {
        String key = projectFilesKey(workspaceId);
        if (key == null) {
            return;
        }
        StringBuilder joined = new StringBuilder();
        int count = 0;
        for (String path : relativePaths) {
            String trimmed = path == null ? "" : path.trim();
            if (trimmed.isEmpty() || trimmed.indexOf('\n') >= 0) {
                continue;
            }
            if (joined.length() > 0) {
                joined.append('\n');
            }
            joined.append(trimmed);
            if (++count == AiAutoContext.MAX_PROJECT_FILES) {
                break;
            }
        }
        write(key, joined.toString());
    }

    @Nullable
    private String projectFilesKey(@Nullable String workspaceId) {
        String id = workspaceId == null ? "" : workspaceId.trim();
        return id.isEmpty() ? null : KEY_AI_PROJECT_FILES_PREFIX + id;
    }

    /**
     * When on, agent tool executions must be approved by the user at runtime even
     * when the permission is already saved.
     */
    public boolean aiRequireConfirmation() {
        return sanitizedBoolean(read(KEY_AI_REQUIRE_CONFIRMATION),
                AI_REQUIRE_CONFIRMATION_DEFAULT);
    }

    public void aiRequireConfirmation(boolean enabled) {
        write(KEY_AI_REQUIRE_CONFIRMATION, String.valueOf(enabled));
    }

    /**
     * Saved agent-tool permission. Deny-by-default, and only a value; enforcement
     * belongs to the permission policy, which additionally refuses permissions
     * that no implemented tool supports.
     */
    public boolean aiPermissionGranted(@Nullable String permissionId) {
        String key = permissionKey(permissionId);
        return key != null && sanitizedBoolean(read(key), false);
    }

    public void aiPermissionGranted(@Nullable String permissionId, boolean granted) {
        String key = permissionKey(permissionId);
        if (key != null) {
            write(key, String.valueOf(granted));
        }
    }

    // ------------------------------------------------------------ notifications

    /** Master switch; a disabled value always wins over a category switch. */
    public boolean notificationsEnabled() {
        return sanitizedBoolean(read(KEY_NOTIFICATIONS_ENABLED),
                NOTIFICATIONS_ENABLED_DEFAULT);
    }

    public void notificationsEnabled(boolean enabled) {
        write(KEY_NOTIFICATIONS_ENABLED, String.valueOf(enabled));
    }

    /** Backed by real events: a chat or agent turn finishing or failing. */
    public boolean notificationsAi() {
        return sanitizedBoolean(read(KEY_NOTIFICATIONS_AI), NOTIFICATIONS_AI_DEFAULT);
    }

    public void notificationsAi(boolean enabled) {
        write(KEY_NOTIFICATIONS_AI, String.valueOf(enabled));
    }

    // ------------------------------------------------------------------ helpers

    private String read(String key) {
        return store.read(key);
    }

    private void write(String key, String value) {
        store.write(key, value);
    }

    /**
     * Missing or malformed values fall back to the default; values outside the bounds
     * clamp into range so a hand-edited preference can never produce a broken UI.
     */
    static int sanitizedInt(@Nullable String raw, int min, int max, int fallback) {
        if (raw == null) {
            return fallback;
        }
        try {
            return clamp(Integer.parseInt(raw.trim()), min, max);
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    static boolean sanitizedBoolean(@Nullable String raw, boolean fallback) {
        if (raw == null) {
            return fallback;
        }
        String value = raw.trim();
        if ("true".equalsIgnoreCase(value)) {
            return true;
        }
        if ("false".equalsIgnoreCase(value)) {
            return false;
        }
        return fallback;
    }

    /** Unknown cursor shapes fall back to the default rather than clamping to a neighbour. */
    static int sanitizedCursorStyle(@Nullable String raw) {
        if (raw == null) {
            return TERMINAL_CURSOR_STYLE_DEFAULT;
        }
        try {
            int style = Integer.parseInt(raw.trim());
            if (style == TERMINAL_CURSOR_STYLE_UNDERLINE || style == TERMINAL_CURSOR_STYLE_BAR) {
                return style;
            }
            return TERMINAL_CURSOR_STYLE_DEFAULT;
        } catch (NumberFormatException e) {
            return TERMINAL_CURSOR_STYLE_DEFAULT;
        }
    }

    /** Only the four offered sizes are valid; anything else falls back to the default. */
    static int sanitizedScrollback(@Nullable String raw) {
        if (raw == null) {
            return TERMINAL_SCROLLBACK_DEFAULT;
        }
        try {
            int rows = Integer.parseInt(raw.trim());
            if (rows == 500 || rows == 1000 || rows == 5000 || rows == 10000) {
                return rows;
            }
            return TERMINAL_SCROLLBACK_DEFAULT;
        } catch (NumberFormatException e) {
            return TERMINAL_SCROLLBACK_DEFAULT;
        }
    }

    /** Only the offered indent widths are valid; anything else falls back to the default. */
    static int sanitizedTabSize(@Nullable String raw) {
        if (raw == null) {
            return EDITOR_TAB_SIZE_DEFAULT;
        }
        try {
            int spaces = Integer.parseInt(raw.trim());
            if (spaces == EDITOR_TAB_SIZE_MIN || spaces == EDITOR_TAB_SIZE_DEFAULT
                    || spaces == EDITOR_TAB_SIZE_MAX) {
                return spaces;
            }
            return EDITOR_TAB_SIZE_DEFAULT;
        } catch (NumberFormatException e) {
            return EDITOR_TAB_SIZE_DEFAULT;
        }
    }

    @NonNull
    static String sanitizedAiMode(@Nullable String raw) {
        String value = raw == null ? "" : raw.trim();
        return AI_MODE_AGENT.equalsIgnoreCase(value) ? AI_MODE_AGENT : AI_MODE_CHAT;
    }

    /**
     * Provider/model identifiers are stored only when they look like identifiers
     * (letters, digits and the usual connector punctuation). Anything else — blank,
     * overlong, whitespace or control characters — is stored as "unset".
     */
    @NonNull
    static String sanitizedAiIdentifier(@Nullable String raw) {
        if (raw == null) {
            return "";
        }
        String value = raw.trim();
        if (value.isEmpty() || value.length() > 128) {
            return "";
        }
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            boolean allowed = (c >= 'a' && c <= 'z')
                    || (c >= 'A' && c <= 'Z')
                    || (c >= '0' && c <= '9')
                    || c == '.' || c == '_' || c == '-' || c == ':' || c == '/';
            if (!allowed) {
                return "";
            }
        }
        return value;
    }

    /** Permission ids are lowercase dotted tokens such as {@code workspace.read}. */
    @Nullable
    static String permissionKey(@Nullable String permissionId) {
        if (permissionId == null) {
            return null;
        }
        String value = permissionId.trim();
        if (value.isEmpty() || value.length() > 64) {
            return null;
        }
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            boolean allowed = (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9') || c == '.';
            if (!allowed) {
                return null;
            }
        }
        return KEY_AI_PERMISSION_PREFIX + value;
    }

    @NonNull
    static String sanitizedAccent(@Nullable String raw) {
        String value = raw == null ? "" : raw.trim();
        switch (value) {
            case ACCENT_TEAL:
            case ACCENT_GREEN:
            case ACCENT_INDIGO:
            case ACCENT_ORANGE:
                return value;
            case ACCENT_BLUE:
            default:
                return ACCENT_DEFAULT;
        }
    }

    static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }
}

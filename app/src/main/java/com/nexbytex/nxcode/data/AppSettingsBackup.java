package com.nexbytex.nxcode.data;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.nexbytex.nxcode.ai.AiPerformanceLevel;
import com.nexbytex.nxcode.ai.context.SecretRedactor;
import com.nexbytex.nxcode.data.model.SortMode;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Versioned, allow-listed snapshot of portable app preferences for backup.
 *
 * <p>Only preferences that the app actually applies are captured. Storage locations and SAF
 * grants are device-bound, AI tool permissions are approvals that must be re-confirmed, and
 * plugin permissions belong to the plugin system; none of them are included. Workspace-scoped
 * AI project-context file lists stay out as well: they are paths inside one workspace, not a
 * portable global preference. Values that look like credentials are omitted at capture time,
 * and every value is re-validated when a backup is parsed, so a damaged or hand-edited section
 * can never write an invalid setting.
 */
public final class AppSettingsBackup {

    public static final int SCHEMA_VERSION = 1;
    public static final int MAX_VALUES = 40;
    private static final int MAX_VALUE_CHARS = 200;

    public static final String KEY_THEME_MODE = "theme_mode";
    public static final String KEY_ACCENT = "appearance_accent";
    public static final String KEY_DYNAMIC_COLOR = "appearance_dynamic_color";
    public static final String KEY_REDUCE_MOTION = "appearance_reduce_motion";
    public static final String KEY_EDITOR_FONT_SIZE = "editor_font_size";
    public static final String KEY_EDITOR_WORD_WRAP = "editor_word_wrap";
    public static final String KEY_EDITOR_LINE_NUMBERS = "editor_line_numbers";
    public static final String KEY_EDITOR_SYNTAX_HIGHLIGHT = "editor_syntax_highlight";
    public static final String KEY_EDITOR_TAB_SIZE = "editor_tab_size";
    public static final String KEY_EDITOR_INDENT_WITH_TABS = "editor_indent_with_tabs";
    public static final String KEY_EDITOR_AUTO_INDENT = "editor_auto_indent";
    public static final String KEY_EDITOR_AUTO_CLOSE_BRACKETS = "editor_auto_close_brackets";
    public static final String KEY_EDITOR_AUTO_CLOSE_QUOTES = "editor_auto_close_quotes";
    public static final String KEY_EDITOR_HIGHLIGHT_CURRENT_LINE = "editor_highlight_current_line";
    public static final String KEY_EDITOR_SHOW_WHITESPACE = "editor_show_whitespace";
    public static final String KEY_WORKSPACE_REMEMBER_LAST = "workspace_remember_last";
    public static final String KEY_WORKSPACE_RESTORE_OPEN_FILES = "workspace_restore_open_files";
    public static final String KEY_WORKSPACE_SHOW_MISSING = "workspace_show_missing";
    public static final String KEY_WORKSPACE_VALIDATE_ON_STARTUP = "workspace_validate_on_startup";
    public static final String KEY_WORKSPACE_SORT = "workspace_sort_mode";
    public static final String KEY_AI_ENABLED = "ai_enabled";
    public static final String KEY_AI_MODE = "ai_default_mode";
    public static final String KEY_AI_PROVIDER = "ai_provider_id";
    public static final String KEY_AI_MODEL = "ai_model_id";
    public static final String KEY_AI_PROJECT_CONTEXT = "ai_project_context";
    public static final String KEY_AI_INCLUDE_OPEN_FILE = "ai_include_open_file";
    public static final String KEY_AI_INCLUDE_PROJECT_FILES = "ai_include_project_files";
    public static final String KEY_AI_DEFAULT_PERFORMANCE = "ai_default_performance";
    public static final String KEY_AI_REQUIRE_CONFIRMATION = "ai_require_confirmation";
    public static final String KEY_TERMINAL_FONT_SIZE = "terminal_font_size";
    public static final String KEY_TERMINAL_CURSOR_STYLE = "terminal_cursor_style";
    public static final String KEY_TERMINAL_CURSOR_BLINK = "terminal_cursor_blink";
    public static final String KEY_TERMINAL_SCROLLBACK = "terminal_scrollback";
    public static final String KEY_NOTIFICATIONS_ENABLED = "notifications_enabled";
    public static final String KEY_NOTIFICATIONS_AI = "notifications_ai";

    public enum Status {
        /** Every stored value passed validation. */
        VALID,
        /** Some values were invalid and are skipped; the rest can be applied. */
        PARTIAL,
        /** The section is unusable; nothing in it may be applied. */
        INVALID
    }

    private static final Set<String> KNOWN_KEYS = new HashSet<>(Arrays.asList(
            KEY_THEME_MODE,
            KEY_ACCENT,
            KEY_DYNAMIC_COLOR,
            KEY_REDUCE_MOTION,
            KEY_EDITOR_FONT_SIZE,
            KEY_EDITOR_WORD_WRAP,
            KEY_EDITOR_LINE_NUMBERS,
            KEY_EDITOR_SYNTAX_HIGHLIGHT,
            KEY_EDITOR_TAB_SIZE,
            KEY_EDITOR_INDENT_WITH_TABS,
            KEY_EDITOR_AUTO_INDENT,
            KEY_EDITOR_AUTO_CLOSE_BRACKETS,
            KEY_EDITOR_AUTO_CLOSE_QUOTES,
            KEY_EDITOR_HIGHLIGHT_CURRENT_LINE,
            KEY_EDITOR_SHOW_WHITESPACE,
            KEY_WORKSPACE_REMEMBER_LAST,
            KEY_WORKSPACE_RESTORE_OPEN_FILES,
            KEY_WORKSPACE_SHOW_MISSING,
            KEY_WORKSPACE_VALIDATE_ON_STARTUP,
            KEY_WORKSPACE_SORT,
            KEY_AI_ENABLED,
            KEY_AI_MODE,
            KEY_AI_PROVIDER,
            KEY_AI_MODEL,
            KEY_AI_PROJECT_CONTEXT,
            KEY_AI_INCLUDE_OPEN_FILE,
            KEY_AI_INCLUDE_PROJECT_FILES,
            KEY_AI_DEFAULT_PERFORMANCE,
            KEY_AI_REQUIRE_CONFIRMATION,
            KEY_TERMINAL_FONT_SIZE,
            KEY_TERMINAL_CURSOR_STYLE,
            KEY_TERMINAL_CURSOR_BLINK,
            KEY_TERMINAL_SCROLLBACK,
            KEY_NOTIFICATIONS_ENABLED,
            KEY_NOTIFICATIONS_AI));

    private final Status status;
    private final Map<String, String> values;
    private final List<String> invalidKeys;
    private final List<String> ignoredKeys;
    private final List<String> redactedKeys;

    private AppSettingsBackup(@NonNull Status status, @NonNull Map<String, String> values,
                              @NonNull List<String> invalidKeys,
                              @NonNull List<String> ignoredKeys,
                              @NonNull List<String> redactedKeys) {
        this.status = status;
        this.values = Collections.unmodifiableMap(new LinkedHashMap<>(values));
        this.invalidKeys = Collections.unmodifiableList(new ArrayList<>(invalidKeys));
        this.ignoredKeys = Collections.unmodifiableList(new ArrayList<>(ignoredKeys));
        this.redactedKeys = Collections.unmodifiableList(new ArrayList<>(redactedKeys));
    }

    @NonNull
    public static AppSettingsBackup capture(@NonNull AppSettings settings,
                                            @Nullable String themeMode) {
        Map<String, String> values = new LinkedHashMap<>();
        List<String> redacted = new ArrayList<>();
        // Storage roots and SAF grants are device-bound and stay out of backups.
        putCaptured(values, redacted, KEY_THEME_MODE, ThemePrefs.sanitizedMode(themeMode));
        putCaptured(values, redacted, KEY_ACCENT, settings.accentColor());
        putCaptured(values, redacted, KEY_DYNAMIC_COLOR, bool(settings.dynamicColor()));
        putCaptured(values, redacted, KEY_REDUCE_MOTION, bool(settings.reduceMotion()));
        putCaptured(values, redacted, KEY_EDITOR_FONT_SIZE,
                String.valueOf(settings.editorFontSize()));
        putCaptured(values, redacted, KEY_EDITOR_WORD_WRAP, bool(settings.editorWordWrap()));
        putCaptured(values, redacted, KEY_EDITOR_LINE_NUMBERS,
                bool(settings.editorLineNumbers()));
        putCaptured(values, redacted, KEY_EDITOR_SYNTAX_HIGHLIGHT,
                bool(settings.editorSyntaxHighlight()));
        putCaptured(values, redacted, KEY_EDITOR_TAB_SIZE,
                String.valueOf(settings.editorTabSize()));
        putCaptured(values, redacted, KEY_EDITOR_INDENT_WITH_TABS,
                bool(settings.editorIndentWithTabs()));
        putCaptured(values, redacted, KEY_EDITOR_AUTO_INDENT,
                bool(settings.editorAutoIndent()));
        putCaptured(values, redacted, KEY_EDITOR_AUTO_CLOSE_BRACKETS,
                bool(settings.editorAutoCloseBrackets()));
        putCaptured(values, redacted, KEY_EDITOR_AUTO_CLOSE_QUOTES,
                bool(settings.editorAutoCloseQuotes()));
        putCaptured(values, redacted, KEY_EDITOR_HIGHLIGHT_CURRENT_LINE,
                bool(settings.editorHighlightCurrentLine()));
        putCaptured(values, redacted, KEY_EDITOR_SHOW_WHITESPACE,
                bool(settings.editorShowWhitespace()));
        putCaptured(values, redacted, KEY_WORKSPACE_REMEMBER_LAST,
                bool(settings.rememberLastWorkspace()));
        putCaptured(values, redacted, KEY_WORKSPACE_RESTORE_OPEN_FILES,
                bool(settings.restoreOpenFiles()));
        putCaptured(values, redacted, KEY_WORKSPACE_SHOW_MISSING,
                bool(settings.showMissingWorkspaces()));
        putCaptured(values, redacted, KEY_WORKSPACE_VALIDATE_ON_STARTUP,
                bool(settings.validateWorkspacesOnStartup()));
        putCaptured(values, redacted, KEY_WORKSPACE_SORT,
                settings.workspaceSortMode().name());
        putCaptured(values, redacted, KEY_AI_ENABLED, bool(settings.aiEnabled()));
        putCaptured(values, redacted, KEY_AI_MODE, settings.aiDefaultMode());
        putCaptured(values, redacted, KEY_AI_PROVIDER, settings.aiProviderId());
        putCaptured(values, redacted, KEY_AI_MODEL, settings.aiModelId());
        putCaptured(values, redacted, KEY_AI_PROJECT_CONTEXT,
                bool(settings.aiProjectContext()));
        putCaptured(values, redacted, KEY_AI_INCLUDE_OPEN_FILE,
                bool(settings.aiIncludeOpenFile()));
        putCaptured(values, redacted, KEY_AI_INCLUDE_PROJECT_FILES,
                bool(settings.aiIncludeProjectFiles()));
        putCaptured(values, redacted, KEY_AI_DEFAULT_PERFORMANCE,
                settings.aiDefaultPerformance().getId());
        putCaptured(values, redacted, KEY_AI_REQUIRE_CONFIRMATION,
                bool(settings.aiRequireConfirmation()));
        putCaptured(values, redacted, KEY_TERMINAL_FONT_SIZE,
                String.valueOf(settings.terminalFontSize()));
        putCaptured(values, redacted, KEY_TERMINAL_CURSOR_STYLE,
                String.valueOf(settings.terminalCursorStyle()));
        putCaptured(values, redacted, KEY_TERMINAL_CURSOR_BLINK,
                bool(settings.terminalCursorBlink()));
        putCaptured(values, redacted, KEY_TERMINAL_SCROLLBACK,
                String.valueOf(settings.terminalScrollbackRows()));
        putCaptured(values, redacted, KEY_NOTIFICATIONS_ENABLED,
                bool(settings.notificationsEnabled()));
        putCaptured(values, redacted, KEY_NOTIFICATIONS_AI, bool(settings.notificationsAi()));
        return new AppSettingsBackup(Status.VALID, values, Collections.emptyList(),
                Collections.emptyList(), redacted);
    }

    @NonNull
    public static AppSettingsBackup parse(@Nullable JSONObject object) {
        if (object == null) {
            return invalid();
        }
        try {
            Object schemaValue = object.opt("schemaVersion");
            if (!(schemaValue instanceof Number)) {
                return invalid();
            }
            double schema = ((Number) schemaValue).doubleValue();
            if (schema != Math.rint(schema) || schema < 1 || schema > SCHEMA_VERSION) {
                return invalid();
            }
            JSONObject rawValues = object.optJSONObject("values");
            if (rawValues == null || rawValues.length() > MAX_VALUES) {
                return invalid();
            }
            Map<String, String> values = new LinkedHashMap<>();
            List<String> invalidKeys = new ArrayList<>();
            List<String> ignoredKeys = new ArrayList<>();
            Iterator<String> keys = rawValues.keys();
            while (keys.hasNext()) {
                String key = keys.next();
                if (!KNOWN_KEYS.contains(key)) {
                    ignoredKeys.add(key);
                    continue;
                }
                Object raw = rawValues.opt(key);
                if (!(raw instanceof String)) {
                    invalidKeys.add(key);
                    continue;
                }
                String normalized = normalize(key, (String) raw);
                if (normalized == null) {
                    invalidKeys.add(key);
                } else {
                    values.put(key, normalized);
                }
            }
            Status status = invalidKeys.isEmpty()
                    ? Status.VALID
                    : (values.isEmpty() ? Status.INVALID : Status.PARTIAL);
            return new AppSettingsBackup(status, values, invalidKeys, ignoredKeys,
                    Collections.emptyList());
        } catch (RuntimeException e) {
            return invalid();
        }
    }

    @NonNull
    public static AppSettingsBackup invalid() {
        return new AppSettingsBackup(Status.INVALID, Collections.emptyMap(),
                Collections.emptyList(), Collections.emptyList(), Collections.emptyList());
    }

    /** Writes every validated non-theme preference and returns how many were applied. */
    public int applyTo(@NonNull AppSettings settings) {
        int applied = 0;
        for (Map.Entry<String, String> entry : values.entrySet()) {
            String key = entry.getKey();
            if (KEY_THEME_MODE.equals(key)) {
                continue;
            }
            String normalized = normalize(key, entry.getValue());
            if (normalized == null) {
                continue;
            }
            if (applyOne(settings, key, normalized)) {
                applied++;
            }
        }
        return applied;
    }

    @NonNull
    public JSONObject toJson() {
        try {
            JSONObject root = new JSONObject();
            root.put("schemaVersion", SCHEMA_VERSION);
            root.put("values", new JSONObject(values));
            return root;
        } catch (JSONException e) {
            throw new IllegalStateException("Unable to serialize app settings", e);
        }
    }

    @NonNull
    public Status getStatus() {
        return status;
    }

    @NonNull
    public Map<String, String> getValues() {
        return values;
    }

    public boolean hasApplicableValues() {
        return !values.isEmpty();
    }

    @Nullable
    public String themeMode() {
        return values.get(KEY_THEME_MODE);
    }

    @NonNull
    public List<String> getInvalidKeys() {
        return invalidKeys;
    }

    @NonNull
    public List<String> getIgnoredKeys() {
        return ignoredKeys;
    }

    @NonNull
    public List<String> getRedactedKeys() {
        return redactedKeys;
    }

    private static void putCaptured(@NonNull Map<String, String> values,
                                    @NonNull List<String> redacted,
                                    @NonNull String key, @NonNull String rawValue) {
        if (SecretRedactor.redact(rawValue).isRedacted()) {
            redacted.add(key);
            return;
        }
        String normalized = normalize(key, rawValue);
        if (normalized != null) {
            values.put(key, normalized);
        }
    }

    @Nullable
    private static String normalize(@NonNull String key, @NonNull String raw) {
        String value = raw.trim();
        if (value.length() > MAX_VALUE_CHARS) {
            return null;
        }
        switch (key) {
            case KEY_THEME_MODE:
                return ThemePrefs.MODE_LIGHT.equals(value)
                        || ThemePrefs.MODE_DARK.equals(value)
                        || ThemePrefs.MODE_SYSTEM.equals(value) ? value : null;
            case KEY_ACCENT:
                return isAccent(value) ? value : null;
            case KEY_DYNAMIC_COLOR:
            case KEY_REDUCE_MOTION:
            case KEY_EDITOR_WORD_WRAP:
            case KEY_EDITOR_LINE_NUMBERS:
            case KEY_EDITOR_SYNTAX_HIGHLIGHT:
            case KEY_EDITOR_INDENT_WITH_TABS:
            case KEY_EDITOR_AUTO_INDENT:
            case KEY_EDITOR_AUTO_CLOSE_BRACKETS:
            case KEY_EDITOR_AUTO_CLOSE_QUOTES:
            case KEY_EDITOR_HIGHLIGHT_CURRENT_LINE:
            case KEY_EDITOR_SHOW_WHITESPACE:
            case KEY_WORKSPACE_REMEMBER_LAST:
            case KEY_WORKSPACE_RESTORE_OPEN_FILES:
            case KEY_WORKSPACE_SHOW_MISSING:
            case KEY_WORKSPACE_VALIDATE_ON_STARTUP:
            case KEY_AI_ENABLED:
            case KEY_AI_PROJECT_CONTEXT:
            case KEY_AI_INCLUDE_OPEN_FILE:
            case KEY_AI_INCLUDE_PROJECT_FILES:
            case KEY_AI_REQUIRE_CONFIRMATION:
            case KEY_TERMINAL_CURSOR_BLINK:
            case KEY_NOTIFICATIONS_ENABLED:
            case KEY_NOTIFICATIONS_AI:
                return parseStrictBoolean(value);
            case KEY_EDITOR_FONT_SIZE:
                return parseBoundedInt(value, AppSettings.EDITOR_FONT_SIZE_MIN,
                        AppSettings.EDITOR_FONT_SIZE_MAX);
            case KEY_EDITOR_TAB_SIZE:
                return parseTabSize(value);
            case KEY_TERMINAL_FONT_SIZE:
                return parseBoundedInt(value, AppSettings.TERMINAL_FONT_SIZE_MIN,
                        AppSettings.TERMINAL_FONT_SIZE_MAX);
            case KEY_TERMINAL_CURSOR_STYLE:
                return parseCursorStyle(value);
            case KEY_TERMINAL_SCROLLBACK:
                return parseScrollback(value);
            case KEY_WORKSPACE_SORT:
                try {
                    return SortMode.valueOf(value.toUpperCase(Locale.ROOT)).name();
                } catch (IllegalArgumentException e) {
                    return null;
                }
            case KEY_AI_MODE:
                if (AppSettings.AI_MODE_CHAT.equalsIgnoreCase(value)) {
                    return AppSettings.AI_MODE_CHAT;
                }
                if (AppSettings.AI_MODE_AGENT.equalsIgnoreCase(value)) {
                    return AppSettings.AI_MODE_AGENT;
                }
                return null;
            case KEY_AI_PROVIDER:
            case KEY_AI_MODEL:
                if (value.isEmpty()) {
                    return "";
                }
                String sanitized = AppSettings.sanitizedAiIdentifier(value);
                return sanitized.equals(value) ? sanitized : null;
            case KEY_AI_DEFAULT_PERFORMANCE:
                return normalizePerformance(value);
            default:
                return null;
        }
    }

    private static boolean applyOne(@NonNull AppSettings settings, @NonNull String key,
                                    @NonNull String value) {
        switch (key) {
            case KEY_ACCENT:
                settings.accentColor(value);
                return true;
            case KEY_DYNAMIC_COLOR:
                settings.dynamicColor(Boolean.parseBoolean(value));
                return true;
            case KEY_REDUCE_MOTION:
                settings.reduceMotion(Boolean.parseBoolean(value));
                return true;
            case KEY_EDITOR_FONT_SIZE:
                settings.editorFontSize(Integer.parseInt(value));
                return true;
            case KEY_EDITOR_WORD_WRAP:
                settings.editorWordWrap(Boolean.parseBoolean(value));
                return true;
            case KEY_EDITOR_LINE_NUMBERS:
                settings.editorLineNumbers(Boolean.parseBoolean(value));
                return true;
            case KEY_EDITOR_SYNTAX_HIGHLIGHT:
                settings.editorSyntaxHighlight(Boolean.parseBoolean(value));
                return true;
            case KEY_EDITOR_TAB_SIZE:
                settings.editorTabSize(Integer.parseInt(value));
                return true;
            case KEY_EDITOR_INDENT_WITH_TABS:
                settings.editorIndentWithTabs(Boolean.parseBoolean(value));
                return true;
            case KEY_EDITOR_AUTO_INDENT:
                settings.editorAutoIndent(Boolean.parseBoolean(value));
                return true;
            case KEY_EDITOR_AUTO_CLOSE_BRACKETS:
                settings.editorAutoCloseBrackets(Boolean.parseBoolean(value));
                return true;
            case KEY_EDITOR_AUTO_CLOSE_QUOTES:
                settings.editorAutoCloseQuotes(Boolean.parseBoolean(value));
                return true;
            case KEY_EDITOR_HIGHLIGHT_CURRENT_LINE:
                settings.editorHighlightCurrentLine(Boolean.parseBoolean(value));
                return true;
            case KEY_EDITOR_SHOW_WHITESPACE:
                settings.editorShowWhitespace(Boolean.parseBoolean(value));
                return true;
            case KEY_WORKSPACE_REMEMBER_LAST:
                settings.rememberLastWorkspace(Boolean.parseBoolean(value));
                return true;
            case KEY_WORKSPACE_RESTORE_OPEN_FILES:
                settings.restoreOpenFiles(Boolean.parseBoolean(value));
                return true;
            case KEY_WORKSPACE_SHOW_MISSING:
                settings.showMissingWorkspaces(Boolean.parseBoolean(value));
                return true;
            case KEY_WORKSPACE_VALIDATE_ON_STARTUP:
                settings.validateWorkspacesOnStartup(Boolean.parseBoolean(value));
                return true;
            case KEY_WORKSPACE_SORT:
                settings.workspaceSortMode(SortMode.valueOf(value));
                return true;
            case KEY_AI_ENABLED:
                settings.aiEnabled(Boolean.parseBoolean(value));
                return true;
            case KEY_AI_MODE:
                settings.aiDefaultMode(value);
                return true;
            case KEY_AI_PROVIDER:
                settings.aiProviderId(value);
                return true;
            case KEY_AI_MODEL:
                settings.aiModelId(value);
                return true;
            case KEY_AI_PROJECT_CONTEXT:
                settings.aiProjectContext(Boolean.parseBoolean(value));
                return true;
            case KEY_AI_INCLUDE_OPEN_FILE:
                settings.aiIncludeOpenFile(Boolean.parseBoolean(value));
                return true;
            case KEY_AI_INCLUDE_PROJECT_FILES:
                settings.aiIncludeProjectFiles(Boolean.parseBoolean(value));
                return true;
            case KEY_AI_DEFAULT_PERFORMANCE:
                settings.aiDefaultPerformance(AiPerformanceLevel.parse(value));
                return true;
            case KEY_AI_REQUIRE_CONFIRMATION:
                settings.aiRequireConfirmation(Boolean.parseBoolean(value));
                return true;
            case KEY_TERMINAL_FONT_SIZE:
                settings.terminalFontSize(Integer.parseInt(value));
                return true;
            case KEY_TERMINAL_CURSOR_STYLE:
                settings.terminalCursorStyle(Integer.parseInt(value));
                return true;
            case KEY_TERMINAL_CURSOR_BLINK:
                settings.terminalCursorBlink(Boolean.parseBoolean(value));
                return true;
            case KEY_TERMINAL_SCROLLBACK:
                settings.terminalScrollbackRows(Integer.parseInt(value));
                return true;
            case KEY_NOTIFICATIONS_ENABLED:
                settings.notificationsEnabled(Boolean.parseBoolean(value));
                return true;
            case KEY_NOTIFICATIONS_AI:
                settings.notificationsAi(Boolean.parseBoolean(value));
                return true;
            default:
                return false;
        }
    }

    private static boolean isAccent(@NonNull String value) {
        return AppSettings.ACCENT_BLUE.equals(value)
                || AppSettings.ACCENT_TEAL.equals(value)
                || AppSettings.ACCENT_GREEN.equals(value)
                || AppSettings.ACCENT_INDIGO.equals(value)
                || AppSettings.ACCENT_ORANGE.equals(value);
    }

    @Nullable
    private static String parseStrictBoolean(@NonNull String value) {
        if ("true".equalsIgnoreCase(value)) {
            return "true";
        }
        if ("false".equalsIgnoreCase(value)) {
            return "false";
        }
        return null;
    }

    @Nullable
    private static String parseBoundedInt(@NonNull String value, int min, int max) {
        try {
            int parsed = Integer.parseInt(value);
            return parsed >= min && parsed <= max ? String.valueOf(parsed) : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    @Nullable
    private static String parseCursorStyle(@NonNull String value) {
        return parseBoundedInt(value,
                AppSettings.TERMINAL_CURSOR_STYLE_BLOCK, AppSettings.TERMINAL_CURSOR_STYLE_BAR);
    }

    @Nullable
    private static String parseScrollback(@NonNull String value) {
        try {
            int parsed = Integer.parseInt(value);
            if (parsed == 500 || parsed == 1000 || parsed == 5000 || parsed == 10000) {
                return String.valueOf(parsed);
            }
            return null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** Only the offered indent widths survive a backup round trip. */
    @Nullable
    private static String parseTabSize(@NonNull String value) {
        try {
            int parsed = Integer.parseInt(value);
            if (parsed == AppSettings.EDITOR_TAB_SIZE_MIN
                    || parsed == AppSettings.EDITOR_TAB_SIZE_DEFAULT
                    || parsed == AppSettings.EDITOR_TAB_SIZE_MAX) {
                return String.valueOf(parsed);
            }
            return null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** Only the three offered effort levels survive a backup round trip. */
    @Nullable
    private static String normalizePerformance(@NonNull String value) {
        String lower = value.toLowerCase(Locale.ROOT);
        for (AiPerformanceLevel level : AiPerformanceLevel.values()) {
            if (level.getId().equals(lower)) {
                return level.getId();
            }
        }
        return null;
    }

    @NonNull
    private static String bool(boolean value) {
        return value ? "true" : "false";
    }
}

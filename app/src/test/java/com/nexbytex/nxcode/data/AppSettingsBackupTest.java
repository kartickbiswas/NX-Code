package com.nexbytex.nxcode.data;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.nexbytex.nxcode.ai.AiPerformanceLevel;
import com.nexbytex.nxcode.data.model.SortMode;

import org.json.JSONObject;
import org.junit.Test;

import java.util.Map;

public class AppSettingsBackupTest {

    private static final String AWS_KEY = "AKIAABCDEFGHIJKLMNOP";

    @Test
    public void captureIncludesOnlyAllowListedPreferences() {
        AppSettings settings = AppSettings.inMemory();
        settings.accentColor(AppSettings.ACCENT_TEAL);
        settings.dynamicColor(true);
        settings.reduceMotion(true);
        settings.editorFontSize(16);
        settings.editorWordWrap(true);
        settings.editorLineNumbers(false);
        settings.editorSyntaxHighlight(false);
        settings.rememberLastWorkspace(false);
        settings.restoreOpenFiles(false);
        settings.showMissingWorkspaces(false);
        settings.validateWorkspacesOnStartup(false);
        settings.workspaceSortMode(SortMode.NAME);
        settings.aiEnabled(true);
        settings.aiDefaultMode(AppSettings.AI_MODE_AGENT);
        settings.aiProviderId("openai");
        settings.aiModelId("gpt-4o");
        settings.aiProjectContext(true);
        settings.aiIncludeOpenFile(true);
        settings.aiIncludeProjectFiles(true);
        settings.aiRequireConfirmation(false);
        settings.terminalFontSize(19);
        settings.terminalCursorStyle(AppSettings.TERMINAL_CURSOR_STYLE_BAR);
        settings.terminalCursorBlink(true);
        settings.terminalScrollbackRows(1000);
        settings.aiPermissionGranted("workspace.write", true);

        AppSettingsBackup backup = AppSettingsBackup.capture(settings, ThemePrefs.MODE_DARK);

        assertEquals(AppSettingsBackup.Status.VALID, backup.getStatus());
        assertEquals(ThemePrefs.MODE_DARK, backup.themeMode());
        Map<String, String> values = backup.getValues();
        assertEquals(AppSettings.ACCENT_TEAL, values.get(AppSettingsBackup.KEY_ACCENT));
        assertEquals("true", values.get(AppSettingsBackup.KEY_DYNAMIC_COLOR));
        assertEquals("16", values.get(AppSettingsBackup.KEY_EDITOR_FONT_SIZE));
        assertEquals("NAME", values.get(AppSettingsBackup.KEY_WORKSPACE_SORT));
        assertEquals(AppSettings.AI_MODE_AGENT, values.get(AppSettingsBackup.KEY_AI_MODE));
        assertEquals("openai", values.get(AppSettingsBackup.KEY_AI_PROVIDER));
        assertEquals("gpt-4o", values.get(AppSettingsBackup.KEY_AI_MODEL));
        // Terminal preferences are applied by the terminal screens and are portable.
        assertEquals("19", values.get(AppSettingsBackup.KEY_TERMINAL_FONT_SIZE));
        assertEquals("2", values.get(AppSettingsBackup.KEY_TERMINAL_CURSOR_STYLE));
        assertEquals("true", values.get(AppSettingsBackup.KEY_TERMINAL_CURSOR_BLINK));
        assertEquals("1000", values.get(AppSettingsBackup.KEY_TERMINAL_SCROLLBACK));
        // Storage roots and AI tool approvals remain device-bound.
        for (String key : values.keySet()) {
            assertFalse(key.startsWith(AppSettings.KEY_AI_PERMISSION_PREFIX));
        }
        assertTrue(backup.getRedactedKeys().isEmpty());
        assertTrue(backup.getInvalidKeys().isEmpty());
    }

    @Test
    public void aiContextPreferencesAndPerformanceRoundTripThroughBackup() {
        AppSettings settings = AppSettings.inMemory();
        settings.aiIncludeOpenFile(true);
        settings.aiIncludeProjectFiles(true);
        settings.aiDefaultPerformance(AiPerformanceLevel.DEEP);

        AppSettingsBackup backup = AppSettingsBackup.capture(settings, ThemePrefs.MODE_DARK);

        assertEquals("true", backup.getValues().get(AppSettingsBackup.KEY_AI_INCLUDE_OPEN_FILE));
        assertEquals("true",
                backup.getValues().get(AppSettingsBackup.KEY_AI_INCLUDE_PROJECT_FILES));
        assertEquals("deep", backup.getValues().get(AppSettingsBackup.KEY_AI_DEFAULT_PERFORMANCE));

        AppSettings target = AppSettings.inMemory();
        backup.applyTo(target);

        assertTrue(target.aiIncludeOpenFile());
        assertTrue(target.aiIncludeProjectFiles());
        assertEquals(AiPerformanceLevel.DEEP, target.aiDefaultPerformance());
        // Approvals remain excluded even though the surrounding AI settings restore.
        for (String key : backup.getValues().keySet()) {
            assertFalse(key.startsWith(AppSettings.KEY_AI_PERMISSION_PREFIX));
        }
    }

    @Test
    public void notificationPreferencesRoundTripAndApply() {
        AppSettings source = AppSettings.inMemory();
        source.notificationsEnabled(false);
        source.notificationsAi(false);

        AppSettingsBackup backup = AppSettingsBackup.capture(source, ThemePrefs.MODE_DARK);
        assertEquals("false", backup.getValues().get(AppSettingsBackup.KEY_NOTIFICATIONS_ENABLED));
        assertEquals("false", backup.getValues().get(AppSettingsBackup.KEY_NOTIFICATIONS_AI));

        AppSettings target = AppSettings.inMemory();
        target.notificationsEnabled(true);
        target.notificationsAi(true);
        backup.applyTo(target);

        assertFalse(target.notificationsEnabled());
        assertFalse(target.notificationsAi());
    }

    @Test
    public void notificationDefaultsAreOnForAFreshInstall() {
        AppSettings settings = AppSettings.inMemory();
        assertTrue(settings.notificationsEnabled());
        assertTrue(settings.notificationsAi());
    }

    @Test
    public void invalidPerformanceIsRejectedAndLeavesTheCurrentLevelUntouched() throws Exception {
        JSONObject section = new JSONObject("{"
                + "\"schemaVersion\":1,"
                + "\"values\":{"
                + "\"ai_default_performance\":\"turbo\","
                + "\"editor_font_size\":\"17\""
                + "}}");

        AppSettingsBackup backup = AppSettingsBackup.parse(section);
        AppSettings target = AppSettings.inMemory();
        target.aiDefaultPerformance(AiPerformanceLevel.FAST);

        assertEquals(AppSettingsBackup.Status.PARTIAL, backup.getStatus());
        assertTrue(backup.getInvalidKeys()
                .contains(AppSettingsBackup.KEY_AI_DEFAULT_PERFORMANCE));
        assertEquals(1, backup.applyTo(target));
        assertEquals(AiPerformanceLevel.FAST, target.aiDefaultPerformance());
        assertEquals(17, target.editorFontSize());
    }

    @Test
    public void legacyContextKeysNowRestoreTheirRealSetting() throws Exception {
        JSONObject section = new JSONObject("{"
                + "\"schemaVersion\":1,"
                + "\"values\":{"
                + "\"ai_include_open_file\":\"true\","
                + "\"ai_include_project_files\":\"true\","
                + "\"editor_font_size\":\"17\""
                + "}}");

        AppSettingsBackup backup = AppSettingsBackup.parse(section);
        AppSettings target = AppSettings.inMemory();

        assertEquals(AppSettingsBackup.Status.VALID, backup.getStatus());
        assertEquals(3, backup.applyTo(target));
        assertTrue(target.aiIncludeOpenFile());
        assertTrue(target.aiIncludeProjectFiles());
        assertEquals(17, target.editorFontSize());
    }

    @Test
    public void jsonRoundTripPreservesValuesAndTheme() {
        AppSettings settings = AppSettings.inMemory();
        settings.editorFontSize(17);
        settings.aiDefaultMode(AppSettings.AI_MODE_AGENT);
        settings.aiProviderId("local");
        AppSettingsBackup original =
                AppSettingsBackup.capture(settings, ThemePrefs.MODE_LIGHT);

        AppSettingsBackup parsed = AppSettingsBackup.parse(original.toJson());

        assertEquals(AppSettingsBackup.Status.VALID, parsed.getStatus());
        assertEquals(AppSettingsBackup.SCHEMA_VERSION,
                original.toJson().optInt("schemaVersion"));
        assertEquals(original.getValues().size(), parsed.getValues().size());
        assertEquals("17", parsed.getValues().get(AppSettingsBackup.KEY_EDITOR_FONT_SIZE));
        assertEquals(AppSettings.AI_MODE_AGENT,
                parsed.getValues().get(AppSettingsBackup.KEY_AI_MODE));
        assertEquals(ThemePrefs.MODE_LIGHT, parsed.themeMode());
        assertTrue(parsed.hasApplicableValues());
        assertTrue(parsed.getInvalidKeys().isEmpty());
        assertTrue(parsed.getIgnoredKeys().isEmpty());
    }

    @Test
    public void applyToRestoresPreferencesButNotTheme() {
        AppSettings source = AppSettings.inMemory();
        source.accentColor(AppSettings.ACCENT_ORANGE);
        source.editorFontSize(20);
        source.editorWordWrap(true);
        source.workspaceSortMode(SortMode.CREATED);
        source.aiEnabled(true);
        source.aiProviderId("openai");
        AppSettingsBackup backup = AppSettingsBackup.capture(source, ThemePrefs.MODE_DARK);

        AppSettings target = AppSettings.inMemory();
        int applied = backup.applyTo(target);

        assertEquals(ThemePrefs.MODE_DARK, backup.themeMode());
        // capture() snapshots the whole allow-list; applyTo() skips only the theme.
        assertEquals(backup.getValues().size() - 1, applied);
        assertEquals(AppSettings.ACCENT_ORANGE, target.accentColor());
        assertEquals(20, target.editorFontSize());
        assertTrue(target.editorWordWrap());
        assertEquals(SortMode.CREATED, target.workspaceSortMode());
        assertTrue(target.aiEnabled());
        assertEquals("openai", target.aiProviderId());
    }

    @Test
    public void terminalPreferencesRoundTripAndApply() {
        AppSettings source = AppSettings.inMemory();
        source.terminalFontSize(18);
        source.terminalCursorStyle(AppSettings.TERMINAL_CURSOR_STYLE_UNDERLINE);
        source.terminalCursorBlink(true);
        source.terminalScrollbackRows(10000);

        AppSettingsBackup parsed = AppSettingsBackup.parse(
                AppSettingsBackup.capture(source, ThemePrefs.MODE_DARK).toJson());
        AppSettings target = AppSettings.inMemory();
        target.terminalFontSize(12);
        int applied = parsed.applyTo(target);

        assertEquals(AppSettingsBackup.Status.VALID, parsed.getStatus());
        assertEquals(parsed.getValues().size() - 1, applied);
        assertEquals(18, target.terminalFontSize());
        assertEquals(AppSettings.TERMINAL_CURSOR_STYLE_UNDERLINE, target.terminalCursorStyle());
        assertTrue(target.terminalCursorBlink());
        assertEquals(10000, target.terminalScrollbackRows());
    }

    @Test
    public void invalidTerminalValuesAreRejectedWithoutTouchingCurrentSettings() throws Exception {
        JSONObject section = new JSONObject("{"
                + "\"schemaVersion\":1,"
                + "\"values\":{"
                + "\"terminal_font_size\":\"99\","
                + "\"terminal_cursor_style\":\"7\","
                + "\"terminal_cursor_blink\":\"yes\","
                + "\"terminal_scrollback\":\"1234\","
                + "\"editor_font_size\":\"17\""
                + "}}");

        AppSettingsBackup backup = AppSettingsBackup.parse(section);
        AppSettings target = AppSettings.inMemory();
        target.terminalFontSize(14);
        target.terminalCursorStyle(AppSettings.TERMINAL_CURSOR_STYLE_BAR);
        target.terminalScrollbackRows(500);

        assertEquals(AppSettingsBackup.Status.PARTIAL, backup.getStatus());
        assertEquals(1, backup.applyTo(target));
        for (String key : new String[]{
                AppSettingsBackup.KEY_TERMINAL_FONT_SIZE,
                AppSettingsBackup.KEY_TERMINAL_CURSOR_STYLE,
                AppSettingsBackup.KEY_TERMINAL_CURSOR_BLINK,
                AppSettingsBackup.KEY_TERMINAL_SCROLLBACK}) {
            assertTrue(backup.getInvalidKeys().contains(key));
        }
        assertEquals(14, target.terminalFontSize());
        assertEquals(AppSettings.TERMINAL_CURSOR_STYLE_BAR, target.terminalCursorStyle());
        assertFalse(target.terminalCursorBlink());
        assertEquals(500, target.terminalScrollbackRows());
        assertEquals(17, target.editorFontSize());
    }

    @Test
    public void terminalOnlySectionLeavesUnrelatedPreferencesUntouched() throws Exception {
        JSONObject section = new JSONObject("{"
                + "\"schemaVersion\":1,"
                + "\"values\":{\"terminal_font_size\":\"20\"}}");
        AppSettings target = AppSettings.inMemory();
        target.accentColor(AppSettings.ACCENT_ORANGE);
        target.editorFontSize(21);

        int applied = AppSettingsBackup.parse(section).applyTo(target);

        assertEquals(1, applied);
        assertEquals(AppSettings.ACCENT_ORANGE, target.accentColor());
        assertEquals(21, target.editorFontSize());
        assertEquals(20, target.terminalFontSize());
    }

    @Test
    public void partialSectionAppliesOnlyValidValuesAndLeavesTheRestUntouched() throws Exception {
        AppSettings target = AppSettings.inMemory();
        target.editorFontSize(13);
        target.editorWordWrap(false);
        JSONObject section = new JSONObject("{"
                + "\"schemaVersion\":1,"
                + "\"values\":{"
                + "\"editor_font_size\":\"99\","
                + "\"editor_word_wrap\":\"true\","
                + "\"theme_mode\":\"sepia\""
                + "}}");

        AppSettingsBackup backup = AppSettingsBackup.parse(section);
        int applied = backup.applyTo(target);

        assertEquals(AppSettingsBackup.Status.PARTIAL, backup.getStatus());
        assertEquals(1, applied);
        assertTrue(backup.getInvalidKeys().contains(AppSettingsBackup.KEY_EDITOR_FONT_SIZE));
        assertTrue(backup.getInvalidKeys().contains(AppSettingsBackup.KEY_THEME_MODE));
        assertEquals(13, target.editorFontSize());
        assertTrue(target.editorWordWrap());
        assertNull(backup.themeMode());
    }

    @Test
    public void allInvalidValuesMakeTheSectionUnusable() {
        JSONObject section = new JSONObject();
        try {
            section.put("schemaVersion", 1);
            section.put("values", new JSONObject("{\"editor_font_size\":\"100\"}"));
        } catch (Exception e) {
            throw new AssertionError(e);
        }

        AppSettingsBackup backup = AppSettingsBackup.parse(section);
        AppSettings target = AppSettings.inMemory();
        target.editorFontSize(15);

        assertEquals(AppSettingsBackup.Status.INVALID, backup.getStatus());
        assertEquals(0, backup.applyTo(target));
        assertEquals(15, target.editorFontSize());
        assertFalse(backup.hasApplicableValues());
    }

    @Test
    public void nonStringAndMissingValuesAreRejectedWithoutThrowing() throws Exception {
        JSONObject section = new JSONObject(
                "{\"schemaVersion\":1,\"values\":{\"editor_font_size\":12}}");

        AppSettingsBackup backup = AppSettingsBackup.parse(section);

        assertEquals(AppSettingsBackup.Status.INVALID, backup.getStatus());
        assertTrue(backup.getInvalidKeys().contains(AppSettingsBackup.KEY_EDITOR_FONT_SIZE));
        assertFalse(backup.hasApplicableValues());
    }

    @Test
    public void missingOrMalformedSectionsAreInvalid() throws Exception {
        assertEquals(AppSettingsBackup.Status.INVALID,
                AppSettingsBackup.parse(null).getStatus());
        assertEquals(AppSettingsBackup.Status.INVALID,
                AppSettingsBackup.parse(new JSONObject()).getStatus());
        assertEquals(AppSettingsBackup.Status.INVALID,
                AppSettingsBackup.parse(new JSONObject("{\"schemaVersion\":1}")).getStatus());
    }

    @Test
    public void newerSectionSchemaIsRejected() throws Exception {
        JSONObject section = new JSONObject(
                "{\"schemaVersion\":2,\"values\":{\"theme_mode\":\"dark\"}}");

        AppSettingsBackup backup = AppSettingsBackup.parse(section);

        assertEquals(AppSettingsBackup.Status.INVALID, backup.getStatus());
        assertFalse(backup.hasApplicableValues());
        assertNull(backup.themeMode());
    }

    @Test
    public void unknownKeysAreIgnoredButValidKeysStillApply() throws Exception {
        JSONObject section = new JSONObject("{"
                + "\"schemaVersion\":1,"
                + "\"values\":{\"future_key\":\"x\",\"theme_mode\":\"dark\"}}");

        AppSettingsBackup backup = AppSettingsBackup.parse(section);

        assertEquals(AppSettingsBackup.Status.VALID, backup.getStatus());
        assertTrue(backup.getIgnoredKeys().contains("future_key"));
        assertEquals(ThemePrefs.MODE_DARK, backup.themeMode());
    }

    @Test
    public void secretLikeValuesAreOmittedAtCapture() {
        AppSettings settings = AppSettings.inMemory();
        settings.aiModelId(AWS_KEY);

        AppSettingsBackup backup = AppSettingsBackup.capture(settings, ThemePrefs.MODE_SYSTEM);

        assertEquals(AppSettingsBackup.Status.VALID, backup.getStatus());
        assertTrue(backup.getRedactedKeys().contains(AppSettingsBackup.KEY_AI_MODEL));
        assertFalse(backup.getValues().containsKey(AppSettingsBackup.KEY_AI_MODEL));
        assertFalse(backup.getValues().containsValue(AWS_KEY));
    }

    @Test
    public void invalidValuesAreNotAppliedEvenWhenHandEditedIntoABackup() throws Exception {
        JSONObject section = new JSONObject("{"
                + "\"schemaVersion\":1,"
                + "\"values\":{\"appearance_accent\":\"neon\",\"workspace_sort_mode\":\"NOPE\","
                + "\"ai_provider_id\":\"bad id\",\"ai_enabled\":\"yes\"}}");

        AppSettingsBackup backup = AppSettingsBackup.parse(section);

        assertEquals(AppSettingsBackup.Status.INVALID, backup.getStatus());
        assertEquals(0, backup.applyTo(AppSettings.inMemory()));
    }

    @Test
    public void editorBehaviourPreferencesRoundTripAndApply() {
        AppSettings source = AppSettings.inMemory();
        source.editorTabSize(8);
        source.editorIndentWithTabs(true);
        source.editorAutoIndent(true);
        source.editorAutoCloseBrackets(true);
        source.editorAutoCloseQuotes(true);
        source.editorHighlightCurrentLine(true);
        source.editorShowWhitespace(true);

        AppSettingsBackup parsed = AppSettingsBackup.parse(
                AppSettingsBackup.capture(source, ThemePrefs.MODE_DARK).toJson());

        assertEquals(AppSettingsBackup.Status.VALID, parsed.getStatus());
        assertTrue(parsed.getInvalidKeys().isEmpty());
        assertEquals("8", parsed.getValues().get(AppSettingsBackup.KEY_EDITOR_TAB_SIZE));
        assertEquals("true",
                parsed.getValues().get(AppSettingsBackup.KEY_EDITOR_INDENT_WITH_TABS));
        assertEquals("true", parsed.getValues().get(AppSettingsBackup.KEY_EDITOR_AUTO_INDENT));
        assertEquals("true",
                parsed.getValues().get(AppSettingsBackup.KEY_EDITOR_AUTO_CLOSE_BRACKETS));
        assertEquals("true",
                parsed.getValues().get(AppSettingsBackup.KEY_EDITOR_AUTO_CLOSE_QUOTES));
        assertEquals("true",
                parsed.getValues().get(AppSettingsBackup.KEY_EDITOR_HIGHLIGHT_CURRENT_LINE));
        assertEquals("true",
                parsed.getValues().get(AppSettingsBackup.KEY_EDITOR_SHOW_WHITESPACE));

        AppSettings target = AppSettings.inMemory();
        parsed.applyTo(target);

        assertEquals(8, target.editorTabSize());
        assertTrue(target.editorIndentWithTabs());
        assertTrue(target.editorAutoIndent());
        assertTrue(target.editorAutoCloseBrackets());
        assertTrue(target.editorAutoCloseQuotes());
        assertTrue(target.editorHighlightCurrentLine());
        assertTrue(target.editorShowWhitespace());
    }

    @Test
    public void unofferedEditorTabSizeIsRejectedWithoutTouchingCurrentSettings()
            throws Exception {
        JSONObject section = new JSONObject("{"
                + "\"schemaVersion\":1,"
                + "\"values\":{\"editor_tab_size\":\"5\",\"editor_auto_indent\":\"true\"}}");

        AppSettingsBackup backup = AppSettingsBackup.parse(section);
        AppSettings target = AppSettings.inMemory();
        target.editorTabSize(2);

        assertEquals(AppSettingsBackup.Status.PARTIAL, backup.getStatus());
        assertEquals(1, backup.applyTo(target));
        assertTrue(backup.getInvalidKeys().contains(AppSettingsBackup.KEY_EDITOR_TAB_SIZE));
        // The stored choice survives a hand-edited backup that offers an invalid width.
        assertEquals(2, target.editorTabSize());
        assertTrue(target.editorAutoIndent());
    }
}

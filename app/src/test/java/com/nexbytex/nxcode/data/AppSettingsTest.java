package com.nexbytex.nxcode.data;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.nexbytex.nxcode.data.model.SortMode;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The editor zoom preference is shared by the Settings stepper and the in-editor zoom
 * controls, so its defaults, persistence and bounds are pinned here.
 */
public class AppSettingsTest {

    @Test
    public void editorFontSizeDefaultsToDocumentedValue() {
        AppSettings settings = AppSettings.inMemory();
        assertEquals(AppSettings.EDITOR_FONT_SIZE_DEFAULT, settings.editorFontSize());
    }

    @Test
    public void editorFontSizePersistsAcrossInstances() {
        Map<String, String> backing = new HashMap<>();
        AppSettings.inMemory(backing).editorFontSize(17);

        // A fresh instance over the same store stands in for an app restart.
        assertEquals(17, AppSettings.inMemory(backing).editorFontSize());
    }

    @Test
    public void editorFontSizeClampsBelowMinimumOnWrite() {
        AppSettings settings = AppSettings.inMemory();
        settings.editorFontSize(AppSettings.EDITOR_FONT_SIZE_MIN - 5);
        assertEquals(AppSettings.EDITOR_FONT_SIZE_MIN, settings.editorFontSize());
    }

    @Test
    public void editorFontSizeClampsAboveMaximumOnWrite() {
        AppSettings settings = AppSettings.inMemory();
        settings.editorFontSize(AppSettings.EDITOR_FONT_SIZE_MAX + 5);
        assertEquals(AppSettings.EDITOR_FONT_SIZE_MAX, settings.editorFontSize());
    }

    @Test
    public void storedOutOfRangeFontSizeClampsOnRead() {
        Map<String, String> backing = new HashMap<>();
        backing.put(AppSettings.KEY_EDITOR_FONT_SIZE, "999");
        assertEquals(AppSettings.EDITOR_FONT_SIZE_MAX,
                AppSettings.inMemory(backing).editorFontSize());

        backing.put(AppSettings.KEY_EDITOR_FONT_SIZE, "1");
        assertEquals(AppSettings.EDITOR_FONT_SIZE_MIN,
                AppSettings.inMemory(backing).editorFontSize());
    }

    @Test
    public void malformedFontSizeFallsBackToDefault() {
        Map<String, String> backing = new HashMap<>();
        backing.put(AppSettings.KEY_EDITOR_FONT_SIZE, "huge");
        assertEquals(AppSettings.EDITOR_FONT_SIZE_DEFAULT,
                AppSettings.inMemory(backing).editorFontSize());
    }

    @Test
    public void zoomWritesDoNotChangeOtherEditorPreferences() {
        AppSettings settings = AppSettings.inMemory();
        settings.editorWordWrap(true);
        settings.editorSyntaxHighlight(false);

        settings.editorFontSize(20);

        assertEquals(20, settings.editorFontSize());
        assertTrue(settings.editorWordWrap());
        assertFalse(settings.editorSyntaxHighlight());
    }

    @Test
    public void editorBehaviourDefaultsMirrorTheExistingEngine() {
        AppSettings settings = AppSettings.inMemory();

        assertEquals(AppSettings.EDITOR_TAB_SIZE_DEFAULT, settings.editorTabSize());
        assertFalse(settings.editorIndentWithTabs());
        assertFalse(settings.editorAutoIndent());
        assertFalse(settings.editorAutoCloseBrackets());
        assertFalse(settings.editorAutoCloseQuotes());
        assertFalse(settings.editorHighlightCurrentLine());
        assertFalse(settings.editorShowWhitespace());
    }

    @Test
    public void editorBehaviourPreferencesPersistAcrossInstances() {
        Map<String, String> backing = new HashMap<>();
        AppSettings first = AppSettings.inMemory(backing);
        first.editorTabSize(2);
        first.editorIndentWithTabs(true);
        first.editorAutoIndent(true);
        first.editorAutoCloseBrackets(true);
        first.editorAutoCloseQuotes(true);
        first.editorHighlightCurrentLine(true);
        first.editorShowWhitespace(true);

        // A fresh instance over the same store stands in for an app restart.
        AppSettings reloaded = AppSettings.inMemory(backing);

        assertEquals(2, reloaded.editorTabSize());
        assertTrue(reloaded.editorIndentWithTabs());
        assertTrue(reloaded.editorAutoIndent());
        assertTrue(reloaded.editorAutoCloseBrackets());
        assertTrue(reloaded.editorAutoCloseQuotes());
        assertTrue(reloaded.editorHighlightCurrentLine());
        assertTrue(reloaded.editorShowWhitespace());
    }

    @Test
    public void everyOfferedTabSizeRoundTrips() {
        AppSettings settings = AppSettings.inMemory();
        int[] offered = {AppSettings.EDITOR_TAB_SIZE_MIN,
                AppSettings.EDITOR_TAB_SIZE_DEFAULT, AppSettings.EDITOR_TAB_SIZE_MAX};
        for (int spaces : offered) {
            settings.editorTabSize(spaces);
            assertEquals(spaces, settings.editorTabSize());
        }
    }

    @Test
    public void unofferedTabSizesFallBackToTheDefaultOnWrite() {
        AppSettings settings = AppSettings.inMemory();

        settings.editorTabSize(3);
        assertEquals(AppSettings.EDITOR_TAB_SIZE_DEFAULT, settings.editorTabSize());

        settings.editorTabSize(64);
        assertEquals(AppSettings.EDITOR_TAB_SIZE_DEFAULT, settings.editorTabSize());
    }

    @Test
    public void malformedOrMissingBehaviourValuesFallBackToDefaults() {
        Map<String, String> backing = new HashMap<>();
        backing.put(AppSettings.KEY_EDITOR_TAB_SIZE, "huge");
        backing.put(AppSettings.KEY_EDITOR_AUTO_INDENT, "maybe");
        backing.put(AppSettings.KEY_EDITOR_AUTO_CLOSE_BRACKETS, "");
        backing.put(AppSettings.KEY_EDITOR_AUTO_CLOSE_QUOTES, "TRUE-ish");
        backing.put(AppSettings.KEY_EDITOR_INDENT_WITH_TABS, "1");
        backing.put(AppSettings.KEY_EDITOR_HIGHLIGHT_CURRENT_LINE, "yes please");
        backing.put(AppSettings.KEY_EDITOR_SHOW_WHITESPACE, "2");

        AppSettings settings = AppSettings.inMemory(backing);

        assertEquals(AppSettings.EDITOR_TAB_SIZE_DEFAULT, settings.editorTabSize());
        assertFalse(settings.editorAutoIndent());
        assertFalse(settings.editorAutoCloseBrackets());
        assertFalse(settings.editorAutoCloseQuotes());
        assertFalse(settings.editorIndentWithTabs());
        assertFalse(settings.editorHighlightCurrentLine());
        assertFalse(settings.editorShowWhitespace());

        // Missing keys behave the same way as malformed ones.
        AppSettings empty = AppSettings.inMemory();
        assertEquals(AppSettings.EDITOR_TAB_SIZE_DEFAULT, empty.editorTabSize());
        assertFalse(empty.editorAutoIndent());
    }

    @Test
    public void malformedBooleanBehaviourValuesCanBeWrittenStrictly() {
        Map<String, String> backing = new HashMap<>();
        AppSettings settings = AppSettings.inMemory(backing);

        settings.editorAutoIndent(true);
        settings.editorShowWhitespace(true);

        assertEquals("true", backing.get(AppSettings.KEY_EDITOR_AUTO_INDENT));
        assertEquals("true", backing.get(AppSettings.KEY_EDITOR_SHOW_WHITESPACE));
        assertTrue(AppSettings.inMemory(backing).editorAutoIndent());
    }

    @Test
    public void behaviourWritesDoNotChangeOtherSections() {
        AppSettings settings = AppSettings.inMemory();
        settings.editorFontSize(18);
        settings.editorLineNumbers(false);
        settings.terminalFontSize(17);
        settings.rememberLastWorkspace(false);

        settings.editorTabSize(8);
        settings.editorAutoIndent(true);
        settings.editorAutoCloseQuotes(true);
        settings.editorHighlightCurrentLine(true);
        settings.editorShowWhitespace(true);

        assertEquals(18, settings.editorFontSize());
        assertFalse(settings.editorLineNumbers());
        assertEquals(17, settings.terminalFontSize());
        assertFalse(settings.rememberLastWorkspace());
    }

    @Test
    public void accentDefaultsToBlue() {
        assertEquals(AppSettings.ACCENT_DEFAULT, AppSettings.inMemory().accentColor());
    }

    @Test
    public void accentPersistsAcrossInstances() {
        Map<String, String> backing = new HashMap<>();
        AppSettings.inMemory(backing).accentColor(AppSettings.ACCENT_TEAL);

        assertEquals(AppSettings.ACCENT_TEAL,
                AppSettings.inMemory(backing).accentColor());
    }

    @Test
    public void unknownAccentFallsBackToDefault() {
        Map<String, String> backing = new HashMap<>();
        backing.put(AppSettings.KEY_ACCENT_COLOR, "not-an-accent");

        assertEquals(AppSettings.ACCENT_DEFAULT,
                AppSettings.inMemory(backing).accentColor());
    }

    @Test
    public void dynamicColorDefaultsOffAndPersists() {
        Map<String, String> backing = new HashMap<>();
        assertFalse(AppSettings.inMemory(backing).dynamicColor());

        AppSettings.inMemory(backing).dynamicColor(true);

        assertTrue(AppSettings.inMemory(backing).dynamicColor());
    }

    @Test
    public void malformedDynamicColorFallsBackToOff() {
        Map<String, String> backing = new HashMap<>();
        backing.put(AppSettings.KEY_DYNAMIC_COLOR, "sometimes");

        assertFalse(AppSettings.inMemory(backing).dynamicColor());
    }

    @Test
    public void reduceMotionDefaultsOffAndPersists() {
        Map<String, String> backing = new HashMap<>();
        assertFalse(AppSettings.inMemory(backing).reduceMotion());

        AppSettings.inMemory(backing).reduceMotion(true);

        assertTrue(AppSettings.inMemory(backing).reduceMotion());
    }

    @Test
    public void malformedReduceMotionFallsBackToOff() {
        Map<String, String> backing = new HashMap<>();
        backing.put(AppSettings.KEY_REDUCE_MOTION, "sometimes");

        assertFalse(AppSettings.inMemory(backing).reduceMotion());
    }

    @Test
    public void appearanceWritesDoNotChangeEditorPreferences() {
        AppSettings settings = AppSettings.inMemory();
        settings.editorFontSize(18);
        settings.editorLineNumbers(false);

        settings.accentColor(AppSettings.ACCENT_INDIGO);
        settings.dynamicColor(true);
        settings.reduceMotion(true);

        assertEquals(18, settings.editorFontSize());
        assertFalse(settings.editorLineNumbers());
    }

    @Test
    public void workspaceDefaultsMirrorExistingBehaviour() {
        AppSettings settings = AppSettings.inMemory();

        assertTrue(settings.rememberLastWorkspace());
        assertTrue(settings.restoreOpenFiles());
        assertTrue(settings.showMissingWorkspaces());
        assertTrue(settings.validateWorkspacesOnStartup());
        assertEquals(SortMode.RECENTLY_OPENED, settings.workspaceSortMode());
    }

    @Test
    public void workspacePreferencesPersistAcrossInstances() {
        Map<String, String> backing = new HashMap<>();
        AppSettings first = AppSettings.inMemory(backing);
        first.rememberLastWorkspace(false);
        first.restoreOpenFiles(false);
        first.showMissingWorkspaces(false);
        first.validateWorkspacesOnStartup(false);
        first.workspaceSortMode(SortMode.STATUS);

        AppSettings reloaded = AppSettings.inMemory(backing);

        assertFalse(reloaded.rememberLastWorkspace());
        assertFalse(reloaded.restoreOpenFiles());
        assertFalse(reloaded.showMissingWorkspaces());
        assertFalse(reloaded.validateWorkspacesOnStartup());
        assertEquals(SortMode.STATUS, reloaded.workspaceSortMode());
    }

    @Test
    public void malformedWorkspaceSortFallsBackToDefault() {
        Map<String, String> backing = new HashMap<>();
        backing.put(AppSettings.KEY_WORKSPACE_SORT, "by-vibes");

        assertEquals(AppSettings.WORKSPACE_SORT_DEFAULT,
                AppSettings.inMemory(backing).workspaceSortMode());
    }

    @Test
    public void malformedWorkspaceSwitchesKeepTheirDefaults() {
        Map<String, String> backing = new HashMap<>();
        backing.put(AppSettings.KEY_REMEMBER_LAST_WORKSPACE, "sometimes");
        backing.put(AppSettings.KEY_RESTORE_OPEN_FILES, "sometimes");
        backing.put(AppSettings.KEY_SHOW_MISSING_WORKSPACES, "sometimes");
        backing.put(AppSettings.KEY_VALIDATE_WORKSPACES_ON_STARTUP, "sometimes");

        AppSettings settings = AppSettings.inMemory(backing);

        assertTrue(settings.rememberLastWorkspace());
        assertTrue(settings.restoreOpenFiles());
        assertTrue(settings.showMissingWorkspaces());
        assertTrue(settings.validateWorkspacesOnStartup());
    }

    @Test
    public void workspaceWritesDoNotChangeOtherSections() {
        AppSettings settings = AppSettings.inMemory();
        settings.editorFontSize(18);
        settings.accentColor(AppSettings.ACCENT_GREEN);

        settings.rememberLastWorkspace(false);
        settings.workspaceSortMode(SortMode.CREATED);

        assertEquals(18, settings.editorFontSize());
        assertEquals(AppSettings.ACCENT_GREEN, settings.accentColor());
    }

    // ------------------------------------------------------------------- terminal

    @Test
    public void terminalDefaultsMatchCurrentTerminalBehaviour() {
        AppSettings settings = AppSettings.inMemory();

        assertEquals(AppSettings.TERMINAL_FONT_SIZE_DEFAULT, settings.terminalFontSize());
        assertEquals(AppSettings.TERMINAL_CURSOR_STYLE_DEFAULT, settings.terminalCursorStyle());
        assertEquals(AppSettings.TERMINAL_CURSOR_BLINK_DEFAULT, settings.terminalCursorBlink());
        assertEquals(AppSettings.TERMINAL_SCROLLBACK_DEFAULT, settings.terminalScrollbackRows());
    }

    @Test
    public void terminalPreferencesPersistAcrossInstances() {
        Map<String, String> backing = new HashMap<>();
        AppSettings first = AppSettings.inMemory(backing);
        first.terminalFontSize(18);
        first.terminalCursorStyle(AppSettings.TERMINAL_CURSOR_STYLE_BAR);
        first.terminalCursorBlink(true);
        first.terminalScrollbackRows(10000);

        AppSettings reloaded = AppSettings.inMemory(backing);

        assertEquals(18, reloaded.terminalFontSize());
        assertEquals(AppSettings.TERMINAL_CURSOR_STYLE_BAR, reloaded.terminalCursorStyle());
        assertTrue(reloaded.terminalCursorBlink());
        assertEquals(10000, reloaded.terminalScrollbackRows());
    }

    @Test
    public void terminalFontSizeClampsOnWriteAndRead() {
        AppSettings settings = AppSettings.inMemory();
        settings.terminalFontSize(AppSettings.TERMINAL_FONT_SIZE_MIN - 3);
        assertEquals(AppSettings.TERMINAL_FONT_SIZE_MIN, settings.terminalFontSize());
        settings.terminalFontSize(AppSettings.TERMINAL_FONT_SIZE_MAX + 3);
        assertEquals(AppSettings.TERMINAL_FONT_SIZE_MAX, settings.terminalFontSize());

        Map<String, String> backing = new HashMap<>();
        backing.put(AppSettings.KEY_TERMINAL_FONT_SIZE, "999");
        assertEquals(AppSettings.TERMINAL_FONT_SIZE_MAX,
                AppSettings.inMemory(backing).terminalFontSize());
        backing.put(AppSettings.KEY_TERMINAL_FONT_SIZE, "huge");
        assertEquals(AppSettings.TERMINAL_FONT_SIZE_DEFAULT,
                AppSettings.inMemory(backing).terminalFontSize());
    }

    @Test
    public void unknownTerminalCursorStyleAndScrollbackFallBackSafely() {
        Map<String, String> backing = new HashMap<>();
        backing.put(AppSettings.KEY_TERMINAL_CURSOR_STYLE, "7");
        backing.put(AppSettings.KEY_TERMINAL_SCROLLBACK, "1234");
        backing.put(AppSettings.KEY_TERMINAL_CURSOR_BLINK, "sometimes");

        AppSettings settings = AppSettings.inMemory(backing);

        assertEquals(AppSettings.TERMINAL_CURSOR_STYLE_DEFAULT, settings.terminalCursorStyle());
        assertEquals(AppSettings.TERMINAL_SCROLLBACK_DEFAULT, settings.terminalScrollbackRows());
        assertFalse(settings.terminalCursorBlink());
    }

    @Test
    public void terminalWritesDoNotChangeOtherSections() {
        AppSettings settings = AppSettings.inMemory();
        settings.editorFontSize(19);
        settings.accentColor(AppSettings.ACCENT_ORANGE);

        settings.terminalFontSize(15);
        settings.terminalCursorStyle(AppSettings.TERMINAL_CURSOR_STYLE_UNDERLINE);
        settings.terminalCursorBlink(true);
        settings.terminalScrollbackRows(500);

        assertEquals(19, settings.editorFontSize());
        assertEquals(AppSettings.ACCENT_ORANGE, settings.accentColor());
        assertEquals(15, settings.terminalFontSize());
        assertEquals(AppSettings.TERMINAL_CURSOR_STYLE_UNDERLINE, settings.terminalCursorStyle());
        assertTrue(settings.terminalCursorBlink());
        assertEquals(500, settings.terminalScrollbackRows());
    }

    // ------------------------------------------------------------------------- AI

    @Test
    public void aiDefaultsAreConservative() {
        AppSettings settings = AppSettings.inMemory();

        assertFalse(settings.aiEnabled());
        assertEquals(AppSettings.AI_MODE_CHAT, settings.aiDefaultMode());
        assertEquals(AppSettings.AI_PROVIDER_NONE, settings.aiProviderId());
        assertEquals(AppSettings.AI_MODEL_NONE, settings.aiModelId());
        assertFalse(settings.aiProjectContext());
        assertFalse(settings.aiIncludeOpenFile());
        assertFalse(settings.aiIncludeProjectFiles());
        assertTrue(settings.aiRequireConfirmation());
        for (String permission : new String[]{
                "workspace.read", "workspace.write", "workspace.create",
                "workspace.delete", "terminal.execute", "network.access"}) {
            assertFalse("deny by default: " + permission,
                    settings.aiPermissionGranted(permission));
        }
    }

    @Test
    public void aiPreferencesPersistAcrossInstances() {
        Map<String, String> backing = new HashMap<>();
        AppSettings first = AppSettings.inMemory(backing);
        first.aiEnabled(true);
        first.aiDefaultMode(AppSettings.AI_MODE_AGENT);
        first.aiProviderId("local.ondevice");
        first.aiModelId("model/v1:small");
        first.aiProjectContext(true);
        first.aiIncludeOpenFile(true);
        first.aiIncludeProjectFiles(true);
        first.aiRequireConfirmation(false);
        first.aiPermissionGranted("workspace.read", true);
        first.aiPermissionGranted("workspace.write", true);

        // A fresh instance over the same store stands in for an app restart.
        AppSettings reloaded = AppSettings.inMemory(backing);

        assertTrue(reloaded.aiEnabled());
        assertEquals(AppSettings.AI_MODE_AGENT, reloaded.aiDefaultMode());
        assertEquals("local.ondevice", reloaded.aiProviderId());
        assertEquals("model/v1:small", reloaded.aiModelId());
        assertTrue(reloaded.aiProjectContext());
        assertTrue(reloaded.aiIncludeOpenFile());
        assertTrue(reloaded.aiIncludeProjectFiles());
        assertFalse(reloaded.aiRequireConfirmation());
        assertTrue(reloaded.aiPermissionGranted("workspace.read"));
        assertTrue(reloaded.aiPermissionGranted("workspace.write"));
    }

    @Test
    public void projectContextFilesAreStoredPerWorkspaceAndBounded() {
        Map<String, String> backing = new HashMap<>();
        AppSettings settings = AppSettings.inMemory(backing);
        settings.aiProjectContextFiles("#001",
                Arrays.asList("app/Main.java", "app/build.gradle"));
        settings.aiProjectContextFiles("#002",
                Collections.singletonList("index.html"));

        assertEquals(Arrays.asList("app/Main.java", "app/build.gradle"),
                settings.aiProjectContextFiles("#001"));
        assertEquals(Collections.singletonList("index.html"),
                settings.aiProjectContextFiles("#002"));
        assertTrue(settings.aiProjectContextFiles("#003").isEmpty());
        assertTrue(settings.aiProjectContextFiles(null).isEmpty());

        List<String> many = new ArrayList<>();
        for (int i = 0; i < 20; i++) {
            many.add("src/F" + i + ".java");
        }
        settings.aiProjectContextFiles("#001", many);
        assertEquals(8, settings.aiProjectContextFiles("#001").size());
    }

    @Test
    public void malformedAiPreferencesFallBackToDefaults() {
        Map<String, String> backing = new HashMap<>();
        backing.put(AppSettings.KEY_AI_ENABLED, "sometimes");
        backing.put(AppSettings.KEY_AI_DEFAULT_MODE, "sideways");
        backing.put(AppSettings.KEY_AI_PROVIDER, "bad provider id");
        backing.put(AppSettings.KEY_AI_MODEL, "line\nbreak");
        backing.put(AppSettings.KEY_AI_PROJECT_CONTEXT, "sometimes");
        backing.put(AppSettings.KEY_AI_INCLUDE_OPEN_FILE, "sometimes");
        backing.put(AppSettings.KEY_AI_INCLUDE_PROJECT_FILES, "sometimes");
        backing.put(AppSettings.KEY_AI_REQUIRE_CONFIRMATION, "sometimes");
        backing.put(AppSettings.KEY_AI_PERMISSION_PREFIX + "workspace.read", "yes");

        AppSettings settings = AppSettings.inMemory(backing);

        assertFalse(settings.aiEnabled());
        assertEquals(AppSettings.AI_MODE_DEFAULT, settings.aiDefaultMode());
        assertEquals(AppSettings.AI_PROVIDER_NONE, settings.aiProviderId());
        assertEquals(AppSettings.AI_MODEL_NONE, settings.aiModelId());
        assertFalse(settings.aiProjectContext());
        assertFalse(settings.aiIncludeOpenFile());
        assertFalse(settings.aiIncludeProjectFiles());
        assertTrue(settings.aiRequireConfirmation());
        assertFalse(settings.aiPermissionGranted("workspace.read"));
    }

    @Test
    public void invalidAiIdentifiersAreStoredAsUnset() {
        AppSettings settings = AppSettings.inMemory();

        settings.aiProviderId("not a provider");
        assertEquals(AppSettings.AI_PROVIDER_NONE, settings.aiProviderId());
        settings.aiModelId("   ");
        assertEquals(AppSettings.AI_MODEL_NONE, settings.aiModelId());
        settings.aiProviderId(null);
        assertEquals(AppSettings.AI_PROVIDER_NONE, settings.aiProviderId());
    }

    @Test
    public void invalidPermissionIdsAreIgnored() {
        AppSettings settings = AppSettings.inMemory();

        settings.aiPermissionGranted("Workspace.Read", true);
        settings.aiPermissionGranted("", true);
        settings.aiPermissionGranted(null, true);
        settings.aiPermissionGranted("workspace.read\ninjected", true);

        assertFalse(settings.aiPermissionGranted("Workspace.Read"));
        assertFalse(settings.aiPermissionGranted(""));
        assertFalse(settings.aiPermissionGranted(null));
        assertFalse(settings.aiPermissionGranted("workspace.read\ninjected"));
    }

    @Test
    public void aiWritesDoNotChangeOtherSections() {
        AppSettings settings = AppSettings.inMemory();
        settings.editorFontSize(18);
        settings.rememberLastWorkspace(false);

        settings.aiEnabled(true);
        settings.aiProjectContext(true);
        settings.aiPermissionGranted("workspace.read", true);

        assertEquals(18, settings.editorFontSize());
        assertFalse(settings.rememberLastWorkspace());
    }
}

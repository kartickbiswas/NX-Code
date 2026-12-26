package com.nexbytex.nxcode.ui.settings;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.nexbytex.nxcode.data.model.WorkspaceRecord;

import org.junit.Test;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Project Settings rules: entry-file validation (the only configuration the app honours
 * at runtime) and the merge that must never drop configuration keys this screen does not
 * understand.
 */
public class ProjectSettingsEditorTest {

    // ------------------------------------------------------------ validateEntry

    @Test
    public void blankEntryFallsBackToDiscovery() {
        assertEquals(ProjectSettingsEditor.EntryOutcome.DEFAULT,
                ProjectSettingsEditor.validateEntry(null));
        assertEquals(ProjectSettingsEditor.EntryOutcome.DEFAULT,
                ProjectSettingsEditor.validateEntry(""));
        assertEquals(ProjectSettingsEditor.EntryOutcome.DEFAULT,
                ProjectSettingsEditor.validateEntry("   "));
    }

    @Test
    public void safeRelativeHtmlPathsAreAccepted() {
        assertEquals(ProjectSettingsEditor.EntryOutcome.OK,
                ProjectSettingsEditor.validateEntry("index.html"));
        assertEquals(ProjectSettingsEditor.EntryOutcome.OK,
                ProjectSettingsEditor.validateEntry("site/main.htm"));
        assertEquals(ProjectSettingsEditor.EntryOutcome.OK,
                ProjectSettingsEditor.validateEntry("  docs/index.HTML  "));
    }

    @Test
    public void traversalAndAbsolutePathsAreRejected() {
        assertEquals(ProjectSettingsEditor.EntryOutcome.INVALID_PATH,
                ProjectSettingsEditor.validateEntry("../outside.html"));
        assertEquals(ProjectSettingsEditor.EntryOutcome.INVALID_PATH,
                ProjectSettingsEditor.validateEntry("site/../../etc.html"));
        assertEquals(ProjectSettingsEditor.EntryOutcome.INVALID_PATH,
                ProjectSettingsEditor.validateEntry("/index.html"));
        assertEquals(ProjectSettingsEditor.EntryOutcome.INVALID_PATH,
                ProjectSettingsEditor.validateEntry("C:\\index.html"));
        assertEquals(ProjectSettingsEditor.EntryOutcome.INVALID_PATH,
                ProjectSettingsEditor.validateEntry("sub\\index.html"));
        assertEquals(ProjectSettingsEditor.EntryOutcome.INVALID_PATH,
                ProjectSettingsEditor.validateEntry("%2e%2e/index.html"));
        assertEquals(ProjectSettingsEditor.EntryOutcome.INVALID_PATH,
                ProjectSettingsEditor.validateEntry("index.html?x=1"));
        assertEquals(ProjectSettingsEditor.EntryOutcome.INVALID_PATH,
                ProjectSettingsEditor.validateEntry("https://example.com/a.html"));
    }

    @Test
    public void nonHtmlEntryIsRejected() {
        assertEquals(ProjectSettingsEditor.EntryOutcome.NOT_HTML,
                ProjectSettingsEditor.validateEntry("app.js"));
        assertEquals(ProjectSettingsEditor.EntryOutcome.NOT_HTML,
                ProjectSettingsEditor.validateEntry("README.md"));
        assertEquals(ProjectSettingsEditor.EntryOutcome.NOT_HTML,
                ProjectSettingsEditor.validateEntry("page.html.txt"));
    }

    // -------------------------------------------------------------- applyEntry

    @Test
    public void applyEntryPreservesUnknownConfigurationKeys() {
        Map<String, String> configuration = new LinkedHashMap<>();
        configuration.put("technology", "Static HTML");
        configuration.put("language", "HTML");
        configuration.put("plugin.future", "keep-me");

        Map<String, String> merged =
                ProjectSettingsEditor.applyEntry(configuration, " site/main.html ");

        assertEquals("Static HTML", merged.get("technology"));
        assertEquals("HTML", merged.get("language"));
        assertEquals("keep-me", merged.get("plugin.future"));
        assertEquals("site/main.html", merged.get("entry"));
        assertEquals(4, merged.size());
    }

    @Test
    public void applyEntryDoesNotMutateTheOriginalMap() {
        Map<String, String> configuration = new LinkedHashMap<>();
        configuration.put("technology", "Static HTML");

        ProjectSettingsEditor.applyEntry(configuration, "index.html");

        assertFalse(configuration.containsKey("entry"));
        assertEquals(1, configuration.size());
    }

    @Test
    public void blankEntryRemovesTheKeySoRunDiscoversIndexHtml() {
        Map<String, String> configuration = new LinkedHashMap<>();
        configuration.put("entry", "old.html");
        configuration.put("technology", "Static HTML");

        Map<String, String> merged = ProjectSettingsEditor.applyEntry(configuration, "   ");

        assertFalse(merged.containsKey("entry"));
        assertEquals("Static HTML", merged.get("technology"));
    }

    @Test
    public void applyEntryWorksWhenConfigurationWasNeverSet() {
        Map<String, String> merged =
                ProjectSettingsEditor.applyEntry(null, "index.html");

        assertEquals(1, merged.size());
        assertEquals("index.html", merged.get("entry"));
    }

    // -------------------------------------------------- type-specific sections

    @Test
    public void websiteIsTheOnlyTypeWithSupportedSettings() {
        assertTrue(ProjectSettingsEditor.hasTypeSpecificSettings(
                WorkspaceRecord.TYPE_WEBSITE));
        assertFalse(ProjectSettingsEditor.hasTypeSpecificSettings(
                WorkspaceRecord.TYPE_ANDROID));
        assertFalse(ProjectSettingsEditor.hasTypeSpecificSettings(
                WorkspaceRecord.TYPE_NODEJS));
        assertFalse(ProjectSettingsEditor.hasTypeSpecificSettings(
                WorkspaceRecord.TYPE_PYTHON));
        assertFalse(ProjectSettingsEditor.hasTypeSpecificSettings(
                WorkspaceRecord.TYPE_BLANK));
        assertFalse(ProjectSettingsEditor.hasTypeSpecificSettings(null));
    }

    @Test
    public void entryIsManagedOnlyForWebsites() {
        assertTrue(ProjectSettingsEditor.isManagedKey(WorkspaceRecord.TYPE_WEBSITE,
                "entry"));
        assertFalse(ProjectSettingsEditor.isManagedKey(WorkspaceRecord.TYPE_WEBSITE,
                "technology"));
        assertFalse(ProjectSettingsEditor.isManagedKey(WorkspaceRecord.TYPE_PYTHON,
                "entry"));
    }
}

package com.nexbytex.nxcode.data.backup;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.nexbytex.nxcode.data.AppSettings;
import com.nexbytex.nxcode.data.AppSettingsBackup;
import com.nexbytex.nxcode.data.ThemePrefs;
import com.nexbytex.nxcode.data.model.WorkspaceRecord;
import com.nexbytex.nxcode.data.model.WorkspaceStatus;

import org.json.JSONObject;
import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public class BackupManifestTest {

    @Test
    public void roundTripPreservesRegistrySessionAndDrafts() {
        WorkspaceRecord record = BackupTestFixtures.record("ws-1", 3, "Site",
                "content://tree/site", BackupTestFixtures.map("appName", "Demo"),
                BackupTestFixtures.map("theme", "dark"));
        BackupSession session = new BackupSession("tab-1", Collections.singletonList(
                new BackupSession.Tab("tab-1", true, "content://tree/site", "index.html",
                        "index.html")));
        BackupDraft draft = new BackupDraft("draft-1", true, "content://tree/site",
                "app.js", "app.js", "const x = 1;", "const x = 0;", 4, 9,
                BackupTestFixtures.NOW);
        BackupManifest manifest = BackupTestFixtures.manifest(
                BackupTestFixtures.workspace(record, BackupWorkspace.RootState.OK,
                        BackupWorkspace.ManifestState.PRESENT, "{\"schemaVersion\":2}",
                        session, Collections.singletonList(draft),
                        Collections.singletonList(BackupWorkspace.WARN_SECRETS_REDACTED),
                        2));

        BackupManifest.ParseResult parsed = BackupManifest.parse(manifest.toJson());

        assertTrue(parsed.isOk());
        assertEquals(BackupManifest.Status.OK, parsed.getStatus());
        BackupManifest restored = parsed.getManifest();
        assertNotNull(restored);
        assertEquals("1.0", restored.getAppVersion());
        assertEquals(BackupTestFixtures.NOW, restored.getCreatedAt());
        assertEquals(1, restored.getWorkspaceCount());

        BackupWorkspace workspace = restored.getWorkspaces().get(0);
        WorkspaceRecord copy = workspace.getRecord();
        assertEquals("ws-1", copy.getId());
        assertEquals(3, copy.getNumber());
        assertEquals("Site", copy.getName());
        assertEquals("Description of Site", copy.getDescription());
        assertEquals("content://tree/site", copy.getRootUri());
        assertEquals("Demo", copy.getConfiguration().get("appName"));
        assertEquals("dark", copy.getSettings().get("theme"));
        assertEquals("plugin.website", copy.getPluginId());
        assertEquals("1.2.0", copy.getPluginVersion());
        assertEquals(WorkspaceStatus.READY, copy.getStatus());
        assertEquals(BackupWorkspace.RootState.OK, workspace.getRootState());
        assertEquals(BackupWorkspace.ManifestState.PRESENT, workspace.getManifestState());
        assertEquals("{\"schemaVersion\":2}", workspace.getManifestJson());
        assertEquals(2, workspace.getRedactions());
        assertTrue(workspace.getWarnings().contains(BackupWorkspace.WARN_SECRETS_REDACTED));

        BackupSession restoredSession = workspace.getSession();
        assertNotNull(restoredSession);
        assertEquals("tab-1", restoredSession.getSelectedTabId());
        assertEquals(1, restoredSession.getTabs().size());
        assertTrue(restoredSession.getTabs().get(0).isFileBacked());

        assertEquals(1, workspace.getDrafts().size());
        BackupDraft restoredDraft = workspace.getDrafts().get(0);
        assertEquals("draft-1", restoredDraft.getDraftId());
        assertEquals("const x = 1;", restoredDraft.getContent());
        assertEquals("const x = 0;", restoredDraft.getSavedContent());
        assertEquals(4, restoredDraft.getSelectionStart());
        assertEquals(9, restoredDraft.getSelectionEnd());
    }

    @Test
    public void rejectsMalformedJson() {
        assertEquals(BackupManifest.Status.MALFORMED,
                BackupManifest.parse("{not json").getStatus());
        assertEquals(BackupManifest.Status.MALFORMED,
                BackupManifest.parse(null).getStatus());
        assertEquals(BackupManifest.Status.MALFORMED,
                BackupManifest.parse("   ").getStatus());
    }

    @Test
    public void rejectsUnknownFormat() {
        String json = BackupTestFixtures.manifest(
                BackupTestFixtures.workspace(
                        BackupTestFixtures.record("a", 1, "A", "r"))).toJson();
        String changed = json.replace(BackupManifest.FORMAT, "other-app");

        BackupManifest.ParseResult parsed = BackupManifest.parse(changed);

        assertFalse(parsed.isOk());
        assertEquals(BackupManifest.Status.INVALID_FIELDS, parsed.getStatus());
    }

    @Test
    public void rejectsNewerSchema() {
        String json = BackupTestFixtures.manifest(
                BackupTestFixtures.workspace(
                        BackupTestFixtures.record("a", 1, "A", "r"))).toJson();
        String current = "\"schemaVersion\": " + BackupManifest.SCHEMA_VERSION;
        assertTrue(json.contains(current));
        String changed = json.replace(current,
                "\"schemaVersion\": " + (BackupManifest.SCHEMA_VERSION + 1));

        BackupManifest.ParseResult parsed = BackupManifest.parse(changed);

        assertEquals(BackupManifest.Status.UNSUPPORTED_SCHEMA, parsed.getStatus());
    }

    @Test
    public void schemaV1BackupWithoutSettingsRemainsReadable() {
        BackupManifest manifest = BackupTestFixtures.manifest(
                BackupTestFixtures.workspace(
                        BackupTestFixtures.record("a", 1, "A", "r")));
        String json = manifest.toJson().replace(
                "\"schemaVersion\": " + BackupManifest.SCHEMA_VERSION, "\"schemaVersion\": 1");

        BackupManifest.ParseResult parsed = BackupManifest.parse(json);

        assertTrue(parsed.isOk());
        assertEquals(1, parsed.getManifest().getWorkspaceCount());
        assertNull(parsed.getManifest().getAppSettings());
        assertFalse(parsed.getManifest().hasAppSettings());
    }

    @Test
    public void appSettingsRoundTripWithWorkspaceData() {
        AppSettings settings = AppSettings.inMemory();
        settings.editorFontSize(18);
        settings.aiDefaultMode(AppSettings.AI_MODE_AGENT);
        AppSettingsBackup appSettings =
                AppSettingsBackup.capture(settings, ThemePrefs.MODE_LIGHT);
        BackupManifest manifest = new BackupManifest("1.0", BackupTestFixtures.NOW,
                Collections.singletonList(BackupTestFixtures.workspace(
                        BackupTestFixtures.record("a", 1, "A", "r"))), appSettings);

        BackupManifest.ParseResult parsed = BackupManifest.parse(manifest.toJson());

        assertTrue(parsed.isOk());
        assertEquals(1, parsed.getManifest().getWorkspaceCount());
        assertTrue(parsed.getManifest().hasAppSettings());
        AppSettingsBackup restored = parsed.getManifest().getAppSettings();
        assertNotNull(restored);
        assertEquals(AppSettingsBackup.Status.VALID, restored.getStatus());
        assertEquals(ThemePrefs.MODE_LIGHT, restored.themeMode());
        assertEquals("18",
                restored.getValues().get(AppSettingsBackup.KEY_EDITOR_FONT_SIZE));
        assertEquals(AppSettings.AI_MODE_AGENT,
                restored.getValues().get(AppSettingsBackup.KEY_AI_MODE));
    }

    @Test
    public void damagedAppSettingsSectionDoesNotBlockWorkspaceRestore() throws Exception {
        AppSettingsBackup appSettings = AppSettingsBackup.capture(
                AppSettings.inMemory(), ThemePrefs.MODE_DARK);
        BackupManifest manifest = new BackupManifest("1.0", BackupTestFixtures.NOW,
                Collections.singletonList(BackupTestFixtures.workspace(
                        BackupTestFixtures.record("a", 1, "A", "r"))), appSettings);
        JSONObject root = new JSONObject(manifest.toJson());
        root.put("appSettings", "broken");
        String damaged = root.toString();

        BackupManifest.ParseResult parsed = BackupManifest.parse(damaged);

        assertTrue(parsed.isOk());
        assertEquals(1, parsed.getManifest().getWorkspaceCount());
        assertEquals(AppSettingsBackup.Status.INVALID,
                parsed.getManifest().getAppSettings().getStatus());
        assertFalse(parsed.getManifest().hasAppSettings());
    }

    @Test
    public void rejectsDuplicateWorkspaceIds() {
        BackupManifest manifest = BackupTestFixtures.manifest(
                BackupTestFixtures.workspace(BackupTestFixtures.record("same", 1, "A", "r1")),
                BackupTestFixtures.workspace(BackupTestFixtures.record("same", 2, "B", "r2")));

        BackupManifest.ParseResult parsed = BackupManifest.parse(manifest.toJson());

        assertEquals(BackupManifest.Status.INVALID_FIELDS, parsed.getStatus());
    }

    @Test
    public void rejectsDuplicateWorkspaceNumbers() {
        BackupManifest manifest = BackupTestFixtures.manifest(
                BackupTestFixtures.workspace(BackupTestFixtures.record("a", 1, "A", "r1")),
                BackupTestFixtures.workspace(BackupTestFixtures.record("b", 1, "B", "r2")));

        BackupManifest.ParseResult parsed = BackupManifest.parse(manifest.toJson());

        assertEquals(BackupManifest.Status.INVALID_FIELDS, parsed.getStatus());
    }

    @Test
    public void rejectsInvalidStatusAndTimestamp() {
        String json = BackupTestFixtures.manifest(
                BackupTestFixtures.workspace(
                        BackupTestFixtures.record("a", 1, "A", "r"))).toJson();
        assertEquals(BackupManifest.Status.INVALID_FIELDS,
                BackupManifest.parse(json.replace("\"status\": \"READY\"",
                        "\"status\": \"NOT_A_STATUS\"")).getStatus());
        assertEquals(BackupManifest.Status.INVALID_FIELDS,
                BackupManifest.parse(json.replace("\"createdAt\": 1700000000000",
                        "\"createdAt\": -1")).getStatus());
    }

    @Test
    public void skipsMalformedDraftAndKeepsTheRest() {
        WorkspaceRecord record = BackupTestFixtures.record("a", 1, "A", "r");
        List<BackupDraft> drafts = Arrays.asList(
                new BackupDraft("d1", false, "", "", "one.txt", "one", "one", 0, 0,
                        BackupTestFixtures.NOW),
                new BackupDraft("d2", false, "", "", "two.txt", "two", "two", 0, 0,
                        BackupTestFixtures.NOW));
        BackupManifest manifest = BackupTestFixtures.manifest(
                BackupTestFixtures.workspace(record, BackupWorkspace.RootState.OK,
                        BackupWorkspace.ManifestState.PRESENT, "{}", null, drafts,
                        Collections.emptyList(), 0));
        String json = manifest.toJson();
        String changed = json.replace("\"draftId\": \"d2\"", "\"draftId\": \"\"");

        BackupManifest.ParseResult parsed = BackupManifest.parse(changed);

        assertTrue(parsed.isOk());
        BackupWorkspace workspace = parsed.getManifest().getWorkspaces().get(0);
        assertEquals(1, workspace.getDrafts().size());
        assertEquals("d1", workspace.getDrafts().get(0).getDraftId());
        assertTrue(workspace.getWarnings().contains(BackupWorkspace.WARN_DRAFTS_PARTIAL));
    }

    @Test
    public void duplicateDraftIdsAreDroppedWithWarning() {
        WorkspaceRecord record = BackupTestFixtures.record("a", 1, "A", "r");
        List<BackupDraft> drafts = Arrays.asList(
                new BackupDraft("same", false, "", "", "one.txt", "one", "one", 0, 0,
                        BackupTestFixtures.NOW),
                new BackupDraft("same", false, "", "", "two.txt", "two", "two", 0, 0,
                        BackupTestFixtures.NOW));
        BackupManifest manifest = BackupTestFixtures.manifest(
                BackupTestFixtures.workspace(record, BackupWorkspace.RootState.OK,
                        BackupWorkspace.ManifestState.PRESENT, "{}", null, drafts,
                        Collections.emptyList(), 0));

        BackupManifest.ParseResult parsed = BackupManifest.parse(manifest.toJson());

        assertTrue(parsed.isOk());
        BackupWorkspace workspace = parsed.getManifest().getWorkspaces().get(0);
        assertEquals(1, workspace.getDrafts().size());
        assertEquals("one.txt", workspace.getDrafts().get(0).getDisplayName());
        assertTrue(workspace.getWarnings().contains(BackupWorkspace.WARN_DRAFTS_PARTIAL));
    }

    @Test
    public void emptyWorkspaceListIsValid() {
        BackupManifest manifest = new BackupManifest("1.0", BackupTestFixtures.NOW,
                Collections.emptyList());

        BackupManifest.ParseResult parsed = BackupManifest.parse(manifest.toJson());

        assertTrue(parsed.isOk());
        assertEquals(0, parsed.getManifest().getWorkspaceCount());
    }

    @Test
    public void suggestedFileNameIsFilesystemSafe() {
        BackupManifest manifest = BackupTestFixtures.manifest();

        String name = manifest.suggestedFileName();

        assertTrue(name.startsWith(BackupManifest.FILE_PREFIX));
        assertTrue(name.endsWith(BackupManifest.FILE_EXTENSION));
        assertFalse(name.contains(" "));
        assertFalse(name.contains(":"));
    }
}

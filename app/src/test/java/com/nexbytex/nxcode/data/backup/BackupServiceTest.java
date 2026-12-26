package com.nexbytex.nxcode.data.backup;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.nexbytex.nxcode.data.AppSettings;
import com.nexbytex.nxcode.data.AppSettingsBackup;
import com.nexbytex.nxcode.data.InMemoryWorkspaceRepository;
import com.nexbytex.nxcode.data.ThemePrefs;
import com.nexbytex.nxcode.data.model.WorkspaceRecord;
import com.nexbytex.nxcode.data.storage.FakeWorkspaceStorage;
import com.nexbytex.nxcode.data.workspace.WorkspaceManifest;

import org.junit.Before;
import org.junit.Test;

import java.util.Collections;
import java.util.List;

public class BackupServiceTest {

    private static final String ROOT = FakeWorkspaceStorage.ROOT;
    private static final String WORKSPACE_ROOT = ROOT + "/NX Code/Site";
    private static final String SECRET = "AKIAABCDEFGHIJKLMNOP";

    private InMemoryWorkspaceRepository repository;
    private FakeWorkspaceStorage storage;
    private FakeEditorStateSource editor;
    private BackupService service;

    @Before
    public void setUp() {
        repository = InMemoryWorkspaceRepository.empty();
        storage = new FakeWorkspaceStorage();
        storage.grantPermission(ROOT);
        editor = new FakeEditorStateSource();
        service = new BackupService(repository, storage, editor,
                () -> BackupTestFixtures.NOW);
    }

    @Test
    public void capturesRegistryMetadataAndReadableManifest() {
        storage.addDirectory(WORKSPACE_ROOT);
        storage.writeFileAtomic(WORKSPACE_ROOT, WorkspaceManifest.FILE_NAME,
                "{\"schemaVersion\":2}");
        WorkspaceRecord record = BackupTestFixtures.record("ws-1", 1, "Site",
                WORKSPACE_ROOT, BackupTestFixtures.map("appName", "Demo"),
                BackupTestFixtures.map("theme", "dark"));
        repository.insert(record);
        editor.put("ws-1", stateWithDraft("draft-1", "console.log(1);"));

        BackupManifest manifest = service.createBackup("1.0");

        assertEquals(1, manifest.getWorkspaceCount());
        BackupWorkspace workspace = manifest.getWorkspaces().get(0);
        assertEquals(BackupWorkspace.RootState.OK, workspace.getRootState());
        assertEquals(BackupWorkspace.ManifestState.PRESENT, workspace.getManifestState());
        assertEquals("{\"schemaVersion\":2}", workspace.getManifestJson());
        assertEquals("Demo", workspace.getRecord().getConfiguration().get("appName"));
        assertEquals("dark", workspace.getRecord().getSettings().get("theme"));
        assertEquals(1, workspace.getDrafts().size());
        assertTrue(workspace.getWarnings().isEmpty());
    }

    @Test
    public void missingFolderIsReportedInsteadOfLookingEmpty() {
        repository.insert(BackupTestFixtures.record("ws-1", 1, "Site", WORKSPACE_ROOT));
        editor.put("ws-1", stateWithDraft("draft-1", "recover me"));

        BackupManifest manifest = service.createBackup("1.0");
        BackupWorkspace workspace = manifest.getWorkspaces().get(0);

        assertEquals(BackupWorkspace.RootState.MISSING, workspace.getRootState());
        assertEquals(BackupWorkspace.ManifestState.MISSING, workspace.getManifestState());
        assertNull(workspace.getManifestJson());
        assertTrue(workspace.getWarnings().contains(BackupWorkspace.WARN_ROOT_MISSING));
        // App-private drafts remain available even when the workspace folder is gone.
        assertEquals(1, workspace.getDrafts().size());
        assertEquals("recover me", workspace.getDrafts().get(0).getContent());
    }

    @Test
    public void revokedPermissionIsReported() {
        String otherRoot = "content://other.provider/workspace";
        repository.insert(BackupTestFixtures.record("ws-1", 1, "Site", otherRoot));

        BackupWorkspace workspace = service.createBackup("1.0").getWorkspaces().get(0);

        assertEquals(BackupWorkspace.RootState.NO_PERMISSION, workspace.getRootState());
        assertTrue(workspace.getWarnings().contains(
                BackupWorkspace.WARN_ROOT_NO_PERMISSION));
    }

    @Test
    public void unreadableManifestIsNotTreatedAsMissing() {
        storage.addDirectory(WORKSPACE_ROOT);
        storage.writeFileAtomic(WORKSPACE_ROOT, WorkspaceManifest.FILE_NAME, "{}");
        storage.failReads = true;
        repository.insert(BackupTestFixtures.record("ws-1", 1, "Site", WORKSPACE_ROOT));

        BackupWorkspace workspace = service.createBackup("1.0").getWorkspaces().get(0);

        assertEquals(BackupWorkspace.ManifestState.UNREADABLE,
                workspace.getManifestState());
        assertNull(workspace.getManifestJson());
        assertTrue(workspace.getWarnings().contains(
                BackupWorkspace.WARN_MANIFEST_UNREADABLE));
    }

    @Test
    public void manifestWithSecretIsOmittedAndReported() {
        storage.addDirectory(WORKSPACE_ROOT);
        storage.writeFileAtomic(WORKSPACE_ROOT, WorkspaceManifest.FILE_NAME,
                "{\"api_key\":\"" + SECRET + "\"}");
        repository.insert(BackupTestFixtures.record("ws-1", 1, "Site", WORKSPACE_ROOT));

        BackupWorkspace workspace = service.createBackup("1.0").getWorkspaces().get(0);

        assertEquals(BackupWorkspace.ManifestState.SECRET_OMITTED,
                workspace.getManifestState());
        assertNull(workspace.getManifestJson());
        assertTrue(workspace.getWarnings().contains(
                BackupWorkspace.WARN_MANIFEST_SECRET_SKIPPED));
        assertTrue(workspace.getRedactions() > 0);
    }

    @Test
    public void draftSecretsAreMaskedBeforeWriting() {
        repository.insert(BackupTestFixtures.record("ws-1", 1, "Site", WORKSPACE_ROOT));
        editor.put("ws-1", stateWithDraft("draft-1",
                "const key = '" + SECRET + "';"));

        BackupWorkspace workspace = service.createBackup("1.0").getWorkspaces().get(0);
        BackupDraft draft = workspace.getDrafts().get(0);

        assertFalse(draft.getContent().contains(SECRET));
        assertTrue(draft.getContent().contains("[REDACTED]"));
        assertTrue(workspace.getWarnings().contains(
                BackupWorkspace.WARN_SECRETS_REDACTED));
        assertTrue(workspace.getRedactions() > 0);
    }

    @Test
    public void configurationSecretsAreMasked() {
        repository.insert(BackupTestFixtures.record("ws-1", 1, "Site", WORKSPACE_ROOT,
                BackupTestFixtures.map("apiKey", SECRET), Collections.emptyMap()));

        BackupWorkspace workspace = service.createBackup("1.0").getWorkspaces().get(0);

        assertEquals("[REDACTED]",
                workspace.getRecord().getConfiguration().get("apiKey"));
        assertTrue(workspace.getRedactions() > 0);
        assertTrue(workspace.getWarnings().contains(
                BackupWorkspace.WARN_SECRETS_REDACTED));
    }

    @Test
    public void unreadableEditorStateIsReportedAndNotInvented() {
        repository.insert(BackupTestFixtures.record("ws-1", 1, "Site", WORKSPACE_ROOT));
        editor.put("ws-1", new BackupEditorState(null, true, true, true,
                Collections.emptyList(), true, true, true));

        BackupWorkspace workspace = service.createBackup("1.0").getWorkspaces().get(0);

        assertNull(workspace.getSession());
        assertTrue(workspace.getDrafts().isEmpty());
        assertTrue(workspace.getWarnings().contains(
                BackupWorkspace.WARN_SESSION_CORRUPTED));
        assertTrue(workspace.getWarnings().contains(
                BackupWorkspace.WARN_SESSION_UNREADABLE));
        assertTrue(workspace.getWarnings().contains(
                BackupWorkspace.WARN_DRAFTS_PARTIAL));
        assertTrue(workspace.getWarnings().contains(
                BackupWorkspace.WARN_DRAFTS_UNREADABLE));
    }

    @Test
    public void omitsAppSettingsWhenNoneAreSupplied() {
        repository.insert(BackupTestFixtures.record("ws-1", 1, "Site", WORKSPACE_ROOT));

        BackupManifest manifest = service.createBackup("1.0");

        assertNull(manifest.getAppSettings());
        assertFalse(manifest.hasAppSettings());
        assertFalse(manifest.toJson().contains("appSettings"));
    }

    @Test
    public void capturesAllowListedAppSettingsSeparatelyFromWorkspaces() {
        AppSettings settings = AppSettings.inMemory();
        settings.accentColor(AppSettings.ACCENT_TEAL);
        settings.editorFontSize(17);
        settings.terminalFontSize(19);
        settings.aiPermissionGranted("workspace.write", true);
        AppSettingsBackup appSettings =
                AppSettingsBackup.capture(settings, ThemePrefs.MODE_LIGHT);
        BackupService withSettings = new BackupService(repository, storage, editor,
                () -> BackupTestFixtures.NOW, appSettings);
        repository.insert(BackupTestFixtures.record("ws-1", 1, "Site", WORKSPACE_ROOT));

        BackupManifest manifest = withSettings.createBackup("1.0");

        assertNotNull(manifest.getAppSettings());
        assertTrue(manifest.hasAppSettings());
        assertEquals(AppSettingsBackup.Status.VALID, manifest.getAppSettings().getStatus());
        assertEquals(ThemePrefs.MODE_LIGHT, manifest.getAppSettings().themeMode());
        assertEquals("17", manifest.getAppSettings().getValues()
                .get(AppSettingsBackup.KEY_EDITOR_FONT_SIZE));
        assertEquals("19", manifest.getAppSettings().getValues()
                .get(AppSettingsBackup.KEY_TERMINAL_FONT_SIZE));
        assertFalse(manifest.getAppSettings().getValues().keySet().stream()
                .anyMatch(key -> key.startsWith("ai_permission_")));
        assertEquals(1, manifest.getWorkspaceCount());
    }

    @Test
    public void workspaceWithoutRootIsReported() {
        repository.insert(BackupTestFixtures.record("ws-1", 1, "Site", null));

        BackupWorkspace workspace = service.createBackup("1.0").getWorkspaces().get(0);

        assertEquals(BackupWorkspace.RootState.NOT_SET, workspace.getRootState());
        assertTrue(workspace.getWarnings().contains(BackupWorkspace.WARN_ROOT_NOT_SET));
    }

    private static BackupEditorState stateWithDraft(String draftId, String content) {
        BackupDraft draft = new BackupDraft(draftId, false, "", "", draftId + ".txt",
                content, content, 0, 0, BackupTestFixtures.NOW);
        return new BackupEditorState(null, false, false, false,
                Collections.singletonList(draft), true, false, false);
    }
}

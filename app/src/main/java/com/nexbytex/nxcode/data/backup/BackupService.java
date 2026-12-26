package com.nexbytex.nxcode.data.backup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.nexbytex.nxcode.ai.context.SecretRedactor;
import com.nexbytex.nxcode.data.AppSettingsBackup;
import com.nexbytex.nxcode.data.WorkspaceRepository;
import com.nexbytex.nxcode.data.model.WorkspaceRecord;
import com.nexbytex.nxcode.data.storage.TreeState;
import com.nexbytex.nxcode.data.storage.WorkspaceStorage;
import com.nexbytex.nxcode.data.workspace.TimeSource;
import com.nexbytex.nxcode.data.workspace.WorkspaceManifest;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Captures a backup manifest from the registry, each workspace's portable metadata, and
 * app-private editor snapshots.
 *
 * <p>Never runs on the main thread. Missing or unreadable workspace data is recorded as
 * such and reported; it is never silently treated as an empty workspace. Editor content is
 * passed through {@link SecretRedactor} so the backup file never carries detected
 * credentials or API keys. Portable app preferences are supplied separately as an
 * allow-listed, versioned section; they are never inferred from workspace data.
 */
public final class BackupService {

    private final WorkspaceRepository repository;
    private final WorkspaceStorage storage;
    private final EditorStateSource editorState;
    private final TimeSource timeSource;
    private final AppSettingsBackup appSettings;

    public BackupService(@NonNull WorkspaceRepository repository,
                         @NonNull WorkspaceStorage storage,
                         @NonNull EditorStateSource editorState,
                         @NonNull TimeSource timeSource) {
        this(repository, storage, editorState, timeSource, null);
    }

    public BackupService(@NonNull WorkspaceRepository repository,
                         @NonNull WorkspaceStorage storage,
                         @NonNull EditorStateSource editorState,
                         @NonNull TimeSource timeSource,
                         @Nullable AppSettingsBackup appSettings) {
        this.repository = repository;
        this.storage = storage;
        this.editorState = editorState;
        this.timeSource = timeSource;
        this.appSettings = appSettings;
    }

    @NonNull
    public BackupManifest createBackup(@NonNull String appVersion) {
        long now = timeSource.now();
        List<BackupWorkspace> captured = new ArrayList<>();
        for (WorkspaceRecord record : repository.getAll()) {
            captured.add(capture(record));
        }
        return new BackupManifest(appVersion, now, captured, appSettings);
    }

    @NonNull
    private BackupWorkspace capture(@NonNull WorkspaceRecord record) {
        List<String> warnings = new ArrayList<>();
        int redactions = 0;

        Map<String, String> configuration = redactMap(record.getConfiguration());
        Map<String, String> settings = redactMap(record.getSettings());
        WorkspaceRecord safeRecord = record;
        if (!configuration.equals(record.getConfiguration())
                || !settings.equals(record.getSettings())) {
            safeRecord = record.buildUpon()
                    .configuration(configuration)
                    .settings(settings)
                    .build();
        }
        int mapRedactions = redactionDelta(record);
        if (mapRedactions > 0) {
            redactions += mapRedactions;
            warnings.add(BackupWorkspace.WARN_SECRETS_REDACTED);
        }

        BackupWorkspace.RootState rootState = BackupWorkspace.RootState.NOT_SET;
        BackupWorkspace.ManifestState manifestState = BackupWorkspace.ManifestState.MISSING;
        String manifestJson = null;
        String rootUri = record.getRootUri();
        if (rootUri == null || rootUri.trim().isEmpty()) {
            warnings.add(BackupWorkspace.WARN_ROOT_NOT_SET);
        } else {
            TreeState tree = storage.checkTree(rootUri);
            switch (tree) {
                case OK:
                    rootState = BackupWorkspace.RootState.OK;
                    String json = storage.readFile(rootUri, WorkspaceManifest.FILE_NAME);
                    if (json != null) {
                        SecretRedactor.Result probe = SecretRedactor.redact(json);
                        if (probe.isRedacted()) {
                            manifestState = BackupWorkspace.ManifestState.SECRET_OMITTED;
                            warnings.add(BackupWorkspace.WARN_MANIFEST_SECRET_SKIPPED);
                            redactions += probe.getReplacements();
                        } else if (json.length() > BackupManifest.MAX_MANIFEST_JSON_CHARS) {
                            manifestState = BackupWorkspace.ManifestState.UNREADABLE;
                            warnings.add(BackupWorkspace.WARN_MANIFEST_UNREADABLE);
                        } else {
                            manifestState = BackupWorkspace.ManifestState.PRESENT;
                            manifestJson = json;
                        }
                    } else if (storage.fileExists(rootUri, WorkspaceManifest.FILE_NAME)) {
                        manifestState = BackupWorkspace.ManifestState.UNREADABLE;
                        warnings.add(BackupWorkspace.WARN_MANIFEST_UNREADABLE);
                    } else {
                        manifestState = BackupWorkspace.ManifestState.MISSING;
                        warnings.add(BackupWorkspace.WARN_MANIFEST_MISSING);
                    }
                    break;
                case MISSING:
                    rootState = BackupWorkspace.RootState.MISSING;
                    warnings.add(BackupWorkspace.WARN_ROOT_MISSING);
                    break;
                case NO_PERMISSION:
                    rootState = BackupWorkspace.RootState.NO_PERMISSION;
                    warnings.add(BackupWorkspace.WARN_ROOT_NO_PERMISSION);
                    break;
                case ERROR:
                default:
                    rootState = BackupWorkspace.RootState.UNREADABLE;
                    warnings.add(BackupWorkspace.WARN_ROOT_UNREADABLE);
                    break;
            }
        }

        BackupEditorState editor = editorState.read(record.getId());
        if (editor.isSessionCorrupted()) {
            warnings.add(BackupWorkspace.WARN_SESSION_CORRUPTED);
        }
        if (editor.isSessionUnreadable()) {
            warnings.add(BackupWorkspace.WARN_SESSION_UNREADABLE);
        }
        if (editor.isDraftsCorrupted()) {
            warnings.add(BackupWorkspace.WARN_DRAFTS_PARTIAL);
        }
        if (editor.isDraftsUnreadable()) {
            warnings.add(BackupWorkspace.WARN_DRAFTS_UNREADABLE);
        }

        List<BackupDraft> drafts = new ArrayList<>();
        for (BackupDraft draft : editor.getDrafts()) {
            SecretRedactor.Result content = SecretRedactor.redact(draft.getContent());
            SecretRedactor.Result saved = SecretRedactor.redact(draft.getSavedContent());
            int count = content.getReplacements() + saved.getReplacements();
            if (count > 0) {
                redactions += count;
                if (!warnings.contains(BackupWorkspace.WARN_SECRETS_REDACTED)) {
                    warnings.add(BackupWorkspace.WARN_SECRETS_REDACTED);
                }
            }
            drafts.add(new BackupDraft(draft.getDraftId(), draft.isFileBacked(),
                    draft.getParentTreeUri(), draft.getFileName(), draft.getDisplayName(),
                    content.getContent(), saved.getContent(), draft.getSelectionStart(),
                    draft.getSelectionEnd(), draft.getUpdatedAt()));
        }

        return new BackupWorkspace(safeRecord, rootState, manifestState, manifestJson,
                editor.getSession(), drafts, warnings, redactions);
    }

    @NonNull
    private static Map<String, String> redactMap(@NonNull Map<String, String> values) {
        Map<String, String> result = new LinkedHashMap<>();
        for (Map.Entry<String, String> entry : values.entrySet()) {
            SecretRedactor.Result redacted = SecretRedactor.redact(entry.getValue());
            result.put(entry.getKey(), redacted.getContent());
        }
        return result;
    }

    private static int redactionDelta(@NonNull WorkspaceRecord record) {
        int count = 0;
        for (Map.Entry<String, String> entry : record.getConfiguration().entrySet()) {
            count += SecretRedactor.redact(entry.getValue()).getReplacements();
        }
        for (Map.Entry<String, String> entry : record.getSettings().entrySet()) {
            count += SecretRedactor.redact(entry.getValue()).getReplacements();
        }
        return count;
    }
}

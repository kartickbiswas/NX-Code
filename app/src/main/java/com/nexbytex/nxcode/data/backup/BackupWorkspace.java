package com.nexbytex.nxcode.data.backup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.nexbytex.nxcode.data.model.WorkspaceRecord;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * One workspace captured in a backup: the full registry record, the portable
 * {@code .nxworkspace.json} snapshot when it could be read, the open-tab structure, and
 * recoverable drafts. Unreadable data is never replaced by an empty value: the state is
 * carried explicitly and explained through {@link #getWarnings()}.
 */
public final class BackupWorkspace {

    /** Root folder was readable at backup time. */
    public static final String WARN_ROOT_MISSING = "ROOT_MISSING";
    public static final String WARN_ROOT_NO_PERMISSION = "ROOT_NO_PERMISSION";
    public static final String WARN_ROOT_UNREADABLE = "ROOT_UNREADABLE";
    public static final String WARN_ROOT_NOT_SET = "ROOT_NOT_SET";

    public static final String WARN_MANIFEST_MISSING = "MANIFEST_MISSING";
    public static final String WARN_MANIFEST_UNREADABLE = "MANIFEST_UNREADABLE";
    public static final String WARN_MANIFEST_SECRET_SKIPPED = "MANIFEST_SECRET_SKIPPED";

    public static final String WARN_SESSION_CORRUPTED = "SESSION_CORRUPTED";
    public static final String WARN_SESSION_UNREADABLE = "SESSION_UNREADABLE";
    public static final String WARN_DRAFTS_PARTIAL = "DRAFTS_PARTIAL";
    public static final String WARN_DRAFTS_UNREADABLE = "DRAFTS_UNREADABLE";
    public static final String WARN_SECRETS_REDACTED = "SECRETS_REDACTED";

    /** Restored under a new identity because the original one is in use. */
    public static final String WARN_RESTORED_AS_COPY = "RESTORED_AS_COPY";
    /** Restored copy had to drop the folder because another workspace owns it. */
    public static final String WARN_RESTORE_ROOT_DROPPED = "RESTORE_ROOT_DROPPED";
    /** Existing app-private editor snapshots were kept and not overwritten. */
    public static final String WARN_RESTORE_EDITOR_EXISTS = "RESTORE_EDITOR_EXISTS";
    public static final String WARN_RESTORE_EDITOR_WRITE_FAILED =
            "RESTORE_EDITOR_WRITE_FAILED";

    public enum RootState {
        /** Folder checked successfully. */
        OK,
        /** Folder no longer exists. */
        MISSING,
        /** Persisted permission was revoked or refused. */
        NO_PERMISSION,
        /** Provider failed; not proof of deletion. */
        UNREADABLE,
        /** The registry record has no folder attached. */
        NOT_SET
    }

    public enum ManifestState {
        PRESENT,
        MISSING,
        UNREADABLE,
        /** The metadata contained a detectable secret and was omitted. */
        SECRET_OMITTED
    }

    private final WorkspaceRecord record;
    private final RootState rootState;
    private final ManifestState manifestState;
    private final String manifestJson;
    private final BackupSession session;
    private final List<BackupDraft> drafts;
    private final List<String> warnings;
    private final int redactions;

    public BackupWorkspace(@NonNull WorkspaceRecord record, @NonNull RootState rootState,
                           @NonNull ManifestState manifestState,
                           @Nullable String manifestJson, @Nullable BackupSession session,
                           @NonNull List<BackupDraft> drafts, @NonNull List<String> warnings,
                           int redactions) {
        this.record = record;
        this.rootState = rootState;
        this.manifestState = manifestState;
        this.manifestJson = manifestJson;
        this.session = session;
        this.drafts = Collections.unmodifiableList(new ArrayList<>(drafts));
        this.warnings = Collections.unmodifiableList(new ArrayList<>(warnings));
        this.redactions = Math.max(0, redactions);
    }

    @NonNull
    public WorkspaceRecord getRecord() {
        return record;
    }

    @NonNull
    public RootState getRootState() {
        return rootState;
    }

    @NonNull
    public ManifestState getManifestState() {
        return manifestState;
    }

    @Nullable
    public String getManifestJson() {
        return manifestJson;
    }

    @Nullable
    public BackupSession getSession() {
        return session;
    }

    @NonNull
    public List<BackupDraft> getDrafts() {
        return drafts;
    }

    @NonNull
    public List<String> getWarnings() {
        return warnings;
    }

    public int getRedactions() {
        return redactions;
    }

    public boolean hasRecoverableEditorState() {
        return (session != null && !session.isEmpty()) || !drafts.isEmpty();
    }
}

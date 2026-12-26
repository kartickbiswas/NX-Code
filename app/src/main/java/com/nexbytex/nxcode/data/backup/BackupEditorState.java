package com.nexbytex.nxcode.data.backup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Editor persistence for one workspace as found on this device. Distinguishes absent data
 * from data that exists but could not be read or parsed, so a backup never claims an
 * unreachable draft was empty.
 */
public final class BackupEditorState {

    private final BackupSession session;
    private final boolean sessionPresent;
    private final boolean sessionCorrupted;
    private final boolean sessionUnreadable;
    private final List<BackupDraft> drafts;
    private final boolean draftsPresent;
    private final boolean draftsCorrupted;
    private final boolean draftsUnreadable;

    public BackupEditorState(@Nullable BackupSession session, boolean sessionPresent,
                             boolean sessionCorrupted, boolean sessionUnreadable,
                             @NonNull List<BackupDraft> drafts, boolean draftsPresent,
                             boolean draftsCorrupted, boolean draftsUnreadable) {
        this.session = session;
        this.sessionPresent = sessionPresent;
        this.sessionCorrupted = sessionCorrupted;
        this.sessionUnreadable = sessionUnreadable;
        this.drafts = Collections.unmodifiableList(new ArrayList<>(drafts));
        this.draftsPresent = draftsPresent;
        this.draftsCorrupted = draftsCorrupted;
        this.draftsUnreadable = draftsUnreadable;
    }

    @NonNull
    public static BackupEditorState empty() {
        return new BackupEditorState(null, false, false, false,
                Collections.emptyList(), false, false, false);
    }

    @Nullable
    public BackupSession getSession() {
        return session;
    }

    public boolean isSessionPresent() {
        return sessionPresent;
    }

    public boolean isSessionCorrupted() {
        return sessionCorrupted;
    }

    public boolean isSessionUnreadable() {
        return sessionUnreadable;
    }

    @NonNull
    public List<BackupDraft> getDrafts() {
        return drafts;
    }

    public boolean isDraftsPresent() {
        return draftsPresent;
    }

    public boolean isDraftsCorrupted() {
        return draftsCorrupted;
    }

    public boolean isDraftsUnreadable() {
        return draftsUnreadable;
    }

    public boolean hasAnyData() {
        return sessionPresent || draftsPresent;
    }
}

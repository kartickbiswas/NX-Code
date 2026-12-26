package com.nexbytex.nxcode.data.backup;

import androidx.annotation.NonNull;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** In-memory editor persistence for backup/restore tests. */
public final class FakeEditorStateSource implements EditorStateSource {

    private final Map<String, BackupEditorState> states = new HashMap<>();
    private final Set<String> existing = new HashSet<>();
    private final Map<String, BackupSession> writtenSessions = new HashMap<>();
    private final Map<String, List<BackupDraft>> writtenDrafts = new HashMap<>();

    /** When true, every write fails while reads still work. */
    public boolean failWrites;

    public void put(@NonNull String workspaceId, @NonNull BackupEditorState state) {
        states.put(workspaceId, state);
    }

    public void markExisting(@NonNull String workspaceId) {
        existing.add(workspaceId);
    }

    public boolean wasWritten(@NonNull String workspaceId) {
        return writtenSessions.containsKey(workspaceId)
                || writtenDrafts.containsKey(workspaceId);
    }

    @NonNull
    public BackupSession writtenSession(@NonNull String workspaceId) {
        return writtenSessions.get(workspaceId);
    }

    @NonNull
    public List<BackupDraft> writtenDrafts(@NonNull String workspaceId) {
        List<BackupDraft> drafts = writtenDrafts.get(workspaceId);
        return drafts == null ? Collections.emptyList() : drafts;
    }

    @NonNull
    @Override
    public BackupEditorState read(@NonNull String workspaceId) {
        BackupEditorState state = states.get(workspaceId);
        return state == null ? BackupEditorState.empty() : state;
    }

    @Override
    public boolean hasExistingState(@NonNull String workspaceId) {
        return existing.contains(workspaceId);
    }

    @Override
    public boolean writeState(@NonNull String workspaceId, @NonNull BackupSession session,
                              @NonNull List<BackupDraft> drafts) {
        if (failWrites) {
            return false;
        }
        if (!session.getTabs().isEmpty()) {
            writtenSessions.put(workspaceId, session);
        }
        if (!drafts.isEmpty()) {
            writtenDrafts.put(workspaceId, new ArrayList<>(drafts));
        }
        existing.add(workspaceId);
        return true;
    }
}

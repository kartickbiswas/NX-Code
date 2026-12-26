package com.nexbytex.nxcode.ui.editor;

import android.content.Context;

import androidx.annotation.NonNull;

import com.nexbytex.nxcode.data.backup.BackupDraft;
import com.nexbytex.nxcode.data.backup.BackupEditorState;
import com.nexbytex.nxcode.data.backup.BackupSession;
import com.nexbytex.nxcode.data.backup.EditorStateSource;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * Connects backup/restore to the existing app-private session and draft stores without
 * duplicating their file formats. Reading never invents data for an unreadable file;
 * writing is refused for a workspace that already has snapshots.
 */
public final class FileBackupEditorStateSource implements EditorStateSource {

    private final Context context;

    public FileBackupEditorStateSource(@NonNull Context context) {
        this.context = context.getApplicationContext();
    }

    @NonNull
    @Override
    public BackupEditorState read(@NonNull String workspaceId) {
        FileEditorSessionStore sessionStore =
                new FileEditorSessionStore(context, workspaceId);
        EditorSessionStore.LoadResult sessionLoad = sessionStore.load();
        File sessionFile = new File(
                new File(context.getFilesDir(), FileEditorSessionStore.DIRECTORY_NAME),
                FileEditorSessionStore.fileNameFor(workspaceId));
        boolean sessionPresent = sessionFile.isFile();
        boolean sessionUnreadable = sessionPresent && sessionLoad.getSession() == null
                && !sessionLoad.isCorrupted();
        BackupSession session = sessionLoad.getSession() == null
                ? null : toBackupSession(sessionLoad.getSession());

        FileEditorDraftStore draftStore = new FileEditorDraftStore(context, workspaceId);
        EditorDraftStore.LoadResult draftLoad = draftStore.load();
        File draftFile = new File(
                new File(context.getFilesDir(), FileEditorDraftStore.DIRECTORY_NAME),
                FileEditorDraftStore.fileNameFor(workspaceId));
        boolean draftsPresent = draftFile.isFile();
        boolean draftsUnreadable = draftsPresent && draftLoad.getDrafts().isEmpty()
                && !draftLoad.isCorrupted();
        List<BackupDraft> drafts = new ArrayList<>();
        for (EditorDraft draft : draftLoad.getDrafts()) {
            drafts.add(toBackupDraft(draft));
        }
        return new BackupEditorState(session, sessionPresent, sessionLoad.isCorrupted(),
                sessionUnreadable, drafts, draftsPresent, draftLoad.isCorrupted(),
                draftsUnreadable);
    }

    @Override
    public boolean hasExistingState(@NonNull String workspaceId) {
        return sessionFile(workspaceId).isFile() || draftFile(workspaceId).isFile();
    }

    @Override
    public boolean writeState(@NonNull String workspaceId, @NonNull BackupSession session,
                              @NonNull List<BackupDraft> drafts) {
        boolean ok = true;
        if (!session.getTabs().isEmpty()) {
            List<EditorSession.Tab> tabs = new ArrayList<>();
            for (BackupSession.Tab tab : session.getTabs()) {
                tabs.add(new EditorSession.Tab(tab.getTabId(), tab.isFileBacked(),
                        tab.getParentTreeUri(), tab.getFileName(), tab.getDisplayName()));
            }
            ok = new FileEditorSessionStore(context, workspaceId)
                    .save(new EditorSession(workspaceId, tabs, session.getSelectedTabId()));
        }
        if (!drafts.isEmpty()) {
            List<EditorDraft> mapped = new ArrayList<>();
            for (BackupDraft draft : drafts) {
                mapped.add(new EditorDraft(draft.getDraftId(), draft.isFileBacked(),
                        draft.getParentTreeUri(), draft.getFileName(), draft.getDisplayName(),
                        draft.getContent(), draft.getSavedContent(),
                        draft.getSelectionStart(), draft.getSelectionEnd(),
                        draft.getUpdatedAt()));
            }
            EditorDraftStore.SaveResult result =
                    new FileEditorDraftStore(context, workspaceId).save(mapped);
            ok = ok && !result.isFailed() && result.getSkipped() == 0;
        }
        return ok;
    }

    @NonNull
    private File sessionFile(@NonNull String workspaceId) {
        return new File(new File(context.getFilesDir(), FileEditorSessionStore.DIRECTORY_NAME),
                FileEditorSessionStore.fileNameFor(workspaceId));
    }

    @NonNull
    private File draftFile(@NonNull String workspaceId) {
        return new File(new File(context.getFilesDir(), FileEditorDraftStore.DIRECTORY_NAME),
                FileEditorDraftStore.fileNameFor(workspaceId));
    }

    @NonNull
    private static BackupSession toBackupSession(@NonNull EditorSession session) {
        List<BackupSession.Tab> tabs = new ArrayList<>();
        for (EditorSession.Tab tab : session.getTabs()) {
            tabs.add(new BackupSession.Tab(tab.getTabId(), tab.isFileBacked(),
                    tab.getParentTreeUri(), tab.getFileName(), tab.getDisplayName()));
        }
        return new BackupSession(session.getSelectedTabId(), tabs);
    }

    @NonNull
    private static BackupDraft toBackupDraft(@NonNull EditorDraft draft) {
        return new BackupDraft(draft.getDraftId(), draft.isFileBacked(),
                draft.getParentTreeUri(), draft.getFileName(), draft.getDisplayName(),
                draft.getContent(), draft.getSavedContent(), draft.getSelectionStart(),
                draft.getSelectionEnd(), draft.getUpdatedAt());
    }
}

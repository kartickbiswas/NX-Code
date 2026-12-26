package com.nexbytex.nxcode;

import static com.nexbytex.nxcode.data.InMemoryWorkspaceRepository.seedWorkspaces;

import android.content.Context;

import androidx.annotation.NonNull;

import com.nexbytex.nxcode.data.LaunchPrefs;
import com.nexbytex.nxcode.data.WorkspaceRepository;
import com.nexbytex.nxcode.data.model.WorkspaceRecord;

import java.io.File;

/**
 * Inserts the standard demo workspaces into the production Room registry for connected
 * tests that depend on seeded Home data. Idempotent per workspace id, so it can run
 * before every test without duplicating rows.
 */
public final class WorkspaceSeed {

    private WorkspaceSeed() {
    }

    public static void ensureSeeded(@NonNull Context context) {
        // Draft and session recovery persist across activity restarts by design, so a
        // previous test's dirty tabs would otherwise resurface in the next test's shell.
        clearEditorState(context, "editor-drafts");
        clearEditorState(context, "editor-sessions");
        LaunchPrefs.clearLastWorkspaceId(context);
        WorkspaceRepository repository = ((NxCodeApplication) context.getApplicationContext())
                .getWorkspaceRepository();
        long now = System.currentTimeMillis();
        for (WorkspaceRecord record : seedWorkspaces(now)) {
            if (repository.getById(record.getId()) == null) {
                repository.insert(record);
            }
        }
    }

    private static void clearEditorState(@NonNull Context context, @NonNull String name) {
        // Matches FileEditorDraftStore/FileEditorSessionStore.DIRECTORY_NAME; kept literal
        // because those constants are package-private to production code.
        File directory = new File(context.getApplicationContext().getFilesDir(), name);
        File[] files = directory.listFiles();
        if (files == null) {
            return;
        }
        for (File file : files) {
            //noinspection ResultOfMethodCallIgnored
            file.delete();
        }
    }
}

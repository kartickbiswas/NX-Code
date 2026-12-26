package com.nexbytex.nxcode.ui.editor;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.lifecycle.ViewModel;
import androidx.lifecycle.ViewModelProvider;

/**
 * Builds {@link EditorTabsViewModel} with real SAF storage, a background executor and the
 * draft store for one workspace.
 *
 * <p>The editor ViewModel is a plain {@link ViewModel} so it stays testable on the JVM, so
 * the default factory cannot construct it: this factory is the single production wiring
 * point, passed to {@link ViewModelProvider} at both obtain sites (the IDE shell and the
 * editor panel, which share the shell-scoped instance).
 */
public final class EditorTabsViewModelFactory implements ViewModelProvider.Factory {

    private final Context appContext;
    private final String workspaceId;

    public EditorTabsViewModelFactory(@NonNull Context context, @NonNull String workspaceId) {
        this.appContext = context.getApplicationContext();
        this.workspaceId = workspaceId;
    }

    @NonNull
    @Override
    @SuppressWarnings("unchecked")
    public <T extends ViewModel> T create(@NonNull Class<T> modelClass) {
        if (modelClass.isAssignableFrom(EditorTabsViewModel.class)) {
            return (T) EditorTabsViewModel.createFor(appContext, workspaceId);
        }
        throw new IllegalArgumentException("Unknown ViewModel class: " + modelClass);
    }
}

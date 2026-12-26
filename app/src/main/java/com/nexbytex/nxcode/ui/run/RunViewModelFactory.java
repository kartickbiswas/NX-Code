package com.nexbytex.nxcode.ui.run;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.lifecycle.ViewModel;
import androidx.lifecycle.ViewModelProvider;

/**
 * Builds {@link RunViewModel} with the real registry, SAF storage and a background
 * executor — the single production wiring point, mirroring the editor ViewModel factory.
 */
public final class RunViewModelFactory implements ViewModelProvider.Factory {

    private final Context appContext;

    public RunViewModelFactory(@NonNull Context context) {
        this.appContext = context.getApplicationContext();
    }

    @NonNull
    @Override
    @SuppressWarnings("unchecked")
    public <T extends ViewModel> T create(@NonNull Class<T> modelClass) {
        if (modelClass.isAssignableFrom(RunViewModel.class)) {
            return (T) RunViewModel.createFor(appContext);
        }
        throw new IllegalArgumentException("Unknown ViewModel class: " + modelClass);
    }
}

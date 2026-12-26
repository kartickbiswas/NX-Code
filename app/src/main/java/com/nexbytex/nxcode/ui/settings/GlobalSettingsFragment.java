package com.nexbytex.nxcode.ui.settings;

import android.os.Bundle;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.nexbytex.nxcode.R;

/**
 * Main Settings screen: sectioned flat list of every settings destination.
 */
public class GlobalSettingsFragment extends BaseSettingsFragment {

    @Override
    protected int getLayoutId() {
        return R.layout.fragment_settings_main;
    }

    @Override
    protected int getTitleId() {
        return R.string.settings_title;
    }

    @Override
    protected boolean showBack() {
        return false;
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        bindRowClick(view, R.id.settings_row_appearance, R.id.appearanceSettingsFragment);
        bindRowClick(view, R.id.settings_row_language, R.id.languageSettingsFragment);
        bindRowClick(view, R.id.settings_row_notifications, R.id.notificationsSettingsFragment);

        bindRowClick(view, R.id.settings_row_editor, R.id.editorSettingsFragment);

        bindRowClick(view, R.id.settings_row_ai_assistant, R.id.aiSettingsFragment);
        bindRowClick(view, R.id.settings_row_ai_permissions, R.id.aiPermissionsFragment);

        bindRowClick(view, R.id.settings_row_projects, R.id.projectsSettingsFragment);

        bindRowClick(view, R.id.settings_row_storage, R.id.storageSettingsFragment);

        bindRowClick(view, R.id.settings_row_plugins, R.id.pluginsSettingsFragment);

        bindRowClick(view, R.id.settings_row_terminal, R.id.terminalSettingsFragment);

        bindRowClick(view, R.id.settings_row_about, R.id.aboutSettingsFragment);
    }
}

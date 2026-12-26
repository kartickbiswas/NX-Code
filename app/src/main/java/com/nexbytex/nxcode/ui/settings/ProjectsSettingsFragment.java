package com.nexbytex.nxcode.ui.settings;

import android.os.Bundle;
import android.view.View;
import android.widget.RadioGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.nexbytex.nxcode.R;
import com.nexbytex.nxcode.data.AppSettings;
import com.nexbytex.nxcode.data.model.SortMode;

/**
 * Consolidated Projects & Workspace settings. Every control here changes real behaviour;
 * list visibility never deletes a registry record.
 */
public class ProjectsSettingsFragment extends BaseSettingsFragment {

    private AppSettings settings;

    @Override
    protected int getLayoutId() {
        return R.layout.fragment_settings_projects;
    }

    @Override
    protected int getTitleId() {
        return R.string.screen_projects_settings;
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        settings = AppSettings.persisted(requireContext());

        bindSwitch(view, R.id.projects_remember_last, settings.rememberLastWorkspace(),
                settings::rememberLastWorkspace);
        bindSwitch(view, R.id.projects_restore_files, settings.restoreOpenFiles(),
                settings::restoreOpenFiles);
        bindSwitch(view, R.id.projects_show_missing, settings.showMissingWorkspaces(),
                settings::showMissingWorkspaces);
        bindSwitch(view, R.id.projects_validate, settings.validateWorkspacesOnStartup(),
                settings::validateWorkspacesOnStartup);
        bindSort(view);
    }

    private static void bindSwitch(@NonNull View root, int rowId, boolean initial,
                                   @NonNull BooleanSetting write) {
        SettingsSwitchRowView row = root.findViewById(rowId);
        if (row == null) {
            return;
        }
        row.setChecked(initial);
        row.setOnCheckedChangeListener((button, checked) -> write.set(checked));
    }

    private void bindSort(@NonNull View root) {
        RadioGroup group = root.findViewById(R.id.projects_sort_group);
        if (group == null) {
            return;
        }
        group.check(radioFor(settings.workspaceSortMode()));
        group.setOnCheckedChangeListener((radioGroup, checkedId) -> {
            SortMode mode = sortModeOf(checkedId);
            if (mode != null) {
                settings.workspaceSortMode(mode);
            }
        });
    }

    private static int radioFor(@NonNull SortMode mode) {
        switch (mode) {
            case RECENTLY_MODIFIED:
                return R.id.projects_sort_recent_modified;
            case NAME:
                return R.id.projects_sort_name;
            case CREATED:
                return R.id.projects_sort_created;
            case STATUS:
                return R.id.projects_sort_status;
            case RECENTLY_OPENED:
            default:
                return R.id.projects_sort_last_opened;
        }
    }

    @Nullable
    private static SortMode sortModeOf(int radioId) {
        if (radioId == R.id.projects_sort_last_opened) {
            return SortMode.RECENTLY_OPENED;
        }
        if (radioId == R.id.projects_sort_recent_modified) {
            return SortMode.RECENTLY_MODIFIED;
        }
        if (radioId == R.id.projects_sort_name) {
            return SortMode.NAME;
        }
        if (radioId == R.id.projects_sort_created) {
            return SortMode.CREATED;
        }
        if (radioId == R.id.projects_sort_status) {
            return SortMode.STATUS;
        }
        return null;
    }

    private interface BooleanSetting {
        void set(boolean enabled);
    }
}

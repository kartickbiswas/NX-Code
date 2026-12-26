package com.nexbytex.nxcode.ui.ai;

import android.os.Bundle;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.nexbytex.nxcode.R;
import com.nexbytex.nxcode.ai.AiToolPermission;
import com.nexbytex.nxcode.ai.AiToolPermissionSupport;
import com.nexbytex.nxcode.data.AppSettings;
import com.nexbytex.nxcode.ui.settings.BaseSettingsFragment;
import com.nexbytex.nxcode.ui.settings.SettingsSwitchRowView;

/**
 * Agent tool permissions. Only permissions backed by an implemented tool are
 * switchable; the rest are shown disabled with an explicit unavailable label so
 * a UI toggle can never imply an unimplemented write/terminal/network action.
 */
public class AiPermissionsFragment extends BaseSettingsFragment {

    @Override
    protected int getLayoutId() {
        return R.layout.fragment_settings_ai_permissions;
    }

    @Override
    protected int getTitleId() {
        return R.string.screen_ai_permissions;
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        AppSettings settings = AppSettings.persisted(requireContext());

        bindPersistedPermission(view, settings, R.id.ai_perm_read,
                AiToolPermission.WORKSPACE_READ);
        markUnavailable(view, R.id.ai_perm_write);
        markUnavailable(view, R.id.ai_perm_run);
        markUnavailable(view, R.id.ai_perm_destructive);
        markUnavailable(view, R.id.ai_perm_network);

        View status = view.findViewById(R.id.ai_perm_status);
        status.setVisibility(settings.aiEnabled() ? View.GONE : View.VISIBLE);
    }

    private void bindPersistedPermission(@NonNull View view, @NonNull AppSettings settings,
                                         int rowId, @NonNull AiToolPermission permission) {
        SettingsSwitchRowView row = view.findViewById(rowId);
        if (!AiToolPermissionSupport.isSupported(permission)) {
            markUnavailable(view, rowId);
            return;
        }
        row.setChecked(settings.aiPermissionGranted(permission.getId()));
        row.setOnCheckedChangeListener((button, checked) ->
                settings.aiPermissionGranted(permission.getId(), checked));
    }

    private void markUnavailable(@NonNull View view, int rowId) {
        View row = view.findViewById(rowId);
        if (row instanceof SettingsSwitchRowView) {
            ((SettingsSwitchRowView) row).setChecked(false);
            ((SettingsSwitchRowView) row).setSwitchEnabled(false);
        } else {
            row.setEnabled(false);
        }
        row.setAlpha(0.6f);
    }
}

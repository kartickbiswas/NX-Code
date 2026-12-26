package com.nexbytex.nxcode.ui.settings;

import android.Manifest;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.view.View;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.nexbytex.nxcode.R;
import com.nexbytex.nxcode.data.AppSettings;
import com.nexbytex.nxcode.notifications.AiNotifications;

/**
 * Notification preferences. The only real producer is the AI assistant, so the
 * screen exposes a master switch plus that one category; build, test and download
 * alerts are listed as planned instead of pretending to work.
 */
public class NotificationsSettingsFragment extends BaseSettingsFragment {

    private AppSettings settings;
    private SettingsSwitchRowView masterRow;
    private SettingsSwitchRowView aiRow;
    private SettingsRowView statusRow;
    private ActivityResultLauncher<String> permissionLauncher;

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        permissionLauncher = registerForActivityResult(
                new ActivityResultContracts.RequestPermission(), granted -> refreshRows());
    }

    @Override
    protected int getLayoutId() {
        return R.layout.fragment_settings_notifications;
    }

    @Override
    protected int getTitleId() {
        return R.string.screen_notifications_settings;
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        settings = AppSettings.persisted(requireContext());

        masterRow = view.findViewById(R.id.notifications_master);
        aiRow = view.findViewById(R.id.notifications_ai);
        statusRow = view.findViewById(R.id.notifications_status);

        // Render stored values before listeners exist so restoring state cannot persist.
        masterRow.setChecked(settings.notificationsEnabled());
        aiRow.setChecked(settings.notificationsAi());

        masterRow.setOnCheckedChangeListener((button, checked) -> {
            settings.notificationsEnabled(checked);
            if (!checked) {
                AiNotifications.cancel(requireContext());
            }
            refreshRows();
            if (checked) {
                requestPermissionIfNeeded();
            }
        });
        aiRow.setOnCheckedChangeListener((button, checked) -> {
            settings.notificationsAi(checked);
            if (!checked) {
                AiNotifications.cancel(requireContext());
            }
            refreshRows();
            if (checked) {
                requestPermissionIfNeeded();
            }
        });
        statusRow.setOnClickListener(v -> openSystemNotificationSettings());

        refreshRows();
    }

    @Override
    public void onResume() {
        super.onResume();
        // The user can change permission, the app switch or the channel outside the app.
        refreshRows();
    }

    private void refreshRows() {
        if (masterRow == null || statusRow == null) {
            return;
        }
        boolean masterEnabled = settings.notificationsEnabled();
        masterRow.setChecked(masterEnabled);
        aiRow.setChecked(settings.notificationsAi());
        aiRow.setSwitchEnabled(masterEnabled);
        statusRow.setRowSubtitle(statusSubtitle(masterEnabled));
    }

    private String statusSubtitle(boolean masterEnabled) {
        if (!masterEnabled) {
            return getString(R.string.notifications_status_master_off);
        }
        switch (AiNotifications.availability(requireContext())) {
            case PERMISSION_REQUIRED:
                return getString(R.string.notifications_status_permission);
            case APP_DISABLED:
                return getString(R.string.notifications_status_app_disabled);
            case CHANNEL_DISABLED:
                return getString(R.string.notifications_status_channel_disabled);
            case READY:
            default:
                return getString(R.string.notifications_status_ready);
        }
    }

    private void requestPermissionIfNeeded() {
        if (!settings.notificationsEnabled() || !settings.notificationsAi()) {
            return;
        }
        if (AiNotifications.needsRuntimePermission(requireContext())) {
            permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS);
        }
    }

    private void openSystemNotificationSettings() {
        Context context = requireContext();
        Intent intent;
        if (AiNotifications.availability(context)
                == AiNotifications.Availability.CHANNEL_DISABLED) {
            intent = new Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, context.getPackageName())
                    .putExtra(Settings.EXTRA_CHANNEL_ID, AiNotifications.CHANNEL_AI);
        } else {
            intent = new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, context.getPackageName());
        }
        if (tryStart(intent)) {
            return;
        }
        Intent appDetails = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", context.getPackageName(), null));
        if (tryStart(appDetails)) {
            return;
        }
        showToast(R.string.notifications_status_settings_unavailable);
    }

    private boolean tryStart(@NonNull Intent intent) {
        try {
            startActivity(intent);
            return true;
        } catch (ActivityNotFoundException missing) {
            return false;
        }
    }
}

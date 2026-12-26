package com.nexbytex.nxcode.ui.settings;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.res.Configuration;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;

import com.nexbytex.nxcode.R;
import com.nexbytex.nxcode.data.ThemePrefs;
import com.nexbytex.nxcode.data.storage.StoragePrefs;
import com.nexbytex.nxcode.ui.common.MotionPolicy;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

/**
 * About screen for the build installed on this device. Only rows backed by
 * something real navigate anywhere: version and build come from the package,
 * notices ship in assets, and the release notes describe this version. Every
 * other destination is shown as not configured instead of being wired to a
 * placeholder, because NX Code publishes no website, policy, terms or support
 * address for this build.
 */
public class AboutSettingsFragment extends BaseSettingsFragment {

    @Override
    protected int getLayoutId() {
        return R.layout.fragment_settings_about;
    }

    @Override
    protected int getTitleId() {
        return R.string.screen_about;
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        bindVersionInfo(view);
        bindRowClick(view, R.id.about_licenses, R.id.licensesFragment);
        bindRowClick(view, R.id.about_whats_new, R.id.whatsNewFragment);

        View report = view.findViewById(R.id.about_report_problem);
        if (report != null) {
            report.setOnClickListener(v -> showDiagnosticReport());
        }
    }

    private void bindVersionInfo(@NonNull View view) {
        SettingsRowView versionRow = view.findViewById(R.id.about_version);
        SettingsRowView buildRow = view.findViewById(R.id.about_build);
        TextView nameView = view.findViewById(R.id.about_name);
        AppBuildInfo info = AppBuildInfo.read(requireContext());
        String unknown = getString(R.string.about_value_unknown);
        nameView.setText(info.getLabel() == null ? getString(R.string.app_name) : info.getLabel());
        versionRow.setRowSubtitle(orUnknown(info.getVersionName(), unknown));
        buildRow.setRowSubtitle(orUnknown(info.getBuildNumber(), unknown));
    }

    /**
     * The local report. Submission is not configured, so nothing leaves the device:
     * the text is shown and can be copied. It carries build and device facts only —
     * no project files, storage paths, workspace names or credentials.
     */
    private void showDiagnosticReport() {
        Context context = requireContext();
        AppBuildInfo info = AppBuildInfo.read(context);
        String unknown = getString(R.string.about_value_unknown);
        Configuration configuration = context.getResources().getConfiguration();
        boolean storageReady = StoragePrefs.getStorageTree(context) != null;
        SimpleDateFormat utc = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US);
        utc.setTimeZone(TimeZone.getTimeZone("UTC"));

        DiagnosticReport report = DiagnosticReport
                .builder(getString(R.string.about_report_title))
                .addField(getString(R.string.diag_field_app),
                        info.getLabel() == null ? getString(R.string.app_name) : info.getLabel())
                .addField(getString(R.string.diag_field_version),
                        orUnknown(info.getVersionName(), unknown))
                .addField(getString(R.string.diag_field_build),
                        orUnknown(info.getBuildNumber(), unknown))
                .addField(getString(R.string.diag_field_android),
                        Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + ")")
                .addField(getString(R.string.diag_field_device),
                        Build.MANUFACTURER + " " + Build.MODEL)
                .addField(getString(R.string.diag_field_language),
                        configuration.getLocales().get(0).toLanguageTag())
                .addField(getString(R.string.diag_field_theme),
                        ThemePrefs.getThemeMode(context))
                .addField(getString(R.string.diag_field_motion),
                        MotionPolicy.isReduced(context)
                                ? getString(R.string.diag_state_on)
                                : getString(R.string.diag_state_off))
                .addField(getString(R.string.diag_field_storage),
                        getString(storageReady ? R.string.diag_state_configured
                                : R.string.diag_state_not_configured))
                .addField(getString(R.string.diag_field_generated), utc.format(new Date()))
                .setNote(getString(R.string.about_report_problem_note))
                .build();

        String text = report.getText();
        View content = getLayoutInflater().inflate(R.layout.dialog_diagnostic_report, null);
        ((TextView) content.findViewById(R.id.diagnostic_report_body)).setText(text);
        new AlertDialog.Builder(context)
                .setTitle(R.string.about_report_title)
                .setView(content)
                .setPositiveButton(R.string.about_copy, (dialog, which) ->
                        copyToClipboard(text))
                .setNegativeButton(R.string.about_close, null)
                .show();
    }

    private void copyToClipboard(@NonNull String text) {
        ClipboardManager clipboard = (ClipboardManager)
                requireContext().getSystemService(Context.CLIPBOARD_SERVICE);
        if (clipboard == null) {
            showToast(R.string.about_report_copy_failed);
            return;
        }
        clipboard.setPrimaryClip(ClipData.newPlainText(
                getString(R.string.about_report_title), text));
        showToast(R.string.about_report_copied);
    }

    private static String orUnknown(@Nullable String value, String unknown) {
        return value == null || value.isEmpty() ? unknown : value;
    }
}

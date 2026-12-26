package com.nexbytex.nxcode.ui.settings;

import android.content.Context;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.navigation.Navigation;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.nexbytex.nxcode.NavArgs;
import com.nexbytex.nxcode.NxCodeApplication;
import com.nexbytex.nxcode.R;
import com.nexbytex.nxcode.data.model.PluginRecord;
import com.nexbytex.nxcode.data.model.PluginType;
import com.nexbytex.nxcode.data.plugin.BuiltinPluginCatalog;
import com.nexbytex.nxcode.data.plugin.PluginError;
import com.nexbytex.nxcode.data.plugin.PluginManager;
import com.nexbytex.nxcode.data.plugin.PluginManifest;
import com.nexbytex.nxcode.data.plugin.PluginPackageReader;
import com.nexbytex.nxcode.data.plugin.PluginResult;
import com.nexbytex.nxcode.data.plugin.PluginVersionComparator;

import java.io.IOException;
import java.io.InputStream;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Plugins screen bound to the real plugin registry.
 *
 * <p>Row states:
 * <ul>
 *   <li>Built-in rows with a registry record show real status, version and permissions;
 *       essential built-ins have their switch locked (cannot be disabled).</li>
 *   <li>Catalogue entries without a registry record (Java/Web language support, and the
 *       community Markdown/Git/REST entries) are honest placeholders: the switch is off
 *       and disabled, and no uninstall action is offered.</li>
 *   <li>Genuinely installed community plugins get a real toggle and a real uninstall
 *       action backed by {@link PluginManager}; a row is only removed when the manager
 *       confirms the uninstall.</li>
 * </ul>
 */
public class PluginsSettingsFragment extends BaseSettingsFragment {

    /** Suppresses listener recursion while the fragment programmatically flips a switch. */
    private boolean suppressToggle;

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final PluginVersionComparator versions = new PluginVersionComparator();
    private ExecutorService packageReader;
    private ActivityResultLauncher<String[]> packagePicker;
    private boolean installInProgress;
    private boolean autoInstallLaunched;

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        packageReader = Executors.newSingleThreadExecutor();
        packagePicker = registerForActivityResult(new ActivityResultContracts.OpenDocument(),
                uri -> {
                    if (uri == null) {
                        showToast(R.string.plugins_install_cancelled);
                        return;
                    }
                    readPackage(uri);
                });
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        if (packageReader != null) {
            packageReader.shutdownNow();
        }
    }

    @Override
    protected int getLayoutId() {
        return R.layout.fragment_settings_plugins;
    }

    @Override
    protected int getTitleId() {
        return R.string.screen_plugins_settings;
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        PluginManager manager = pluginManager();

        // Static built-in rows bound to real registry records.
        bindRecordRow(view.findViewById(R.id.plugin_website_type),
                manager.find(BuiltinPluginCatalog.ID_WEBSITE));
        bindRecordRow(view.findViewById(R.id.plugin_nx_themes),
                manager.find(BuiltinPluginCatalog.ID_THEMES));

        // Language highlighting ships in the core editor, so these rows describe a
        // built-in capability rather than a missing or installable plugin.
        bindCoreCapabilityRow(view.findViewById(R.id.plugin_java_lang),
                R.string.plugin_java_lang_sub);
        bindCoreCapabilityRow(view.findViewById(R.id.plugin_web_langs),
                R.string.plugin_web_langs_sub);

        // Registry-driven rows for everything not already bound above.
        populateDynamicRows(view, manager);

        // Community catalogue entries: not installed by this build, so they are static,
        // non-interactive placeholders rather than fake toggles.
        bindPlaceholderRow(view.findViewById(R.id.plugin_markdown_row),
                R.string.plugin_markdown_preview_sub);
        bindPlaceholderRow(view.findViewById(R.id.plugin_git_row),
                R.string.plugin_git_tools_sub);
        bindPlaceholderRow(view.findViewById(R.id.plugin_rest_row),
                R.string.plugin_rest_client_sub);

        // Installed community plugins (if any) get real actions.
        populateCommunityRows(view, manager);

        View installAction = view.findViewById(R.id.plugins_install_action);
        installAction.setOnClickListener(v -> packagePicker.launch(new String[]{"*/*"}));
        maybeLaunchPackagePicker(view);
    }

    /** The Store's "Install from file" action routes here with a one-shot flag. */
    private void maybeLaunchPackagePicker(@NonNull View view) {
        Bundle args = getArguments();
        if (autoInstallLaunched || args == null
                || !args.getBoolean(NavArgs.AUTO_INSTALL_PACKAGE, false)) {
            return;
        }
        autoInstallLaunched = true;
        // Consume the flag so a recreated view never reopens the picker on its own.
        args.remove(NavArgs.AUTO_INSTALL_PACKAGE);
        view.post(() -> {
            if (isAdded()) {
                packagePicker.launch(new String[]{"*/*"});
            }
        });
    }

    @Override
    public void onResume() {
        super.onResume();
        // Details can change enablement, grants or uninstall state; re-read the registry.
        refreshCommunityRows();
    }

    @NonNull
    private PluginManager pluginManager() {
        return ((NxCodeApplication) requireActivity().getApplication()).getPluginManager();
    }

    /** Binds a static built-in row to its registry record; missing record degrades to
     * the honest placeholder state. */
    private void bindRecordRow(@Nullable SettingsSwitchRowView row,
                               @Nullable PluginRecord record) {
        if (row == null) {
            return;
        }
        if (record == null) {
            row.setChecked(false);
            row.setSwitchEnabled(false);
            return;
        }
        row.setRowSubtitle(formatMeta(record));
        row.setChecked(record.isEnabled());
        if (record.isEssential()) {
            row.setSwitchEnabled(false);
            return;
        }
        bindToggle(row, record);
    }

    /** Builds the registry-driven rows for plugins without a static row. */
    private void populateDynamicRows(@NonNull View view, @NonNull PluginManager manager) {
        LinearLayout container = view.findViewById(R.id.plugins_builtin_container);
        if (container == null) {
            return;
        }
        Set<String> staticallyBound = new HashSet<>(Arrays.asList(
                BuiltinPluginCatalog.ID_WEBSITE, BuiltinPluginCatalog.ID_THEMES));
        for (PluginRecord record : manager.getAll()) {
            if (record.getType() != PluginType.BUILT_IN) {
                continue;
            }
            if (staticallyBound.contains(record.getId())) {
                continue;
            }
            SettingsSwitchRowView row = new SettingsSwitchRowView(requireContext());
            row.setRowTitle(record.getName());
            row.setRowSubtitle(formatMeta(record));
            row.setChecked(record.isEnabled());
            if (record.isEssential()) {
                row.setSwitchEnabled(false);
            } else {
                bindToggle(row, record);
            }
            container.addView(row);
        }
    }

    /** Wires enable/disable for non-essential records with failure rollback. */
    private void bindToggle(@NonNull SettingsSwitchRowView row,
                            @NonNull PluginRecord record) {
        row.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (suppressToggle) {
                return;
            }
            suppressToggle = true;
            try {
                PluginResult<Void> result = isChecked
                        ? pluginManager().enable(record.getId())
                        : pluginManager().disable(record.getId());
                if (!result.isSuccess()) {
                    buttonView.setChecked(!isChecked);
                    showToast(R.string.toast_plugin_op_failed);
                    return;
                }
                PluginRecord updated = pluginManager().find(record.getId());
                if (updated != null) {
                    row.setRowSubtitle(formatMeta(updated));
                }
            } finally {
                suppressToggle = false;
            }
        });
    }

    /** Built-in capability of the core app; no plugin exists or is needed. */
    private void bindCoreCapabilityRow(@Nullable SettingsSwitchRowView row, int descriptionRes) {
        if (row == null) {
            return;
        }
        row.setRowSubtitle(getString(descriptionRes));
        row.setChecked(false);
        row.setSwitchEnabled(false);
    }

    /** Placeholder state for catalogue entries with no implementation behind them. */
    private void bindPlaceholderRow(@Nullable SettingsSwitchRowView row, int descriptionRes) {
        if (row == null) {
            return;
        }
        row.setRowSubtitle(getString(R.string.plugin_meta_placeholder,
                getString(descriptionRes)));
        row.setChecked(false);
        row.setSwitchEnabled(false);
    }

    /** Builds real rows for installed community plugins; absent when none are installed. */
    private void populateCommunityRows(@NonNull View view, @NonNull PluginManager manager) {
        LinearLayout container = view.findViewById(R.id.plugins_community_container);
        if (container == null) {
            return;
        }
        for (PluginRecord record : manager.getAll()) {
            if (record.getType() != PluginType.COMMUNITY) {
                continue;
            }
            View item = getLayoutInflater().inflate(
                    R.layout.item_settings_plugin_community, container, false);
            SettingsSwitchRowView row = item.findViewById(R.id.plugin_row_switch);
            row.setRowTitle(record.getName());
            row.setRowSubtitle(formatMeta(record));
            row.setChecked(record.isEnabled());
            bindToggle(row, record);
            Button details = item.findViewById(R.id.plugin_row_details);
            details.setOnClickListener(v -> openDetails(v, record.getId()));
            Button uninstall = item.findViewById(R.id.plugin_row_uninstall);
            uninstall.setOnClickListener(v -> confirmUninstall(item, record));
            container.addView(item);
        }
    }

    private void openDetails(@NonNull View source, @NonNull String pluginId) {
        Bundle args = new Bundle();
        args.putString(PluginDetailsFragment.ARG_PLUGIN_ID, pluginId);
        Navigation.findNavController(source)
                .navigate(R.id.pluginDetailsFragment, args);
    }

    private void confirmUninstall(@NonNull View item, @NonNull PluginRecord record) {
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle(getString(R.string.plugins_uninstall_title, record.getName()))
                .setMessage(R.string.plugins_uninstall_message)
                .setPositiveButton(R.string.plugins_uninstall_action,
                        (dialog, which) -> uninstall(item, record))
                .setNegativeButton(R.string.confirm_cancel, null)
                .show();
    }

    /** Removes the row only when the manager confirms the uninstall. */
    private void uninstall(@NonNull View item, @NonNull PluginRecord record) {
        if (!pluginManager().uninstall(record.getId()).isSuccess()) {
            showToast(R.string.toast_plugin_op_failed);
            return;
        }
        if (item.getParent() instanceof LinearLayout) {
            ((LinearLayout) item.getParent()).removeView(item);
        }
        Toast.makeText(requireContext(),
                getString(R.string.toast_plugin_uninstalled, record.getName()),
                Toast.LENGTH_SHORT).show();
    }

    /** Reads the picked document off the main thread, bounded by the package format limit. */
    private void readPackage(@NonNull Uri uri) {
        if (installInProgress) {
            return;
        }
        installInProgress = true;
        Context appContext = requireContext().getApplicationContext();
        packageReader.execute(() -> {
            PluginResult<PluginPackageReader.PackageData> result;
            try (InputStream in = appContext.getContentResolver().openInputStream(uri)) {
                result = new PluginPackageReader().read(in);
            } catch (SecurityException e) {
                result = PluginResult.error(PluginError.PERMISSION_DENIED,
                        "read permission denied for the selected package");
            } catch (IOException | RuntimeException e) {
                result = PluginResult.error(PluginError.READ_FAILED,
                        "could not read the selected package: " + e.getMessage());
            }
            PluginResult<PluginPackageReader.PackageData> finalResult = result;
            mainHandler.post(() -> {
                installInProgress = false;
                if (isAdded()) {
                    handlePackage(finalResult);
                }
            });
        });
    }

    private void handlePackage(
            @NonNull PluginResult<PluginPackageReader.PackageData> result) {
        if (!result.isSuccess()) {
            showPluginError(result, false);
            return;
        }
        PluginPackageReader.PackageData data = result.getData();
        if (data == null) {
            showPluginError(
                    PluginResult.error(PluginError.INVALID_PACKAGE, "package is empty"), false);
            return;
        }
        PluginManifest manifest = data.getManifest();
        PluginManager manager = pluginManager();
        PluginRecord existing = manager.find(manifest.getId());
        if (existing != null) {
            if (existing.getType() == PluginType.BUILT_IN) {
                showPluginError(PluginResult.error(PluginError.BUILT_IN_PROTECTED,
                        "built-in plugin ids cannot be replaced: " + manifest.getId()), true);
                return;
            }
            PluginResult<PluginManifest> preflight = manager.preflightUpdate(manifest);
            if (!preflight.isSuccess()) {
                showPluginError(preflight, true);
                return;
            }
            confirmUpdate(data, existing);
            return;
        }
        PluginResult<PluginManifest> preflight = manager.preflightInstall(manifest);
        if (!preflight.isSuccess()) {
            showPluginError(preflight, false);
            return;
        }
        confirmInstall(data);
    }

    /** Shows identity, version, declared permissions and the no-code guarantee before install. */
    private void confirmInstall(@NonNull PluginPackageReader.PackageData data) {
        PluginManifest manifest = data.getManifest();
        String permissions = manifest.getPermissions().isEmpty()
                ? getString(R.string.plugins_install_permissions_none)
                : TextUtils.join(", ", manifest.getPermissions());
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle(getString(R.string.plugins_install_confirm_title, manifest.getName()))
                .setMessage(getString(R.string.plugins_install_confirm_message,
                        manifest.getId(), manifest.getVersion(), manifest.getApiVersion(),
                        permissions))
                .setPositiveButton(R.string.plugins_install_confirm_action,
                        (dialog, which) -> applyPackage(data))
                .setNegativeButton(R.string.confirm_cancel,
                        (dialog, which) -> showToast(R.string.plugins_install_cancelled))
                .show();
    }

    /** Confirms replacing an installed package, including version and grant-retention rules. */
    private void confirmUpdate(@NonNull PluginPackageReader.PackageData data,
                               @NonNull PluginRecord installed) {
        PluginManifest manifest = data.getManifest();
        boolean reinstall = versions.compare(manifest.getVersion(), installed.getVersion()) == 0;
        String permissions = manifest.getPermissions().isEmpty()
                ? getString(R.string.plugins_install_permissions_none)
                : TextUtils.join(", ", manifest.getPermissions());
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle(getString(reinstall
                                ? R.string.plugins_update_reinstall_title
                                : R.string.plugins_update_confirm_title,
                        manifest.getName()))
                .setMessage(getString(R.string.plugins_update_confirm_message,
                        installed.getVersion(), manifest.getVersion(), manifest.getApiVersion(),
                        permissions))
                .setPositiveButton(reinstall
                                ? R.string.plugins_reinstall_confirm_action
                                : R.string.plugins_update_confirm_action,
                        (dialog, which) -> applyPackage(data))
                .setNegativeButton(R.string.confirm_cancel,
                        (dialog, which) -> showToast(R.string.plugins_install_cancelled))
                .show();
    }

    /** Installs a new id or updates an existing community id from the same package. */
    private void applyPackage(@NonNull PluginPackageReader.PackageData data) {
        PluginManager manager = pluginManager();
        PluginManifest manifest = data.getManifest();
        PluginRecord installed = manager.find(manifest.getId());
        boolean update = installed != null && installed.getType() == PluginType.COMMUNITY;
        boolean reinstall = update
                && versions.compare(manifest.getVersion(), installed.getVersion()) == 0;
        PluginResult<String> result = update
                ? manager.update(data.getJson())
                : manager.install(data.getJson());
        if (!result.isSuccess()) {
            showPluginError(result, update);
            return;
        }
        refreshCommunityRows();
        String message;
        if (reinstall) {
            message = getString(R.string.plugins_reinstall_success,
                    manifest.getName(), manifest.getVersion());
        } else if (update) {
            message = getString(R.string.plugins_update_success,
                    manifest.getName(), manifest.getVersion());
        } else {
            message = getString(R.string.plugins_install_success, manifest.getName());
        }
        Toast.makeText(requireContext(), message, Toast.LENGTH_SHORT).show();
    }

    private void refreshCommunityRows() {
        View view = getView();
        if (view == null) {
            return;
        }
        LinearLayout container = view.findViewById(R.id.plugins_community_container);
        if (container == null) {
            return;
        }
        container.removeAllViews();
        populateCommunityRows(view, pluginManager());
    }

    private void showPluginError(@NonNull PluginResult<?> result, boolean update) {
        PluginError error = result.getError();
        if (error == null) {
            error = PluginError.INVALID_MANIFEST;
        }
        String detail = result.getDetail() == null ? "" : result.getDetail();
        String message;
        switch (PluginInstallFeedback.kindFor(error)) {
            case INCOMPATIBLE:
                message = getString(R.string.plugins_install_error_incompatible, detail);
                break;
            case ALREADY_INSTALLED:
                message = getString(R.string.plugins_install_error_duplicate);
                break;
            case RESERVED_ID:
                message = getString(R.string.plugins_install_error_reserved, detail);
                break;
            case PROTECTED:
                message = getString(update
                        ? R.string.plugins_update_error_protected
                        : R.string.plugins_install_error_protected);
                break;
            case PACKAGE_STATE:
                message = getString(update
                        ? R.string.plugins_update_error_missing_package
                        : R.string.plugins_install_error_package_state, detail);
                break;
            case DOWNGRADE:
                message = getString(update
                        ? R.string.plugins_update_error_downgrade
                        : R.string.plugins_install_error_downgrade, detail);
                break;
            case PERMISSION:
                message = getString(R.string.plugins_install_error_permission);
                break;
            case STORAGE:
                message = getString(R.string.plugins_install_error_storage, detail);
                break;
            case GENERIC:
                message = getString(R.string.plugins_install_error_generic, detail);
                break;
            case INVALID_PACKAGE:
            default:
                message = getString(R.string.plugins_install_error_invalid, detail);
                break;
        }
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle(update
                        ? R.string.plugins_update_error_title
                        : R.string.plugins_install_error_title)
                .setMessage(message)
                .setPositiveButton(R.string.dialog_ok, null)
                .show();
    }

    @NonNull
    private String formatMeta(@NonNull PluginRecord record) {
        return formatMeta(record.getDescription(), record);
    }

    @NonNull
    private String formatMeta(@NonNull String description, @NonNull PluginRecord record) {
        String status;
        if (record.getError() != null) {
            status = getString(R.string.plugin_status_error);
        } else if (record.isEnabled()) {
            status = getString(R.string.plugin_status_enabled);
        } else {
            status = getString(R.string.plugin_status_disabled);
        }
        if (record.getDeclaredPermissions().isEmpty()) {
            return getString(R.string.plugin_meta, description, status, record.getVersion());
        }
        return getString(R.string.plugin_meta_perms, description, status, record.getVersion(),
                TextUtils.join(", ", record.getDeclaredPermissions()));
    }
}

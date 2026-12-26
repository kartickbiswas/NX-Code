package com.nexbytex.nxcode.ui.settings;

import android.content.Context;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.appcompat.widget.Toolbar;
import androidx.navigation.Navigation;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.nexbytex.nxcode.NxCodeApplication;
import com.nexbytex.nxcode.R;
import com.nexbytex.nxcode.data.model.PluginRecord;
import com.nexbytex.nxcode.data.model.PluginType;
import com.nexbytex.nxcode.data.plugin.PluginApiVersion;
import com.nexbytex.nxcode.data.plugin.PluginCompatibilityChecker;
import com.nexbytex.nxcode.data.plugin.PluginError;
import com.nexbytex.nxcode.data.plugin.PluginManager;
import com.nexbytex.nxcode.data.plugin.PluginManifest;
import com.nexbytex.nxcode.data.plugin.PluginPackageReader;
import com.nexbytex.nxcode.data.plugin.PluginPermission;
import com.nexbytex.nxcode.data.plugin.PluginResult;
import com.nexbytex.nxcode.data.plugin.PluginVersionComparator;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Per-plugin details: identity, compatibility, package integrity, declared/granted
 * permissions, and the actions the plugin core actually supports.
 *
 * <p>Permission switches call {@link PluginManager#setPermissionGranted}. A revocation is
 * persisted immediately and the live {@code PluginContext} denies the next API call.
 * Data-only contributions are not permission-gated, so they stay registered.
 */
public class PluginDetailsFragment extends BaseSettingsFragment {

    public static final String ARG_PLUGIN_ID = "pluginId";

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final PluginCompatibilityChecker compatibility = new PluginCompatibilityChecker();
    private final PluginVersionComparator versions = new PluginVersionComparator();
    private ExecutorService packageReader;
    private ActivityResultLauncher<String[]> packagePicker;
    private boolean packageReadInProgress;
    private boolean suppressPermissionToggle;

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
        return R.layout.fragment_plugin_details;
    }

    @Override
    protected int getTitleId() {
        return R.string.screen_plugin_details;
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        render();
    }

    @Override
    public void onResume() {
        super.onResume();
        render();
    }

    @NonNull
    private PluginManager pluginManager() {
        return ((NxCodeApplication) requireActivity().getApplication()).getPluginManager();
    }

    @NonNull
    private String pluginId() {
        Bundle args = getArguments();
        String id = args == null ? null : args.getString(ARG_PLUGIN_ID);
        return id == null ? "" : id;
    }

    private void render() {
        View view = getView();
        if (view == null) {
            return;
        }
        PluginRecord record = pluginManager().find(pluginId());
        View content = view.findViewById(R.id.plugin_detail_content);
        TextView missing = view.findViewById(R.id.plugin_detail_missing);
        TextView name = view.findViewById(R.id.plugin_detail_name);
        TextView description = view.findViewById(R.id.plugin_detail_description);
        TextView status = view.findViewById(R.id.plugin_detail_status);
        TextView error = view.findViewById(R.id.plugin_detail_error);
        Toolbar toolbar = view.findViewById(R.id.screen_toolbar);

        if (record == null) {
            content.setVisibility(View.GONE);
            missing.setVisibility(View.VISIBLE);
            name.setText(R.string.screen_plugin_details);
            description.setText(R.string.plugin_detail_description_missing);
            status.setVisibility(View.GONE);
            error.setVisibility(View.GONE);
            toolbar.setTitle(R.string.screen_plugin_details);
            return;
        }

        content.setVisibility(View.VISIBLE);
        missing.setVisibility(View.GONE);
        name.setText(record.getName());
        description.setText(record.getDescription());
        description.setVisibility(record.getDescription().isEmpty() ? View.GONE : View.VISIBLE);
        status.setVisibility(View.VISIBLE);
        status.setText(getString(R.string.plugin_detail_status, statusOf(record)));
        toolbar.setTitle(record.getName());
        if (record.getError() == null) {
            error.setVisibility(View.GONE);
        } else {
            error.setVisibility(View.VISIBLE);
            error.setText(getString(R.string.plugin_detail_error, record.getError()));
        }

        bindRow(view, R.id.plugin_detail_id_row, record.getId());
        bindRow(view, R.id.plugin_detail_version_row, record.getVersion());
        bindRow(view, R.id.plugin_detail_type_row, getString(record.getType() == PluginType.BUILT_IN
                ? R.string.plugin_detail_type_builtin
                : R.string.plugin_detail_type_community));
        bindRow(view, R.id.plugin_detail_api_row,
                getString(R.string.plugin_detail_api_value, record.getApiVersion(),
                        PluginApiVersion.MIN_SUPPORTED, PluginApiVersion.CURRENT));
        bindRow(view, R.id.plugin_detail_compatibility_row,
                getString(compatibility.check(record.getApiVersion())
                        == PluginCompatibilityChecker.Compatibility.COMPATIBLE
                        ? R.string.plugin_detail_compatible
                        : R.string.plugin_detail_incompatible));
        bindRow(view, R.id.plugin_detail_package_row, packageStatus(record));

        bindPermissions(view, record);
        bindActions(view, record);
    }

    private void bindRow(@NonNull View root, int rowId, @NonNull String value) {
        SettingsRowView row = root.findViewById(rowId);
        if (row != null) {
            row.setRowSubtitle(value);
        }
    }

    @NonNull
    private String statusOf(@NonNull PluginRecord record) {
        if (record.getError() != null) {
            return getString(R.string.plugin_status_error);
        }
        return getString(record.isEnabled()
                ? R.string.plugin_status_enabled
                : R.string.plugin_status_disabled);
    }

    @NonNull
    private String packageStatus(@NonNull PluginRecord record) {
        if (record.getType() != PluginType.COMMUNITY) {
            return getString(R.string.plugin_detail_package_bundled);
        }
        PluginManager manager = pluginManager();
        if (!manager.hasPackage(record.getId())) {
            return getString(R.string.plugin_detail_package_missing);
        }
        if (!manager.isPackageIntact(record.getId())) {
            return getString(R.string.plugin_detail_package_modified);
        }
        return getString(R.string.plugin_detail_package_verified);
    }

    private void bindPermissions(@NonNull View root, @NonNull PluginRecord record) {
        LinearLayout container = root.findViewById(R.id.plugin_detail_permissions_container);
        TextView none = root.findViewById(R.id.plugin_detail_no_permissions);
        View revokeAll = root.findViewById(R.id.plugin_detail_revoke_all);
        container.removeAllViews();

        List<String> declared = record.getDeclaredPermissions();
        none.setVisibility(declared.isEmpty() ? View.VISIBLE : View.GONE);
        for (String permissionId : declared) {
            PluginPermission permission = PluginPermission.fromId(permissionId);
            if (permission == null) {
                continue;
            }
            SettingsSwitchRowView row = new SettingsSwitchRowView(requireContext());
            row.setRowTitle(permissionId);
            row.setRowSubtitle(getString(permissionSubtitle(permission)));
            row.setChecked(record.hasGrantedPermission(permissionId));
            row.setSwitchEnabled(record.getType() != PluginType.BUILT_IN);
            row.setOnCheckedChangeListener((buttonView, isChecked) -> {
                if (suppressPermissionToggle) {
                    return;
                }
                changePermission(record.getId(), permission, isChecked, row);
            });
            container.addView(row);
        }

        boolean canChange = record.getType() == PluginType.COMMUNITY;
        revokeAll.setVisibility(canChange && !record.getGrantedPermissions().isEmpty()
                ? View.VISIBLE
                : View.GONE);
        revokeAll.setOnClickListener(v -> revokeAll(record.getId()));
    }

    @StringRes
    private int permissionSubtitle(@NonNull PluginPermission permission) {
        switch (permission) {
            case WORKSPACE_READ:
                return R.string.plugin_permission_workspace_read_sub;
            case WORKSPACE_WRITE:
                return R.string.plugin_permission_workspace_write_sub;
            case WORKSPACE_CREATE:
                return R.string.plugin_permission_workspace_create_sub;
            case TERMINAL_EXECUTE:
                return R.string.plugin_permission_terminal_execute_sub;
            case NETWORK_ACCESS:
            default:
                return R.string.plugin_permission_network_access_sub;
        }
    }

    private void changePermission(@NonNull String pluginId,
                                  @NonNull PluginPermission permission,
                                  boolean granted,
                                  @NonNull SettingsSwitchRowView row) {
        PluginResult<Void> result = pluginManager().setPermissionGranted(
                pluginId, permission, granted);
        if (!result.isSuccess()) {
            suppressPermissionToggle = true;
            row.setChecked(!granted);
            suppressPermissionToggle = false;
            showPermissionError(result, permission);
            return;
        }
        Toast.makeText(requireContext(), getString(granted
                        ? R.string.toast_plugin_permission_granted
                        : R.string.toast_plugin_permission_revoked,
                permission.getId()), Toast.LENGTH_SHORT).show();
        render();
    }

    private void revokeAll(@NonNull String pluginId) {
        PluginResult<Void> result = pluginManager().revokeAllPermissions(pluginId);
        if (!result.isSuccess()) {
            showActionError(result);
            return;
        }
        render();
    }

    private void bindActions(@NonNull View root, @NonNull PluginRecord record) {
        boolean community = record.getType() == PluginType.COMMUNITY;
        View communityActions = root.findViewById(R.id.plugin_detail_community_actions);
        View builtinNote = root.findViewById(R.id.plugin_detail_builtin_note);
        communityActions.setVisibility(community ? View.VISIBLE : View.GONE);
        builtinNote.setVisibility(community ? View.GONE : View.VISIBLE);

        TextView toggle = root.findViewById(R.id.plugin_detail_toggle);
        toggle.setText(record.isEnabled()
                ? R.string.plugin_detail_disable
                : R.string.plugin_detail_enable);
        toggle.setOnClickListener(v -> togglePlugin(record.getId(), record.isEnabled()));

        View update = root.findViewById(R.id.plugin_detail_update);
        update.setOnClickListener(v -> packagePicker.launch(new String[]{"*/*"}));

        View uninstall = root.findViewById(R.id.plugin_detail_uninstall);
        uninstall.setOnClickListener(v -> confirmUninstall(record));
    }

    private void togglePlugin(@NonNull String pluginId, boolean enabled) {
        PluginResult<Void> result = enabled
                ? pluginManager().disable(pluginId)
                : pluginManager().enable(pluginId);
        if (!result.isSuccess()) {
            showActionError(result);
            return;
        }
        render();
    }

    private void confirmUninstall(@NonNull PluginRecord record) {
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle(getString(R.string.plugins_uninstall_title, record.getName()))
                .setMessage(R.string.plugins_uninstall_message)
                .setPositiveButton(R.string.plugins_uninstall_action,
                        (dialog, which) -> uninstall(record))
                .setNegativeButton(R.string.confirm_cancel, null)
                .show();
    }

    private void uninstall(@NonNull PluginRecord record) {
        PluginResult<Void> result = pluginManager().uninstall(record.getId());
        if (!result.isSuccess()) {
            showActionError(result);
            return;
        }
        Toast.makeText(requireContext(),
                getString(R.string.toast_plugin_uninstalled, record.getName()),
                Toast.LENGTH_SHORT).show();
        Navigation.findNavController(requireView()).navigateUp();
    }

    /** Reads the picked update package off the main thread, bounded by the format limit. */
    private void readPackage(@NonNull Uri uri) {
        if (packageReadInProgress) {
            return;
        }
        packageReadInProgress = true;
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
                packageReadInProgress = false;
                if (isAdded()) {
                    handleUpdatePackage(finalResult);
                }
            });
        });
    }

    private void handleUpdatePackage(
            @NonNull PluginResult<PluginPackageReader.PackageData> result) {
        if (!result.isSuccess()) {
            showUpdateError(result);
            return;
        }
        PluginPackageReader.PackageData data = result.getData();
        if (data == null) {
            showUpdateError(PluginResult.error(PluginError.INVALID_PACKAGE, "package is empty"));
            return;
        }
        String currentId = pluginId();
        if (!currentId.equals(data.getManifest().getId())) {
            new MaterialAlertDialogBuilder(requireContext())
                    .setTitle(R.string.plugins_update_error_title)
                    .setMessage(getString(R.string.plugins_update_error_wrong_id,
                            data.getManifest().getId()))
                    .setPositiveButton(R.string.dialog_ok, null)
                    .show();
            return;
        }
        PluginRecord installed = pluginManager().find(currentId);
        if (installed == null) {
            render();
            return;
        }
        PluginResult<PluginManifest> preflight =
                pluginManager().preflightUpdate(data.getManifest());
        if (!preflight.isSuccess()) {
            showUpdateError(preflight);
            return;
        }
        confirmUpdate(data, installed);
    }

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
                        (dialog, which) -> update(data, installed, reinstall))
                .setNegativeButton(R.string.confirm_cancel,
                        (dialog, which) -> showToast(R.string.plugins_install_cancelled))
                .show();
    }

    private void update(@NonNull PluginPackageReader.PackageData data,
                        @NonNull PluginRecord installed, boolean reinstall) {
        PluginResult<String> result = pluginManager().update(data.getJson());
        if (!result.isSuccess()) {
            showUpdateError(result);
            return;
        }
        render();
        Toast.makeText(requireContext(), getString(reinstall
                        ? R.string.plugins_reinstall_success
                        : R.string.plugins_update_success,
                installed.getName(), data.getManifest().getVersion()),
                Toast.LENGTH_SHORT).show();
    }

    private void showPermissionError(@NonNull PluginResult<?> result,
                                     @NonNull PluginPermission permission) {
        PluginError error = result.getError();
        String detail = result.getDetail() == null ? "" : result.getDetail();
        String message;
        if (error == PluginError.BUILT_IN_PROTECTED) {
            message = getString(R.string.plugins_permission_error_builtin);
        } else if (error == PluginError.PERMISSION_DENIED) {
            message = getString(R.string.plugins_permission_error_not_declared,
                    permission.getId());
        } else {
            message = getString(R.string.plugins_permission_error_failed, detail);
        }
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.plugins_permission_error_title)
                .setMessage(message)
                .setPositiveButton(R.string.dialog_ok, null)
                .show();
    }

    private void showActionError(@NonNull PluginResult<?> result) {
        String detail = result.getDetail() == null ? "" : result.getDetail();
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.plugin_detail_action_error_title)
                .setMessage(getString(R.string.plugin_detail_action_error_message, detail))
                .setPositiveButton(R.string.dialog_ok, null)
                .show();
    }

    private void showUpdateError(@NonNull PluginResult<?> result) {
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
            case PROTECTED:
                message = getString(R.string.plugins_update_error_protected);
                break;
            case PACKAGE_STATE:
                message = getString(R.string.plugins_update_error_missing_package, detail);
                break;
            case DOWNGRADE:
                message = getString(R.string.plugins_update_error_downgrade, detail);
                break;
            case PERMISSION:
                message = getString(R.string.plugins_install_error_permission);
                break;
            case STORAGE:
                message = getString(R.string.plugins_install_error_storage, detail);
                break;
            case ALREADY_INSTALLED:
                message = getString(R.string.plugins_install_error_duplicate);
                break;
            case RESERVED_ID:
                message = getString(R.string.plugins_install_error_reserved, detail);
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
                .setTitle(R.string.plugins_update_error_title)
                .setMessage(message)
                .setPositiveButton(R.string.dialog_ok, null)
                .show();
    }
}

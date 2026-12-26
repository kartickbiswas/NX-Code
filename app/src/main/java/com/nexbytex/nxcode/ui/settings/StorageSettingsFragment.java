package com.nexbytex.nxcode.ui.settings;

import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.lifecycle.ViewModelProvider;

import com.google.android.material.checkbox.MaterialCheckBox;
import com.google.android.material.color.MaterialColors;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.nexbytex.nxcode.R;
import com.nexbytex.nxcode.data.AppSettingsBackup;
import com.nexbytex.nxcode.data.backup.BackupManifest;
import com.nexbytex.nxcode.data.backup.BackupPrefs;
import com.nexbytex.nxcode.data.backup.BackupWorkspace;
import com.nexbytex.nxcode.data.backup.BackupWriter;
import com.nexbytex.nxcode.data.backup.RestorePlanner;
import com.nexbytex.nxcode.data.backup.RestoreService;
import com.nexbytex.nxcode.data.model.WorkspaceRecord;
import com.nexbytex.nxcode.data.storage.SafWorkspaceStorage;
import com.nexbytex.nxcode.data.storage.StorageLocationStatus;
import com.nexbytex.nxcode.data.storage.StoragePrefs;
import com.nexbytex.nxcode.ui.common.StorageAccess;

import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Settings → Storage. Manages the workspace storage location and the user-controlled
 * backup/restore workflow. Restore always requires a preview confirmation; the screen never
 * deletes workspaces, folders, or drafts.
 */
public class StorageSettingsFragment extends BaseSettingsFragment {

    private static final int MAX_ISSUE_LINES = 8;

    private StorageBackupViewModel viewModel;
    private boolean pickForBackup;

    private final ActivityResultLauncher<Uri> storageTreeLauncher =
            registerForActivityResult(new ActivityResultContracts.OpenDocumentTree(), uri -> {
                if (uri == null) {
                    return;
                }
                if (StorageAccess.takePersistable(requireContext(), uri)) {
                    StoragePrefs.setStorageTree(requireContext(), uri.toString());
                    viewModel.refreshLocation();
                    viewModel.onStorageTreeChanged();
                } else {
                    showToast(R.string.workspace_error_permission);
                }
            });

    private final ActivityResultLauncher<Uri> backupTreeLauncher =
            registerForActivityResult(new ActivityResultContracts.OpenDocumentTree(), uri -> {
                if (uri == null) {
                    pickForBackup = false;
                    return;
                }
                if (pickForBackup) {
                    pickForBackup = false;
                    viewModel.backup(uri);
                    return;
                }
                if (StorageAccess.takePersistable(requireContext(), uri)) {
                    BackupPrefs.setDestination(requireContext(), uri.toString());
                    refreshOverview();
                    showToast(R.string.storage_backup_folder_updated);
                } else {
                    showToast(R.string.workspace_error_permission);
                }
            });

    private final ActivityResultLauncher<String[]> restoreLauncher =
            registerForActivityResult(new ActivityResultContracts.OpenDocument(), uri -> {
                if (uri != null) {
                    viewModel.previewRestore(uri);
                }
            });

    @Override
    protected int getLayoutId() {
        return R.layout.fragment_settings_storage;
    }

    @Override
    protected int getTitleId() {
        return R.string.screen_storage_settings;
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        viewModel = new ViewModelProvider(this).get(StorageBackupViewModel.class);
        refreshOverview();
        viewModel.refreshLocation();
        viewModel.getLocationState().observe(getViewLifecycleOwner(), this::renderLocation);

        View changeRow = view.findViewById(R.id.storage_change_location);
        if (changeRow != null) {
            changeRow.setOnClickListener(v -> storageTreeLauncher.launch(null));
        }
        View providerRow = view.findViewById(R.id.storage_backup_provider);
        if (providerRow != null) {
            providerRow.setOnClickListener(v -> {
                pickForBackup = false;
                backupTreeLauncher.launch(null);
            });
        }
        View backupButton = view.findViewById(R.id.storage_backup_now);
        if (backupButton != null) {
            backupButton.setOnClickListener(v -> startBackup());
        }
        View restoreButton = view.findViewById(R.id.storage_restore_backup);
        if (restoreButton != null) {
            restoreButton.setOnClickListener(v -> restoreLauncher.launch(new String[]{"*/*"}));
        }
        viewModel.getState().observe(getViewLifecycleOwner(), this::render);
    }

    private void startBackup() {
        String destination = BackupPrefs.getDestination(requireContext());
        if (destination != null) {
            Uri uri = Uri.parse(destination);
            if (new SafWorkspaceStorage(requireContext())
                    .hasPersistablePermission(destination)) {
                viewModel.backup(uri);
                return;
            }
        }
        pickForBackup = true;
        backupTreeLauncher.launch(null);
    }

    private void render(@NonNull StorageBackupUiState state) {
        View view = getView();
        if (view == null) {
            return;
        }
        boolean working = state.isWorking();
        View backupButton = view.findViewById(R.id.storage_backup_now);
        View restoreButton = view.findViewById(R.id.storage_restore_backup);
        View providerRow = view.findViewById(R.id.storage_backup_provider);
        ProgressBar progress = view.findViewById(R.id.storage_backup_progress);
        backupButton.setEnabled(!working);
        restoreButton.setEnabled(!working);
        providerRow.setEnabled(!working);
        providerRow.setAlpha(working ? 0.5f : 1f);
        progress.setVisibility(working ? View.VISIBLE : View.GONE);

        SettingsRowView statusRow = (SettingsRowView) view.findViewById(R.id.storage_backup_status);
        if (working) {
            statusRow.setRowSubtitle(progressLabel(state.getKind()));
        }
        switch (state.getKind()) {
            case BACKUP_DONE:
                showBackupSuccess(state);
                viewModel.dismiss();
                break;
            case PREVIEW:
                showPreview(state);
                break;
            case RESTORE_DONE:
                showRestoreResult(state);
                viewModel.dismiss();
                break;
            case ERROR:
                showError(state);
                viewModel.dismiss();
                break;
            default:
                if (!working) {
                    refreshOverview();
                }
                break;
        }
    }

    @NonNull
    private String progressLabel(@NonNull StorageBackupUiState.Kind kind) {
        switch (kind) {
            case BACKING_UP:
                return getString(R.string.storage_backup_progress_backing_up);
            case READING_BACKUP:
                return getString(R.string.storage_backup_progress_reading);
            case RESTORING:
                return getString(R.string.storage_backup_progress_restoring);
            default:
                return getString(R.string.storage_backup_not_connected);
        }
    }

    private void refreshOverview() {
        View view = getView();
        if (view == null) {
            return;
        }
        SettingsRowView provider = view.findViewById(R.id.storage_backup_provider);
        if (provider != null) {
            String destination = BackupPrefs.getDestination(requireContext());
            provider.setRowSubtitle(destination == null
                    ? getString(R.string.storage_backup_provider_value)
                    : new SafWorkspaceStorage(requireContext()).describeTree(destination));
        }
        SettingsRowView status = view.findViewById(R.id.storage_backup_status);
        if (status != null) {
            String lastFile = BackupPrefs.getLastFile(requireContext());
            if (lastFile == null) {
                status.setRowSubtitle(getString(R.string.storage_backup_not_connected));
            } else {
                status.setRowSubtitle(getString(R.string.storage_backup_last,
                        formatTime(BackupPrefs.getLastTime(requireContext())),
                        BackupPrefs.getLastCount(requireContext())));
            }
        }
    }

    private void renderLocation(@NonNull StorageLocationUiState location) {
        View view = getView();
        if (view == null) {
            return;
        }
        TextView overview = view.findViewById(R.id.storage_overview_value);
        TextView status = view.findViewById(R.id.storage_location_status);
        TextView guidance = view.findViewById(R.id.storage_location_guidance);
        if (overview == null || status == null || guidance == null) {
            return;
        }
        StorageLocationStatus.State state = location.getState();
        if (location.isLoading()) {
            overview.setText(location.hasPath()
                    ? location.getPath() : getString(R.string.storage_info_unavailable));
            status.setText(R.string.storage_location_status_checking);
            guidance.setVisibility(View.GONE);
            return;
        }
        overview.setText(location.hasPath()
                ? location.getPath() : getString(R.string.storage_location_not_set));
        status.setText(statusLabel(state));
        status.setTextColor(statusColor(status, state));
        if (StorageLocationStatus.requiresRecovery(state)) {
            guidance.setText(guidanceLabel(state));
            guidance.setVisibility(View.VISIBLE);
        } else {
            guidance.setVisibility(View.GONE);
        }
    }

    @StringRes
    private static int statusLabel(@NonNull StorageLocationStatus.State state) {
        switch (state) {
            case OK:
                return R.string.storage_location_status_ok;
            case NO_PERMISSION:
                return R.string.storage_location_status_no_permission;
            case MISSING:
                return R.string.storage_location_status_missing;
            case UNAVAILABLE:
                return R.string.storage_location_status_unavailable;
            case NOT_SET:
            default:
                return R.string.storage_location_status_not_set;
        }
    }

    private int statusColor(@NonNull TextView view,
                            @NonNull StorageLocationStatus.State state) {
        if (state == StorageLocationStatus.State.OK) {
            return MaterialColors.getColor(view,
                    androidx.appcompat.R.attr.colorPrimary);
        }
        if (state == StorageLocationStatus.State.NO_PERMISSION
                || state == StorageLocationStatus.State.MISSING) {
            return MaterialColors.getColor(view,
                    androidx.appcompat.R.attr.colorError);
        }
        return MaterialColors.getColor(view,
                com.google.android.material.R.attr.colorOnSurfaceVariant);
    }

    @StringRes
    private static int guidanceLabel(@NonNull StorageLocationStatus.State state) {
        switch (state) {
            case NO_PERMISSION:
                return R.string.storage_location_guidance_no_permission;
            case MISSING:
                return R.string.storage_location_guidance_missing;
            case UNAVAILABLE:
                return R.string.storage_location_guidance_unavailable;
            case NOT_SET:
                return R.string.storage_location_guidance_not_set;
            case OK:
            default:
                return 0;
        }
    }

    private void showBackupSuccess(@NonNull StorageBackupUiState state) {
        BackupWriter.Result result = state.getBackupResult();
        BackupManifest manifest = state.getManifest();
        if (result == null || manifest == null) {
            return;
        }
        StringBuilder message = new StringBuilder(getString(
                R.string.backup_dialog_success_message, result.getFileName(),
                manifest.getWorkspaceCount()));
        Set<Integer> warnings = new LinkedHashSet<>();
        int redactions = 0;
        for (BackupWorkspace workspace : manifest.getWorkspaces()) {
            redactions += workspace.getRedactions();
            for (String warning : workspace.getWarnings()) {
                warnings.add(warningLabel(warning));
            }
        }
        if (redactions > 0) {
            message.append("\n\n")
                    .append(getString(R.string.backup_dialog_success_redacted, redactions));
        }
        if (!warnings.isEmpty()) {
            message.append("\n\n").append(getString(R.string.backup_dialog_success_warnings,
                    bulletList(labels(warnings))));
        }
        AppSettingsBackup settings = manifest.getAppSettings();
        if (settings != null && settings.hasApplicableValues()) {
            message.append("\n\n").append(getString(R.string.backup_dialog_success_settings,
                    settings.getValues().size()));
        }
        if (settings != null && !settings.getRedactedKeys().isEmpty()) {
            message.append("\n\n").append(getString(
                    R.string.backup_dialog_success_settings_redacted,
                    settings.getRedactedKeys().size()));
        }
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.backup_dialog_success_title)
                .setMessage(message.toString())
                .setPositiveButton(R.string.backup_dialog_ok, null)
                .show();
    }

    private void showPreview(@NonNull StorageBackupUiState state) {
        BackupManifest manifest = state.getManifest();
        RestorePlanner plan = state.getPlan();
        if (manifest == null || plan == null) {
            return;
        }
        AppSettingsBackup settings = manifest.getAppSettings();
        boolean offerSettings = settings != null && settings.hasApplicableValues();
        boolean settingsInvalid = settings != null
                && settings.getStatus() == AppSettingsBackup.Status.INVALID;
        boolean hasWorkspaces = plan.getWorkspaceCount() > 0;
        if (!hasWorkspaces && !offerSettings) {
            StringBuilder message = new StringBuilder(getString(R.string.restore_empty));
            if (settingsInvalid) {
                message.append("\n\n")
                        .append(getString(R.string.restore_dialog_settings_invalid));
            }
            new MaterialAlertDialogBuilder(requireContext())
                    .setTitle(R.string.restore_dialog_title)
                    .setMessage(message.toString())
                    .setPositiveButton(R.string.backup_dialog_ok, null)
                    .show();
            viewModel.dismiss();
            return;
        }

        StringBuilder message = new StringBuilder();
        if (hasWorkspaces) {
            message.append(getString(R.string.restore_dialog_message,
                    formatTime(manifest.getCreatedAt()), plan.getWorkspaceCount(),
                    plan.getCleanCount(), plan.getConflictCount()));
            List<String> conflictLines = new ArrayList<>();
            for (RestorePlanner.Item item : plan.getItems()) {
                if (!item.hasConflict()) {
                    continue;
                }
                WorkspaceRecord record = item.getWorkspace().getRecord();
                List<String> reasons = new ArrayList<>();
                if (item.hasIdConflict()) {
                    reasons.add(getString(R.string.restore_conflict_id));
                }
                if (item.hasNumberConflict()) {
                    reasons.add(getString(R.string.restore_conflict_number));
                }
                if (item.hasRootConflict()) {
                    reasons.add(getString(R.string.restore_conflict_folder));
                }
                conflictLines.add(getString(R.string.restore_conflict_line,
                        record.getNumberLabel() + " " + record.getName(),
                        join(reasons)));
            }
            if (!conflictLines.isEmpty()) {
                message.append("\n\n").append(getString(R.string.restore_dialog_conflicts,
                        bulletList(conflictLines)));
            }
        } else {
            message.append(getString(R.string.restore_settings_only_message));
        }
        if (offerSettings) {
            message.append("\n\n").append(getString(R.string.restore_dialog_settings_scope,
                    settings.getValues().size()));
            if (settings.getStatus() == AppSettingsBackup.Status.PARTIAL) {
                message.append("\n").append(getString(R.string.restore_dialog_settings_partial,
                        settings.getInvalidKeys().size()));
            }
        } else if (settingsInvalid) {
            message.append("\n\n")
                    .append(getString(R.string.restore_dialog_settings_invalid));
        }

        final MaterialCheckBox settingsOption;
        if (offerSettings && hasWorkspaces) {
            settingsOption = new MaterialCheckBox(requireContext());
            settingsOption.setText(R.string.restore_settings_checkbox);
            int padding = getResources().getDimensionPixelSize(R.dimen.nx_spacing_md);
            settingsOption.setPadding(padding, 0, padding, 0);
        } else {
            settingsOption = null;
        }

        MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.restore_dialog_title)
                .setMessage(message.toString())
                .setNegativeButton(R.string.restore_dialog_cancel,
                        (dialog, which) -> viewModel.dismiss());
        if (settingsOption != null) {
            builder.setView(settingsOption);
        }
        if (!hasWorkspaces) {
            builder.setPositiveButton(R.string.restore_settings_only_action,
                    (dialog, which) -> viewModel.restore(
                            RestoreService.Mode.SKIP_CONFLICTS, true));
        } else {
            if (plan.getCleanCount() > 0) {
                builder.setPositiveButton(plan.getConflictCount() == 0
                                ? R.string.restore_action_all
                                : R.string.restore_action_skip,
                        (dialog, which) -> viewModel.restore(
                                RestoreService.Mode.SKIP_CONFLICTS,
                                settingsOption != null && settingsOption.isChecked()));
            }
            if (plan.getConflictCount() > 0) {
                builder.setNeutralButton(R.string.restore_action_copy,
                        (dialog, which) -> viewModel.restore(
                                RestoreService.Mode.RESTORE_AS_COPY,
                                settingsOption != null && settingsOption.isChecked()));
            }
        }
        builder.show();
    }

    private void showRestoreResult(@NonNull StorageBackupUiState state) {
        RestoreService.Result result = state.getRestoreResult();
        if (result == null) {
            return;
        }
        List<String> issues = new ArrayList<>();
        for (RestoreService.RestoredWorkspace restored : result.getRestored()) {
            if (restored.getWarnings().isEmpty()) {
                continue;
            }
            issues.add(restored.getRecord().getNumberLabel() + " "
                    + restored.getRecord().getName() + " — "
                    + join(labels(restored.getWarnings())));
        }
        for (RestoreService.Failure failure : result.getFailures()) {
            issues.add(failure.getWorkspaceName() + " — "
                    + getString(failureReason(failure.getReason())));
        }
        for (String skipped : result.getSkipped()) {
            issues.add(skipped + " — " + getString(R.string.restore_skipped_conflict));
        }

        StringBuilder message = new StringBuilder(getString(
                R.string.restore_dialog_done_summary, result.getRestoredCount(),
                result.getSkipped().size(), result.getFailures().size()));
        if (state.isSettingsRequested()) {
            message.append("\n\n").append(state.getSettingsApplied() > 0
                    ? getString(R.string.restore_settings_done, state.getSettingsApplied())
                    : getString(R.string.restore_settings_none));
        }
        if (!issues.isEmpty()) {
            message.append("\n\n").append(getString(R.string.restore_dialog_issues,
                    bulletList(trimIssues(issues))));
        }
        boolean restoredSomething = result.getRestoredCount() > 0
                || state.getSettingsApplied() > 0;
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle(restoredSomething
                        ? R.string.restore_dialog_done_title
                        : R.string.restore_dialog_nothing_title)
                .setMessage(message.toString())
                .setPositiveButton(R.string.backup_dialog_ok, null)
                .show();
    }

    private void showError(@NonNull StorageBackupUiState state) {
        StorageBackupUiState.Error error = state.getError();
        if (error == null) {
            return;
        }
        int message;
        switch (error) {
            case BACKUP:
                message = backupErrorMessage(state.getBackupFailure());
                break;
            case DOCUMENT_UNREADABLE:
                message = R.string.restore_error_unreadable;
                break;
            case DOCUMENT_TOO_LARGE:
                message = R.string.restore_error_too_large;
                break;
            case UNSUPPORTED_VERSION:
                message = R.string.restore_error_version;
                break;
            case RESTORE:
                message = R.string.restore_error_failed;
                break;
            case INVALID_BACKUP:
            default:
                message = R.string.restore_error_invalid;
                break;
        }
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle(error == StorageBackupUiState.Error.BACKUP
                        ? R.string.backup_dialog_error_title
                        : R.string.restore_dialog_title)
                .setMessage(message)
                .setPositiveButton(R.string.backup_dialog_ok, null)
                .show();
    }

    @StringRes
    private static int backupErrorMessage(@Nullable BackupWriter.Status failure) {
        if (failure == null) {
            return R.string.backup_error_unavailable;
        }
        switch (failure) {
            case NO_PERMISSION:
                return R.string.backup_error_permission;
            case MISSING:
                return R.string.backup_error_missing;
            case WRITE_FAILED:
                return R.string.backup_error_write;
            case UNAVAILABLE:
            default:
                return R.string.backup_error_unavailable;
        }
    }

    @NonNull
    private static List<String> trimIssues(@NonNull List<String> issues) {
        if (issues.size() <= MAX_ISSUE_LINES) {
            return issues;
        }
        List<String> trimmed = new ArrayList<>(issues.subList(0, MAX_ISSUE_LINES));
        trimmed.add("+" + (issues.size() - MAX_ISSUE_LINES));
        return trimmed;
    }

    @NonNull
    private String bulletList(@NonNull List<String> items) {
        StringBuilder builder = new StringBuilder();
        for (int i = 0; i < items.size(); i++) {
            if (i > 0) {
                builder.append('\n');
            }
            builder.append("• ").append(items.get(i));
        }
        return builder.toString();
    }

    @NonNull
    private List<String> labels(@NonNull Set<Integer> stringIds) {
        List<String> labels = new ArrayList<>();
        for (Integer stringId : stringIds) {
            labels.add(getString(stringId));
        }
        return labels;
    }

    @NonNull
    private List<String> labels(@NonNull List<String> warnings) {
        List<String> labels = new ArrayList<>();
        for (String warning : warnings) {
            labels.add(getString(warningLabel(warning)));
        }
        return labels;
    }

    @StringRes
    private static int failureReason(@NonNull String reason) {
        return RestoreService.Failure.REASON_REGISTER_FAILED.equals(reason)
                ? R.string.restore_failure_register : R.string.backup_warn_unknown;
    }

    @StringRes
    private static int warningLabel(@NonNull String warning) {
        switch (warning) {
            case BackupWorkspace.WARN_ROOT_MISSING:
                return R.string.backup_warn_root_missing;
            case BackupWorkspace.WARN_ROOT_NO_PERMISSION:
                return R.string.backup_warn_root_no_permission;
            case BackupWorkspace.WARN_ROOT_UNREADABLE:
                return R.string.backup_warn_root_unreadable;
            case BackupWorkspace.WARN_ROOT_NOT_SET:
                return R.string.backup_warn_root_not_set;
            case BackupWorkspace.WARN_MANIFEST_MISSING:
                return R.string.backup_warn_manifest_missing;
            case BackupWorkspace.WARN_MANIFEST_UNREADABLE:
                return R.string.backup_warn_manifest_unreadable;
            case BackupWorkspace.WARN_MANIFEST_SECRET_SKIPPED:
                return R.string.backup_warn_manifest_secret;
            case BackupWorkspace.WARN_SESSION_CORRUPTED:
                return R.string.backup_warn_session_corrupted;
            case BackupWorkspace.WARN_SESSION_UNREADABLE:
                return R.string.backup_warn_session_unreadable;
            case BackupWorkspace.WARN_DRAFTS_PARTIAL:
                return R.string.backup_warn_drafts_partial;
            case BackupWorkspace.WARN_DRAFTS_UNREADABLE:
                return R.string.backup_warn_drafts_unreadable;
            case BackupWorkspace.WARN_SECRETS_REDACTED:
                return R.string.backup_warn_secrets;
            case BackupWorkspace.WARN_RESTORED_AS_COPY:
                return R.string.backup_warn_restored_copy;
            case BackupWorkspace.WARN_RESTORE_ROOT_DROPPED:
                return R.string.backup_warn_root_dropped;
            case BackupWorkspace.WARN_RESTORE_EDITOR_EXISTS:
                return R.string.backup_warn_editor_exists;
            case BackupWorkspace.WARN_RESTORE_EDITOR_WRITE_FAILED:
                return R.string.backup_warn_editor_write_failed;
            default:
                return R.string.backup_warn_unknown;
        }
    }

    @NonNull
    private String join(@NonNull List<String> values) {
        StringBuilder builder = new StringBuilder();
        for (int i = 0; i < values.size(); i++) {
            if (i > 0) {
                builder.append(", ");
            }
            builder.append(values.get(i));
        }
        return builder.toString();
    }

    @NonNull
    private static String formatTime(long millis) {
        return DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
                .format(new Date(millis));
    }
}

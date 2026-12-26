package com.nexbytex.nxcode.ui.common;

import android.content.Context;
import android.content.res.Resources;
import android.net.Uri;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.MenuItem;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.PopupMenu;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.Fragment;
import androidx.navigation.fragment.NavHostFragment;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.nexbytex.nxcode.NavArgs;
import com.nexbytex.nxcode.NxCodeApplication;
import com.nexbytex.nxcode.R;
import com.nexbytex.nxcode.data.LaunchPrefs;
import com.nexbytex.nxcode.data.model.WorkspaceRecord;
import com.nexbytex.nxcode.data.model.WorkspaceStatus;
import com.nexbytex.nxcode.data.plugin.ExtensionRegistry;
import com.nexbytex.nxcode.data.storage.SafWorkspaceStorage;
import com.nexbytex.nxcode.data.workspace.WorkspaceError;
import com.nexbytex.nxcode.data.workspace.WorkspaceManager;
import com.nexbytex.nxcode.ui.home.HomeViewModel;

/**
 * Shared project context-menu actions used by Home, the Projects list and the IDE shell:
 * open, rename, project settings, project details, refresh and delete. Every destructive
 * step is confirmed first and names the exact workspace it applies to.
 */
public final class WorkspaceActions {

    /**
     * Implemented by fragments hosting the context menu so "Locate Folder" can open the
     * system folder picker (launchers must live in a Fragment, not in this helper).
     */
    public interface LocateFolderHost {
        void onLocateFolderRequested(@NonNull WorkspaceRecord record);
    }

    private WorkspaceActions() {
    }

    public static void show(@NonNull Fragment host, @NonNull HomeViewModel viewModel,
                            @NonNull WorkspaceRecord record, @NonNull View anchor) {
        PopupMenu popup = new PopupMenu(host.requireContext(), anchor);
        boolean ready = record.getStatus() == WorkspaceStatus.READY;
        popup.getMenuInflater().inflate(
                ready ? R.menu.workspace_actions : R.menu.workspace_actions_missing,
                popup.getMenu());
        MenuItem repair = popup.getMenu().findItem(R.id.menu_repair_metadata);
        if (repair != null) {
            repair.setVisible(record.getStatus() == WorkspaceStatus.INVALID);
        }
        // Deleting files is only offered for a reachable folder. Registry-only records
        // and inaccessible workspaces get the non-destructive remove action instead.
        MenuItem delete = popup.getMenu().findItem(R.id.menu_delete);
        if (delete != null) {
            delete.setVisible(WorkspaceStatusInfo.canDeleteFiles(record));
        }
        popup.setOnMenuItemClickListener(item -> onActionSelected(host, viewModel,
                item.getItemId(), record));
        popup.show();
    }

    /**
     * Opens a READY workspace. Any other status shows the recovery dialog instead of
     * navigating into the IDE with inaccessible storage.
     */
    public static void openWorkspace(@NonNull Fragment host, @NonNull WorkspaceRecord record) {
        if (record.getStatus() != WorkspaceStatus.READY) {
            showRecoveryDialog(host, record);
            return;
        }
        ((NxCodeApplication) host.requireActivity().getApplication())
                .getWorkspaceManager().markOpened(record.getId());
        openDestination(host, R.id.ideWorkspaceFragment, record.getId());
    }

    /** Explains why a workspace cannot open and offers the actions that can fix it. */
    public static void showRecoveryDialog(@NonNull Fragment host,
                                          @NonNull WorkspaceRecord record) {
        WorkspaceStatus status = record.getStatus();
        if (status == WorkspaceStatus.READY) {
            return;
        }
        WorkspaceStatusInfo.Action primary = WorkspaceStatusInfo.primaryAction(status);
        WorkspaceStatusInfo.Action secondary = WorkspaceStatusInfo.secondaryAction(status);
        MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(host.requireContext())
                .setTitle(host.getString(R.string.recovery_dialog_title,
                        RowText.statusLabel(status, host.getResources()), record.getName()))
                .setMessage(WorkspaceStatusInfo.messageRes(status))
                .setNegativeButton(R.string.confirm_cancel, null);
        if (primary != WorkspaceStatusInfo.Action.NONE) {
            builder.setPositiveButton(WorkspaceStatusInfo.actionLabelRes(primary),
                    (d, w) -> performRecoveryAction(host, record, primary));
        }
        if (secondary != WorkspaceStatusInfo.Action.NONE) {
            builder.setNeutralButton(WorkspaceStatusInfo.actionLabelRes(secondary),
                    (d, w) -> performRecoveryAction(host, record, secondary));
        }
        builder.show();
    }

    /**
     * Removes only the registry entry. The workspace folder and every file inside it stay
     * untouched, so an inaccessible or damaged workspace is never lost by cleanup.
     */
    public static void showRemoveRecordDialog(@NonNull Fragment host,
                                              @NonNull HomeViewModel viewModel,
                                              @NonNull WorkspaceRecord record) {
        AlertDialog dialog = new MaterialAlertDialogBuilder(host.requireContext())
                .setTitle(host.getString(R.string.confirm_remove_title, record.getName()))
                .setMessage(R.string.confirm_remove_message)
                .setPositiveButton(R.string.confirm_remove_action, (d, w) -> {
                    LaunchPrefs.clearLastWorkspaceIdIf(host.requireContext(), record.getId());
                    viewModel.removeWorkspaceRecord(record.getId());
                })
                .setNegativeButton(R.string.confirm_cancel, null)
                .create();
        dialog.show();
    }

    /**
     * Permanently deletes the folder and its files, then removes the record. Offered only
     * when the folder is currently reachable; otherwise the safe registry-only removal is
     * shown instead of letting a destructive action silently degrade into unregistration.
     */
    public static void showDeleteFilesDialog(@NonNull Fragment host,
                                             @NonNull HomeViewModel viewModel,
                                             @NonNull WorkspaceRecord record) {
        if (!WorkspaceStatusInfo.canDeleteFiles(record)) {
            showRemoveRecordDialog(host, viewModel, record);
            return;
        }
        String location = describeRoot(host, record.getRootUri());
        String message = location.isEmpty()
                ? host.getString(R.string.confirm_delete_message)
                : host.getString(R.string.confirm_delete_message) + "\n\n"
                        + host.getString(R.string.confirm_delete_location, location);
        AlertDialog dialog = new MaterialAlertDialogBuilder(host.requireContext())
                .setTitle(host.getString(R.string.confirm_delete_title, record.getName()))
                .setMessage(message)
                .setPositiveButton(R.string.confirm_delete_action, (d, w) -> {
                    LaunchPrefs.clearLastWorkspaceIdIf(host.requireContext(), record.getId());
                    viewModel.deleteWorkspace(record.getId());
                })
                .setNegativeButton(R.string.confirm_cancel, null)
                .create();
        dialog.show();
    }

    /**
     * Renames a workspace through WorkspaceManager.updateWorkspace: identity, root URI and
     * configuration are untouched, the registry record and the .nxworkspace manifest are
     * both updated.
     */
    public static void showRenameDialog(@NonNull Fragment host, @NonNull WorkspaceRecord record) {
        EditText input = new EditText(host.requireContext());
        input.setText(record.getName());
        input.setSelection(record.getName().length());
        input.setSingleLine(true);
        input.setHint(R.string.create_hint_name);
        AlertDialog dialog = new MaterialAlertDialogBuilder(host.requireContext())
                .setTitle(R.string.menu_rename)
                .setView(wrapInput(host, input))
                .setPositiveButton(R.string.project_settings_save, (d, w) ->
                        applyRename(host, record, textOf(input)))
                .setNegativeButton(R.string.confirm_cancel, null)
                .create();
        dialog.setOnShowListener(d -> {
            Button positive = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
            positive.setEnabled(!textOf(input).trim().isEmpty());
            input.addTextChangedListener(new EmptyGuard(positive, input));
        });
        dialog.show();
    }

    /** Read-only project details: identity, type, status, timestamps and folder location. */
    public static void showDetailsDialog(@NonNull Fragment host, @NonNull WorkspaceRecord record) {
        Resources res = host.getResources();
        long now = System.currentTimeMillis();
        String location = describeRoot(host, record.getRootUri());
        String message = host.getString(R.string.project_details_format,
                record.getNumberLabel(),
                record.getId(),
                ProjectTypes.labelForType(res, extensionsOf(host), record.getType()),
                RowText.statusLabel(record.getStatus(), res),
                timeLabel(host, record.getCreatedAt(), now, res),
                timeLabel(host, record.getModifiedAt(), now, res),
                timeLabel(host, record.getLastOpenedAt(), now, res));
        if (!location.isEmpty()) {
            message = message + "\n" + host.getString(R.string.project_details_location, location);
        }
        int hintRes = WorkspaceStatusInfo.hintRes(record.getStatus());
        if (hintRes != 0) {
            message = message + "\n\n" + host.getString(hintRes);
        }
        new MaterialAlertDialogBuilder(host.requireContext())
                .setTitle(R.string.project_details_title)
                .setMessage(message)
                .setPositiveButton(R.string.dialog_ok, null)
                .show();
    }

    @Nullable
    private static ExtensionRegistry extensionsOf(@NonNull Fragment host) {
        Context app = host.requireContext().getApplicationContext();
        return app instanceof NxCodeApplication
                ? ((NxCodeApplication) app).getPluginManager().getExtensionRegistry()
                : null;
    }

    /**
     * Handles a folder-picker result. Cancelling (a null URI) reports that the workspace was
     * not changed instead of leaving the recovery flow looking unresponsive.
     */
    public static void onFolderPicked(@NonNull Fragment host,
                                      @Nullable WorkspaceRecord record,
                                      @Nullable Uri treeUri) {
        if (record == null) {
            return;
        }
        if (treeUri == null) {
            Toast.makeText(host.requireContext(), R.string.toast_folder_selection_cancelled,
                    Toast.LENGTH_SHORT).show();
            return;
        }
        reconnectToFolder(host, record, treeUri);
    }

    /**
     * Reconnects a non-READY workspace record to a freshly picked folder: persists the SAF
     * permission, validates the manifest through the manager and reports the outcome as an
     * approved toast. A folder without metadata requires a second, explicit confirmation.
     */
    public static void reconnectToFolder(@NonNull Fragment host, @NonNull WorkspaceRecord record,
                                         @NonNull android.net.Uri treeUri) {
        if (!StorageAccess.takePersistable(host.requireContext(), treeUri)) {
            Toast.makeText(host.requireContext(), R.string.workspace_error_permission,
                    Toast.LENGTH_SHORT).show();
            return;
        }
        reconnect(host, record, treeUri, false);
    }

    private static void reconnect(@NonNull Fragment host, @NonNull WorkspaceRecord record,
                                  @NonNull android.net.Uri treeUri, boolean allowUnmarkedFolder) {
        NxCodeApplication app = (NxCodeApplication) host.requireActivity().getApplication();
        app.getWorkspaceManager().reconnectWorkspace(record.getId(), treeUri.toString(),
                allowUnmarkedFolder, new WorkspaceManager.Listener<WorkspaceRecord>() {
                    @Override
                    public void onSuccess(@NonNull WorkspaceRecord result) {
                        Toast.makeText(host.requireContext(),
                                R.string.toast_workspace_reconnected,
                                Toast.LENGTH_SHORT).show();
                    }

                    @Override
                    public void onError(@NonNull WorkspaceError error) {
                        if (error == WorkspaceError.UNMARKED_FOLDER && !allowUnmarkedFolder) {
                            confirmUnmarkedFolder(host, record, treeUri);
                            return;
                        }
                        Toast.makeText(host.requireContext(),
                                WorkspaceErrorText.messageOf(error),
                                Toast.LENGTH_SHORT).show();
                    }
                });
    }

    private static void confirmUnmarkedFolder(@NonNull Fragment host,
                                              @NonNull WorkspaceRecord record,
                                              @NonNull android.net.Uri treeUri) {
        String folder = new SafWorkspaceStorage(host.requireContext())
                .describeTree(treeUri.toString());
        new MaterialAlertDialogBuilder(host.requireContext())
                .setTitle(R.string.unmarked_folder_title)
                .setMessage(host.getString(R.string.unmarked_folder_message, folder,
                        record.getName()))
                .setPositiveButton(R.string.unmarked_folder_action,
                        (d, w) -> reconnect(host, record, treeUri, true))
                .setNegativeButton(R.string.confirm_cancel, null)
                .show();
    }

    private static void requestLocate(@NonNull Fragment host, @NonNull WorkspaceRecord record) {
        if (host instanceof LocateFolderHost) {
            ((LocateFolderHost) host).onLocateFolderRequested(record);
        } else {
            Toast.makeText(host.requireContext(), R.string.workspace_error_storage,
                    Toast.LENGTH_SHORT).show();
        }
    }

    private static void confirmRepair(@NonNull Fragment host, @NonNull WorkspaceRecord record) {
        new MaterialAlertDialogBuilder(host.requireContext())
                .setTitle(R.string.recovery_repair_title)
                .setMessage(host.getString(R.string.recovery_repair_message, record.getName()))
                .setPositiveButton(R.string.recovery_repair_action,
                        (d, w) -> repair(host, record))
                .setNegativeButton(R.string.confirm_cancel, null)
                .show();
    }

    private static void repair(@NonNull Fragment host, @NonNull WorkspaceRecord record) {
        NxCodeApplication app = (NxCodeApplication) host.requireActivity().getApplication();
        app.getWorkspaceManager().repairMetadata(record.getId(),
                new WorkspaceManager.Listener<WorkspaceRecord>() {
                    @Override
                    public void onSuccess(@NonNull WorkspaceRecord result) {
                        Toast.makeText(host.requireContext(),
                                R.string.toast_workspace_repaired,
                                Toast.LENGTH_SHORT).show();
                    }

                    @Override
                    public void onError(@NonNull WorkspaceError error) {
                        Toast.makeText(host.requireContext(),
                                WorkspaceErrorText.messageOf(error),
                                Toast.LENGTH_SHORT).show();
                    }
                });
    }

    private static void revalidate(@NonNull Fragment host, @NonNull WorkspaceRecord record) {
        NxCodeApplication app = (NxCodeApplication) host.requireActivity().getApplication();
        app.getWorkspaceManager().revalidateWorkspace(record.getId(),
                new WorkspaceManager.Listener<WorkspaceRecord>() {
                    @Override
                    public void onSuccess(@NonNull WorkspaceRecord result) {
                        Toast.makeText(host.requireContext(),
                                revalidationToast(result.getStatus()),
                                Toast.LENGTH_SHORT).show();
                    }

                    @Override
                    public void onError(@NonNull WorkspaceError error) {
                        Toast.makeText(host.requireContext(),
                                WorkspaceErrorText.messageOf(error),
                                Toast.LENGTH_SHORT).show();
                    }
                });
    }

    private static int revalidationToast(@NonNull WorkspaceStatus status) {
        switch (status) {
            case MISSING:
                return R.string.toast_workspace_still_missing;
            case RECOVERABLE:
            case OFFLINE:
            case STORAGE_UNAVAILABLE:
            case NEEDS_ATTENTION:
                return R.string.toast_workspace_access_needed;
            case INVALID:
                return R.string.toast_workspace_metadata_invalid;
            case UNVERIFIED:
                return R.string.toast_workspace_unverified;
            case READY:
            default:
                return R.string.toast_workspace_verified;
        }
    }

    private static boolean onActionSelected(@NonNull Fragment host,
                                            @NonNull HomeViewModel viewModel, int itemId,
                                            @NonNull WorkspaceRecord record) {
        if (itemId == R.id.menu_open) {
            openWorkspace(host, record);
            return true;
        }
        if (itemId == R.id.menu_rename) {
            showRenameDialog(host, record);
            return true;
        }
        if (itemId == R.id.menu_project_settings) {
            openDestination(host, R.id.projectSettingsFragment, record.getId());
            return true;
        }
        if (itemId == R.id.menu_project_details) {
            showDetailsDialog(host, record);
            return true;
        }
        if (itemId == R.id.menu_refresh) {
            if (record.getStatus() == WorkspaceStatus.READY) {
                viewModel.refresh();
                Toast.makeText(host.requireContext(), R.string.toast_project_refreshing,
                        Toast.LENGTH_SHORT).show();
            } else {
                revalidate(host, record);
            }
            return true;
        }
        if (itemId == R.id.menu_repair_metadata) {
            confirmRepair(host, record);
            return true;
        }
        if (itemId == R.id.menu_remove_record) {
            showRemoveRecordDialog(host, viewModel, record);
            return true;
        }
        if (itemId == R.id.menu_delete) {
            showDeleteFilesDialog(host, viewModel, record);
            return true;
        }
        if (itemId == R.id.menu_locate_folder) {
            requestLocate(host, record);
            return true;
        }
        Toast.makeText(host.requireContext(), R.string.toast_not_ready, Toast.LENGTH_SHORT).show();
        return true;
    }

    private static void performRecoveryAction(@NonNull Fragment host,
                                              @NonNull WorkspaceRecord record,
                                              @NonNull WorkspaceStatusInfo.Action action) {
        switch (action) {
            case REPAIR_METADATA:
                confirmRepair(host, record);
                break;
            case RETRY_VERIFICATION:
                revalidate(host, record);
                break;
            case LOCATE_FOLDER:
                requestLocate(host, record);
                break;
            case NONE:
            default:
                break;
        }
    }

    private static void applyRename(@NonNull Fragment host, @NonNull WorkspaceRecord record,
                                    @NonNull String rawName) {
        String name = rawName.trim();
        if (name.isEmpty() || name.equals(record.getName())) {
            return;
        }
        NxCodeApplication app = (NxCodeApplication) host.requireActivity().getApplication();
        app.getWorkspaceManager().updateWorkspace(record.buildUpon().name(name).build(),
                new WorkspaceManager.Listener<WorkspaceRecord>() {
                    @Override
                    public void onSuccess(@NonNull WorkspaceRecord result) {
                        Toast.makeText(host.requireContext(), R.string.toast_project_renamed,
                                Toast.LENGTH_SHORT).show();
                    }

                    @Override
                    public void onError(@NonNull WorkspaceError error) {
                        Toast.makeText(host.requireContext(),
                                WorkspaceErrorText.messageOf(error),
                                Toast.LENGTH_SHORT).show();
                    }
                });
    }

    @NonNull
    private static String describeRoot(@NonNull Fragment host, @Nullable String rootUri) {
        if (rootUri == null || rootUri.isEmpty()) {
            return "";
        }
        return new SafWorkspaceStorage(host.requireContext()).describeTree(rootUri);
    }

    @NonNull
    private static String timeLabel(@NonNull Fragment host, long timestamp, long now,
                                    @NonNull Resources res) {
        if (timestamp <= 0L) {
            return host.getString(R.string.open_value_empty);
        }
        return RowText.relativeTime(timestamp, now, res);
    }

    @NonNull
    private static FrameLayout wrapInput(@NonNull Fragment host, @NonNull EditText input) {
        int padding = host.getResources().getDimensionPixelSize(R.dimen.nx_spacing_md);
        FrameLayout wrapper = new FrameLayout(host.requireContext());
        wrapper.setPadding(padding, 0, padding, 0);
        wrapper.addView(input, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT));
        return wrapper;
    }

    @NonNull
    private static String textOf(@NonNull EditText input) {
        return input.getText() == null ? "" : input.getText().toString();
    }

    /** Keeps the rename dialog's Save button disabled while the name is blank. */
    private static final class EmptyGuard implements TextWatcher {

        private final Button positive;
        private final EditText input;

        EmptyGuard(@NonNull Button positive, @NonNull EditText input) {
            this.positive = positive;
            this.input = input;
        }

        @Override
        public void beforeTextChanged(CharSequence s, int start, int count, int after) {
        }

        @Override
        public void onTextChanged(CharSequence s, int start, int before, int count) {
        }

        @Override
        public void afterTextChanged(Editable s) {
            positive.setEnabled(!textOf(input).trim().isEmpty());
        }
    }

    private static void openDestination(@NonNull Fragment host, int destination,
                                        @NonNull String workspaceId) {
        Bundle args = new Bundle();
        args.putString(NavArgs.WORKSPACE_ID, workspaceId);
        NavHostFragment.findNavController(host).navigate(destination, args);
    }
}

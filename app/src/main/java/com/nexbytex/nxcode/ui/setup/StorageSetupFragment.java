package com.nexbytex.nxcode.ui.setup;

import android.content.Context;
import android.net.Uri;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.navigation.NavOptions;
import androidx.navigation.fragment.NavHostFragment;

import com.nexbytex.nxcode.NxCodeApplication;
import com.nexbytex.nxcode.R;
import com.nexbytex.nxcode.data.LaunchPrefs;
import com.nexbytex.nxcode.data.storage.SafWorkspaceStorage;
import com.nexbytex.nxcode.data.storage.StoragePrefs;
import com.nexbytex.nxcode.data.storage.TreeState;
import com.nexbytex.nxcode.ui.common.StorageAccess;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class StorageSetupFragment extends Fragment {

    private TextView folderName;
    private TextView folderCaption;
    private View continueButton;
    private final ExecutorService verifyExecutor = Executors.newSingleThreadExecutor();

    private final ActivityResultLauncher<android.net.Uri> storageTreeLauncher =
            registerForActivityResult(new ActivityResultContracts.OpenDocumentTree(), uri -> {
                if (uri == null) {
                    return;
                }
                if (StorageAccess.takePersistable(requireContext(), uri)) {
                    StoragePrefs.setStorageTree(requireContext(), uri.toString());
                    renderStorage();
                } else {
                    Toast.makeText(requireContext(), R.string.workspace_error_permission,
                            Toast.LENGTH_SHORT).show();
                }
            });

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_storage_setup, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        folderName = view.findViewById(R.id.storage_folder_name);
        folderCaption = view.findViewById(R.id.storage_folder_caption);
        continueButton = view.findViewById(R.id.storage_continue);
        renderStorage();

        view.findViewById(R.id.storage_choose_folder).setOnClickListener(v ->
                storageTreeLauncher.launch(null));
        continueButton.setOnClickListener(v -> verifyAndContinue());
    }

    @Override
    public void onDestroy() {
        verifyExecutor.shutdownNow();
        super.onDestroy();
    }

    private void renderStorage() {
        String tree = StoragePrefs.getStorageTree(requireContext());
        if (tree != null) {
            folderName.setText(new SafWorkspaceStorage(requireContext()).describeTree(tree));
            folderCaption.setText(R.string.storage_folder_caption);
        } else {
            folderName.setText(R.string.storage_folder_name);
            folderCaption.setText(R.string.storage_folder_steps);
        }
    }

    /**
     * Continue is gated: the Home screen is only reachable once a storage folder is selected
     * and a read/write permission for it is actually held (re-attempted here in case it was
     * revoked). Verification runs off the main thread; failures keep the user on this screen.
     */
    private void verifyAndContinue() {
        String selected = StoragePrefs.getStorageTree(requireContext());
        if (selected == null) {
            Toast.makeText(requireContext(), R.string.workspace_error_no_storage,
                    Toast.LENGTH_SHORT).show();
            return;
        }
        final String tree = selected;
        final Context appContext = requireContext().getApplicationContext();
        continueButton.setEnabled(false);
        verifyExecutor.execute(() -> {
            SafWorkspaceStorage storage = new SafWorkspaceStorage(appContext);
            TreeState state = storage.checkTree(tree);
            if (state == TreeState.NO_PERMISSION
                    && StorageAccess.takePersistable(appContext, Uri.parse(tree))) {
                state = storage.checkTree(tree);
            }
            final TreeState result = state;
            if (!isAdded()) {
                return;
            }
            requireActivity().runOnUiThread(() -> {
                if (!isAdded()) {
                    return;
                }
                if (result == TreeState.NO_PERMISSION) {
                    continueButton.setEnabled(true);
                    Toast.makeText(requireContext(), R.string.workspace_error_permission,
                            Toast.LENGTH_SHORT).show();
                } else if (result != TreeState.OK) {
                    continueButton.setEnabled(true);
                    Toast.makeText(requireContext(), R.string.workspace_error_storage,
                            Toast.LENGTH_SHORT).show();
                } else {
                    completeSetup();
                }
            });
        });
    }

    private void completeSetup() {
        LaunchPrefs.setSetupCompleted(requireContext(), true);
        // The storage folder was just (re-)granted — the typical post-reinstall path where
        // the registry is empty but project folders survive in shared storage. Reconcile now
        // so discovered projects show up in Home without waiting for the next app start.
        ((NxCodeApplication) requireActivity().getApplication())
                .getWorkspaceManager().reconcile();
        NavHostFragment.findNavController(this).navigate(R.id.homeFragment, null,
                new NavOptions.Builder()
                        .setPopUpTo(R.id.storageSetupFragment, true)
                        .build());
    }
}

package com.nexbytex.nxcode.ui.open;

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
import androidx.appcompat.widget.Toolbar;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;
import androidx.navigation.NavOptions;
import androidx.navigation.Navigation;

import com.google.android.material.button.MaterialButton;
import com.nexbytex.nxcode.NavArgs;
import com.nexbytex.nxcode.R;
import com.nexbytex.nxcode.data.workspace.WorkspaceError;
import com.nexbytex.nxcode.ui.common.StorageAccess;
import com.nexbytex.nxcode.ui.common.WorkspaceErrorText;

public class OpenExistingProjectFragment extends Fragment {

    private TextView selectedTitle;
    private TextView selectedHint;
    private TextView infoName;
    private TextView infoType;
    private TextView infoLocation;
    private TextView statusMessage;
    private TextView statusHint;
    private MaterialButton action;
    private OpenExistingProjectViewModel viewModel;

    private final ActivityResultLauncher<android.net.Uri> folderLauncher =
            registerForActivityResult(new ActivityResultContracts.OpenDocumentTree(), uri -> {
                if (uri == null) {
                    return;
                }
                if (StorageAccess.takePersistable(requireContext(), uri)) {
                    viewModel.selectFolder(uri.toString());
                } else {
                    Toast.makeText(requireContext(), R.string.workspace_error_permission,
                            Toast.LENGTH_SHORT).show();
                }
            });

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_open_existing_project, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        viewModel = new ViewModelProvider(this).get(OpenExistingProjectViewModel.class);

        setupToolbar(view);
        bindViews(view);
        setupActions(view);
        setupInsets(view);

        viewModel.getState().observe(getViewLifecycleOwner(), this::render);
        viewModel.getOpenedWorkspaceId().observe(getViewLifecycleOwner(), this::onWorkspaceOpened);
        viewModel.getErrorEvent().observe(getViewLifecycleOwner(), this::onError);
    }

    private void setupToolbar(@NonNull View view) {
        Toolbar toolbar = view.findViewById(R.id.screen_toolbar);
        toolbar.setTitle(R.string.screen_open_existing_project);
        toolbar.setTitleTextAppearance(requireContext(), R.style.TextAppearance_NXCode_Title);
        toolbar.setNavigationIcon(R.drawable.ic_arrow_back);
        toolbar.setNavigationContentDescription(R.string.back_cd);
        toolbar.setNavigationOnClickListener(
                v -> Navigation.findNavController(toolbar).navigateUp());
    }

    private void bindViews(@NonNull View view) {
        selectedTitle = view.findViewById(R.id.open_selected_title);
        selectedHint = view.findViewById(R.id.open_selected_hint);
        infoName = view.findViewById(R.id.open_info_name);
        infoType = view.findViewById(R.id.open_info_type);
        infoLocation = view.findViewById(R.id.open_info_location);
        statusMessage = view.findViewById(R.id.open_status_message);
        statusHint = view.findViewById(R.id.open_status_hint);
        action = view.findViewById(R.id.open_action);
    }

    private void setupActions(@NonNull View view) {
        view.findViewById(R.id.open_select_folder).setOnClickListener(v ->
                folderLauncher.launch(null));
        action.setOnClickListener(v -> viewModel.open());
    }

    private void setupInsets(@NonNull View view) {
        ViewCompat.setOnApplyWindowInsetsListener(view, (v, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(v.getPaddingLeft(), v.getPaddingTop(), v.getPaddingRight(), bars.bottom);
            return insets;
        });
    }

    private void render(@NonNull OpenExistingProjectUiState state) {
        String folderName = state.getFolderName();
        String folderPath = state.getFolderPath();
        String folderType = state.getFolderType();
        String errorMessage = state.getErrorMessage();

        selectedTitle.setText(folderName != null
                ? folderName : getString(R.string.open_no_folder));
        selectedHint.setText(folderPath != null
                ? folderPath : getString(R.string.open_no_folder_hint));

        infoName.setText(folderName != null
                ? folderName : getString(R.string.open_value_empty));
        infoType.setText(folderType != null
                ? folderType : getString(R.string.open_value_empty));
        infoLocation.setText(folderPath != null
                ? folderPath : getString(R.string.open_value_empty));

        boolean ready = folderName != null && errorMessage == null;
        statusMessage.setText(errorMessage != null
                ? errorMessage
                : getString(ready ? R.string.open_status_ready : R.string.open_status_empty));
        statusHint.setText(getString(ready
                ? R.string.open_status_ready_hint : R.string.open_status_hint));

        action.setEnabled(state.isCanOpen());
    }

    private void onWorkspaceOpened(@Nullable String workspaceId) {
        if (workspaceId == null || workspaceId.isEmpty()) {
            return;
        }
        viewModel.clearOpenedEvent();
        Toast.makeText(requireContext(), R.string.toast_workspace_imported,
                Toast.LENGTH_SHORT).show();
        Bundle args = new Bundle();
        args.putString(NavArgs.WORKSPACE_ID, workspaceId);
        Navigation.findNavController(requireView()).navigate(R.id.ideWorkspaceFragment, args,
                new NavOptions.Builder()
                        .setPopUpTo(R.id.openExistingProjectFragment, true)
                        .build());
    }

    private void onError(@Nullable WorkspaceError error) {
        if (error == null) {
            return;
        }
        viewModel.clearErrorEvent();
        Toast.makeText(requireContext(), WorkspaceErrorText.messageOf(error),
                Toast.LENGTH_SHORT).show();
    }
}

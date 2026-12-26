package com.nexbytex.nxcode.ui.projects;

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
import androidx.lifecycle.ViewModelProvider;
import androidx.navigation.fragment.NavHostFragment;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.nexbytex.nxcode.R;
import com.nexbytex.nxcode.data.model.WorkspaceRecord;
import com.nexbytex.nxcode.ui.common.WorkspaceActions;
import com.nexbytex.nxcode.ui.common.WorkspaceErrorText;
import com.nexbytex.nxcode.ui.home.HomeViewModel;
import com.nexbytex.nxcode.ui.home.WorkspaceAdapter;

public class ProjectsFragment extends Fragment implements WorkspaceActions.LocateFolderHost {

    private HomeViewModel viewModel;
    private WorkspaceRecord locateTarget;
    private final ActivityResultLauncher<android.net.Uri> locateFolderLauncher =
            registerForActivityResult(new ActivityResultContracts.OpenDocumentTree(), uri -> {
                WorkspaceActions.onFolderPicked(this, locateTarget, uri);
                locateTarget = null;
            });

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_projects, container, false);
    }

    @Override
    public void onLocateFolderRequested(@NonNull WorkspaceRecord record) {
        locateTarget = record;
        locateFolderLauncher.launch(null);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        viewModel = new ViewModelProvider(this).get(HomeViewModel.class);

        WorkspaceAdapter adapter = new WorkspaceAdapter(new WorkspaceAdapter.Listener() {
            @Override
            public void onRowClicked(@NonNull WorkspaceRecord record) {
                WorkspaceActions.openWorkspace(ProjectsFragment.this, record);
            }

            @Override
            public void onRowLongClicked(@NonNull WorkspaceRecord record, @NonNull View anchor) {
                WorkspaceActions.show(ProjectsFragment.this, viewModel, record, anchor);
            }

            @Override
            public void onOverflowClicked(@NonNull WorkspaceRecord record, @NonNull View anchor) {
                WorkspaceActions.show(ProjectsFragment.this, viewModel, record, anchor);
            }
        });

        RecyclerView list = view.findViewById(R.id.projects_list);
        list.setLayoutManager(new LinearLayoutManager(requireContext()));
        list.setAdapter(adapter);

        view.findViewById(R.id.projects_new_project).setOnClickListener(v ->
                NavHostFragment.findNavController(this).navigate(R.id.createProjectFragment));
        view.findViewById(R.id.projects_open_existing).setOnClickListener(v ->
                NavHostFragment.findNavController(this).navigate(R.id.openExistingProjectFragment));

        TextView count = view.findViewById(R.id.projects_section_title);
        viewModel.getState().observe(getViewLifecycleOwner(), state -> {
            adapter.submitList(state.getItems());
            count.setText(getString(R.string.home_showing_count,
                    state.getItems().size(), state.getTotalProjects()));
            view.findViewById(R.id.projects_empty_state)
                    .setVisibility(state.isRepositoryEmpty() ? View.VISIBLE : View.GONE);
            view.findViewById(R.id.projects_no_visible)
                    .setVisibility(state.isNoMatches() ? View.VISIBLE : View.GONE);
        });
        viewModel.getDeleteError().observe(getViewLifecycleOwner(), error -> {
            if (error == null) {
                return;
            }
            viewModel.clearDeleteError();
            Toast.makeText(requireContext(), WorkspaceErrorText.messageOf(error),
                    Toast.LENGTH_SHORT).show();
        });
    }

    @Override
    public void onResume() {
        super.onResume();
        if (viewModel != null) {
            viewModel.syncFromPreferences();
        }
    }
}

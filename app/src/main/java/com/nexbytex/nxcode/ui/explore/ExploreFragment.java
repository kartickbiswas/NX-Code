package com.nexbytex.nxcode.ui.explore;

import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.widget.Toolbar;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;
import androidx.navigation.Navigation;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.textfield.TextInputEditText;
import com.nexbytex.nxcode.NavArgs;
import com.nexbytex.nxcode.NxCodeApplication;
import com.nexbytex.nxcode.R;
import com.nexbytex.nxcode.data.explore.ExploreCategory;
import com.nexbytex.nxcode.data.explore.ExploreEntry;
import com.nexbytex.nxcode.data.explore.ExploreItem;
import com.nexbytex.nxcode.data.explore.ExploreItemState;
import com.nexbytex.nxcode.data.explore.ExploreRepository;
import com.nexbytex.nxcode.data.explore.ExploreSnapshot;
import com.nexbytex.nxcode.data.explore.PluginManagerExploreSource;
import com.nexbytex.nxcode.data.model.PluginRecord;
import com.nexbytex.nxcode.data.plugin.PluginManager;
import com.nexbytex.nxcode.ui.settings.PluginDetailsFragment;

/**
 * Top-level Project Store. Installed plugins are read from the live registry; catalogue
 * entries are bundled locally and never claim installation. All installs go through the
 * validated local {@code .nxplugin} package flow in plugin settings.
 */
public class ExploreFragment extends Fragment implements ExploreAdapter.Listener {

    private static final int[] CATEGORY_VIEW_IDS = {
            R.id.explore_category_all,
            R.id.explore_category_plugins,
            R.id.explore_category_websites,
            R.id.explore_category_apps,
            R.id.explore_category_resources
    };

    private static final ExploreCategory[] CATEGORIES = {
            ExploreCategory.ALL,
            ExploreCategory.PLUGINS,
            ExploreCategory.WEBSITE_SCRIPTS,
            ExploreCategory.APPS,
            ExploreCategory.RESOURCES
    };

    private ExploreViewModel viewModel;
    private ExploreAdapter adapter;
    private TextInputEditText searchInput;
    private View loadingView;
    private View errorView;
    private View listView;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_explore, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        setupToolbar(view);

        searchInput = view.findViewById(R.id.explore_search_input);
        loadingView = view.findViewById(R.id.explore_loading);
        errorView = view.findViewById(R.id.explore_error);
        listView = view.findViewById(R.id.explore_list);

        RecyclerView list = (RecyclerView) listView;
        adapter = new ExploreAdapter(requireContext(), this);
        list.setLayoutManager(new LinearLayoutManager(requireContext()));
        list.setAdapter(adapter);

        viewModel = new ViewModelProvider(this, new ExploreViewModel.Factory(
                new ExploreRepository(
                        ExploreCatalogSource.load(requireContext().getApplicationContext()),
                        new PluginManagerExploreSource(pluginManager()))))
                .get(ExploreViewModel.class);

        setupSearch();
        setupCategories(view);
        view.findViewById(R.id.explore_retry).setOnClickListener(v -> viewModel.retry());

        viewModel.getState().observe(getViewLifecycleOwner(), this::render);
        renderCategories(viewModel.getCategory());
    }

    @Override
    public void onResume() {
        super.onResume();
        // Installs, enablement and uninstalls happen in plugin settings; re-read them.
        if (viewModel != null) {
            viewModel.refresh();
        }
    }

    private void setupToolbar(@NonNull View view) {
        Toolbar toolbar = view.findViewById(R.id.screen_toolbar);
        toolbar.setTitle(R.string.explore_title);
        toolbar.setTitleTextAppearance(requireContext(), R.style.TextAppearance_NXCode_Title);
        toolbar.setNavigationIcon(null);
    }

    private void setupSearch() {
        searchInput.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                if (viewModel != null) {
                    viewModel.setQuery(s == null ? "" : s.toString());
                }
            }
        });
    }

    private void setupCategories(@NonNull View view) {
        for (int i = 0; i < CATEGORY_VIEW_IDS.length; i++) {
            View chip = view.findViewById(CATEGORY_VIEW_IDS[i]);
            final ExploreCategory category = CATEGORIES[i];
            chip.setOnClickListener(v -> {
                viewModel.setCategory(category);
                renderCategories(category);
            });
        }
    }

    private void renderCategories(@NonNull ExploreCategory selected) {
        View view = getView();
        if (view == null) {
            return;
        }
        for (int i = 0; i < CATEGORY_VIEW_IDS.length; i++) {
            View chip = view.findViewById(CATEGORY_VIEW_IDS[i]);
            chip.setSelected(CATEGORIES[i] == selected);
        }
    }

    private void render(@Nullable ExploreUiState state) {
        if (state == null || getView() == null) {
            return;
        }
        boolean loading = state.isLoading();
        boolean failed = state.hasFailed();
        loadingView.setVisibility(loading ? View.VISIBLE : View.GONE);
        errorView.setVisibility(failed ? View.VISIBLE : View.GONE);
        listView.setVisibility(loading || failed ? View.GONE : View.VISIBLE);
        searchInput.setEnabled(!failed);

        ExploreSnapshot snapshot = state.getSnapshot();
        if (snapshot == null) {
            return;
        }
        adapter.submit(snapshot);
        renderCategories(snapshot.getCategory());
    }

    @NonNull
    private PluginManager pluginManager() {
        return ((NxCodeApplication) requireActivity().getApplication()).getPluginManager();
    }

    @Override
    public void onInstalledPluginSelected(@NonNull PluginRecord record) {
        Bundle args = new Bundle();
        args.putString(PluginDetailsFragment.ARG_PLUGIN_ID, record.getId());
        Navigation.findNavController(requireView())
                .navigate(R.id.pluginDetailsFragment, args);
    }

    @Override
    public void onEntrySelected(@NonNull ExploreEntry entry) {
        showEntryDetails(entry);
    }

    @Override
    public void onEntryAction(@NonNull ExploreEntry entry) {
        ExploreItem item = entry.getItem();
        if (item.isPlugin()) {
            showRemoteUnavailable(item);
        } else if (item.isProjectTemplate() && entry.getState() == ExploreItemState.AVAILABLE) {
            openCreateProject(item.getProjectType());
        } else {
            showEntryDetails(entry);
        }
    }

    @Override
    public void onInstallFromFile() {
        openPluginSettings(true);
    }

    @Override
    public void onManagePlugins() {
        openPluginSettings(false);
    }

    @Override
    public void onClearSearch() {
        if (searchInput != null) {
            searchInput.setText("");
        }
    }

    private void showEntryDetails(@NonNull ExploreEntry entry) {
        ExploreItem item = entry.getItem();
        StringBuilder message = new StringBuilder(item.getDetails());
        message.append("\n\n")
                .append(getString(R.string.explore_details_state, stateLabel(entry.getState())));
        if (entry.getState() == ExploreItemState.UNAVAILABLE) {
            message.append("\n\n").append(getString(R.string.explore_template_unavailable_message));
        }

        MaterialAlertDialogBuilder dialog = new MaterialAlertDialogBuilder(requireContext())
                .setTitle(item.getTitle())
                .setMessage(message.toString())
                .setNegativeButton(R.string.explore_close, null);
        if (item.isPlugin()) {
            dialog.setPositiveButton(R.string.explore_install_action,
                    (d, which) -> showRemoteUnavailable(item));
        } else if (item.isProjectTemplate()
                && entry.getState() == ExploreItemState.AVAILABLE) {
            dialog.setPositiveButton(R.string.explore_card_action_new_project,
                    (d, which) -> openCreateProject(item.getProjectType()));
        } else if (entry.getState() == ExploreItemState.UNAVAILABLE) {
            dialog.setPositiveButton(R.string.explore_open_plugin_settings,
                    (d, which) -> openPluginSettings(false));
        }
        dialog.show();
    }

    private void showRemoteUnavailable(@NonNull ExploreItem item) {
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle(getString(R.string.explore_plugin_remote_title, item.getTitle()))
                .setMessage(R.string.explore_plugin_remote_message)
                .setPositiveButton(R.string.explore_install_action,
                        (d, which) -> openPluginSettings(true))
                .setNegativeButton(R.string.confirm_cancel, null)
                .show();
    }

    private void openPluginSettings(boolean autoInstall) {
        Bundle args = new Bundle();
        args.putBoolean(NavArgs.AUTO_INSTALL_PACKAGE, autoInstall);
        Navigation.findNavController(requireView())
                .navigate(R.id.pluginsSettingsFragment, args);
    }

    private void openCreateProject(@Nullable String projectType) {
        Bundle args = new Bundle();
        if (projectType != null) {
            args.putString(NavArgs.PRESET_PROJECT_TYPE, projectType);
        }
        Navigation.findNavController(requireView())
                .navigate(R.id.createProjectFragment, args);
    }

    @NonNull
    private String stateLabel(@NonNull ExploreItemState state) {
        switch (state) {
            case AVAILABLE:
                return getString(R.string.explore_state_available);
            case UNAVAILABLE:
                return getString(R.string.explore_state_unavailable);
            case INSTALLED:
                return getString(R.string.explore_state_installed);
            case NOT_INSTALLED:
            default:
                return getString(R.string.explore_state_not_installed);
        }
    }
}

package com.nexbytex.nxcode.ui.home;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.PopupMenu;
import android.widget.Toast;

import androidx.activity.OnBackPressedCallback;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;
import androidx.navigation.fragment.NavHostFragment;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.nexbytex.nxcode.R;
import com.nexbytex.nxcode.data.model.SortMode;
import com.nexbytex.nxcode.data.model.WorkspaceRecord;
import com.nexbytex.nxcode.ui.common.WorkspaceActions;
import com.nexbytex.nxcode.ui.common.WorkspaceErrorText;

public class HomeFragment extends Fragment implements WorkspaceActions.LocateFolderHost {

    private WorkspaceRecord locateTarget;
    private final ActivityResultLauncher<android.net.Uri> locateFolderLauncher =
            registerForActivityResult(new ActivityResultContracts.OpenDocumentTree(), uri -> {
                WorkspaceActions.onFolderPicked(this, locateTarget, uri);
                locateTarget = null;
            });

    private HomeViewModel viewModel;
    private HomeUiState state;
    private HomeAdapter adapter;
    private RecyclerView list;
    private BottomSheetBehavior<View> actionsBehavior;
    private View actionsScrim;
    private View actionsFab;

    /** The sheet is modal, so it takes the back gesture before the navigator does. */
    private final OnBackPressedCallback actionsSheetBackCallback =
            new OnBackPressedCallback(false) {
                @Override
                public void handleOnBackPressed() {
                    if (actionsBehavior != null) {
                        actionsBehavior.setState(BottomSheetBehavior.STATE_HIDDEN);
                    }
                    setEnabled(false);
                }
            };

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_home, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        viewModel = new ViewModelProvider(this).get(HomeViewModel.class);

        list = view.findViewById(R.id.home_list);

        adapter = new HomeAdapter(viewModel.getState().getValue(),
                new WorkspaceAdapter.Listener() {
                    @Override
                    public void onRowClicked(@NonNull WorkspaceRecord record) {
                        WorkspaceActions.openWorkspace(HomeFragment.this, record);
                    }

                    @Override
                    public void onRowLongClicked(@NonNull WorkspaceRecord record,
                                                  @NonNull View anchor) {
                        WorkspaceActions.show(HomeFragment.this, viewModel, record, anchor);
                    }

                    @Override
                    public void onOverflowClicked(@NonNull WorkspaceRecord record,
                                                   @NonNull View anchor) {
                        WorkspaceActions.show(HomeFragment.this, viewModel, record, anchor);
                    }
                },
                this::showSortMenu,
                this::onHeaderAction,
                viewModel::setQuery);

        wireProjectActionsSheet(view);
        requireActivity().getOnBackPressedDispatcher()
                .addCallback(getViewLifecycleOwner(), actionsSheetBackCallback);

        list.setLayoutManager(new LinearLayoutManager(requireContext()));
        list.setItemAnimator(null);
        list.setAdapter(adapter);

        viewModel.getState().observe(getViewLifecycleOwner(), this::render);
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

    private void render(@NonNull HomeUiState newState) {
        state = newState;
        adapter.submitState(newState);
    }

    @Override
    public void onLocateFolderRequested(@NonNull WorkspaceRecord record) {
        locateTarget = record;
        locateFolderLauncher.launch(null);
    }

    /**
     * The two project actions live in a sheet raised by the floating button. The sheet is a
     * child of this screen rather than a dialog so that the dim, the button and the back gesture
     * all stay in one view tree: a dialog window would have to be tracked against the navigation
     * stack by hand, and the row ids would stop being reachable from this fragment.
     */
    private void wireProjectActionsSheet(@NonNull View root) {
        View sheet = root.findViewById(R.id.home_project_actions);
        actionsScrim = root.findViewById(R.id.home_actions_scrim);
        actionsFab = root.findViewById(R.id.home_add_action);

        BottomSheetBehavior<View> behavior = BottomSheetBehavior.from(sheet);
        actionsBehavior = behavior;
        // Hideable before hidden: the behaviour rejects the hidden state otherwise.
        behavior.setHideable(true);
        behavior.setSkipCollapsed(true);
        behavior.addBottomSheetCallback(new BottomSheetBehavior.BottomSheetCallback() {
            @Override
            public void onStateChanged(@NonNull View changedSheet, int newState) {
                boolean hidden = newState == BottomSheetBehavior.STATE_HIDDEN;
                actionsScrim.setVisibility(hidden ? View.GONE : View.VISIBLE);
                actionsScrim.setClickable(!hidden);
                actionsSheetBackCallback.setEnabled(!hidden);
            }

            @Override
            public void onSlide(@NonNull View slidingSheet, float slideOffset) {
                float opened = Math.max(0f, slideOffset);
                actionsScrim.setAlpha(opened);
                actionsFab.setAlpha(1f - opened);
            }
        });
        behavior.setState(BottomSheetBehavior.STATE_HIDDEN);

        actionsScrim.setOnClickListener(v ->
                behavior.setState(BottomSheetBehavior.STATE_HIDDEN));
        actionsFab.setOnClickListener(v -> behavior.setState(
                behavior.getState() == BottomSheetBehavior.STATE_HIDDEN
                        ? BottomSheetBehavior.STATE_EXPANDED
                        : BottomSheetBehavior.STATE_HIDDEN));
        root.findViewById(R.id.home_new_project).setOnClickListener(v ->
                openProjectAction(R.id.createProjectFragment));
        root.findViewById(R.id.home_open_existing).setOnClickListener(v ->
                openProjectAction(R.id.openExistingProjectFragment));
    }

    private void openProjectAction(int destinationId) {
        if (actionsBehavior != null) {
            actionsBehavior.setState(BottomSheetBehavior.STATE_HIDDEN);
        }
        NavHostFragment.findNavController(this).navigate(destinationId);
    }

    /**
     * Heading actions. Both destinations are real screens: Notifications reports the actual
     * system/channel/permission state, and About reports this installed build's own metadata.
     * NX Code has no account system and no in-app notification inbox, so neither action
     * pretends to be one.
     */
    private void onHeaderAction(@NonNull View anchor) {
        int id = anchor.getId();
        if (id == R.id.home_notifications_action) {
            NavHostFragment.findNavController(this)
                    .navigate(R.id.notificationsSettingsFragment);
        } else if (id == R.id.home_profile_action) {
            NavHostFragment.findNavController(this)
                    .navigate(R.id.aboutSettingsFragment);
        }
    }

    private void showSortMenu(@NonNull View anchor) {
        PopupMenu popup = new PopupMenu(requireContext(), anchor);
        popup.getMenuInflater().inflate(R.menu.home_sort, popup.getMenu());
        popup.getMenu().setGroupCheckable(R.id.sort_group, true, true);
        SortMode mode = state == null ? SortMode.RECENTLY_OPENED : state.getSortMode();
        MenuItem checked = popup.getMenu().findItem(sortMenuItem(mode));
        if (checked != null) {
            checked.setChecked(true);
        }
        popup.setOnMenuItemClickListener(item -> {
            SortMode selected = sortModeOf(item.getItemId());
            if (selected != null) {
                viewModel.setSortMode(selected);
                return true;
            }
            return false;
        });
        popup.show();
    }

    private int sortMenuItem(@NonNull SortMode mode) {
        switch (mode) {
            case RECENTLY_MODIFIED:
                return R.id.menu_sort_recent_modified;
            case NAME:
                return R.id.menu_sort_name;
            case CREATED:
                return R.id.menu_sort_created;
            case STATUS:
                return R.id.menu_sort_status;
            case RECENTLY_OPENED:
            default:
                return R.id.menu_sort_recent_opened;
        }
    }

    @Nullable
    private SortMode sortModeOf(int itemId) {
        if (itemId == R.id.menu_sort_recent_modified) {
            return SortMode.RECENTLY_MODIFIED;
        }
        if (itemId == R.id.menu_sort_name) {
            return SortMode.NAME;
        }
        if (itemId == R.id.menu_sort_created) {
            return SortMode.CREATED;
        }
        if (itemId == R.id.menu_sort_status) {
            return SortMode.STATUS;
        }
        if (itemId == R.id.menu_sort_recent_opened) {
            return SortMode.RECENTLY_OPENED;
        }
        return null;
    }
}

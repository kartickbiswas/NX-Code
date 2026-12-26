package com.nexbytex.nxcode.ui.ide;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Toast;

import androidx.activity.OnBackPressedCallback;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.widget.Toolbar;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentManager;
import androidx.fragment.app.FragmentTransaction;
import androidx.lifecycle.ViewModelProvider;
import androidx.navigation.Navigation;
import androidx.navigation.fragment.NavHostFragment;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.nexbytex.nxcode.NavArgs;
import com.nexbytex.nxcode.R;
import com.nexbytex.nxcode.data.LaunchPrefs;
import com.nexbytex.nxcode.data.model.WorkspaceRecord;
import com.nexbytex.nxcode.ui.ai.AiAssistantFragment;
import com.nexbytex.nxcode.ui.common.WorkspaceActions;
import com.nexbytex.nxcode.ui.editor.CodeEditorFragment;
import com.nexbytex.nxcode.ui.editor.EditorTabsViewModel;
import com.nexbytex.nxcode.ui.editor.EditorTabsViewModelFactory;
import com.nexbytex.nxcode.ui.explorer.ExplorerFragment;
import com.nexbytex.nxcode.ui.explorer.ExplorerViewModel;
import com.nexbytex.nxcode.ui.home.HomeUiState;
import com.nexbytex.nxcode.ui.home.HomeViewModel;
import com.nexbytex.nxcode.ui.preview.PreviewFragment;
import com.nexbytex.nxcode.ui.terminal.TerminalFragment;

public class IdeWorkspaceFragment extends Fragment {

    private static final String KEY_ACTIVE_TOOL = "activeTool";

    public static final String TAG_FILES = "files";
    public static final String TAG_EDITOR = "editor";
    public static final String TAG_TERMINAL = "terminal";
    public static final String TAG_AI = "ai";
    /** Website preview panel: opened from the editor's Run, never via bottom nav. */
    public static final String TAG_PREVIEW = "preview";

    private String workspaceId = "";
    private String activeTool = TAG_FILES;
    private OnBackPressedCallback backToFiles;
    private IdeSessionViewModel sessionViewModel;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_ide_workspace, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        Bundle args = getArguments();
        String id = args == null ? null : args.getString(NavArgs.WORKSPACE_ID);
        workspaceId = id == null ? "" : id;
        if (!workspaceId.isEmpty()) {
            LaunchPrefs.setLastWorkspaceId(requireContext(), workspaceId);
        }

        sessionViewModel = new ViewModelProvider(this).get(IdeSessionViewModel.class);
        observeEditorWrites();

        setupToolbar(view);
        applyWorkspaceContext(view);
        setupIdeNav(view);
        setupBackHandling();

        FragmentManager childManager = getChildFragmentManager();
        if (savedInstanceState != null) {
            activeTool = savedInstanceState.getString(KEY_ACTIVE_TOOL, TAG_FILES);
        } else if (childManager.getFragments().isEmpty()) {
            // A notification tap asks for the AI panel; a restored session keeps the
            // tool the user was actually on, so the argument is only read once.
            activeTool = sanitizeInitialTool(
                    args == null ? null : args.getString(NavArgs.INITIAL_TOOL));
            childManager
                    .beginTransaction()
                    .setReorderingAllowed(true)
                    .add(R.id.ide_content, createToolFragment(activeTool), activeTool)
                    .commitNow();
        }

        syncNavSelection(view);
        updateBackCallback();
        setupInsets(view);
    }

    @Override
    public void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putString(KEY_ACTIVE_TOOL, activeTool);
    }

    @Override
    public void onPause() {
        if (!workspaceId.isEmpty()) {
            // Backgrounding must leave both the tab structure and dirty buffers durable;
            // drafts are the recovery path for text, the session for which tabs existed.
            EditorTabsViewModel tabs = tabsStore();
            tabs.flushDraftsNow();
            tabs.flushSessionNow();
        }
        super.onPause();
    }

    private void setupToolbar(@NonNull View view) {
        Toolbar toolbar = view.findViewById(R.id.screen_toolbar);
        toolbar.setTitleTextAppearance(requireContext(), R.style.TextAppearance_NXCode_Title);
        toolbar.setNavigationIcon(R.drawable.ic_arrow_back);
        toolbar.setNavigationContentDescription(R.string.back_cd);
        toolbar.setNavigationOnClickListener(v -> handleBack());
        toolbar.inflateMenu(R.menu.ide_workspace_menu);
        toolbar.setOnMenuItemClickListener(this::onMenuItemSelected);
    }

    private void handleBack() {
        if (TAG_PREVIEW.equals(activeTool)) {
            // Back from the preview returns to the editor, keeping tabs and state.
            selectTool(TAG_EDITOR);
        } else if (!TAG_FILES.equals(activeTool)) {
            selectTool(TAG_FILES);
        } else {
            Toolbar toolbar = getView() == null
                    ? null : getView().findViewById(R.id.screen_toolbar);
            if (toolbar != null) {
                Navigation.findNavController(toolbar).navigateUp();
            }
        }
    }

    private void setupBackHandling() {
        backToFiles = new OnBackPressedCallback(false) {
            @Override
            public void handleOnBackPressed() {
                // The preview returns to the editor; every other tool returns to Files.
                selectTool(TAG_PREVIEW.equals(activeTool) ? TAG_EDITOR : TAG_FILES);
            }
        };
        requireActivity().getOnBackPressedDispatcher()
                .addCallback(getViewLifecycleOwner(), backToFiles);
    }

    private boolean onMenuItemSelected(@NonNull MenuItem item) {
        int itemId = item.getItemId();
        if (itemId == R.id.menu_save_all) {
            // Same shell-scoped store the editor panel uses, so Save all reaches the
            // open tabs wherever the user currently is. No dirty tabs → silent no-op.
            tabsStore().saveAll();
            return true;
        }
        if (itemId == R.id.menu_project_settings) {
            Bundle args = new Bundle();
            args.putString(NavArgs.WORKSPACE_ID, workspaceId);
            NavHostFragment.findNavController(this)
                    .navigate(R.id.projectSettingsFragment, args);
            return true;
        }
        if (itemId == R.id.menu_rename) {
            WorkspaceRecord record = findRecord();
            if (record == null) {
                Toast.makeText(requireContext(), R.string.toast_not_ready,
                        Toast.LENGTH_SHORT).show();
            } else {
                WorkspaceActions.showRenameDialog(this, record);
            }
            return true;
        }
        if (itemId == R.id.menu_project_details) {
            WorkspaceRecord record = findRecord();
            if (record == null) {
                Toast.makeText(requireContext(), R.string.toast_not_ready,
                        Toast.LENGTH_SHORT).show();
            } else {
                WorkspaceActions.showDetailsDialog(this, record);
            }
            return true;
        }
        if (itemId == R.id.menu_refresh) {
            homeViewModel().refresh();
            Toast.makeText(requireContext(), R.string.toast_project_refreshing,
                    Toast.LENGTH_SHORT).show();
            return true;
        }
        if (itemId == R.id.menu_close_project) {
            closeProject();
            return true;
        }
        Toast.makeText(requireContext(), R.string.toast_not_ready,
                Toast.LENGTH_SHORT).show();
        return true;
    }

    /**
     * Leaves the project (back to Home). Unsaved editor changes are confirmed first,
     * because the shell-scoped tab store is discarded when this fragment is destroyed.
     */
    private void closeProject() {
        String name = toolbarTitle();
        if (tabsStore().hasAnyUnsavedChanges()) {
            new MaterialAlertDialogBuilder(requireContext())
                    .setTitle(getString(R.string.confirm_close_title, name))
                    .setMessage(R.string.confirm_close_message)
                    .setPositiveButton(R.string.confirm_close_action, (d, w) -> {
                        // Confirmed loss of every unsaved buffer: also delete their
                        // recovery drafts so reopening the project starts clean.
                        tabsStore().discardAllDrafts();
                        leaveProject();
                    })
                    .setNegativeButton(R.string.confirm_cancel, null)
                    .show();
            return;
        }
        // With nothing unsaved, closing is still an explicit end of this tab session;
        // only the tab structure is dropped, no buffer can be lost.
        tabsStore().discardSession();
        leaveProject();
    }

    private void leaveProject() {
        LaunchPrefs.clearLastWorkspaceId(requireContext());
        NavHostFragment.findNavController(this).navigateUp();
    }

    @NonNull
    private EditorTabsViewModel tabsStore() {
        return new ViewModelProvider(this,
                new EditorTabsViewModelFactory(requireContext(), workspaceId))
                .get(EditorTabsViewModel.class);
    }

    /**
     * The shell-scoped editor store. Child tools (the AI assistant) read the
     * open document from here without owning or duplicating editor state.
     */
    @NonNull
    public EditorTabsViewModel getEditorTabs() {
        return tabsStore();
    }

    /**
     * Forwards confirmed editor writes to the shell session. The explorer watches the
     * session and reloads only the folder that actually changed.
     */
    private void observeEditorWrites() {
        tabsStore().getFileChangeEvent().observe(getViewLifecycleOwner(), change -> {
            if (change == null) {
                return;
            }
            tabsStore().clearFileChangeEvent();
            sessionViewModel.notifyFileChanged(change.getWorkspaceId(),
                    change.getParentTreeUri(), change.getFileName());
        });
    }

    @NonNull
    private HomeViewModel homeViewModel() {
        return new ViewModelProvider(this).get(HomeViewModel.class);
    }

    @Nullable
    private WorkspaceRecord findRecord() {
        HomeUiState state = homeViewModel().getState().getValue();
        if (state == null || workspaceId.isEmpty()) {
            return null;
        }
        for (WorkspaceRecord record : state.getItems()) {
            if (record.getId().equals(workspaceId)) {
                return record;
            }
        }
        return null;
    }

    @NonNull
    private String toolbarTitle() {
        Toolbar toolbar = getView() == null ? null : getView().findViewById(R.id.screen_toolbar);
        CharSequence title = toolbar == null ? null : toolbar.getTitle();
        return title == null || title.length() == 0
                ? getString(R.string.screen_ide_workspace) : title.toString();
    }

    private void applyWorkspaceContext(@NonNull View view) {
        String name = workspaceId.isEmpty()
                ? getString(R.string.screen_ide_workspace) : workspaceId;

        Toolbar toolbar = view.findViewById(R.id.screen_toolbar);
        toolbar.setTitle(name);

        // Room delivers the registry asynchronously; update the title once the record arrives.
        HomeViewModel viewModel = new ViewModelProvider(this).get(HomeViewModel.class);
        viewModel.getState().observe(getViewLifecycleOwner(), state -> {
            if (state == null || workspaceId.isEmpty()) {
                return;
            }
            for (WorkspaceRecord record : state.getItems()) {
                if (record.getId().equals(workspaceId)) {
                    Toolbar host = getView() == null
                            ? null : getView().findViewById(R.id.screen_toolbar);
                    if (host != null) {
                        host.setTitle(record.getName());
                    }
                    break;
                }
            }
        });
    }

    private void setupIdeNav(@NonNull View view) {
        view.findViewById(R.id.ide_nav_files).setOnClickListener(v -> selectTool(TAG_FILES));
        view.findViewById(R.id.ide_nav_editor).setOnClickListener(v -> selectTool(TAG_EDITOR));
        view.findViewById(R.id.ide_nav_terminal)
                .setOnClickListener(v -> selectTool(TAG_TERMINAL));
        view.findViewById(R.id.ide_nav_ai).setOnClickListener(v -> selectTool(TAG_AI));
    }

    /** Opens an IDE tool panel. UI boundary for in-panel cross-navigation. */
    public void openTool(@NonNull String tag) {
        selectTool(tag);
    }

    /** Only real panels can be requested as the first tool; anything else means Files. */
    @NonNull
    private static String sanitizeInitialTool(@Nullable String tag) {
        if (TAG_AI.equals(tag) || TAG_EDITOR.equals(tag) || TAG_TERMINAL.equals(tag)) {
            return tag;
        }
        return TAG_FILES;
    }

    /**
     * Switches to the editor panel and opens a workspace file. The editor ViewModel is
     * scoped to this shell, so the open tabs survive switching between tools.
     */
    public void openFileInEditor(@NonNull ExplorerViewModel.OpenedFile file) {
        // Switch panels first, then hand the file to the shell-scoped editor store.
        // The store outlives the editor fragment, so the open request must not be
        // gated on the fragment already existing — on a fresh shell the editor is
        // created by the same transaction, and gating here silently dropped the
        // first open (the file never reached the editor).
        selectTool(TAG_EDITOR);
        EditorTabsViewModel viewModel = new ViewModelProvider(
                this, new EditorTabsViewModelFactory(requireContext(), workspaceId))
                .get(EditorTabsViewModel.class);
        viewModel.openFile(
                file.getWorkspaceId(), file.getParentTreeUri(), file.getFileName());
    }

    private void selectTool(@NonNull String tag) {
        if (tag.equals(activeTool)) {
            return;
        }
        FragmentManager childManager = getChildFragmentManager();
        FragmentTransaction transaction = childManager.beginTransaction()
                .setReorderingAllowed(true);
        Fragment current = childManager.findFragmentByTag(activeTool);
        Fragment next = childManager.findFragmentByTag(tag);
        if (next == null) {
            next = createToolFragment(tag);
            transaction.add(R.id.ide_content, next, tag);
        } else {
            transaction.show(next);
        }
        if (current != null) {
            if (TAG_PREVIEW.equals(activeTool)) {
                // Leaving the preview closes it, so its WebView is destroyed instead of
                // idling hidden in the background.
                transaction.remove(current);
            } else {
                transaction.hide(current);
            }
        }
        transaction.commit();
        activeTool = tag;

        View view = getView();
        if (view != null) {
            syncNavSelection(view);
        }
        updateBackCallback();
    }

    /**
     * Opens the website preview panel for a resolved Run target. The preview is a shell
     * child panel (not a navigation destination), so open tabs and editor state survive
     * returning from it; the preview is always created fresh with its target arguments.
     */
    public void openPreview(@NonNull String baseTreeUri, @NonNull String entryPath) {
        FragmentManager childManager = getChildFragmentManager();
        FragmentTransaction transaction = childManager.beginTransaction()
                .setReorderingAllowed(true);
        Fragment current = childManager.findFragmentByTag(activeTool);
        if (current != null) {
            transaction.hide(current);
        }
        Fragment stale = childManager.findFragmentByTag(TAG_PREVIEW);
        if (stale != null) {
            transaction.remove(stale);
        }
        Fragment preview = new PreviewFragment();
        Bundle args = new Bundle();
        args.putString(NavArgs.WORKSPACE_ID, workspaceId);
        args.putString(PreviewFragment.ARG_BASE_TREE_URI, baseTreeUri);
        args.putString(PreviewFragment.ARG_ENTRY_PATH, entryPath);
        preview.setArguments(args);
        transaction.add(R.id.ide_content, preview, TAG_PREVIEW);
        transaction.commit();
        activeTool = TAG_PREVIEW;

        View view = getView();
        if (view != null) {
            syncNavSelection(view);
        }
        updateBackCallback();
    }

    /** Returns from the preview to the editor; other tools are left untouched. */
    public void closePreview() {
        if (TAG_PREVIEW.equals(activeTool)) {
            selectTool(TAG_EDITOR);
        }
    }

    @NonNull
    private Fragment createToolFragment(@NonNull String tag) {
        Fragment fragment;
        switch (tag) {
            case TAG_EDITOR:
                fragment = new CodeEditorFragment();
                break;
            case TAG_TERMINAL:
                fragment = new TerminalFragment();
                break;
            case TAG_AI:
                fragment = new AiAssistantFragment();
                break;
            case TAG_PREVIEW:
                // Normally built by openPreview() with its target arguments; without
                // them the preview shows its honest load-error state.
                fragment = new PreviewFragment();
                break;
            case TAG_FILES:
            default:
                fragment = new ExplorerFragment();
                break;
        }
        Bundle args = new Bundle();
        args.putString(NavArgs.WORKSPACE_ID, workspaceId);
        fragment.setArguments(args);
        return fragment;
    }

    private void syncNavSelection(@NonNull View view) {
        setSelected(view.findViewById(R.id.ide_nav_files), TAG_FILES.equals(activeTool));
        // The preview belongs to the editor's flow, so the editor tab stays selected.
        setSelected(view.findViewById(R.id.ide_nav_editor),
                TAG_EDITOR.equals(activeTool) || TAG_PREVIEW.equals(activeTool));
        setSelected(view.findViewById(R.id.ide_nav_terminal),
                TAG_TERMINAL.equals(activeTool));
        setSelected(view.findViewById(R.id.ide_nav_ai), TAG_AI.equals(activeTool));
    }

    private void updateBackCallback() {
        if (backToFiles != null) {
            backToFiles.setEnabled(!TAG_FILES.equals(activeTool));
        }
    }

    private static void setSelected(@Nullable View item, boolean selected) {
        if (item == null) {
            return;
        }
        item.setSelected(selected);
        if (item instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) item;
            for (int i = 0; i < group.getChildCount(); i++) {
                setSelected(group.getChildAt(i), selected);
            }
        }
    }

    private void setupInsets(@NonNull View view) {
        ViewCompat.setOnApplyWindowInsetsListener(view, (v, insets) -> {
            Insets bars = insets.getInsets(
                    WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.ime());
            v.setPadding(v.getPaddingLeft(), v.getPaddingTop(), v.getPaddingRight(), bars.bottom);
            return insets;
        });
    }
}

package com.nexbytex.nxcode.ui.explorer;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.PopupMenu;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;
import com.nexbytex.nxcode.NavArgs;
import com.nexbytex.nxcode.R;
import com.nexbytex.nxcode.data.storage.WorkspaceStorage;
import com.nexbytex.nxcode.ui.ide.IdeSessionViewModel;
import com.nexbytex.nxcode.ui.ide.IdeWorkspaceFragment;

/**
 * Workspace file explorer: lists the current folder through the storage abstraction,
 * navigates into sub-folders and back to the parent, and creates, renames, deletes,
 * copies and moves entries via the "+" action and each row's overflow menu. Opening files
 * hands off to the editor once the editor ships; until then a toast explains the state.
 */
public class ExplorerFragment extends Fragment {

    private ExplorerViewModel viewModel;
    @Nullable
    private ExplorerAdapter adapter;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_explorer, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        viewModel = new ViewModelProvider(this).get(ExplorerViewModel.class);

        Bundle args = getArguments();
        String id = args == null ? null : args.getString(NavArgs.WORKSPACE_ID);
        viewModel.init(id == null ? "" : id);

        Fragment parent = getParentFragment();
        if (parent != null) {
            observeSession(new ViewModelProvider(parent).get(IdeSessionViewModel.class));
        }

        RecyclerView list = view.findViewById(R.id.files_list);
        list.setLayoutManager(new LinearLayoutManager(requireContext()));
        adapter = new ExplorerAdapter(new ExplorerAdapter.Listener() {
            @Override
            public void onItemClicked(@NonNull WorkspaceStorage.Child child) {
                viewModel.openChild(child);
            }

            @Override
            public void onItemMenuClicked(@NonNull WorkspaceStorage.Child child,
                                          @NonNull View anchor) {
                showItemMenu(child, anchor);
            }
        });
        list.setAdapter(adapter);

        View emptyBlock = view.findViewById(R.id.files_empty_block);
        View loadingBlock = view.findViewById(R.id.files_loading_block);
        View errorBlock = view.findViewById(R.id.files_error_block);
        TextView errorState = view.findViewById(R.id.files_error_state);
        TextView pathLabel = view.findViewById(R.id.files_path);
        ImageButton up = view.findViewById(R.id.files_up);

        viewModel.getItems().observe(getViewLifecycleOwner(), children -> {
            boolean empty = children == null || children.isEmpty();
            // The empty overlay is drawn on top of the list; show it only for an empty
            // listing so it never covers files that are actually listed.
            emptyBlock.setVisibility(empty ? View.VISIBLE : View.GONE);
            adapter.submitList(children);
        });
        viewModel.getLoading().observe(getViewLifecycleOwner(), isLoading -> {
            boolean loading = Boolean.TRUE.equals(isLoading);
            loadingBlock.setVisibility(loading ? View.VISIBLE : View.GONE);
            if (loading) {
                emptyBlock.setVisibility(View.GONE);
                errorBlock.setVisibility(View.GONE);
            }
        });
        viewModel.getError().observe(getViewLifecycleOwner(), message -> {
            if (message == null) {
                errorBlock.setVisibility(View.GONE);
                return;
            }
            errorState.setText(message);
            errorBlock.setVisibility(View.VISIBLE);
            emptyBlock.setVisibility(View.GONE);
            loadingBlock.setVisibility(View.GONE);
        });
        viewModel.getCurrentPath().observe(getViewLifecycleOwner(), path -> {
            boolean atRoot = path == null || path.isEmpty();
            up.setVisibility(atRoot ? View.GONE : View.VISIBLE);
            pathLabel.setText(atRoot ? "" : path);
            pathLabel.setVisibility(atRoot ? View.GONE : View.VISIBLE);
        });
        viewModel.getOpenFileEvent().observe(getViewLifecycleOwner(), file -> {
            if (file != null) {
                viewModel.clearOpenFileEvent();
                openInEditor(file);
            }
        });
        viewModel.getMessageEvent().observe(getViewLifecycleOwner(), message -> {
            if (message != null) {
                Toast.makeText(requireContext(), message, Toast.LENGTH_SHORT).show();
                viewModel.clearMessageEvent();
            }
        });

        up.setOnClickListener(v -> viewModel.navigateUp());
        View add = view.findViewById(R.id.files_add);
        add.setOnClickListener(this::showCreateMenu);
    }

    /**
     * Shares the current folder with the editor (Save As destination) and refreshes the
     * listing when the editor writes into that folder. Keying the refresh on the provider
     * URI means a write in another folder never reloads the folder being shown.
     */
    private void observeSession(@NonNull IdeSessionViewModel session) {
        viewModel.getCurrentFolder().observe(getViewLifecycleOwner(), folder ->
                session.setFolderContext(folder == null ? null
                        : new IdeSessionViewModel.FolderContext(folder.getWorkspaceId(),
                                folder.getUri(), folder.getPath())));
        session.getFileChangeEvent().observe(getViewLifecycleOwner(), change -> {
            if (change == null) {
                return;
            }
            session.clearFileChangeEvent();
            ExplorerViewModel.CurrentFolder folder = viewModel.getCurrentFolder().getValue();
            if (folder != null && folder.getUri() != null
                    && change.targets(folder.getWorkspaceId(), folder.getUri())) {
                viewModel.refresh();
            }
        });
    }

    /** Hands a file to the editor and switches the IDE to the editor panel. */
    private void openInEditor(@NonNull ExplorerViewModel.OpenedFile file) {
        Fragment parent = getParentFragment();
        if (parent instanceof IdeWorkspaceFragment) {
            ((IdeWorkspaceFragment) parent).openFileInEditor(file);
        } else {
            Toast.makeText(requireContext(), R.string.explorer_editor_pending,
                    Toast.LENGTH_SHORT).show();
        }
    }

    private void showItemMenu(@NonNull WorkspaceStorage.Child child, @NonNull View anchor) {
        PopupMenu menu = new PopupMenu(requireContext(), anchor);
        menu.getMenuInflater().inflate(R.menu.explorer_item_actions, menu.getMenu());
        menu.setOnMenuItemClickListener(item -> {
            int id = item.getItemId();
            if (id == R.id.menu_item_rename) {
                showRenameDialog(child);
                return true;
            }
            if (id == R.id.menu_item_copy) {
                viewModel.copy(child.getName());
                return true;
            }
            if (id == R.id.menu_item_move) {
                viewModel.move(child.getName());
                return true;
            }
            if (id == R.id.menu_item_delete) {
                showDeleteDialog(child);
                return true;
            }
            return false;
        });
        menu.show();
    }

    private void showRenameDialog(@NonNull WorkspaceStorage.Child child) {
        View content = LayoutInflater.from(requireContext())
                .inflate(R.layout.dialog_explorer_create, null);
        TextInputLayout field = content.findViewById(R.id.create_item_field);
        TextInputEditText input = content.findViewById(R.id.create_item_input);
        field.setHint(getString(R.string.explorer_rename_title));
        input.setText(child.getName());

        AlertDialog dialog = new MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.explorer_rename_title)
                .setView(content)
                .setPositiveButton(R.string.explorer_action_rename, null)
                .setNegativeButton(R.string.confirm_cancel, null)
                .create();
        dialog.setOnShowListener(d -> dialog
                .getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(v -> {
                    String name = textOf(input).trim();
                    FileNameValidator.Result result = FileNameValidator.validate(
                            name, viewModel.existingNames(), child.getName());
                    if (result != FileNameValidator.Result.OK) {
                        field.setError(getString(FileNameValidator.messageFor(result)));
                        return;
                    }
                    field.setError(null);
                    dialog.dismiss();
                    viewModel.rename(child.getName(), name);
                }));
        dialog.show();
    }

    private void showDeleteDialog(@NonNull WorkspaceStorage.Child child) {
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle(getString(R.string.explorer_delete_title, child.getName()))
                .setMessage(R.string.explorer_delete_message)
                .setPositiveButton(R.string.explorer_action_delete, (d, w) ->
                        viewModel.delete(child.getName(), child.isDirectory()))
                .setNegativeButton(R.string.confirm_cancel, null)
                .show();
    }

    private void showCreateMenu(@NonNull View anchor) {
        PopupMenu menu = new PopupMenu(requireContext(), anchor);
        menu.getMenuInflater().inflate(R.menu.explorer_actions, menu.getMenu());
        menu.getMenu().findItem(R.id.menu_paste).setVisible(viewModel.hasPendingPaste());
        menu.setOnMenuItemClickListener(item -> {
            int id = item.getItemId();
            if (id == R.id.menu_new_file) {
                showCreateDialog(false);
                return true;
            }
            if (id == R.id.menu_new_folder) {
                showCreateDialog(true);
                return true;
            }
            if (id == R.id.menu_refresh) {
                viewModel.refresh();
                return true;
            }
            if (id == R.id.menu_paste) {
                viewModel.paste();
                return true;
            }
            return false;
        });
        menu.show();
    }

    /** Create dialog: invalid names show an in-dialog error and keep the dialog open. */
    private void showCreateDialog(boolean directory) {
        View content = LayoutInflater.from(requireContext())
                .inflate(R.layout.dialog_explorer_create, null);
        TextInputLayout field = content.findViewById(R.id.create_item_field);
        TextInputEditText input = content.findViewById(R.id.create_item_input);
        field.setHint(getString(directory
                ? R.string.explorer_new_folder_hint : R.string.explorer_new_file_hint));

        AlertDialog dialog = new MaterialAlertDialogBuilder(requireContext())
                .setTitle(directory
                        ? R.string.explorer_new_folder_title : R.string.explorer_new_file_title)
                .setView(content)
                .setPositiveButton(R.string.explorer_action_create, null)
                .setNegativeButton(R.string.confirm_cancel, null)
                .create();
        dialog.setOnShowListener(d -> dialog
                .getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(v -> {
                    String name = textOf(input).trim();
                    FileNameValidator.Result result =
                            FileNameValidator.validate(name, viewModel.existingNames());
                    if (result != FileNameValidator.Result.OK) {
                        field.setError(getString(FileNameValidator.messageFor(result)));
                        return;
                    }
                    field.setError(null);
                    dialog.dismiss();
                    if (directory) {
                        viewModel.createFolder(name);
                    } else {
                        viewModel.createFile(name);
                    }
                }));
        dialog.show();
    }

    @NonNull
    private static String textOf(@NonNull EditText input) {
        return input.getText() == null ? "" : input.getText().toString();
    }
}

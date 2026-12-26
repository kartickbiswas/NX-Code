package com.nexbytex.nxcode.ui.terminal;

import android.content.res.Resources;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageButton;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import androidx.appcompat.widget.PopupMenu;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;
import androidx.navigation.fragment.NavHostFragment;

import com.nexbytex.nxcode.NavArgs;
import com.nexbytex.nxcode.NxCodeApplication;
import com.nexbytex.nxcode.R;
import com.nexbytex.nxcode.data.AppSettings;
import com.nexbytex.nxcode.data.WorkspaceRepository;
import com.nexbytex.nxcode.data.model.WorkspaceRecord;
import com.nexbytex.nxcode.terminal.KeySequences;
import com.nexbytex.nxcode.terminal.PtySession;
import com.nexbytex.nxcode.ui.ide.IdeWorkspaceFragment;

import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * Interactive terminal panel: toolbar (sessions/new/clear/settings), the
 * PTY-backed screen and the extra-key bar above the keyboard. All process and
 * PTY handling lives in {@link com.nexbytex.nxcode.terminal.TerminalService}.
 */
public class TerminalFragment extends Fragment {

    private TerminalViewModel viewModel;
    private AppSettings appSettings;
    private TerminalView terminalView;
    private TextView workspaceName;
    private TextView sessionCount;
    private TextView status;
    private View statusDivider;
    private TextView syncStatusView;
    private View syncStatusDivider;
    private int defaultSyncTextColor;
    @Nullable
    private TerminalSyncStatus lastSyncStatus;
    private View ctrlKey;
    private View altKey;
    private int appliedFontSize = -1;
    @Nullable
    private String displaySessionId;
    private int appliedCursorStyle = -1;
    private boolean appliedCursorBlink;
    /** Latest registry snapshot, used to resolve the workspace label in the header. */
    private List<WorkspaceRecord> workspaceRecords = Collections.emptyList();

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_terminal, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        terminalView = view.findViewById(R.id.terminal_view);
        workspaceName = view.findViewById(R.id.terminal_workspace_name);
        sessionCount = view.findViewById(R.id.terminal_session_count);
        status = view.findViewById(R.id.terminal_status);
        statusDivider = view.findViewById(R.id.terminal_status_divider);
        syncStatusView = view.findViewById(R.id.terminal_sync_status);
        syncStatusDivider = view.findViewById(R.id.terminal_sync_status_divider);
        defaultSyncTextColor = syncStatusView.getCurrentTextColor();
        syncStatusView.setOnClickListener(v -> showSyncDetails());
        ctrlKey = view.findViewById(R.id.terminal_key_ctrl);
        altKey = view.findViewById(R.id.terminal_key_alt);

        viewModel = new ViewModelProvider(this).get(TerminalViewModel.class);
        viewModel.setScreenCallback(() -> terminalView.postInvalidateOnAnimation());
        terminalView.setCallback(new TerminalView.Callback() {
            @Override
            public void onGridSizeChanged(int columns, int rows) {
                viewModel.onViewSizeChanged(columns, rows);
            }

            @Override
            public void onModifiersChanged(boolean ctrl, boolean alt) {
                ctrlKey.setSelected(ctrl);
                altKey.setSelected(alt);
                updateModifierDescription(ctrlKey, R.string.terminal_key_ctrl, ctrl);
                updateModifierDescription(altKey, R.string.terminal_key_alt, alt);
            }
        });

        setupToolbar(view);
        setupExtraKeys(view);

        appSettings = AppSettings.persisted(requireContext());
        applyFontPreference();

        viewModel.initialize(workspaceId(), 0, 0);
        viewModel.getState().observe(getViewLifecycleOwner(), this::render);
        viewModel.getSyncStatus().observe(getViewLifecycleOwner(), this::renderSync);
        // Resolve the header label from the registry directly: an activity-scoped
        // HomeViewModel may never have emitted in this process (process-death restore
        // lands straight in the IDE), which used to show a raw workspace id, and it
        // froze the name at construction time so renames never refreshed.
        WorkspaceRepository repository =
                ((NxCodeApplication) requireActivity().getApplication())
                        .getWorkspaceRepository();
        repository.observeWorkspaces().observe(getViewLifecycleOwner(), records -> {
            workspaceRecords = records == null ? Collections.emptyList() : records;
            workspaceName.setText(workspaceLabel());
        });
    }

    @Override
    public void onResume() {
        super.onResume();
        if (terminalView != null && appSettings != null) {
            applyFontPreference();
            applySessionDisplayPreferences(terminalView.getBoundSession());
        }
    }

    /**
     * Applies the persisted font to the canvas metrics. Returning from Terminal
     * Settings goes through onResume, so the change is visible immediately.
     */
    private void applyFontPreference() {
        int fontSize = appSettings.terminalFontSize();
        if (fontSize != appliedFontSize) {
            appliedFontSize = fontSize;
            terminalView.setFontSizeSp(fontSize);
        }
    }

    /** Applies cursor defaults once per session/preference change, not on every redraw. */
    private void applySessionDisplayPreferences(@Nullable PtySession session) {
        if (session == null) {
            displaySessionId = null;
            return;
        }
        int cursorStyle = appSettings.terminalCursorStyle();
        boolean cursorBlink = appSettings.terminalCursorBlink();
        if (session.getId().equals(displaySessionId)
                && cursorStyle == appliedCursorStyle
                && cursorBlink == appliedCursorBlink) {
            return;
        }
        displaySessionId = session.getId();
        appliedCursorStyle = cursorStyle;
        appliedCursorBlink = cursorBlink;
        session.setCursorStyle(cursorStyle);
        terminalView.setCursorBlinkEnabled(cursorBlink);
    }

    @Override
    public void onDestroyView() {
        viewModel.setScreenCallback(null);
        terminalView.setCallback(null);
        super.onDestroyView();
    }

    @Override
    public void onHiddenChanged(boolean hidden) {
        super.onHiddenChanged(hidden);
        if (hidden && viewModel != null) {
            viewModel.syncOnHidden();
        }
    }

    private void setupToolbar(@NonNull View view) {
        view.findViewById(R.id.terminal_back_action).setOnClickListener(v -> {
            if (getParentFragment() instanceof IdeWorkspaceFragment) {
                ((IdeWorkspaceFragment) getParentFragment())
                        .openTool(IdeWorkspaceFragment.TAG_FILES);
            }
        });
        view.findViewById(R.id.terminal_sessions_action)
                .setOnClickListener(v -> showSessionPicker());
        view.findViewById(R.id.terminal_new_action)
                .setOnClickListener(v -> viewModel.newSession());
        view.findViewById(R.id.terminal_menu_action)
                .setOnClickListener(v -> showMenu(v));
    }

    private void showMenu(@NonNull View anchor) {
        PopupMenu popup = new PopupMenu(requireContext(), anchor);
        popup.getMenuInflater().inflate(R.menu.terminal_menu, popup.getMenu());
        popup.setOnMenuItemClickListener(item -> {
            int itemId = item.getItemId();
            if (itemId == R.id.terminal_menu_action_clear) {
                viewModel.clearActiveScreen();
                return true;
            }
            if (itemId == R.id.terminal_menu_action_reset) {
                viewModel.resetActiveEmulator();
                return true;
            }
            if (itemId == R.id.terminal_menu_action_sync) {
                viewModel.syncNow();
                return true;
            }
            if (itemId == R.id.terminal_menu_action_settings) {
                openTerminalSettings();
                return true;
            }
            if (itemId == R.id.terminal_menu_action_close) {
                viewModel.closeActiveSession();
                return true;
            }
            return false;
        });
        popup.show();
    }

    private void openTerminalSettings() {
        try {
            NavHostFragment.findNavController(this)
                    .navigate(R.id.terminalSettingsFragment);
        } catch (Exception e) {
            // Never fail silently: tell the user instead of leaving the tap dead.
            // (The previous workspaceId argument was never declared by — or read
            // from — terminalSettingsFragment, so it is no longer passed.)
            Toast.makeText(requireContext(), R.string.toast_op_failed,
                    Toast.LENGTH_SHORT).show();
        }
    }

    private void showSessionPicker() {
        TerminalPanelState state = viewModel.getState().getValue();
        if (state == null) {
            return;
        }
        List<TerminalPanelState.SessionRow> sessions = state.getSessions();
        if (sessions.isEmpty()) {
            return;
        }
        String[] labels = new String[sessions.size()];
        int selected = 0;
        for (int i = 0; i < sessions.size(); i++) {
            TerminalPanelState.SessionRow row = sessions.get(i);
            labels[i] = row.getTitle() + " - " + stateLabel(row);
            if (row.isActive()) {
                selected = i;
            }
        }
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.terminal_sessions_cd)
                .setSingleChoiceItems(labels, selected, (dialog, which) -> {
                    viewModel.selectSession(sessions.get(which).getId());
                    dialog.dismiss();
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void setupExtraKeys(@NonNull View view) {
        view.findViewById(R.id.terminal_key_esc)
                .setOnClickListener(v -> terminalView.sendKey(KeySequences.Key.ESC));
        view.findViewById(R.id.terminal_key_tab)
                .setOnClickListener(v -> terminalView.sendKey(KeySequences.Key.TAB));
        ctrlKey.setOnClickListener(v ->
                terminalView.setCtrlLatched(!terminalView.isCtrlLatched()));
        altKey.setOnClickListener(v ->
                terminalView.setAltLatched(!terminalView.isAltLatched()));
        view.findViewById(R.id.terminal_key_up)
                .setOnClickListener(v -> terminalView.sendKey(KeySequences.Key.UP));
        view.findViewById(R.id.terminal_key_down)
                .setOnClickListener(v -> terminalView.sendKey(KeySequences.Key.DOWN));
        view.findViewById(R.id.terminal_key_left)
                .setOnClickListener(v -> terminalView.sendKey(KeySequences.Key.LEFT));
        view.findViewById(R.id.terminal_key_right)
                .setOnClickListener(v -> terminalView.sendKey(KeySequences.Key.RIGHT));
        view.findViewById(R.id.terminal_key_home)
                .setOnClickListener(v -> terminalView.sendKey(KeySequences.Key.HOME));
        view.findViewById(R.id.terminal_key_end)
                .setOnClickListener(v -> terminalView.sendKey(KeySequences.Key.END));
        view.findViewById(R.id.terminal_key_pgup)
                .setOnClickListener(v -> terminalView.sendKey(KeySequences.Key.PGUP));
        view.findViewById(R.id.terminal_key_pgdn)
                .setOnClickListener(v -> terminalView.sendKey(KeySequences.Key.PGDN));
        view.findViewById(R.id.terminal_key_slash)
                .setOnClickListener(v -> terminalView.sendLiteral("/"));
        view.findViewById(R.id.terminal_key_minus)
                .setOnClickListener(v -> terminalView.sendLiteral("-"));
        view.findViewById(R.id.terminal_key_underscore)
                .setOnClickListener(v -> terminalView.sendLiteral("_"));
        view.findViewById(R.id.terminal_key_pipe)
                .setOnClickListener(v -> terminalView.sendLiteral("|"));
        view.findViewById(R.id.terminal_key_tilde)
                .setOnClickListener(v -> terminalView.sendLiteral("~"));
    }

    private void render(@NonNull TerminalPanelState state) {
        boolean boundChanged = !Objects.equals(
                terminalView.getBoundSession() == null ? null
                        : terminalView.getBoundSession().getId(),
                state.getActiveSessionId());
        if (boundChanged) {
            terminalView.bind(viewModel.getActiveSession());
            terminalView.scrollToBottom();
        }
        applySessionDisplayPreferences(terminalView.getBoundSession());

        sessionCount.setText(String.valueOf(state.getSessions().size()));
        workspaceName.setText(workspaceLabel());

        TerminalPanelState.SessionRow active = state.getActiveSession();
        if (active == null || active.getState() == PtySession.State.RUNNING) {
            status.setVisibility(View.GONE);
            statusDivider.setVisibility(View.GONE);
        } else {
            status.setVisibility(View.VISIBLE);
            statusDivider.setVisibility(View.VISIBLE);
            if (active.getState() == PtySession.State.FAILED) {
                String error = active.getErrorMessage();
                status.setText(error == null
                        ? getString(R.string.terminal_shell_start_failed, "")
                        : error);
                status.setTextColor(getResources().getColor(R.color.nx_error));
            } else {
                status.setText(getString(R.string.terminal_status_exited,
                        active.getExitCode()));
                status.setTextColor(getResources()
                        .getColor(R.color.nx_on_surface_secondary));
            }
        }
    }

    private void renderSync(@Nullable TerminalSyncStatus sync) {
        lastSyncStatus = sync;
        if (sync == null) {
            syncStatusView.setVisibility(View.GONE);
            syncStatusDivider.setVisibility(View.GONE);
            return;
        }
        syncStatusView.setVisibility(View.VISIBLE);
        syncStatusDivider.setVisibility(View.VISIBLE);
        syncStatusView.setText(sync.getMessage());
        switch (sync.getSeverity()) {
            case ERROR:
                syncStatusView.setTextColor(getResources().getColor(R.color.nx_error));
                break;
            case WARNING:
                syncStatusView.setTextColor(getResources().getColor(R.color.nx_warning));
                break;
            case INFO:
            default:
                syncStatusView.setTextColor(defaultSyncTextColor);
                break;
        }
    }

    private void showSyncDetails() {
        TerminalSyncStatus sync = lastSyncStatus;
        if (sync == null || sync.getDetails().isEmpty()) {
            return;
        }
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.terminal_sync_details_title)
                .setMessage(TextUtils.join("\n", sync.getDetails()))
                .setPositiveButton(android.R.string.ok, null)
                .show();
    }

    @NonNull
    private String stateLabel(@NonNull TerminalPanelState.SessionRow row) {
        switch (row.getState()) {
            case RUNNING:
                return getString(R.string.terminal_status_running);
            case FAILED:
                return row.getErrorMessage() != null
                        ? row.getErrorMessage()
                        : getString(R.string.terminal_shell_start_failed, "");
            case EXITED:
                return getString(R.string.terminal_status_exited, row.getExitCode());
            case CLOSED:
            default:
                return getString(R.string.terminal_menu_close);
        }
    }

    @NonNull
    private String workspaceLabel() {
        String id = workspaceId();
        if (id.isEmpty()) {
            return getString(R.string.screen_terminal);
        }
        for (WorkspaceRecord record : workspaceRecords) {
            if (record.getId().equals(id)) {
                return record.getName();
            }
        }
        return id;
    }

    private void updateModifierDescription(@NonNull View key, int labelRes, boolean active) {
        String label = getString(labelRes);
        key.setContentDescription(active
                ? getString(R.string.cd_state_active, label) : label);
    }

    @NonNull
    private String workspaceId() {
        Bundle args = getArguments();
        String id = args == null ? null : args.getString(NavArgs.WORKSPACE_ID);
        return id == null ? "" : id;
    }
}

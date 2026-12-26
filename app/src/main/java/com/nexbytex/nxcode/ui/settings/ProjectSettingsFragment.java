package com.nexbytex.nxcode.ui.settings;

import android.content.res.Resources;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.lifecycle.ViewModelProvider;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.nexbytex.nxcode.NavArgs;
import com.nexbytex.nxcode.NxCodeApplication;
import com.nexbytex.nxcode.R;
import com.nexbytex.nxcode.data.model.WorkspaceRecord;
import com.nexbytex.nxcode.data.plugin.ExtensionRegistry;
import com.nexbytex.nxcode.ui.common.ProjectTypes;
import com.nexbytex.nxcode.ui.common.RowText;
import com.nexbytex.nxcode.ui.common.WorkspaceErrorText;
import com.nexbytex.nxcode.ui.run.RunTargetResolver;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Project Settings for a single workspace: editable name/description/type, the validated
 * website entry file, read-only project metadata and storage location. All writes go
 * through WorkspaceManager.updateWorkspace; identity fields are preserved and unknown
 * configuration keys are carried over untouched.
 */
public class ProjectSettingsFragment extends BaseSettingsFragment {

    private ProjectSettingsViewModel viewModel;
    private String workspaceId = "";
    private WorkspaceRecord current;
    private ExtensionRegistry extensionRegistry;

    private SettingsRowView nameRow;
    private SettingsRowView descriptionRow;
    private SettingsRowView typeRow;
    private SettingsRowView numberRow;
    private SettingsRowView idRow;
    private SettingsRowView statusRow;
    private SettingsRowView createdRow;
    private SettingsRowView modifiedRow;
    private SettingsRowView lastOpenedRow;
    private SettingsRowView locationRow;
    private SettingsRowView entryRow;
    private TextView typeNote;
    private LinearLayout configContainer;
    private TextView configEmpty;
    private View settingsDivider;
    private TextView settingsHeader;
    private TextView settingsEmpty;
    private LinearLayout settingsContainer;

    @Override
    protected int getLayoutId() {
        return R.layout.fragment_settings_project;
    }

    @Override
    protected int getTitleId() {
        return R.string.screen_project_settings;
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        Bundle args = getArguments();
        String rawId = args == null ? null : args.getString(NavArgs.WORKSPACE_ID);
        workspaceId = rawId == null ? "" : rawId;

        extensionRegistry = ((NxCodeApplication) requireActivity().getApplication())
                .getPluginManager().getExtensionRegistry();
        viewModel = new ViewModelProvider(this).get(ProjectSettingsViewModel.class);
        bindRows(view);

        viewModel.getWorkspaces().observe(getViewLifecycleOwner(), this::render);
        viewModel.getSavedEvent().observe(getViewLifecycleOwner(), saved -> {
            if (Boolean.TRUE.equals(saved)) {
                viewModel.clearSavedEvent();
                Toast.makeText(requireContext(), R.string.toast_settings_saved,
                        Toast.LENGTH_SHORT).show();
            }
        });
        viewModel.getErrorEvent().observe(getViewLifecycleOwner(), error -> {
            if (error == null) {
                return;
            }
            viewModel.clearErrorEvent();
            Toast.makeText(requireContext(), WorkspaceErrorText.messageOf(error),
                    Toast.LENGTH_SHORT).show();
        });
        viewModel.getEntryErrorEvent().observe(getViewLifecycleOwner(), message -> {
            if (message == null) {
                return;
            }
            viewModel.clearEntryErrorEvent();
            Toast.makeText(requireContext(), message, Toast.LENGTH_SHORT).show();
        });
    }

    private void bindRows(@NonNull View view) {
        nameRow = view.findViewById(R.id.project_settings_name);
        descriptionRow = view.findViewById(R.id.project_settings_description);
        typeRow = view.findViewById(R.id.project_settings_type);
        numberRow = view.findViewById(R.id.project_settings_number);
        idRow = view.findViewById(R.id.project_settings_id);
        statusRow = view.findViewById(R.id.project_settings_status);
        createdRow = view.findViewById(R.id.project_settings_created);
        modifiedRow = view.findViewById(R.id.project_settings_modified);
        lastOpenedRow = view.findViewById(R.id.project_settings_last_opened);
        locationRow = view.findViewById(R.id.project_settings_location);
        entryRow = view.findViewById(R.id.project_settings_entry);
        typeNote = view.findViewById(R.id.project_settings_type_note);
        configContainer = view.findViewById(R.id.project_settings_config_container);
        configEmpty = view.findViewById(R.id.project_settings_config_empty);
        settingsDivider = view.findViewById(R.id.project_settings_settings_divider);
        settingsHeader = view.findViewById(R.id.project_settings_settings_header);
        settingsEmpty = view.findViewById(R.id.project_settings_settings_empty);
        settingsContainer = view.findViewById(R.id.project_settings_settings_container);

        nameRow.setOnClickListener(v -> editName());
        descriptionRow.setOnClickListener(v -> editDescription());
        typeRow.setOnClickListener(v -> editType());
        entryRow.setOnClickListener(v -> editEntry());
    }

    private void render(@Nullable List<WorkspaceRecord> records) {
        WorkspaceRecord record = findRecord(records);
        current = record;

        String unknown = getString(R.string.open_value_empty);
        if (record == null) {
            nameRow.setRowSubtitle(unknown);
            descriptionRow.setRowSubtitle(unknown);
            typeRow.setRowSubtitle(unknown);
            numberRow.setRowSubtitle(unknown);
            idRow.setRowSubtitle(unknown);
            statusRow.setRowSubtitle(unknown);
            createdRow.setRowSubtitle(unknown);
            modifiedRow.setRowSubtitle(unknown);
            lastOpenedRow.setRowSubtitle(unknown);
            locationRow.setRowSubtitle(unknown);
            entryRow.setVisibility(View.GONE);
            typeNote.setVisibility(View.GONE);
            renderValues(configContainer, configEmpty, null);
            renderSettings(null);
            return;
        }

        Resources res = getResources();
        long now = System.currentTimeMillis();
        nameRow.setRowSubtitle(record.getName());
        descriptionRow.setRowSubtitle(record.getDescription());
        typeRow.setRowSubtitle(ProjectTypes.labelForType(res, extensionRegistry, record.getType()));
        numberRow.setRowSubtitle(record.getNumberLabel());
        idRow.setRowSubtitle(record.getId());
        statusRow.setRowSubtitle(RowText.statusLabel(record.getStatus(), res));
        createdRow.setRowSubtitle(timeLabel(record.getCreatedAt(), now, res, unknown));
        modifiedRow.setRowSubtitle(timeLabel(record.getModifiedAt(), now, res, unknown));
        lastOpenedRow.setRowSubtitle(timeLabel(record.getLastOpenedAt(), now, res, unknown));
        String location = viewModel.describeRoot(record.getRootUri());
        locationRow.setRowSubtitle(location.isEmpty() ? unknown : location);

        renderTypeSpecific(record, res);
        renderValues(configContainer, configEmpty, visibleConfiguration(record));
        renderSettings(record.getSettings());
    }

    /**
     * The entry file is the only project-specific setting Run can act on, so it is only
     * offered for Website projects. Every other type gets an explicit "nothing to
     * configure yet" note instead of controls that would do nothing.
     */
    private void renderTypeSpecific(@NonNull WorkspaceRecord record, @NonNull Resources res) {
        boolean typed = ProjectSettingsEditor.hasTypeSpecificSettings(record.getType());
        entryRow.setVisibility(typed ? View.VISIBLE : View.GONE);
        typeNote.setVisibility(typed ? View.GONE : View.VISIBLE);
        if (typed) {
            String configured = record.getConfiguration().get(RunTargetResolver.KEY_ENTRY);
            entryRow.setRowSubtitle(configured == null || configured.trim().isEmpty()
                    ? getString(R.string.project_settings_entry_default)
                    : configured.trim());
        } else {
            typeNote.setText(getString(R.string.project_settings_no_type_settings,
                    ProjectTypes.labelForType(res, extensionRegistry, record.getType())));
        }
    }

    @Nullable
    private WorkspaceRecord findRecord(@Nullable List<WorkspaceRecord> records) {
        if (records == null || workspaceId.isEmpty()) {
            return null;
        }
        for (WorkspaceRecord record : records) {
            if (record.getId().equals(workspaceId)) {
                return record;
            }
        }
        return null;
    }

    @NonNull
    private String timeLabel(long timestamp, long now, @NonNull Resources res,
                             @NonNull String fallback) {
        if (timestamp <= 0L) {
            return fallback;
        }
        return RowText.relativeTime(timestamp, now, res);
    }

    /** Configuration shown as read-only metadata, minus keys the section above owns. */
    @NonNull
    private Map<String, String> visibleConfiguration(@NonNull WorkspaceRecord record) {
        Map<String, String> visible = new LinkedHashMap<>();
        for (Map.Entry<String, String> entry : record.getConfiguration().entrySet()) {
            if (!ProjectSettingsEditor.isManagedKey(record.getType(), entry.getKey())) {
                visible.put(entry.getKey(), entry.getValue());
            }
        }
        return visible;
    }

    /** Read-only rows; the empty view doubles as the "nothing stored" message. */
    private void renderValues(@NonNull LinearLayout container, @NonNull TextView empty,
                              @Nullable Map<String, String> values) {
        boolean hasValues = values != null && !values.isEmpty();
        empty.setVisibility(hasValues ? View.GONE : View.VISIBLE);
        addValueRows(container, hasValues ? values : null);
    }

    private void addValueRows(@NonNull LinearLayout container,
                              @Nullable Map<String, String> values) {
        container.removeAllViews();
        if (values == null || values.isEmpty()) {
            return;
        }
        String placeholder = getString(R.string.open_value_empty);
        for (Map.Entry<String, String> entry : values.entrySet()) {
            SettingsRowView row = new SettingsRowView(requireContext());
            row.setLayoutParams(new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT));
            row.setRowTitle(entry.getKey());
            String value = entry.getValue();
            row.setRowSubtitle(value == null || value.isEmpty() ? placeholder : value);
            row.setChevronVisible(false);
            container.addView(row);
        }
    }

    /**
     * The registry settings map is carried for future/plugin use and is read by no code
     * path today, so it is shown only when it holds data and is never offered for editing.
     */
    private void renderSettings(@Nullable Map<String, String> settings) {
        boolean hasValues = settings != null && !settings.isEmpty();
        settingsDivider.setVisibility(hasValues ? View.VISIBLE : View.GONE);
        settingsHeader.setVisibility(hasValues ? View.VISIBLE : View.GONE);
        settingsEmpty.setVisibility(hasValues ? View.GONE : View.VISIBLE);
        addValueRows(settingsContainer, settings);
    }

    private void editName() {
        if (current == null) {
            return;
        }
        EditText input = new EditText(requireContext());
        input.setText(current.getName());
        input.setSelection(current.getName().length());
        input.setSingleLine(true);
        input.setHint(R.string.create_hint_name);
        AlertDialog dialog = new MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.project_settings_dialog_name)
                .setView(wrapInput(input))
                .setPositiveButton(R.string.project_settings_save, (d, w) ->
                        saveName(input))
                .setNegativeButton(R.string.confirm_cancel, null)
                .create();
        dialog.setOnShowListener(d -> {
            Button positive = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
            positive.setEnabled(!textOf(input).trim().isEmpty());
            input.addTextChangedListener(new SimpleWatcher() {
                @Override
                public void afterTextChanged(Editable editable) {
                    positive.setEnabled(!textOf(input).trim().isEmpty());
                }
            });
        });
        dialog.show();
    }

    private void saveName(@NonNull EditText input) {
        if (current == null) {
            return;
        }
        String name = textOf(input).trim();
        if (name.isEmpty()) {
            return;
        }
        viewModel.save(current.buildUpon().name(name).build());
    }

    private void editDescription() {
        if (current == null) {
            return;
        }
        EditText input = new EditText(requireContext());
        String description = current.getDescription();
        input.setText(description);
        if (description != null && !description.isEmpty()) {
            input.setSelection(description.length());
        }
        input.setHint(R.string.create_hint_description);
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.project_settings_dialog_description)
                .setView(wrapInput(input))
                .setPositiveButton(R.string.project_settings_save, (d, w) ->
                        viewModel.save(current.buildUpon()
                                .description(textOf(input).trim()).build()))
                .setNegativeButton(R.string.confirm_cancel, null)
                .show();
    }

    private void editType() {
        if (current == null) {
            return;
        }
        String[] types = ProjectTypes.types(getResources(), extensionRegistry);
        String[] labels = ProjectTypes.labels(getResources(), extensionRegistry);
        int checked = 0;
        for (int i = 0; i < types.length; i++) {
            if (types[i].equals(current.getType())) {
                checked = i;
                break;
            }
        }
        final int[] selected = {checked};
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.create_section_type)
                .setSingleChoiceItems(labels, selected[0], (d, which) -> selected[0] = which)
                .setPositiveButton(R.string.project_settings_save, (d, w) -> {
                    if (current != null && selected[0] >= 0 && selected[0] < types.length) {
                        viewModel.save(current.buildUpon().type(types[selected[0]]).build());
                    }
                })
                .setNegativeButton(R.string.confirm_cancel, null)
                .show();
    }

    /**
     * Website entry file: validated (safe relative path, HTML, exists in the project)
     * before anything is written, so the value Run honors is the value shown here.
     */
    private void editEntry() {
        if (current == null) {
            return;
        }
        WorkspaceRecord target = current;
        String existing = target.getConfiguration().get(RunTargetResolver.KEY_ENTRY);
        EditText input = new EditText(requireContext());
        input.setSingleLine(true);
        input.setHint(R.string.project_settings_entry_hint);
        if (existing != null && !existing.isEmpty()) {
            input.setText(existing);
            input.setSelection(existing.length());
        }
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.project_settings_dialog_entry)
                .setView(wrapInput(input))
                .setPositiveButton(R.string.project_settings_save, (d, w) ->
                        viewModel.saveEntry(target, textOf(input)))
                .setNegativeButton(R.string.confirm_cancel, null)
                .show();
    }

    @NonNull
    private FrameLayout wrapInput(@NonNull EditText input) {
        int padding = getResources().getDimensionPixelSize(R.dimen.nx_spacing_md);
        FrameLayout wrapper = new FrameLayout(requireContext());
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

    private abstract static class SimpleWatcher implements TextWatcher {
        @Override
        public void beforeTextChanged(CharSequence s, int start, int count, int after) {
        }

        @Override
        public void onTextChanged(CharSequence s, int start, int before, int count) {
        }
    }
}

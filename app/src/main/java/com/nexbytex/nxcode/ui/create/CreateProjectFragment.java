package com.nexbytex.nxcode.ui.create;

import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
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
import com.google.android.material.textfield.MaterialAutoCompleteTextView;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;
import com.nexbytex.nxcode.NavArgs;
import com.nexbytex.nxcode.NxCodeApplication;
import com.nexbytex.nxcode.R;
import com.nexbytex.nxcode.data.model.WorkspaceRecord;
import com.nexbytex.nxcode.data.plugin.ExtensionRegistry;
import com.nexbytex.nxcode.data.workspace.WorkspaceError;
import com.nexbytex.nxcode.data.workspace.WorkspaceScaffold;
import com.nexbytex.nxcode.ui.common.ProjectTypes;
import com.nexbytex.nxcode.ui.common.StorageAccess;
import com.nexbytex.nxcode.ui.common.WorkspaceErrorText;

public class CreateProjectFragment extends Fragment {

    /** Process death kills the ViewModel; the typed draft rides in the saved bundle. */
    private static final String KEY_DRAFT_NAME = "draft_name";
    private static final String KEY_DRAFT_DESCRIPTION = "draft_description";
    private static final String KEY_DRAFT_TYPE = "draft_type";

    private CreateProjectViewModel viewModel;
    private TextInputLayout nameField;
    private TextInputEditText nameInput;
    private TextInputEditText descriptionInput;
    private MaterialAutoCompleteTextView typeInput;
    private TextView technologyLabel;
    private TextInputLayout technologyField;
    private MaterialAutoCompleteTextView technologyInput;
    private TextInputEditText entryInput;
    private TextInputEditText packageInput;
    private MaterialAutoCompleteTextView minSdkInput;
    private View configWebsite;
    private View configAndroid;
    private View configBlank;
    private MaterialButton action;
    private TextView workspaceCaption;
    private String renderedType;
    private ExtensionRegistry extensionRegistry;

    private final ActivityResultLauncher<android.net.Uri> storageTreeLauncher =
            registerForActivityResult(new ActivityResultContracts.OpenDocumentTree(), uri -> {
                if (uri == null) {
                    return;
                }
                if (StorageAccess.takePersistable(requireContext(), uri)) {
                    viewModel.setStorageTree(uri.toString());
                } else {
                    Toast.makeText(requireContext(), R.string.workspace_error_permission,
                            Toast.LENGTH_SHORT).show();
                }
            });

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_create_project, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        viewModel = new ViewModelProvider(this).get(CreateProjectViewModel.class);
        extensionRegistry = ((NxCodeApplication) requireActivity().getApplication())
                .getPluginManager().getExtensionRegistry();

        setupToolbar(view);
        bindViews(view);
        typeInput.setSimpleItems(ProjectTypes.labels(getResources(), extensionRegistry));
        setupInputListeners(view);
        setupDefaults();
        applyPresetType();
        restoreDraft(savedInstanceState);
        setupConfigWatchers();
        setupActions(view);
        setupInsets(view);

        viewModel.getState().observe(getViewLifecycleOwner(), this::render);
        viewModel.getCreatedWorkspaceId().observe(getViewLifecycleOwner(), this::onWorkspaceCreated);
        viewModel.getErrorEvent().observe(getViewLifecycleOwner(), this::onError);
    }

    private void setupToolbar(@NonNull View view) {
        Toolbar toolbar = view.findViewById(R.id.screen_toolbar);
        toolbar.setTitle(R.string.screen_create_project);
        toolbar.setTitleTextAppearance(requireContext(), R.style.TextAppearance_NXCode_Title);
        toolbar.setNavigationIcon(R.drawable.ic_arrow_back);
        toolbar.setNavigationContentDescription(R.string.back_cd);
        toolbar.setNavigationOnClickListener(
                v -> Navigation.findNavController(toolbar).navigateUp());
    }

    private void bindViews(@NonNull View view) {
        nameField = view.findViewById(R.id.create_name_field);
        nameInput = view.findViewById(R.id.create_name_input);
        descriptionInput = view.findViewById(R.id.create_description_input);
        typeInput = view.findViewById(R.id.create_type_input);
        technologyLabel = view.findViewById(R.id.create_label_technology);
        technologyField = view.findViewById(R.id.create_technology_field);
        technologyInput = view.findViewById(R.id.create_technology_input);
        entryInput = view.findViewById(R.id.create_entry_input);
        packageInput = view.findViewById(R.id.create_package_input);
        minSdkInput = view.findViewById(R.id.create_min_sdk_input);
        configWebsite = view.findViewById(R.id.create_config_website);
        configAndroid = view.findViewById(R.id.create_config_android);
        configBlank = view.findViewById(R.id.create_config_blank);
        action = view.findViewById(R.id.create_action);
        workspaceCaption = view.findViewById(R.id.create_workspace_caption);
    }

    private void setupInputListeners(@NonNull View view) {
        nameInput.addTextChangedListener(new SimpleWatcher() {
            @Override
            public void afterTextChanged(Editable editable) {
                viewModel.setName(editable == null ? "" : editable.toString());
            }
        });
        nameInput.setOnFocusChangeListener((v, hasFocus) -> {
            if (!hasFocus) {
                viewModel.markNameTouched();
            }
        });

        descriptionInput.addTextChangedListener(new SimpleWatcher() {
            @Override
            public void afterTextChanged(Editable editable) {
                viewModel.setDescription(editable == null ? "" : editable.toString());
            }
        });

        typeInput.setOnItemClickListener((parent, clicked, position, id) -> {
            Object item = parent.getItemAtPosition(position);
            if (item != null) {
                viewModel.setDevelopmentType(ProjectTypes.typeForLabel(
                        getResources(), extensionRegistry, item.toString()));
            }
        });
    }

    private void setupDefaults() {
        setDefaultText(R.id.create_type_input, ProjectTypes.labelForType(
                getResources(), extensionRegistry, WorkspaceRecord.TYPE_WEBSITE));
        setDefaultText(R.id.create_min_sdk_input, R.array.create_android_min_sdk);
    }

    /** Opens with the development type chosen from a Store template, when it exists. */
    private void applyPresetType() {
        Bundle args = getArguments();
        String preset = args == null ? null : args.getString(NavArgs.PRESET_PROJECT_TYPE);
        if (preset == null || preset.isEmpty()) {
            return;
        }
        for (String type : ProjectTypes.types(getResources(), extensionRegistry)) {
            if (preset.equals(type)) {
                viewModel.setDevelopmentType(preset);
                return;
            }
        }
    }

    /**
     * Puts the typed draft back after process death. The ViewModel does not survive the
     * process (only configuration changes), and while EditText text also returns through
     * view-state restoration, the project-type dropdown has no watcher — without this the
     * form would visibly show the chosen type while the ViewModel still held the default.
     * Runs after {@link #applyPresetType()} so the user's actual choice wins over a preset.
     */
    private void restoreDraft(@Nullable Bundle savedInstanceState) {
        if (savedInstanceState == null) {
            return;
        }
        String name = savedInstanceState.getString(KEY_DRAFT_NAME);
        String description = savedInstanceState.getString(KEY_DRAFT_DESCRIPTION);
        String type = savedInstanceState.getString(KEY_DRAFT_TYPE);
        if (name != null && !name.isEmpty()) {
            viewModel.setName(name);
        }
        if (description != null) {
            viewModel.setDescription(description);
        }
        if (type != null && !type.isEmpty()) {
            viewModel.setDevelopmentType(type);
        }
    }

    @Override
    public void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        CreateProjectUiState state = viewModel == null
                ? null : viewModel.getState().getValue();
        if (state != null) {
            outState.putString(KEY_DRAFT_NAME, state.getName());
            outState.putString(KEY_DRAFT_DESCRIPTION, state.getDescription());
            outState.putString(KEY_DRAFT_TYPE, state.getDevelopmentType());
        }
    }

    private void setDefaultText(int viewId, @NonNull String value) {
        MaterialAutoCompleteTextView input = requireView().findViewById(viewId);
        input.setText(value, false);
    }

    private void setDefaultText(int viewId, int arrayRes) {
        String[] options = getResources().getStringArray(arrayRes);
        if (options.length > 0) {
            setDefaultText(viewId, options[0]);
        }
    }

    /** Mirrors the project-type configuration fields into the workspace draft. */
    private void setupConfigWatchers() {
        watchConfiguration(technologyInput, WorkspaceScaffold.KEY_TECHNOLOGY);
        watchConfiguration(entryInput, "entry");
        watchConfiguration(packageInput, "package");
        watchConfiguration(minSdkInput, "minSdk");
    }

    private void watchConfiguration(@NonNull TextView input, @NonNull String key) {
        viewModel.setConfigurationValue(key, textOf(input));
        input.addTextChangedListener(new SimpleWatcher() {
            @Override
            public void afterTextChanged(Editable editable) {
                viewModel.setConfigurationValue(key,
                        editable == null ? "" : editable.toString());
            }
        });
    }

    private void setupActions(@NonNull View view) {
        action.setOnClickListener(v -> viewModel.create());
        view.findViewById(R.id.create_workspace_row).setOnClickListener(v ->
                storageTreeLauncher.launch(null));
    }

    private void setupInsets(@NonNull View view) {
        ViewCompat.setOnApplyWindowInsetsListener(view, (v, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(v.getPaddingLeft(), v.getPaddingTop(), v.getPaddingRight(), bars.bottom);
            return insets;
        });
    }

    private void render(@NonNull CreateProjectUiState state) {
        if (!textEquals(nameInput.getText(), state.getName())) {
            nameInput.setText(state.getName());
            nameInput.setSelection(state.getName().length());
        }
        if (!textEquals(descriptionInput.getText(), state.getDescription())) {
            descriptionInput.setText(state.getDescription());
            descriptionInput.setSelection(state.getDescription().length());
        }

        String type = state.getDevelopmentType();
        String label = ProjectTypes.labelForType(getResources(), extensionRegistry, type);
        if (!textEquals(typeInput.getText(), label)) {
            typeInput.setText(label, false);
        }
        boolean website = WorkspaceRecord.TYPE_WEBSITE.equals(type);
        boolean android = WorkspaceRecord.TYPE_ANDROID.equals(type);
        // Every non-specialized type (core or plugin-provided) needs no extra fields.
        boolean plainConfig = !website && !android;
        configWebsite.setVisibility(website ? View.VISIBLE : View.GONE);
        configAndroid.setVisibility(android ? View.VISIBLE : View.GONE);
        configBlank.setVisibility(plainConfig ? View.VISIBLE : View.GONE);

        String[] technologies = ProjectTypes.technologies(getResources(), type);
        int technologyVisibility = technologies.length > 0 ? View.VISIBLE : View.GONE;
        technologyLabel.setVisibility(technologyVisibility);
        technologyField.setVisibility(technologyVisibility);
        if (!type.equals(renderedType)) {
            renderedType = type;
            seedConfiguration(type, technologies);
        }

        nameField.setError(state.isNameError()
                ? getString(R.string.create_error_name_required) : null);
        action.setEnabled(state.isCanCreate());
        if (workspaceCaption != null) {
            String storageLabel = state.getStorageLabel();
            workspaceCaption.setText(storageLabel != null
                    ? storageLabel : getString(R.string.create_workspace_caption));
        }
    }

    /**
     * Resets the configuration when the development type changes and re-seeds the fields
     * visible for the new type, so stale values never leak between project types.
     */
    private void seedConfiguration(@NonNull String type, @NonNull String[] technologies) {
        viewModel.clearConfiguration();
        if (technologies.length > 0) {
            technologyInput.setText(technologies[0], false);
            viewModel.setConfigurationValue(WorkspaceScaffold.KEY_TECHNOLOGY, technologies[0]);
        }
        if (WorkspaceRecord.TYPE_WEBSITE.equals(type)) {
            viewModel.setConfigurationValue("entry", textOf(entryInput));
        } else if (WorkspaceRecord.TYPE_ANDROID.equals(type)) {
            viewModel.setConfigurationValue("package", textOf(packageInput));
            viewModel.setConfigurationValue("minSdk", textOf(minSdkInput));
        }
    }

    private void onWorkspaceCreated(@Nullable String workspaceId) {
        if (workspaceId == null || workspaceId.isEmpty()) {
            return;
        }
        viewModel.clearCreatedEvent();
        Toast.makeText(requireContext(), R.string.toast_workspace_created,
                Toast.LENGTH_SHORT).show();
        Bundle args = new Bundle();
        args.putString(NavArgs.WORKSPACE_ID, workspaceId);
        Navigation.findNavController(requireView()).navigate(R.id.ideWorkspaceFragment, args,
                new NavOptions.Builder()
                        .setPopUpTo(R.id.createProjectFragment, true)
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

    private static String textOf(@Nullable TextView view) {
        return view == null || view.getText() == null
                ? "" : view.getText().toString();
    }

    private static boolean textEquals(@Nullable CharSequence text, @NonNull String expected) {
        return expected.contentEquals(text == null ? "" : text);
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

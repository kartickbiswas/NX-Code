package com.nexbytex.nxcode.ui.settings;

import android.app.Application;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.format.Formatter;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.lifecycle.ViewModelProvider;

import com.nexbytex.nxcode.NxCodeApplication;
import com.nexbytex.nxcode.R;
import com.nexbytex.nxcode.ai.AiAvailability;
import com.nexbytex.nxcode.ai.AiError;
import com.nexbytex.nxcode.ai.AiModel;
import com.nexbytex.nxcode.ai.AiPerformanceLevel;
import com.nexbytex.nxcode.ai.AiProvider;
import com.nexbytex.nxcode.ai.AiProviderRegistry;
import com.nexbytex.nxcode.ai.credentials.AiCredentialException;
import com.nexbytex.nxcode.ai.credentials.AiCredentialStore;
import com.nexbytex.nxcode.ai.local.LocalAiProvider;
import com.nexbytex.nxcode.ai.local.LocalModelDescriptor;
import com.nexbytex.nxcode.ai.local.LocalModelImportException;
import com.nexbytex.nxcode.ai.remote.GeminiProvider;
import com.nexbytex.nxcode.data.AppSettings;

import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * AI Assistant settings. Persisted preferences are separated from capability:
 * the status row resolves the saved provider against the providers actually
 * registered in this build, and controls with no implementation behind them
 * are disabled and labelled unavailable.
 */
public class AiAssistantSettingsFragment extends BaseSettingsFragment {

    private AppSettings settings;
    private AiProviderRegistry providerRegistry;
    private LocalModelViewModel localModel;

    private SettingsRowView statusRow;
    private SettingsRowView providerRow;
    private SettingsRowView apiKeyRow;
    private SettingsRowView modelRow;
    private SettingsRowView refreshModelsRow;
    private SettingsRowView performanceRow;
    private SettingsRowView importRow;
    @Nullable
    private LocalModelDescriptor installedModel;
    @Nullable
    private AiProvider activeProvider;
    private boolean refreshingModels;

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService credentialExecutor = Executors.newSingleThreadExecutor(r -> {
        Thread thread = new Thread(r, "nx-ai-credentials");
        thread.setDaemon(true);
        return thread;
    });
    private final ExecutorService modelExecutor = Executors.newSingleThreadExecutor(r -> {
        Thread thread = new Thread(r, "nx-ai-models");
        thread.setDaemon(true);
        return thread;
    });

    private final ActivityResultLauncher<String[]> modelPicker =
            registerForActivityResult(new ActivityResultContracts.OpenDocument(),
                    this::onModelPicked);

    @Override
    protected int getLayoutId() {
        return R.layout.fragment_settings_ai;
    }

    @Override
    protected int getTitleId() {
        return R.string.screen_ai_settings;
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        settings = AppSettings.persisted(requireContext());
        providerRegistry = resolveRegistry();
        localModel = new ViewModelProvider(this).get(LocalModelViewModel.class);

        bindEnableRow(view);
        bindModeGroup(view);
        bindProviderRows(view);
        bindContextRows(view);
        bindPermissionRows(view);
        observeLocalModel();
    }

    @NonNull
    private AiProviderRegistry resolveRegistry() {
        Application application = requireActivity().getApplication();
        return application instanceof NxCodeApplication
                ? ((NxCodeApplication) application).getAiProviderRegistry()
                : new AiProviderRegistry();
    }

    private void bindEnableRow(@NonNull View view) {
        SettingsSwitchRowView enableRow = view.findViewById(R.id.ai_settings_enable);
        enableRow.setChecked(settings.aiEnabled());
        enableRow.setOnCheckedChangeListener((button, checked) -> {
            settings.aiEnabled(checked);
            refreshAvailability();
        });
    }

    private void bindModeGroup(@NonNull View view) {
        RadioGroup group = view.findViewById(R.id.ai_settings_mode_group);
        int selected = AppSettings.AI_MODE_AGENT.equals(settings.aiDefaultMode())
                ? R.id.ai_settings_mode_agent : R.id.ai_settings_mode_chat;
        ((RadioButton) view.findViewById(selected)).setChecked(true);
        group.setOnCheckedChangeListener((radioGroup, checkedId) -> {
            if (checkedId == R.id.ai_settings_mode_agent) {
                settings.aiDefaultMode(AppSettings.AI_MODE_AGENT);
            } else if (checkedId == R.id.ai_settings_mode_chat) {
                settings.aiDefaultMode(AppSettings.AI_MODE_CHAT);
            }
        });
    }

    private void bindProviderRows(@NonNull View view) {
        statusRow = view.findViewById(R.id.ai_settings_status);
        providerRow = view.findViewById(R.id.ai_settings_provider);
        apiKeyRow = view.findViewById(R.id.ai_settings_api_key);
        modelRow = view.findViewById(R.id.ai_settings_model);
        refreshModelsRow = view.findViewById(R.id.ai_settings_refresh_models);
        performanceRow = view.findViewById(R.id.ai_settings_performance);
        importRow = view.findViewById(R.id.ai_settings_import_model);
        providerRow.setOnClickListener(v -> showProviderPicker());
        apiKeyRow.setOnClickListener(v -> showApiKeyDialog());
        modelRow.setOnClickListener(v -> showModelPicker());
        refreshModelsRow.setOnClickListener(v -> refreshModels());
        performanceRow.setOnClickListener(v -> showPerformancePicker());
        importRow.setOnClickListener(v -> openModelPicker());
        refreshAvailability();
    }

    private void openModelPicker() {
        LocalModelViewModel.State current = localModel.getState().getValue();
        if (current != null && !current.canImport()) {
            return;
        }
        // A .litertlm file has no registered MIME type, so the picker cannot
        // filter on it; the manager validates the extension after selection.
        modelPicker.launch(new String[]{"*/*"});
    }

    private void onModelPicked(@Nullable Uri document) {
        if (document != null) {
            localModel.importModel(document);
        }
    }

    private void observeLocalModel() {
        localModel.getState().observe(getViewLifecycleOwner(), this::renderModelState);
        localModel.getImportedEvent().observe(getViewLifecycleOwner(), imported -> {
            if (!Boolean.TRUE.equals(imported)) {
                return;
            }
            localModel.clearImportedEvent();
            showToast(R.string.ai_settings_import_success);
            refreshAvailability();
        });
    }

    private void renderModelState(@NonNull LocalModelViewModel.State state) {
        LocalModelDescriptor model = state.getModel();
        installedModel = model;
        LocalModelImportException.Reason error = state.getError();

        switch (state.getStatus()) {
            case UNAVAILABLE:
                importRow.setRowSubtitle(getString(R.string.ai_settings_import_model_unavailable));
                break;
            case IMPORTING:
                importRow.setRowSubtitle(getString(R.string.ai_settings_import_modeling));
                break;
            case READY:
                importRow.setRowSubtitle(modelText(model));
                break;
            case ERROR:
                importRow.setRowSubtitle(getString(errorText(error)));
                break;
            case NOT_IMPORTED:
            default:
                importRow.setRowSubtitle(getString(R.string.ai_settings_import_model_hint));
                break;
        }

        boolean enabled = state.canImport();
        importRow.setEnabled(enabled);
        importRow.setAlpha(enabled ? 1f : 0.6f);
        refreshAvailability();
    }

    @NonNull
    private String modelText(@Nullable LocalModelDescriptor model) {
        if (model == null) {
            return getString(R.string.ai_settings_import_model_hint);
        }
        Long size = model.getExpectedSizeBytes();
        if (size == null || size <= 0) {
            return model.getDisplayName();
        }
        return getString(R.string.ai_settings_import_model_ready_format,
                model.getDisplayName(),
                Formatter.formatShortFileSize(requireContext(), size));
    }

    private int errorText(@Nullable LocalModelImportException.Reason reason) {
        if (reason == null) {
            return R.string.ai_settings_import_error_unknown;
        }
        switch (reason) {
            case UNSUPPORTED_FORMAT:
                return R.string.ai_settings_import_error_unsupported;
            case EMPTY_FILE:
                return R.string.ai_settings_import_error_empty;
            case READ_FAILED:
                return R.string.ai_settings_import_error_read;
            case STORAGE:
                return R.string.ai_settings_import_error_storage;
            case CORRUPT:
                return R.string.ai_settings_import_error_corrupt;
            case UNAVAILABLE:
                return R.string.ai_settings_import_error_unavailable;
            case UNKNOWN:
            default:
                return R.string.ai_settings_import_error_unknown;
        }
    }

    private void bindContextRows(@NonNull View view) {
        SettingsSwitchRowView projectContext =
                view.findViewById(R.id.ai_settings_project_context);
        projectContext.setChecked(settings.aiProjectContext());
        projectContext.setOnCheckedChangeListener(
                (button, checked) -> settings.aiProjectContext(checked));

        SettingsSwitchRowView openFile =
                view.findViewById(R.id.ai_settings_include_open_file);
        openFile.setChecked(settings.aiIncludeOpenFile());
        openFile.setOnCheckedChangeListener(
                (button, checked) -> settings.aiIncludeOpenFile(checked));

        SettingsSwitchRowView projectFiles =
                view.findViewById(R.id.ai_settings_include_project_files);
        projectFiles.setChecked(settings.aiIncludeProjectFiles());
        projectFiles.setOnCheckedChangeListener(
                (button, checked) -> settings.aiIncludeProjectFiles(checked));

        SettingsSwitchRowView confirmation =
                view.findViewById(R.id.ai_settings_require_confirmation);
        confirmation.setChecked(settings.aiRequireConfirmation());
        confirmation.setOnCheckedChangeListener(
                (button, checked) -> settings.aiRequireConfirmation(checked));
    }

    private void bindPermissionRows(@NonNull View view) {
        bindRowClick(view, R.id.ai_settings_permissions, R.id.aiPermissionsFragment);
    }

    private void refreshAvailability() {
        AiAvailability enabled = AiAvailability.evaluate(
                settings.aiEnabled(), providerRegistry, settings.aiProviderId());
        statusRow.setRowSubtitle(statusText(enabled));

        // Provider configuration is meaningful even while the master switch is off,
        // so resolve the selection independently of enablement for the provider row.
        AiAvailability selected = AiAvailability.evaluate(
                true, providerRegistry, settings.aiProviderId());
        providerRow.setRowSubtitle(providerText(selected));
        activeProvider = selected.getProvider();
        refreshApiKeyRow();
        refreshModelRow();
        refreshModelRefreshRow();
        refreshPerformanceRow();
        refreshImportRow();
    }

    private void refreshModelRefreshRow() {
        AiProvider provider = activeProvider;
        boolean supported = provider != null && provider.supportsModelRefresh();
        refreshModelsRow.setVisibility(supported ? View.VISIBLE : View.GONE);
        if (!supported) {
            return;
        }
        if (refreshingModels) {
            setRowAvailable(refreshModelsRow, false);
            refreshModelsRow.setRowSubtitle(
                    getString(R.string.ai_settings_refresh_models_checking));
            return;
        }
        AiCredentialStore store = credentialStore();
        boolean hasKey = store != null && store.has(provider.getId());
        setRowAvailable(refreshModelsRow, hasKey);
        if (!hasKey) {
            refreshModelsRow.setRowSubtitle(
                    getString(R.string.ai_settings_refresh_models_no_key));
            return;
        }
        if (provider instanceof GeminiProvider
                && ((GeminiProvider) provider).hasLiveModelList()) {
            int count = provider.getModels().size();
            refreshModelsRow.setRowSubtitle(count == 0
                    ? getString(R.string.ai_settings_refresh_models_none)
                    : getString(R.string.ai_settings_refresh_models_success_format, count));
        } else {
            refreshModelsRow.setRowSubtitle(
                    getString(R.string.ai_settings_refresh_models_sub));
        }
    }

    private void refreshModels() {
        AiProvider provider = activeProvider;
        if (refreshingModels
                || !(provider instanceof GeminiProvider)
                || !provider.supportsModelRefresh()) {
            return;
        }
        AiCredentialStore store = credentialStore();
        if (store == null || !store.has(provider.getId())) {
            showToast(R.string.ai_settings_refresh_models_no_key);
            return;
        }
        GeminiProvider gemini = (GeminiProvider) provider;
        refreshingModels = true;
        setRowAvailable(refreshModelsRow, false);
        refreshModelsRow.setRowSubtitle(
                getString(R.string.ai_settings_refresh_models_checking));
        modelExecutor.execute(() -> {
            GeminiProvider.ModelRefreshResult result = gemini.refreshModels();
            mainHandler.post(() -> {
                if (!isAdded()) {
                    return;
                }
                refreshingModels = false;
                refreshAvailability();
                if (!result.isSuccess()) {
                    AiError error = result.getError();
                    new AlertDialog.Builder(requireContext())
                            .setTitle(R.string.ai_settings_refresh_models_failed_title)
                            .setMessage(error == null
                                    ? getString(R.string.ai_settings_refresh_models_none)
                                    : error.getMessage())
                            .setPositiveButton(android.R.string.ok, null)
                            .show();
                } else if (result.getModels().isEmpty()) {
                    Toast.makeText(requireContext(),
                            R.string.ai_settings_refresh_models_none,
                            Toast.LENGTH_LONG).show();
                } else {
                    Toast.makeText(requireContext(),
                            getString(R.string.ai_settings_refresh_models_success_format,
                                    result.getModels().size()),
                            Toast.LENGTH_SHORT).show();
                }
            });
        });
    }

    private void refreshApiKeyRow() {
        AiProvider provider = activeProvider;
        boolean visible = provider != null && provider.requiresCredential();
        apiKeyRow.setVisibility(visible ? View.VISIBLE : View.GONE);
        if (!visible) {
            return;
        }
        AiCredentialStore store = credentialStore();
        boolean stored = store != null && store.has(provider.getId());
        apiKeyRow.setRowSubtitle(getString(stored
                ? R.string.ai_settings_api_key_saved
                : R.string.ai_settings_api_key_missing));
    }

    private void refreshModelRow() {
        AiProvider provider = activeProvider;
        if (provider == null) {
            setRowAvailable(modelRow, false);
            modelRow.setRowSubtitle(getString(R.string.ai_settings_model_no_provider));
            return;
        }
        if (provider instanceof LocalAiProvider) {
            setRowAvailable(modelRow, false);
            modelRow.setRowSubtitle(installedModel == null
                    ? getString(R.string.ai_settings_model_unavailable)
                    : installedModel.getDisplayName());
            return;
        }
        boolean selectable = provider.getCapabilities().supportsModelSelection()
                && !provider.getModels().isEmpty();
        setRowAvailable(modelRow, selectable);
        if (!selectable) {
            boolean emptyLiveCatalog = provider instanceof GeminiProvider
                    && ((GeminiProvider) provider).hasLiveModelList()
                    && provider.getModels().isEmpty();
            modelRow.setRowSubtitle(getString(emptyLiveCatalog
                    ? R.string.ai_settings_refresh_models_no_compatible
                    : R.string.ai_settings_model_unavailable));
            return;
        }
        String modelId = settings.aiModelId();
        if (modelId.isEmpty()) {
            String defaultId = provider.getDefaultModelId();
            modelRow.setRowSubtitle(defaultId == null
                    ? getString(R.string.ai_config_model_default)
                    : getString(R.string.ai_settings_model_default_format,
                    modelDisplayName(provider, defaultId)));
            return;
        }
        AiModel saved = findModel(provider, modelId);
        if (saved != null) {
            modelRow.setRowSubtitle(saved.getDisplayName());
        } else if (provider.supportsModelRefresh()) {
            // The saved id is not in the catalog this provider reports. Say so
            // instead of presenting it as a working selection; the picker keeps
            // the saved value visible until the user chooses something else.
            modelRow.setRowSubtitle(
                    getString(R.string.ai_settings_model_stale_format, modelId));
        } else {
            modelRow.setRowSubtitle(modelId);
        }
    }

    @Nullable
    private static AiModel findModel(@NonNull AiProvider provider, @Nullable String modelId) {
        if (modelId == null || modelId.isEmpty()) {
            return null;
        }
        for (AiModel model : provider.getModels()) {
            if (model.getId().equals(modelId)) {
                return model;
            }
        }
        return null;
    }

    private void refreshPerformanceRow() {
        AiProvider provider = activeProvider;
        boolean supported = provider != null
                && provider.getCapabilities().supportsPerformanceLevels();
        setRowAvailable(performanceRow, supported);
        if (!supported) {
            performanceRow.setRowSubtitle(
                    getString(R.string.ai_settings_performance_unsupported));
        } else {
            performanceRow.setRowSubtitle(
                    performanceLabel(settings.aiDefaultPerformance()));
        }
    }

    private void refreshImportRow() {
        boolean local = activeProvider == null || activeProvider instanceof LocalAiProvider;
        importRow.setVisibility(local ? View.VISIBLE : View.GONE);
    }

    private void setRowAvailable(@NonNull SettingsRowView row, boolean available) {
        row.setEnabled(available);
        row.setAlpha(available ? 1f : 0.6f);
    }

    @NonNull
    private String modelDisplayName(@NonNull AiProvider provider, @NonNull String modelId) {
        for (AiModel model : provider.getModels()) {
            if (model.getId().equals(modelId)) {
                return model.getDisplayName();
            }
        }
        return modelId;
    }

    private void showModelPicker() {
        AiProvider provider = activeProvider;
        if (provider == null
                || !provider.getCapabilities().supportsModelSelection()) {
            return;
        }
        List<AiModel> models = provider.getModels();
        if (models.isEmpty()) {
            // A successful refresh can legitimately return no compatible model;
            // say that instead of opening an empty dialog.
            showToast(R.string.ai_settings_refresh_models_no_compatible);
            return;
        }
        String selectedId = settings.aiModelId();
        boolean staleSelected = !selectedId.isEmpty()
                && findModel(provider, selectedId) == null
                && provider.supportsModelRefresh();
        int offset = staleSelected ? 1 : 0;
        CharSequence[] labels = new CharSequence[models.size() + 1 + offset];
        String defaultId = provider.getDefaultModelId();
        labels[0] = defaultId == null
                ? getString(R.string.ai_config_model_default)
                : getString(R.string.ai_settings_model_default_format,
                modelDisplayName(provider, defaultId));
        if (staleSelected) {
            labels[1] = getString(R.string.ai_settings_model_stale_entry_format, selectedId);
        }
        int checked = staleSelected ? 1 : 0;
        for (int i = 0; i < models.size(); i++) {
            AiModel model = models.get(i);
            labels[i + 1 + offset] = model.getDisplayName();
            if (model.getId().equals(selectedId)) {
                checked = i + 1 + offset;
            }
        }
        new AlertDialog.Builder(requireContext())
                .setTitle(R.string.ai_settings_model_picker_title)
                .setSingleChoiceItems(labels, checked, (dialog, which) -> {
                    if (which == 0) {
                        settings.aiModelId(AppSettings.AI_MODEL_NONE);
                    } else if (staleSelected && which == 1) {
                        // Keep the saved id: the user re-selected the value that
                        // is already stored, so nothing changes.
                        dialog.dismiss();
                        return;
                    } else {
                        settings.aiModelId(models.get(which - 1 - offset).getId());
                    }
                    dialog.dismiss();
                    refreshAvailability();
                })
                .show();
    }

    private void showPerformancePicker() {
        AiPerformanceLevel[] levels = AiPerformanceLevel.values();
        CharSequence[] labels = new CharSequence[levels.length];
        AiPerformanceLevel selected = settings.aiDefaultPerformance();
        int checked = 0;
        for (int i = 0; i < levels.length; i++) {
            labels[i] = getString(R.string.ai_settings_performance_value_format,
                    performanceLabel(levels[i]), performanceDescription(levels[i]));
            if (levels[i] == selected) {
                checked = i;
            }
        }
        new AlertDialog.Builder(requireContext())
                .setTitle(R.string.ai_settings_performance_picker_title)
                .setSingleChoiceItems(labels, checked, (dialog, which) -> {
                    settings.aiDefaultPerformance(levels[which]);
                    dialog.dismiss();
                    refreshAvailability();
                })
                .show();
    }

    @NonNull
    private String performanceLabel(@NonNull AiPerformanceLevel level) {
        switch (level) {
            case FAST:
                return getString(R.string.ai_settings_perf_fast);
            case DEEP:
                return getString(R.string.ai_settings_perf_deep);
            case BALANCED:
            default:
                return getString(R.string.ai_settings_perf_balanced);
        }
    }

    @NonNull
    private String performanceDescription(@NonNull AiPerformanceLevel level) {
        switch (level) {
            case FAST:
                return getString(R.string.ai_settings_perf_fast_desc);
            case DEEP:
                return getString(R.string.ai_settings_perf_deep_desc);
            case BALANCED:
            default:
                return getString(R.string.ai_settings_perf_balanced_desc);
        }
    }

    private void showApiKeyDialog() {
        AiProvider provider = activeProvider;
        AiCredentialStore store = credentialStore();
        if (provider == null || store == null || !provider.requiresCredential()) {
            return;
        }
        View content = LayoutInflater.from(requireContext())
                .inflate(R.layout.dialog_ai_api_key, null, false);
        EditText input = content.findViewById(R.id.ai_api_key_input);
        AlertDialog dialog = new AlertDialog.Builder(requireContext())
                .setTitle(getString(R.string.ai_settings_api_key_dialog_title,
                        provider.getDisplayName()))
                .setView(content)
                .setPositiveButton(R.string.ai_settings_api_key_save, null)
                .setNegativeButton(android.R.string.cancel, null)
                .setNeutralButton(R.string.ai_settings_api_key_remove, null)
                .create();
        dialog.setOnShowListener(ignored -> {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
                String value = input.getText().toString().trim();
                if (value.isEmpty()) {
                    showToast(R.string.ai_settings_api_key_empty);
                    return;
                }
                dialog.dismiss();
                saveCredential(store, provider.getId(), value);
            });
            Button remove = dialog.getButton(AlertDialog.BUTTON_NEUTRAL);
            boolean stored = store.has(provider.getId());
            remove.setVisibility(stored ? View.VISIBLE : View.GONE);
            remove.setOnClickListener(v -> {
                dialog.dismiss();
                confirmRemoveCredential(store, provider.getId());
            });
        });
        dialog.show();
    }

    private void saveCredential(@NonNull AiCredentialStore store,
                                @NonNull String providerId,
                                @NonNull String value) {
        credentialExecutor.execute(() -> {
            boolean saved;
            try {
                store.save(providerId, value);
                saved = true;
            } catch (AiCredentialException | RuntimeException failure) {
                // The failure is reported through a fixed, secret-free toast; the
                // credential value itself must never reach UI text or logs.
                saved = false;
            }
            boolean result = saved;
            mainHandler.post(() -> {
                if (!isAdded()) {
                    return;
                }
                showToast(result ? R.string.ai_settings_api_key_saved_toast
                        : R.string.ai_settings_api_key_failed);
                refreshAvailability();
            });
        });
    }

    private void confirmRemoveCredential(@NonNull AiCredentialStore store,
                                         @NonNull String providerId) {
        new AlertDialog.Builder(requireContext())
                .setTitle(R.string.ai_settings_api_key_remove_title)
                .setMessage(R.string.ai_settings_api_key_remove_message)
                .setPositiveButton(R.string.confirm_remove_action, (dialog, which) ->
                        credentialExecutor.execute(() -> {
                            store.clear(providerId);
                            mainHandler.post(() -> {
                                if (!isAdded()) {
                                    return;
                                }
                                showToast(R.string.ai_settings_api_key_removed_toast);
                                refreshAvailability();
                            });
                        }))
                .setNegativeButton(R.string.confirm_cancel, null)
                .show();
    }

    @Nullable
    private AiCredentialStore credentialStore() {
        Application application = requireActivity().getApplication();
        return application instanceof NxCodeApplication
                ? ((NxCodeApplication) application).getAiCredentialStore() : null;
    }

    @NonNull
    private String statusText(@NonNull AiAvailability availability) {
        switch (availability.getState()) {
            case READY:
                return getString(R.string.ai_settings_status_ready,
                        displayName(availability));
            case PROVIDER_UNAVAILABLE:
                return getString(R.string.ai_settings_status_provider_unavailable,
                        displayName(availability));
            case PROVIDER_NOT_FOUND:
                return getString(R.string.ai_settings_status_provider_missing);
            case PROVIDER_NOT_SELECTED:
                return getString(R.string.ai_settings_status_provider_not_selected);
            case NO_PROVIDERS:
                return getString(R.string.ai_settings_status_no_provider);
            case DISABLED:
            default:
                return getString(R.string.ai_settings_status_off);
        }
    }

    @NonNull
    private String providerText(@NonNull AiAvailability availability) {
        switch (availability.getState()) {
            case READY:
                return getString(R.string.ai_settings_provider_ready_format,
                        displayName(availability));
            case PROVIDER_UNAVAILABLE:
                return getString(R.string.ai_settings_provider_unavailable_format,
                        displayName(availability));
            case PROVIDER_NOT_FOUND:
                return getString(R.string.ai_settings_provider_missing_saved);
            case PROVIDER_NOT_SELECTED:
                return getString(R.string.ai_settings_provider_none_selected);
            case NO_PROVIDERS:
            case DISABLED:
            default:
                return getString(R.string.ai_settings_provider_none);
        }
    }

    @NonNull
    private String displayName(@NonNull AiAvailability availability) {
        AiProvider provider = availability.getProvider();
        return provider == null ? availability.getSelectedProviderId()
                : provider.getDisplayName();
    }

    private void showProviderPicker() {
        List<AiProvider> providers = providerRegistry.getProviders();
        if (providers.isEmpty()) {
            new AlertDialog.Builder(requireContext())
                    .setTitle(R.string.ai_settings_provider_none)
                    .setMessage(R.string.ai_settings_no_provider_message)
                    .setPositiveButton(android.R.string.ok, null)
                    .show();
            return;
        }
        CharSequence[] labels = new CharSequence[providers.size()];
        for (int i = 0; i < providers.size(); i++) {
            AiProvider provider = providers.get(i);
            if (provider.isAvailable()) {
                labels[i] = provider.getDisplayName();
            } else if (provider.requiresCredential()) {
                labels[i] = getString(R.string.ai_config_provider_requires_key,
                        provider.getDisplayName());
            } else {
                labels[i] = getString(R.string.ai_settings_provider_unavailable_format,
                        provider.getDisplayName());
            }
        }
        new AlertDialog.Builder(requireContext())
                .setTitle(R.string.ai_settings_provider_picker_title)
                .setItems(labels, (dialog, which) -> {
                    AiProvider provider = providers.get(which);
                    // A provider may be chosen before its key (or local model) exists so
                    // the user can finish configuring it on this screen. The row and
                    // status stay explicit that requests cannot run yet.
                    settings.aiProviderId(provider.getId());
                    settings.aiModelId(AppSettings.AI_MODEL_NONE);
                    refreshAvailability();
                    if (!provider.isAvailable()) {
                        showToast(provider.requiresCredential()
                                ? R.string.ai_settings_provider_unavailable_toast
                                : R.string.ai_settings_provider_local_unavailable_toast);
                    }
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    @Override
    public void onDestroy() {
        credentialExecutor.shutdownNow();
        modelExecutor.shutdownNow();
        super.onDestroy();
    }
}

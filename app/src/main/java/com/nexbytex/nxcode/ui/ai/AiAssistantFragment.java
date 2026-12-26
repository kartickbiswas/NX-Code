package com.nexbytex.nxcode.ui.ai;

import android.app.Activity;
import android.app.Application;
import android.content.ClipData;
import android.content.ContentResolver;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.OpenableColumns;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResult;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.widget.PopupMenu;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;
import androidx.recyclerview.widget.RecyclerView;

import com.nexbytex.nxcode.NavArgs;
import com.nexbytex.nxcode.NxCodeApplication;
import com.nexbytex.nxcode.R;
import com.nexbytex.nxcode.ai.AiModel;
import com.nexbytex.nxcode.ai.AiPerformanceLevel;
import com.nexbytex.nxcode.ai.AiProvider;
import com.nexbytex.nxcode.ai.AiProviderRegistry;
import com.nexbytex.nxcode.ai.AiToolPermission;
import com.nexbytex.nxcode.ai.agent.tools.InspectOpenFileTool;
import com.nexbytex.nxcode.ai.agent.tools.ReadWorkspaceFileTool;
import com.nexbytex.nxcode.ai.agent.tools.WorkspaceInfoTool;
import com.nexbytex.nxcode.ai.context.AiAutoContext;
import com.nexbytex.nxcode.ai.context.AiContextAttachment;
import com.nexbytex.nxcode.ai.context.AiContextAttachments;
import com.nexbytex.nxcode.ai.context.AiContextFileTypes;
import com.nexbytex.nxcode.ai.context.AiContextPaths;
import com.nexbytex.nxcode.ai.context.DocumentContextSource;
import com.nexbytex.nxcode.ai.context.DocumentReadResult;
import com.nexbytex.nxcode.ai.context.DocumentRef;
import com.nexbytex.nxcode.ai.context.DocumentTextReader;
import com.nexbytex.nxcode.ai.context.OpenFileContextSource;
import com.nexbytex.nxcode.ai.context.ProjectPathContextSource;
import com.nexbytex.nxcode.ai.context.SelectedCodeContextSource;
import com.nexbytex.nxcode.ai.context.SensitiveFileNames;
import com.nexbytex.nxcode.ai.context.TerminalOutputContextSource;
import com.nexbytex.nxcode.ai.context.WorkspaceFileContextSource;
import com.nexbytex.nxcode.data.AppSettings;
import com.nexbytex.nxcode.data.model.WorkspaceRecord;
import com.nexbytex.nxcode.data.storage.WorkspaceStorage;
import com.nexbytex.nxcode.editor.EditorLanguage;
import com.nexbytex.nxcode.terminal.PtySession;
import com.nexbytex.nxcode.terminal.TerminalService;
import com.nexbytex.nxcode.ui.editor.CodeEditorFragment;
import com.nexbytex.nxcode.ui.editor.EditorDocument;
import com.nexbytex.nxcode.ui.home.HomeUiState;
import com.nexbytex.nxcode.ui.home.HomeViewModel;
import com.nexbytex.nxcode.ui.ide.IdeWorkspaceFragment;
import com.nexbytex.nxcode.ui.settings.SettingsRowView;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The single AI IDE destination with two internal modes: Chat and Agent.
 * Chat streams a provider reply; Agent runs one bounded model turn and exposes
 * only explicitly invoked, permission-gated read-only workspace tools.
 */
public class AiAssistantFragment extends Fragment {

    private static final int MENU_ATTACH_FILES = 5;
    private static final int MENU_CONTEXT_EDITOR = 1;
    private static final int MENU_CONTEXT_SELECTION = 2;
    private static final int MENU_CONTEXT_FILES = 3;
    private static final int MENU_CONTEXT_TERMINAL = 4;

    /** Bound on a single picker batch; keeps the chip row and prompt small. */
    private static final int MAX_DOCUMENTS_PER_PICK = 5;
    /** Total snapshot budget across document attachments (assembly cap is 20,000). */
    private static final int MAX_ATTACHED_DOCUMENT_CHARS = 16_000;

    private AiViewModel viewModel;
    private ChatMessageAdapter chatAdapter;
    private AgentActivityAdapter activityAdapter;

    private View chatContainer;
    private View chatEmpty;
    private RecyclerView chatList;
    private View agentContainer;
    private View agentEmpty;
    private View agentActive;
    private TextView modeChat;
    private TextView modeAgent;
    private TextView agentTaskTitle;
    private TextView agentStatus;
    private View agentResponseScroll;
    private TextView agentResponse;
    private View agentToolsPanel;
    private Button toolReadFile;
    private Button toolWorkspaceInfo;
    private Button toolInspect;
    private TextView toolOutput;
    private View commandBlock;
    private TextView agentCommand;
    private View confirmationBlock;
    private TextView confirmationFile;
    private TextView confirmationChanges;
    private View stopButton;
    private View chatStopButton;
    private View sendButton;
    private LinearLayout contextChips;
    private View errorBar;
    private TextView errorText;
    private TextView activeConfig;
    private EditText input;
    private View attachButton;

    private List<String> renderedChips = new ArrayList<>();

    @Nullable
    private AlertDialog approvalDialog;
    private long approvalDialogToken;

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    @Nullable
    private ExecutorService documentReader;

    private final ActivityResultLauncher<Intent> documentPicker =
            registerForActivityResult(new ActivityResultContracts.StartActivityForResult(),
                    this::onDocumentsPicked);

    @Nullable
    private String dialogProviderId;
    @Nullable
    private AiProvider dialogProvider;
    @Nullable
    private String dialogModelId;
    @Nullable
    private AiPerformanceLevel dialogPerformance;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_ai_assistant, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        chatContainer = view.findViewById(R.id.ai_chat_container);
        chatEmpty = view.findViewById(R.id.ai_chat_empty);
        chatList = view.findViewById(R.id.ai_chat_list);
        agentContainer = view.findViewById(R.id.ai_agent_container);
        agentEmpty = view.findViewById(R.id.ai_agent_empty);
        agentActive = view.findViewById(R.id.ai_agent_active);
        modeChat = view.findViewById(R.id.ai_mode_chat);
        modeAgent = view.findViewById(R.id.ai_mode_agent);
        agentTaskTitle = view.findViewById(R.id.ai_agent_task_title);
        agentStatus = view.findViewById(R.id.ai_agent_status);
        agentResponseScroll = view.findViewById(R.id.ai_agent_response_scroll);
        agentResponse = view.findViewById(R.id.ai_agent_response);
        agentToolsPanel = view.findViewById(R.id.ai_agent_tools);
        toolReadFile = view.findViewById(R.id.ai_agent_tool_read_file);
        toolWorkspaceInfo = view.findViewById(R.id.ai_agent_tool_workspace_info);
        toolInspect = view.findViewById(R.id.ai_agent_tool_inspect);
        toolOutput = view.findViewById(R.id.ai_agent_tool_output);
        commandBlock = view.findViewById(R.id.ai_agent_command_block);
        agentCommand = view.findViewById(R.id.ai_agent_command);
        confirmationBlock = view.findViewById(R.id.ai_agent_confirmation);
        confirmationFile = view.findViewById(R.id.ai_confirmation_file);
        confirmationChanges = view.findViewById(R.id.ai_confirmation_changes);
        stopButton = view.findViewById(R.id.ai_agent_stop);
        chatStopButton = view.findViewById(R.id.ai_chat_stop);
        sendButton = view.findViewById(R.id.ai_send);
        contextChips = view.findViewById(R.id.ai_context_chips);
        // A recreated view starts with only the static label; force a chip rebuild.
        renderedChips = new ArrayList<>();
        errorBar = view.findViewById(R.id.ai_error_bar);
        errorText = view.findViewById(R.id.ai_error_text);
        activeConfig = view.findViewById(R.id.ai_active_config);
        input = view.findViewById(R.id.ai_input);
        attachButton = view.findViewById(R.id.ai_attach);
        documentReader = Executors.newSingleThreadExecutor(runnable -> {
            Thread thread = new Thread(runnable, "nx-ai-document-reader");
            thread.setDaemon(true);
            return thread;
        });

        chatAdapter = new ChatMessageAdapter();
        chatList.setAdapter(chatAdapter);
        activityAdapter = new AgentActivityAdapter();
        RecyclerView activityList = view.findViewById(R.id.ai_agent_activities);
        activityList.setAdapter(activityAdapter);

        viewModel = new ViewModelProvider(this).get(AiViewModel.class);
        viewModel.initialize(workspaceId(), resolveWorkspaceName());
        viewModel.getState().observe(getViewLifecycleOwner(), this::render);
        viewModel.getConfigSavedEvent().observe(getViewLifecycleOwner(), saved -> {
            if (!Boolean.TRUE.equals(saved)) {
                return;
            }
            viewModel.clearConfigSavedEvent();
            Toast.makeText(requireContext(), R.string.ai_config_saved,
                    Toast.LENGTH_SHORT).show();
        });
        viewModel.getContextNoticeEvent().observe(getViewLifecycleOwner(), notice -> {
            if (notice == null) {
                return;
            }
            viewModel.clearContextNotice();
            Toast.makeText(requireContext(), notice, Toast.LENGTH_LONG).show();
        });
        activeConfig.setOnClickListener(v -> showWorkspaceAiDialog());

        modeChat.setOnClickListener(v -> viewModel.setMode(AiMode.CHAT));
        modeAgent.setOnClickListener(v -> viewModel.setMode(AiMode.AGENT));

        int[] suggestions = {
                R.id.ai_suggest_explain_project,
                R.id.ai_suggest_find_bug,
                R.id.ai_suggest_explain_selected,
                R.id.ai_suggest_help_feature,
                R.id.ai_task_fix_bug,
                R.id.ai_task_create_component,
                R.id.ai_task_refactor,
                R.id.ai_task_run_tests,
                R.id.ai_task_analyze_error
        };
        for (int id : suggestions) {
            View suggestion = view.findViewById(id);
            suggestion.setOnClickListener(this::applySuggestion);
        }

        sendButton.setOnClickListener(v -> submit());
        chatStopButton.setOnClickListener(v -> viewModel.stopChat());
        attachButton.setOnClickListener(this::showContextMenu);
        view.findViewById(R.id.ai_error_dismiss)
                .setOnClickListener(v -> viewModel.clearError());
        view.findViewById(R.id.ai_agent_stop).setOnClickListener(v -> viewModel.stopAgent());
        view.findViewById(R.id.ai_agent_view_terminal).setOnClickListener(v -> openTool(
                IdeWorkspaceFragment.TAG_TERMINAL));
        toolReadFile.setOnClickListener(v -> showReadFileDialog());
        toolWorkspaceInfo.setOnClickListener(v ->
                viewModel.runAgentTool(WorkspaceInfoTool.ID, null));
        toolInspect.setOnClickListener(v ->
                viewModel.runAgentTool(InspectOpenFileTool.ID, null));

        view.findViewById(R.id.ai_confirmation_review).setOnClickListener(v ->
                Toast.makeText(requireContext(), R.string.toast_feature_later,
                        Toast.LENGTH_SHORT).show());
        view.findViewById(R.id.ai_confirmation_reject).setOnClickListener(v -> {
            viewModel.resolveConfirmation(false);
            Toast.makeText(requireContext(), R.string.ai_confirmation_rejected,
                    Toast.LENGTH_SHORT).show();
        });
        view.findViewById(R.id.ai_confirmation_apply).setOnClickListener(v -> {
            viewModel.resolveConfirmation(true);
            Toast.makeText(requireContext(), R.string.ai_confirmation_applied,
                    Toast.LENGTH_SHORT).show();
        });

        input.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(@NonNull Editable s) {
                viewModel.setInput(s.toString());
            }
        });
        input.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEND) {
                submit();
                return true;
            }
            return false;
        });
    }

    @Override
    public void onResume() {
        super.onResume();
        if (viewModel != null) {
            // AI settings may have changed while this retained panel was hidden.
            viewModel.refreshPreferences();
        }
        updateScreenVisibility();
    }

    @Override
    public void onPause() {
        if (viewModel != null) {
            viewModel.setScreenVisible(false);
        }
        super.onPause();
    }

    @Override
    public void onHiddenChanged(boolean hidden) {
        super.onHiddenChanged(hidden);
        updateScreenVisibility();
    }

    /**
     * Hidden panels stay resumed, so visibility combines the shell's show/hide
     * transaction with this fragment's own lifecycle. Seeing the panel also clears
     * an alert the user no longer needs.
     */
    private void updateScreenVisibility() {
        boolean visible = isResumed() && !isHidden() && viewModel != null;
        if (viewModel != null) {
            viewModel.setScreenVisible(visible);
        }
        if (visible) {
            Application application = requireActivity().getApplication();
            if (application instanceof NxCodeApplication) {
                ((NxCodeApplication) application).getAiNotifications().cancelAll();
            }
        }
    }

    @Override
    public void onDestroyView() {
        if (viewModel != null) {
            viewModel.setScreenVisible(false);
        }
        if (documentReader != null) {
            documentReader.shutdownNow();
            documentReader = null;
        }
        if (approvalDialog != null) {
            AlertDialog dialog = approvalDialog;
            approvalDialog = null;
            dialog.dismiss();
        }
        if (viewModel != null) {
            // A read cancelled by rotation must not leave the panel stuck busy.
            viewModel.setAttachmentBusy(false);
        }
        attachButton = null;
        super.onDestroyView();
    }

    private void submit() {
        AiUiState state = viewModel.getState().getValue();
        String text = input.getText().toString();
        List<AiContextAttachment> automatic = automaticContext();
        if (state != null && state.getMode() == AiMode.AGENT) {
            // The open document is also exposed to the inspect tool; automatic
            // context follows the same saved preferences as chat.
            viewModel.submitAgentTask(text, selectedDocument(), automatic);
        } else {
            viewModel.submitChat(text, automatic);
        }
    }

    /**
     * Context the saved preferences add to every message. The sources are
     * constructed only — nothing is read here — so the main thread never
     * touches storage; assembly happens on the existing background runner.
     */
    @NonNull
    private List<AiContextAttachment> automaticContext() {
        String workspaceId = workspaceId();
        if (workspaceId.isEmpty()) {
            return Collections.emptyList();
        }
        AppSettings settings = AppSettings.persisted(requireContext());
        List<AiContextAttachment> automatic = new ArrayList<>();
        if (settings.aiIncludeOpenFile()) {
            EditorDocument document = selectedDocument();
            if (document != null
                    && (document.getWorkspaceId().isEmpty()
                    || document.getWorkspaceId().equals(workspaceId))) {
                String relativePath = relativePathFor(document);
                automatic.add(new AiContextAttachment(
                        AiContextAttachment.Kind.OPEN_FILE, relativePath,
                        new OpenFileContextSource(workspaceId, document, relativePath,
                                languageOf(document.getFileName()), true)));
            }
        }
        if (settings.aiIncludeProjectFiles()) {
            WorkspaceRecord record = workspaceRecord();
            WorkspaceStorage storage = storage();
            if (record != null && storage != null && !rootUriOf(record).isEmpty()) {
                for (String path : AiAutoContext.sanitizePaths(
                        settings.aiProjectContextFiles(workspaceId))) {
                    automatic.add(new AiContextAttachment(
                            AiContextAttachment.Kind.PROJECT_FILES, path,
                            new ProjectPathContextSource(workspaceId, storage,
                                    rootUriOf(record), path)));
                }
            }
        }
        return automatic;
    }

    private void applySuggestion(@NonNull View v) {
        if (v instanceof TextView) {
            CharSequence text = ((TextView) v).getText();
            if (!TextUtils.isEmpty(text)) {
                viewModel.setInput(text.toString());
            }
        }
    }

    private void showContextMenu(@NonNull View anchor) {
        PopupMenu popup = new PopupMenu(requireContext(), anchor);
        popup.getMenu().add(Menu.NONE, MENU_ATTACH_FILES, 0, R.string.ai_attach_files);
        popup.getMenu().add(Menu.NONE, MENU_CONTEXT_EDITOR, 1, R.string.ai_context_editor);
        popup.getMenu().add(Menu.NONE, MENU_CONTEXT_SELECTION, 2, R.string.ai_context_selection);
        popup.getMenu().add(Menu.NONE, MENU_CONTEXT_FILES, 3, R.string.ai_context_files);
        popup.getMenu().add(Menu.NONE, MENU_CONTEXT_TERMINAL, 4, R.string.ai_context_terminal);
        popup.setOnMenuItemClickListener(item -> {
            switch (item.getItemId()) {
                case MENU_ATTACH_FILES:
                    launchDocumentPicker();
                    return true;
                case MENU_CONTEXT_EDITOR:
                    addOpenFileContext();
                    return true;
                case MENU_CONTEXT_SELECTION:
                    addSelectionContext();
                    return true;
                case MENU_CONTEXT_FILES:
                    showProjectFilePicker();
                    return true;
                case MENU_CONTEXT_TERMINAL:
                    addTerminalContext();
                    return true;
                default:
                    return false;
            }
        });
        popup.show();
    }

    // ---------------------------------------------------------- document picker

    /**
     * Opens the Android system document picker. The picker grants a temporary
     * read permission for the returned URIs; NX Code reads a bounded text
     * snapshot immediately and never keeps a persistable grant.
     */
    private void launchDocumentPicker() {
        if (!isAdded() || rejectWhenBusy()) {
            return;
        }
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE)
                .setType("*/*")
                .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        try {
            documentPicker.launch(intent);
        } catch (RuntimeException unavailable) {
            showToast(R.string.ai_attach_no_picker);
        }
    }

    private void onDocumentsPicked(@Nullable ActivityResult result) {
        if (!isAdded() || result == null || result.getResultCode() != Activity.RESULT_OK) {
            return;
        }
        Intent data = result.getData();
        if (data == null || rejectWhenBusy()) {
            return;
        }

        List<String> uris = new ArrayList<>();
        ClipData clip = data.getClipData();
        if (clip != null) {
            for (int i = 0; i < clip.getItemCount(); i++) {
                Uri uri = clip.getItemAt(i).getUri();
                if (uri != null && !uris.contains(uri.toString())) {
                    uris.add(uri.toString());
                }
            }
        } else if (data.getData() != null) {
            uris.add(data.getData().toString());
        }
        if (uris.isEmpty()) {
            return;
        }
        if (uris.size() > MAX_DOCUMENTS_PER_PICK) {
            uris = new ArrayList<>(uris.subList(0, MAX_DOCUMENTS_PER_PICK));
            Toast.makeText(requireContext(),
                    getString(R.string.ai_attach_too_many, MAX_DOCUMENTS_PER_PICK),
                    Toast.LENGTH_SHORT).show();
        }

        ContentResolver resolver =
                requireContext().getApplicationContext().getContentResolver();
        List<DocumentRef> accepted = new ArrayList<>();
        for (String value : uris) {
            DocumentRef ref = resolveDocument(resolver, Uri.parse(value));
            if (ref.isImage()) {
                showSkipped(ref.getDisplayName(), getString(R.string.ai_attach_reason_image));
            } else if (ref.isPdf()) {
                showSkipped(ref.getDisplayName(), getString(R.string.ai_attach_reason_pdf));
            } else if (SensitiveFileNames.isSensitive(ref.getDisplayName())) {
                showSkipped(ref.getDisplayName(),
                        getString(R.string.ai_attach_reason_sensitive));
            } else {
                accepted.add(ref);
            }
        }
        if (accepted.isEmpty()) {
            return;
        }

        ExecutorService executor = documentReader;
        if (executor == null) {
            return;
        }
        viewModel.setAttachmentBusy(true);
        Toast.makeText(requireContext(), R.string.ai_attach_reading,
                Toast.LENGTH_SHORT).show();
        executor.execute(() -> {
            DocumentTextReader reader = DocumentTextReader.forContentResolver(resolver);
            List<IngestedDocument> ingested = new ArrayList<>(accepted.size());
            for (DocumentRef ref : accepted) {
                DocumentReadResult read;
                try {
                    read = reader.read(ref);
                } catch (RuntimeException failure) {
                    // A misbehaving provider must not strand the UI in "reading".
                    read = DocumentReadResult.unreadable();
                }
                ingested.add(new IngestedDocument(ref, read));
            }
            mainHandler.post(() -> applyIngestedDocuments(ingested));
        });
    }

    /**
     * Reads only provider metadata. Display name and size are advisory; the
     * byte reader validates the actual content and enforces the real limits.
     */
    @NonNull
    private static DocumentRef resolveDocument(@NonNull ContentResolver resolver,
                                               @NonNull Uri uri) {
        String name = null;
        long size = -1L;
        try (Cursor cursor = resolver.query(uri,
                new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE},
                null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                int nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                int sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE);
                if (nameIndex >= 0 && !cursor.isNull(nameIndex)) {
                    name = cursor.getString(nameIndex);
                }
                if (sizeIndex >= 0 && !cursor.isNull(sizeIndex)) {
                    size = cursor.getLong(sizeIndex);
                }
            }
        } catch (RuntimeException ignored) {
            // Metadata is optional; the content read still decides inclusion.
        }
        if (name == null || name.trim().isEmpty()) {
            String segment = uri.getLastPathSegment();
            name = segment == null || segment.trim().isEmpty() ? "document" : segment;
        }
        String mimeType;
        try {
            mimeType = resolver.getType(uri);
        } catch (RuntimeException ignored) {
            mimeType = null;
        }
        return new DocumentRef(uri.toString(), name, mimeType, size);
    }

    /**
     * Adds only successfully read snapshots. Anything rejected here is reported
     * by name and reason, so a chip never implies content that was not read.
     */
    private void applyIngestedDocuments(@NonNull List<IngestedDocument> ingested) {
        AiViewModel model = viewModel;
        if (model == null) {
            return;
        }
        AiUiState state = model.getState().getValue();
        model.setAttachmentBusy(false);
        if (!isAdded() || state == null) {
            return;
        }
        if (state.isGenerating()) {
            showToast(R.string.ai_context_busy);
            return;
        }

        int documentChars = attachedDocumentChars(state.getAttachments());
        int added = 0;
        AiContextAttachment last = null;
        String lastDetail = "";
        for (IngestedDocument item : ingested) {
            DocumentReadResult result = item.result;
            if (!result.isOk()) {
                showSkipped(item.ref.getDisplayName(), reasonFor(result.getStatus()));
                continue;
            }
            String text = result.getText() == null ? "" : result.getText();
            if (text.trim().isEmpty()) {
                showSkipped(item.ref.getDisplayName(), getString(R.string.ai_attach_reason_empty));
                continue;
            }
            if (documentChars + text.length() > MAX_ATTACHED_DOCUMENT_CHARS) {
                showSkipped(item.ref.getDisplayName(), getString(
                        R.string.ai_attach_batch_limit, MAX_ATTACHED_DOCUMENT_CHARS));
                continue;
            }
            documentChars += text.length();
            String detail = detailFor(item.ref);
            String label = item.ref.hasKnownSize()
                    ? getString(R.string.ai_attach_document_label,
                    item.ref.getDisplayName(), formatBytes(item.ref.getSizeBytes()))
                    : item.ref.getDisplayName();
            DocumentContextSource source = new DocumentContextSource(
                    item.ref.getUri(), item.ref.getDisplayName(), detail, text);
            last = new AiContextAttachment(AiContextAttachment.Kind.DOCUMENT, label, source);
            lastDetail = detail;
            model.addAttachment(last);
            added++;
        }

        if (added == 1 && last != null) {
            Toast.makeText(requireContext(),
                    getString(R.string.ai_attach_added_detail, last.getLabel(), lastDetail),
                    Toast.LENGTH_SHORT).show();
        } else if (added > 1) {
            Toast.makeText(requireContext(),
                    getString(R.string.ai_context_files_added, added),
                    Toast.LENGTH_SHORT).show();
        }
    }

    @NonNull
    private String reasonFor(@NonNull DocumentReadResult.Status status) {
        switch (status) {
            case EMPTY:
                return getString(R.string.ai_attach_reason_empty);
            case TOO_LARGE:
                return getString(R.string.ai_attach_reason_too_large,
                        DocumentTextReader.DEFAULT_MAX_CHARS);
            case BINARY:
                return getString(R.string.ai_attach_reason_binary);
            case UNSUPPORTED_ENCODING:
                return getString(R.string.ai_attach_reason_encoding);
            case NO_PERMISSION:
                return getString(R.string.ai_attach_reason_no_permission);
            case MISSING:
                return getString(R.string.ai_attach_reason_missing);
            case EXCLUDED:
                return getString(R.string.ai_attach_reason_sensitive);
            case UNREADABLE:
            case OK:
            default:
                return getString(R.string.ai_attach_reason_unreadable);
        }
    }

    private void showSkipped(@NonNull String name, @NonNull String reason) {
        if (!isAdded()) {
            return;
        }
        Toast.makeText(requireContext(),
                getString(R.string.ai_attach_skipped, name, reason),
                Toast.LENGTH_LONG).show();
    }

    /** MIME type when the provider knows it, otherwise the extension. */
    @NonNull
    private static String detailFor(@NonNull DocumentRef ref) {
        String type = ref.getMimeType();
        if (type == null || type.trim().isEmpty()
                || "application/octet-stream".equalsIgnoreCase(type.trim())) {
            String extension = AiContextFileTypes.extensionOf(ref.getDisplayName());
            type = extension == null
                    ? "text" : extension.toUpperCase(Locale.ROOT);
        }
        return ref.hasKnownSize()
                ? type + ", " + formatBytes(ref.getSizeBytes())
                : type;
    }

    @NonNull
    private static String formatBytes(long bytes) {
        if (bytes < 1024L) {
            return bytes + " B";
        }
        double kilobytes = bytes / 1024.0;
        if (kilobytes < 1024.0) {
            return String.format(Locale.ROOT, "%.1f KB", kilobytes);
        }
        return String.format(Locale.ROOT, "%.1f MB", kilobytes / 1024.0);
    }

    private static int attachedDocumentChars(
            @NonNull List<AiContextAttachment> attachments) {
        int total = 0;
        for (AiContextAttachment attachment : attachments) {
            if (attachment.getSource() instanceof DocumentContextSource) {
                total += ((DocumentContextSource) attachment.getSource()).getTextLength();
            }
        }
        return total;
    }

    // ------------------------------------------------------------ context actions

    /**
     * Attaches the editor's current in-memory document (unsaved edits included).
     * The source reads live at send time, so typing after attaching is not lost.
     */
    private void addOpenFileContext() {
        if (rejectWhenBusy()) {
            return;
        }
        String workspaceId = workspaceId();
        if (workspaceId.isEmpty()) {
            showToast(R.string.ai_context_workspace_missing);
            return;
        }
        EditorDocument document = selectedDocument();
        if (document == null) {
            showToast(R.string.ai_context_no_open_file);
            return;
        }
        if (!document.getWorkspaceId().isEmpty()
                && !document.getWorkspaceId().equals(workspaceId)) {
            showToast(R.string.ai_context_file_outside);
            return;
        }
        String relativePath = relativePathFor(document);
        OpenFileContextSource source = new OpenFileContextSource(workspaceId, document,
                relativePath, languageOf(document.getFileName()), true);
        addAttachmentWithFeedback(new AiContextAttachment(
                AiContextAttachment.Kind.OPEN_FILE, relativePath, source));
    }

    /**
     * Attaches exactly the selected text. There is no fallback to the whole
     * file: an empty selection explains itself instead.
     */
    private void addSelectionContext() {
        if (rejectWhenBusy()) {
            return;
        }
        String workspaceId = workspaceId();
        if (workspaceId.isEmpty()) {
            showToast(R.string.ai_context_workspace_missing);
            return;
        }
        EditorDocument document = selectedDocument();
        if (document == null) {
            showToast(R.string.ai_context_no_open_file);
            return;
        }
        Fragment parent = getParentFragment();
        Fragment editor = parent == null ? null : parent.getChildFragmentManager()
                .findFragmentByTag(IdeWorkspaceFragment.TAG_EDITOR);
        if (!(editor instanceof CodeEditorFragment) || !editor.isAdded()) {
            showToast(R.string.ai_context_editor_unavailable);
            return;
        }
        String selected = ((CodeEditorFragment) editor).getSelectedText();
        if (selected.trim().isEmpty()) {
            showToast(R.string.ai_context_no_selection);
            return;
        }
        String relativePath = relativePathFor(document);
        SelectedCodeContextSource source = new SelectedCodeContextSource(workspaceId,
                () -> selected, document.getFileName(), relativePath,
                languageOf(document.getFileName()));
        addAttachmentWithFeedback(new AiContextAttachment(
                AiContextAttachment.Kind.SELECTION,
                getString(R.string.ai_context_selection_label, relativePath), source));
    }

    /** Attaches the existing output of this workspace's active terminal session. */
    private void addTerminalContext() {
        if (rejectWhenBusy()) {
            return;
        }
        String workspaceId = workspaceId();
        if (workspaceId.isEmpty()) {
            showToast(R.string.ai_context_workspace_missing);
            return;
        }
        Application application = requireActivity().getApplication();
        if (!(application instanceof NxCodeApplication)) {
            showToast(R.string.ai_context_no_terminal);
            return;
        }
        TerminalService service = ((NxCodeApplication) application).getTerminalService();
        PtySession session = service == null
                ? null : service.resolveActivePtySession(workspaceId);
        if (session == null) {
            showToast(R.string.ai_context_no_terminal);
            return;
        }
        String transcript;
        try {
            transcript = session.getEmulator().getScreen().getTranscriptText();
        } catch (RuntimeException unreadable) {
            showToast(R.string.ai_context_terminal_unreadable);
            return;
        }
        if (transcript == null || transcript.trim().isEmpty()) {
            showToast(R.string.ai_context_terminal_empty);
            return;
        }
        TerminalOutputContextSource source =
                new TerminalOutputContextSource(workspaceId, session.getTitle(), transcript);
        addAttachmentWithFeedback(new AiContextAttachment(
                AiContextAttachment.Kind.TERMINAL, source.getDescription(), source));
    }

    private void addAttachmentWithFeedback(@NonNull AiContextAttachment attachment) {
        AiUiState state = viewModel.getState().getValue();
        boolean existed = state != null
                && AiContextAttachments.contains(state.getAttachments(), attachment.getId());
        viewModel.addAttachment(attachment);
        Toast.makeText(requireContext(),
                getString(existed ? R.string.ai_context_replaced : R.string.ai_context_added,
                        attachment.getLabel()),
                Toast.LENGTH_SHORT).show();
    }

    /** True when the UI must not start another attachment change. */
    private boolean rejectWhenBusy() {
        AiUiState state = viewModel.getState().getValue();
        if (state != null && state.isAttachmentBusy()) {
            Toast.makeText(requireContext(), R.string.ai_attach_busy,
                    Toast.LENGTH_SHORT).show();
            return true;
        }
        if (state != null && (state.isGenerating() || state.isAgentBusy())) {
            Toast.makeText(requireContext(), R.string.ai_context_busy,
                    Toast.LENGTH_SHORT).show();
            return true;
        }
        return false;
    }

    // ------------------------------------------------------- project file picker

    /**
     * Workspace-scoped picker: starts at the workspace root, walks only child
     * directories of that root through the storage abstraction, and offers only
     * supported, non-sensitive text files. Nothing is ever included implicitly.
     */
    private void showProjectFilePicker() {
        if (!isAdded() || rejectWhenBusy()) {
            return;
        }
        final String workspaceId = workspaceId();
        final WorkspaceRecord record = workspaceRecord();
        final WorkspaceStorage storage = storage();
        if (workspaceId.isEmpty() || record == null || storage == null
                || rootUriOf(record).isEmpty()) {
            showToast(R.string.ai_context_workspace_missing);
            return;
        }

        final List<PickerDirectory> stack = new ArrayList<>();
        stack.add(new PickerDirectory(rootUriOf(record), ""));
        final Map<String, PickedFile> picked = rememberedPickedFiles(
                workspaceId, storage, rootUriOf(record));

        LinearLayout content = new LinearLayout(requireContext());
        content.setOrientation(LinearLayout.VERTICAL);
        int padding = getResources().getDimensionPixelSize(R.dimen.nx_spacing_md);
        content.setPadding(padding, padding, padding, 0);

        final TextView pathLabel = new TextView(requireContext());
        pathLabel.setTextSize(12f);
        pathLabel.setTextColor(requireContext().getColor(R.color.nx_on_surface_secondary));
        content.addView(pathLabel);

        final TextView emptyLabel = new TextView(requireContext());
        emptyLabel.setText(R.string.ai_context_pick_empty);
        emptyLabel.setVisibility(View.GONE);
        content.addView(emptyLabel);

        final ListView list = new ListView(requireContext());
        list.setChoiceMode(ListView.CHOICE_MODE_MULTIPLE);
        LinearLayout.LayoutParams listParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                getResources().getDimensionPixelSize(R.dimen.ai_picker_height));
        content.addView(list, listParams);

        final List<PickerEntry> entries = new ArrayList<>();
        final AlertDialog dialog = new AlertDialog.Builder(requireContext())
                .setTitle(R.string.ai_context_pick_title)
                .setView(content)
                .setPositiveButton(R.string.ai_context_pick_add, null)
                .setNeutralButton(R.string.ai_context_pick_up, null)
                .setNegativeButton(android.R.string.cancel, null)
                .create();

        final Runnable[] refresh = new Runnable[1];
        refresh[0] = () -> {
            PickerDirectory current = stack.get(stack.size() - 1);
            pathLabel.setText(current.relativeDir.isEmpty()
                    ? getString(R.string.ai_context_pick_root) : current.relativeDir);
            entries.clear();
            List<WorkspaceStorage.Child> children;
            try {
                children = storage.listChildren(current.treeUri);
            } catch (RuntimeException unreadable) {
                children = new ArrayList<>();
            }
            for (WorkspaceStorage.Child child : children) {
                if (child.isDirectory()) {
                    entries.add(new PickerEntry(child.getName(), true));
                } else if (AiContextFileTypes.isSupported(child.getName())
                        && !SensitiveFileNames.isSensitive(child.getName())) {
                    entries.add(new PickerEntry(child.getName(), false));
                }
            }
            entries.sort(PICKER_ORDER);

            List<String> labels = new ArrayList<>(entries.size());
            for (PickerEntry entry : entries) {
                labels.add(entry.directory ? entry.name + "/" : entry.name);
            }
            list.setAdapter(new ArrayAdapter<>(requireContext(),
                    android.R.layout.simple_list_item_multiple_choice, labels));
            for (int i = 0; i < entries.size(); i++) {
                PickerEntry entry = entries.get(i);
                if (!entry.directory) {
                    list.setItemChecked(i,
                            picked.containsKey(joinRelative(current.relativeDir, entry.name)));
                }
            }
            emptyLabel.setVisibility(entries.isEmpty() ? View.VISIBLE : View.GONE);
            updatePickerButtons(dialog, stack.size() > 1, picked.size());
        };

        list.setOnItemClickListener((parent, view, position, id) -> {
            if (position < 0 || position >= entries.size()) {
                return;
            }
            PickerDirectory current = stack.get(stack.size() - 1);
            PickerEntry entry = entries.get(position);
            if (entry.directory) {
                String childTree = storage.resolveChildDirectory(current.treeUri, entry.name);
                if (childTree == null) {
                    showToast(R.string.ai_context_pick_unavailable);
                    return;
                }
                stack.add(new PickerDirectory(childTree,
                        joinRelative(current.relativeDir, entry.name)));
                refresh[0].run();
                return;
            }
            String key = joinRelative(current.relativeDir, entry.name);
            if (picked.remove(key) == null) {
                picked.put(key, new PickedFile(current.treeUri, entry.name, key));
            }
            list.setItemChecked(position, picked.containsKey(key));
            updatePickerButtons(dialog, stack.size() > 1, picked.size());
        });

        dialog.setOnShowListener(ignored -> {
            Button add = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
            add.setOnClickListener(v -> {
                if (picked.isEmpty()) {
                    return;
                }
                for (PickedFile file : picked.values()) {
                    WorkspaceFileContextSource source = new WorkspaceFileContextSource(
                            workspaceId, storage, file.parentTreeUri, file.fileName,
                            file.relativePath, true);
                    viewModel.addAttachment(new AiContextAttachment(
                            AiContextAttachment.Kind.PROJECT_FILES,
                            file.relativePath, source));
                }
                // The picker also defines the standing project-context set that
                // "Include project files" re-attaches automatically.
                AppSettings.persisted(requireContext()).aiProjectContextFiles(
                        workspaceId, new ArrayList<>(picked.keySet()));
                Toast.makeText(requireContext(),
                        getString(R.string.ai_context_files_added, picked.size()),
                        Toast.LENGTH_SHORT).show();
                dialog.dismiss();
            });
            Button up = dialog.getButton(AlertDialog.BUTTON_NEUTRAL);
            up.setOnClickListener(v -> {
                if (stack.size() > 1) {
                    stack.remove(stack.size() - 1);
                    refresh[0].run();
                }
            });
            refresh[0].run();
        });
        dialog.show();
    }

    private static void updatePickerButtons(@NonNull AlertDialog dialog,
                                            boolean canGoUp, int selectedCount) {
        Button add = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
        if (add != null) {
            add.setText(add.getContext().getString(
                    R.string.ai_context_pick_add_count, selectedCount));
            add.setEnabled(selectedCount > 0);
        }
        Button up = dialog.getButton(AlertDialog.BUTTON_NEUTRAL);
        if (up != null) {
            up.setEnabled(canGoUp);
        }
    }

    @NonNull
    private static String joinRelative(@NonNull String relativeDir, @NonNull String name) {
        return relativeDir.isEmpty() ? name : relativeDir + "/" + name;
    }

    // --------------------------------------------------------------- shared state

    @Nullable
    private EditorDocument selectedDocument() {
        Fragment parent = getParentFragment();
        if (!(parent instanceof IdeWorkspaceFragment)) {
            return null;
        }
        return ((IdeWorkspaceFragment) parent).getEditorTabs()
                .getSelectedDocument().getValue();
    }

    @Nullable
    private WorkspaceRecord workspaceRecord() {
        Fragment parent = getParentFragment();
        if (parent == null || workspaceId().isEmpty()) {
            return null;
        }
        HomeUiState state = new ViewModelProvider(parent)
                .get(HomeViewModel.class).getState().getValue();
        if (state == null) {
            return null;
        }
        for (WorkspaceRecord record : state.getItems()) {
            if (record.getId().equals(workspaceId())) {
                return record;
            }
        }
        return null;
    }

    @Nullable
    private WorkspaceStorage storage() {
        Application application = requireActivity().getApplication();
        return application instanceof NxCodeApplication
                ? ((NxCodeApplication) application).getWorkspaceStorage() : null;
    }

    @NonNull
    private String relativePathFor(@NonNull EditorDocument document) {
        WorkspaceRecord record = workspaceRecord();
        WorkspaceStorage storage = storage();
        if (record == null || storage == null
                || rootUriOf(record).isEmpty()
                || document.getParentTreeUri().trim().isEmpty()) {
            return document.getFileName();
        }
        return AiContextPaths.relativize(
                storage.describeTree(record.getRootUri()),
                storage.describeTree(document.getParentTreeUri()),
                document.getFileName());
    }

    /** Registry records from older data may carry a null root; treat it as unset. */
    @NonNull
    private static String rootUriOf(@NonNull WorkspaceRecord record) {
        String root = record.getRootUri();
        return root == null ? "" : root.trim();
    }

    @NonNull
    private static String languageOf(@NonNull String fileName) {
        return EditorLanguage.fromFileName(fileName).getDisplayName();
    }

    private void showToast(int message) {
        Toast.makeText(requireContext(), message, Toast.LENGTH_SHORT).show();
    }

    private static final Comparator<PickerEntry> PICKER_ORDER = (left, right) -> {
        if (left.directory != right.directory) {
            return left.directory ? -1 : 1;
        }
        return left.name.compareToIgnoreCase(right.name);
    };

    private static final class PickerDirectory {
        final String treeUri;
        final String relativeDir;

        PickerDirectory(String treeUri, String relativeDir) {
            this.treeUri = treeUri;
            this.relativeDir = relativeDir;
        }
    }

    private static final class PickerEntry {
        final String name;
        final boolean directory;

        PickerEntry(String name, boolean directory) {
            this.name = name;
            this.directory = directory;
        }
    }

    /**
     * Resolves the workspace's remembered project-context paths back to picker
     * entries so the dialog opens with the standing set pre-checked. Unresolvable
     * paths are simply absent: a moved file drops out of the set instead of
     * failing the picker.
     */
    @NonNull
    private Map<String, PickedFile> rememberedPickedFiles(@NonNull String workspaceId,
                                                          @NonNull WorkspaceStorage storage,
                                                          @NonNull String rootTreeUri) {
        Map<String, PickedFile> picked = new LinkedHashMap<>();
        AppSettings settings = AppSettings.persisted(requireContext());
        for (String path : AiAutoContext.sanitizePaths(
                settings.aiProjectContextFiles(workspaceId))) {
            String[] segments = path.split("/");
            String tree = rootTreeUri;
            boolean resolved = true;
            for (int i = 0; i < segments.length - 1; i++) {
                tree = storage.resolveChildDirectory(tree, segments[i]);
                if (tree == null) {
                    resolved = false;
                    break;
                }
            }
            if (resolved) {
                picked.put(path, new PickedFile(tree, segments[segments.length - 1], path));
            }
        }
        return picked;
    }

    private static final class PickedFile {
        final String parentTreeUri;
        final String fileName;
        final String relativePath;

        PickedFile(String parentTreeUri, String fileName, String relativePath) {
            this.parentTreeUri = parentTreeUri;
            this.fileName = fileName;
            this.relativePath = relativePath;
        }
    }

    private static final class IngestedDocument {
        final DocumentRef ref;
        final DocumentReadResult result;

        IngestedDocument(DocumentRef ref, DocumentReadResult result) {
            this.ref = ref;
            this.result = result;
        }
    }

    private void openTool(@NonNull String tag) {
        Fragment parent = getParentFragment();
        if (parent instanceof IdeWorkspaceFragment) {
            ((IdeWorkspaceFragment) parent).openTool(tag);
        }
    }

    private void render(@NonNull AiUiState state) {
        boolean chatMode = state.getMode() == AiMode.CHAT;

        modeChat.setSelected(chatMode);
        modeAgent.setSelected(!chatMode);
        chatContainer.setVisibility(chatMode ? View.VISIBLE : View.GONE);
        agentContainer.setVisibility(chatMode ? View.GONE : View.VISIBLE);
        input.setHint(chatMode ? R.string.ai_input_hint : R.string.ai_agent_input_hint);

        boolean hasConversation = state.hasConversation();
        chatEmpty.setVisibility(hasConversation ? View.GONE : View.VISIBLE);
        chatList.setVisibility(hasConversation ? View.VISIBLE : View.GONE);
        renderMessages(state);

        String error = state.getErrorMessage();
        errorBar.setVisibility(error == null ? View.GONE : View.VISIBLE);
        if (error != null) {
            errorText.setText(error);
        }

        boolean agentActiveState = state.isAgentActive();
        agentEmpty.setVisibility(agentActiveState ? View.GONE : View.VISIBLE);
        agentActive.setVisibility(agentActiveState ? View.VISIBLE : View.GONE);

        String taskTitle = state.getAgentTaskTitle();
        agentTaskTitle.setVisibility(taskTitle == null ? View.GONE : View.VISIBLE);
        if (taskTitle != null) {
            agentTaskTitle.setText(taskTitle);
        }
        agentStatus.setText(statusLabel(state.getAgentStatus()));

        activityAdapter.submitList(state.getAgentActivities());
        renderAgentResponse(state);
        renderAgentTools(state);
        renderAgentApproval(state.getAgentApproval());

        String command = state.getAgentCommand();
        commandBlock.setVisibility(command == null ? View.GONE : View.VISIBLE);
        if (command != null) {
            agentCommand.setText(getString(R.string.ai_agent_command_format, command));
        }

        renderConfirmation(state.getConfirmation());
        stopButton.setVisibility(state.isStopVisible() ? View.VISIBLE : View.GONE);

        // Chat swap: the send action is replaced by stop while a request runs,
        // so a second tap cannot queue a duplicate request.
        boolean chatGenerating = chatMode && state.isGenerating();
        chatStopButton.setVisibility(chatGenerating ? View.VISIBLE : View.GONE);
        sendButton.setVisibility(chatMode && chatGenerating ? View.GONE : View.VISIBLE);
        boolean sendEnabled = chatMode ? !state.isGenerating() : !state.isAgentBusy();
        sendButton.setEnabled(sendEnabled);
        sendButton.setAlpha(sendEnabled ? 1f : 0.5f);

        if (attachButton != null) {
            boolean enabled = !state.isAttachmentBusy() && !state.isGenerating()
                    && !state.isAgentBusy();
            attachButton.setEnabled(enabled);
            attachButton.setAlpha(enabled ? 1f : 0.5f);
        }

        renderContextRow(state);
        renderActiveConfig(state);

        if (!TextUtils.equals(input.getText(), state.getInputText())) {
            input.setText(state.getInputText());
            input.setSelection(input.getText().length());
        }
    }

    private void renderMessages(@NonNull AiUiState state) {
        List<ChatMessage> display = new ArrayList<>(state.getMessages());
        if (state.isGenerating()) {
            display.add(ChatMessage.generating());
        }
        chatAdapter.submitList(display, () -> {
            int count = chatAdapter.getItemCount();
            if (count > 0 && chatList.getVisibility() == View.VISIBLE) {
                chatList.scrollToPosition(count - 1);
            }
        });
    }

    private void renderConfirmation(@Nullable AgentConfirmation confirmation) {
        confirmationBlock.setVisibility(
                confirmation == null ? View.GONE : View.VISIBLE);
        if (confirmation == null) {
            return;
        }
        confirmationFile.setText(confirmation.getTargetFile());
        StringBuilder changes = new StringBuilder();
        for (String line : confirmation.getChanges()) {
            if (changes.length() > 0) {
                changes.append('\n');
            }
            changes.append(line);
        }
        confirmationChanges.setText(changes.toString());
    }

    /** The model's real (possibly partial) reply; never a placeholder. */
    private void renderAgentResponse(@NonNull AiUiState state) {
        String response = state.getAgentResponse();
        boolean visible = response != null && !response.isEmpty();
        agentResponseScroll.setVisibility(visible ? View.VISIBLE : View.GONE);
        if (visible && !TextUtils.equals(agentResponse.getText(), response)) {
            agentResponse.setText(response);
        }
    }

    /**
     * Enables a tool only while a completed task accepts one more explicit call;
     * the panel itself stays visible so its read-only scope is always disclosed.
     */
    private void renderAgentTools(@NonNull AiUiState state) {
        agentToolsPanel.setVisibility(state.isAgentActive() ? View.VISIBLE : View.GONE);
        boolean enabled = state.areAgentToolsEnabled();
        setToolEnabled(toolReadFile, enabled);
        setToolEnabled(toolWorkspaceInfo, enabled);
        setToolEnabled(toolInspect, enabled && state.isAgentInspectAvailable());

        List<AgentToolRun> runs = state.getAgentToolRuns();
        if (runs.isEmpty()) {
            toolOutput.setVisibility(View.GONE);
            return;
        }
        AgentToolRun last = runs.get(runs.size() - 1);
        StringBuilder text = new StringBuilder();
        text.append(getString(last.isSuccess()
                ? R.string.ai_step_done : R.string.ai_step_failed));
        text.append(' ').append(last.getLabel());
        if (!last.getOutput().isEmpty()) {
            text.append('\n').append(last.getOutput());
        }
        toolOutput.setText(text);
        toolOutput.setVisibility(View.VISIBLE);
    }

    private static void setToolEnabled(@NonNull Button button, boolean enabled) {
        button.setEnabled(enabled);
        button.setAlpha(enabled ? 1f : 0.5f);
    }

    /**
     * Shows the real approval request for exactly one tool action. Dismissing
     * the dialog is a denial; an old dialog can never resolve a newer token.
     */
    private void renderAgentApproval(@Nullable AgentApproval approval) {
        if (approval == null) {
            if (approvalDialog != null) {
                AlertDialog dialog = approvalDialog;
                approvalDialog = null;
                dialog.dismiss();
            }
            return;
        }
        if (approvalDialog != null && approvalDialogToken == approval.getToken()) {
            return;
        }
        if (approvalDialog != null) {
            AlertDialog stale = approvalDialog;
            approvalDialog = null;
            stale.dismiss();
        }
        if (!isAdded()) {
            return;
        }
        approvalDialogToken = approval.getToken();
        AlertDialog dialog = new AlertDialog.Builder(requireContext())
                .setTitle(R.string.ai_agent_approval_title)
                .setMessage(approvalMessage(approval))
                .setPositiveButton(R.string.ai_agent_approval_allow, (d, which) -> {
                    approvalDialog = null;
                    viewModel.resolveAgentApproval(approval.getToken(), true);
                })
                .setNegativeButton(R.string.ai_agent_approval_deny, (d, which) -> {
                    approvalDialog = null;
                    viewModel.resolveAgentApproval(approval.getToken(), false);
                })
                .setOnCancelListener(d -> {
                    if (approvalDialog == d) {
                        approvalDialog = null;
                    }
                    viewModel.resolveAgentApproval(approval.getToken(), false);
                })
                .create();
        dialog.setOnDismissListener(d -> {
            if (approvalDialog == d) {
                approvalDialog = null;
            }
        });
        approvalDialog = dialog;
        dialog.show();
    }

    @NonNull
    private String approvalMessage(@NonNull AgentApproval approval) {
        StringBuilder text = new StringBuilder();
        text.append(getString(R.string.ai_agent_approval_tool, approval.getDisplayName()));
        for (String id : approval.getPermissionIds()) {
            text.append('\n').append(getString(
                    R.string.ai_agent_approval_permission, permissionLabel(id)));
        }
        if (approval.getTarget() != null) {
            text.append('\n').append(getString(
                    R.string.ai_agent_approval_target, approval.getTarget()));
        }
        if (!approval.getReason().trim().isEmpty()) {
            text.append('\n').append(getString(
                    R.string.ai_agent_approval_reason, approval.getReason()));
        }
        return text.toString();
    }

    @NonNull
    private String permissionLabel(@NonNull String id) {
        if (AiToolPermission.WORKSPACE_READ.getId().equals(id)) {
            return getString(R.string.ai_agent_permission_workspace_read);
        }
        return id;
    }

    /** Names one workspace-root file; the tool validates the name again. */
    private void showReadFileDialog() {
        if (!isAdded()) {
            return;
        }
        AiUiState state = viewModel.getState().getValue();
        if (state == null || !state.areAgentToolsEnabled()) {
            showToast(R.string.ai_agent_tools_need_task);
            return;
        }
        EditText field = new EditText(requireContext());
        field.setHint(R.string.ai_agent_tool_file_hint);
        field.setInputType(InputType.TYPE_CLASS_TEXT);
        field.setSingleLine(true);
        LinearLayout container = new LinearLayout(requireContext());
        int padding = getResources().getDimensionPixelSize(R.dimen.nx_spacing_md);
        container.setPadding(padding, padding / 2, padding, 0);
        container.addView(field);

        new AlertDialog.Builder(requireContext())
                .setTitle(R.string.ai_agent_tool_file_dialog_title)
                .setView(container)
                .setPositiveButton(R.string.ai_agent_tool_file_action, (dialog, which) ->
                        viewModel.runAgentTool(
                                ReadWorkspaceFileTool.ID, field.getText().toString()))
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    /**
     * Renders the workspace context chip(s) followed by one removable chip per
     * explicitly attached item. The row stays hidden only when there is
     * nothing to show, including when project-context preference is off.
     */
    private void renderContextRow(@NonNull AiUiState state) {
        List<String> chips = state.getContextChips();
        List<AiContextAttachment> attachments = state.getAttachments();
        boolean busy = state.isAttachmentBusy();
        View row = getView() == null ? null : getView().findViewById(R.id.ai_context_row);
        if (row != null) {
            row.setVisibility(chips.isEmpty() && attachments.isEmpty() && !busy
                    ? View.GONE : View.VISIBLE);
        }
        List<String> keys = new ArrayList<>(chips.size() + attachments.size() + 1);
        for (String chip : chips) {
            keys.add("c:" + chip);
        }
        for (AiContextAttachment attachment : attachments) {
            keys.add("a:" + attachment.getId() + "|" + attachment.getLabel());
        }
        if (busy) {
            keys.add("busy");
        }
        if (renderedChips.equals(keys)) {
            return;
        }
        renderedChips = keys;
        while (contextChips.getChildCount() > 1) {
            contextChips.removeViewAt(contextChips.getChildCount() - 1);
        }
        for (String chip : chips) {
            contextChips.addView(createChip(chip));
        }
        for (AiContextAttachment attachment : attachments) {
            contextChips.addView(createAttachmentChip(attachment));
        }
        if (busy) {
            contextChips.addView(createChip(getString(R.string.ai_attach_reading)));
        }
    }

    @NonNull
    private View createAttachmentChip(@NonNull AiContextAttachment attachment) {
        LinearLayout chip = new LinearLayout(requireContext());
        chip.setOrientation(LinearLayout.HORIZONTAL);
        chip.setGravity(Gravity.CENTER_VERTICAL);
        chip.setBackgroundResource(R.drawable.bg_child_tone);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.setMarginStart(getResources()
                .getDimensionPixelSize(R.dimen.nx_spacing_xxs));
        chip.setLayoutParams(params);
        int padH = getResources().getDimensionPixelSize(R.dimen.nx_padding_panel);
        int padV = getResources().getDimensionPixelSize(R.dimen.nx_spacing_xxs);
        chip.setPadding(padH, padV, padH, padV);

        TextView label = new TextView(requireContext());
        label.setText(attachment.getLabel());
        label.setTextSize(12f);
        label.setTextColor(requireContext().getColor(R.color.nx_on_surface_secondary));
        label.setSingleLine(true);
        label.setEllipsize(TextUtils.TruncateAt.END);
        label.setMaxWidth(getResources()
                .getDimensionPixelSize(R.dimen.ai_chip_max_width));
        chip.addView(label);

        ImageButton remove = new ImageButton(requireContext());
        remove.setImageResource(R.drawable.ic_close);
        remove.setBackgroundResource(R.drawable.bg_quiet_icon);
        remove.setImageTintList(android.content.res.ColorStateList.valueOf(
                requireContext().getColor(R.color.nx_on_surface_secondary)));
        remove.setContentDescription(getString(R.string.ai_context_remove));
        remove.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        int removeSize = getResources()
                .getDimensionPixelSize(R.dimen.nx_touch_target_min);
        LinearLayout.LayoutParams removeParams =
                new LinearLayout.LayoutParams(removeSize, removeSize);
        removeParams.setMarginStart(getResources()
                .getDimensionPixelSize(R.dimen.nx_spacing_xxs));
        remove.setLayoutParams(removeParams);
        remove.setMinimumWidth(0);
        remove.setMinimumHeight(0);
        int removePad = getResources().getDimensionPixelSize(R.dimen.nx_spacing_sm);
        remove.setPadding(removePad, removePad, removePad, removePad);
        remove.setOnClickListener(v -> viewModel.removeAttachment(attachment.getId()));
        chip.addView(remove);
        return chip;
    }

    @NonNull
    private View createChip(@NonNull String value) {
        TextView chip = new TextView(requireContext());
        chip.setText(value);
        chip.setTextSize(12f);
        chip.setTextColor(requireContext().getColor(R.color.nx_on_surface_secondary));
        chip.setBackgroundResource(R.drawable.bg_child_tone);
        chip.setSingleLine(true);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.setMarginStart(getResources()
                .getDimensionPixelSize(R.dimen.nx_spacing_xxs));
        chip.setLayoutParams(params);
        int padH = getResources().getDimensionPixelSize(R.dimen.nx_padding_panel);
        int padV = getResources().getDimensionPixelSize(R.dimen.nx_spacing_sm);
        chip.setPadding(padH, padV, padH, padV);
        return chip;
    }

    @NonNull
    private String statusLabel(@NonNull AgentStatus status) {
        switch (status) {
            case RUNNING:
                return getString(R.string.ai_status_running);
            case WAITING_CONFIRMATION:
                return getString(R.string.ai_status_waiting);
            case COMPLETED:
                return getString(R.string.ai_status_completed);
            case FAILED:
                return getString(R.string.ai_status_failed);
            case STOPPED:
                return getString(R.string.ai_status_stopped);
            case IDLE:
            default:
                return getString(R.string.ai_status_idle);
        }
    }

    private void renderActiveConfig(@NonNull AiUiState state) {
        if (activeConfig == null) {
            return;
        }
        if (!state.isConfigLoaded()) {
            activeConfig.setText(R.string.ai_active_config_loading);
            return;
        }
        String problem = state.getConfigProblem();
        if (problem != null && !problem.trim().isEmpty()) {
            activeConfig.setText(problem);
            return;
        }
        String provider = state.getActiveProviderName();
        if (provider.isEmpty()) {
            activeConfig.setText(R.string.ai_active_config_empty);
            return;
        }
        String model = state.getActiveModelName();
        if (model.isEmpty()) {
            activeConfig.setText(getString(R.string.ai_active_config_provider, provider));
            return;
        }
        if (state.isPerformanceSupported()) {
            activeConfig.setText(getString(R.string.ai_active_config_full, provider, model,
                    performanceLabel(state.getPerformanceLevel())));
        } else {
            activeConfig.setText(getString(
                    R.string.ai_active_config_full_no_performance, provider, model));
        }
    }

    private void showWorkspaceAiDialog() {
        if (viewModel == null || !isAdded()) {
            return;
        }
        AiUiState state = viewModel.getState().getValue();
        if (state == null) {
            return;
        }
        if (workspaceId().isEmpty()) {
            Toast.makeText(requireContext(), R.string.ai_config_workspace_required,
                    Toast.LENGTH_SHORT).show();
            return;
        }
        if (!state.isConfigLoaded()) {
            Toast.makeText(requireContext(), R.string.ai_config_still_loading,
                    Toast.LENGTH_SHORT).show();
            return;
        }

        boolean fromWorkspace = state.isProviderFromWorkspace()
                && !state.getActiveProviderId().isEmpty();
        dialogProviderId = fromWorkspace ? state.getActiveProviderId() : null;
        dialogProvider = fromWorkspace
                ? providerRegistry().find(dialogProviderId) : null;
        dialogModelId = fromWorkspace && !state.getActiveModelId().isEmpty()
                ? state.getActiveModelId() : null;
        dialogPerformance = fromWorkspace && state.isPerformanceSupported()
                ? state.getPerformanceLevel() : null;

        View content = LayoutInflater.from(requireContext())
                .inflate(R.layout.dialog_ai_workspace_config, null, false);
        content.findViewById(R.id.ai_config_provider)
                .setOnClickListener(v -> showProviderChoice(content));
        content.findViewById(R.id.ai_config_model)
                .setOnClickListener(v -> showModelChoice(content));
        content.findViewById(R.id.ai_config_performance)
                .setOnClickListener(v -> showPerformanceChoice(content));
        renderConfigDialog(content);

        new AlertDialog.Builder(requireContext())
                .setTitle(R.string.ai_config_dialog_title)
                .setView(content)
                .setPositiveButton(R.string.ai_config_save,
                        (dialog, which) -> viewModel.saveWorkspaceAiConfig(
                                dialogProviderId, dialogModelId, dialogPerformance))
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void showProviderChoice(@NonNull View content) {
        List<AiProvider> providers = providerRegistry().getProviders();
        CharSequence[] labels = new CharSequence[providers.size() + 1];
        labels[0] = getString(R.string.ai_config_use_app_default, appDefaultProviderLabel());
        int checked = 0;
        for (int i = 0; i < providers.size(); i++) {
            AiProvider provider = providers.get(i);
            String label = provider.isAvailable()
                    ? provider.getDisplayName()
                    : getString(R.string.ai_settings_provider_unavailable_format,
                    provider.getDisplayName());
            labels[i + 1] = label;
            if (provider.getId().equals(dialogProviderId)) {
                checked = i + 1;
            }
        }
        new AlertDialog.Builder(requireContext())
                .setTitle(R.string.ai_config_provider)
                .setSingleChoiceItems(labels, checked, (dialog, which) -> {
                    if (which == 0) {
                        dialogProviderId = null;
                        dialogProvider = null;
                    } else {
                        AiProvider provider = providers.get(which - 1);
                        dialogProviderId = provider.getId();
                        dialogProvider = provider;
                    }
                    // Model ids and performance mappings are provider-specific;
                    // carrying either across providers would misrepresent them.
                    dialogModelId = null;
                    dialogPerformance = null;
                    renderConfigDialog(content);
                    dialog.dismiss();
                })
                .show();
    }

    private void showModelChoice(@NonNull View content) {
        AiProvider provider = dialogProvider;
        if (provider == null || !canSelectModel(provider)) {
            return;
        }
        List<AiModel> models = provider.getModels();
        CharSequence[] labels = new CharSequence[models.size() + 1];
        labels[0] = getString(R.string.ai_config_model_default);
        int checked = 0;
        for (int i = 0; i < models.size(); i++) {
            AiModel model = models.get(i);
            labels[i + 1] = model.getDisplayName();
            if (model.getId().equals(dialogModelId)) {
                checked = i + 1;
            }
        }
        new AlertDialog.Builder(requireContext())
                .setTitle(R.string.ai_settings_model_picker_title)
                .setSingleChoiceItems(labels, checked, (dialog, which) -> {
                    dialogModelId = which == 0 ? null : models.get(which - 1).getId();
                    renderConfigDialog(content);
                    dialog.dismiss();
                })
                .show();
    }

    private void showPerformanceChoice(@NonNull View content) {
        AiProvider provider = dialogProvider;
        if (provider == null
                || !provider.getCapabilities().supportsPerformanceLevels()) {
            return;
        }
        AiPerformanceLevel[] levels = AiPerformanceLevel.values();
        CharSequence[] labels = new CharSequence[levels.length + 1];
        labels[0] = getString(R.string.ai_config_performance_app_default,
                performanceLabel(AppSettings.persisted(requireContext()).aiDefaultPerformance()));
        int checked = 0;
        for (int i = 0; i < levels.length; i++) {
            labels[i + 1] = performanceLabel(levels[i]);
            if (levels[i] == dialogPerformance) {
                checked = i + 1;
            }
        }
        new AlertDialog.Builder(requireContext())
                .setTitle(R.string.ai_settings_performance_picker_title)
                .setSingleChoiceItems(labels, checked, (dialog, which) -> {
                    dialogPerformance = which == 0 ? null : levels[which - 1];
                    renderConfigDialog(content);
                    dialog.dismiss();
                })
                .show();
    }

    private void renderConfigDialog(@NonNull View content) {
        SettingsRowView providerRow = content.findViewById(R.id.ai_config_provider);
        SettingsRowView modelRow = content.findViewById(R.id.ai_config_model);
        SettingsRowView performanceRow = content.findViewById(R.id.ai_config_performance);

        AiProvider provider = dialogProvider;
        providerRow.setRowSubtitle(dialogProviderId == null
                ? getString(R.string.ai_config_use_app_default, appDefaultProviderLabel())
                : provider == null ? dialogProviderId
                : getString(R.string.ai_settings_provider_ready_format,
                provider.getDisplayName()));

        boolean modelSelectable = dialogProviderId != null
                && provider != null && canSelectModel(provider);
        modelRow.setEnabled(modelSelectable);
        modelRow.setAlpha(modelSelectable ? 1f : 0.6f);
        if (!modelSelectable) {
            modelRow.setRowSubtitle(getString(R.string.ai_config_model_unavailable));
        } else if (dialogModelId == null) {
            modelRow.setRowSubtitle(getString(R.string.ai_config_model_default));
        } else {
            modelRow.setRowSubtitle(modelDisplayName(provider, dialogModelId));
        }

        boolean performanceSelectable = dialogProviderId != null && provider != null
                && provider.getCapabilities().supportsPerformanceLevels();
        performanceRow.setEnabled(performanceSelectable);
        performanceRow.setAlpha(performanceSelectable ? 1f : 0.6f);
        if (!performanceSelectable) {
            performanceRow.setRowSubtitle(
                    getString(R.string.ai_config_performance_unavailable));
        } else if (dialogPerformance == null) {
            performanceRow.setRowSubtitle(getString(
                    R.string.ai_config_performance_app_default,
                    performanceLabel(AppSettings.persisted(requireContext())
                            .aiDefaultPerformance())));
        } else {
            performanceRow.setRowSubtitle(performanceLabel(dialogPerformance));
        }
    }

    private boolean canSelectModel(@NonNull AiProvider provider) {
        return provider.getCapabilities().supportsModelSelection()
                && !provider.getModels().isEmpty();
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

    @NonNull
    private String appDefaultProviderLabel() {
        AiProvider provider = providerRegistry()
                .find(AppSettings.persisted(requireContext()).aiProviderId());
        return provider == null
                ? getString(R.string.ai_settings_provider_none_selected)
                : provider.getDisplayName();
    }

    @NonNull
    private AiProviderRegistry providerRegistry() {
        android.app.Application application = requireActivity().getApplication();
        return application instanceof NxCodeApplication
                ? ((NxCodeApplication) application).getAiProviderRegistry()
                : new AiProviderRegistry();
    }

    @NonNull
    private String performanceLabel(@NonNull AiPerformanceLevel level) {
        switch (level) {
            case FAST:
                return getString(R.string.ai_perf_fast);
            case DEEP:
                return getString(R.string.ai_perf_deep);
            case BALANCED:
            default:
                return getString(R.string.ai_perf_balanced);
        }
    }

    @NonNull
    private String workspaceId() {
        Bundle args = getArguments();
        String id = args == null ? null : args.getString(NavArgs.WORKSPACE_ID);
        return id == null ? "" : id;
    }

    @NonNull
    private String resolveWorkspaceName() {
        Fragment parent = getParentFragment();
        if (parent == null) {
            return "";
        }
        HomeViewModel viewModel = new ViewModelProvider(parent).get(HomeViewModel.class);
        HomeUiState state = viewModel.getState().getValue();
        String id = workspaceId();
        if (state != null) {
            for (com.nexbytex.nxcode.data.model.WorkspaceRecord record : state.getItems()) {
                if (record.getId().equals(id)) {
                    return record.getName();
                }
            }
        }
        return "";
    }
}

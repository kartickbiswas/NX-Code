package com.nexbytex.nxcode.ui.ai;

import android.app.Application;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import com.nexbytex.nxcode.NxCodeApplication;
import com.nexbytex.nxcode.R;
import com.nexbytex.nxcode.ai.AiAvailability;
import com.nexbytex.nxcode.ai.AiCancellationToken;
import com.nexbytex.nxcode.ai.AiDiagnostics;
import com.nexbytex.nxcode.ai.AiError;
import com.nexbytex.nxcode.ai.AiErrorCode;
import com.nexbytex.nxcode.ai.AiExecutor;
import com.nexbytex.nxcode.ai.AiMessage;
import com.nexbytex.nxcode.ai.AiModel;
import com.nexbytex.nxcode.ai.AiPerformanceLevel;
import com.nexbytex.nxcode.ai.AiProvider;
import com.nexbytex.nxcode.ai.AiProviderRegistry;
import com.nexbytex.nxcode.ai.AiRequest;
import com.nexbytex.nxcode.ai.AiSelectionResolver;
import com.nexbytex.nxcode.ai.AiToolInvocation;
import com.nexbytex.nxcode.ai.AiToolRegistry;
import com.nexbytex.nxcode.ai.AiToolResult;
import com.nexbytex.nxcode.ai.AiToolRunner;
import com.nexbytex.nxcode.ai.SettingsAiToolPermissionPolicy;
import com.nexbytex.nxcode.ai.WorkspaceAiConfig;
import com.nexbytex.nxcode.ai.agent.AgentApprovalDecision;
import com.nexbytex.nxcode.ai.agent.AgentApprovalHandler;
import com.nexbytex.nxcode.ai.agent.AgentApprovalRequest;
import com.nexbytex.nxcode.ai.agent.AgentListener;
import com.nexbytex.nxcode.ai.agent.AgentSession;
import com.nexbytex.nxcode.ai.agent.AgentState;
import com.nexbytex.nxcode.ai.agent.AgentTask;
import com.nexbytex.nxcode.ai.agent.AgentUpdate;
import com.nexbytex.nxcode.ai.agent.tools.InspectOpenFileTool;
import com.nexbytex.nxcode.ai.agent.tools.ReadWorkspaceFileTool;
import com.nexbytex.nxcode.ai.agent.tools.WorkspaceInfoTool;
import com.nexbytex.nxcode.ai.context.AiContextAssembler;
import com.nexbytex.nxcode.ai.context.AiContextAttachment;
import com.nexbytex.nxcode.ai.context.AiAutoContext;
import com.nexbytex.nxcode.ai.context.AiContextAttachments;
import com.nexbytex.nxcode.ai.context.AiContextRunner;
import com.nexbytex.nxcode.ai.context.AssembledAiContext;
import com.nexbytex.nxcode.ai.context.ContextOutcome;
import com.nexbytex.nxcode.ai.context.ContextSegment;
import com.nexbytex.nxcode.ai.context.EditorDocumentView;
import com.nexbytex.nxcode.ai.local.LocalAiAvailability;
import com.nexbytex.nxcode.ai.local.LocalAiProvider;
import com.nexbytex.nxcode.data.AppSettings;
import com.nexbytex.nxcode.data.WorkspaceRepository;
import com.nexbytex.nxcode.data.model.WorkspaceRecord;
import com.nexbytex.nxcode.data.storage.WorkspaceStorage;
import com.nexbytex.nxcode.data.workspace.WorkspaceError;
import com.nexbytex.nxcode.data.workspace.WorkspaceManager;
import com.nexbytex.nxcode.notifications.AiNotifications;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Holds the AI screen state. Scoped to the AI fragment, so hiding the panel
 * (AI → Terminal → AI) preserves mode, conversation and agent UI state.
 *
 * <p>Chat submissions run through the app-wide {@link AiExecutor} against the
 * selected provider (the explicitly imported local model). Context explicitly
 * attached by the user is assembled off the main thread and delivered to the
 * provider inside the same {@link AiRequest}; the opt-in automatic context
 * preferences append the open file or the chosen project files, and explicit
 * attachments always win on duplicate ids. The agent boundary remains UI-only.</p>
 */
public final class AiViewModel extends AndroidViewModel {

    /** Matches the session's default tool-output bound. */
    private static final int TOOL_OUTPUT_CHARS = 4000;

    private final MutableLiveData<AiUiState> state =
            new MutableLiveData<>(AiUiState.empty());
    private final MutableLiveData<Boolean> configSavedEvent = new MutableLiveData<>();
    private final MutableLiveData<String> contextNoticeEvent = new MutableLiveData<>();
    private final ExecutorService configLoader = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "nx-ai-workspace-config");
        thread.setDaemon(true);
        return thread;
    });
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final AiContextRunner contextRunner;

    @Nullable
    private AiChatSession chatSession;
    @Nullable
    private AiCancellationToken contextAssembly;
    private boolean assemblingContext;
    private long nextMessageId = 1L;

    @Nullable
    private AgentSession agentSession;
    @Nullable
    private AgentTask agentTask;
    @Nullable
    private AiCancellationToken agentContextAssembly;
    private boolean assemblingAgentContext;
    @Nullable
    private AgentApprovalDecision pendingApprovalDecision;
    private long agentGeneration;
    private long approvalTokenCounter;
    private boolean agentStopRequested;
    private boolean cleared;
    private int modelActivityIndex = -1;
    private int toolActivityIndex = -1;
    private int approvalActivityIndex = -1;
    @Nullable
    private String pendingToolLabel;
    @Nullable
    private String pendingToolTarget;
    @Nullable
    private String pendingToolId;

    private boolean initialized;
    private String workspaceName = "";
    private String workspaceId = "";
    /** True while the AI panel is actually on screen; set by the fragment. */
    private boolean screenVisible;
    @Nullable
    private WorkspaceRecord workspaceRecord;
    private boolean configLoaded;
    private boolean configLoading;

    public AiViewModel(@NonNull Application application) {
        super(application);
        contextRunner = new AiContextRunner(new AiContextAssembler(), null,
                runnable -> mainHandler.post(runnable));
    }

    @NonNull
    public LiveData<AiUiState> getState() {
        return state;
    }

    /** Emits {@code true} after a workspace AI configuration was persisted. */
    @NonNull
    public LiveData<Boolean> getConfigSavedEvent() {
        return configSavedEvent;
    }

    public void clearConfigSavedEvent() {
        configSavedEvent.setValue(null);
    }

    /** One-shot explanation when some attached context could not be included. */
    @NonNull
    public LiveData<String> getContextNoticeEvent() {
        return contextNoticeEvent;
    }

    public void clearContextNotice() {
        contextNoticeEvent.setValue(null);
    }

    /**
     * Seeds the default mode once, loads the workspace's AI configuration and
     * derives context chips from the saved project-context preference. Safe to
     * call repeatedly (e.g. after a configuration change); the user's current
     * mode is preserved.
     */
    public void initialize(@Nullable String workspaceId, @Nullable String workspaceName) {
        String id = workspaceId == null ? "" : workspaceId.trim();
        String name = workspaceName == null ? "" : workspaceName.trim();
        this.workspaceName = name.isEmpty() ? id : name;

        AppSettings settings = settings();
        boolean first = !initialized;
        boolean workspaceChanged = !this.workspaceId.equals(id);
        initialized = true;
        this.workspaceId = id;
        if (workspaceChanged) {
            workspaceRecord = null;
            configLoaded = id.isEmpty();
            configLoading = false;
            cancelContextAssembly();
            // A turn belongs to the project it was started in: its response and
            // tool results must never be shown against another workspace.
            abandonAgentTurn();
        }
        AiUiState.Builder builder = current().toBuilder();
        if (workspaceChanged) {
            // Context belongs to the workspace it was selected from; carrying it
            // into another project would offer foreign files or editor buffers.
            builder.setAttachments(Collections.emptyList()).setAttachmentBusy(false)
                    .setAgentStatus(AgentStatus.IDLE)
                    .setAgentTaskTitle(null)
                    .setAgentActivities(Collections.emptyList())
                    .setAgentResponse(null)
                    .setAgentApproval(null)
                    .setAgentToolRuns(Collections.emptyList())
                    .setAgentToolRunning(false)
                    .setAgentInspectAvailable(false);
        }
        if (first) {
            builder.setMode(AppSettings.AI_MODE_AGENT.equals(settings.aiDefaultMode())
                    ? AiMode.AGENT : AiMode.CHAT);
        }
        applyContextPreferences(builder, settings);
        applySelection(builder);
        publish(builder.build());
        if (!configLoaded && !configLoading) {
            loadWorkspaceConfig(id);
        }
    }

    /** Re-reads preferences and workspace configuration after returning to the panel. */
    public void refreshPreferences() {
        publish(applySelection(
                applyContextPreferences(current().toBuilder(), settings())).build());
        loadWorkspaceConfig(workspaceId);
    }

    public void setMode(@NonNull AiMode mode) {
        AiUiState current = current();
        if (current.getMode() == mode) {
            return;
        }
        publish(current.toBuilder().setMode(mode).setErrorMessage(null).build());
    }

    public void setInput(@NonNull String text) {
        AiUiState current = current();
        if (current.getInputText().equals(text)) {
            return;
        }
        publish(current.toBuilder().setInputText(text).build());
    }

    /**
     * Attaches explicitly selected context. Ignored while a request or an
     * assembly is in flight, because the outgoing request has already captured
     * its own snapshot of the attachments.
     */
    public void addAttachment(@NonNull AiContextAttachment attachment) {
        AiUiState current = current();
        if (current.isGenerating() || current.isAgentBusy() || current.isAttachmentBusy()
                || assemblingContext || assemblingAgentContext) {
            return;
        }
        publish(current.toBuilder()
                .setAttachments(AiContextAttachments.add(current.getAttachments(), attachment))
                .setErrorMessage(null)
                .build());
    }

    /**
     * Marks that picked documents are being read. While true, new attachments
     * and chat sends are refused so a message can never omit a file the user
     * just selected. Always cleared when the owning view is destroyed.
     */
    public void setAttachmentBusy(boolean busy) {
        AiUiState current = current();
        if (current.isAttachmentBusy() == busy) {
            return;
        }
        publish(current.toBuilder().setAttachmentBusy(busy).build());
    }

    /** Removes one attachment by id; ignored while a request is in flight. */
    public void removeAttachment(@NonNull String id) {
        AiUiState current = current();
        if (current.isGenerating() || current.isAgentBusy()
                || assemblingContext || assemblingAgentContext) {
            return;
        }
        publish(current.toBuilder()
                .setAttachments(AiContextAttachments.remove(current.getAttachments(), id))
                .build());
    }

    /**
     * Records the user's message and starts a real provider request when the
     * saved switch and the selected provider allow it. Disabled/no-provider
     * submissions surface an honest error and make no model call; duplicate
     * submissions while a response is running are ignored.
     */
    public void submitChat(@Nullable String raw) {
        submitChat(raw, Collections.emptyList());
    }

    /**
     * @param automatic context the saved preferences add implicitly; it is merged
     *                  after the user's attachments and never replaces or
     *                  duplicates one of them
     */
    public void submitChat(@Nullable String raw,
                           @NonNull List<AiContextAttachment> automatic) {
        String text = normalize(raw);
        if (text.isEmpty()) {
            return;
        }
        if (current().isAttachmentBusy()) {
            publish(current().toBuilder()
                    .setErrorMessage(getApplication().getString(R.string.ai_attach_busy))
                    .build());
            return;
        }
        if (current().isGenerating() || assemblingContext
                || (chatSession != null && chatSession.isRunning())) {
            return;
        }
        if (!settings().aiEnabled()) {
            publish(current().toBuilder()
                    .setInputText("")
                    .setGenerating(false)
                    .setErrorMessage(getApplication().getString(R.string.ai_disabled_message))
                    .build());
            return;
        }
        ChatMessage message = ChatMessage.user(nextMessageId++, text);
        publish(current().toBuilder()
                .addMessage(message)
                .setInputText("")
                .setGenerating(false)
                .setErrorMessage(null)
                .build());

        if (!workspaceId.isEmpty() && !configLoaded) {
            publish(current().toBuilder()
                    .setErrorMessage(getApplication().getString(
                            R.string.ai_config_still_loading))
                    .build());
            return;
        }
        AiSelectionResolver.Selection selection = selection();
        if (selection.hasProblem()) {
            publish(current().toBuilder()
                    .setErrorMessage(selection.getProblem())
                    .build());
            return;
        }
        AiAvailability availability = availability();
        if (!availability.isReady()) {
            publish(current().toBuilder()
                    .setErrorMessage(unavailableMessage(availability))
                    .build());
            return;
        }
        if (aiExecutor() == null) {
            publish(current().toBuilder()
                    .setErrorMessage(getApplication().getString(R.string.ai_provider_unavailable))
                    .build());
            return;
        }

        // The snapshot is taken now: attaching or removing context while the
        // assembly runs must not change what this message actually sends.
        List<AiContextAttachment> attachments =
                AiAutoContext.combine(current().getAttachments(), automatic);
        if (attachments.isEmpty()) {
            startChatRequest(selection, null);
        } else {
            assembleContextAndSend(selection, attachments);
        }
    }

    /**
     * Assembles the captured attachments off the main thread, then sends the
     * request with the assembled context. When nothing could be included the
     * send is refused with an actionable explanation instead of silently
     * dropping what the user explicitly selected.
     */
    private void assembleContextAndSend(@NonNull AiSelectionResolver.Selection selection,
                                        @NonNull List<AiContextAttachment> attachments) {
        assemblingContext = true;
        publish(current().toBuilder().setGenerating(true).setErrorMessage(null).build());
        AiCancellationToken token;
        try {
            token = contextRunner.submit(
                    AiContextAttachments.sourcesOf(attachments),
                    workspaceId.isEmpty() ? null : workspaceId,
                    context -> onContextAssembled(selection, context));
        } catch (RuntimeException rejected) {
            assemblingContext = false;
            publish(current().toBuilder()
                    .setGenerating(false)
                    .setErrorMessage(getApplication().getString(R.string.ai_context_failed))
                    .build());
            return;
        }
        contextAssembly = token;
    }

    private void onContextAssembled(@NonNull AiSelectionResolver.Selection selection,
                                    @NonNull AssembledAiContext context) {
        if (!assemblingContext) {
            // Stopped, cleared or superseded while the worker was reading.
            return;
        }
        assemblingContext = false;
        contextAssembly = null;
        if (!context.hasContent()) {
            publish(current().toBuilder()
                    .setGenerating(false)
                    .setErrorMessage(getApplication().getString(
                            R.string.ai_context_none_included, describeContext(context)))
                    .build());
            return;
        }
        String notice = describePartial(context);
        startChatRequest(selection, context);
        if (notice != null && current().isGenerating()) {
            contextNoticeEvent.setValue(notice);
        }
    }

    private void startChatRequest(@NonNull AiSelectionResolver.Selection selection,
                                  @Nullable AssembledAiContext context) {
        AiExecutor executor = aiExecutor();
        if (executor == null) {
            publish(current().toBuilder()
                    .setErrorMessage(getApplication().getString(R.string.ai_provider_unavailable))
                    .build());
            return;
        }
        AiRequest request;
        try {
            request = buildRequest(selection, context);
        } catch (RuntimeException invalid) {
            AiDiagnostics.failure(selection.getProviderId(), "request", 0,
                    AiErrorCode.INVALID_REQUEST, invalid);
            publish(current().toBuilder()
                    .setErrorMessage(getApplication().getString(
                            R.string.ai_error_invalid_request))
                    .build());
            return;
        }
        if (chatSession == null) {
            chatSession = new AiChatSession(executor);
        }
        long assistantId = nextMessageId++;
        publish(current().toBuilder().setGenerating(true).build());
        boolean started;
        try {
            started = chatSession.send(request, assistantId, new ChatSessionListener());
        } catch (RuntimeException rejected) {
            started = false;
        }
        if (!started) {
            boolean running = chatSession.isRunning();
            AiUiState.Builder builder = current().toBuilder().setGenerating(running);
            if (!running) {
                builder.setErrorMessage(getApplication().getString(
                        R.string.ai_provider_unavailable));
            }
            publish(builder.build());
            return;
        }
        // The request now owns its own copy of the content; only a successful
        // hand-off consumes the attachments.
        if (current().hasAttachments()) {
            publish(current().toBuilder().setAttachments(Collections.emptyList()).build());
        }
    }

    /**
     * Submits one task to the real {@link AgentSession}: one bounded model turn
     * against the workspace's resolved provider/model/performance, with the
     * workspace's implemented read-only tools registered for later explicit
     * user-invoked calls. Ordinary model prose is never treated as a tool call.
     */
    public void submitAgentTask(@Nullable String raw) {
        submitAgentTask(raw, null, Collections.emptyList());
    }

    /**
     * @param openDocument editor document open at submission time; it is exposed
     *                     to the snapshot-inspection tool only, and only when
     *                     the user invokes that tool.
     */
    public void submitAgentTask(@Nullable String raw,
                                @Nullable EditorDocumentView openDocument) {
        submitAgentTask(raw, openDocument, Collections.emptyList());
    }

    /**
     * @param automatic context the saved preferences add implicitly, merged
     *                  after the user's attachments
     */
    public void submitAgentTask(@Nullable String raw,
                                @Nullable EditorDocumentView openDocument,
                                @NonNull List<AiContextAttachment> automatic) {
        String text = normalize(raw);
        if (text.isEmpty()) {
            return;
        }
        AiUiState current = current();
        if (current.isAgentBusy() || assemblingAgentContext) {
            return; // a turn is already in flight — no duplicate submission
        }
        if (current.isAttachmentBusy()) {
            publish(current.toBuilder()
                    .setErrorMessage(getApplication().getString(R.string.ai_attach_busy))
                    .build());
            return;
        }
        if (current.isGenerating()) {
            publish(current.toBuilder()
                    .setErrorMessage(getApplication().getString(R.string.ai_context_busy))
                    .build());
            return;
        }
        if (!settings().aiEnabled()) {
            publish(current.toBuilder()
                    .setInputText("")
                    .setErrorMessage(getApplication().getString(R.string.ai_disabled_message))
                    .build());
            return;
        }
        if (!workspaceId.isEmpty() && !configLoaded) {
            publish(current.toBuilder()
                    .setErrorMessage(getApplication().getString(
                            R.string.ai_config_still_loading))
                    .build());
            return;
        }
        AiSelectionResolver.Selection selection = selection();
        if (selection.hasProblem()) {
            publish(current.toBuilder().setErrorMessage(selection.getProblem()).build());
            return;
        }
        AiAvailability availability = availability();
        if (!availability.isReady()) {
            publish(current.toBuilder()
                    .setErrorMessage(unavailableMessage(availability))
                    .build());
            return;
        }
        if (aiExecutor() == null) {
            publish(current.toBuilder()
                    .setErrorMessage(getApplication().getString(R.string.ai_provider_unavailable))
                    .build());
            return;
        }
        // Workspace tools need an explicitly opened project with a live folder.
        WorkspaceRecord record = workspaceRecord;
        if (workspaceId.isEmpty() || record == null) {
            publish(current.toBuilder()
                    .setErrorMessage(getApplication().getString(
                            R.string.ai_agent_workspace_required))
                    .build());
            return;
        }
        if (record.getRootUri() == null || record.getRootUri().trim().isEmpty()) {
            publish(current.toBuilder()
                    .setErrorMessage(getApplication().getString(
                            R.string.ai_agent_workspace_missing))
                    .build());
            return;
        }

        List<AiContextAttachment> attachments =
                AiAutoContext.combine(current.getAttachments(), automatic);
        abandonAgentTurn(); // closes any previous turn; drops its late callbacks
        long generation = agentGeneration;

        AiUiState.Builder started = current.toBuilder()
                .setInputText("")
                .setErrorMessage(null)
                .setAgentStatus(AgentStatus.RUNNING)
                .setAgentTaskTitle(text)
                .setAgentActivities(Collections.emptyList())
                .setAgentResponse(null)
                .setAgentApproval(null)
                .setAgentToolRuns(Collections.emptyList())
                .setAgentToolRunning(false)
                .setConfirmation(null)
                .setAgentCommand(null)
                .setAgentInspectAvailable(openDocument != null);
        started.addAgentActivity(new AgentActivity(AgentActivity.Type.STARTED,
                getApplication().getString(R.string.ai_agent_activity_task), null,
                AgentActivity.Status.DONE, now()));
        started.addAgentActivity(new AgentActivity(AgentActivity.Type.ANALYZING_RESULT,
                getApplication().getString(attachments.isEmpty()
                        ? R.string.ai_agent_activity_waiting
                        : R.string.ai_agent_activity_context), null,
                AgentActivity.Status.RUNNING, now()));
        modelActivityIndex = 1;
        toolActivityIndex = -1;
        approvalActivityIndex = -1;
        publish(started.build());

        if (attachments.isEmpty()) {
            beginAgentTask(generation, selection, record, text, null, openDocument);
        } else {
            assembleAgentContext(generation, selection, record, text, openDocument, attachments);
        }
    }

    /** Assembles the captured attachments off the main thread, then submits. */
    private void assembleAgentContext(long generation,
                                      @NonNull AiSelectionResolver.Selection selection,
                                      @NonNull WorkspaceRecord record,
                                      @NonNull String text,
                                      @Nullable EditorDocumentView openDocument,
                                      @NonNull List<AiContextAttachment> attachments) {
        assemblingAgentContext = true;
        AiCancellationToken token;
        try {
            token = contextRunner.submit(
                    AiContextAttachments.sourcesOf(attachments),
                    workspaceId.isEmpty() ? null : workspaceId,
                    context -> onAgentContextAssembled(generation, selection, record,
                            text, openDocument, context));
        } catch (RuntimeException rejected) {
            assemblingAgentContext = false;
            failBeforeStart(generation, getApplication().getString(
                    R.string.ai_context_failed));
            return;
        }
        agentContextAssembly = token;
    }

    private void onAgentContextAssembled(long generation,
                                         @NonNull AiSelectionResolver.Selection selection,
                                         @NonNull WorkspaceRecord record,
                                         @NonNull String text,
                                         @Nullable EditorDocumentView openDocument,
                                         @NonNull AssembledAiContext context) {
        if (cleared || generation != agentGeneration) {
            return;
        }
        assemblingAgentContext = false;
        agentContextAssembly = null;
        if (agentStopRequested) {
            return;
        }
        if (!context.hasContent()) {
            failBeforeStart(generation, getApplication().getString(
                    R.string.ai_context_none_included, describeContext(context)));
            return;
        }
        String notice = describePartial(context);
        beginAgentTask(generation, selection, record, text, context, openDocument);
        if (notice != null && current().getAgentStatus() == AgentStatus.RUNNING) {
            contextNoticeEvent.setValue(notice);
        }
    }

    /** Builds the per-task session bound to this workspace and submits the turn. */
    private void beginAgentTask(long generation,
                                @NonNull AiSelectionResolver.Selection selection,
                                @NonNull WorkspaceRecord record,
                                @NonNull String text,
                                @Nullable AssembledAiContext context,
                                @Nullable EditorDocumentView openDocument) {
        if (cleared || generation != agentGeneration || agentStopRequested) {
            return;
        }
        Application application = getApplication();
        if (!(application instanceof NxCodeApplication)) {
            failBeforeStart(generation, getApplication().getString(
                    R.string.ai_agent_workspace_required));
            return;
        }
        NxCodeApplication app = (NxCodeApplication) application;
        AiExecutor executor = app.getAiExecutor();
        WorkspaceStorage storage = app.getWorkspaceStorage();

        AiToolRegistry tools = new AiToolRegistry();
        tools.register(new ReadWorkspaceFileTool(storage, record.getRootUri(),
                workspaceId, TOOL_OUTPUT_CHARS));
        tools.register(new WorkspaceInfoTool(storage, workspaceId, record.getRootUri()));
        if (openDocument != null) {
            tools.register(new InspectOpenFileTool(openDocument, TOOL_OUTPUT_CHARS));
        }
        AiToolRunner toolRunner = new AiToolRunner(tools);
        // Task-scoped approvals: saved grants and confirmation policy come from settings,
        // but an approval given in this task dies with it and cannot authorise the next.
        SettingsAiToolPermissionPolicy permissions = new SettingsAiToolPermissionPolicy(
                AppSettings.persisted(getApplication()));
        AgentSession session;
        try {
            session = AgentSession.builder(selection.getProviderId(), app.getAiProviderRegistry(),
                            executor, tools, toolRunner, permissions)
                    .modelId(selection.getModelId())
                    .performanceLevel(selection.isPerformanceSupported()
                            ? selection.getPerformanceLevel() : null)
                    .approvalHandler(new UiApprovalHandler(generation))
                    .callbackExecutor(runnable -> mainHandler.post(runnable))
                    .build();
        } catch (RuntimeException invalid) {
            AiDiagnostics.failure(selection.getProviderId(), "agent_session", 0,
                    AiErrorCode.INVALID_REQUEST, invalid);
            failBeforeStart(generation, getApplication().getString(
                    R.string.ai_agent_start_failed));
            return;
        }

        AgentTask task;
        try {
            AgentTurnListener listener = new AgentTurnListener(generation);
            task = context == null
                    ? session.submitTask(text, null, workspaceId, listener)
                    : session.submitPreparedTask(text, context, workspaceId, listener);
        } catch (RuntimeException rejected) {
            AiDiagnostics.failure(selection.getProviderId(), "agent_submit", 0,
                    AiErrorCode.EXECUTION_FAILED, rejected);
            session.close();
            failBeforeStart(generation, getApplication().getString(
                    R.string.ai_agent_start_failed));
            return;
        }
        agentSession = session;
        agentTask = task;
        updateAgentActivity(modelActivityIndex, R.string.ai_agent_activity_waiting,
                AgentActivity.Status.RUNNING);
        // The request owns its context copy now; only a real hand-off consumes
        // the attachments.
        if (current().hasAttachments()) {
            publish(current().toBuilder()
                    .setAttachments(Collections.emptyList())
                    .build());
        }
    }

    private void failBeforeStart(long generation, @NonNull String message) {
        if (cleared || generation != agentGeneration) {
            return;
        }
        AiUiState state = current();
        publish(state.toBuilder()
                .setAgentStatus(AgentStatus.FAILED)
                .setAgentApproval(null)
                .setAgentToolRunning(false)
                .setAgentActivities(withActivityStatus(state.getAgentActivities(),
                        modelActivityIndex, AgentActivity.Status.FAILED))
                .addAgentActivity(new AgentActivity(AgentActivity.Type.FAILED,
                        getApplication().getString(R.string.ai_agent_activity_failed),
                        null, AgentActivity.Status.FAILED, now()))
                .setErrorMessage(message)
                .build());
    }

    /**
     * Invokes one of the implemented read-only tools for the completed task.
     * Permission checks, budgets and approval are enforced by the session; this
     * method only names the action and records the real outcome.
     */
    public void runAgentTool(@NonNull String toolId, @Nullable String file) {
        AiUiState state = current();
        AgentTask task = agentTask;
        AgentSession session = agentSession;
        if (state.isAgentToolRunning()) {
            publish(state.toBuilder()
                    .setErrorMessage(getApplication().getString(
                            R.string.ai_agent_tool_busy))
                    .build());
            return;
        }
        if (task == null || session == null || !state.areAgentToolsEnabled()) {
            publish(state.toBuilder()
                    .setErrorMessage(getApplication().getString(
                            R.string.ai_agent_tools_need_task))
                    .build());
            return;
        }
        AiToolInvocation invocation;
        String label;
        String target = null;
        if (ReadWorkspaceFileTool.ID.equals(toolId)) {
            String name = normalize(file);
            if (name.isEmpty()) {
                publish(state.toBuilder()
                        .setErrorMessage(getApplication().getString(
                                R.string.ai_agent_tool_file_required))
                        .build());
                return;
            }
            target = name;
            label = getApplication().getString(R.string.ai_agent_tool_read_title, name);
            invocation = new AiToolInvocation(toolId,
                    Collections.singletonMap("file", name));
        } else if (WorkspaceInfoTool.ID.equals(toolId)) {
            label = getApplication().getString(R.string.ai_agent_tool_info_title);
            invocation = AiToolInvocation.of(toolId);
        } else if (InspectOpenFileTool.ID.equals(toolId)) {
            if (!state.isAgentInspectAvailable()) {
                publish(state.toBuilder()
                        .setErrorMessage(getApplication().getString(
                                R.string.ai_agent_tool_no_open_file))
                        .build());
                return;
            }
            label = getApplication().getString(R.string.ai_agent_tool_inspect_title);
            invocation = AiToolInvocation.of(toolId);
        } else {
            publish(state.toBuilder()
                    .setErrorMessage(getApplication().getString(
                            R.string.ai_agent_tool_unsupported))
                    .build());
            return;
        }
        pendingToolLabel = label;
        pendingToolTarget = target;
        pendingToolId = toolId;
        toolActivityIndex = state.getAgentActivities().size();
        AgentActivity.Type type = ReadWorkspaceFileTool.ID.equals(toolId)
                ? AgentActivity.Type.READING_FILE : AgentActivity.Type.INSPECTING;
        publish(state.toBuilder()
                .setErrorMessage(null)
                .setAgentToolRunning(true)
                .addAgentActivity(new AgentActivity(type, label, null,
                        AgentActivity.Status.RUNNING, now()))
                .build());
        session.executeTool(task, invocation, new AgentTurnListener(agentGeneration));
    }

    /**
     * Resolves the approval only when the token matches the pending request;
     * a stale or mismatched decision is ignored and can never authorize a tool.
     */
    public void resolveAgentApproval(long token, boolean allow) {
        AiUiState state = current();
        AgentApproval approval = state.getAgentApproval();
        AgentApprovalDecision decision = pendingApprovalDecision;
        if (approval == null || decision == null || approval.getToken() != token) {
            return;
        }
        pendingApprovalDecision = null;
        publish(state.toBuilder()
                .setAgentApproval(null)
                .setAgentStatus(AgentStatus.COMPLETED)
                .setAgentActivities(withActivityStatus(state.getAgentActivities(),
                        approvalActivityIndex,
                        allow ? AgentActivity.Status.DONE : AgentActivity.Status.FAILED))
                .build());
        if (allow) {
            decision.grant();
        } else {
            decision.deny();
        }
    }

    /**
     * The panel reports whether it is visible so a completion the user is already
     * looking at never posts a notification. Hidden panels stay resumed, so the
     * fragment combines {@code isHidden()} with its lifecycle.
     */
    public void setScreenVisible(boolean visible) {
        screenVisible = visible;
    }

    public void clearError() {
        AiUiState current = current();
        if (current.getErrorMessage() == null) {
            return;
        }
        publish(current.toBuilder().setErrorMessage(null).build());
    }

    /**
     * Stops the actual agent turn: cancels context assembly or the provider
     * request/tool, clears any pending approval (denied) and keeps whatever the
     * model already produced.
     */
    public void stopAgent() {
        AiUiState current = current();
        if (!current.isAgentBusy() && !assemblingAgentContext) {
            return;
        }
        agentStopRequested = true;
        if (assemblingAgentContext) {
            assemblingAgentContext = false;
            if (agentContextAssembly != null) {
                agentContextAssembly.cancel();
                agentContextAssembly = null;
            }
        }
        // The session resolves any pending decision itself as CANCELLED.
        pendingApprovalDecision = null;
        AgentSession session = agentSession;
        publish(current.toBuilder()
                .setAgentStatus(AgentStatus.STOPPED)
                .setAgentApproval(null)
                .setAgentToolRunning(false)
                .addAgentActivity(new AgentActivity(AgentActivity.Type.STOPPED,
                        getApplication().getString(R.string.ai_agent_activity_stopped),
                        null, AgentActivity.Status.PENDING, now()))
                .build());
        if (session != null) {
            session.cancel();
        }
    }

    private void onAgentUpdate(long generation, @NonNull AgentUpdate update) {
        if (cleared || generation != agentGeneration) {
            return;
        }
        AgentTask task = agentTask;
        if (task == null || !task.getId().equals(update.getTaskId())) {
            return; // another task's callback can never touch this turn
        }
        switch (update.getKind()) {
            case TEXT_DELTA:
                if (!agentStopRequested) {
                    appendAgentText(update.getText());
                }
                break;
            case STATE_CHANGED:
                onAgentState(update.getAgentState(), task);
                break;
            case APPROVAL_REQUEST:
                onAgentApproval(generation, update.getApprovalRequest());
                break;
            case TOOL_RESULT:
                onAgentToolResult(update.getToolResult());
                break;
            default:
                break;
        }
    }

    private void appendAgentText(@Nullable String delta) {
        if (delta == null || delta.isEmpty()) {
            return;
        }
        AiUiState state = current();
        String existing = state.getAgentResponse();
        String next = existing == null ? delta : existing + delta;
        publish(state.toBuilder().setAgentResponse(next).build());
    }

    private void onAgentState(@Nullable AgentState agentState, @NonNull AgentTask task) {
        if (agentState == null) {
            return;
        }
        switch (agentState) {
            case RUNNING:
                if (!agentStopRequested && current().getAgentStatus() != AgentStatus.RUNNING) {
                    publish(current().toBuilder()
                            .setAgentStatus(AgentStatus.RUNNING).build());
                }
                break;
            case WAITING_FOR_APPROVAL:
                if (!agentStopRequested) {
                    publish(current().toBuilder()
                            .setAgentStatus(AgentStatus.WAITING_CONFIRMATION).build());
                }
                break;
            case COMPLETED:
                if (agentStopRequested) {
                    return;
                }
                onAgentCompleted();
                break;
            case FAILED:
                if (agentStopRequested) {
                    return;
                }
                onAgentFailed(task);
                break;
            case CANCELLED:
                if (!agentStopRequested) {
                    agentStopRequested = true;
                    publish(current().toBuilder()
                            .setAgentStatus(AgentStatus.STOPPED)
                            .addAgentActivity(new AgentActivity(AgentActivity.Type.STOPPED,
                                    getApplication().getString(
                                            R.string.ai_agent_activity_stopped),
                                    null, AgentActivity.Status.PENDING, now()))
                            .build());
                }
                break;
            case IDLE:
            default:
                break;
        }
    }

    private void onAgentCompleted() {
        AiUiState state = current();
        String response = state.getAgentResponse();
        if (response == null || response.trim().isEmpty()) {
            publish(state.toBuilder()
                    .setAgentStatus(AgentStatus.FAILED)
                    .setAgentActivities(withActivityStatus(state.getAgentActivities(),
                            modelActivityIndex, AgentActivity.Status.FAILED))
                    .addAgentActivity(new AgentActivity(AgentActivity.Type.FAILED,
                            getApplication().getString(R.string.ai_agent_activity_failed),
                            null, AgentActivity.Status.FAILED, now()))
                    .setErrorMessage(getApplication().getString(R.string.ai_empty_response))
                    .build());
            notifyAiFailed();
            return;
        }
        AiUiState.Builder builder = state.toBuilder()
                .setAgentStatus(AgentStatus.COMPLETED)
                .setErrorMessage(null)
                .setAgentActivities(withActivityStatus(state.getAgentActivities(),
                        modelActivityIndex, AgentActivity.Status.DONE));
        builder.addAgentActivity(new AgentActivity(AgentActivity.Type.COMPLETED,
                getApplication().getString(R.string.ai_agent_activity_completed),
                null, AgentActivity.Status.DONE, now()));
        publish(builder.build());
        notifyAiCompleted();
    }

    private void onAgentFailed(@NonNull AgentTask task) {
        AiUiState state = current();
        String message = task.isTimedOut()
                ? getApplication().getString(R.string.ai_agent_timed_out)
                : failureMessage(task.getLastError() == null
                        ? AiError.of(AiErrorCode.EXECUTION_FAILED, "")
                        : task.getLastError());
        publish(state.toBuilder()
                .setAgentStatus(AgentStatus.FAILED)
                .setAgentApproval(null)
                .setAgentToolRunning(false)
                .setAgentActivities(withActivityStatus(state.getAgentActivities(),
                        modelActivityIndex, AgentActivity.Status.FAILED))
                .addAgentActivity(new AgentActivity(AgentActivity.Type.FAILED,
                        getApplication().getString(R.string.ai_agent_activity_failed),
                        null, AgentActivity.Status.FAILED, now()))
                .setErrorMessage(message)
                .build());
        notifyAiFailed();
    }

    private void onAgentApproval(long generation,
                                 @NonNull AgentApprovalRequest request) {
        if (agentStopRequested || !request.getTaskId().equals(
                agentTask == null ? "" : agentTask.getId())) {
            // A stopped or foreign turn can never wait for a decision.
            return;
        }
        AiUiState state = current();
        AgentApproval approval = new AgentApproval(++approvalTokenCounter,
                request.getToolId(), request.getToolDisplayName(), pendingToolTarget,
                request.getMissingPermissionIds(), request.getReason(), now());
        approvalActivityIndex = state.getAgentActivities().size();
        publish(state.toBuilder()
                .setAgentStatus(AgentStatus.WAITING_CONFIRMATION)
                .setAgentApproval(approval)
                .addAgentActivity(new AgentActivity(AgentActivity.Type.WAITING_CONFIRMATION,
                        getApplication().getString(R.string.ai_agent_activity_approval,
                                request.getToolDisplayName()),
                        request.getReason(), AgentActivity.Status.RUNNING, now()))
                .build());
    }

    private void onAgentToolResult(@Nullable AiToolResult result) {
        if (result == null) {
            return;
        }
        String label = pendingToolLabel == null
                ? getApplication().getString(R.string.ai_agent_tool_output_label)
                : pendingToolLabel;
        String output;
        if (result.isSuccess()) {
            output = result.getOutput() == null ? "" : result.getOutput();
        } else {
            AiError error = result.getError();
            output = error == null
                    ? getApplication().getString(R.string.ai_error_generation_failed)
                    : error.getMessage();
        }
        AgentToolRun run = new AgentToolRun(
                pendingToolId == null ? "" : pendingToolId, label, output,
                result.isSuccess(), now());
        AiUiState state = current();
        AiUiState.Builder builder = state.toBuilder()
                .setAgentApproval(null)
                .setAgentToolRunning(false)
                .setAgentToolRuns(addToolRun(state.getAgentToolRuns(), run))
                .setAgentActivities(withActivityStatus(state.getAgentActivities(),
                        toolActivityIndex,
                        result.isSuccess()
                                ? AgentActivity.Status.DONE : AgentActivity.Status.FAILED));
        if (!agentStopRequested) {
            builder.setAgentStatus(AgentStatus.COMPLETED);
        }
        publish(builder.build());
        pendingToolLabel = null;
        pendingToolTarget = null;
        pendingToolId = null;
    }

    @NonNull
    private static List<AgentToolRun> addToolRun(@NonNull List<AgentToolRun> current,
                                                 @NonNull AgentToolRun run) {
        List<AgentToolRun> next = new ArrayList<>(current.size() + 1);
        next.addAll(current);
        next.add(run);
        return next;
    }

    @NonNull
    private static List<AgentActivity> withActivityStatus(
            @NonNull List<AgentActivity> activities, int index,
            @NonNull AgentActivity.Status status) {
        if (index < 0 || index >= activities.size()) {
            return activities;
        }
        List<AgentActivity> next = new ArrayList<>(activities);
        AgentActivity old = next.get(index);
        if (old.getStatus() == status) {
            return activities;
        }
        next.set(index, new AgentActivity(old.getType(), old.getTitle(), old.getDetail(),
                status, System.currentTimeMillis()));
        return next;
    }

    private void updateAgentActivity(int index, int titleRes,
                                     @NonNull AgentActivity.Status status) {
        AiUiState state = current();
        if (index < 0 || index >= state.getAgentActivities().size()) {
            return;
        }
        List<AgentActivity> next = new ArrayList<>(state.getAgentActivities());
        AgentActivity old = next.get(index);
        if (old.getStatus() == status && old.getTitle().contentEquals(
                getApplication().getString(titleRes))) {
            return;
        }
        next.set(index, new AgentActivity(old.getType(),
                getApplication().getString(titleRes), old.getDetail(), status,
                System.currentTimeMillis()));
        publish(state.toBuilder().setAgentActivities(next).build());
    }

    /** Cancels and closes whatever turn is current; all its callbacks become stale. */
    private void abandonAgentTurn() {
        agentGeneration++;
        agentStopRequested = false;
        pendingApprovalDecision = null;
        assemblingAgentContext = false;
        if (agentContextAssembly != null) {
            agentContextAssembly.cancel();
            agentContextAssembly = null;
        }
        AgentSession session = agentSession;
        agentSession = null;
        agentTask = null;
        if (session != null) {
            session.close();
        }
        modelActivityIndex = -1;
        toolActivityIndex = -1;
        approvalActivityIndex = -1;
        pendingToolLabel = null;
        pendingToolTarget = null;
        pendingToolId = null;
    }

    private static long now() {
        return System.currentTimeMillis();
    }

    /** Approval handler that publishes on the main thread and keeps the decision. */
    private final class UiApprovalHandler implements AgentApprovalHandler {

        private final long generation;

        UiApprovalHandler(long generation) {
            this.generation = generation;
        }

        @Override
        public void onApprovalRequest(@NonNull AgentApprovalRequest request,
                                      @NonNull AgentApprovalDecision decision) {
            mainHandler.post(() -> {
                if (cleared || generation != agentGeneration) {
                    decision.deny();
                    return;
                }
                if (agentStopRequested) {
                    decision.deny();
                    return;
                }
                pendingApprovalDecision = decision;
                onAgentApproval(generation, request);
            });
        }
    }

    /** Delivers session updates on the main thread and drops stale turns. */
    private final class AgentTurnListener implements AgentListener {

        private final long generation;

        AgentTurnListener(long generation) {
            this.generation = generation;
        }

        @Override
        public void onUpdate(@NonNull AgentUpdate update) {
            if (Looper.myLooper() == Looper.getMainLooper()) {
                onAgentUpdate(generation, update);
            } else {
                mainHandler.post(() -> onAgentUpdate(generation, update));
            }
        }
    }

    /** Stops a running chat request or context assembly; partial output is kept. */
    public void stopChat() {
        if (assemblingContext) {
            assemblingContext = false;
            if (contextAssembly != null) {
                contextAssembly.cancel();
                contextAssembly = null;
            }
            publish(current().toBuilder().setGenerating(false).build());
        }
        if (chatSession != null) {
            chatSession.cancel();
        }
    }

    @Override
    protected void onCleared() {
        cleared = true;
        abandonAgentTurn();
        cancelContextAssembly();
        contextRunner.shutdown();
        if (chatSession != null) {
            chatSession.cancel();
        }
        configLoader.shutdownNow();
    }

    private void cancelContextAssembly() {
        if (contextAssembly != null) {
            contextAssembly.cancel();
            contextAssembly = null;
        }
        assemblingContext = false;
    }

    // --- Future backend boundary (AI provider / AgentService) ---

    public void setGenerating(boolean generating) {
        AiUiState current = current();
        if (current.isGenerating() == generating) {
            return;
        }
        publish(current.toBuilder().setGenerating(generating).build());
    }

    public void appendMessage(@NonNull ChatMessage message) {
        publish(current().toBuilder().addMessage(message).build());
    }

    public void setAgentStatus(@NonNull AgentStatus status) {
        AiUiState current = current();
        if (current.getAgentStatus() == status) {
            return;
        }
        publish(current.toBuilder().setAgentStatus(status).build());
    }

    public void setAgentTaskTitle(@Nullable String title) {
        publish(current().toBuilder().setAgentTaskTitle(title).build());
    }

    public void setAgentActivities(@NonNull List<AgentActivity> activities) {
        publish(current().toBuilder().setAgentActivities(activities).build());
    }

    public void addAgentActivity(@NonNull AgentActivity activity) {
        publish(current().toBuilder().addAgentActivity(activity).build());
    }

    public void setConfirmation(@Nullable AgentConfirmation confirmation) {
        publish(current().toBuilder().setConfirmation(confirmation).build());
    }

    /** Records the user's decision; no file is modified by the UI. */
    public void resolveConfirmation(boolean accepted) {
        publish(current().toBuilder().setConfirmation(null).build());
    }

    public void setAgentCommand(@Nullable String command) {
        publish(current().toBuilder().setAgentCommand(command).build());
    }

    /** Clears all agent UI state and closes any turn for a fresh task. */
    public void resetAgent() {
        AiUiState current = current();
        if (!current.isAgentActive() && current.getAgentStatus() == AgentStatus.IDLE) {
            return;
        }
        abandonAgentTurn();
        publish(current.toBuilder()
                .setAgentStatus(AgentStatus.IDLE)
                .setAgentTaskTitle(null)
                .setAgentActivities(Collections.emptyList())
                .setAgentResponse(null)
                .setAgentApproval(null)
                .setAgentToolRuns(Collections.emptyList())
                .setAgentToolRunning(false)
                .setAgentInspectAvailable(false)
                .setConfirmation(null)
                .setAgentCommand(null)
                .build());
    }

    @NonNull
    private AiUiState.Builder applyContextPreferences(
            @NonNull AiUiState.Builder builder, @NonNull AppSettings settings) {
        List<String> chips = new ArrayList<>();
        if (settings.aiProjectContext() && !workspaceName.isEmpty()) {
            chips.add(workspaceName);
        }
        if (settings.aiIncludeOpenFile()) {
            chips.add(getApplication().getString(R.string.ai_context_chip_open_file_auto));
        }
        if (settings.aiIncludeProjectFiles()) {
            int count = settings.aiProjectContextFiles(workspaceId).size();
            if (count > 0) {
                chips.add(getApplication().getString(
                        R.string.ai_context_chip_project_files_auto, count));
            }
        }
        return builder.setContextChips(chips);
    }

    @NonNull
    private AppSettings settings() {
        return AppSettings.persisted(getApplication());
    }

    @NonNull
    private AiAvailability availability() {
        return AiAvailability.evaluate(settings().aiEnabled(), registry(),
                selection().getProviderId());
    }

    @NonNull
    private AiRequest buildRequest(@NonNull AiSelectionResolver.Selection selection,
                                   @Nullable AssembledAiContext context) {
        AiRequest.Builder builder = AiRequest.builder(selection.getProviderId());
        AiProvider provider = selection.getProvider();
        if (provider != null
                && provider.getCapabilities().supportsModelSelection()
                && selection.getModelId() != null) {
            builder.modelId(selection.getModelId());
        }
        if (selection.isPerformanceSupported()) {
            builder.performanceLevel(selection.getPerformanceLevel());
        }
        if (context != null) {
            builder.context(context);
        }
        for (ChatMessage message : current().getMessages()) {
            switch (message.getRole()) {
                case USER:
                    builder.addMessage(AiMessage.user(message.getText()));
                    break;
                case ASSISTANT:
                    if (!message.isError() && !message.getText().trim().isEmpty()) {
                        builder.addMessage(AiMessage.assistant(message.getText()));
                    }
                    break;
                case GENERATING:
                default:
                    break;
            }
        }
        return builder.build();
    }

    @NonNull
    private AiSelectionResolver.Selection selection() {
        return AiSelectionResolver.resolve(registry(), workspaceConfig(),
                settings().aiProviderId(), settings().aiModelId(),
                settings().aiDefaultPerformance().getId());
    }

    @NonNull
    private WorkspaceAiConfig workspaceConfig() {
        WorkspaceRecord record = workspaceRecord;
        return record == null
                ? WorkspaceAiConfig.empty()
                : WorkspaceAiConfig.fromSettings(record.getSettings());
    }

    @NonNull
    private AiProviderRegistry registry() {
        Application application = getApplication();
        return application instanceof NxCodeApplication
                ? ((NxCodeApplication) application).getAiProviderRegistry()
                : new AiProviderRegistry();
    }

    @NonNull
    private AiUiState.Builder applySelection(@NonNull AiUiState.Builder builder) {
        AiSelectionResolver.Selection selection = selection();
        AiProvider provider = selection.getProvider();
        AiModel model = selection.getModel();
        return builder
                .setActiveProviderId(selection.getProviderId())
                .setActiveProviderName(provider == null ? "" : provider.getDisplayName())
                .setActiveModelId(model == null ? "" : model.getId())
                .setActiveModelName(model == null ? "" : model.getDisplayName())
                .setPerformanceLevel(selection.getPerformanceLevel())
                .setPerformanceSupported(selection.isPerformanceSupported())
                .setProviderFromWorkspace(selection.isProviderFromWorkspace())
                .setConfigLoaded(configLoaded)
                .setConfigProblem(configLoaded ? selection.getProblem() : null);
    }

    /**
     * Reads the workspace registry off the main thread. Results for a workspace
     * other than the current one are dropped, so switching projects never
     * applies another workspace's AI configuration.
     */
    private void loadWorkspaceConfig(@NonNull String id) {
        if (id.isEmpty()) {
            configLoading = false;
            if (!configLoaded) {
                configLoaded = true;
                publish(applySelection(current().toBuilder()).build());
            }
            return;
        }
        configLoading = true;
        configLoader.execute(() -> {
            WorkspaceRecord record = null;
            Application application = getApplication();
            if (application instanceof NxCodeApplication) {
                WorkspaceRepository repository =
                        ((NxCodeApplication) application).getWorkspaceRepository();
                if (repository != null) {
                    try {
                        record = repository.getById(id);
                    } catch (RuntimeException ignored) {
                        record = null;
                    }
                }
            }
            WorkspaceRecord loaded = record;
            mainHandler.post(() -> onWorkspaceConfigLoaded(id, loaded));
        });
    }

    private void onWorkspaceConfigLoaded(@NonNull String id,
                                         @Nullable WorkspaceRecord record) {
        if (!id.equals(workspaceId)) {
            return;
        }
        configLoading = false;
        configLoaded = true;
        workspaceRecord = record;
        publish(applySelection(current().toBuilder()).build());
    }

    /**
     * Persists the workspace's provider/model/performance choice through the
     * existing workspace manager so the manifest and registry stay in sync.
     * Credentials are never copied into workspace settings.
     */
    public void saveWorkspaceAiConfig(@Nullable String providerId,
                                      @Nullable String modelId,
                                      @Nullable AiPerformanceLevel performance) {
        Application application = getApplication();
        if (workspaceId.isEmpty() || workspaceRecord == null
                || !(application instanceof NxCodeApplication)) {
            publish(current().toBuilder()
                    .setConfigProblem(getApplication().getString(
                            R.string.ai_config_workspace_required))
                    .build());
            return;
        }
        WorkspaceManager manager = ((NxCodeApplication) application).getWorkspaceManager();
        if (manager == null) {
            publish(current().toBuilder()
                    .setConfigProblem(getApplication().getString(
                            R.string.ai_config_save_failed))
                    .build());
            return;
        }
        WorkspaceRecord base = workspaceRecord;
        WorkspaceAiConfig config = WorkspaceAiConfig.fromSettings(base.getSettings())
                .withProvider(providerId)
                .withModel(modelId)
                .withPerformance(performance);
        Map<String, String> settingsMap = config.applyTo(base.getSettings());
        WorkspaceRecord desired = base.buildUpon().settings(settingsMap).build();
        manager.updateWorkspace(desired, new WorkspaceManager.Listener<WorkspaceRecord>() {
            @Override
            public void onSuccess(@NonNull WorkspaceRecord result) {
                mainHandler.post(() -> {
                    workspaceRecord = result;
                    configLoaded = true;
                    publish(applySelection(current().toBuilder()).build());
                    configSavedEvent.setValue(true);
                });
            }

            @Override
            public void onError(@NonNull WorkspaceError error) {
                mainHandler.post(() -> publish(current().toBuilder()
                        .setConfigProblem(getApplication().getString(
                                R.string.ai_config_save_failed))
                        .build()));
            }
        });
    }

    /** Explanation for every segment that carried no content; content-free. */
    @NonNull
    private String describeContext(@NonNull AssembledAiContext context) {
        StringBuilder out = new StringBuilder();
        int shown = 0;
        for (ContextSegment segment : context.getSegments()) {
            if (segment.getOutcome() == ContextOutcome.INCLUDED
                    || segment.getOutcome() == ContextOutcome.TRUNCATED) {
                continue;
            }
            if (shown == 3) {
                out.append(", …");
                break;
            }
            if (shown > 0) {
                out.append(", ");
            }
            out.append(segment.getDescription())
                    .append(": ")
                    .append(contextReason(segment.getOutcome()));
            shown++;
        }
        return out.toString();
    }

    /** A partial-inclusion notice, or {@code null} when everything was included. */
    @Nullable
    private String describePartial(@NonNull AssembledAiContext context) {
        int included = 0;
        for (ContextSegment segment : context.getSegments()) {
            if (segment.getOutcome() == ContextOutcome.INCLUDED
                    || segment.getOutcome() == ContextOutcome.TRUNCATED) {
                included++;
            }
        }
        int total = context.getSegments().size();
        if (included == total) {
            return null;
        }
        return getApplication().getString(R.string.ai_context_partial_included,
                included, total, describeContext(context));
    }

    @NonNull
    private String contextReason(@NonNull ContextOutcome outcome) {
        switch (outcome) {
            case MISSING:
                return getApplication().getString(R.string.ai_context_reason_missing);
            case NO_PERMISSION:
                return getApplication().getString(R.string.ai_context_reason_no_permission);
            case UNREADABLE:
                return getApplication().getString(R.string.ai_context_reason_unreadable);
            case CHANGED:
                return getApplication().getString(R.string.ai_context_reason_changed);
            case EXCLUDED:
                return getApplication().getString(R.string.ai_context_reason_excluded);
            case UNSUPPORTED:
                return getApplication().getString(R.string.ai_context_reason_unsupported);
            case EMPTY:
                return getApplication().getString(R.string.ai_context_reason_empty);
            case OMITTED:
                return getApplication().getString(R.string.ai_context_reason_omitted);
            case OUT_OF_SCOPE:
                return getApplication().getString(R.string.ai_context_reason_out_of_scope);
            case CANCELLED:
                return getApplication().getString(R.string.ai_context_reason_cancelled);
            case UNAVAILABLE:
            case INCLUDED:
            case TRUNCATED:
            default:
                return getApplication().getString(R.string.ai_context_reason_unavailable);
        }
    }

    @NonNull
    private String unavailableMessage(@NonNull AiAvailability availability) {
        String local = localAvailabilityMessage(availability);
        if (local != null) {
            return local;
        }
        switch (availability.getState()) {
            case PROVIDER_NOT_FOUND:
                return getApplication().getString(R.string.ai_error_provider_missing);
            case PROVIDER_UNAVAILABLE:
                return getApplication().getString(R.string.ai_error_provider_unavailable);
            case NO_PROVIDERS:
            case PROVIDER_NOT_SELECTED:
            case DISABLED:
            default:
                return getApplication().getString(R.string.ai_provider_unavailable);
        }
    }

    @Nullable
    private String localAvailabilityMessage(@NonNull AiAvailability availability) {
        if (!(availability.getProvider() instanceof LocalAiProvider)) {
            return null;
        }
        LocalAiAvailability local =
                ((LocalAiProvider) availability.getProvider()).getAvailability();
        switch (local.getState()) {
            case RUNTIME_UNSUPPORTED:
                return getApplication().getString(R.string.ai_error_runtime_unsupported);
            case MODEL_INCOMPATIBLE:
                return getApplication().getString(R.string.ai_error_model_incompatible);
            case MODEL_MISSING:
                return getApplication().getString(R.string.ai_error_model_missing);
            case INSUFFICIENT_MEMORY:
                return getApplication().getString(R.string.ai_error_insufficient_memory);
            case SHUT_DOWN:
                return getApplication().getString(R.string.ai_error_provider_unavailable);
            case READY:
            default:
                return null;
        }
    }

    @NonNull
    private String failureMessage(@NonNull AiError error) {
        if (error.getCode() == AiErrorCode.PROVIDER_UNAVAILABLE) {
            String local = localAvailabilityMessage(availability());
            if (local != null) {
                return local;
            }
        }
        AiFailurePresentation presentation = AiFailurePresentation.of(error);
        switch (presentation.getKind()) {
            case PROVIDER_MISSING:
                return getApplication().getString(R.string.ai_error_provider_missing);
            case REQUEST_REJECTED:
                return getApplication().getString(R.string.ai_error_invalid_request);
            case GENERATION_FAILED:
                return getApplication().getString(R.string.ai_error_generation_failed);
            case DETAIL:
            default:
                String detail = presentation.getDetail();
                return detail == null
                        ? getApplication().getString(R.string.ai_error_generation_failed)
                        : getApplication().getString(R.string.ai_chat_error, detail);
        }
    }

    @Nullable
    private AiExecutor aiExecutor() {
        Application application = getApplication();
        return application instanceof NxCodeApplication
                ? ((NxCodeApplication) application).getAiExecutor() : null;
    }

    /**
     * Posts the generic completion alert. The sender applies the switches, the
     * panel visibility, the foreground state and Android's own permission; a
     * stopped or cancelled turn never reaches this path.
     */
    private void notifyAiCompleted() {
        AiNotifications notifications = aiNotifications();
        if (notifications != null) {
            notifications.notifyCompleted(screenVisible);
        }
    }

    private void notifyAiFailed() {
        AiNotifications notifications = aiNotifications();
        if (notifications != null) {
            notifications.notifyFailed(screenVisible);
        }
    }

    @Nullable
    private AiNotifications aiNotifications() {
        Application application = getApplication();
        return application instanceof NxCodeApplication
                ? ((NxCodeApplication) application).getAiNotifications() : null;
    }

    /** Applies streamed output to the conversation while keeping one bubble per response. */
    private final class ChatSessionListener implements AiChatSession.Listener {

        @Override
        public void onText(long messageId, @NonNull String accumulatedText) {
            AiUiState state = current();
            publish(state.toBuilder()
                    .setMessages(withAssistant(state.getMessages(), messageId, accumulatedText))
                    .build());
        }

        @Override
        public void onCompleted(long messageId, @NonNull String text) {
            AiUiState state = current();
            if (text.trim().isEmpty()) {
                publish(state.toBuilder()
                        .setMessages(withAssistant(state.getMessages(), messageId, null))
                        .setGenerating(false)
                        .setErrorMessage(getApplication().getString(
                                R.string.ai_empty_response))
                        .build());
                notifyAiFailed();
                return;
            }
            publish(state.toBuilder()
                    .setMessages(withAssistant(state.getMessages(), messageId, text))
                    .setGenerating(false)
                    .setErrorMessage(null)
                    .build());
            notifyAiCompleted();
        }

        @Override
        public void onFailed(long messageId, @Nullable String partialText,
                             @NonNull AiError error) {
            AiUiState state = current();
            publish(state.toBuilder()
                    .setMessages(withAssistant(state.getMessages(), messageId, partialText))
                    .setGenerating(false)
                    .setErrorMessage(failureMessage(error))
                    .build());
            notifyAiFailed();
        }

        @Override
        public void onCancelled(long messageId, @Nullable String partialText) {
            AiUiState state = current();
            publish(state.toBuilder()
                    .setMessages(withAssistant(state.getMessages(), messageId, partialText))
                    .setGenerating(false)
                    .build());
        }
    }

    @NonNull
    private static List<ChatMessage> withAssistant(@NonNull List<ChatMessage> messages,
                                                   long messageId,
                                                   @Nullable String text) {
        List<ChatMessage> copy = new ArrayList<>(messages);
        int index = -1;
        for (int i = 0; i < copy.size(); i++) {
            if (copy.get(i).getId() == messageId) {
                index = i;
                break;
            }
        }
        if (text == null || text.trim().isEmpty()) {
            if (index >= 0) {
                copy.remove(index);
            }
            return copy;
        }
        ChatMessage message = ChatMessage.assistant(messageId, text, null);
        if (index >= 0) {
            copy.set(index, message);
        } else {
            copy.add(message);
        }
        return copy;
    }

    @NonNull
    private AiUiState current() {
        AiUiState value = state.getValue();
        return value == null ? AiUiState.empty() : value;
    }

    private void publish(@NonNull AiUiState next) {
        state.setValue(next);
    }

    @NonNull
    private static String normalize(@Nullable String raw) {
        return raw == null ? "" : raw.trim();
    }
}

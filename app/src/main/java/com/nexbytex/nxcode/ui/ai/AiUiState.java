package com.nexbytex.nxcode.ui.ai;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.nexbytex.nxcode.ai.AiPerformanceLevel;
import com.nexbytex.nxcode.ai.context.AiContextAttachment;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Immutable snapshot of everything the AI screen renders. */
public final class AiUiState {

    private static final AiUiState EMPTY = new Builder().build();

    private final AiMode mode;
    private final List<ChatMessage> messages;
    private final String inputText;
    private final boolean generating;
    @Nullable
    private final String errorMessage;
    private final AgentStatus agentStatus;
    @Nullable
    private final String agentTaskTitle;
    private final List<AgentActivity> agentActivities;
    @Nullable
    private final String agentResponse;
    @Nullable
    private final AgentApproval agentApproval;
    private final List<AgentToolRun> agentToolRuns;
    private final boolean agentInspectAvailable;
    private final boolean agentToolRunning;
    @Nullable
    private final AgentConfirmation confirmation;
    @Nullable
    private final String agentCommand;
    private final List<String> contextChips;
    private final List<AiContextAttachment> attachments;
    private final boolean attachmentBusy;

    private final String activeProviderId;
    private final String activeProviderName;
    private final String activeModelId;
    private final String activeModelName;
    private final AiPerformanceLevel performanceLevel;
    private final boolean performanceSupported;
    private final boolean providerFromWorkspace;
    private final boolean configLoaded;
    @Nullable
    private final String configProblem;

    private AiUiState(@NonNull Builder builder) {
        this.mode = builder.mode;
        this.messages = Collections.unmodifiableList(new ArrayList<>(builder.messages));
        this.inputText = builder.inputText;
        this.generating = builder.generating;
        this.errorMessage = builder.errorMessage;
        this.agentStatus = builder.agentStatus;
        this.agentTaskTitle = builder.agentTaskTitle;
        this.agentActivities =
                Collections.unmodifiableList(new ArrayList<>(builder.agentActivities));
        this.agentResponse = builder.agentResponse;
        this.agentApproval = builder.agentApproval;
        this.agentToolRuns =
                Collections.unmodifiableList(new ArrayList<>(builder.agentToolRuns));
        this.agentInspectAvailable = builder.agentInspectAvailable;
        this.agentToolRunning = builder.agentToolRunning;
        this.confirmation = builder.confirmation;
        this.agentCommand = builder.agentCommand;
        this.contextChips =
                Collections.unmodifiableList(new ArrayList<>(builder.contextChips));
        this.attachments =
                Collections.unmodifiableList(new ArrayList<>(builder.attachments));
        this.attachmentBusy = builder.attachmentBusy;
        this.activeProviderId = builder.activeProviderId;
        this.activeProviderName = builder.activeProviderName;
        this.activeModelId = builder.activeModelId;
        this.activeModelName = builder.activeModelName;
        this.performanceLevel = builder.performanceLevel;
        this.performanceSupported = builder.performanceSupported;
        this.providerFromWorkspace = builder.providerFromWorkspace;
        this.configLoaded = builder.configLoaded;
        this.configProblem = builder.configProblem;
    }

    @NonNull
    public static AiUiState empty() {
        return EMPTY;
    }

    /** Starts a builder pre-populated with this state's values. */
    @NonNull
    public Builder toBuilder() {
        Builder builder = new Builder();
        builder.mode = mode;
        builder.messages = new ArrayList<>(messages);
        builder.inputText = inputText;
        builder.generating = generating;
        builder.errorMessage = errorMessage;
        builder.agentStatus = agentStatus;
        builder.agentTaskTitle = agentTaskTitle;
        builder.agentActivities = new ArrayList<>(agentActivities);
        builder.agentResponse = agentResponse;
        builder.agentApproval = agentApproval;
        builder.agentToolRuns = new ArrayList<>(agentToolRuns);
        builder.agentInspectAvailable = agentInspectAvailable;
        builder.agentToolRunning = agentToolRunning;
        builder.confirmation = confirmation;
        builder.agentCommand = agentCommand;
        builder.contextChips = new ArrayList<>(contextChips);
        builder.attachments = new ArrayList<>(attachments);
        builder.attachmentBusy = attachmentBusy;
        builder.activeProviderId = activeProviderId;
        builder.activeProviderName = activeProviderName;
        builder.activeModelId = activeModelId;
        builder.activeModelName = activeModelName;
        builder.performanceLevel = performanceLevel;
        builder.performanceSupported = performanceSupported;
        builder.providerFromWorkspace = providerFromWorkspace;
        builder.configLoaded = configLoaded;
        builder.configProblem = configProblem;
        return builder;
    }

    @NonNull
    public AiMode getMode() {
        return mode;
    }

    @NonNull
    public List<ChatMessage> getMessages() {
        return messages;
    }

    @NonNull
    public String getInputText() {
        return inputText;
    }

    public boolean isGenerating() {
        return generating;
    }

    @Nullable
    public String getErrorMessage() {
        return errorMessage;
    }

    @NonNull
    public AgentStatus getAgentStatus() {
        return agentStatus;
    }

    @Nullable
    public String getAgentTaskTitle() {
        return agentTaskTitle;
    }

    @NonNull
    public List<AgentActivity> getAgentActivities() {
        return agentActivities;
    }

    /** The model's real (possibly partial) reply text, or {@code null}. */
    @Nullable
    public String getAgentResponse() {
        return agentResponse;
    }

    /** The tool approval currently waiting for a decision, or {@code null}. */
    @Nullable
    public AgentApproval getAgentApproval() {
        return agentApproval;
    }

    /** Real tool outcomes, oldest first. */
    @NonNull
    public List<AgentToolRun> getAgentToolRuns() {
        return agentToolRuns;
    }

    /**
     * True when the task that just completed was started with an open editor
     * document, so the snapshot-inspection tool is bound and can be invoked.
     */
    public boolean isAgentInspectAvailable() {
        return agentInspectAvailable;
    }

    /** True while an explicitly invoked tool is still producing its outcome. */
    public boolean isAgentToolRunning() {
        return agentToolRunning;
    }

    @Nullable
    public AgentConfirmation getConfirmation() {
        return confirmation;
    }

    @Nullable
    public String getAgentCommand() {
        return agentCommand;
    }

    @NonNull
    public List<String> getContextChips() {
        return contextChips;
    }

    /** Explicitly attached context, in the order the user added it. */
    @NonNull
    public List<AiContextAttachment> getAttachments() {
        return attachments;
    }

    public boolean hasAttachments() {
        return !attachments.isEmpty();
    }

    /** True while picked documents are being read off the main thread. */
    public boolean isAttachmentBusy() {
        return attachmentBusy;
    }

    /** Effective provider id; empty when none is selected. */
    @NonNull
    public String getActiveProviderId() {
        return activeProviderId;
    }

    /** Provider display name; empty when none is selected. */
    @NonNull
    public String getActiveProviderName() {
        return activeProviderName;
    }

    /** Effective model id; empty when the provider has no choice. */
    @NonNull
    public String getActiveModelId() {
        return activeModelId;
    }

    /** Effective model display name; empty when the provider has no choice. */
    @NonNull
    public String getActiveModelName() {
        return activeModelName;
    }

    @NonNull
    public AiPerformanceLevel getPerformanceLevel() {
        return performanceLevel;
    }

    /** False when the provider ignores performance levels; the UI must say so. */
    public boolean isPerformanceSupported() {
        return performanceSupported;
    }

    /** True when the provider selection was stored on the workspace itself. */
    public boolean isProviderFromWorkspace() {
        return providerFromWorkspace;
    }

    /** True once the workspace's stored AI configuration has been read. */
    public boolean isConfigLoaded() {
        return configLoaded;
    }

    @Nullable
    public String getConfigProblem() {
        return configProblem;
    }

    /** True when the chat list (or generating row) should replace the empty state. */
    public boolean hasConversation() {
        return !messages.isEmpty() || generating;
    }

    /** True when the agent panel has anything beyond its empty state. */
    public boolean isAgentActive() {
        return agentStatus != AgentStatus.IDLE
                || !agentActivities.isEmpty()
                || agentResponse != null
                || agentApproval != null
                || !agentToolRuns.isEmpty()
                || confirmation != null
                || agentCommand != null;
    }

    /** True while the agent owns the turn and new submissions must be refused. */
    public boolean isAgentBusy() {
        return agentStatus == AgentStatus.RUNNING
                || agentStatus == AgentStatus.WAITING_CONFIRMATION
                || agentToolRunning;
    }

    /**
     * Tools can run only against a completed task, before another task starts,
     * while no approval is pending and no earlier tool is still running.
     */
    public boolean areAgentToolsEnabled() {
        return agentStatus == AgentStatus.COMPLETED
                && agentApproval == null
                && !agentToolRunning;
    }

    /** Stop is only offered while an agent task is in flight. */
    public boolean isStopVisible() {
        return agentStatus == AgentStatus.RUNNING
                || agentStatus == AgentStatus.WAITING_CONFIRMATION;
    }

    /** Immutable builder for {@link AiUiState}. */
    public static final class Builder {

        private AiMode mode = AiMode.CHAT;
        private List<ChatMessage> messages = new ArrayList<>();
        private String inputText = "";
        private boolean generating;
        @Nullable
        private String errorMessage;
        private AgentStatus agentStatus = AgentStatus.IDLE;
        @Nullable
        private String agentTaskTitle;
        private List<AgentActivity> agentActivities = new ArrayList<>();
        @Nullable
        private String agentResponse;
        @Nullable
        private AgentApproval agentApproval;
        private List<AgentToolRun> agentToolRuns = new ArrayList<>();
        private boolean agentInspectAvailable;
        private boolean agentToolRunning;
        @Nullable
        private AgentConfirmation confirmation;
        @Nullable
        private String agentCommand;
        private List<String> contextChips = new ArrayList<>();
        private List<AiContextAttachment> attachments = new ArrayList<>();
        private boolean attachmentBusy;
        private String activeProviderId = "";
        private String activeProviderName = "";
        private String activeModelId = "";
        private String activeModelName = "";
        private AiPerformanceLevel performanceLevel = AiPerformanceLevel.BALANCED;
        private boolean performanceSupported;
        private boolean providerFromWorkspace;
        private boolean configLoaded;
        @Nullable
        private String configProblem;

        @NonNull
        public Builder setMode(@NonNull AiMode value) {
            mode = value;
            return this;
        }

        @NonNull
        public Builder setMessages(@NonNull List<ChatMessage> value) {
            messages = new ArrayList<>(value);
            return this;
        }

        @NonNull
        public Builder addMessage(@NonNull ChatMessage value) {
            messages.add(value);
            return this;
        }

        @NonNull
        public Builder setInputText(@NonNull String value) {
            inputText = value;
            return this;
        }

        @NonNull
        public Builder setGenerating(boolean value) {
            generating = value;
            return this;
        }

        @NonNull
        public Builder setErrorMessage(@Nullable String value) {
            errorMessage = value;
            return this;
        }

        @NonNull
        public Builder setAgentStatus(@NonNull AgentStatus value) {
            agentStatus = value;
            return this;
        }

        @NonNull
        public Builder setAgentTaskTitle(@Nullable String value) {
            agentTaskTitle = value;
            return this;
        }

        @NonNull
        public Builder setAgentActivities(@NonNull List<AgentActivity> value) {
            agentActivities = new ArrayList<>(value);
            return this;
        }

        @NonNull
        public Builder addAgentActivity(@NonNull AgentActivity value) {
            agentActivities.add(value);
            return this;
        }

        @NonNull
        public Builder setAgentResponse(@Nullable String value) {
            agentResponse = value;
            return this;
        }

        @NonNull
        public Builder setAgentApproval(@Nullable AgentApproval value) {
            agentApproval = value;
            return this;
        }

        @NonNull
        public Builder setAgentToolRuns(@NonNull List<AgentToolRun> value) {
            agentToolRuns = new ArrayList<>(value);
            return this;
        }

        @NonNull
        public Builder addAgentToolRun(@NonNull AgentToolRun value) {
            agentToolRuns.add(value);
            return this;
        }

        @NonNull
        public Builder setAgentInspectAvailable(boolean value) {
            agentInspectAvailable = value;
            return this;
        }

        @NonNull
        public Builder setAgentToolRunning(boolean value) {
            agentToolRunning = value;
            return this;
        }

        @NonNull
        public Builder setConfirmation(@Nullable AgentConfirmation value) {
            confirmation = value;
            return this;
        }

        @NonNull
        public Builder setAgentCommand(@Nullable String value) {
            agentCommand = value;
            return this;
        }

        @NonNull
        public Builder setContextChips(@NonNull List<String> value) {
            contextChips = new ArrayList<>(value);
            return this;
        }

        @NonNull
        public Builder setAttachments(@NonNull List<AiContextAttachment> value) {
            attachments = new ArrayList<>(value);
            return this;
        }

        @NonNull
        public Builder setAttachmentBusy(boolean value) {
            attachmentBusy = value;
            return this;
        }

        @NonNull
        public Builder setActiveProviderId(@NonNull String value) {
            activeProviderId = value;
            return this;
        }

        @NonNull
        public Builder setActiveProviderName(@NonNull String value) {
            activeProviderName = value;
            return this;
        }

        @NonNull
        public Builder setActiveModelId(@NonNull String value) {
            activeModelId = value;
            return this;
        }

        @NonNull
        public Builder setActiveModelName(@NonNull String value) {
            activeModelName = value;
            return this;
        }

        @NonNull
        public Builder setPerformanceLevel(@NonNull AiPerformanceLevel value) {
            performanceLevel = value;
            return this;
        }

        @NonNull
        public Builder setPerformanceSupported(boolean value) {
            performanceSupported = value;
            return this;
        }

        @NonNull
        public Builder setProviderFromWorkspace(boolean value) {
            providerFromWorkspace = value;
            return this;
        }

        @NonNull
        public Builder setConfigLoaded(boolean value) {
            configLoaded = value;
            return this;
        }

        @NonNull
        public Builder setConfigProblem(@Nullable String value) {
            configProblem = value;
            return this;
        }

        @NonNull
        public AiUiState build() {
            return new AiUiState(this);
        }
    }
}

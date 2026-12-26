package com.nexbytex.nxcode.ai.agent;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.nexbytex.nxcode.ai.AiError;
import com.nexbytex.nxcode.ai.AiErrorCode;
import com.nexbytex.nxcode.ai.AiExecution;
import com.nexbytex.nxcode.ai.AiExecutor;
import com.nexbytex.nxcode.ai.AiMessage;
import com.nexbytex.nxcode.ai.AiPerformanceLevel;
import com.nexbytex.nxcode.ai.AiProvider;
import com.nexbytex.nxcode.ai.AiProviderCapabilities;
import com.nexbytex.nxcode.ai.AiProviderRegistry;
import com.nexbytex.nxcode.ai.AiRequest;
import com.nexbytex.nxcode.ai.AiRole;
import com.nexbytex.nxcode.ai.AiStreamEvent;
import com.nexbytex.nxcode.ai.AiStreamListener;
import com.nexbytex.nxcode.ai.AiTool;
import com.nexbytex.nxcode.ai.AiToolInvocation;
import com.nexbytex.nxcode.ai.AiToolPermission;
import com.nexbytex.nxcode.ai.AiToolPermissionPolicy;
import com.nexbytex.nxcode.ai.AiToolRegistry;
import com.nexbytex.nxcode.ai.AiToolResult;
import com.nexbytex.nxcode.ai.AiToolRunner;
import com.nexbytex.nxcode.ai.context.AiContextAssembler;
import com.nexbytex.nxcode.ai.context.AssembledAiContext;
import com.nexbytex.nxcode.ai.context.AssemblableContextSource;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * The controlled agent orchestrator (Step 10): one bounded provider turn per
 * task, user-invoked tools only, deny-by-default permissions, explicit states,
 * deterministic cancellation, timeout and cleanup.
 *
 * <p><b>No model-driven tool calling.</b> No current provider exposes
 * structured tool requests (see {@link AgentCapabilities}), so ordinary model
 * text is never parsed as tool calls. Tools run only when the user invokes
 * them through {@link #executeTool}.</p>
 *
 * <p>Threading: {@code submitTask}/{@code executeTool} enqueue work on the
 * session worker (an owned daemon thread by default) and never block the
 * caller; updates arrive on the callback executor (direct by default) in
 * order and stop once the turn reaches a terminal state — exactly one
 * terminal {@code STATE_CHANGED} update per turn, always delivered. Conversation,
 * budget and approval state are guarded by a single lock.</p>
 */
public final class AgentSession implements AutoCloseable {

    /** Static, sanitized messages — never built from user/model/tool content. */
    private static final String MSG_SHUTDOWN = "The agent session has been shut down";
    private static final String MSG_CANCELLED = "The agent task was cancelled";
    private static final String MSG_NO_COMPLETED_TASK =
            "Tools can run only after a completed task";
    private static final String MSG_APPROVAL_PENDING =
            "Another approval is already waiting for a decision";
    private static final String MSG_TOOL_BUDGET =
            "This task's tool-call budget is exhausted";
    private static final String MSG_PERMISSION_DENIED =
            "Missing tool permission — grant it to continue";
    private static final String MSG_TIMEOUT =
            "The agent task exceeded its time limit";
    private static final String MSG_ITERATION_LIMIT =
            "The agent task exceeded its iteration limit";
    private static final String MSG_EMPTY_TASK = "The task text is empty";
    private static final String MSG_EXECUTOR_REJECTED =
            "The AI executor rejected the request";
    private static final String MSG_APPROVAL_HANDLER_FAILED =
            "The approval handler failed to respond";
    private static final String APPROVAL_REASON =
            "The invoked tool needs additional permissions";

    private static final String TRUNCATION_MARK = "\n… [truncated]";

    private final String providerId;
    private final AiProviderRegistry providerRegistry;
    private final AiExecutor executor;
    private final AiToolRegistry toolRegistry;
    private final AiToolRunner toolRunner;
    private final AiToolPermissionPolicy permissionPolicy;
    private final AgentConfig config;
    @Nullable
    private final AgentApprovalHandler approvalHandler;
    private final AiContextAssembler contextAssembler;
    @Nullable
    private final String modelId;
    @Nullable
    private final AiPerformanceLevel performanceLevel;

    private final Executor worker;
    @Nullable
    private final ExecutorService ownedWorker;
    private final Executor callbackExecutor;
    private final ScheduledExecutorService scheduler;
    @Nullable
    private final ScheduledExecutorService ownedScheduler;

    private final Object lock = new Object();
    private final List<AiMessage> conversation = new ArrayList<>();
    private AgentTask activeTask;
    private PendingApproval pendingApproval;
    private int trimmedMessages;
    private boolean shutdown;

    private AgentSession(Builder builder) {
        this.providerId = builder.providerId;
        this.providerRegistry = builder.providerRegistry;
        this.executor = builder.executor;
        this.toolRegistry = builder.toolRegistry;
        this.toolRunner = builder.toolRunner;
        this.permissionPolicy = builder.permissionPolicy;
        this.config = builder.config;
        this.approvalHandler = builder.approvalHandler;
        this.contextAssembler = builder.contextAssembler == null
                ? new AiContextAssembler() : builder.contextAssembler;
        this.modelId = builder.modelId;
        this.performanceLevel = builder.performanceLevel;
        this.callbackExecutor = builder.callbackExecutor == null
                ? Runnable::run : builder.callbackExecutor;
        if (builder.worker == null) {
            this.ownedWorker = Executors.newSingleThreadExecutor(runnable -> {
                Thread thread = new Thread(runnable, "nx-agent");
                thread.setDaemon(true);
                return thread;
            });
            this.worker = this.ownedWorker;
        } else {
            this.ownedWorker = null;
            this.worker = builder.worker;
        }
        if (builder.scheduler == null) {
            this.ownedScheduler = Executors.newSingleThreadScheduledExecutor(runnable -> {
                Thread thread = new Thread(runnable, "nx-agent-timer");
                thread.setDaemon(true);
                return thread;
            });
            this.scheduler = this.ownedScheduler;
        } else {
            this.ownedScheduler = null;
            this.scheduler = builder.scheduler;
        }
    }

    @NonNull
    public static Builder builder(@NonNull String providerId,
                                  @NonNull AiProviderRegistry providerRegistry,
                                  @NonNull AiExecutor executor,
                                  @NonNull AiToolRegistry toolRegistry,
                                  @NonNull AiToolRunner toolRunner,
                                  @NonNull AiToolPermissionPolicy permissionPolicy) {
        return new Builder(providerId, providerRegistry, executor, toolRegistry,
                toolRunner, permissionPolicy);
    }

    // ------------------------------------------------------------ public API

    @NonNull
    public AgentCapabilities getCapabilities() {
        return AgentCapabilities.current();
    }

    /**
     * {@link AgentState#WAITING_FOR_APPROVAL} while an approval is pending;
     * otherwise the active task's state, or {@link AgentState#IDLE}.
     */
    @NonNull
    public AgentState getState() {
        synchronized (lock) {
            if (pendingApproval != null) {
                return AgentState.WAITING_FOR_APPROVAL;
            }
            return activeTask == null ? AgentState.IDLE : activeTask.getState();
        }
    }

    @Nullable
    public AgentTask getActiveTask() {
        synchronized (lock) {
            return activeTask;
        }
    }

    /** Unmodifiable snapshot of the bounded conversation. */
    @NonNull
    public List<AiMessage> getConversation() {
        synchronized (lock) {
            return Collections.unmodifiableList(new ArrayList<>(conversation));
        }
    }

    public void clearConversation() {
        synchronized (lock) {
            conversation.clear();
            trimmedMessages = 0;
        }
    }

    /** How many of the oldest messages were dropped by the size bound. */
    public int getTrimmedMessageCount() {
        synchronized (lock) {
            return trimmedMessages;
        }
    }

    /**
     * Submits one user task as a bounded provider turn. The task starts in
     * {@code RUNNING} and ends in exactly one terminal state; updates are
     * delivered to {@code listener} in order.
     *
     * @throws IllegalStateException when the session is shut down or another
     *                               task is still running
     */
    @NonNull
    public AgentTask submitTask(@NonNull String taskText,
                                @Nullable List<? extends AssemblableContextSource> sources,
                                @Nullable String workspaceId,
                                @NonNull AgentListener listener) {
        Objects.requireNonNull(taskText, "taskText");
        Objects.requireNonNull(listener, "listener");
        List<? extends AssemblableContextSource> sourcesCopy =
                sources == null ? null : new ArrayList<>(sources);
        return submit(taskText, sourcesCopy, null, workspaceId, listener);
    }

    /**
     * Submits one user task with context that was already assembled elsewhere
     * (for example the assistant's Phase 5/6 attachment snapshot). The supplied
     * context is used verbatim and no source is read again.
     *
     * @throws IllegalStateException when the session is shut down or another
     *                               task is still running
     */
    @NonNull
    public AgentTask submitPreparedTask(@NonNull String taskText,
                                        @Nullable AssembledAiContext context,
                                        @Nullable String workspaceId,
                                        @NonNull AgentListener listener) {
        Objects.requireNonNull(taskText, "taskText");
        Objects.requireNonNull(listener, "listener");
        return submit(taskText, null, context, workspaceId, listener);
    }

    @NonNull
    private AgentTask submit(@NonNull String taskText,
                             @Nullable List<? extends AssemblableContextSource> sources,
                             @Nullable AssembledAiContext preparedContext,
                             @Nullable String workspaceId,
                             @NonNull AgentListener listener) {
        AgentTask task = new AgentTask();
        synchronized (lock) {
            if (shutdown) {
                throw new IllegalStateException(MSG_SHUTDOWN);
            }
            if (activeTask != null) {
                throw new IllegalStateException("An agent task is already running");
            }
            activeTask = task;
        }
        task.transition(AgentState.RUNNING);
        deliver(listener, AgentUpdate.stateChanged(task.getId(), AgentState.RUNNING));
        if (taskText.trim().isEmpty()) {
            finishTask(task, AgentState.FAILED,
                    AiError.of(AiErrorCode.INVALID_REQUEST, MSG_EMPTY_TASK), listener);
            return task;
        }
        final String text = taskText.trim();
        safeWorkerExecute(
                () -> runTask(task, text, sources, preparedContext, workspaceId, listener),
                () -> finishTask(task, AgentState.FAILED,
                        AiError.of(AiErrorCode.EXECUTION_FAILED, MSG_SHUTDOWN), listener));
        return task;
    }

    /**
     * Invokes one explicitly user-selected tool for a completed task. The
     * outcome (success or a structured failure) is delivered as a
     * {@code TOOL_RESULT} update; permissions are checked deny-by-default and
     * the approval handler gates any ungranted permission. Never blocks the
     * caller and never executes tool code on a denied permission.
     */
    public void executeTool(@NonNull AgentTask task,
                            @NonNull AiToolInvocation invocation,
                            @NonNull AgentListener listener) {
        Objects.requireNonNull(task, "task");
        Objects.requireNonNull(invocation, "invocation");
        Objects.requireNonNull(listener, "listener");
        safeWorkerExecute(
                () -> runTool(task, invocation, listener),
                () -> deliver(listener, AgentUpdate.toolResult(task.getId(), invocation,
                        AiToolResult.failure(
                                AiError.of(AiErrorCode.CANCELLED, MSG_SHUTDOWN)))));
    }

    /**
     * Cancels the active task (resolving any pending approval as denied). The
     * task ends in {@code CANCELLED}; safe from any thread, idempotent.
     */
    public void cancel() {
        AgentTask task;
        PendingApproval approval;
        synchronized (lock) {
            task = activeTask;
            approval = pendingApproval;
        }
        if (approval != null) {
            approval.resolveDenied(AiErrorCode.CANCELLED, MSG_CANCELLED);
        }
        if (task != null) {
            task.cancel();
        }
    }

    /** Cancels everything and releases owned executors; idempotent. */
    @Override
    public void close() {
        AgentTask task;
        PendingApproval approval;
        synchronized (lock) {
            if (shutdown) {
                return;
            }
            task = activeTask;
            approval = pendingApproval;
            // Resolve/cancel before flipping the shutdown flag so the terminal
            // updates of this deterministic cleanup still go out.
            if (approval != null) {
                approval.resolveDenied(AiErrorCode.CANCELLED, MSG_SHUTDOWN);
            }
            if (task != null) {
                task.cancel();
            }
            shutdown = true;
        }
        if (ownedWorker != null) {
            ownedWorker.shutdownNow();
        }
        if (ownedScheduler != null) {
            ownedScheduler.shutdownNow();
        }
    }

    // ---------------------------------------------------------- task pipeline

    private void runTask(AgentTask task, String taskText,
                         @Nullable List<? extends AssemblableContextSource> sources,
                         @Nullable AssembledAiContext preparedContext,
                         @Nullable String workspaceId,
                         AgentListener listener) {
        if (task.getCancellation().isCancelled()) {
            finishTask(task, AgentState.CANCELLED, null, listener);
            return;
        }
        if (preparedContext != null) {
            task.setContext(preparedContext);
        } else if (sources != null && !sources.isEmpty()) {
            AssembledAiContext context =
                    contextAssembler.assemble(sources, workspaceId, task.getCancellation());
            task.setContext(context);
            if (context.isCancelled() || task.getCancellation().isCancelled()) {
                finishTask(task, AgentState.CANCELLED, null, listener);
                return;
            }
        }
        AiProvider provider = providerRegistry.find(providerId);
        if (provider == null) {
            finishTask(task, AgentState.FAILED, AiError.of(
                    AiErrorCode.PROVIDER_NOT_FOUND,
                    "No AI provider registered with id \"" + providerId + "\""), listener);
            return;
        }
        if (!provider.isAvailable()) {
            finishTask(task, AgentState.FAILED, AiError.of(
                    AiErrorCode.PROVIDER_UNAVAILABLE,
                    "AI provider \"" + provider.getId() + "\" is not available"), listener);
            return;
        }
        // The iteration bound is enforced even though today exactly one turn
        // runs per task (no provider reports structured tool requests).
        if (task.getIterations() + 1 > config.getMaxIterationsPerTask()) {
            finishTask(task, AgentState.FAILED,
                    AiError.of(AiErrorCode.EXECUTION_FAILED, MSG_ITERATION_LIMIT), listener);
            return;
        }
        task.beginIteration();

        List<AiMessage> messages = new ArrayList<>(getConversationSnapshot());
        messages.add(AiMessage.user(capped(taskText, config.getMaxMessageChars())));

        AiRequest.Builder requestBuilder = AiRequest.builder(providerId)
                .context(task.getAssembledContext());
        AiProviderCapabilities capabilities = provider.getCapabilities();
        if (modelId != null && capabilities.supportsModelSelection()) {
            requestBuilder.modelId(modelId);
        }
        if (performanceLevel != null && capabilities.supportsPerformanceLevels()) {
            requestBuilder.performanceLevel(performanceLevel);
        }
        for (AiMessage message : messages) {
            requestBuilder.addMessage(message);
        }
        AiRequest request = requestBuilder.build();

        AiExecution execution;
        try {
            execution = executor.submit(request, event -> {
                switch (event.getKind()) {
                    case TEXT_DELTA: {
                        String delta = event.getText();
                        if (!task.getState().isTerminal()
                                && !task.getCancellation().isCancelled()
                                && delta != null && !delta.isEmpty()) {
                            deliver(listener,
                                    AgentUpdate.textDelta(task.getId(), delta));
                        }
                        break;
                    }
                    case COMPLETED: {
                        if (task.getState().isTerminal()) {
                            break;
                        }
                        String reply = event.getResponse() == null
                                ? "" : event.getResponse().getText();
                        appendMessage(AiMessage.assistant(
                                capped(reply, config.getMaxMessageChars())));
                        finishTask(task, AgentState.COMPLETED, null, listener);
                        break;
                    }
                    case FAILED: {
                        AiError error = event.getError() != null
                                ? event.getError()
                                : AiError.of(AiErrorCode.EXECUTION_FAILED,
                                        "The AI provider failed");
                        finishTask(task, AgentState.FAILED, error, listener);
                        break;
                    }
                    case CANCELLED: {
                        // A timeout cancels the execution too — report it as the
                        // deterministic FAILED-by-timeout, not as user cancellation.
                        if (task.isTimedOut()) {
                            finishTask(task, AgentState.FAILED,
                                    AiError.of(AiErrorCode.EXECUTION_FAILED, MSG_TIMEOUT),
                                    listener);
                        } else {
                            finishTask(task, AgentState.CANCELLED, null, listener);
                        }
                        break;
                    }
                    case STARTED:
                    default:
                        break;
                }
            });
        } catch (IllegalStateException rejected) {
            finishTask(task, AgentState.FAILED, AiError.wrap(
                    AiErrorCode.EXECUTION_FAILED, MSG_EXECUTOR_REJECTED, rejected), listener);
            return;
        }
        task.setExecution(execution);
        if (task.getCancellation().isCancelled()) {
            // Cancelled between the pre-check and submit: make sure the
            // execution stops and the terminal state still arrives.
            execution.cancel();
            return;
        }
        scheduleTimeout(task, listener);
    }

    private void scheduleTimeout(AgentTask task, AgentListener listener) {
        try {
            ScheduledFuture<?> future = scheduler.schedule(() -> {
                if (task.getState().isTerminal()) {
                    return;
                }
                task.markTimedOut();
                AiExecution inFlight = task.getExecution();
                if (inFlight != null) {
                    // The CANCELLED event handler sees isTimedOut and reports
                    // FAILED either way — deterministic outcome.
                    inFlight.cancel();
                } else {
                    task.getCancellation().cancel();
                }
                finishTask(task, AgentState.FAILED,
                        AiError.of(AiErrorCode.EXECUTION_FAILED, MSG_TIMEOUT), listener);
            }, config.getTaskTimeoutMs(), TimeUnit.MILLISECONDS);
            task.setTimeoutFuture(future);
            if (task.getState().isTerminal()) {
                // The turn ended while the timeout was being scheduled.
                task.clearTimeout();
            }
        } catch (RejectedExecutionException ignored) {
            // Session is closing; the task's cancellation delivers its state.
        }
    }

    private void finishTask(AgentTask task, AgentState terminal,
                            @Nullable AiError error, AgentListener listener) {
        task.clearTimeout();
        if (!task.finish(terminal, error)) {
            return; // another finisher won — exactly one terminal update
        }
        synchronized (lock) {
            if (activeTask == task) {
                activeTask = null;
            }
        }
        deliver(listener, AgentUpdate.stateChanged(task.getId(), terminal));
    }

    // -------------------------------------------------------- tool pipeline

    private void runTool(AgentTask task, AiToolInvocation invocation,
                         AgentListener listener) {
        if (task.getState() != AgentState.COMPLETED) {
            deliverToolFailure(task, invocation, listener,
                    AiError.of(AiErrorCode.INVALID_REQUEST, MSG_NO_COMPLETED_TASK));
            return;
        }
        if (!task.tryConsumeToolCall(config.getMaxToolCallsPerTask())) {
            deliverToolFailure(task, invocation, listener,
                    AiError.of(AiErrorCode.INVALID_REQUEST, MSG_TOOL_BUDGET));
            return;
        }
        AiTool tool = toolRegistry.find(invocation.getToolId());
        if (tool == null) {
            // The runner produces the structured TOOL_NOT_FOUND failure.
            deliver(listener, AgentUpdate.toolResult(task.getId(), invocation,
                    toolRunner.invoke(invocation, permissionPolicy)));
            return;
        }
        Set<AiToolPermission> missing = missingPermissions(tool.getRequiredPermissions());
        if (!missing.isEmpty()) {
            if (approvalHandler == null) {
                deliverToolFailure(task, invocation, listener,
                        AiError.of(AiErrorCode.PERMISSION_DENIED, MSG_PERMISSION_DENIED));
                return;
            }
            beginApproval(task, invocation, tool, missing, listener);
            return;
        }
        AiToolResult result = toolRunner.invoke(invocation, permissionPolicy);
        recordToolResult(task, invocation, result);
        deliver(listener, AgentUpdate.toolResult(task.getId(), invocation, result));
    }

    private void beginApproval(AgentTask task, AiToolInvocation invocation,
                               AiTool tool, Set<AiToolPermission> missing,
                               AgentListener listener) {
        AgentApprovalRequest request = new AgentApprovalRequest(
                task.getId(), tool.getId(), tool.getDisplayName(), missing,
                APPROVAL_REASON);
        PendingApproval pending = new PendingApproval(task, invocation, listener, missing);
        synchronized (lock) {
            if (shutdown) {
                pending.resolveDenied(AiErrorCode.CANCELLED, MSG_SHUTDOWN);
                return;
            }
            if (pendingApproval != null) {
                pending.resolveDenied(AiErrorCode.INVALID_REQUEST, MSG_APPROVAL_PENDING);
                return;
            }
            pendingApproval = pending;
        }
        deliver(listener, AgentUpdate.stateChanged(task.getId(),
                AgentState.WAITING_FOR_APPROVAL));
        deliver(listener, AgentUpdate.approvalRequested(task.getId(), request));
        try {
            approvalHandler.onApprovalRequest(request, pending);
        } catch (RuntimeException handlerFailure) {
            // First-wins: a handler that already decided is unaffected.
            pending.resolveDenied(AiErrorCode.PERMISSION_DENIED,
                    MSG_APPROVAL_HANDLER_FAILED);
        }
    }

    @NonNull
    private Set<AiToolPermission> missingPermissions(
            @Nullable Set<AiToolPermission> required) {
        Set<AiToolPermission> missing = new LinkedHashSet<>();
        if (required == null) {
            return missing;
        }
        for (AiToolPermission permission : required) {
            if (permission == null || !permissionPolicy.isGranted(permission)) {
                missing.add(permission);
            }
        }
        return missing;
    }

    private void deliverToolFailure(AgentTask task, AiToolInvocation invocation,
                                    AgentListener listener, AiError error) {
        deliver(listener, AgentUpdate.toolResult(task.getId(), invocation,
                AiToolResult.failure(error)));
    }

    /** Records a tool outcome in the bounded conversation for later turns. */
    private void recordToolResult(AgentTask task, AiToolInvocation invocation,
                                  AiToolResult result) {
        String id = invocation.getToolId();
        String content;
        if (result.isSuccess()) {
            content = "Tool \"" + id + "\" result:\n"
                    + capped(result.getOutput() == null ? "" : result.getOutput(),
                    config.getMaxToolOutputChars());
        } else {
            AiError error = result.getError();
            content = "Tool \"" + id + "\" failed: "
                    + (error == null ? "unknown error" : error.getMessage());
        }
        appendMessage(AiMessage.of(AiRole.TOOL,
                capped(content, config.getMaxToolOutputChars() + 64)));
    }

    // ------------------------------------------------------------- internals

    /** The user's grant/deny decision; first call wins, safe from any thread. */
    private final class PendingApproval implements AgentApprovalDecision {

        private final AgentTask task;
        private final AiToolInvocation invocation;
        private final AgentListener listener;
        private final Set<AiToolPermission> missing;
        private final AtomicBoolean resolved = new AtomicBoolean(false);

        PendingApproval(AgentTask task, AiToolInvocation invocation,
                        AgentListener listener, Set<AiToolPermission> missing) {
            this.task = task;
            this.invocation = invocation;
            this.listener = listener;
            this.missing = missing;
        }

        @Override
        public void grant() {
            if (!resolved.compareAndSet(false, true)) {
                return;
            }
            clearPending(this);
            deliver(listener,
                    AgentUpdate.stateChanged(task.getId(), task.getState()));
            safeWorkerExecute(() -> {
                // Grant exactly the permissions the user approved — nothing else.
                for (AiToolPermission permission : missing) {
                    permissionPolicy.grant(permission);
                }
                AiToolResult result = toolRunner.invoke(invocation, permissionPolicy);
                recordToolResult(task, invocation, result);
                deliver(listener,
                        AgentUpdate.toolResult(task.getId(), invocation, result));
            }, () -> deliverToolFailure(task, invocation, listener,
                    AiError.of(AiErrorCode.CANCELLED, MSG_SHUTDOWN)));
        }

        @Override
        public void deny() {
            resolveDenied(AiErrorCode.PERMISSION_DENIED, MSG_PERMISSION_DENIED);
        }

        void resolveDenied(@NonNull AiErrorCode code, @NonNull String message) {
            if (!resolved.compareAndSet(false, true)) {
                return;
            }
            clearPending(this);
            deliver(listener,
                    AgentUpdate.stateChanged(task.getId(), task.getState()));
            deliverToolFailure(task, invocation, listener, AiError.of(code, message));
        }
    }

    private void clearPending(PendingApproval approval) {
        synchronized (lock) {
            if (pendingApproval == approval) {
                pendingApproval = null;
            }
        }
    }

    private void appendMessage(AiMessage message) {
        synchronized (lock) {
            conversation.add(message);
            while (conversation.size() > config.getMaxConversationMessages()) {
                conversation.remove(0);
                trimmedMessages++;
            }
        }
    }

    @NonNull
    private List<AiMessage> getConversationSnapshot() {
        synchronized (lock) {
            return new ArrayList<>(conversation);
        }
    }

    @NonNull
    private static String capped(@Nullable String text, int maxChars) {
        String value = text == null ? "" : text;
        if (value.length() <= maxChars) {
            return value;
        }
        return value.substring(0, maxChars) + TRUNCATION_MARK;
    }

    /**
     * Delivers one update on the callback executor. After {@link #close()} only
     * terminal {@code STATE_CHANGED} updates pass, so a turn cancelled by
     * cleanup still reports its final state while late stragglers are dropped.
     */
    private void deliver(AgentListener listener, AgentUpdate update) {
        synchronized (lock) {
            boolean terminalStateUpdate = update.getKind() == AgentUpdate.Kind.STATE_CHANGED
                    && update.getAgentState() != null
                    && update.getAgentState().isTerminal();
            if (shutdown && !terminalStateUpdate) {
                return;
            }
        }
        try {
            callbackExecutor.execute(() -> listener.onUpdate(update));
        } catch (RejectedExecutionException ignored) {
            // Callback executor is gone; nothing sensible left to do.
        }
    }

    private void safeWorkerExecute(Runnable work, Runnable rejectedFallback) {
        try {
            worker.execute(work);
        } catch (RejectedExecutionException rejected) {
            rejectedFallback.run();
        }
    }

    // --------------------------------------------------------------- builder

    /** Fluent builder; see the {@code AgentSession.builder(...)} entry point. */
    public static final class Builder {

        private final String providerId;
        private final AiProviderRegistry providerRegistry;
        private final AiExecutor executor;
        private final AiToolRegistry toolRegistry;
        private final AiToolRunner toolRunner;
        private final AiToolPermissionPolicy permissionPolicy;

        private AgentConfig config = AgentConfig.defaults();
        private AgentApprovalHandler approvalHandler;
        private Executor worker;
        private Executor callbackExecutor;
        private ScheduledExecutorService scheduler;
        private AiContextAssembler contextAssembler;
        private String modelId;
        private AiPerformanceLevel performanceLevel;

        private Builder(String providerId, AiProviderRegistry providerRegistry,
                        AiExecutor executor, AiToolRegistry toolRegistry,
                        AiToolRunner toolRunner, AiToolPermissionPolicy permissionPolicy) {
            this.providerId = Objects.requireNonNull(providerId, "providerId");
            this.providerRegistry = Objects.requireNonNull(providerRegistry,
                    "providerRegistry");
            this.executor = Objects.requireNonNull(executor, "executor");
            this.toolRegistry = Objects.requireNonNull(toolRegistry, "toolRegistry");
            this.toolRunner = Objects.requireNonNull(toolRunner, "toolRunner");
            this.permissionPolicy = Objects.requireNonNull(permissionPolicy,
                    "permissionPolicy");
        }

        @NonNull
        public Builder config(@NonNull AgentConfig config) {
            this.config = Objects.requireNonNull(config, "config");
            return this;
        }

        /** {@code null} (the default) denies every approval. */
        @NonNull
        public Builder approvalHandler(@Nullable AgentApprovalHandler handler) {
            this.approvalHandler = handler;
            return this;
        }

        /** {@code null} (the default) creates an owned daemon worker thread. */
        @NonNull
        public Builder worker(@Nullable Executor worker) {
            this.worker = worker;
            return this;
        }

        /** {@code null} (the default) delivers updates directly. */
        @NonNull
        public Builder callbackExecutor(@Nullable Executor callbackExecutor) {
            this.callbackExecutor = callbackExecutor;
            return this;
        }

        /** {@code null} (the default) creates an owned daemon timer thread. */
        @NonNull
        public Builder scheduler(@Nullable ScheduledExecutorService scheduler) {
            this.scheduler = scheduler;
            return this;
        }

        @NonNull
        public Builder contextAssembler(@Nullable AiContextAssembler assembler) {
            this.contextAssembler = assembler;
            return this;
        }

        /**
         * Provider model for this session's requests; applied only when the
         * resolved provider actually supports model selection.
         */
        @NonNull
        public Builder modelId(@Nullable String modelId) {
            this.modelId = modelId;
            return this;
        }

        /**
         * Effort level for this session's requests; applied only when the
         * resolved provider actually supports performance levels.
         */
        @NonNull
        public Builder performanceLevel(@Nullable AiPerformanceLevel level) {
            this.performanceLevel = level;
            return this;
        }

        @NonNull
        public AgentSession build() {
            return new AgentSession(this);
        }
    }
}

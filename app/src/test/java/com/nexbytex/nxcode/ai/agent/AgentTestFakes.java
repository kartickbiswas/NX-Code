package com.nexbytex.nxcode.ai.agent;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.nexbytex.nxcode.ai.AiCancellationToken;
import com.nexbytex.nxcode.ai.AiContextKind;
import com.nexbytex.nxcode.ai.AiError;
import com.nexbytex.nxcode.ai.AiExecutor;
import com.nexbytex.nxcode.ai.AiFinishReason;
import com.nexbytex.nxcode.ai.AiPerformanceLevel;
import com.nexbytex.nxcode.ai.AiProvider;
import com.nexbytex.nxcode.ai.AiProviderCapabilities;
import com.nexbytex.nxcode.ai.AiProviderObserver;
import com.nexbytex.nxcode.ai.AiProviderRegistry;
import com.nexbytex.nxcode.ai.AiRequest;
import com.nexbytex.nxcode.ai.AiTool;
import com.nexbytex.nxcode.ai.AiToolInvocation;
import com.nexbytex.nxcode.ai.AiToolPermission;
import com.nexbytex.nxcode.ai.AiToolRegistry;
import com.nexbytex.nxcode.ai.AiToolResult;
import com.nexbytex.nxcode.ai.AiToolRunner;
import com.nexbytex.nxcode.ai.DefaultAiToolPermissionPolicy;
import com.nexbytex.nxcode.ai.context.AssemblableContextSource;
import com.nexbytex.nxcode.ai.context.ContextReadResult;
import com.nexbytex.nxcode.ai.context.EditorDocumentView;
import com.nexbytex.nxcode.data.storage.TreeState;
import com.nexbytex.nxcode.data.storage.WorkspaceStorage;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Delayed;
import java.util.concurrent.Executor;
import java.util.concurrent.Future;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

/**
 * Shared hand-rolled fakes for the agent tests — this project uses no mocking
 * library. The harness wires a real {@link AiExecutor}, {@link AiToolRunner},
 * {@link AiToolRegistry} and {@link DefaultAiToolPermissionPolicy} around the
 * fake provider, with direct executors for deterministic synchronous runs.
 */
final class AgentTestFakes {

    private AgentTestFakes() {
    }

    // -------------------------------------------------------------- provider

    /** Scriptable provider: records requests and runs the injected behavior. */
    static final class AgentProvider implements AiProvider {

        interface Behavior {
            void run(@NonNull AiRequest request,
                     @NonNull AiProviderObserver observer,
                     @NonNull AiCancellationToken cancellation);
        }

        private final String id;
        private volatile boolean available = true;
        private volatile Behavior behavior;
        private volatile AiProviderCapabilities capabilities =
                AiProviderCapabilities.of(true, true);

        final List<AiRequest> requests = new CopyOnWriteArrayList<>();
        volatile int executions;

        AgentProvider(@NonNull String id, @NonNull Behavior behavior) {
            this.id = id;
            this.behavior = behavior;
        }

        static AgentProvider responding(String id, String reply) {
            return new AgentProvider(id, (request, observer, cancellation) ->
                    observer.onCompleted(reply, AiFinishReason.STOP));
        }

        static AgentProvider streaming(String id, String reply, String... deltas) {
            return new AgentProvider(id, (request, observer, cancellation) -> {
                for (String delta : deltas) {
                    observer.onTextDelta(delta);
                }
                observer.onCompleted(reply, AiFinishReason.STOP);
            });
        }

        static AgentProvider failing(String id, AiError error) {
            return new AgentProvider(id, (request, observer, cancellation) ->
                    observer.onFailed(error));
        }

        static AgentProvider crashing(String id, RuntimeException crash) {
            return new AgentProvider(id, (request, observer, cancellation) -> {
                throw crash;
            });
        }

        void setBehavior(@NonNull Behavior next) {
            behavior = next;
        }

        void setAvailable(boolean value) {
            available = value;
        }

        void setCapabilities(@NonNull AiProviderCapabilities value) {
            capabilities = value;
        }

        @NonNull
        @Override
        public String getId() {
            return id;
        }

        @NonNull
        @Override
        public String getDisplayName() {
            return "Fake " + id;
        }

        @NonNull
        @Override
        public AiProviderCapabilities getCapabilities() {
            return capabilities;
        }

        @Override
        public boolean isAvailable() {
            return available;
        }

        @Override
        public void execute(@NonNull AiRequest request,
                            @NonNull AiProviderObserver observer,
                            @NonNull AiCancellationToken cancellation) {
            executions++;
            requests.add(request);
            behavior.run(request, observer, cancellation);
        }
    }

    // -------------------------------------------------------------- listener

    /** Records agent updates for order/state assertions. */
    static final class RecordingAgentListener implements AgentListener {

        final List<AgentUpdate> updates = new CopyOnWriteArrayList<>();

        @Override
        public void onUpdate(@NonNull AgentUpdate update) {
            updates.add(update);
        }

        List<AgentUpdate> ofKind(AgentUpdate.Kind kind) {
            List<AgentUpdate> result = new ArrayList<>();
            for (AgentUpdate update : updates) {
                if (update.getKind() == kind) {
                    result.add(update);
                }
            }
            return result;
        }

        int countKind(AgentUpdate.Kind kind) {
            return ofKind(kind).size();
        }

        AgentUpdate last() {
            return updates.isEmpty() ? null : updates.get(updates.size() - 1);
        }

        List<AgentState> states() {
            List<AgentState> result = new ArrayList<>();
            for (AgentUpdate update : updates) {
                if (update.getKind() == AgentUpdate.Kind.STATE_CHANGED
                        && update.getAgentState() != null) {
                    result.add(update.getAgentState());
                }
            }
            return result;
        }

        AgentState lastState() {
            List<AgentState> all = states();
            return all.isEmpty() ? null : all.get(all.size() - 1);
        }
    }

    // ----------------------------------------------------------------- tools

    /** Tool that counts executions and can be scripted to fail or crash. */
    static final class CountingTool implements AiTool {

        private final String id;
        private final Set<AiToolPermission> required;
        private volatile boolean available = true;

        volatile RuntimeException crash;
        volatile AiToolResult forcedResult;
        volatile int executions;
        volatile AiToolInvocation lastInvocation;

        CountingTool(String id, AiToolPermission... permissions) {
            this.id = id;
            this.required = Collections.unmodifiableSet(
                    new LinkedHashSet<>(Arrays.asList(permissions)));
        }

        void setAvailable(boolean value) {
            available = value;
        }

        @NonNull
        @Override
        public String getId() {
            return id;
        }

        @NonNull
        @Override
        public String getDisplayName() {
            return "Counting " + id;
        }

        @NonNull
        @Override
        public Set<AiToolPermission> getRequiredPermissions() {
            return required;
        }

        @Override
        public boolean isAvailable() {
            return available;
        }

        @NonNull
        @Override
        public AiToolResult execute(@NonNull AiToolInvocation invocation) {
            executions++;
            lastInvocation = invocation;
            if (crash != null) {
                throw crash;
            }
            return forcedResult != null ? forcedResult
                    : AiToolResult.success("ok:" + invocation.getToolId());
        }
    }

    // ----------------------------------------------------- editor + storage

    static final class FakeEditorDocument implements EditorDocumentView {

        private final String name;
        private final String content;
        private final boolean dirty;

        FakeEditorDocument(String name, String content) {
            this(name, content, false);
        }

        FakeEditorDocument(String name, String content, boolean dirty) {
            this.name = name;
            this.content = content;
            this.dirty = dirty;
        }

        @NonNull
        @Override
        public String getFileName() {
            return name;
        }

        @NonNull
        @Override
        public String getContent() {
            return content;
        }

        @Override
        public boolean isDirty() {
            return dirty;
        }
    }

    static final class FakeWorkspaceStorage implements WorkspaceStorage {

        volatile TreeState treeState = TreeState.OK;
        final Map<String, String> files = new LinkedHashMap<>();
        volatile int checkTreeCalls;
        volatile int readFileCalls;
        volatile String lastReadFile;

        @NonNull
        @Override
        public TreeState checkTree(@NonNull String treeUri) {
            checkTreeCalls++;
            return treeState;
        }

        @Nullable
        @Override
        public String readFile(@NonNull String treeUri, @NonNull String fileName) {
            readFileCalls++;
            lastReadFile = fileName;
            return files.get(fileName);
        }

        @Nullable
        @Override
        public byte[] readFileBytes(@NonNull String parentTreeUri, @NonNull String fileName) {
            String content = readFile(parentTreeUri, fileName);
            return content == null ? null
                    : content.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        }

        @Nullable
        @Override
        public String resolveChildDirectory(@NonNull String parentTreeUri,
                                            @NonNull String name) {
            return null;
        }

        @Override
        public boolean fileExists(@NonNull String treeUri, @NonNull String fileName) {
            return files.containsKey(fileName);
        }

        @NonNull
        @Override
        public List<Child> listChildren(@NonNull String treeUri) {
            return new ArrayList<>();
        }

        @Override
        public boolean takePersistablePermission(@NonNull String treeUri) {
            return false;
        }

        @Override
        public boolean hasPersistablePermission(@NonNull String treeUri) {
            return false;
        }

        @Override
        public void releasePersistablePermission(@NonNull String treeUri) {
        }

        @NonNull
        @Override
        public String describeTree(@NonNull String treeUri) {
            return "fake-tree";
        }

        @Nullable
        @Override
        public String getOrCreateDirectory(@NonNull String parentTreeUri,
                                           @NonNull String name) {
            return null;
        }

        @Nullable
        @Override
        public String createUniqueDirectory(@NonNull String parentTreeUri,
                                            @NonNull String desiredName) {
            return null;
        }

        @Override
        public boolean deleteDirectory(@NonNull String treeUri) {
            return false;
        }

        @Override
        public boolean writeFileAtomic(@NonNull String treeUri, @NonNull String fileName,
                                       @NonNull String content) {
            return false;
        }

        @Override
        public boolean deleteFile(@NonNull String treeUri, @NonNull String fileName) {
            return false;
        }
    }

    /** Explicit-only context source for assembler tests. */
    static final class FakeContextSource implements AssemblableContextSource {

        private final String id;
        private final String workspaceId;
        private final String content;
        volatile int reads;

        FakeContextSource(String id, @Nullable String workspaceId, String content) {
            this.id = id;
            this.workspaceId = workspaceId;
            this.content = content;
        }

        @NonNull
        @Override
        public String getId() {
            return id;
        }

        @NonNull
        @Override
        public AiContextKind getKind() {
            return AiContextKind.WORKSPACE;
        }

        @NonNull
        @Override
        public String getDescription() {
            return "fake " + id;
        }

        @Nullable
        @Override
        public String getWorkspaceId() {
            return workspaceId;
        }

        @NonNull
        @Override
        public ContextReadResult readContent() {
            reads++;
            return ContextReadResult.ok(content);
        }
    }

    // -------------------------------------------------------------- executors

    /** Queueing executor: nothing runs until the test says so. */
    static final class ManualExecutor implements Executor {

        private final Deque<Runnable> queue = new ArrayDeque<>();

        @Override
        public void execute(Runnable command) {
            queue.addLast(command);
        }

        int size() {
            return queue.size();
        }

        boolean runNext() {
            Runnable next = queue.pollFirst();
            if (next == null) {
                return false;
            }
            next.run();
            return true;
        }

        int runAll() {
            int ran = 0;
            while (runNext()) {
                ran++;
            }
            return ran;
        }
    }

    /** Scheduled executor whose timeouts fire only when the test fires them. */
    static final class ManualScheduler implements ScheduledExecutorService {

        static final class Task {
            final Runnable runnable;
            boolean cancelled;
            boolean ran;

            Task(Runnable runnable) {
                this.runnable = runnable;
            }
        }

        final List<Task> tasks = new CopyOnWriteArrayList<>();
        private volatile boolean shutdown;

        @NonNull
        @Override
        public ScheduledFuture<?> schedule(@NonNull Runnable command, long delay,
                                           @NonNull TimeUnit unit) {
            Task task = new Task(command);
            tasks.add(task);
            return new ScheduledTaskFuture(task);
        }

        /** Runs the first pending (uncancelled, unrun) task; false when none. */
        boolean fireNext() {
            for (Task task : tasks) {
                if (!task.cancelled && !task.ran) {
                    task.ran = true;
                    task.runnable.run();
                    return true;
                }
            }
            return false;
        }

        int pendingCount() {
            int pending = 0;
            for (Task task : tasks) {
                if (!task.cancelled && !task.ran) {
                    pending++;
                }
            }
            return pending;
        }

        @Override
        public void shutdown() {
            shutdown = true;
        }

        @NonNull
        @Override
        public List<Runnable> shutdownNow() {
            shutdown = true;
            return new ArrayList<>();
        }

        @Override
        public boolean isShutdown() {
            return shutdown;
        }

        @Override
        public boolean isTerminated() {
            return shutdown;
        }

        @Override
        public boolean awaitTermination(long timeout, @NonNull TimeUnit unit) {
            return shutdown;
        }

        // The agent never uses the bulk executor API; keep it explicit.

        @Override
        public <V> ScheduledFuture<V> schedule(@NonNull Callable<V> callable, long delay,
                                               @NonNull TimeUnit unit) {
            throw new UnsupportedOperationException();
        }

        @Override
        public ScheduledFuture<?> scheduleAtFixedRate(@NonNull Runnable command, long initialDelay,
                                                      long period, @NonNull TimeUnit unit) {
            throw new UnsupportedOperationException();
        }

        @Override
        public ScheduledFuture<?> scheduleWithFixedDelay(@NonNull Runnable command,
                                                         long initialDelay, long delay,
                                                         @NonNull TimeUnit unit) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void execute(@NonNull Runnable command) {
            throw new UnsupportedOperationException();
        }

        @Override
        public <T> Future<T> submit(@NonNull Callable<T> task) {
            throw new UnsupportedOperationException();
        }

        @Override
        public <T> Future<T> submit(@NonNull Runnable task, T result) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Future<?> submit(@NonNull Runnable task) {
            throw new UnsupportedOperationException();
        }

        @Override
        public <T> List<Future<T>> invokeAll(@NonNull java.util.Collection<? extends Callable<T>> tasks) {
            throw new UnsupportedOperationException();
        }

        @Override
        public <T> List<Future<T>> invokeAll(@NonNull java.util.Collection<? extends Callable<T>> tasks,
                                             long timeout, @NonNull TimeUnit unit) {
            throw new UnsupportedOperationException();
        }

        @Override
        public <T> T invokeAny(@NonNull java.util.Collection<? extends Callable<T>> tasks) {
            throw new UnsupportedOperationException();
        }

        @Override
        public <T> T invokeAny(@NonNull java.util.Collection<? extends Callable<T>> tasks,
                               long timeout, @NonNull TimeUnit unit) {
            throw new UnsupportedOperationException();
        }

        static final class ScheduledTaskFuture implements ScheduledFuture<Object> {

            private final Task task;

            ScheduledTaskFuture(Task task) {
                this.task = task;
            }

            @Override
            public long getDelay(@NonNull TimeUnit unit) {
                return 0;
            }

            @Override
            public int compareTo(@NonNull Delayed other) {
                return 0;
            }

            @Override
            public boolean cancel(boolean mayInterruptIfRunning) {
                if (task.ran || task.cancelled) {
                    return false;
                }
                task.cancelled = true;
                return true;
            }

            @Override
            public boolean isCancelled() {
                return task.cancelled;
            }

            @Override
            public boolean isDone() {
                return task.ran || task.cancelled;
            }

            @Override
            public Object get() {
                return null;
            }

            @Override
            public Object get(long timeout, @NonNull TimeUnit unit) {
                return null;
            }
        }
    }

    // --------------------------------------------------------------- harness

    /** A wired session: real executor/runner/registry/policy, fake provider. */
    static final class Harness {

        final AgentProvider provider;
        final AiProviderRegistry providerRegistry = new AiProviderRegistry();
        final AiExecutor executor;
        final AiToolRegistry toolRegistry = new AiToolRegistry();
        final AiToolRunner toolRunner;
        final DefaultAiToolPermissionPolicy policy = new DefaultAiToolPermissionPolicy();
        final ManualScheduler scheduler = new ManualScheduler();
        final AgentSession session;
        final RecordingAgentListener listener = new RecordingAgentListener();

        Harness(AgentProvider provider, AgentConfig config) {
            this(provider, provider.getId(), config, null, null, null);
        }

        Harness(AgentProvider provider, String providerId, AgentConfig config,
                @Nullable AgentApprovalHandler handler,
                @Nullable Executor sessionWorker,
                @Nullable Executor aiWorker) {
            this(provider, providerId, config, handler, sessionWorker, aiWorker, null, null);
        }

        Harness(AgentProvider provider, String providerId, AgentConfig config,
                @Nullable AgentApprovalHandler handler,
                @Nullable Executor sessionWorker,
                @Nullable Executor aiWorker,
                @Nullable String modelId,
                @Nullable AiPerformanceLevel performanceLevel) {
            this.provider = provider;
            providerRegistry.register(provider);
            executor = new AiExecutor(providerRegistry,
                    aiWorker == null ? Runnable::run : aiWorker, Runnable::run);
            toolRunner = new AiToolRunner(toolRegistry);
            session = AgentSession.builder(providerId, providerRegistry, executor,
                            toolRegistry, toolRunner, policy)
                    .config(config)
                    .approvalHandler(handler)
                    .worker(sessionWorker == null ? Runnable::run : sessionWorker)
                    .scheduler(scheduler)
                    .modelId(modelId)
                    .performanceLevel(performanceLevel)
                    .build();
        }

        void close() {
            session.close();
            executor.shutdown();
        }
    }
}

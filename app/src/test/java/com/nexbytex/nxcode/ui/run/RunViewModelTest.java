package com.nexbytex.nxcode.ui.run;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import androidx.annotation.NonNull;
import androidx.arch.core.executor.testing.InstantTaskExecutorRule;

import com.nexbytex.nxcode.R;
import com.nexbytex.nxcode.data.InMemoryWorkspaceRepository;
import com.nexbytex.nxcode.data.model.WorkspaceRecord;
import com.nexbytex.nxcode.data.model.WorkspaceStatus;
import com.nexbytex.nxcode.data.storage.FakeWorkspaceStorage;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;

import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.AbstractExecutorService;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Entry-point discovery and workspace record resolution on the JVM: configured entry
 * first, index.html/index.htm fallbacks, and honest failure events when the workspace
 * or entry point is missing.
 */
public class RunViewModelTest {

    /** Runs LiveData writes on the calling thread instead of a Looper the JVM lacks. */
    @Rule
    public final InstantTaskExecutorRule instantExecutorRule = new InstantTaskExecutorRule();

    private static final String ROOT = FakeWorkspaceStorage.ROOT;
    private static final String WORKSPACE_ID = "#077";

    private FakeWorkspaceStorage storage;
    private InMemoryWorkspaceRepository repository;
    private RunViewModel viewModel;

    /** Runs work on the calling thread, standing in for the main thread's Looper. */
    private static final class InlineMainThread implements RunViewModel.MainThread {
        @Override
        public void post(@NonNull Runnable work) {
            work.run();
        }
    }

    @Before
    public void setUp() {
        storage = new FakeWorkspaceStorage();
        storage.grantPermission(ROOT);
        storage.addDirectory(ROOT);
        repository = new InMemoryWorkspaceRepository();
        viewModel = new RunViewModel(repository, storage, newDirectExecutor(),
                new InlineMainThread());
    }

    @Test
    public void initializeResolvesTheWorkspaceRecord() {
        insertRecord(WorkspaceRecord.TYPE_WEBSITE, Collections.emptyMap());

        viewModel.initialize(WORKSPACE_ID);

        WorkspaceRecord record = viewModel.getRecord().getValue();
        assertNotNull(record);
        assertEquals(WORKSPACE_ID, record.getId());
        assertEquals(WorkspaceRecord.TYPE_WEBSITE, record.getType());
        assertEquals(ROOT, record.getRootUri());
    }

    @Test
    public void initializeIgnoresUnknownAndEmptyWorkspaceIds() {
        viewModel.initialize(WORKSPACE_ID);
        viewModel.initialize("");

        assertNull(viewModel.getRecord().getValue());
    }

    @Test
    public void configuredEntryIsDiscoveredBeforeDefaults() {
        insertRecord(WorkspaceRecord.TYPE_WEBSITE,
                Collections.singletonMap(RunTargetResolver.KEY_ENTRY, "site/main.html"));
        storage.addDirectory(ROOT + "/site");
        storage.writeFileAtomic(ROOT + "/site", "main.html", "<h1>main</h1>");
        storage.writeFileAtomic(ROOT, "index.html", "<h1>fallback</h1>");

        viewModel.discoverEntry(WORKSPACE_ID);

        RunViewModel.EntryEvent event = viewModel.getEntryEvent().getValue();
        assertNotNull(event);
        assertTrue(event.isSuccess());
        assertEquals(ROOT, event.getBaseTreeUri());
        assertEquals("site/main.html", event.getEntryPath());
        assertEquals(0, event.getErrorRes());
    }

    @Test
    public void fallsBackToIndexHtmlThenIndexHtm() {
        insertRecord(WorkspaceRecord.TYPE_WEBSITE, Collections.emptyMap());
        storage.writeFileAtomic(ROOT, "index.html", "<h1>root</h1>");

        viewModel.discoverEntry(WORKSPACE_ID);
        RunViewModel.EntryEvent event = viewModel.getEntryEvent().getValue();
        assertTrue(event.isSuccess());
        assertEquals("index.html", event.getEntryPath());

        viewModel.clearEntryEvent();
        storage.deleteFile(ROOT, "index.html");
        storage.writeFileAtomic(ROOT, "index.htm", "<h1>legacy</h1>");

        viewModel.discoverEntry(WORKSPACE_ID);
        event = viewModel.getEntryEvent().getValue();
        assertTrue(event.isSuccess());
        assertEquals("index.htm", event.getEntryPath());
    }

    @Test
    public void missingEntryPointFailsWithHonestError() {
        insertRecord(WorkspaceRecord.TYPE_WEBSITE, Collections.emptyMap());

        viewModel.discoverEntry(WORKSPACE_ID);

        RunViewModel.EntryEvent event = viewModel.getEntryEvent().getValue();
        assertNotNull(event);
        assertFalse(event.isSuccess());
        assertEquals(R.string.run_no_entry, event.getErrorRes());
        assertNull(event.getEntryPath());
    }

    @Test
    public void unsafeConfiguredEntryIsSkippedAndDiscoveryFailsCleanly() {
        insertRecord(WorkspaceRecord.TYPE_WEBSITE,
                Collections.singletonMap(RunTargetResolver.KEY_ENTRY, "../outside.html"));

        viewModel.discoverEntry(WORKSPACE_ID);

        RunViewModel.EntryEvent event = viewModel.getEntryEvent().getValue();
        assertNotNull(event);
        assertFalse(event.isSuccess());
        assertEquals(R.string.run_no_entry, event.getErrorRes());
    }

    @Test
    public void unknownWorkspaceReportsUnavailable() {
        viewModel.discoverEntry("#404");

        RunViewModel.EntryEvent event = viewModel.getEntryEvent().getValue();
        assertNotNull(event);
        assertFalse(event.isSuccess());
        assertEquals(R.string.run_workspace_unavailable, event.getErrorRes());
    }

    @Test
    public void recordWithoutRootUriReportsUnavailable() {
        WorkspaceRecord record = record(WorkspaceRecord.TYPE_WEBSITE,
                Collections.emptyMap()).buildUpon().rootUri(null).build();
        repository.insert(record);

        viewModel.discoverEntry(WORKSPACE_ID);

        RunViewModel.EntryEvent event = viewModel.getEntryEvent().getValue();
        assertNotNull(event);
        assertFalse(event.isSuccess());
        assertEquals(R.string.run_workspace_unavailable, event.getErrorRes());
    }

    @Test
    public void entryEventClearsAfterConsumption() {
        insertRecord(WorkspaceRecord.TYPE_WEBSITE, Collections.emptyMap());
        viewModel.discoverEntry(WORKSPACE_ID);
        assertNotNull(viewModel.getEntryEvent().getValue());

        viewModel.clearEntryEvent();

        assertNull(viewModel.getEntryEvent().getValue());
    }

    private void insertRecord(String type, Map<String, String> configuration) {
        repository.insert(record(type, configuration));
    }

    private static WorkspaceRecord record(String type, Map<String, String> configuration) {
        WorkspaceRecord record = new WorkspaceRecord(77, WORKSPACE_ID, "Site", null, type,
                0L, 0L, 0L, WorkspaceStatus.UNVERIFIED);
        Map<String, String> config = new HashMap<>(configuration);
        return record.buildUpon().rootUri(ROOT).configuration(config).build();
    }

    /** An executor that runs each task on the calling thread instead of a worker. */
    private static ExecutorService newDirectExecutor() {
        return new AbstractExecutorService() {
            private volatile boolean shutdown;

            @Override
            public void shutdown() {
                shutdown = true;
            }

            @Override
            public List<Runnable> shutdownNow() {
                shutdown = true;
                return Collections.emptyList();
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
            public boolean awaitTermination(long timeout, TimeUnit unit) {
                return true;
            }

            @Override
            public void execute(Runnable command) {
                if (shutdown) {
                    throw new java.util.concurrent.RejectedExecutionException(
                            "executor is shut down");
                }
                command.run();
            }
        };
    }
}

package com.nexbytex.nxcode.terminal;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import com.nexbytex.nxcode.data.storage.FakeWorkspaceStorage;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.concurrent.atomic.AtomicReference;

/** Verifies the service-level lifecycle hooks around the workspace mirror bridge. */
public class TerminalServiceWorkspaceSyncTest {

    private static final String WORKSPACE = "ws-1";
    private static final String ROOT = FakeWorkspaceStorage.ROOT + "/project";

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    private FakeWorkspaceStorage storage;
    private File terminalRoot;
    private TerminalWorkspaceSync workspaceSync;
    private TerminalService service;

    @Before
    public void setUp() throws IOException {
        storage = new FakeWorkspaceStorage();
        storage.addDirectory(ROOT);
        storage.grantPermission(ROOT);
        terminalRoot = folder.newFolder("terminal");
        workspaceSync = new TerminalWorkspaceSync(storage, terminalRoot, id -> ROOT);
        service = newService(true);
    }

    @After
    public void tearDown() {
        service.shutdown();
    }

    @Test
    public void closingTheLastSessionPushesTerminalEditsToTheProject() throws Exception {
        PtySession session = service.createPtySession(WORKSPACE, 80, 24);
        assertNotNull(session);
        File mirror = TerminalWorkspacePaths.mirrorDirectory(terminalRoot, WORKSPACE);
        assertTrue(mirror.isDirectory() || mirror.mkdirs());
        Files.write(new File(mirror, "from-terminal.txt").toPath(),
                "hello".getBytes(StandardCharsets.UTF_8));

        service.closePtySession(session.getId());

        long deadline = System.currentTimeMillis() + 5000;
        while (System.currentTimeMillis() < deadline
                && storage.fileContent(ROOT, "from-terminal.txt") == null) {
            Thread.sleep(25);
        }
        assertEquals("hello", storage.fileContent(ROOT, "from-terminal.txt"));
    }

    @Test
    public void syncCallbackReportsWhenNoBridgeIsConfigured() {
        TerminalService standalone = newService(false);
        try {
            AtomicReference<TerminalWorkspaceSync.Result> received = new AtomicReference<>();
            standalone.syncWorkspaceAsync(WORKSPACE, received::set);

            assertNotNull(received.get());
            assertEquals(TerminalWorkspaceSync.Status.NOT_CONFIGURED,
                    received.get().getStatus());
        } finally {
            standalone.shutdown();
        }
    }

    private TerminalService newService(boolean withSync) {
        TerminalTextProvider texts = new TerminalTextProvider(
                "NX Code Terminal",
                "cwd: %1$s",
                "[exit %1$d]",
                "[interrupted]",
                "Failed to start process: %1$s",
                "A command is already running. Stop it first.",
                "Blocked by terminal policy: %1$s");
        return new TerminalService(
                terminalRoot,
                new LocalShellExecutor(),
                new DefaultTerminalPermissionPolicy("agent commands require permission"),
                texts,
                Runnable::run,
                withSync ? workspaceSync : null);
    }
}

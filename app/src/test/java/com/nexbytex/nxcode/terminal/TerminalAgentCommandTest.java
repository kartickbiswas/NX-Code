package com.nexbytex.nxcode.terminal;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Tests for the prepared Agent command API ({@code executeCommand}) and the
 * service-level PTY session registry. Commands are chosen to run on both POSIX
 * shells and Windows cmd.exe; the native PTY library is absent on the JVM, so
 * session-start failure handling is what can be asserted here (real PTY
 * behaviour is covered by the instrumentation tests on device).
 */
public class TerminalAgentCommandTest {

    private static final String WORKSPACE_ID = "ws-agent-test";

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    private TerminalService service;

    @Before
    public void setUp() {
        TerminalTextProvider texts = new TerminalTextProvider(
                "NX Code Terminal",
                "cwd: %1$s",
                "[exit %1$d]",
                "[interrupted]",
                "Failed to start process: %1$s",
                "A command is already running. Stop it first.",
                "Blocked by terminal policy: %1$s");
        service = new TerminalService(
                folder.getRoot(),
                new LocalShellExecutor(),
                new DefaultTerminalPermissionPolicy("agent commands require permission"),
                texts,
                Runnable::run);
    }

    @After
    public void tearDown() {
        service.shutdown();
    }

    private static CommandRequest.Builder request(String command) {
        return CommandRequest.builder(WORKSPACE_ID, command);
    }

    // -------------------------------------------------------- request handling

    @Test
    public void emptyCommandIsRejected() {
        CommandResult result = service.executeCommand(request("   ").build());
        assertEquals(CommandResult.Status.INVALID_REQUEST, result.getStatus());
        assertFalse(result.isSuccess());
    }

    @Test
    public void agentSourceIsDeniedByDefaultPolicy() {
        CommandResult result = service.executeCommand(
                request("echo hi").source(CommandSource.AGENT).build());
        assertEquals(CommandResult.Status.POLICY_DENIED, result.getStatus());
        assertTrue(result.getDetail().contains("agent commands require permission"));
    }

    @Test
    public void workingDirectoryOutsideWorkspaceIsRejected() {
        CommandResult result = service.executeCommand(
                request("echo hi").workingDirectory(folder.getRoot()).build());
        assertEquals(CommandResult.Status.INVALID_SCOPE, result.getStatus());
    }

    // -------------------------------------------------------------- execution

    @Test
    public void commandCompletesWithCapturedOutput() {
        CommandResult result = service.executeCommand(request("echo hello").build());
        assertEquals(CommandResult.Status.COMPLETED, result.getStatus());
        assertTrue(result.isSuccess());
        assertEquals(0, result.getExitCode());
        assertTrue("stdout: " + result.getStdout(),
                result.getStdout().contains("hello"));
    }

    @Test
    public void explicitWorkingDirectoryIsCreatedInsideWorkspace() {
        File workspaceDir = new File(folder.getRoot(), WORKSPACE_ID);
        File subDir = new File(workspaceDir, "sub");
        CommandResult result = service.executeCommand(
                request("echo inside").workingDirectory(subDir).build());
        assertEquals(CommandResult.Status.COMPLETED, result.getStatus());
        assertTrue(subDir.isDirectory());
        assertTrue(result.getStdout().contains("inside"));
    }

    @Test
    public void exitCodePropagates() {
        CommandResult result = service.executeCommand(request("exit 7").build());
        // COMPLETED means exit code 0; a non-zero exit is reported as FAILED
        // with the real code preserved.
        assertEquals(CommandResult.Status.FAILED, result.getStatus());
        assertEquals(7, result.getExitCode());
        assertFalse(result.isSuccess());
    }

    @Test
    public void environmentOverrideIsApplied() {
        boolean windows = System.getProperty("os.name", "").toLowerCase().contains("win");
        String command = windows ? "echo %NX_AGENT_TEST%" : "echo $NX_AGENT_TEST";
        CommandResult result = service.executeCommand(
                request(command).putEnvironment("NX_AGENT_TEST", "agentenv").build());
        assertEquals(CommandResult.Status.COMPLETED, result.getStatus());
        assertTrue("stdout: " + result.getStdout(),
                result.getStdout().contains("agentenv"));
    }

    @Test
    public void timeoutEndsLongRunningCommand() {
        boolean windows = System.getProperty("os.name", "").toLowerCase().contains("win");
        String hang = windows ? "ping -n 30 127.0.0.1 > nul" : "sleep 30";
        CommandResult result = service.executeCommand(
                request(hang).timeoutMillis(400).build());
        assertEquals(CommandResult.Status.TIMED_OUT, result.getStatus());
        assertFalse(result.isSuccess());
    }

    @Test
    public void asyncExecutionCompletes() throws Exception {
        CommandResult result = service.executeCommandAsync(request("echo async").build())
                .get(30, TimeUnit.SECONDS);
        assertEquals(CommandResult.Status.COMPLETED, result.getStatus());
        assertTrue(result.getStdout().contains("async"));
    }

    // ------------------------------------------------------- PTY registry (JVM)

    @Test
    public void ptyStartFailureIsRecordedWithoutNativeLibrary() {
        PtySession session = service.createPtySession(WORKSPACE_ID, 80, 24);
        assertEquals(PtySession.State.FAILED, session.getState());
        assertNotNull(session.getErrorMessage());
        assertFalse(session.isRunning());

        List<PtySession> sessions = service.getPtySessions(WORKSPACE_ID);
        assertEquals(1, sessions.size());
        assertEquals(session.getId(), sessions.get(0).getId());
        assertEquals(session, service.getPtySession(session.getId()));
    }

    @Test
    public void activeSessionNeverLeaksAcrossWorkspaces() {
        PtySession session = service.createPtySession(WORKSPACE_ID, 80, 24);
        assertEquals(session, service.resolveActivePtySession(WORKSPACE_ID));
        assertNull(service.resolveActivePtySession("other-workspace"));
        assertEquals(0, service.getPtySessions("other-workspace").size());
    }

    @Test
    public void closeRemovesSessionAndRejectsFurtherOps() {
        PtySession session = service.createPtySession(WORKSPACE_ID, 80, 24);
        String id = session.getId();
        // Known session accepts input (a failed session drops it quietly).
        assertTrue(service.writePtyInput(id, new byte[]{0x03}, 0, 1));
        service.closePtySession(id);
        assertNull(service.getPtySession(id));
        assertTrue(service.getPtySessions(WORKSPACE_ID).isEmpty());
        // Unknown ids are rejected, not crashing.
        service.closePtySession("missing");
        assertFalse(service.resizePtySession("missing", 80, 24));
        assertFalse(service.clearPtyScreen("missing"));
        assertFalse(service.resetPtyEmulator("missing"));
        assertEquals(ExecutionResult.REJECTED_NO_SESSION, service.stopPtySession("missing"));
    }

    @Test
    public void shutdownClosesAllPtySessions() {
        service.createPtySession(WORKSPACE_ID, 80, 24);
        service.createPtySession("second-workspace", 80, 24);
        assertEquals(2, service.getAllPtySessions().size());
        service.shutdown();
        assertTrue(service.getAllPtySessions().isEmpty());
    }
}

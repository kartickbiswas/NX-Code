package com.nexbytex.nxcode.terminal;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * Integration tests for the terminal engine running real subprocesses.
 * Commands are chosen to work on both POSIX shells and Windows cmd.exe.
 */
public class TerminalServiceTest {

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

    @Test
    public void rejectsUnknownSession() {
        assertEquals(ExecutionResult.REJECTED_NO_SESSION,
                service.execute("missing-session", "echo hi", CommandSource.USER));
        assertEquals(ExecutionResult.REJECTED_NO_SESSION, service.stop("missing-session"));
    }

    @Test
    public void rejectsEmptyCommand() {
        TerminalSession session = service.createSession("ws-1");
        assertEquals(ExecutionResult.REJECTED_EMPTY,
                service.execute(session.getId(), "   ", CommandSource.USER));
        assertEquals(ExecutionResult.REJECTED_EMPTY,
                service.execute(session.getId(), null, CommandSource.USER));
        assertEquals(ProcessState.IDLE, session.getState());
    }

    @Test
    public void agentCommandIsRejectedByPolicy() {
        TerminalSession session = service.createSession("ws-1");
        assertEquals(ExecutionResult.REJECTED_POLICY,
                service.execute(session.getId(), "echo leaked", CommandSource.AGENT));

        assertEquals(ProcessState.IDLE, session.getState());
        List<String> lines = textLines(session);
        String last = lines.get(lines.size() - 1);
        assertTrue("expected policy message, got: " + last,
                last.contains("agent commands require permission"));
        assertFalse(lines.contains("leaked"));
    }

    @Test
    public void userCommandRunsAndCapturesOutput() throws Exception {
        TerminalSession session = service.createSession("ws-1");
        assertEquals(ExecutionResult.STARTED,
                service.execute(session.getId(), "echo hello-terminal", CommandSource.USER));

        awaitState(session, ProcessState.COMPLETED, 15000);

        List<String> lines = textLines(session);
        assertTrue("expected command echo, got: " + lines, lines.contains("$ echo hello-terminal"));
        assertTrue("expected output line, got: " + lines, lines.contains("hello-terminal"));
        assertEquals(0, session.getLastExitCode().intValue());
        assertTrue(session.hasExitCode());
    }

    @Test
    public void nonZeroExitIsReportedAndMarkedFailed() throws Exception {
        TerminalSession session = service.createSession("ws-1");
        assertEquals(ExecutionResult.STARTED,
                service.execute(session.getId(), exitCommand(1), CommandSource.USER));
        awaitState(session, ProcessState.FAILED, 15000);

        List<String> lines = textLines(session);
        assertTrue("expected exit line, got: " + lines, lines.contains("[exit 1]"));
        assertEquals(1, session.getLastExitCode().intValue());
    }

    @Test
    public void rejectsSecondCommandWhileRunning() throws Exception {
        TerminalSession session = service.createSession("ws-1");
        assertEquals(ExecutionResult.STARTED,
                service.execute(session.getId(), sleepCommand(), CommandSource.USER));
        assertEquals(ExecutionResult.REJECTED_ALREADY_RUNNING,
                service.execute(session.getId(), "echo second", CommandSource.USER));

        List<String> lines = textLines(session);
        assertFalse(lines.contains("$ echo second"));
        assertTrue("expected already-running message, got: " + lines,
                containsSubstring(lines, "already running"));

        assertEquals(ExecutionResult.STOP_REQUESTED, service.stop(session.getId()));
        awaitState(session, ProcessState.INTERRUPTED, 15000);
    }

    @Test
    public void stopInterruptsRunningCommand() throws Exception {
        TerminalSession session = service.createSession("ws-1");
        assertEquals(ExecutionResult.STARTED,
                service.execute(session.getId(), sleepCommand(), CommandSource.USER));
        assertEquals(ExecutionResult.STOP_REQUESTED, service.stop(session.getId()));
        awaitState(session, ProcessState.INTERRUPTED, 15000);

        List<String> lines = textLines(session);
        assertTrue("expected interrupted marker, got: " + lines,
                lines.contains("[interrupted]"));
        assertEquals(ExecutionResult.REJECTED_NOT_RUNNING, service.stop(session.getId()));
    }

    @Test
    public void sessionsAreScopedToWorkspace() {
        TerminalSession a1 = service.createSession("ws-A");
        TerminalSession b1 = service.createSession("ws-B");
        TerminalSession a2 = service.createSession("ws-A");

        assertEquals(2, service.getSessions("ws-A").size());
        assertEquals(1, service.getSessions("ws-B").size());

        // Newest session for a workspace becomes active; other workspaces fall back
        // to their own first session instead of leaking the active one.
        assertSame(a2, service.resolveActiveSession("ws-A"));
        assertSame(b1, service.resolveActiveSession("ws-B"));
        assertFalse(a1.getWorkspaceId().equals(b1.getWorkspaceId()));
    }

    @Test
    public void sessionWorkingDirectoryIsCreatedUnderBaseDir() {
        TerminalSession session = service.createSession("ws odd/chars");
        File cwd = session.getWorkingDirectory();
        assertTrue(cwd.isDirectory());
        assertTrue(cwd.getAbsolutePath().startsWith(folder.getRoot().getAbsolutePath()));
        assertFalse(cwd.getName().contains(" "));
    }

    @Test
    public void closeSessionRemovesItAndClearsActivePointer() {
        TerminalSession session = service.createSession("ws-1");
        String id = session.getId();
        service.closeSession(id);
        assertTrue(service.getSessions("ws-1").isEmpty());
        assertNull(service.resolveActiveSession("ws-1"));
        assertEquals(ExecutionResult.REJECTED_NO_SESSION,
                service.execute(id, "echo gone", CommandSource.USER));
    }

    @Test
    public void clearOutputEmptiesScrollbackButKeepsHistory() throws Exception {
        TerminalSession session = service.createSession("ws-1");
        service.execute(session.getId(), "echo visible", CommandSource.USER);
        awaitState(session, ProcessState.COMPLETED, 15000);
        assertTrue(session.getLineCount() > 0);

        service.clearOutput(session.getId());
        assertEquals(0, session.getLineCount());
        assertFalse(session.isHistoryEmpty());
        assertEquals("echo visible", session.getRecentHistory().get(0));
    }

    // --- helpers ---

    private static boolean containsSubstring(List<String> lines, String needle) {
        for (String line : lines) {
            if (line.contains(needle)) {
                return true;
            }
        }
        return false;
    }

    private static List<String> textLines(TerminalSession session) {
        List<String> result = new ArrayList<>();
        for (TerminalLine line : session.getLinesSnapshot()) {
            result.add(line.getText());
        }
        return result;
    }

    private static void awaitState(TerminalSession session, ProcessState expected,
                                   long timeoutMs) throws InterruptedException {
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < deadline) {
            if (session.getState() == expected) {
                return;
            }
            Thread.sleep(50);
        }
        fail("expected " + expected + " but was " + session.getState());
    }

    private static boolean isWindows() {
        return System.getProperty("os.name", "").toLowerCase().contains("win");
    }

    private static String sleepCommand() {
        return isWindows()
                // Stays alive ~10s on Windows; self-terminates if not stopped.
                ? "ping -n 11 127.0.0.1 > NUL"
                : "sleep 30";
    }

    private static String exitCommand(int code) {
        return "exit " + code;
    }
}

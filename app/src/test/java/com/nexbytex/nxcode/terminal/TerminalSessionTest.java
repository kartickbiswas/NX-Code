package com.nexbytex.nxcode.terminal;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Before;
import org.junit.Test;

import java.util.List;

public class TerminalSessionTest {

    private TerminalSession session;

    @Before
    public void setUp() {
        session = new TerminalSession("term-1", "Terminal 1", "ws-1",
                new java.io.File("build/tmp-terminal"));
    }

    @Test
    public void initialSessionIsIdleWithEmptyOutput() {
        assertEquals(ProcessState.IDLE, session.getState());
        assertFalse(session.isRunning());
        assertEquals(0, session.getLineCount());
        assertFalse(session.hasExitCode());
        assertEquals(-1, session.getLastExitCode().intValue());
    }

    @Test
    public void tryMarkRunningRejectsWhileRunning() {
        assertTrue(session.tryMarkRunning());
        assertEquals(ProcessState.RUNNING, session.getState());
        assertFalse(session.tryMarkRunning());
    }

    @Test
    public void tryMarkRunningAllowsNewCommandAfterFinish() {
        assertTrue(session.tryMarkRunning());
        session.markFinished(ProcessState.COMPLETED, 0);
        assertTrue(session.tryMarkRunning());
    }

    @Test
    public void markFinishedRecordsExitCode() {
        assertTrue(session.tryMarkRunning());
        session.markFinished(ProcessState.FAILED, 3);
        assertEquals(ProcessState.FAILED, session.getState());
        assertTrue(session.hasExitCode());
        assertEquals(3, session.getLastExitCode().intValue());
    }

    @Test(expected = IllegalArgumentException.class)
    public void markFinishedRejectsRunningState() {
        session.markFinished(ProcessState.RUNNING, 0);
    }

    @Test
    public void scrollbackIsTrimmedToMaxLines() {
        for (int i = 0; i < TerminalSession.MAX_LINES + 25; i++) {
            session.appendLine(TerminalLine.Kind.STDOUT, "line-" + i);
        }
        assertEquals(TerminalSession.MAX_LINES, session.getLineCount());
        // Oldest lines were dropped, newest are retained.
        List<TerminalLine> lines = session.getLinesSnapshot();
        assertEquals("line-" + (TerminalSession.MAX_LINES + 24),
                lines.get(lines.size() - 1).getText());
    }

    @Test
    public void clearOutputEmptiesScrollback() {
        session.appendLine(TerminalLine.Kind.STDOUT, "hello");
        session.appendSystemLine("note");
        assertEquals(2, session.getLineCount());
        session.clearOutput();
        assertEquals(0, session.getLineCount());
    }

    @Test
    public void historyKeepsMostRecentFirstAndCapsSize() {
        for (int i = 0; i < TerminalSession.MAX_HISTORY + 10; i++) {
            session.addHistory("cmd-" + i);
        }
        List<String> recent = session.getRecentHistory();
        assertEquals(TerminalSession.MAX_HISTORY, recent.size());
        assertEquals("cmd-" + (TerminalSession.MAX_HISTORY + 9), recent.get(0));
        assertEquals("cmd-10", recent.get(recent.size() - 1));
    }

    @Test
    public void emptyHistoryCommandsAreIgnored() {
        session.addHistory("");
        assertTrue(session.isHistoryEmpty());
    }

    @Test
    public void listenersAreNotifiedForOutputAndStateChanges() {
        int[] outputEvents = {0};
        int[] stateEvents = {0};
        TerminalSession.Listener listener = new TerminalSession.Listener() {
            @Override
            public void onOutputChanged(TerminalSession s) {
                outputEvents[0]++;
            }

            @Override
            public void onStateChanged(TerminalSession s) {
                stateEvents[0]++;
            }
        };
        session.addListener(listener);
        session.appendLine(TerminalLine.Kind.STDOUT, "data");
        session.tryMarkRunning();
        assertEquals(1, outputEvents[0]);
        assertEquals(1, stateEvents[0]);

        session.removeListener(listener);
        session.appendLine(TerminalLine.Kind.STDOUT, "more");
        assertEquals(1, outputEvents[0]);
    }

    @Test
    public void snapshotIsImmutableCopyWithSameLineInstances() {
        session.appendLine(TerminalLine.Kind.STDOUT, "first");
        List<TerminalLine> first = session.getLinesSnapshot();
        session.appendLine(TerminalLine.Kind.STDOUT, "second");
        assertEquals(1, first.size());
        assertEquals(2, session.getLinesSnapshot().size());
        try {
            first.clear();
            fail("snapshot must be immutable");
        } catch (UnsupportedOperationException expected) {
            assertNotNull(expected);
        }
    }
}

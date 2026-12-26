package com.nexbytex.nxcode.ai.agent;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** State-machine rules: legal transitions, invalid transitions, terminals. */
public class AgentStateTest {

    @Test
    public void terminalFlags() {
        assertFalse(AgentState.IDLE.isTerminal());
        assertFalse(AgentState.RUNNING.isTerminal());
        assertFalse(AgentState.WAITING_FOR_APPROVAL.isTerminal());
        assertTrue(AgentState.COMPLETED.isTerminal());
        assertTrue(AgentState.CANCELLED.isTerminal());
        assertTrue(AgentState.FAILED.isTerminal());
    }

    @Test
    public void idleCanOnlyStartRunning() {
        assertTrue(AgentState.canTransition(AgentState.IDLE, AgentState.RUNNING));
        assertFalse(AgentState.canTransition(AgentState.IDLE, AgentState.COMPLETED));
        assertFalse(AgentState.canTransition(AgentState.IDLE, AgentState.CANCELLED));
        assertFalse(AgentState.canTransition(AgentState.IDLE, AgentState.FAILED));
        assertFalse(AgentState.canTransition(AgentState.IDLE,
                AgentState.WAITING_FOR_APPROVAL));
        assertFalse(AgentState.canTransition(AgentState.IDLE, AgentState.IDLE));
    }

    @Test
    public void runningCanOnlyEndInATerminalState() {
        assertTrue(AgentState.canTransition(AgentState.RUNNING, AgentState.COMPLETED));
        assertTrue(AgentState.canTransition(AgentState.RUNNING, AgentState.CANCELLED));
        assertTrue(AgentState.canTransition(AgentState.RUNNING, AgentState.FAILED));
        assertFalse(AgentState.canTransition(AgentState.RUNNING, AgentState.IDLE));
        assertFalse(AgentState.canTransition(AgentState.RUNNING, AgentState.RUNNING));
        // WAITING_FOR_APPROVAL is a session overlay, never a task state.
        assertFalse(AgentState.canTransition(AgentState.RUNNING,
                AgentState.WAITING_FOR_APPROVAL));
    }

    @Test
    public void waitingCanOnlyEndInATerminalState() {
        assertTrue(AgentState.canTransition(AgentState.WAITING_FOR_APPROVAL,
                AgentState.COMPLETED));
        assertTrue(AgentState.canTransition(AgentState.WAITING_FOR_APPROVAL,
                AgentState.CANCELLED));
        assertTrue(AgentState.canTransition(AgentState.WAITING_FOR_APPROVAL,
                AgentState.FAILED));
        assertFalse(AgentState.canTransition(AgentState.WAITING_FOR_APPROVAL,
                AgentState.RUNNING));
    }

    @Test
    public void terminalStatesAreAbsorbing() {
        for (AgentState terminal : new AgentState[]{
                AgentState.COMPLETED, AgentState.CANCELLED, AgentState.FAILED}) {
            for (AgentState target : AgentState.values()) {
                assertFalse("terminal " + terminal + " must not reach " + target,
                        AgentState.canTransition(terminal, target));
            }
        }
    }

    @Test
    public void nullArgumentsAreRejected() {
        assertFalse(AgentState.canTransition(null, AgentState.RUNNING));
        assertFalse(AgentState.canTransition(AgentState.IDLE, null));
        assertFalse(AgentState.canTransition(null, null));
    }
}

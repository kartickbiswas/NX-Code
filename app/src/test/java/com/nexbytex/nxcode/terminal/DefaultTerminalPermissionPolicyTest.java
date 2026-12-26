package com.nexbytex.nxcode.terminal;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

import org.junit.Test;

public class DefaultTerminalPermissionPolicyTest {

    private final DefaultTerminalPermissionPolicy policy =
            new DefaultTerminalPermissionPolicy("agent commands require permission");

    @Test
    public void userCommandsAreAllowed() {
        assertNull(policy.denyReason("ls", CommandSource.USER));
        assertNull(policy.denyReason("rm -rf build", CommandSource.USER));
    }

    @Test
    public void agentCommandsAreDeniedWithReason() {
        String reason = policy.denyReason("ls", CommandSource.AGENT);
        assertNotNull(reason);
        assertEquals("agent commands require permission", reason);
    }
}

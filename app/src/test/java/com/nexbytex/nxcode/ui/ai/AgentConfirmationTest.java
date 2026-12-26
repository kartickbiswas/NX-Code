package com.nexbytex.nxcode.ui.ai;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public class AgentConfirmationTest {

    @Test
    public void storesTargetFileAndChanges() {
        AgentConfirmation confirmation = new AgentConfirmation(
                "src/Login.java",
                Arrays.asList("+ added validation", "- removed duplicate condition"),
                42L);
        assertEquals("src/Login.java", confirmation.getTargetFile());
        assertEquals(2, confirmation.getChanges().size());
        assertEquals("+ added validation", confirmation.getChanges().get(0));
        assertEquals("- removed duplicate condition", confirmation.getChanges().get(1));
        assertEquals(42L, confirmation.getTimestamp());
    }

    @Test
    public void copiesSourceListDefensively() {
        List<String> source = new ArrayList<>();
        source.add("+ initial change");
        AgentConfirmation confirmation =
                new AgentConfirmation("src/App.java", source, 1L);
        source.add("+ late change");
        assertEquals(1, confirmation.getChanges().size());
        assertEquals("+ initial change", confirmation.getChanges().get(0));
    }

    @Test
    public void changesAreUnmodifiable() {
        AgentConfirmation confirmation = new AgentConfirmation(
                "src/App.java", Arrays.asList("+ line"), 1L);
        try {
            confirmation.getChanges().add("+ injected");
            fail("changes list must be unmodifiable");
        } catch (UnsupportedOperationException expected) {
            assertTrue(true);
        }
    }

    @Test
    public void equalityUsesAllFields() {
        AgentConfirmation base = new AgentConfirmation(
                "src/Login.java", Arrays.asList("+ a"), 7L);
        AgentConfirmation same = new AgentConfirmation(
                "src/Login.java", Arrays.asList("+ a"), 7L);
        assertEquals(base, same);
        assertEquals(base.hashCode(), same.hashCode());
        assertNotEquals(base, new AgentConfirmation(
                "src/Other.java", Arrays.asList("+ a"), 7L));
        assertNotEquals(base, new AgentConfirmation(
                "src/Login.java", Arrays.asList("+ b"), 7L));
        assertNotEquals(base, new AgentConfirmation(
                "src/Login.java", Arrays.asList("+ a"), 8L));
    }
}

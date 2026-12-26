package com.nexbytex.nxcode.data.workspace;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class UuidWorkspaceIdGeneratorTest {

    private final UuidWorkspaceIdGenerator generator = new UuidWorkspaceIdGenerator();

    @Test
    public void idsUseWorkspacePrefix() {
        assertTrue(generator.nextId().startsWith("ws-"));
    }

    @Test
    public void consecutiveIdsAreUnique() {
        String first = generator.nextId();
        String second = generator.nextId();
        assertNotEquals(first, second);
        assertEquals(first.length(), second.length());
    }

    @Test
    public void idsAreNonEmptyBeyondPrefix() {
        String id = generator.nextId();
        assertTrue(id.length() > "ws-".length());
        assertFalse(id.endsWith("ws-"));
    }
}

package com.nexbytex.nxcode.data.plugin;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.nexbytex.nxcode.data.model.PluginRecord;
import com.nexbytex.nxcode.data.model.PluginType;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** Grant rules: only declared permissions can ever be granted. */
public class PluginPermissionManagerTest {

    private final PluginPermissionManager manager = new PluginPermissionManager();

    private PluginRecord record(List<String> declared, List<String> granted) {
        return new PluginRecord.Builder()
                .id("com.example.tool")
                .name("Tool")
                .version("1.0.0")
                .type(PluginType.COMMUNITY)
                .declaredPermissions(declared)
                .grantedPermissions(granted)
                .enabled(true)
                .build();
    }

    @Test
    public void grantOnlyRecordsDeclaredPermissions() {
        PluginRecord source = record(Arrays.asList("workspace.read"), Collections.emptyList());
        PluginRecord updated = manager.grant(source, Arrays.asList(
                PluginPermission.WORKSPACE_READ, PluginPermission.NETWORK_ACCESS));
        assertEquals(Collections.singletonList("workspace.read"),
                updated.getGrantedPermissions());
        assertFalse(updated.hasGrantedPermission("network.access"));
    }

    @Test
    public void isGrantedRequiresDeclaredAndGranted() {
        PluginRecord declaredOnly = record(Arrays.asList("workspace.read"),
                Collections.emptyList());
        assertFalse(manager.isGranted(declaredOnly, PluginPermission.WORKSPACE_READ));

        PluginRecord both = record(Arrays.asList("workspace.read"),
                Arrays.asList("workspace.read"));
        assertTrue(manager.isGranted(both, PluginPermission.WORKSPACE_READ));

        // Granted without being declared (corrupt data) does not count.
        PluginRecord grantedOnly = record(Collections.emptyList(),
                Arrays.asList("workspace.read"));
        assertFalse(manager.isGranted(grantedOnly, PluginPermission.WORKSPACE_READ));
    }

    @Test
    public void grantIsIdempotentAndDoesNotMutateSource() {
        PluginRecord source = record(Arrays.asList("workspace.read"), Collections.emptyList());
        PluginRecord first = manager.grant(source,
                Collections.singletonList(PluginPermission.WORKSPACE_READ));
        PluginRecord second = manager.grant(first,
                Collections.singletonList(PluginPermission.WORKSPACE_READ));
        assertEquals(first, second);
        assertTrue(source.getGrantedPermissions().isEmpty());
    }

    @Test
    public void revokeRemovesOnlyTheGivenPermission() {
        PluginRecord source = record(Arrays.asList("workspace.read", "workspace.write"),
                Arrays.asList("workspace.read", "workspace.write"));
        PluginRecord updated = manager.revoke(source, PluginPermission.WORKSPACE_READ);
        assertEquals(Collections.singletonList("workspace.write"),
                updated.getGrantedPermissions());
        assertEquals(2, source.getGrantedPermissions().size());
    }

    @Test
    public void revokeAllEmptiesGrantsAndLeavesDeclarationIntact() {
        PluginRecord source = record(Arrays.asList("workspace.read", "workspace.write"),
                Arrays.asList("workspace.read", "workspace.write"));
        PluginRecord updated = manager.revokeAll(source);
        assertTrue(updated.getGrantedPermissions().isEmpty());
        assertEquals(2, updated.getDeclaredPermissions().size());
    }

    @Test
    public void declaredOfParsesKnownIdsAndSkipsUnknown() {
        PluginRecord source = record(
                Arrays.asList("workspace.read", "root.device", "workspace.create"),
                Collections.emptyList());
        List<PluginPermission> declared = manager.declaredOf(source);
        assertEquals(Arrays.asList(PluginPermission.WORKSPACE_READ,
                PluginPermission.WORKSPACE_CREATE), declared);
    }

    @Test
    public void permissionIdsAreStable() {
        assertEquals("workspace.read", PluginPermission.WORKSPACE_READ.getId());
        assertEquals("workspace.write", PluginPermission.WORKSPACE_WRITE.getId());
        assertEquals("workspace.create", PluginPermission.WORKSPACE_CREATE.getId());
        assertEquals("terminal.execute", PluginPermission.TERMINAL_EXECUTE.getId());
        assertEquals("network.access", PluginPermission.NETWORK_ACCESS.getId());
        assertEquals(PluginPermission.WORKSPACE_READ, PluginPermission.fromId("workspace.read"));
        assertEquals(null, PluginPermission.fromId("nope"));
        assertFalse(PluginPermission.isKnownId(null));
    }
}

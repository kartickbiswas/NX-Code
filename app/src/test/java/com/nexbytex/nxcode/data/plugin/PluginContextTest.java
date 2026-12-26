package com.nexbytex.nxcode.data.plugin;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.nexbytex.nxcode.data.model.PluginRecord;
import com.nexbytex.nxcode.data.model.PluginType;
import com.nexbytex.nxcode.data.storage.FakeWorkspaceStorage;

import org.junit.Before;
import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

/** Scoped plugin access: enabled check, permission gate, path safety. */
public class PluginContextTest {

    private static final String ROOT = FakeWorkspaceStorage.ROOT;

    private final FakeWorkspaceStorage storage = new FakeWorkspaceStorage();
    private final PluginPermissionManager permissionManager = new PluginPermissionManager();

    private Map<String, PluginRecord> records;
    private PluginContext context;

    @Before
    public void setUp() {
        records = new HashMap<>();
        context = new PluginContext("com.example.tool",
                pluginId -> records.get(pluginId), permissionManager, storage);
        storage.addDirectory(ROOT);
        Map<String, String> files = new HashMap<>();
        files.put("readme.txt", "hello plugin");
        storage.restoreDirectory(ROOT, files);
    }

    private PluginRecord record(boolean enabled, boolean grantedRead) {
        return new PluginRecord.Builder()
                .id("com.example.tool")
                .name("Tool")
                .version("1.0.0")
                .type(PluginType.COMMUNITY)
                .declaredPermissions(Arrays.asList("workspace.read"))
                .grantedPermissions(grantedRead
                        ? Arrays.asList("workspace.read") : Collections.emptyList())
                .enabled(enabled)
                .build();
    }

    @Test
    public void readsFileWhenEnabledAndGranted() {
        records.put("com.example.tool", record(true, true));
        PluginResult<String> result = context.readFile(ROOT, "readme.txt");
        assertTrue(result.isSuccess());
        assertEquals("hello plugin", result.getData());
    }

    @Test
    public void missingPluginIsNotFound() {
        PluginResult<String> result = context.readFile(ROOT, "readme.txt");
        assertEquals(PluginError.NOT_FOUND, result.getError());
    }

    @Test
    public void disabledPluginLosesAccessEvenWithGrant() {
        records.put("com.example.tool", record(false, true));
        assertEquals(PluginError.PLUGIN_DISABLED,
                context.readFile(ROOT, "readme.txt").getError());
        assertFalse(context.hasPermission(PluginPermission.WORKSPACE_READ));
    }

    @Test
    public void enabledWithoutGrantIsDenied() {
        records.put("com.example.tool", record(true, false));
        assertEquals(PluginError.PERMISSION_DENIED,
                context.readFile(ROOT, "readme.txt").getError());
        assertFalse(context.hasPermission(PluginPermission.WORKSPACE_READ));
    }

    @Test
    public void missingFileIsReadFailed() {
        records.put("com.example.tool", record(true, true));
        assertEquals(PluginError.READ_FAILED,
                context.readFile(ROOT, "absent.txt").getError());
    }

    @Test
    public void traversalAndUnsafeNamesAreRejectedBeforeStorage() {
        records.put("com.example.tool", record(true, true));
        assertEquals(PluginError.INVALID_PATH,
                context.readFile(ROOT, "../secret.txt").getError());
        assertEquals(PluginError.INVALID_PATH,
                context.readFile(ROOT, "a/b.txt").getError());
        assertEquals(PluginError.INVALID_PATH, context.readFile(ROOT, "").getError());
        assertEquals(PluginError.INVALID_PATH, context.readFile(ROOT, "..").getError());
        assertEquals(PluginError.INVALID_PATH, context.readFile(ROOT, ".").getError());
        assertEquals(PluginError.INVALID_PATH,
                context.readFile(ROOT, "a\\b.txt").getError());
        assertEquals(PluginError.INVALID_PATH,
                context.readFile(ROOT, "a\0b.txt").getError());
    }

    @Test
    public void isSafeFileNameRules() {
        assertTrue(PluginContext.isSafeFileName("index.html"));
        assertTrue(PluginContext.isSafeFileName(".gitignore"));
        assertTrue(PluginContext.isSafeFileName("file with spaces.txt"));
        assertFalse(PluginContext.isSafeFileName(""));
        assertFalse(PluginContext.isSafeFileName(null));
        assertFalse(PluginContext.isSafeFileName(".."));
        assertFalse(PluginContext.isSafeFileName("."));
        assertFalse(PluginContext.isSafeFileName("dir/file"));
        assertFalse(PluginContext.isSafeFileName("dir\\file"));
    }

    @Test
    public void hasPermissionTracksLiveRecordState() {
        records.put("com.example.tool", record(true, true));
        assertTrue(context.hasPermission(PluginPermission.WORKSPACE_READ));
        // Uninstalling (record disappears) revokes access immediately.
        records.remove("com.example.tool");
        assertFalse(context.hasPermission(PluginPermission.WORKSPACE_READ));
    }

    @Test
    public void incompatibleApiVersionDeniesAccessEvenWhenGranted() {
        records.put("com.example.tool", new PluginRecord.Builder()
                .id("com.example.tool")
                .name("Tool")
                .version("1.0.0")
                .apiVersion(PluginApiVersion.CURRENT + 1)
                .type(PluginType.COMMUNITY)
                .declaredPermissions(Collections.singletonList("workspace.read"))
                .grantedPermissions(Collections.singletonList("workspace.read"))
                .enabled(true)
                .build());
        assertEquals(PluginError.INCOMPATIBLE_API,
                context.readFile(ROOT, "readme.txt").getError());
        assertFalse(context.hasPermission(PluginPermission.WORKSPACE_READ));
    }
}

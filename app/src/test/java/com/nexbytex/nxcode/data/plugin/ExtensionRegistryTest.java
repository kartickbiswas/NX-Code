package com.nexbytex.nxcode.data.plugin;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Before;
import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/** Contribution registration, filtering by owner state, and reliable cleanup. */
public class ExtensionRegistryTest {

    private final Set<String> enabled = new HashSet<>();
    private ExtensionRegistry registry;

    @Before
    public void setUp() {
        enabled.clear();
        registry = new ExtensionRegistry(
                pluginId -> pluginId != null && enabled.contains(pluginId));
    }

    private ExtensionContribution contribution(String pluginId, ExtensionPoint point,
                                               String extensionId) {
        Map<String, String> data = new HashMap<>();
        data.put("k", extensionId);
        return new ExtensionContribution(pluginId, point, extensionId, data);
    }

    @Test
    public void registerAndQueryByPoint() {
        registry.register(contribution("com.a", ExtensionPoint.PROJECT_TYPE, "t1"));
        registry.register(contribution("com.a", ExtensionPoint.THEME, "th1"));
        registry.register(contribution("com.b", ExtensionPoint.PROJECT_TYPE, "t2"));
        assertEquals(2, registry.getAll(ExtensionPoint.PROJECT_TYPE).size());
        assertEquals(1, registry.getAll(ExtensionPoint.THEME).size());
        assertTrue(registry.getAll(ExtensionPoint.AI).isEmpty());
        assertEquals(3, registry.totalCount());
    }

    @Test
    public void duplicateExtensionIdAtSamePointIsReplaced() {
        ExtensionContribution first = contribution("com.a", ExtensionPoint.COMMAND, "run");
        ExtensionContribution second = contribution("com.a", ExtensionPoint.COMMAND, "run");
        registry.register(first);
        registry.register(second);
        assertEquals(1, registry.getAll(ExtensionPoint.COMMAND).size());
        assertEquals(1, registry.count("com.a"));
    }

    @Test
    public void sameExtensionIdFromDifferentPluginsCoexists() {
        registry.register(contribution("com.a", ExtensionPoint.COMMAND, "run"));
        registry.register(contribution("com.b", ExtensionPoint.COMMAND, "run"));
        assertEquals(2, registry.getAll(ExtensionPoint.COMMAND).size());
    }

    @Test
    public void unregisterPluginRemovesAllItsContributionsOnly() {
        registry.register(contribution("com.a", ExtensionPoint.COMMAND, "run"));
        registry.register(contribution("com.a", ExtensionPoint.THEME, "dark"));
        registry.register(contribution("com.b", ExtensionPoint.COMMAND, "build"));
        registry.unregisterPlugin("com.a");
        assertEquals(0, registry.count("com.a"));
        assertEquals(1, registry.count("com.b"));
        assertEquals(1, registry.totalCount());
    }

    @Test
    public void unregisterNullIsIgnoredAndMissingIsNoOp() {
        registry.register(contribution("com.a", ExtensionPoint.COMMAND, "run"));
        registry.unregisterPlugin(null);
        registry.unregisterPlugin("com.absent");
        assertEquals(1, registry.totalCount());
    }

    @Test
    public void getEnabledFiltersByOwnerState() {
        registry.register(contribution("com.a", ExtensionPoint.PROJECT_TYPE, "t1"));
        registry.register(contribution("com.b", ExtensionPoint.PROJECT_TYPE, "t2"));
        enabled.add("com.a");
        assertEquals(1, registry.getEnabled(ExtensionPoint.PROJECT_TYPE).size());
        assertEquals("com.a",
                registry.getEnabled(ExtensionPoint.PROJECT_TYPE).get(0).getPluginId());
        // Disabling the owner hides its contribution without losing the registration.
        enabled.clear();
        assertTrue(registry.getEnabled(ExtensionPoint.PROJECT_TYPE).isEmpty());
        assertEquals(2, registry.getAll(ExtensionPoint.PROJECT_TYPE).size());
    }

    @Test
    public void pluginIdsExposesOwners() {
        registry.register(contribution("com.a", ExtensionPoint.COMMAND, "run"));
        registry.register(contribution("com.b", ExtensionPoint.THEME, "dark"));
        assertEquals(new HashSet<>(Arrays.asList("com.a", "com.b")),
                new HashSet<>(registry.pluginIds()));
    }

    @Test
    public void registerAllHandlesNullAndOrder() {
        registry.registerAll(null);
        assertEquals(0, registry.totalCount());
        registry.registerAll(Arrays.asList(
                contribution("com.a", ExtensionPoint.EDITOR, "e1"),
                contribution("com.a", ExtensionPoint.EDITOR, "e2")));
        assertEquals(2, registry.count("com.a"));
        assertEquals("e1", registry.getAll(ExtensionPoint.EDITOR).get(0).getExtensionId());
    }

    @Test
    public void contributionsExposeStringData() {
        ExtensionContribution contribution = new ExtensionContribution("com.a",
                ExtensionPoint.PROJECT_TYPE, "projectType.Website",
                Collections.singletonMap("type", "Website"));
        assertEquals("Website", contribution.getData().get("type"));
    }

    @Test
    public void extensionPointIdsAreStable() {
        assertEquals("projectType", ExtensionPoint.PROJECT_TYPE.getId());
        assertEquals("fileAction", ExtensionPoint.FILE_ACTION.getId());
        assertEquals(ExtensionPoint.AI, ExtensionPoint.fromId("ai"));
        assertEquals(null, ExtensionPoint.fromId("nope"));
    }
}

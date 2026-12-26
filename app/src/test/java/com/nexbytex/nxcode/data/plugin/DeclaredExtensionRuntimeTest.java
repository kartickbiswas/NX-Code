package com.nexbytex.nxcode.data.plugin;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import com.nexbytex.nxcode.data.model.PluginRecord;
import com.nexbytex.nxcode.data.model.PluginType;

import org.junit.Before;
import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Activation lifecycle of the constrained (non-executing) runtime. */
public class DeclaredExtensionRuntimeTest {

    private final SetLike enabled = new SetLike();
    private ExtensionRegistry extensionRegistry;
    private Map<String, List<ExtensionContribution>> source;

    private DeclaredExtensionRuntime runtime;

    @Before
    public void setUp() {
        enabled.ids.clear();
        extensionRegistry = new ExtensionRegistry(
                pluginId -> pluginId != null && enabled.ids.contains(pluginId));
        source = new HashMap<>();
        runtime = new DeclaredExtensionRuntime(extensionRegistry, pluginId -> {
            List<ExtensionContribution> contributions = source.get(pluginId);
            if (contributions == null) {
                return Collections.emptyList();
            }
            if (contributions == FAIL) {
                throw new IllegalStateException("catalog exploded");
            }
            return contributions;
        });
    }

    private static final List<ExtensionContribution> FAIL =
            Collections.unmodifiableList(Collections.emptyList());

    private PluginRecord record(String id) {
        return new PluginRecord.Builder()
                .id(id)
                .name(id)
                .version("1.0.0")
                .type(PluginType.COMMUNITY)
                .enabled(true)
                .build();
    }

    private ExtensionContribution contribution(String pluginId, String extensionId) {
        Map<String, String> data = new HashMap<>();
        data.put("k", extensionId);
        return new ExtensionContribution(pluginId, ExtensionPoint.COMMAND, extensionId, data);
    }

    @Test
    public void activateRegistersDeclaredContributions() {
        source.put("com.a", Arrays.asList(contribution("com.a", "run"),
                contribution("com.a", "build")));
        PluginResult<Void> result = runtime.activate(record("com.a"));
        assertTrue(result.isSuccess());
        assertEquals(2, extensionRegistry.count("com.a"));
    }

    @Test
    public void activateReplacesPreviousContributionsOnReactivate() {
        source.put("com.a", Collections.singletonList(contribution("com.a", "run")));
        runtime.activate(record("com.a"));
        source.put("com.a", Collections.singletonList(contribution("com.a", "build")));
        runtime.activate(record("com.a"));
        assertEquals(1, extensionRegistry.count("com.a"));
        assertEquals("build",
                extensionRegistry.getAll(ExtensionPoint.COMMAND).get(0).getExtensionId());
    }

    @Test
    public void activateWithNoDeclaredContributionsIsStillSuccess() {
        PluginResult<Void> result = runtime.activate(record("com.unknown"));
        assertTrue(result.isSuccess());
        assertEquals(0, extensionRegistry.totalCount());
    }

    @Test
    public void deactivateRemovesEverythingThePluginRegistered() {
        source.put("com.a", Collections.singletonList(contribution("com.a", "run")));
        source.put("com.b", Collections.singletonList(contribution("com.b", "build")));
        runtime.activate(record("com.a"));
        runtime.activate(record("com.b"));
        PluginResult<Void> result = runtime.deactivate("com.a");
        assertTrue(result.isSuccess());
        assertEquals(0, extensionRegistry.count("com.a"));
        assertEquals(1, extensionRegistry.count("com.b"));
    }

    @Test
    public void deactivateIsIdempotent() {
        assertTrue(runtime.deactivate("com.absent").isSuccess());
        assertTrue(runtime.deactivate("com.absent").isSuccess());
    }

    @Test
    public void failingSourceFailsOnlyThatPlugin() {
        source.put("com.bad", FAIL);
        source.put("com.good", Collections.singletonList(contribution("com.good", "run")));
        // Register the healthy plugin first.
        assertTrue(runtime.activate(record("com.good")).isSuccess());

        PluginResult<Void> bad = runtime.activate(record("com.bad"));
        assertEquals(PluginError.ACTIVATION_FAILED, bad.getError());
        // Failure isolation: the healthy plugin is untouched.
        assertEquals(1, extensionRegistry.count("com.good"));
    }

    /** Tiny helper so the enabled-check lambda reads naturally. */
    private static final class SetLike {
        final java.util.Set<String> ids = new java.util.HashSet<>();
    }
}

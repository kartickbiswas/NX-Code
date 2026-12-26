package com.nexbytex.nxcode.data.plugin;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.nexbytex.nxcode.data.model.PluginRecord;
import com.nexbytex.nxcode.data.model.PluginType;

import org.junit.Before;
import org.junit.Test;

import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

/** Registry state + persistence after every mutation. */
public class PluginRegistryTest {

    private final AtomicReference<String> metadata = new AtomicReference<>();
    private PluginRegistry registry;

    @Before
    public void setUp() {
        metadata.set(null);
        PluginStorage storage = new PluginStorage(new PluginStorage.MetadataStore() {
            @Override
            public String loadMetadata() {
                return metadata.get();
            }

            @Override
            public void saveMetadata(String data) {
                metadata.set(data);
            }
        }, new java.io.File("build/test-plugin-packages"));
        registry = new PluginRegistry(storage);
    }

    private PluginRecord record(String id, boolean enabled) {
        return new PluginRecord.Builder()
                .id(id)
                .name(id)
                .version("1.0.0")
                .type(PluginType.COMMUNITY)
                .enabled(enabled)
                .build();
    }

    @Test
    public void loadReadsPersistedRecords() {
        registry.put(record("com.a", true));
        PluginRegistry reloaded = new PluginRegistry(registryStorage());
        reloaded.load();
        assertNotNull(reloaded.find("com.a"));
        assertTrue(reloaded.find("com.a").isEnabled());
    }

    @Test
    public void putPersistsAndReplaces() {
        registry.put(record("com.a", false));
        registry.put(record("com.a", true));
        assertEquals(1, registry.size());
        assertTrue(registry.find("com.a").isEnabled());
        PluginRegistry reloaded = new PluginRegistry(registryStorage());
        reloaded.load();
        assertEquals(1, reloaded.size());
    }

    @Test
    public void removePersistsAndReportsAbsence() {
        registry.put(record("com.a", true));
        assertTrue(registry.remove("com.a"));
        assertFalse(registry.remove("com.a"));
        assertNull(registry.find("com.a"));
        PluginRegistry reloaded = new PluginRegistry(registryStorage());
        reloaded.load();
        assertNull(reloaded.find("com.a"));
    }

    @Test
    public void findIsNullSafe() {
        assertNull(registry.find("missing"));
        assertNull(registry.find(null));
    }

    @Test
    public void getAllIsInsertionOrderedAndDefensive() {
        registry.put(record("com.b", true));
        registry.put(record("com.a", true));
        List<PluginRecord> all = registry.getAll();
        assertEquals("com.b", all.get(0).getId());
        assertEquals("com.a", all.get(1).getId());
        try {
            all.add(record("com.c", true));
            org.junit.Assert.fail("getAll must return an unmodifiable list");
        } catch (UnsupportedOperationException expected) {
            // intentional
        }
    }

    @Test
    public void mutationsPersistForTheNextLoad() {
        registry.put(record("com.a", true));
        PluginRegistry next = new PluginRegistry(registryStorage());
        next.load();
        next.put(record("com.b", true));
        PluginRegistry third = new PluginRegistry(registryStorage());
        third.load();
        assertNotNull(third.find("com.a"));
        assertNotNull(third.find("com.b"));
        assertTrue(third.find("com.a").isEnabled());
    }

    private PluginStorage registryStorage() {
        return new PluginStorage(new PluginStorage.MetadataStore() {
            @Override
            public String loadMetadata() {
                return metadata.get();
            }

            @Override
            public void saveMetadata(String data) {
                metadata.set(data);
            }
        }, new java.io.File("build/test-plugin-packages"));
    }
}

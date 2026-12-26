package com.nexbytex.nxcode.ai.local;

import org.junit.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** Step 19A: metadata-only persistence for the explicitly imported model. */
public class LocalModelPreferencesTest {

    @Test
    public void roundTripsEveryStoredField() {
        Map<String, String> backing = new HashMap<>();
        LocalModelPreferences preferences = LocalModelPreferences.inMemory(backing);
        LocalModelDescriptor descriptor = LocalModelDescriptor.builder(
                        "qwen-1", "Qwen 1", "qwen-1.litertlm", "litertlm")
                .sha256("0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef")
                .sizeBytes(2048L)
                .estimatedMemoryBytes(4096L)
                .build();

        preferences.save(descriptor);
        LocalModelDescriptor loaded = preferences.load();

        assertEquals(descriptor.getId(), loaded.getId());
        assertEquals(descriptor.getDisplayName(), loaded.getDisplayName());
        assertEquals(descriptor.getFileName(), loaded.getFileName());
        assertEquals(descriptor.getFormat(), loaded.getFormat());
        assertEquals(descriptor.getExpectedSha256(), loaded.getExpectedSha256());
        assertEquals(descriptor.getExpectedSizeBytes(), loaded.getExpectedSizeBytes());
        assertEquals(descriptor.getEstimatedMemoryBytes(), loaded.getEstimatedMemoryBytes());
    }

    @Test
    public void loadReturnsNullWhenNothingWasStored() {
        assertNull(LocalModelPreferences.inMemory(new HashMap<>()).load());
    }

    @Test
    public void loadTreatsHandEditedMetadataAsNotInstalled() {
        Map<String, String> backing = new HashMap<>();
        LocalModelPreferences preferences = LocalModelPreferences.inMemory(backing);
        preferences.save(LocalModelDescriptor.builder(
                "model", "Model", "model.litertlm", "litertlm").build());

        backing.put("file_name", "model.bin"); // no longer matches the format
        assertNull(preferences.load());

        backing.put("file_name", "../escape.litertlm");
        assertNull(preferences.load());

        backing.put("file_name", "model.litertlm");
        backing.put("format", "");
        assertNull(preferences.load());
    }

    @Test
    public void saveReplacesThePreviousSnapshotAndClearRemovesIt() {
        Map<String, String> backing = new HashMap<>();
        LocalModelPreferences preferences = LocalModelPreferences.inMemory(backing);
        preferences.save(LocalModelDescriptor.builder(
                        "first", "First", "first.litertlm", "litertlm")
                .sha256("0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef")
                .build());

        preferences.save(LocalModelDescriptor.builder(
                "second", "Second", "second.litertlm", "litertlm").build());

        LocalModelDescriptor loaded = preferences.load();
        assertEquals("second", loaded.getId());
        assertNull("a dropped digest must not survive", loaded.getExpectedSha256());

        preferences.clear();
        assertNull(preferences.load());
        assertTrue(backing.isEmpty());
    }
}

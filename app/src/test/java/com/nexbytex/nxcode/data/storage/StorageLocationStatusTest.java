package com.nexbytex.nxcode.data.storage;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class StorageLocationStatusTest {

    private static final String TREE = "content://nx.test/storage/NX Code";

    @Test
    public void unsetOrBlankTreeIsNotSet() {
        assertEquals(StorageLocationStatus.State.NOT_SET,
                StorageLocationStatus.resolve(null, null));
        assertEquals(StorageLocationStatus.State.NOT_SET,
                StorageLocationStatus.resolve("", TreeState.NO_PERMISSION));
        assertEquals(StorageLocationStatus.State.NOT_SET,
                StorageLocationStatus.resolve("   ", null));
    }

    @Test
    public void configuredTreeWithoutProbeIsUnavailableNotEmpty() {
        assertEquals(StorageLocationStatus.State.UNAVAILABLE,
                StorageLocationStatus.resolve(TREE, null));
    }

    @Test
    public void probeStatesMapToActionableLocationStates() {
        assertEquals(StorageLocationStatus.State.OK,
                StorageLocationStatus.resolve(TREE, TreeState.OK));
        assertEquals(StorageLocationStatus.State.NO_PERMISSION,
                StorageLocationStatus.resolve(TREE, TreeState.NO_PERMISSION));
        assertEquals(StorageLocationStatus.State.MISSING,
                StorageLocationStatus.resolve(TREE, TreeState.MISSING));
        assertEquals(StorageLocationStatus.State.UNAVAILABLE,
                StorageLocationStatus.resolve(TREE, TreeState.ERROR));
    }

    @Test
    public void onlyAHealthyLocationNeedsNoRecovery() {
        assertFalse(StorageLocationStatus.requiresRecovery(StorageLocationStatus.State.OK));
        assertTrue(StorageLocationStatus.requiresRecovery(
                StorageLocationStatus.State.NOT_SET));
        assertTrue(StorageLocationStatus.requiresRecovery(
                StorageLocationStatus.State.NO_PERMISSION));
        assertTrue(StorageLocationStatus.requiresRecovery(
                StorageLocationStatus.State.MISSING));
        assertTrue(StorageLocationStatus.requiresRecovery(
                StorageLocationStatus.State.UNAVAILABLE));
    }
}

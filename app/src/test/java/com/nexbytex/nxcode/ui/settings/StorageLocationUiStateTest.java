package com.nexbytex.nxcode.ui.settings;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.nexbytex.nxcode.data.storage.StorageLocationStatus;

import org.junit.Test;

public class StorageLocationUiStateTest {

    @Test
    public void loadingStateHasNoResolvedLocation() {
        StorageLocationUiState state = StorageLocationUiState.loading();

        assertTrue(state.isLoading());
        assertEquals(StorageLocationStatus.State.NOT_SET, state.getState());
        assertNull(state.getPath());
        assertFalse(state.hasPath());
    }

    @Test
    public void resolvedStateCarriesPathAndStatus() {
        StorageLocationUiState state = StorageLocationUiState.of(
                StorageLocationStatus.State.NO_PERMISSION, "Download/NX Code");

        assertFalse(state.isLoading());
        assertEquals(StorageLocationStatus.State.NO_PERMISSION, state.getState());
        assertEquals("Download/NX Code", state.getPath());
        assertTrue(state.hasPath());
    }

    @Test
    public void missingPathIsNotReportedAsPresent() {
        assertFalse(StorageLocationUiState.of(
                StorageLocationStatus.State.NOT_SET, null).hasPath());
        assertFalse(StorageLocationUiState.of(
                StorageLocationStatus.State.NOT_SET, "  ").hasPath());
    }
}

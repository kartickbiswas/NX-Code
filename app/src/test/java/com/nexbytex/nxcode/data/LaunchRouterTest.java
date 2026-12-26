package com.nexbytex.nxcode.data;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class LaunchRouterTest {

    @Test
    public void setupIncompleteRoutesToStorageSetup() {
        assertEquals(LaunchRouter.Destination.STORAGE_SETUP, LaunchRouter.route(false));
    }

    @Test
    public void setupCompleteRoutesToHome() {
        assertEquals(LaunchRouter.Destination.HOME, LaunchRouter.route(true));
    }
}

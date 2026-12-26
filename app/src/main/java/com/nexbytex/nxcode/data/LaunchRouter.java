package com.nexbytex.nxcode.data;

public final class LaunchRouter {

    public enum Destination {
        STORAGE_SETUP,
        HOME
    }

    private LaunchRouter() {
    }

    public static Destination route(boolean setupCompleted) {
        return setupCompleted ? Destination.HOME : Destination.STORAGE_SETUP;
    }
}

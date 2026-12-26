package com.nexbytex.nxcode.data.plugin;

/**
 * Versioned plugin API contract. Manifests declare the API version they were built for;
 * NX Code accepts versions within {@code [MIN_SUPPORTED, CURRENT]}.
 *
 * <p>Current API version: v1.
 */
public final class PluginApiVersion {

    /** Highest API version this build understands. */
    public static final int CURRENT = 1;

    /** Oldest API version still accepted. */
    public static final int MIN_SUPPORTED = 1;

    private PluginApiVersion() {
    }

    public static boolean isSupported(int apiVersion) {
        return apiVersion >= MIN_SUPPORTED && apiVersion <= CURRENT;
    }
}

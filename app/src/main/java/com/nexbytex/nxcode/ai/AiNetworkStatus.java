package com.nexbytex.nxcode.ai;

/**
 * Minimal network reachability check for remote providers. Implemented by the
 * app with the platform connectivity service; tests inject a fixed value.
 */
public interface AiNetworkStatus {

    /** True when a network is currently available for outbound HTTPS. */
    boolean isOnline();
}

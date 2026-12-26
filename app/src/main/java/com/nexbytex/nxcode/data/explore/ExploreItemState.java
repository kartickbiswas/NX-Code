package com.nexbytex.nxcode.data.explore;

/**
 * Truthful status of a discovery entry.
 *
 * <p>{@link #INSTALLED} is only produced when a real plugin registry record exists for the
 * entry's plugin id. Catalogue entries never claim installation on their own.
 */
public enum ExploreItemState {
    /** Verified in the plugin registry. */
    INSTALLED,
    /** A plugin entry with no registry record. */
    NOT_INSTALLED,
    /** A project template whose project type is provided by an enabled plugin. */
    AVAILABLE,
    /** A project template whose provider is missing or disabled. */
    UNAVAILABLE
}

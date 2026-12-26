package com.nexbytex.nxcode.data.storage;

/**
 * Outcome of checking a SAF document tree.
 */
public enum TreeState {
    /** Tree exists and is readable/writable with the persisted permission. */
    OK,
    /** The tree document no longer exists (deleted externally). */
    MISSING,
    /** No persisted permission, or the provider refused access. */
    NO_PERMISSION,
    /** Unexpected provider/IO failure while checking. */
    ERROR
}

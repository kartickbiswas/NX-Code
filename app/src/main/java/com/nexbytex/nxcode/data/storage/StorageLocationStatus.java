package com.nexbytex.nxcode.data.storage;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * Classifies the configured workspace storage root. A configured but inaccessible folder is
 * never treated as empty: it is either revoked, missing, or temporarily unreadable so the UI
 * can offer the matching recovery action.
 */
public final class StorageLocationStatus {

    public enum State {
        /** No storage tree has been chosen yet. */
        NOT_SET,
        /** The tree exists and read/write access is held. */
        OK,
        /** Access was revoked or never persisted. */
        NO_PERMISSION,
        /** The folder was deleted or moved outside the app. */
        MISSING,
        /** The provider could not answer; nothing can be assumed about the folder. */
        UNAVAILABLE
    }

    private StorageLocationStatus() {
    }

    @NonNull
    public static State resolve(@Nullable String treeUri, @Nullable TreeState treeState) {
        if (treeUri == null || treeUri.trim().isEmpty()) {
            return State.NOT_SET;
        }
        if (treeState == null) {
            return State.UNAVAILABLE;
        }
        switch (treeState) {
            case OK:
                return State.OK;
            case NO_PERMISSION:
                return State.NO_PERMISSION;
            case MISSING:
                return State.MISSING;
            case ERROR:
            default:
                return State.UNAVAILABLE;
        }
    }

    /** True when the folder cannot currently be used to create or read projects. */
    public static boolean requiresRecovery(@NonNull State state) {
        return state != State.OK;
    }
}

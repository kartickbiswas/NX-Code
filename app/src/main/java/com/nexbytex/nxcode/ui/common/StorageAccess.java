package com.nexbytex.nxcode.ui.common;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;

import androidx.annotation.NonNull;

/** Persistable SAF permission helpers shared by every folder-picker flow. */
public final class StorageAccess {

    private StorageAccess() {
    }

    /** Persists read/write permission for a picked tree. Returns false when refused. */
    public static boolean takePersistable(@NonNull Context context, @NonNull Uri treeUri) {
        try {
            context.getContentResolver().takePersistableUriPermission(treeUri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                            | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
            return true;
        } catch (SecurityException e) {
            return false;
        }
    }
}

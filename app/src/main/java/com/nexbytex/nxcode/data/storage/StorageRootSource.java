package com.nexbytex.nxcode.data.storage;

import androidx.annotation.Nullable;

/**
 * Provides the user-selected NX Code storage tree (parent of every created workspace).
 * Production backs this with {@link StoragePrefs}; tests supply fakes.
 */
public interface StorageRootSource {

    @Nullable
    String getStorageTree();
}

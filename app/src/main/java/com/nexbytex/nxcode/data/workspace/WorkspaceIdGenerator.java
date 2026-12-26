package com.nexbytex.nxcode.data.workspace;

import androidx.annotation.NonNull;

/** Generates stable, unique workspace ids. Generated once, persisted, never regenerated. */
public interface WorkspaceIdGenerator {

    @NonNull
    String nextId();
}

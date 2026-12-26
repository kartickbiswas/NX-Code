package com.nexbytex.nxcode.data.workspace;

import androidx.annotation.NonNull;

import java.util.UUID;

/** Default workspace id generator: {@code ws-} + a random UUID. */
public final class UuidWorkspaceIdGenerator implements WorkspaceIdGenerator {

    @NonNull
    @Override
    public String nextId() {
        return "ws-" + UUID.randomUUID();
    }
}

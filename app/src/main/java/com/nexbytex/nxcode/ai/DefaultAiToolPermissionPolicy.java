package com.nexbytex.nxcode.ai;

import androidx.annotation.NonNull;

import java.util.LinkedHashSet;
import java.util.Set;

/**
 * Deny-by-default policy: every permission is denied until explicitly granted,
 * so a freshly created agent session can never touch files, the terminal or the
 * network. Grants are held in memory; a future permission UI will drive
 * {@link #grant(AiToolPermission)} / {@link #revoke(AiToolPermission)}.
 *
 * <p>Threading: grant/revoke/isGranted are synchronized on this instance.</p>
 */
public final class DefaultAiToolPermissionPolicy implements AiToolPermissionPolicy {

    private final Set<AiToolPermission> granted = new LinkedHashSet<>();

    @Override
    public synchronized boolean isGranted(@NonNull AiToolPermission permission) {
        return permission != null && granted.contains(permission);
    }

    public synchronized void grant(@NonNull AiToolPermission permission) {
        if (permission != null) {
            granted.add(permission);
        }
    }

    public synchronized void revoke(@NonNull AiToolPermission permission) {
        if (permission != null) {
            granted.remove(permission);
        }
    }

    /** Drops every runtime grant (used when the AI master switch turns off). */
    public synchronized void clear() {
        granted.clear();
    }

    /** Snapshot of currently granted permissions, in grant order. */
    @NonNull
    public synchronized Set<AiToolPermission> getGranted() {
        return new LinkedHashSet<>(granted);
    }

    @NonNull
    @Override
    public String toString() {
        synchronized (this) {
            return "DefaultAiToolPermissionPolicy{granted=" + granted + "}";
        }
    }
}

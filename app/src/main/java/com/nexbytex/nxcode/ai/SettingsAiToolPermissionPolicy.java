package com.nexbytex.nxcode.ai;

import androidx.annotation.NonNull;

import com.nexbytex.nxcode.data.AppSettings;

import java.util.Objects;

/**
 * {@link AiToolPermissionPolicy} backed by the user's saved AI preferences.
 *
 * <p>Deny-by-default in three independent ways:</p>
 * <ol>
 *   <li>the AI master switch must be on;</li>
 *   <li>the permission must be backed by an implemented tool
 *       ({@link AiToolPermissionSupport}); write/create/delete/terminal/network
 *       preferences can never grant anything;</li>
 *   <li>a saved grant is honoured only when confirmations are off, otherwise the
 *       agent approval flow must obtain a runtime grant through {@link #grant}.</li>
 * </ol>
 *
 * <p>Runtime grants live in a {@link DefaultAiToolPermissionPolicy} so an approval
 * is session-scoped and is never written back to preferences. Revocation removes
 * only the runtime grant; persistent changes belong to the settings UI.</p>
 */
public final class SettingsAiToolPermissionPolicy implements AiToolPermissionPolicy {

    private final AppSettings settings;
    private final DefaultAiToolPermissionPolicy sessionGrants;

    public SettingsAiToolPermissionPolicy(@NonNull AppSettings settings) {
        this(settings, new DefaultAiToolPermissionPolicy());
    }

    /** Injectable session-grant store for deterministic tests. */
    public SettingsAiToolPermissionPolicy(
            @NonNull AppSettings settings,
            @NonNull DefaultAiToolPermissionPolicy sessionGrants) {
        this.settings = Objects.requireNonNull(settings, "settings");
        this.sessionGrants = Objects.requireNonNull(sessionGrants, "sessionGrants");
    }

    @Override
    public boolean isGranted(@NonNull AiToolPermission permission) {
        if (!settings.aiEnabled()) {
            // Re-enabling AI must not resurrect approvals from before it was switched off.
            sessionGrants.clear();
            return false;
        }
        if (!AiToolPermissionSupport.isSupported(permission)) {
            return false;
        }
        if (sessionGrants.isGranted(permission)) {
            return true;
        }
        if (settings.aiRequireConfirmation()) {
            return false;
        }
        return settings.aiPermissionGranted(permission.getId());
    }

    /** Records an explicit approval for this session only. */
    @Override
    public void grant(@NonNull AiToolPermission permission) {
        if (AiToolPermissionSupport.isSupported(permission)) {
            sessionGrants.grant(permission);
        }
    }

    /** Removes a runtime approval; saved preferences are unchanged. */
    @Override
    public void revoke(@NonNull AiToolPermission permission) {
        sessionGrants.revoke(permission);
    }

    /** True when an approval in this session is currently recorded. */
    public boolean isSessionGranted(@NonNull AiToolPermission permission) {
        return sessionGrants.isGranted(permission);
    }

    @NonNull
    @Override
    public String toString() {
        return "SettingsAiToolPermissionPolicy{sessionGrants=" + sessionGrants + "}";
    }
}

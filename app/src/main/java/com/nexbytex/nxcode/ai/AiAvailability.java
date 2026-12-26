package com.nexbytex.nxcode.ai;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.Objects;

/**
 * Pure resolution of the user's saved AI intent against the providers that are
 * actually registered. The important distinction is between a saved switch and
 * a runnable capability: {@link State#DISABLED} and the unavailable states all
 * mean no request may be attempted.
 */
public final class AiAvailability {

    /** Why AI can or cannot run right now. */
    public enum State {
        /** The master switch is off. */
        DISABLED,
        /** No provider is registered in this build. */
        NO_PROVIDERS,
        /** Providers exist but the user has not selected one. */
        PROVIDER_NOT_SELECTED,
        /** The saved provider id is not registered (stale or hand-edited value). */
        PROVIDER_NOT_FOUND,
        /** The selected provider exists but reports itself unavailable. */
        PROVIDER_UNAVAILABLE,
        /** A registered provider reports itself ready. */
        READY
    }

    private final State state;
    @Nullable
    private final AiProvider provider;
    @NonNull
    private final String selectedProviderId;

    private AiAvailability(State state, @Nullable AiProvider provider,
                           @NonNull String selectedProviderId) {
        this.state = state;
        this.provider = provider;
        this.selectedProviderId = selectedProviderId;
    }

    /**
     * Resolves the effective availability.
     *
     * @param enabled            the saved master switch
     * @param registry           providers registered in this build (never null)
     * @param selectedProviderId the saved provider id; blank when unset
     */
    @NonNull
    public static AiAvailability evaluate(boolean enabled,
                                          @NonNull AiProviderRegistry registry,
                                          @Nullable String selectedProviderId) {
        Objects.requireNonNull(registry, "registry");
        String selected = selectedProviderId == null ? "" : selectedProviderId.trim();
        if (!enabled) {
            return new AiAvailability(State.DISABLED, null, selected);
        }
        if (registry.size() == 0) {
            return new AiAvailability(State.NO_PROVIDERS, null, selected);
        }
        if (selected.isEmpty()) {
            return new AiAvailability(State.PROVIDER_NOT_SELECTED, null, selected);
        }
        AiProvider provider = registry.find(selected);
        if (provider == null) {
            return new AiAvailability(State.PROVIDER_NOT_FOUND, null, selected);
        }
        if (!provider.isAvailable()) {
            return new AiAvailability(State.PROVIDER_UNAVAILABLE, provider, selected);
        }
        return new AiAvailability(State.READY, provider, selected);
    }

    @NonNull
    public State getState() {
        return state;
    }

    /** True only when a registered provider reports itself available. */
    public boolean isReady() {
        return state == State.READY;
    }

    /** The selected provider when it is registered, even if currently unavailable. */
    @Nullable
    public AiProvider getProvider() {
        return provider;
    }

    @NonNull
    public String getSelectedProviderId() {
        return selectedProviderId;
    }

    @NonNull
    @Override
    public String toString() {
        return "AiAvailability{state=" + state
                + ", selectedProviderId=" + selectedProviderId + "}";
    }
}

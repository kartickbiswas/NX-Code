package com.nexbytex.nxcode.ai.remote;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.nexbytex.nxcode.ai.AiError;
import com.nexbytex.nxcode.ai.AiErrorCode;
import com.nexbytex.nxcode.ai.AiNetworkStatus;
import com.nexbytex.nxcode.ai.AiProvider;
import com.nexbytex.nxcode.ai.AiSecret;
import com.nexbytex.nxcode.ai.credentials.AiCredentialStore;
import com.nexbytex.nxcode.ai.http.HttpTransport;

import java.util.Objects;

/**
 * Common wiring for remote providers: availability means "online and a key is
 * stored". Stored credentials are read at execution time so a key added in
 * Settings becomes usable without recreating the provider.
 */
abstract class AbstractRemoteAiProvider implements AiProvider {

    private final AiCredentialStore credentialStore;
    private final AiNetworkStatus networkStatus;
    private final HttpTransport transport;

    AbstractRemoteAiProvider(@NonNull AiCredentialStore credentialStore,
                             @NonNull HttpTransport transport,
                             @NonNull AiNetworkStatus networkStatus) {
        this.credentialStore = Objects.requireNonNull(credentialStore, "credentialStore");
        this.transport = Objects.requireNonNull(transport, "transport");
        this.networkStatus = Objects.requireNonNull(networkStatus, "networkStatus");
    }

    @Override
    public final boolean isAvailable() {
        return networkStatus.isOnline() && credentialStore.has(getId());
    }

    @Override
    public final boolean requiresCredential() {
        return true;
    }

    @NonNull
    protected final HttpTransport transport() {
        return transport;
    }

    @Nullable
    protected final AiSecret credential() {
        return credentialStore.get(getId());
    }

    @NonNull
    protected final AiError missingCredentialError() {
        return AiError.of(AiErrorCode.CONFIG_INVALID,
                getDisplayName() + " API key is not configured."
                        + " Add it in Settings → AI Assistant.");
    }
}

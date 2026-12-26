package com.nexbytex.nxcode.ai.credentials;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.nexbytex.nxcode.ai.AiSecret;

/**
 * Per-provider secret storage. Production implementation encrypts values with
 * an Android Keystore key; tests use an in-memory implementation. A stored
 * secret is never written to ordinary preferences in plaintext.
 */
public interface AiCredentialStore {

    @Nullable
    AiSecret get(@NonNull String providerId);

    boolean has(@NonNull String providerId);

    /**
     * Stores or replaces a provider secret.
     *
     * @throws AiCredentialException when the value cannot be persisted securely
     */
    void save(@NonNull String providerId, @NonNull String secret)
            throws AiCredentialException;

    /** Removes a stored secret; no-op when absent. */
    void clear(@NonNull String providerId);
}

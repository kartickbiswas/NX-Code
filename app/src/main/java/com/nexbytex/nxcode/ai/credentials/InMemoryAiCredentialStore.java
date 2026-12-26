package com.nexbytex.nxcode.ai.credentials;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.nexbytex.nxcode.ai.AiSecret;

import java.util.LinkedHashMap;
import java.util.Map;

/** Test/diagnostic implementation; nothing is encrypted or persisted. */
public final class InMemoryAiCredentialStore implements AiCredentialStore {

    private final Map<String, String> values = new LinkedHashMap<>();

    @Nullable
    @Override
    public synchronized AiSecret get(@NonNull String providerId) {
        String value = values.get(providerId);
        return value == null ? null : new AiSecret(value);
    }

    @Override
    public synchronized boolean has(@NonNull String providerId) {
        return values.containsKey(providerId);
    }

    @Override
    public synchronized void save(@NonNull String providerId, @NonNull String secret) {
        values.put(providerId, secret);
    }

    @Override
    public synchronized void clear(@NonNull String providerId) {
        values.remove(providerId);
    }
}

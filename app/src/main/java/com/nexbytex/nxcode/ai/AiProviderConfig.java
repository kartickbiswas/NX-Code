package com.nexbytex.nxcode.ai;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Immutable, provider-neutral configuration: plain settings (base URL, model
 * name, …) plus secrets kept as {@link AiSecret}. Providers are constructed
 * with their config; persistence (Android Keystore-backed) is a future
 * milestone — this type deliberately never serializes itself.
 */
public final class AiProviderConfig {

    private final Map<String, String> settings;
    private final Map<String, AiSecret> secrets;

    private AiProviderConfig(Map<String, String> settings, Map<String, AiSecret> secrets) {
        this.settings = Collections.unmodifiableMap(new LinkedHashMap<>(settings));
        this.secrets = Collections.unmodifiableMap(new LinkedHashMap<>(secrets));
    }

    @NonNull
    public static Builder builder() {
        return new Builder();
    }

    /** Plain setting value; {@code null} when absent. Safe to log. */
    @Nullable
    public String getString(@NonNull String key) {
        return settings.get(key);
    }

    /** Secret value; {@code null} when absent. Never log the value itself. */
    @Nullable
    public AiSecret getSecret(@NonNull String key) {
        return secrets.get(key);
    }

    @NonNull
    public Set<String> getSettingKeys() {
        return settings.keySet();
    }

    @NonNull
    public Set<String> getSecretKeys() {
        return secrets.keySet();
    }

    /** Redacted view; secrets appear as {@code [redacted]}. */
    @NonNull
    @Override
    public String toString() {
        return "AiProviderConfig{settings=" + settings + ", secrets=" + secrets + "}";
    }

    /** Fluent builder; blank keys are rejected. */
    public static final class Builder {

        private final Map<String, String> settings = new LinkedHashMap<>();
        private final Map<String, AiSecret> secrets = new LinkedHashMap<>();

        private Builder() {
        }

        @NonNull
        public Builder setting(@NonNull String key, @Nullable String value) {
            settings.put(requireKey(key), value == null ? "" : value);
            return this;
        }

        @NonNull
        public Builder secret(@NonNull String key, @NonNull String value) {
            secrets.put(requireKey(key), new AiSecret(value));
            return this;
        }

        @NonNull
        public AiProviderConfig build() {
            return new AiProviderConfig(settings, secrets);
        }

        private static String requireKey(@NonNull String key) {
            Objects.requireNonNull(key, "key");
            if (key.trim().isEmpty()) {
                throw new IllegalArgumentException("config key must not be blank");
            }
            return key;
        }
    }
}

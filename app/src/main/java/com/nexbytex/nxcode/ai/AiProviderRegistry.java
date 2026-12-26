package com.nexbytex.nxcode.ai;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Thread-safe in-memory index of AI providers. Registration is explicit and
 * duplicate ids are rejected, so two providers can never silently shadow each
 * other; unavailability is reported per provider through
 * {@link AiProvider#isAvailable()} rather than by hiding it from the list.
 *
 * <p>Threading: all methods are synchronized; insertion order is preserved so
 * settings UI renders a stable list.</p>
 */
public final class AiProviderRegistry {

    private final Map<String, AiProvider> providers = new LinkedHashMap<>();

    /**
     * Registers a provider. Returns {@code false} when the id is blank or a
     * provider with the same id is already registered (the first one wins).
     */
    public synchronized boolean register(@NonNull AiProvider provider) {
        if (provider == null) {
            return false;
        }
        String id = provider.getId();
        if (id == null || id.trim().isEmpty() || providers.containsKey(id)) {
            return false;
        }
        providers.put(id, provider);
        return true;
    }

    /** Removes a provider; returns {@code false} when the id was unknown. */
    public synchronized boolean unregister(@Nullable String providerId) {
        return providerId != null && providers.remove(providerId) != null;
    }

    /** The provider with this id, or {@code null} when unknown. */
    @Nullable
    public synchronized AiProvider find(@Nullable String providerId) {
        return providerId == null ? null : providers.get(providerId);
    }

    /** Unmodifiable snapshot in registration order. */
    @NonNull
    public synchronized List<AiProvider> getProviders() {
        return Collections.unmodifiableList(new ArrayList<>(providers.values()));
    }

    public synchronized int size() {
        return providers.size();
    }
}

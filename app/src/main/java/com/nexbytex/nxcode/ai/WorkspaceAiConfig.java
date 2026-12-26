package com.nexbytex.nxcode.ai;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Provider/model/performance choices stored in a workspace's settings map, so
 * they survive restarts and follow the workspace. Values are identifiers only —
 * credentials stay in the encrypted credential store and are never copied here.
 *
 * <p>Absent keys mean "inherit the app default". A present but malformed value
 * is normalized away; a present id that no longer resolves is surfaced by
 * {@link AiSelectionResolver} instead of being silently replaced.</p>
 */
public final class WorkspaceAiConfig {

    public static final String KEY_PROVIDER = "ai.provider";
    public static final String KEY_MODEL = "ai.model";
    public static final String KEY_PERFORMANCE = "ai.performance";

    @Nullable
    private final String providerId;
    @Nullable
    private final String modelId;
    @Nullable
    private final String performanceId;

    private WorkspaceAiConfig(@Nullable String providerId,
                              @Nullable String modelId,
                              @Nullable String performanceId) {
        this.providerId = providerId;
        this.modelId = modelId;
        this.performanceId = performanceId;
    }

    @NonNull
    public static WorkspaceAiConfig empty() {
        return new WorkspaceAiConfig(null, null, null);
    }

    /** Reads the three keys from a workspace settings map; never throws. */
    @NonNull
    public static WorkspaceAiConfig fromSettings(@Nullable Map<String, String> settings) {
        if (settings == null || settings.isEmpty()) {
            return empty();
        }
        return new WorkspaceAiConfig(
                sanitize(settings.get(KEY_PROVIDER)),
                sanitize(settings.get(KEY_MODEL)),
                parsePerformanceId(settings.get(KEY_PERFORMANCE)));
    }

    public boolean hasProvider() {
        return providerId != null;
    }

    public boolean hasModel() {
        return modelId != null;
    }

    public boolean hasPerformance() {
        return performanceId != null;
    }

    @Nullable
    public String getProviderId() {
        return providerId;
    }

    @Nullable
    public String getModelId() {
        return modelId;
    }

    /** Parsed level; {@link AiPerformanceLevel#BALANCED} when unset or malformed. */
    @NonNull
    public AiPerformanceLevel getPerformanceLevel() {
        return AiPerformanceLevel.parse(performanceId);
    }

    /** {@code null} clears the workspace override and inherits the app default. */
    @NonNull
    public WorkspaceAiConfig withProvider(@Nullable String value) {
        return new WorkspaceAiConfig(sanitize(value), modelId, performanceId);
    }

    /** {@code null} clears the model, so the provider's default is used. */
    @NonNull
    public WorkspaceAiConfig withModel(@Nullable String value) {
        return new WorkspaceAiConfig(providerId, sanitize(value), performanceId);
    }

    /** {@code null} clears the level, so the app default applies. */
    @NonNull
    public WorkspaceAiConfig withPerformance(@Nullable AiPerformanceLevel value) {
        return new WorkspaceAiConfig(providerId, modelId,
                value == null ? null : value.getId());
    }

    /**
     * Returns a copy of {@code base} with the three AI keys set or removed. The
     * input map is not modified.
     */
    @NonNull
    public Map<String, String> applyTo(@NonNull Map<String, String> base) {
        Map<String, String> out = new LinkedHashMap<>(base);
        putOrRemove(out, KEY_PROVIDER, providerId);
        putOrRemove(out, KEY_MODEL, modelId);
        putOrRemove(out, KEY_PERFORMANCE, performanceId);
        return out;
    }

    @NonNull
    @Override
    public String toString() {
        return "WorkspaceAiConfig{provider=" + providerId
                + ", model=" + modelId + ", performance=" + performanceId + "}";
    }

    private static void putOrRemove(@NonNull Map<String, String> map,
                                    @NonNull String key,
                                    @Nullable String value) {
        if (value == null) {
            map.remove(key);
        } else {
            map.put(key, value);
        }
    }

    @Nullable
    private static String parsePerformanceId(@Nullable String raw) {
        if (raw == null) {
            return null;
        }
        String value = raw.trim().toLowerCase(Locale.US);
        for (AiPerformanceLevel level : AiPerformanceLevel.values()) {
            if (level.getId().equals(value)) {
                return level.getId();
            }
        }
        return null;
    }

    @Nullable
    private static String sanitize(@Nullable String raw) {
        if (raw == null) {
            return null;
        }
        String value = raw.trim();
        if (value.isEmpty() || value.length() > 128) {
            return null;
        }
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            boolean allowed = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z')
                    || (c >= '0' && c <= '9') || c == '.' || c == '_' || c == '-'
                    || c == ':' || c == '/';
            if (!allowed) {
                return null;
            }
        }
        return value;
    }
}

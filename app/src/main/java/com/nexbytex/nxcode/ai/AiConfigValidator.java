package com.nexbytex.nxcode.ai;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/**
 * Validates that a provider config holds every required setting and secret
 * before a provider is allowed to run. The produced error names the missing
 * keys only — never values — so validation results are safe to show and log.
 */
public final class AiConfigValidator {

    private AiConfigValidator() {
    }

    /**
     * @return {@code null} when the config is complete, otherwise a
     *         {@link AiErrorCode#CONFIG_INVALID} error listing missing keys
     */
    @Nullable
    public static AiError validate(@NonNull AiProviderConfig config,
                                   @NonNull Collection<String> requiredSettings,
                                   @NonNull Collection<String> requiredSecrets) {
        List<String> missingSettings = new ArrayList<>();
        for (String key : requiredSettings) {
            if (config.getString(key) == null) {
                missingSettings.add(key);
            }
        }
        List<String> missingSecrets = new ArrayList<>();
        for (String key : requiredSecrets) {
            AiSecret secret = config.getSecret(key);
            if (secret == null || secret.length() == 0) {
                missingSecrets.add(key);
            }
        }
        if (missingSettings.isEmpty() && missingSecrets.isEmpty()) {
            return null;
        }
        StringBuilder message = new StringBuilder("Incomplete provider configuration");
        if (!missingSettings.isEmpty()) {
            message.append("; missing settings: ").append(missingSettings);
        }
        if (!missingSecrets.isEmpty()) {
            message.append("; missing secrets: ").append(missingSecrets);
        }
        return AiError.of(AiErrorCode.CONFIG_INVALID, message.toString());
    }
}

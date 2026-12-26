package com.nexbytex.nxcode.ai;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;

/** Provider-neutral config validation and secret-safe rendering. */
public class AiProviderConfigTest {

    @Test
    public void settingsAndSecretsAreAccessible() {
        AiProviderConfig config = AiProviderConfig.builder()
                .setting("baseUrl", "https://example.invalid/v1")
                .setting("model", "local-7b")
                .secret("apiKey", "sk-topsecretvalue")
                .build();

        assertEquals("https://example.invalid/v1", config.getString("baseUrl"));
        assertEquals("local-7b", config.getString("model"));
        assertNotNull(config.getSecret("apiKey"));
        assertEquals("sk-topsecretvalue", config.getSecret("apiKey").expose());
        assertNull(config.getString("unknown"));
        assertNull(config.getSecret("unknown"));
        assertTrue(config.getSettingKeys().contains("model"));
        assertTrue(config.getSecretKeys().contains("apiKey"));
    }

    @Test
    public void secretAndConfigToStringNeverExposeValues() {
        AiSecret secret = new AiSecret("sk-live-1234567890");
        assertEquals("[redacted]", secret.toString());
        assertEquals(18, secret.length());
        assertEquals("sk-live-1234567890", secret.expose());

        AiProviderConfig config = AiProviderConfig.builder()
                .setting("model", "local-7b")
                .secret("apiKey", "sk-live-1234567890")
                .build();

        String rendered = config.toString();
        assertFalse(rendered.contains("sk-live-1234567890"));
        assertTrue(rendered.contains("apiKey=[redacted]"));
        assertTrue(rendered.contains("local-7b"));
    }

    @Test
    public void missingKeysAreReportedByNameNeverByValue() {
        AiProviderConfig config = AiProviderConfig.builder()
                .setting("baseUrl", "https://private-host.internal/api")
                .build();

        AiError error = AiConfigValidator.validate(config,
                Arrays.asList("baseUrl", "model"),
                Collections.singletonList("apiKey"));

        assertNotNull(error);
        assertEquals(AiErrorCode.CONFIG_INVALID, error.getCode());
        assertTrue(error.getMessage().contains("model"));
        assertTrue(error.getMessage().contains("apiKey"));
        assertFalse("present values must not leak",
                error.getMessage().contains("https://private-host.internal/api"));
        assertFalse(error.getMessage().contains("baseUrl,"));
    }

    @Test
    public void emptySecretCountsAsMissing() {
        AiProviderConfig config = AiProviderConfig.builder()
                .setting("model", "x")
                .secret("apiKey", "")
                .build();
        AiError error = AiConfigValidator.validate(config,
                Collections.singletonList("model"),
                Collections.singletonList("apiKey"));
        assertNotNull(error);
        assertTrue(error.getMessage().contains("apiKey"));
    }

    @Test
    public void completeConfigValidatesCleanly() {
        AiProviderConfig config = AiProviderConfig.builder()
                .setting("model", "x")
                .secret("apiKey", "value")
                .build();
        assertNull(AiConfigValidator.validate(config,
                Collections.singletonList("model"),
                Collections.singletonList("apiKey")));
    }

    @Test
    public void blankKeysAreRejectedAtBuildTime() {
        try {
            AiProviderConfig.builder().setting("  ", "v");
            fail("expected IllegalArgumentException");
        } catch (IllegalArgumentException expected) {
            // expected
        }
        try {
            AiProviderConfig.builder().secret("ok", "v").setting(null, "v");
            fail("expected NullPointerException");
        } catch (NullPointerException expected) {
            // expected
        }
    }

    @Test
    public void keyViewsAreImmutable() {
        AiProviderConfig config = AiProviderConfig.builder()
                .setting("model", "x")
                .secret("apiKey", "value")
                .build();
        try {
            config.getSettingKeys().add("injected");
            fail("expected UnsupportedOperationException");
        } catch (UnsupportedOperationException expected) {
            // expected
        }
        try {
            config.getSecretKeys().remove("apiKey");
            fail("expected UnsupportedOperationException");
        } catch (UnsupportedOperationException expected) {
            // expected
        }
    }

    @Test
    public void secretEqualityUsesValue() {
        assertEquals(new AiSecret("abc"), new AiSecret("abc"));
        assertEquals(new AiSecret("abc").hashCode(), new AiSecret("abc").hashCode());
        assertFalse(new AiSecret("abc").equals(new AiSecret("xyz")));
    }
}

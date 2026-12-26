package com.nexbytex.nxcode.ai;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** Secret redaction and length capping for the structured error layer. */
public class AiErrorsTest {

    @Test
    public void nullAndEmptyBecomeEmptyString() {
        assertEquals("", AiErrors.sanitize(null));
        assertEquals("", AiErrors.sanitize(""));
    }

    @Test
    public void bearerTokensAreRedacted() {
        String result = AiErrors.sanitize("request failed for Bearer eyJhbGciOiABC123.def456");
        assertFalse(result.contains("eyJhbGciOiABC123"));
        assertTrue(result.contains("Bearer [redacted]"));
        assertTrue(result.contains("request failed for"));
    }

    @Test
    public void apiKeyStyleTokensAreRedacted() {
        String result = AiErrors.sanitize("server rejected sk-abcdef123456 as invalid");
        assertFalse(result.contains("sk-abcdef123456"));
        assertTrue(result.contains("sk-[redacted]"));
    }

    @Test
    public void secretKeyPairsAreRedacted() {
        String result = AiErrors.sanitize("failed with api_key=SECRETVALUE123 on retry");
        assertFalse(result.contains("SECRETVALUE123"));
        assertTrue(result.contains("api_key=[redacted]"));

        String colon = AiErrors.sanitize("token: hushhush42");
        assertFalse(colon.contains("hushhush42"));
        assertTrue(colon.contains("token=[redacted]"));

        String password = AiErrors.sanitize("password=hunter2 refused");
        assertFalse(password.contains("hunter2"));
    }

    @Test
    public void normalTextIsUntouched() {
        assertEquals("provider timed out after 30s", AiErrors.sanitize("provider timed out after 30s"));
    }

    @Test
    public void longTextIsCappedWithMarker() {
        StringBuilder flood = new StringBuilder();
        for (int i = 0; i < 600; i++) {
            flood.append('x');
        }
        String result = AiErrors.sanitize(flood.toString());
        assertTrue("length " + result.length(), result.length() <= 513);
        assertTrue(result.endsWith("… (truncated)"));
    }

    @Test
    public void errorFactorySanitizesMessage() {
        AiError error = AiError.of(AiErrorCode.EXECUTION_FAILED,
                "upstream refused Bearer topsecrettoken123");
        assertFalse(error.getMessage().contains("topsecrettoken123"));
        assertTrue(error.getMessage().contains("[redacted]"));
        assertFalse(error.toString().contains("topsecrettoken123"));
        assertNull(error.getDetail());
        assertEquals(AiErrorCode.EXECUTION_FAILED, error.getCode());
    }

    @Test
    public void wrapSanitizesThrowableDetail() {
        AiError error = AiError.wrap(AiErrorCode.EXECUTION_FAILED, "provider failed",
                new IllegalStateException("api_key=SUPERSECRET999 rejected"));
        assertEquals("provider failed", error.getMessage());
        String detail = error.getDetail();
        assertNotNull(detail);
        assertTrue(detail.contains("IllegalStateException"));
        assertFalse(detail.contains("SUPERSECRET999"));
        assertTrue(detail.contains("api_key=[redacted]"));
        assertFalse(error.toString().contains("SUPERSECRET999"));
    }

    @Test
    public void wrapHandlesNullThrowableAndNullMessage() {
        AiError withNulls = AiError.wrap(AiErrorCode.EXECUTION_FAILED, null, null);
        assertEquals("", withNulls.getMessage());
        assertNull(withNulls.getDetail());

        AiError withNoMessage = AiError.wrap(AiErrorCode.EXECUTION_FAILED, "ctx",
                new RuntimeException());
        assertEquals("java.lang.RuntimeException", withNoMessage.getDetail());
    }
}

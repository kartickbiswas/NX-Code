package com.nexbytex.nxcode.ui.ai;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import com.nexbytex.nxcode.ai.AiError;
import com.nexbytex.nxcode.ai.AiErrorCode;

import org.junit.Test;

/** The visible failure text must never hide a provider's sanitized reason. */
public class AiFailurePresentationTest {

    @Test
    public void invalidRequestWithAReasonShowsThatReason() {
        AiFailurePresentation presentation = AiFailurePresentation.of(
                AiError.of(AiErrorCode.INVALID_REQUEST,
                        "Google Gemini rejected the request (HTTP 400): bad parameter"));

        assertEquals(AiFailurePresentation.Kind.DETAIL, presentation.getKind());
        assertEquals("Google Gemini rejected the request (HTTP 400): bad parameter",
                presentation.getDetail());
    }

    @Test
    public void invalidRequestWithoutAReasonUsesTheGenericSentence() {
        AiFailurePresentation presentation = AiFailurePresentation.of(
                AiError.of(AiErrorCode.INVALID_REQUEST, "  "));

        assertEquals(AiFailurePresentation.Kind.REQUEST_REJECTED, presentation.getKind());
        assertNull(presentation.getDetail());
    }

    @Test
    public void missingProviderKeepsItsDedicatedSentence() {
        AiFailurePresentation presentation = AiFailurePresentation.of(
                AiError.of(AiErrorCode.PROVIDER_NOT_FOUND, "no such provider"));

        assertEquals(AiFailurePresentation.Kind.PROVIDER_MISSING, presentation.getKind());
        assertNull(presentation.getDetail());
    }

    @Test
    public void executionFailureWithAReasonShowsTheReason() {
        AiFailurePresentation presentation = AiFailurePresentation.of(
                AiError.of(AiErrorCode.EXECUTION_FAILED,
                        "Google Gemini is unavailable right now (HTTP 503)"));

        assertEquals(AiFailurePresentation.Kind.DETAIL, presentation.getKind());
    }

    @Test
    public void executionFailureWithoutAReasonUsesTheGenerationFallback() {
        AiFailurePresentation presentation = AiFailurePresentation.of(
                AiError.of(AiErrorCode.EXECUTION_FAILED, ""));

        assertEquals(AiFailurePresentation.Kind.GENERATION_FAILED, presentation.getKind());
        assertNull(presentation.getDetail());
    }
}

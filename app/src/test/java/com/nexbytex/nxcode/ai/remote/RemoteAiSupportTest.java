package com.nexbytex.nxcode.ai.remote;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.nexbytex.nxcode.ai.AiDiagnostics;
import com.nexbytex.nxcode.ai.AiError;
import com.nexbytex.nxcode.ai.AiErrorCode;
import com.nexbytex.nxcode.ai.http.HttpTransportException;

import org.junit.Test;

import java.io.IOException;
import java.net.SocketTimeoutException;
import java.util.ArrayList;
import java.util.List;

/** Shared HTTP failure mapping, server-message extraction and content-type checks. */
public class RemoteAiSupportTest {

    /** Captured from the live Generative Language API with a deliberately fake key. */
    private static final String GEMINI_INVALID_KEY_BODY = "{"
            + "\"error\":{"
            + "\"code\":400,"
            + "\"message\":\"API key not valid. Please pass a valid API key.\","
            + "\"status\":\"INVALID_ARGUMENT\","
            + "\"details\":[{"
            + "\"@type\":\"type.googleapis.com/google.rpc.ErrorInfo\","
            + "\"reason\":\"API_KEY_INVALID\","
            + "\"domain\":\"googleapis.com\","
            + "\"metadata\":{\"service\":\"generativelanguage.googleapis.com\"}"
            + "}]}}";

    @Test
    public void mapsStatusesToActionableCodes() {
        assertMapped(400, AiErrorCode.INVALID_REQUEST);
        assertMapped(422, AiErrorCode.INVALID_REQUEST);
        assertMapped(401, AiErrorCode.CONFIG_INVALID);
        assertMapped(403, AiErrorCode.CONFIG_INVALID);
        assertMapped(404, AiErrorCode.CONFIG_INVALID);
        assertMapped(429, AiErrorCode.EXECUTION_FAILED);
        assertMapped(500, AiErrorCode.EXECUTION_FAILED);
        assertMapped(503, AiErrorCode.EXECUTION_FAILED);
        assertMapped(418, AiErrorCode.EXECUTION_FAILED);
    }

    @Test
    public void serverMessageIsSanitizedAndCapped() {
        AiError error = RemoteAiSupport.httpFailure("Test", 400,
                "bad api_key=abcdef and Bearer abcDEF12345");

        assertTrue(error.getMessage().contains("api_key=[redacted]"));
        assertTrue(error.getMessage().contains("Bearer [redacted]"));
        assertFalse(error.getMessage().contains("abcdef"));
    }

    @Test
    public void overlongServerMessagesAreTruncated() {
        StringBuilder longMessage = new StringBuilder();
        for (int i = 0; i < 300; i++) {
            longMessage.append('x');
        }

        AiError error = RemoteAiSupport.httpFailure("Test", 400, longMessage.toString());

        assertTrue("truncation is visible", error.getMessage().contains("…"));
        assertTrue("errors stay short", error.getMessage().length() <= 500);
    }

    @Test
    public void extractsServerMessagesFromCommonShapes() {
        assertEquals("boom",
                RemoteAiSupport.serverErrorMessage("{\"error\":{\"message\":\"boom\"}}"));
        assertEquals("top level",
                RemoteAiSupport.serverErrorMessage("{\"message\":\"top level\"}"));
        assertNull(RemoteAiSupport.serverErrorMessage(null));
        assertNull(RemoteAiSupport.serverErrorMessage(""));
        assertNull(RemoteAiSupport.serverErrorMessage("plain text"));
        assertNull(RemoteAiSupport.serverErrorMessage("{\"error\":{}}"));
        assertNull(RemoteAiSupport.serverErrorMessage("{\"error\":{\"message\":\"  \"}}"));
    }

    @Test
    public void invalidGeminiKeyOnHttp400IsAConfigurationProblem() {
        AiError error = RemoteAiSupport.httpFailure("gemini", "Google Gemini", 400,
                RemoteAiSupport.serverErrorMessage(GEMINI_INVALID_KEY_BODY),
                RemoteAiSupport.indicatesCredentialRejection(GEMINI_INVALID_KEY_BODY));

        assertEquals(AiErrorCode.CONFIG_INVALID, error.getCode());
        assertTrue(error.getMessage(), error.getMessage().contains("rejected the API key"));
        assertTrue(error.getMessage().contains("Settings"));
    }

    @Test
    public void genericHttp400StaysAnInvalidRequestWithTheServerDetail() {
        AiError error = RemoteAiSupport.httpFailure("gemini", "Google Gemini", 400,
                RemoteAiSupport.serverErrorMessage(
                        "{\"error\":{\"message\":\"bad thinking budget\"}}"),
                RemoteAiSupport.indicatesCredentialRejection(
                        "{\"error\":{\"message\":\"bad thinking budget\"}}"));

        assertEquals(AiErrorCode.INVALID_REQUEST, error.getCode());
        assertTrue(error.getMessage().contains("bad thinking budget"));
    }

    @Test
    public void modelSpecific404IdentifiesTheSelectedModel() {
        String body = "{\"error\":{\"code\":404,\"message\":\"models/gemini-2.0-flash is not"
                + " found for API version v1beta, or is not supported for"
                + " generateContent. Call ListModels to see the list.\"}}";

        AiError error = RemoteAiSupport.httpFailure("gemini", "Google Gemini", 404,
                RemoteAiSupport.serverErrorMessage(body),
                RemoteAiSupport.indicatesCredentialRejection(body), "gemini-2.0-flash");

        assertEquals(AiErrorCode.CONFIG_INVALID, error.getCode());
        assertTrue(error.getMessage(), error.getMessage()
                .contains("could not find the selected model \"gemini-2.0-flash\""));
        assertTrue(error.getMessage().contains("Refresh models"));
    }

    @Test
    public void bare404OffersNoVerdictWithoutEvidence() {
        AiError error = RemoteAiSupport.httpFailure("gemini", "Google Gemini", 404,
                null, false, "gemini-2.5-flash");

        assertEquals(AiErrorCode.CONFIG_INVALID, error.getCode());
        assertTrue(error.getMessage(), error.getMessage()
                .contains("did not identify a missing model"));
        assertFalse("the endpoint is not blamed without proof",
                error.getMessage().contains("could not find the API endpoint"));
        assertFalse(error.getMessage().contains("gemini-2.5-flash"));
        assertFalse(error.getMessage().contains("selected model"));
    }

    @Test
    public void structured404sAreClassifiedFromTheBody() {
        assertEquals(RemoteAiSupport.HttpErrorKind.MODEL_NOT_FOUND,
                RemoteAiSupport.classifyHttpError(
                        "{\"error\":{\"message\":\"models/gemini-2.0-flash is not found for"
                                + " API version v1beta, or is not supported for"
                                + " streamGenerateContent.\"}}"));
        assertEquals(RemoteAiSupport.HttpErrorKind.METHOD_UNSUPPORTED,
                RemoteAiSupport.classifyHttpError(
                        "{\"error\":{\"message\":\"The model does not support"
                                + " streamGenerateContent.\"}}"));
        assertEquals(RemoteAiSupport.HttpErrorKind.ENDPOINT_NOT_FOUND,
                RemoteAiSupport.classifyHttpError(
                        "{\"error\":{\"message\":\"The requested URL"
                                + " /v1beta/models/x was not found on this server.\"}}"));
        assertEquals("a plain-text or unknown body proves nothing",
                RemoteAiSupport.HttpErrorKind.UNKNOWN,
                RemoteAiSupport.classifyHttpError("internal proxy page"));
        assertEquals(RemoteAiSupport.HttpErrorKind.UNKNOWN,
                RemoteAiSupport.classifyHttpError(null));
    }

    @Test
    public void retiredModel404IsClassifiedAsUnavailable() {
        assertEquals(RemoteAiSupport.HttpErrorKind.MODEL_UNAVAILABLE,
                RemoteAiSupport.classifyHttpError(
                        "{\"error\":{\"code\":404,\"status\":\"NOT_FOUND\",\"message\":"
                                + "\"This model models/gemini-2.5-flash is no longer available"
                                + " to new users. Please update your code to use"
                                + " models/gemini-3.8-flash.\"}}"));
    }

    @Test
    public void retiredModelMessageNamesTheModelAndAsksForANewerOne() {
        String body = "{\"error\":{\"message\":\"This model models/gemini-2.5-flash is no"
                + " longer available to new users. Please update your code to use"
                + " models/gemini-3.8-flash.\"}}";
        AiError error = RemoteAiSupport.streamHttpFailure(
                "gemini", "Google Gemini", 404, body, false, "gemini-2.5-flash");

        assertEquals(AiErrorCode.CONFIG_INVALID, error.getCode());
        assertTrue(error.getMessage(), error.getMessage()
                .contains("can no longer use the selected model \"gemini-2.5-flash\""));
        assertTrue(error.getMessage().contains("no longer available"));
        assertTrue(error.getMessage().contains("choose a newer model"));
        assertFalse("the endpoint is not blamed",
                error.getMessage().contains("could not find the API endpoint"));
    }

    @Test
    public void unsupportedStreamingMethodSuggestsAnotherModel() {
        String body = "{\"error\":{\"message\":\"The model does not support"
                + " streamGenerateContent.\"}}";
        AiError error = RemoteAiSupport.streamHttpFailure(
                "gemini", "Google Gemini", 404, body, false, "gemini-2.5-flash");

        assertEquals(AiErrorCode.CONFIG_INVALID, error.getCode());
        assertTrue(error.getMessage(), error.getMessage()
                .contains("does not support streaming generation"));
        assertTrue(error.getMessage().contains("gemini-2.5-flash"));
        assertTrue(error.getMessage().contains("Refresh models"));
    }

    @Test
    public void unknown404KeepsOnlySanitizedServerDetail() {
        String body = "{\"error\":{\"message\":\"region blocked; token=abcdef123\"}}";
        AiError error = RemoteAiSupport.streamHttpFailure(
                "gemini", "Google Gemini", 404, body, false, "gemini-2.5-flash");

        assertTrue(error.getMessage(), error.getMessage().contains("The server said:"));
        assertTrue(error.getMessage().contains("token=[redacted]"));
        assertFalse(error.getMessage().contains("abcdef123"));
        assertFalse(error.getMessage().contains("could not find the API endpoint"));
    }

    @Test
    public void apiEnumsAreExtractedButNeverFreeText() {
        assertEquals("NOT_FOUND", RemoteAiSupport.apiErrorStatus(
                "{\"error\":{\"status\":\"NOT_FOUND\"}}"));
        assertNull(RemoteAiSupport.apiErrorStatus(
                "{\"error\":{\"status\":\"not found in the region\"}}"));
        assertNull(RemoteAiSupport.apiErrorStatus("{}"));
        assertEquals("MODEL_NOT_FOUND", RemoteAiSupport.apiErrorReason(
                "{\"error\":{\"details\":[{\"reason\":\"MODEL_NOT_FOUND\"}]}}"));
        assertNull(RemoteAiSupport.apiErrorReason(
                "{\"error\":{\"details\":[{\"reason\":\"bad reason text\"}]}}"));
        assertNull(RemoteAiSupport.apiErrorReason("plain text"));
    }

    @Test
    public void safeEndpointFieldsOmitQueryAndFragment() {
        assertEquals("generativelanguage.googleapis.com", RemoteAiSupport.safeHost(
                "https://generativelanguage.googleapis.com/v1beta/models/x:streamGenerateContent"
                        + "?alt=sse"));
        assertEquals("/v1beta/models/x:streamGenerateContent", RemoteAiSupport.safePath(
                "https://generativelanguage.googleapis.com/v1beta/models/x:streamGenerateContent"
                        + "?alt=sse#frag"));
        assertNull(RemoteAiSupport.safeHost("not a url"));
        assertNull(RemoteAiSupport.safePath("not a url"));
    }

    @Test
    public void modelNotFoundEvidenceComesOnlyFromTheBody() {
        assertTrue(RemoteAiSupport.indicatesModelNotFound(
                "{\"error\":{\"message\":\"models/gemini-2.0-flash is not found for API version"
                        + " v1beta, or is not supported for generateContent.\"}}"));
        assertTrue(RemoteAiSupport.indicatesModelNotFound(
                "{\"error\":{\"message\":\"Model not found\"}}"));
        assertFalse(RemoteAiSupport.indicatesModelNotFound(
                "{\"error\":{\"message\":\"bad field\"}}"));
        assertFalse(RemoteAiSupport.indicatesModelNotFound("{}"));
        assertFalse(RemoteAiSupport.indicatesModelNotFound("plain text"));
        assertFalse(RemoteAiSupport.indicatesModelNotFound(null));
    }

    @Test
    public void modelListFailuresNeverBlameTheUsersModel() {
        AiError notFound = RemoteAiSupport.modelsFailure(
                "gemini", "Google Gemini", 404, "{}", false);
        assertEquals(AiErrorCode.CONFIG_INVALID, notFound.getCode());
        assertTrue(notFound.getMessage().contains("models endpoint"));
        assertFalse(notFound.getMessage().contains("selected model"));

        assertTrue(RemoteAiSupport.modelsFailure(
                "gemini", "Google Gemini", 403, null, false)
                .getMessage().contains("rejected the API key"));
        assertTrue(RemoteAiSupport.modelsFailure("gemini", "Google Gemini", 400,
                RemoteAiSupport.serverErrorMessage(GEMINI_INVALID_KEY_BODY),
                RemoteAiSupport.indicatesCredentialRejection(GEMINI_INVALID_KEY_BODY))
                .getMessage().contains("rejected the API key"));

        assertEquals(AiErrorCode.EXECUTION_FAILED, RemoteAiSupport.modelsFailure(
                "gemini", "Google Gemini", 429, null, false).getCode());
        assertEquals(AiErrorCode.EXECUTION_FAILED, RemoteAiSupport.modelsFailure(
                "gemini", "Google Gemini", 503, null, false).getCode());
    }

    @Test
    public void credentialRejectionNeedsCredentialEvidence() {
        assertTrue(RemoteAiSupport.indicatesCredentialRejection(GEMINI_INVALID_KEY_BODY));
        assertTrue(RemoteAiSupport.indicatesCredentialRejection(
                "{\"error\":{\"status\":\"UNAUTHENTICATED\"}}"));
        assertTrue(RemoteAiSupport.indicatesCredentialRejection(
                "{\"error\":{\"code\":\"invalid_api_key\",\"message\":\"no\"}}"));
        assertTrue(RemoteAiSupport.indicatesCredentialRejection(
                "{\"error\":{\"message\":\"Incorrect API key provided\"}}"));

        assertFalse(RemoteAiSupport.indicatesCredentialRejection(
                "{\"error\":{\"message\":\"bad field\"}}"));
        assertFalse(RemoteAiSupport.indicatesCredentialRejection(
                "{\"error\":{\"status\":\"INVALID_ARGUMENT\",\"message\":\"unknown field\"}}"));
        assertFalse(RemoteAiSupport.indicatesCredentialRejection(null));
        assertFalse(RemoteAiSupport.indicatesCredentialRejection("plain text"));
    }

    @Test
    public void diagnosticsRecordOnlySafeFields() {
        List<String> lines = new ArrayList<>();
        AiDiagnostics.setSink(lines::add);
        try {
            RemoteAiSupport.httpFailure("gemini", "Google Gemini", 400,
                    "API key not valid: sk-live-secret-123", true);
            RemoteAiSupport.networkFailure("gemini", "Google Gemini",
                    new IOException("reset; x-goog-api-key: sk-live-secret-123"));
        } finally {
            AiDiagnostics.setSink(null);
        }

        assertEquals(2, lines.size());
        String http = lines.get(0);
        assertTrue(http.contains("provider=gemini"));
        assertTrue(http.contains("stage=http"));
        assertTrue(http.contains("http=400"));
        assertTrue(http.contains("code=CONFIG_INVALID"));
        assertFalse(http.contains("sk-live-secret-123"));
        assertFalse(http.contains("API key not valid"));

        String transport = lines.get(1);
        assertTrue(transport.contains("stage=transport"));
        assertTrue(transport.contains("exception=IOException"));
        assertFalse(transport.contains("sk-live-secret-123"));
    }

    @Test
    public void throttleClassificationRequiresQuotaEvidence() {
        assertEquals(RemoteAiSupport.ThrottleKind.NONE,
                RemoteAiSupport.classifyThrottle(null));
        assertEquals(RemoteAiSupport.ThrottleKind.NONE,
                RemoteAiSupport.classifyThrottle("{}"));
        assertEquals(RemoteAiSupport.ThrottleKind.RATE_LIMIT,
                RemoteAiSupport.classifyThrottle(
                        "{\"error\":{\"status\":\"RESOURCE_EXHAUSTED\"}}"));
        assertEquals(RemoteAiSupport.ThrottleKind.QUOTA_EXCEEDED,
                RemoteAiSupport.classifyThrottle(
                        "{\"error\":{\"details\":[{\"@type\":\"type.googleapis.com/"
                                + "google.rpc.QuotaFailure\"}]}}"));
        assertEquals(RemoteAiSupport.ThrottleKind.QUOTA_EXCEEDED,
                RemoteAiSupport.classifyThrottle(
                        "{\"error\":{\"details\":[{\"reason\":\"QUOTA_EXCEEDED\"}]}}"));
        assertEquals("free text is not quota evidence",
                RemoteAiSupport.ThrottleKind.RATE_LIMIT,
                RemoteAiSupport.classifyThrottle(
                        "{\"error\":{\"message\":\"quota-ish\"}}"));
    }

    @Test
    public void retryAfterIsQuotedOnlyWhenItIsASecondsValue() {
        AiError seconds = RemoteAiSupport.streamHttpFailure(
                "gemini", "Google Gemini", 503, "{}", false, "gemini-x", "30");
        assertTrue(seconds.getMessage(), seconds.getMessage()
                .contains("retry after 30 seconds"));

        AiError date = RemoteAiSupport.streamHttpFailure(
                "gemini", "Google Gemini", 503, "{}", false, "gemini-x",
                "Wed, 21 Oct 2015 07:28:00 GMT");
        assertTrue(date.getMessage(), date.getMessage().contains("wait before retrying"));
        assertFalse("server text is never echoed", date.getMessage().contains("2015"));

        AiError junk = RemoteAiSupport.streamHttpFailure(
                "gemini", "Google Gemini", 503, "{}", false, "gemini-x",
                "sk-live-secret-123");
        assertFalse(junk.getMessage().contains("sk-live-secret-123"));
        assertFalse(junk.getMessage().contains("wait before retrying"));
    }

    @Test
    public void serviceUnavailableDiagnosticsRecordOnlySafeFields() {
        List<String> lines = new ArrayList<>();
        AiDiagnostics.setSink(lines::add);
        try {
            RemoteAiSupport.streamHttpFailure("gemini", "Google Gemini", 503,
                    "{\"error\":{\"status\":\"UNAVAILABLE\","
                            + "\"message\":\"The model is overloaded\"}}",
                    false, "gemini-x", "30");
        } finally {
            AiDiagnostics.setSink(null);
        }

        assertEquals(2, lines.size());
        String http = lines.get(0);
        assertTrue(http, http.startsWith("ai-http provider=gemini stage=http http=503"));
        assertTrue(http, http.contains("classification=service_unavailable"));
        assertTrue(http, http.contains("api_status=UNAVAILABLE"));
        String failure = lines.get(1);
        assertTrue(failure, failure.startsWith("ai-failure provider=gemini stage=http"));
        assertTrue(failure, failure.contains("http=503"));
        for (String line : lines) {
            assertFalse("the body is not logged", line.contains("overloaded"));
        }
    }

    @Test
    public void retryAfterDiagnosticsAcceptOnlyASecondsValueOrAnHttpDate() {
        List<String> lines = new ArrayList<>();
        AiDiagnostics.setSink(lines::add);
        try {
            AiDiagnostics.response("gemini", 503, 12, "30");
            AiDiagnostics.response("gemini", 503, 13, "Wed, 21 Oct 2015 07:28:00 GMT");
            AiDiagnostics.response("gemini", 503, 14, "sk-live-secret-123");
        } finally {
            AiDiagnostics.setSink(null);
        }

        assertEquals(3, lines.size());
        assertTrue(lines.get(0), lines.get(0).endsWith("headers_ms=12 retry_after=30"));
        assertTrue(lines.get(1), lines.get(1)
                .endsWith("retry_after=Wed, 21 Oct 2015 07:28:00 GMT"));
        assertFalse("an arbitrary header value is dropped",
                lines.get(2).contains("retry_after"));
        for (String line : lines) {
            assertFalse(line.contains("sk-live-secret-123"));
        }
    }

    @Test
    public void transportStagesProduceStageSpecificMessages() {
        AiError headers = RemoteAiSupport.transportFailure("gemini", "Gemini",
                HttpTransportException.Stage.HEADERS,
                new SocketTimeoutException("Read timed out"), 15_000, 45_000);
        assertTrue(headers.getMessage(), headers.getMessage()
                .contains("did not start responding within 45 seconds"));
        assertTrue(headers.getMessage().contains("may still be running"));
        assertFalse(headers.getMessage().contains("while generating the answer"));

        AiError connect = RemoteAiSupport.transportFailure("gemini", "Gemini",
                HttpTransportException.Stage.CONNECT,
                new SocketTimeoutException("connect timed out"), 15_000, 45_000);
        assertTrue(connect.getMessage(), connect.getMessage()
                .contains("Could not connect to Gemini within 15 seconds"));

        AiError send = RemoteAiSupport.transportFailure("gemini", "Gemini",
                HttpTransportException.Stage.REQUEST,
                new IOException("broken pipe"), 15_000, 45_000);
        assertTrue(send.getMessage(), send.getMessage()
                .contains("request could not be sent to Gemini"));
    }

    @Test
    public void streamFailureKeepsPartialTextMentionAndDistinguishesStalls() {
        AiError stall = RemoteAiSupport.streamFailure("gemini", "Gemini", 200,
                new SocketTimeoutException("Read timed out"), 45_000, 46_000, 1_000, 2, 14);
        assertTrue(stall.getMessage(), stall.getMessage()
                .contains("stopped sending data for 45 seconds"));
        assertTrue(stall.getMessage().contains("partial answer is kept"));

        AiError reset = RemoteAiSupport.streamFailure("gemini", "Gemini", 200,
                new IOException("reset"), 45_000, 2_000, 500, 1, 0);
        assertTrue(reset.getMessage(), reset.getMessage()
                .contains("Could not reach Gemini while reading the response"));
        assertFalse(reset.getMessage().contains("partial answer is kept"));
    }

    @Test
    public void recognisesEventStreamContentTypesCaseInsensitively() {
        assertTrue(RemoteAiSupport.isEventStream("text/event-stream"));
        assertTrue(RemoteAiSupport.isEventStream("Text/Event-Stream; charset=utf-8"));
        assertFalse(RemoteAiSupport.isEventStream("application/json"));
        assertFalse(RemoteAiSupport.isEventStream(null));
    }

    private static void assertMapped(int status, AiErrorCode expected) {
        assertEquals("HTTP " + status, expected,
                RemoteAiSupport.httpFailure("Test", status, null).getCode());
    }
}

package com.nexbytex.nxcode.ai.remote;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.nexbytex.nxcode.ai.AiCancellationToken;
import com.nexbytex.nxcode.ai.AiDiagnostics;
import com.nexbytex.nxcode.ai.AiErrorCode;
import com.nexbytex.nxcode.ai.AiModel;
import com.nexbytex.nxcode.ai.AiSecret;
import com.nexbytex.nxcode.ai.http.HttpRequest;
import com.nexbytex.nxcode.ai.remote.RemoteTestFakes.Response;
import com.nexbytex.nxcode.ai.remote.RemoteTestFakes.Transport;

import org.junit.Before;
import org.junit.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Gemini Models API discovery: request shape, filtering, pagination, empty and
 * malformed payloads, HTTP/network failures, cancellation and redaction.
 */
public class GeminiModelCatalogTest {

    private static final String ENDPOINT =
            "https://generativelanguage.googleapis.com/v1beta/models";

    private Transport transport;
    private GeminiModelCatalog catalog;
    private AiCancellationToken token;

    @Before
    public void setUp() {
        transport = new Transport();
        token = new AiCancellationToken();
        transport.token = token;
        catalog = new GeminiModelCatalog(transport);
    }

    // ------------------------------------------------------------ happy path

    @Test
    public void parsesModelsAndNormalizesResourceNames() {
        transport.enqueue(Response.json(200, "{\"models\":["
                + "{\"name\":\"models/gemini-2.5-pro\",\"displayName\":\"Gemini 2.5 Pro\","
                + "\"supportedGenerationMethods\":[\"generateContent\",\"streamGenerateContent\"],"
                + "\"thinking\":true},"
                + "{\"name\":\"models/gemini-2.5-flash-lite\","
                + "\"supportedGenerationMethods\":[\"streamGenerateContent\"]},"
                + "{\"name\":\"models/text-embedding-004\",\"displayName\":\"Embedding\","
                + "\"supportedGenerationMethods\":[\"embedContent\",\"countTokens\"]}]}"));

        GeminiModelCatalog.Snapshot snapshot = catalog.fetch(secret(), token);

        assertTrue(snapshot.isSuccess());
        List<AiModel> models = snapshot.getModels();
        assertEquals(2, models.size());
        assertEquals("gemini-2.5-pro", models.get(0).getId());
        assertEquals("Gemini 2.5 Pro", models.get(0).getDisplayName());
        assertTrue(models.get(0).getCapabilities().supportsReasoning());
        assertEquals("gemini-2.5-flash-lite", models.get(1).getId());
        assertEquals("a missing display name falls back to the id",
                "gemini-2.5-flash-lite", models.get(1).getDisplayName());
        assertTrue(models.get(1).getCapabilities().supportsReasoning());

        HttpRequest sent = transport.lastRequest();
        assertEquals("GET", sent.getMethod());
        assertEquals(ENDPOINT + "?pageSize=100", sent.getUrl());
        assertEquals(RemoteTestFakes.API_KEY, sent.getHeaders().get("x-goog-api-key"));
        assertEquals("application/json", sent.getHeaders().get("Accept"));
        assertFalse("the key must stay out of the URL",
                sent.getUrl().contains(RemoteTestFakes.API_KEY));
        assertTrue(transport.lastCall.isClosed());
    }

    @Test
    public void repeatedResourcePrefixesCollapseToOneBareId() {
        assertEquals("gemini-2.5-flash",
                GeminiModelCatalog.normalizeResourceName("models/gemini-2.5-flash"));
        assertEquals("gemini-2.5-flash",
                GeminiModelCatalog.normalizeResourceName("models/models/gemini-2.5-flash"));
        assertEquals("gemini-2.5-flash",
                GeminiModelCatalog.normalizeResourceName("  gemini-2.5-flash  "));
        assertEquals("gemini-3-pro-preview_01",
                GeminiModelCatalog.normalizeResourceName("models/gemini-3-pro-preview_01"));
    }

    @Test
    public void unsafeOrEmptyResourceNamesAreRejected() {
        assertNull(GeminiModelCatalog.normalizeResourceName(null));
        assertNull(GeminiModelCatalog.normalizeResourceName(""));
        assertNull(GeminiModelCatalog.normalizeResourceName("models/"));
        assertNull(GeminiModelCatalog.normalizeResourceName("publishers/google/models/x"));
        assertNull(GeminiModelCatalog.normalizeResourceName("gemini 2.5"));
        assertNull(GeminiModelCatalog.normalizeResourceName("gemini/../secret"));
    }

    @Test
    public void followsPaginationAndKeepsEveryPage() {
        transport.enqueue(Response.json(200, "{\"models\":[{\"name\":\"models/gemini-2.5-flash\","
                + "\"supportedGenerationMethods\":[\"generateContent\"]}],"
                + "\"nextPageToken\":\"page/one+two\"}"));
        transport.enqueue(Response.json(200, "{\"models\":[{\"name\":\"models/gemini-2.5-pro\","
                + "\"supportedGenerationMethods\":[\"generateContent\"]}]}"));

        GeminiModelCatalog.Snapshot snapshot = catalog.fetch(secret(), token);

        assertTrue(snapshot.isSuccess());
        assertEquals(2, snapshot.getModels().size());
        assertEquals("gemini-2.5-flash", snapshot.getModels().get(0).getId());
        assertEquals("gemini-2.5-pro", snapshot.getModels().get(1).getId());
        assertEquals(2, transport.opens);
        String second = transport.requests.get(1).getUrl();
        assertTrue(second, second.equals(ENDPOINT
                + "?pageSize=100&pageToken=page%2Fone%2Btwo"));
        assertTrue(transport.requests.get(0).getUrl().contains("pageSize=100"));
        assertFalse(transport.requests.get(0).getUrl().contains("pageToken"));
    }

    @Test
    public void duplicateModelsAcrossPagesAreDropped() {
        transport.enqueue(Response.json(200, "{\"models\":[{\"name\":\"models/gemini-2.5-flash\","
                + "\"supportedGenerationMethods\":[\"generateContent\"]}],"
                + "\"nextPageToken\":\"t1\"}"));
        transport.enqueue(Response.json(200, "{\"models\":[{\"name\":\"models/gemini-2.5-flash\","
                + "\"supportedGenerationMethods\":[\"generateContent\"]}]}"));

        GeminiModelCatalog.Snapshot snapshot = catalog.fetch(secret(), token);

        assertTrue(snapshot.isSuccess());
        assertEquals(1, snapshot.getModels().size());
    }

    @Test
    public void repeatedPageTokenFailsInsteadOfLooping() {
        transport.enqueue(Response.json(200, "{\"models\":[],\"nextPageToken\":\"same\"}"));
        transport.enqueue(Response.json(200, "{\"models\":[],\"nextPageToken\":\"same\"}"));

        GeminiModelCatalog.Snapshot snapshot = catalog.fetch(secret(), token);

        assertFalse(snapshot.isSuccess());
        assertEquals(AiErrorCode.EXECUTION_FAILED, snapshot.getError().getCode());
        assertTrue(snapshot.getError().getMessage().contains("repeated model page"));
    }

    // ---------------------------------------------------- empty/malformed bodies

    @Test
    public void anEmptyModelArrayIsASuccessfulResult() {
        transport.enqueue(Response.json(200, "{\"models\":[]}"));

        GeminiModelCatalog.Snapshot snapshot = catalog.fetch(secret(), token);

        assertTrue(snapshot.isSuccess());
        assertTrue(snapshot.getModels().isEmpty());
    }

    @Test
    public void malformedOrEmptyBodiesFailExplicitly() {
        transport.enqueue(Response.json(200, "not json"));
        assertUnreadable(catalog.fetch(secret(), token));

        transport.enqueue(Response.json(200, "{}"));
        assertUnreadable(catalog.fetch(secret(), token));

        transport.enqueue(Response.json(200, "{\"models\":\"nope\"}"));
        assertUnreadable(catalog.fetch(secret(), token));
    }

    // --------------------------------------------------------- HTTP failures

    @Test
    public void httpFailuresMapToHonestErrors() {
        transport.enqueue(Response.json(401, "{}"));
        assertFailureCode(catalog.fetch(secret(), token), AiErrorCode.CONFIG_INVALID,
                "rejected the API key");

        transport.enqueue(Response.json(403, "{}"));
        assertFailureCode(catalog.fetch(secret(), token), AiErrorCode.CONFIG_INVALID,
                "rejected the API key");

        transport.enqueue(Response.json(404, "{}"));
        assertFailureCode(catalog.fetch(secret(), token), AiErrorCode.CONFIG_INVALID,
                "could not find its models endpoint");

        transport.enqueue(Response.json(429, "{}"));
        assertFailureCode(catalog.fetch(secret(), token), AiErrorCode.EXECUTION_FAILED,
                "rate limit");

        transport.enqueue(Response.json(503, "{}"));
        assertFailureCode(catalog.fetch(secret(), token), AiErrorCode.EXECUTION_FAILED,
                "could not list models");
    }

    @Test
    public void invalidKeyOnHttp400IsAConfigurationProblem() {
        String body = "{\"error\":{\"code\":400,"
                + "\"message\":\"API key not valid. Please pass a valid API key.\","
                + "\"status\":\"INVALID_ARGUMENT\","
                + "\"details\":[{\"reason\":\"API_KEY_INVALID\"}]}}";
        transport.enqueue(Response.json(400, body));

        GeminiModelCatalog.Snapshot snapshot = catalog.fetch(secret(), token);

        assertFalse(snapshot.isSuccess());
        assertEquals(AiErrorCode.CONFIG_INVALID, snapshot.getError().getCode());
        assertTrue(snapshot.getError().getMessage().contains("rejected the API key"));
    }

    @Test
    public void transportFailuresAreReportedWithoutASecret() {
        transport.enqueue(Response.json(200, "{}").failOnRead(0,
                new IOException("reset; x-goog-api-key: " + RemoteTestFakes.API_KEY)));

        GeminiModelCatalog.Snapshot snapshot = catalog.fetch(secret(), token);

        assertFalse(snapshot.isSuccess());
        assertEquals(AiErrorCode.EXECUTION_FAILED, snapshot.getError().getCode());
        String rendered = snapshot.getError().getMessage() + " "
                + snapshot.getError().getDetail();
        assertTrue(rendered.contains("Could not reach Gemini"));
        assertFalse(rendered.contains(RemoteTestFakes.API_KEY));
        assertTrue(transport.lastCall.isClosed());
    }

    @Test
    public void cancellationStopsBeforeOpeningTheNetwork() {
        token.cancel();

        GeminiModelCatalog.Snapshot snapshot = catalog.fetch(secret(), token);

        assertFalse(snapshot.isSuccess());
        assertEquals(0, transport.opens);
    }

    // ------------------------------------------------------------- redaction

    @Test
    public void diagnosticsRecordOnlySafeFields() {
        List<String> lines = new ArrayList<>();
        AiDiagnostics.setSink(lines::add);
        try {
            transport.enqueue(Response.json(404, "{\"error\":{\"message\":\"denied for "
                    + RemoteTestFakes.API_KEY + "\"}}"));
            catalog.fetch(secret(), token);
        } finally {
            AiDiagnostics.setSink(null);
        }

        assertFalse(lines.isEmpty());
        for (String line : lines) {
            assertTrue(line, line.contains("provider=gemini"));
            assertTrue(line, line.contains("stage=models"));
            assertTrue(line, line.contains("http=404"));
            assertFalse("the key must never reach diagnostics",
                    line.contains(RemoteTestFakes.API_KEY));
            assertFalse("response bodies must never reach diagnostics", line.contains("denied"));
        }
    }

    // ---------------------------------------------------------------- helpers

    private static AiSecret secret() {
        return new AiSecret(RemoteTestFakes.API_KEY);
    }

    private static void assertUnreadable(GeminiModelCatalog.Snapshot snapshot) {
        assertFalse(snapshot.isSuccess());
        assertNotNull(snapshot.getError());
        assertEquals(AiErrorCode.EXECUTION_FAILED, snapshot.getError().getCode());
        assertTrue(snapshot.getError().getMessage().contains("unreadable model list"));
    }

    private static void assertFailureCode(GeminiModelCatalog.Snapshot snapshot,
                                          AiErrorCode code,
                                          String messageFragment) {
        assertFalse(snapshot.isSuccess());
        assertNotNull(snapshot.getError());
        assertEquals(code, snapshot.getError().getCode());
        assertTrue(snapshot.getError().getMessage(),
                snapshot.getError().getMessage().contains(messageFragment));
    }
}

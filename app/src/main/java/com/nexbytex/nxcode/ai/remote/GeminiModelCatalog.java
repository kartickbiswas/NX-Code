package com.nexbytex.nxcode.ai.remote;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.nexbytex.nxcode.ai.AiCancellationToken;
import com.nexbytex.nxcode.ai.AiDiagnostics;
import com.nexbytex.nxcode.ai.AiError;
import com.nexbytex.nxcode.ai.AiErrorCode;
import com.nexbytex.nxcode.ai.AiModel;
import com.nexbytex.nxcode.ai.AiModelCapabilities;
import com.nexbytex.nxcode.ai.AiSecret;
import com.nexbytex.nxcode.ai.http.HttpCall;
import com.nexbytex.nxcode.ai.http.HttpRequest;
import com.nexbytex.nxcode.ai.http.HttpTransport;
import com.nexbytex.nxcode.ai.http.SseReader;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.io.UnsupportedEncodingException;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Live Gemini model discovery through the documented Models API
 * ({@code GET /v1beta/models}). Results are filtered to models that support the
 * streaming generation operation this provider implements, and resource names
 * are reduced to bare model ids so the request URL never carries a duplicated
 * {@code models/} segment.
 *
 * <p>The API key travels only in the {@code x-goog-api-key} header. Errors are
 * mapped through {@link RemoteAiSupport}; response bodies are never logged.</p>
 */
final class GeminiModelCatalog {

    static final String MODELS_ENDPOINT =
            "https://generativelanguage.googleapis.com/v1beta/models";
    private static final int PAGE_SIZE = 100;
    private static final int MAX_PAGES = 10;
    private static final int CONNECT_TIMEOUT_MS = 15_000;
    private static final int READ_TIMEOUT_MS = 20_000;
    private static final int MAX_BODY_CHARS = 2_000_000;

    private final HttpTransport transport;

    GeminiModelCatalog(@NonNull HttpTransport transport) {
        this.transport = transport;
    }

    /** One discovery attempt: either a model list or a sanitized failure. */
    static final class Snapshot {

        private final List<AiModel> models;
        @Nullable
        private final AiError error;

        private Snapshot(@NonNull List<AiModel> models, @Nullable AiError error) {
            this.models = models;
            this.error = error;
        }

        @NonNull
        static Snapshot success(@NonNull List<AiModel> models) {
            return new Snapshot(Collections.unmodifiableList(new ArrayList<>(models)), null);
        }

        @NonNull
        static Snapshot failure(@NonNull AiError error) {
            return new Snapshot(Collections.emptyList(), error);
        }

        boolean isSuccess() {
            return error == null;
        }

        @NonNull
        List<AiModel> getModels() {
            return models;
        }

        @Nullable
        AiError getError() {
            return error;
        }
    }

    /**
     * Reads every page of the model list. Blocking; call from a worker thread.
     * A successful result can legitimately contain zero compatible models and
     * is distinct from a failure.
     */
    @NonNull
    Snapshot fetch(@NonNull AiSecret secret, @NonNull AiCancellationToken cancellation) {
        List<AiModel> collected = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        Set<String> visitedPageTokens = new LinkedHashSet<>();
        String pageToken = null;
        int pages = 0;

        while (true) {
            if (cancellation.isCancelled()) {
                return Snapshot.failure(AiError.of(AiErrorCode.EXECUTION_FAILED,
                        "Gemini model discovery was cancelled."));
            }
            HttpCall call = null;
            try {
                call = transport.open(buildRequest(secret, pageToken));
                int status = call.getStatusCode();
                String body = SseReader.readBody(call, MAX_BODY_CHARS);
                if (status < 200 || status >= 300) {
                    return Snapshot.failure(RemoteAiSupport.modelsFailure(
                            GeminiProvider.PROVIDER_ID, "Gemini", status,
                            RemoteAiSupport.serverErrorMessage(body),
                            RemoteAiSupport.indicatesCredentialRejection(body)));
                }
                JSONObject json;
                try {
                    json = new JSONObject(body);
                } catch (JSONException malformed) {
                    AiDiagnostics.failure(GeminiProvider.PROVIDER_ID, "models", status,
                            AiErrorCode.EXECUTION_FAILED, null);
                    return Snapshot.failure(AiError.of(AiErrorCode.EXECUTION_FAILED,
                            "Gemini returned an unreadable model list."));
                }
                JSONArray models = json.optJSONArray("models");
                if (models == null) {
                    AiDiagnostics.failure(GeminiProvider.PROVIDER_ID, "models", status,
                            AiErrorCode.EXECUTION_FAILED, null);
                    return Snapshot.failure(AiError.of(AiErrorCode.EXECUTION_FAILED,
                            "Gemini returned an unreadable model list."));
                }
                for (int i = 0; i < models.length(); i++) {
                    JSONObject entry = models.optJSONObject(i);
                    if (entry == null) {
                        continue;
                    }
                    AiModel model = parseModel(entry);
                    if (model != null && seen.add(model.getId())) {
                        collected.add(model);
                    }
                }

                pages++;
                String next = json.optString("nextPageToken", "").trim();
                if (next.isEmpty()) {
                    return Snapshot.success(collected);
                }
                if (pages >= MAX_PAGES) {
                    AiDiagnostics.failure(GeminiProvider.PROVIDER_ID, "models", status,
                            AiErrorCode.EXECUTION_FAILED, null);
                    return Snapshot.failure(AiError.of(AiErrorCode.EXECUTION_FAILED,
                            "Gemini returned too many model pages. Try again later."));
                }
                if (!visitedPageTokens.add(next)) {
                    AiDiagnostics.failure(GeminiProvider.PROVIDER_ID, "models", status,
                            AiErrorCode.EXECUTION_FAILED, null);
                    return Snapshot.failure(AiError.of(AiErrorCode.EXECUTION_FAILED,
                            "Gemini returned a repeated model page. Try again later."));
                }
                pageToken = next;
            } catch (IOException failure) {
                return Snapshot.failure(RemoteAiSupport.networkFailure(
                        GeminiProvider.PROVIDER_ID, "Gemini", failure));
            } finally {
                if (call != null) {
                    call.close();
                }
            }
        }
    }

    @NonNull
    private static HttpRequest buildRequest(@NonNull AiSecret secret,
                                            @Nullable String pageToken) {
        StringBuilder url = new StringBuilder(MODELS_ENDPOINT)
                .append("?pageSize=").append(PAGE_SIZE);
        if (pageToken != null) {
            url.append("&pageToken=").append(encode(pageToken));
        }
        return HttpRequest.builder(url.toString())
                .method("GET")
                .header("x-goog-api-key", secret.expose())
                .header("Accept", "application/json")
                .connectTimeoutMs(CONNECT_TIMEOUT_MS)
                .readTimeoutMs(READ_TIMEOUT_MS)
                .build();
    }

    @NonNull
    private static String encode(@NonNull String value) {
        try {
            return URLEncoder.encode(value, "UTF-8");
        } catch (UnsupportedEncodingException impossible) {
            return value;
        }
    }

    @Nullable
    private static AiModel parseModel(@NonNull JSONObject entry) {
        String id = normalizeResourceName(entry.optString("name", ""));
        if (id == null || !supportsGeneration(entry.optJSONArray("supportedGenerationMethods"))) {
            return null;
        }
        String displayName = entry.optString("displayName", "").trim();
        if (displayName.isEmpty()) {
            displayName = id;
        }
        boolean reasoning = entry.optBoolean("thinking", GeminiProvider.supportsThinking(id));
        return new AiModel(id, displayName,
                AiModelCapabilities.builder().reasoning(reasoning).build());
    }

    /**
     * Reduces {@code models/gemini-2.5-flash} to {@code gemini-2.5-flash}.
     * Returns null for names that are not plain generation model ids.
     */
    @Nullable
    static String normalizeResourceName(@Nullable String raw) {
        if (raw == null) {
            return null;
        }
        String value = raw.trim();
        while (value.startsWith("models/")) {
            value = value.substring("models/".length());
        }
        if (value.isEmpty() || value.length() > 128) {
            return null;
        }
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            boolean allowed = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z')
                    || (c >= '0' && c <= '9') || c == '.' || c == '_' || c == '-';
            if (!allowed) {
                return null;
            }
        }
        return value;
    }

    private static boolean supportsGeneration(@Nullable JSONArray methods) {
        if (methods == null) {
            return false;
        }
        for (int i = 0; i < methods.length(); i++) {
            String method = methods.optString(i, "");
            if ("generateContent".equals(method) || "streamGenerateContent".equals(method)) {
                return true;
            }
        }
        return false;
    }
}

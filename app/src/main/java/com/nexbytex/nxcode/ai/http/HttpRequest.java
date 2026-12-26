package com.nexbytex.nxcode.ai.http;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.net.MalformedURLException;
import java.net.URL;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * One immutable outbound HTTPS request. Only {@code https} URLs are accepted so
 * a misconfiguration can never downgrade provider traffic to cleartext.
 *
 * <p>{@link #toString()} intentionally omits headers and query strings: those
 * can carry credentials, and this object may end up in a log by accident.</p>
 */
public final class HttpRequest {

    public static final int DEFAULT_CONNECT_TIMEOUT_MS = 15_000;
    public static final int DEFAULT_READ_TIMEOUT_MS = 45_000;

    private final String url;
    private final String method;
    private final Map<String, String> headers;
    @Nullable
    private final String body;
    private final int connectTimeoutMs;
    private final int readTimeoutMs;

    private HttpRequest(Builder builder) {
        this.url = builder.url;
        this.method = builder.method;
        this.headers = Collections.unmodifiableMap(new LinkedHashMap<>(builder.headers));
        this.body = builder.body;
        this.connectTimeoutMs = builder.connectTimeoutMs;
        this.readTimeoutMs = builder.readTimeoutMs;
    }

    @NonNull
    public static Builder builder(@NonNull String url) {
        return new Builder(url);
    }

    @NonNull
    public String getUrl() {
        return url;
    }

    @NonNull
    public String getMethod() {
        return method;
    }

    /** Unmodifiable request headers, insertion ordered. */
    @NonNull
    public Map<String, String> getHeaders() {
        return headers;
    }

    /** UTF-8 request body, or {@code null} for bodyless requests. */
    @Nullable
    public String getBody() {
        return body;
    }

    public int getConnectTimeoutMs() {
        return connectTimeoutMs;
    }

    public int getReadTimeoutMs() {
        return readTimeoutMs;
    }

    /** Method and origin only; never headers, query or body. */
    @NonNull
    @Override
    public String toString() {
        String safe = url;
        int query = safe.indexOf('?');
        if (query >= 0) {
            safe = safe.substring(0, query);
        }
        return "HttpRequest{" + method + " " + safe + "}";
    }

    /** Fluent builder; validates the URL scheme and header values eagerly. */
    public static final class Builder {

        private final String url;
        private String method = "GET";
        private final Map<String, String> headers = new LinkedHashMap<>();
        @Nullable
        private String body;
        private int connectTimeoutMs = DEFAULT_CONNECT_TIMEOUT_MS;
        private int readTimeoutMs = DEFAULT_READ_TIMEOUT_MS;

        private Builder(@NonNull String url) {
            this.url = requireHttpsUrl(url);
        }

        @NonNull
        public Builder method(@NonNull String method) {
            String value = Objects.requireNonNull(method, "method").trim();
            if (value.isEmpty()) {
                throw new IllegalArgumentException("method must not be blank");
            }
            this.method = value;
            return this;
        }

        /** Adds (or replaces) a header. CR/LF are rejected to prevent injection. */
        @NonNull
        public Builder header(@NonNull String name, @NonNull String value) {
            String key = Objects.requireNonNull(name, "name").trim();
            String text = Objects.requireNonNull(value, "value");
            if (key.isEmpty()) {
                throw new IllegalArgumentException("header name must not be blank");
            }
            if (key.indexOf('\r') >= 0 || key.indexOf('\n') >= 0
                    || text.indexOf('\r') >= 0 || text.indexOf('\n') >= 0) {
                throw new IllegalArgumentException("header values must not contain newlines");
            }
            headers.put(key, text);
            return this;
        }

        /** UTF-8 body; implies a POST when the method was not set explicitly. */
        @NonNull
        public Builder body(@Nullable String body) {
            this.body = body;
            if (body != null && "GET".equals(method)) {
                this.method = "POST";
            }
            return this;
        }

        @NonNull
        public Builder connectTimeoutMs(int timeoutMs) {
            this.connectTimeoutMs = requireTimeout(timeoutMs, "connectTimeoutMs");
            return this;
        }

        @NonNull
        public Builder readTimeoutMs(int timeoutMs) {
            this.readTimeoutMs = requireTimeout(timeoutMs, "readTimeoutMs");
            return this;
        }

        @NonNull
        public HttpRequest build() {
            return new HttpRequest(this);
        }

        private static int requireTimeout(int timeoutMs, String name) {
            if (timeoutMs < 1_000 || timeoutMs > 300_000) {
                throw new IllegalArgumentException(name + " must be within [1000, 300000]");
            }
            return timeoutMs;
        }

        private static String requireHttpsUrl(@Nullable String raw) {
            String value = raw == null ? "" : raw.trim();
            if (value.isEmpty()) {
                throw new IllegalArgumentException("url must not be blank");
            }
            try {
                URL parsed = new URL(value);
                if (!"https".equalsIgnoreCase(parsed.getProtocol())) {
                    throw new IllegalArgumentException("only https URLs are allowed");
                }
                if (parsed.getHost() == null || parsed.getHost().isEmpty()) {
                    throw new IllegalArgumentException("url must carry a host");
                }
            } catch (MalformedURLException malformed) {
                throw new IllegalArgumentException("url is not a valid URL");
            }
            return value;
        }
    }
}

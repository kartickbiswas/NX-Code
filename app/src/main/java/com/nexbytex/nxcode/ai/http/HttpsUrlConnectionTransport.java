package com.nexbytex.nxcode.ai.http;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLConnection;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Objects;

import javax.net.ssl.HttpsURLConnection;

/**
 * {@link HttpTransport} over {@link HttpsURLConnection}. Only HTTPS is allowed,
 * redirects are not followed (a redirect could move a credentialed request to
 * another host), and response lines are size-capped so a hostile or broken
 * server cannot exhaust memory.
 */
public final class HttpsUrlConnectionTransport implements HttpTransport {

    private static final int MAX_LINE_CHARS = 1_000_000;

    @NonNull
    @Override
    public HttpCall open(@NonNull HttpRequest request) throws IOException {
        Objects.requireNonNull(request, "request");
        URL url;
        URLConnection connection;
        try {
            url = new URL(request.getUrl());
            connection = url.openConnection();
        } catch (IOException failure) {
            throw new HttpTransportException(HttpTransportException.Stage.CONNECT, failure);
        }
        if (!(connection instanceof HttpsURLConnection)) {
            throw new IOException("Refusing a non-HTTPS connection");
        }
        HttpsURLConnection https = (HttpsURLConnection) connection;
        https.setInstanceFollowRedirects(false);
        https.setConnectTimeout(request.getConnectTimeoutMs());
        https.setReadTimeout(request.getReadTimeoutMs());
        https.setRequestMethod(request.getMethod());
        for (Map.Entry<String, String> header : request.getHeaders().entrySet()) {
            https.setRequestProperty(header.getKey(), header.getValue());
        }
        // Never negotiate compression: the SSE reader works on plain UTF-8 lines.
        https.setRequestProperty("Accept-Encoding", "identity");

        String body = request.getBody();
        byte[] bytes = body == null ? null : body.getBytes(StandardCharsets.UTF_8);
        if (bytes != null) {
            https.setDoOutput(true);
            https.setFixedLengthStreamingMode(bytes.length);
        }

        // Explicit connect isolates a TCP/TLS failure from the header wait, so
        // the caller can report which deadline actually expired.
        try {
            https.connect();
        } catch (IOException failure) {
            throw new HttpTransportException(HttpTransportException.Stage.CONNECT, failure);
        }

        if (bytes != null) {
            try (OutputStream out = https.getOutputStream()) {
                out.write(bytes);
            } catch (IOException failure) {
                throw new HttpTransportException(HttpTransportException.Stage.REQUEST, failure);
            }
        }

        try {
            int status = https.getResponseCode();
            InputStream stream = status >= 400 ? https.getErrorStream() : https.getInputStream();
            return new ConnectionCall(https, status, stream);
        } catch (IOException failure) {
            throw new HttpTransportException(HttpTransportException.Stage.HEADERS, failure);
        }
    }

    private static final class ConnectionCall implements HttpCall {

        private final HttpsURLConnection connection;
        private final int status;
        @Nullable
        private final BufferedReader reader;
        private boolean eof;
        private boolean closed;

        private ConnectionCall(@NonNull HttpsURLConnection connection,
                               int status,
                               @Nullable InputStream stream) {
            this.connection = connection;
            this.status = status;
            this.reader = stream == null ? null
                    : new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8));
        }

        @Override
        public int getStatusCode() {
            return status;
        }

        @Nullable
        @Override
        public String getHeaderField(@NonNull String name) {
            return connection.getHeaderField(name);
        }

        @Nullable
        @Override
        public String readLine() throws IOException {
            if (reader == null || eof) {
                return null;
            }
            StringBuilder line = new StringBuilder(128);
            int c;
            while ((c = reader.read()) != -1) {
                if (c == '\n') {
                    int length = line.length();
                    if (length > 0 && line.charAt(length - 1) == '\r') {
                        line.setLength(length - 1);
                    }
                    return line.toString();
                }
                if (line.length() >= MAX_LINE_CHARS) {
                    throw new IOException("Response line exceeded the size limit");
                }
                line.append((char) c);
            }
            eof = true;
            if (line.length() == 0) {
                return null;
            }
            int length = line.length();
            if (line.charAt(length - 1) == '\r') {
                line.setLength(length - 1);
            }
            return line.toString();
        }

        @Override
        public void close() {
            if (closed) {
                return;
            }
            closed = true;
            if (reader != null) {
                try {
                    reader.close();
                } catch (IOException ignored) {
                    // Nothing useful can be done; the connection is torn down next.
                }
            }
            connection.disconnect();
        }
    }
}

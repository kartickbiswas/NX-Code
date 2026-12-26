package com.nexbytex.nxcode.ai.http;

import androidx.annotation.NonNull;

import java.io.IOException;

/**
 * Opens HTTPS exchanges. The production implementation is
 * {@link HttpsUrlConnectionTransport}; tests substitute a deterministic fake so
 * no real network or credentials are ever needed.
 */
public interface HttpTransport {

    @NonNull
    HttpCall open(@NonNull HttpRequest request) throws IOException;
}

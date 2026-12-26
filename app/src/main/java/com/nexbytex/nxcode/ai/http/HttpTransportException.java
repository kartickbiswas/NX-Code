package com.nexbytex.nxcode.ai.http;

import androidx.annotation.NonNull;

import java.io.IOException;

/**
 * An {@link IOException} from {@link HttpTransport#open(HttpRequest)} that
 * records which phase failed. The message is fixed text: the platform
 * exception may mention a URL, and only the class name is ever diagnosed.
 */
public final class HttpTransportException extends IOException {

    /** Phase of {@link HttpTransport#open(HttpRequest)} that failed. */
    public enum Stage {
        /** TCP/TLS connection was not established. */
        CONNECT,
        /** Connected, but the request body could not be written. */
        REQUEST,
        /** Body written, but no response status/headers arrived. */
        HEADERS
    }

    private final Stage stage;

    public HttpTransportException(@NonNull Stage stage, @NonNull IOException cause) {
        super(stage.name().toLowerCase(java.util.Locale.US) + " failed", cause);
        this.stage = stage;
    }

    @NonNull
    public Stage getStage() {
        return stage;
    }

    @NonNull
    public IOException getCauseException() {
        Throwable cause = getCause();
        return cause instanceof IOException ? (IOException) cause : this;
    }
}

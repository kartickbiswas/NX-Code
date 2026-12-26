package com.nexbytex.nxcode.ai.http;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.io.Closeable;
import java.io.IOException;

/**
 * An open HTTP exchange. Callers first read the status and headers, then pull
 * the body one line at a time — the shape streaming protocols need — and close
 * the call in a {@code finally} block.
 *
 * <p>Implementations are not thread-safe; one call belongs to one worker.</p>
 */
public interface HttpCall extends Closeable {

    /** Response status code; requesting it opens the exchange when necessary. */
    int getStatusCode() throws IOException;

    /** Case-insensitive response header lookup, or {@code null} when absent. */
    @Nullable
    String getHeaderField(@NonNull String name);

    /**
     * Reads the next body line without its terminator, or {@code null} at end
     * of stream. Line length is capped by the transport.
     */
    @Nullable
    String readLine() throws IOException;

    @Override
    void close();
}

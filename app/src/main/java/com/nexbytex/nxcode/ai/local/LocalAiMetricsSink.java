package com.nexbytex.nxcode.ai.local;

import androidx.annotation.NonNull;

/**
 * Receives one {@link LocalAiRequestMetrics} per executed request.
 *
 * <p>The provider itself never logs; the app injects a sink (logcat or
 * in-memory) so diagnostics stay an explicit, replaceable boundary. Sink
 * failures must not affect inference — the provider guards every call.</p>
 */
@FunctionalInterface
public interface LocalAiMetricsSink {

    /** Discards all metrics; the default for tests and bundled-library use. */
    LocalAiMetricsSink NOOP = metrics -> {
    };

    void onRequestMetrics(@NonNull LocalAiRequestMetrics metrics);
}

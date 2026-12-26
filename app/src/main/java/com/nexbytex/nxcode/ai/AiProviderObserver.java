package com.nexbytex.nxcode.ai;

import androidx.annotation.NonNull;

/**
 * The provider-facing sink of one request. Providers call these methods from
 * whatever thread they work on; the executor re-delivers them to the app's
 * listener on its callback executor and drops anything that arrives after the
 * request reached a terminal state.
 */
public interface AiProviderObserver {

    /** Reports the next fragment of streamed output. */
    void onTextDelta(@NonNull String delta);

    /** Reports successful completion; the executor fills in the canonical ids. */
    void onCompleted(@NonNull String text, @NonNull AiFinishReason finishReason);

    /** Reports a failure; the error is sanitized before delivery. */
    void onFailed(@NonNull AiError error);
}

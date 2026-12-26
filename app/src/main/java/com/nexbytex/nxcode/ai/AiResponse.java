package com.nexbytex.nxcode.ai;

import androidx.annotation.NonNull;

import java.util.Objects;

/**
 * The final, aggregated result of one request. The executor normalizes the ids:
 * whatever a provider reports, the delivered response always carries the id of
 * the request that produced it and the id of the provider that ran it.
 */
public final class AiResponse {

    private final String requestId;
    private final String providerId;
    private final String text;
    private final AiFinishReason finishReason;

    public AiResponse(@NonNull String requestId,
                      @NonNull String providerId,
                      @NonNull String text,
                      @NonNull AiFinishReason finishReason) {
        this.requestId = Objects.requireNonNull(requestId, "requestId");
        this.providerId = Objects.requireNonNull(providerId, "providerId");
        this.text = Objects.requireNonNull(text, "text");
        this.finishReason = Objects.requireNonNull(finishReason, "finishReason");
    }

    @NonNull
    public String getRequestId() {
        return requestId;
    }

    @NonNull
    public String getProviderId() {
        return providerId;
    }

    @NonNull
    public String getText() {
        return text;
    }

    @NonNull
    public AiFinishReason getFinishReason() {
        return finishReason;
    }

    @NonNull
    @Override
    public String toString() {
        return "AiResponse{requestId=" + requestId + ", providerId=" + providerId
                + ", finishReason=" + finishReason + ", textLength=" + text.length() + "}";
    }
}

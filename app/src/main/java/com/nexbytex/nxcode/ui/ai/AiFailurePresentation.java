package com.nexbytex.nxcode.ui.ai;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.nexbytex.nxcode.ai.AiError;

import java.util.Objects;

/**
 * Pure decision about which sentence the user should see for a failed AI
 * request. A provider's sanitized message is always preferred over a generic
 * sentence: a rejected API key or an unsupported parameter must stay
 * diagnosable. Resource lookup stays in the ViewModel.
 */
public final class AiFailurePresentation {

    public enum Kind {
        /** The selected provider is not registered. */
        PROVIDER_MISSING,
        /** The request was refused and carries no reason. */
        REQUEST_REJECTED,
        /** Generation failed and carries no reason. */
        GENERATION_FAILED,
        /** Show the provider's sanitized detail. */
        DETAIL
    }

    private final Kind kind;
    @Nullable
    private final String detail;

    private AiFailurePresentation(@NonNull Kind kind, @Nullable String detail) {
        this.kind = kind;
        this.detail = detail;
    }

    @NonNull
    public static AiFailurePresentation of(@NonNull AiError error) {
        Objects.requireNonNull(error, "error");
        String message = error.getMessage();
        boolean hasDetail = !message.trim().isEmpty();
        switch (error.getCode()) {
            case PROVIDER_NOT_FOUND:
                return new AiFailurePresentation(Kind.PROVIDER_MISSING, null);
            case INVALID_REQUEST:
                return hasDetail
                        ? new AiFailurePresentation(Kind.DETAIL, message)
                        : new AiFailurePresentation(Kind.REQUEST_REJECTED, null);
            case PROVIDER_UNAVAILABLE:
            case EXECUTION_FAILED:
            default:
                return hasDetail
                        ? new AiFailurePresentation(Kind.DETAIL, message)
                        : new AiFailurePresentation(Kind.GENERATION_FAILED, null);
        }
    }

    @NonNull
    public Kind getKind() {
        return kind;
    }

    /** Non-null only for {@link Kind#DETAIL}. */
    @Nullable
    public String getDetail() {
        return detail;
    }
}

package com.nexbytex.nxcode.ai;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * One immutable turn of a conversation. Content is plain text; rich formatting is
 * the provider's concern. {@code toString()} truncates the content so accidental
 * logging cannot dump an entire transcript.
 */
public final class AiMessage {

    private static final int TOSTRING_CONTENT_LIMIT = 80;

    private final AiRole role;
    private final String content;

    private AiMessage(@NonNull AiRole role, @Nullable String content) {
        this.role = java.util.Objects.requireNonNull(role, "role");
        this.content = content == null ? "" : content;
    }

    @NonNull
    public static AiMessage of(@NonNull AiRole role, @Nullable String content) {
        return new AiMessage(role, content);
    }

    @NonNull
    public static AiMessage system(@Nullable String content) {
        return new AiMessage(AiRole.SYSTEM, content);
    }

    @NonNull
    public static AiMessage user(@Nullable String content) {
        return new AiMessage(AiRole.USER, content);
    }

    @NonNull
    public static AiMessage assistant(@Nullable String content) {
        return new AiMessage(AiRole.ASSISTANT, content);
    }

    @NonNull
    public AiRole getRole() {
        return role;
    }

    @NonNull
    public String getContent() {
        return content;
    }

    @NonNull
    @Override
    public String toString() {
        String shown = content.length() > TOSTRING_CONTENT_LIMIT
                ? content.substring(0, TOSTRING_CONTENT_LIMIT) + "…"
                : content;
        return "AiMessage{role=" + role + ", content=" + shown + "}";
    }
}

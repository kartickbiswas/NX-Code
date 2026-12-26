package com.nexbytex.nxcode.ui.ai;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.Objects;

/** Immutable conversation entry rendered by the chat list. */
public final class ChatMessage {

    public enum Role {
        USER,
        ASSISTANT,
        GENERATING
    }

    /** Stable id of the synthetic "generating" row. */
    public static final long GENERATING_ID = -1L;

    private final long id;
    private final Role role;
    private final String text;
    @Nullable
    private final String code;
    private final boolean error;
    private final long timestamp;

    public ChatMessage(long id, @NonNull Role role, @NonNull String text,
                       @Nullable String code, boolean error, long timestamp) {
        this.id = id;
        this.role = role;
        this.text = text;
        this.code = code;
        this.error = error;
        this.timestamp = timestamp;
    }

    @NonNull
    public static ChatMessage user(long id, @NonNull String text) {
        return new ChatMessage(id, Role.USER, text, null, false,
                System.currentTimeMillis());
    }

    @NonNull
    public static ChatMessage assistant(long id, @NonNull String text,
                                        @Nullable String code) {
        return new ChatMessage(id, Role.ASSISTANT, text, code, false,
                System.currentTimeMillis());
    }

    @NonNull
    public static ChatMessage assistantError(long id, @NonNull String text) {
        return new ChatMessage(id, Role.ASSISTANT, text, null, true,
                System.currentTimeMillis());
    }

    /** Synthetic trailing row shown while a response is being generated. */
    @NonNull
    public static ChatMessage generating() {
        return new ChatMessage(GENERATING_ID, Role.GENERATING, "", null, false, 0L);
    }

    public long getId() {
        return id;
    }

    @NonNull
    public Role getRole() {
        return role;
    }

    @NonNull
    public String getText() {
        return text;
    }

    @Nullable
    public String getCode() {
        return code;
    }

    public boolean hasCode() {
        return code != null && !code.isEmpty();
    }

    public boolean isError() {
        return error;
    }

    public long getTimestamp() {
        return timestamp;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof ChatMessage)) {
            return false;
        }
        ChatMessage other = (ChatMessage) o;
        return id == other.id
                && error == other.error
                && timestamp == other.timestamp
                && role == other.role
                && text.equals(other.text)
                && Objects.equals(code, other.code);
    }

    @Override
    public int hashCode() {
        return Objects.hash(id, role, text, code, error, timestamp);
    }
}

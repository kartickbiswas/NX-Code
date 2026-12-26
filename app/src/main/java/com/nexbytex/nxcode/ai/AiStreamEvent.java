package com.nexbytex.nxcode.ai;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.Objects;

/**
 * One event of a request's ordered stream. The stream always begins with
 * {@code STARTED} (unless the request was cancelled while queued) and ends with
 * exactly one terminal event: {@code COMPLETED}, {@code CANCELLED} or
 * {@code FAILED}. Zero or more {@code TEXT_DELTA} events may appear in between.
 */
public final class AiStreamEvent {

    /** Event discriminator. */
    public enum Kind {
        /** A provider was resolved and execution began. */
        STARTED,
        /** A fragment of streamed assistant text. */
        TEXT_DELTA,
        /** Terminal: the request completed successfully. */
        COMPLETED,
        /** Terminal: the request failed; {@link #getError()} carries details. */
        FAILED,
        /** Terminal: the request was cancelled. */
        CANCELLED
    }

    private final Kind kind;
    @Nullable
    private final String text;
    @Nullable
    private final AiResponse response;
    @Nullable
    private final AiError error;

    private AiStreamEvent(Kind kind,
                          @Nullable String text,
                          @Nullable AiResponse response,
                          @Nullable AiError error) {
        this.kind = kind;
        this.text = text;
        this.response = response;
        this.error = error;
    }

    @NonNull
    public static AiStreamEvent started() {
        return new AiStreamEvent(Kind.STARTED, null, null, null);
    }

    @NonNull
    public static AiStreamEvent textDelta(@NonNull String delta) {
        return new AiStreamEvent(Kind.TEXT_DELTA,
                Objects.requireNonNull(delta, "delta"), null, null);
    }

    @NonNull
    public static AiStreamEvent completed(@NonNull AiResponse response) {
        return new AiStreamEvent(Kind.COMPLETED, null,
                Objects.requireNonNull(response, "response"), null);
    }

    @NonNull
    public static AiStreamEvent failed(@NonNull AiError error) {
        return new AiStreamEvent(Kind.FAILED, null, null,
                Objects.requireNonNull(error, "error"));
    }

    @NonNull
    public static AiStreamEvent cancelled() {
        return new AiStreamEvent(Kind.CANCELLED, null, null, null);
    }

    @NonNull
    public Kind getKind() {
        return kind;
    }

    /** Streamed text; only valid for {@link Kind#TEXT_DELTA}. */
    @Nullable
    public String getText() {
        return text;
    }

    /** Final response; only valid for {@link Kind#COMPLETED}. */
    @Nullable
    public AiResponse getResponse() {
        return response;
    }

    /** Structured failure; only valid for {@link Kind#FAILED}. */
    @Nullable
    public AiError getError() {
        return error;
    }

    @NonNull
    @Override
    public String toString() {
        return "AiStreamEvent{" + kind
                + (text != null ? ", textLength=" + text.length() : "")
                + (response != null ? ", response=" + response : "")
                + (error != null ? ", error=" + error : "")
                + "}";
    }
}

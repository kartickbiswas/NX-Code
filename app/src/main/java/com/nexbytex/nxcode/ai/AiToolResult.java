package com.nexbytex.nxcode.ai;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.Objects;

/**
 * Outcome of a tool invocation: either a result payload or a structured error,
 * never both. This milestone only defines the contract — no tool implementation
 * ships yet, and {@link AiToolRunner} never reaches shell or arbitrary code
 * execution by itself.
 */
public final class AiToolResult {

    private final boolean success;
    @Nullable
    private final String output;
    @Nullable
    private final AiError error;

    private AiToolResult(boolean success, @Nullable String output, @Nullable AiError error) {
        this.success = success;
        this.output = output;
        this.error = error;
    }

    @NonNull
    public static AiToolResult success(@Nullable String output) {
        return new AiToolResult(true, output == null ? "" : output, null);
    }

    @NonNull
    public static AiToolResult failure(@NonNull AiError error) {
        return new AiToolResult(false, null, Objects.requireNonNull(error, "error"));
    }

    public boolean isSuccess() {
        return success;
    }

    /** Result payload on success; {@code null} on failure. */
    @Nullable
    public String getOutput() {
        return output;
    }

    /** Structured failure; {@code null} on success. */
    @Nullable
    public AiError getError() {
        return error;
    }

    @NonNull
    @Override
    public String toString() {
        return success
                ? "AiToolResult{success, outputLength=" + (output == null ? 0 : output.length()) + "}"
                : "AiToolResult{failure, error=" + error + "}";
    }
}

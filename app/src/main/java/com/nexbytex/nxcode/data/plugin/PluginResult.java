package com.nexbytex.nxcode.data.plugin;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * Outcome of a plugin operation: either a value ({@link #isSuccess()} with nullable data)
 * or a {@link PluginError} with a developer-facing detail message.
 *
 * @param <T> result payload type, or {@link Void} for operations without a payload
 */
public final class PluginResult<T> {

    private final T data;
    private final PluginError error;
    private final String detail;

    private PluginResult(@Nullable T data, @Nullable PluginError error, @Nullable String detail) {
        this.data = data;
        this.error = error;
        this.detail = detail;
    }

    @NonNull
    public static <T> PluginResult<T> ok(@Nullable T data) {
        return new PluginResult<>(data, null, null);
    }

    @NonNull
    public static <T> PluginResult<T> error(@NonNull PluginError error, @NonNull String detail) {
        return new PluginResult<>(null, error, detail);
    }

    public boolean isSuccess() {
        return error == null;
    }

    @Nullable
    public T getData() {
        return data;
    }

    @Nullable
    public PluginError getError() {
        return error;
    }

    @Nullable
    public String getDetail() {
        return detail;
    }

    @NonNull
    @Override
    public String toString() {
        return isSuccess() ? "ok(" + data + ")" : "error(" + error + ": " + detail + ")";
    }
}

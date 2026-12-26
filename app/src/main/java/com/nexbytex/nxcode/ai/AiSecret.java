package com.nexbytex.nxcode.ai;

import androidx.annotation.NonNull;

import java.util.Arrays;
import java.util.Objects;

/**
 * A secret configuration value (API key, token). {@code toString()} is
 * redacted so accidentally logging a config or passing it into an exception
 * message cannot leak the value; providers call {@link #expose()} at the exact
 * point of use (for example when building an HTTP header).
 */
public final class AiSecret {

    private final char[] value;

    public AiSecret(@NonNull String value) {
        this.value = Objects.requireNonNull(value, "value").toCharArray();
    }

    /** The raw value. Only for the moment of use — never store or log it. */
    @NonNull
    public String expose() {
        return new String(value);
    }

    public int length() {
        return value.length;
    }

    @NonNull
    @Override
    public String toString() {
        return "[redacted]";
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof AiSecret
                && Arrays.equals(value, ((AiSecret) other).value);
    }

    @Override
    public int hashCode() {
        return Arrays.hashCode(value);
    }
}

package com.nexbytex.nxcode.ai.local;

import androidx.annotation.NonNull;

import com.nexbytex.nxcode.ai.AiError;
import com.nexbytex.nxcode.ai.AiErrorCode;

import java.util.Objects;

/**
 * Snapshot of whether the local provider can serve requests right now, with a
 * stable reason when it cannot. All checks here are cheap (no hashing, no
 * model loading): they run on every submission through
 * {@code AiProvider.isAvailable()} before the executor starts a request.
 *
 * <p>Integrity (SHA-256) is verified later, at model-load time on the AI
 * worker thread, because hashing a multi-gigabyte model is not a per-request
 * cost.</p>
 */
public final class LocalAiAvailability {

    /** Reason classification; {@link #READY} is the only serving state. */
    public enum State {
        /** Runtime, ABI, model file and memory all check out. */
        READY,
        /** The provider was shut down permanently. */
        SHUT_DOWN,
        /** The runtime's native libraries are unavailable on this ABI/device. */
        RUNTIME_UNSUPPORTED,
        /** The configured model format is not supported by the runtime. */
        MODEL_INCOMPATIBLE,
        /** The model file is missing or has an unexpected size. */
        MODEL_MISSING,
        /** The device reports low RAM or not enough free memory. */
        INSUFFICIENT_MEMORY
    }

    private final State state;

    private LocalAiAvailability(@NonNull State state) {
        this.state = Objects.requireNonNull(state, "state");
    }

    @NonNull
    public static LocalAiAvailability ready() {
        return new LocalAiAvailability(State.READY);
    }

    @NonNull
    public static LocalAiAvailability of(@NonNull State state) {
        if (state == State.READY) {
            return ready();
        }
        return new LocalAiAvailability(state);
    }

    @NonNull
    public State getState() {
        return state;
    }

    public boolean isReady() {
        return state == State.READY;
    }

    /**
     * Structured, prompt-free error for non-ready states; throws when ready
     * (callers must not report errors for a serving provider).
     */
    @NonNull
    public AiError toAiError() {
        if (isReady()) {
            throw new IllegalStateException("cannot convert a READY availability into an error");
        }
        return AiError.of(AiErrorCode.PROVIDER_UNAVAILABLE, messageFor(state));
    }

    @NonNull
    @Override
    public String toString() {
        return "LocalAiAvailability{state=" + state + "}";
    }

    @NonNull
    private static String messageFor(@NonNull State state) {
        switch (state) {
            case SHUT_DOWN:
                return "The local AI provider has been shut down";
            case RUNTIME_UNSUPPORTED:
                return "The on-device AI runtime is not supported on this device";
            case MODEL_INCOMPATIBLE:
                return "The configured model is not compatible with the on-device runtime";
            case MODEL_MISSING:
                return "The configured model file is missing or has an unexpected size";
            case INSUFFICIENT_MEMORY:
                return "The device does not have enough free memory for the configured model";
            case READY:
            default:
                throw new IllegalStateException("unexpected state " + state);
        }
    }
}

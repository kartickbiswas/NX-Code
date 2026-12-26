package com.nexbytex.nxcode.ai.credentials;

/**
 * A credential could not be stored or read securely. Messages are static and
 * never contain the credential value.
 */
public final class AiCredentialException extends Exception {

    public enum Reason {
        /** Android Keystore or the cipher rejected the operation. */
        STORAGE_UNAVAILABLE,
        /** The stored value could not be decrypted (for example after a key reset). */
        UNREADABLE,
        /** The provider id or credential value was invalid. */
        INVALID
    }

    private final Reason reason;

    public AiCredentialException(Reason reason, String message) {
        super(message);
        this.reason = reason;
    }

    public AiCredentialException(Reason reason, String message, Throwable cause) {
        super(message, cause);
        this.reason = reason;
    }

    public Reason getReason() {
        return reason;
    }
}

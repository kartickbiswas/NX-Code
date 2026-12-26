package com.nexbytex.nxcode.ai.context;

import androidx.annotation.NonNull;

import java.util.Locale;

/**
 * File-name policy for workspace context: files that obviously hold secrets are
 * refused before any storage call happens. This is a defence-in-depth layer,
 * not a substitute for redaction — {@link SecretRedactor} still runs over every
 * included byte.
 */
public final class SensitiveFileNames {

    private static final String[] EXACT_NAMES = {
            ".env",
            "credentials",
            "credentials.json",
            "service-account.json",
            "id_rsa",
            "id_dsa",
            "id_ed25519",
            "id_ecdsa",
    };

    private static final String[] SENSITIVE_SUFFIXES = {
            ".pem",
            ".key",
            ".p12",
            ".pfx",
            ".jks",
            ".keystore",
            ".ppk",
            ".kdbx",
            ".asc",
            ".gpg",
    };

    private SensitiveFileNames() {
    }

    /** True when this file name obviously denotes secret material. */
    public static boolean isSensitive(@NonNull String fileName) {
        String name = fileName.trim().toLowerCase(Locale.US);
        if (name.isEmpty()) {
            return false;
        }
        // .env, .env.local, .env.production …
        if (name.startsWith(".env")) {
            return true;
        }
        for (String exact : EXACT_NAMES) {
            if (name.equals(exact)) {
                return true;
            }
        }
        for (String suffix : SENSITIVE_SUFFIXES) {
            if (name.endsWith(suffix)) {
                return true;
            }
        }
        return false;
    }
}

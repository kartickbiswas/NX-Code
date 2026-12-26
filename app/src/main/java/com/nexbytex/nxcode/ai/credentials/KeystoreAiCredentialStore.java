package com.nexbytex.nxcode.ai.credentials;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.nexbytex.nxcode.ai.AiSecret;

import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.util.Arrays;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/**
 * Stores provider API keys encrypted with an AES/GCM key held by the Android
 * Keystore. Ciphertext and IV are the only values written to preferences; the
 * key material never leaves the Keystore.
 *
 * <p>Failure is explicit and non-destructive: an unreadable entry is reported
 * as absent ({{@link #get}} returns {@code null}) so providers become
 * unavailable instead of running with a corrupt credential. Nothing here logs
 * or includes a credential value in an exception.</p>
 */
public final class KeystoreAiCredentialStore implements AiCredentialStore {

    private static final String KEYSTORE = "AndroidKeyStore";
    private static final String KEY_ALIAS = "nx_ai_credential_key";
    private static final String PREFS = "nx_ai_credentials";
    private static final String TRANSFORMATION = "AES/GCM/NoPadding";
    private static final int GCM_TAG_BITS = 128;
    private static final int IV_BYTES = 12;
    private static final int MAX_SECRET_CHARS = 4096;

    private final SharedPreferences prefs;

    public KeystoreAiCredentialStore(@NonNull Context context) {
        this.prefs = context.getApplicationContext()
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    @Nullable
    @Override
    public synchronized AiSecret get(@NonNull String providerId) {
        String key = keyFor(providerId);
        String encoded = prefs.getString(key, null);
        if (encoded == null) {
            return null;
        }
        try {
            byte[] combined = Base64.decode(encoded, Base64.NO_WRAP);
            if (combined.length <= IV_BYTES) {
                return null;
            }
            byte[] iv = Arrays.copyOfRange(combined, 0, IV_BYTES);
            byte[] ciphertext = Arrays.copyOfRange(combined, IV_BYTES, combined.length);
            // Reading never creates a key: after Keystore invalidation the stored
            // blob is simply unreadable instead of being "rescued" with a new key.
            SecretKey secretKey = loadKey();
            if (secretKey == null) {
                return null;
            }
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.DECRYPT_MODE, secretKey,
                    new GCMParameterSpec(GCM_TAG_BITS, iv));
            byte[] plain = cipher.doFinal(ciphertext);
            try {
                return new AiSecret(new String(plain, StandardCharsets.UTF_8));
            } finally {
                Arrays.fill(plain, (byte) 0);
            }
        } catch (Exception unreadable) {
            // Do not delete the entry: a transient Keystore problem must not
            // destroy a credential the user may still be able to recover.
            return null;
        }
    }

    @Override
    public synchronized boolean has(@NonNull String providerId) {
        return get(providerId) != null;
    }

    @Override
    public synchronized void save(@NonNull String providerId, @NonNull String secret)
            throws AiCredentialException {
        String key = keyFor(providerId);
        if (secret.trim().isEmpty() || secret.length() > MAX_SECRET_CHARS) {
            throw new AiCredentialException(AiCredentialException.Reason.INVALID,
                    "The API key is not valid");
        }
        try {
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            // AndroidKeystore keys require randomized encryption: let the cipher
            // generate the IV and store the one it actually used. Supplying our own
            // IV is rejected with "Caller-provided IV not permitted".
            cipher.init(Cipher.ENCRYPT_MODE, loadOrCreateKey());
            byte[] iv = cipher.getIV();
            if (iv == null || iv.length != IV_BYTES) {
                throw new IllegalStateException("unexpected IV length");
            }
            byte[] ciphertext = cipher.doFinal(secret.getBytes(StandardCharsets.UTF_8));
            byte[] combined = new byte[iv.length + ciphertext.length];
            System.arraycopy(iv, 0, combined, 0, iv.length);
            System.arraycopy(ciphertext, 0, combined, iv.length, ciphertext.length);
            String encoded = Base64.encodeToString(combined, Base64.NO_WRAP);
            if (!prefs.edit().putString(key, encoded).commit()) {
                throw new AiCredentialException(
                        AiCredentialException.Reason.STORAGE_UNAVAILABLE,
                        "The API key could not be stored securely on this device");
            }
        } catch (AiCredentialException explicit) {
            throw explicit;
        } catch (Exception failure) {
            throw new AiCredentialException(
                    AiCredentialException.Reason.STORAGE_UNAVAILABLE,
                    "The API key could not be stored securely on this device", failure);
        }
    }

    // Removal must be durable before returning: a key that is gone in memory
    // but still on disk could survive a crash right after the user revoked it.
    @SuppressLint("ApplySharedPref")
    @Override
    public synchronized void clear(@NonNull String providerId) {
        prefs.edit().remove(keyFor(providerId)).commit();
    }

    @NonNull
    private static String keyFor(@NonNull String providerId) {
        String value = providerId.trim();
        if (value.isEmpty() || value.length() > 64) {
            throw new IllegalArgumentException("invalid provider id");
        }
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            boolean allowed = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z')
                    || (c >= '0' && c <= '9') || c == '.' || c == '_' || c == '-';
            if (!allowed) {
                throw new IllegalArgumentException("invalid provider id");
            }
        }
        return "key." + value;
    }

    /** Returns the Keystore key, or {@code null} when it no longer exists. */
    @Nullable
    private static SecretKey loadKey() throws Exception {
        KeyStore keyStore = KeyStore.getInstance(KEYSTORE);
        keyStore.load(null);
        java.security.Key existing = keyStore.getKey(KEY_ALIAS, null);
        return existing instanceof SecretKey ? (SecretKey) existing : null;
    }

    /** Used only when encrypting: without a key no new ciphertext can be produced. */
    @NonNull
    private static SecretKey loadOrCreateKey() throws Exception {
        SecretKey existing = loadKey();
        if (existing != null) {
            return existing;
        }
        KeyGenerator generator = KeyGenerator.getInstance(
                KeyProperties.KEY_ALGORITHM_AES, KEYSTORE);
        generator.init(new KeyGenParameterSpec.Builder(KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build());
        return generator.generateKey();
    }
}

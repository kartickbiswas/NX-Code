package com.nexbytex.nxcode;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.nexbytex.nxcode.ai.AiSecret;
import com.nexbytex.nxcode.ai.credentials.AiCredentialException;
import com.nexbytex.nxcode.ai.credentials.KeystoreAiCredentialStore;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

/**
 * Exercises the production Keystore-backed credential store on device with
 * fake credentials only. Preferences are redirected to a per-test file so no
 * real provider key is read, replaced or removed. The Android Keystore key
 * alias is deliberately the production one: creating/using it is harmless and
 * avoids introducing a second key-management path that only tests exercise.
 */
@RunWith(AndroidJUnit4.class)
public class CredentialStorageAndroidTest {

    private static final String OPENAI = "openai";
    private static final String GEMINI = "gemini";
    private static final String OPENAI_SECRET = "fake-openai-key-not-a-real-credential-123";
    private static final String GEMINI_SECRET = "fake-gemini-key-not-a-real-credential-456";

    private SharedPreferences prefs;
    private DelegatingPreferences controllable;
    private KeystoreAiCredentialStore store;

    private RedirectedContext controlledContext;

    @Before
    public void setUp() {
        Context app = ApplicationProvider.getApplicationContext();
        prefs = app.getSharedPreferences(
                "nx_ai_credentials_test_" + UUID.randomUUID(), Context.MODE_PRIVATE);
        controllable = new DelegatingPreferences(prefs);
        controlledContext = new RedirectedContext(app, controllable);
        store = new KeystoreAiCredentialStore(controlledContext);
    }

    @After
    public void tearDown() {
        // Only the per-test preferences file is cleared; production credentials
        // and the Keystore key are untouched.
        prefs.edit().clear().commit();
    }

    @Test
    public void openAiKeySavesAndReadsBack() throws Exception {
        store.save(OPENAI, OPENAI_SECRET);

        AiSecret read = store.get(OPENAI);
        assertNotNull(read);
        assertEquals(OPENAI_SECRET, read.expose());
        assertTrue(store.has(OPENAI));
    }

    @Test
    public void geminiKeySavesAndReadsBack() throws Exception {
        store.save(GEMINI, GEMINI_SECRET);

        AiSecret read = store.get(GEMINI);
        assertNotNull(read);
        assertEquals(GEMINI_SECRET, read.expose());
        assertTrue(store.has(GEMINI));
    }

    @Test
    public void providersAreIsolated() throws Exception {
        store.save(OPENAI, OPENAI_SECRET);
        store.save(GEMINI, GEMINI_SECRET);

        assertEquals(OPENAI_SECRET, store.get(OPENAI).expose());
        assertEquals(GEMINI_SECRET, store.get(GEMINI).expose());

        store.clear(OPENAI);

        assertNull(store.get(OPENAI));
        assertFalse(store.has(OPENAI));
        assertNotNull(store.get(GEMINI));
        assertEquals(GEMINI_SECRET, store.get(GEMINI).expose());
    }

    @Test
    public void ciphertextIsEncryptedAtRest() throws Exception {
        store.save(OPENAI, OPENAI_SECRET);

        String encoded = prefs.getString("key." + OPENAI, null);
        assertNotNull(encoded);
        assertNotEquals(OPENAI_SECRET, encoded);
        assertFalse(encoded.contains(OPENAI_SECRET));

        byte[] combined = android.util.Base64.decode(encoded, android.util.Base64.NO_WRAP);
        // 12-byte IV + ciphertext + 16-byte GCM tag; plaintext is never stored raw.
        assertEquals(12 + OPENAI_SECRET.getBytes(StandardCharsets.UTF_8).length + 16,
                combined.length);
        String decoded = new String(combined, StandardCharsets.UTF_8);
        assertFalse(decoded.contains(OPENAI_SECRET));
    }

    @Test
    public void persistedValueIsReadableByANewStoreInstance() throws Exception {
        store.save(GEMINI, GEMINI_SECRET);

        KeystoreAiCredentialStore restarted =
                new KeystoreAiCredentialStore(controlledContext);

        AiSecret read = restarted.get(GEMINI);
        assertNotNull(read);
        assertEquals(GEMINI_SECRET, read.expose());
    }

    @Test
    public void failedFirstSaveLeavesProviderUnconfigured() {
        controllable.failCommits = true;

        try {
            store.save(OPENAI, OPENAI_SECRET);
            fail("save() must fail when the value cannot be persisted");
        } catch (AiCredentialException expected) {
            assertEquals(AiCredentialException.Reason.STORAGE_UNAVAILABLE,
                    expected.getReason());
            assertMessageDoesNotLeak(expected, OPENAI_SECRET);
        }

        assertNull(store.get(OPENAI));
        assertFalse(store.has(OPENAI));
    }

    @Test
    public void failedReplacementPreservesPreviousCredential() throws Exception {
        store.save(OPENAI, OPENAI_SECRET);

        controllable.failCommits = true;
        try {
            store.save(OPENAI, "fake-replacement-key-should-not-persist");
            fail("save() must fail when the value cannot be persisted");
        } catch (AiCredentialException expected) {
            assertEquals(AiCredentialException.Reason.STORAGE_UNAVAILABLE,
                    expected.getReason());
        } finally {
            controllable.failCommits = false;
        }

        AiSecret read = store.get(OPENAI);
        assertNotNull(read);
        assertEquals(OPENAI_SECRET, read.expose());
    }

    @Test
    public void tamperedCiphertextIsUnreadableAndNotDeleted() throws Exception {
        store.save(GEMINI, GEMINI_SECRET);
        String encoded = prefs.getString("key." + GEMINI, null);
        assertNotNull(encoded);

        byte[] bytes = android.util.Base64.decode(encoded, android.util.Base64.NO_WRAP);
        bytes[bytes.length - 1] ^= 0x5A;
        prefs.edit().putString("key." + GEMINI,
                android.util.Base64.encodeToString(bytes, android.util.Base64.NO_WRAP)).commit();

        assertNull(store.get(GEMINI));
        assertFalse(store.has(GEMINI));
        // A transient failure must not destroy the stored blob.
        assertNotNull(prefs.getString("key." + GEMINI, null));
    }

    @Test
    public void missingCredentialReturnsNull() {
        assertNull(store.get(OPENAI));
        assertFalse(store.has(OPENAI));
    }

    @Test
    public void invalidInputsAreRejectedWithoutPersisting() {
        try {
            store.save(OPENAI, "   ");
            fail("blank keys must be rejected");
        } catch (AiCredentialException expected) {
            assertEquals(AiCredentialException.Reason.INVALID, expected.getReason());
        }

        StringBuilder oversized = new StringBuilder();
        for (int i = 0; i < 4097; i++) {
            oversized.append('x');
        }
        try {
            store.save(OPENAI, oversized.toString());
            fail("oversized keys must be rejected");
        } catch (AiCredentialException expected) {
            assertEquals(AiCredentialException.Reason.INVALID, expected.getReason());
        }

        assertFalse(store.has(OPENAI));
    }

    @Test
    public void invalidProviderIdIsRejected() throws Exception {
        try {
            store.save("bad id!", "fake-key");
            fail("provider ids with unsupported characters must be rejected");
        } catch (IllegalArgumentException expected) {
            assertMessageDoesNotLeak(expected, "fake-key");
        }
    }

    @Test
    public void secretToStringIsRedacted() {
        AiSecret secret = new AiSecret(OPENAI_SECRET);
        assertEquals("[redacted]", secret.toString());
        assertFalse(secret.toString().contains(OPENAI_SECRET));
    }

    private static void assertMessageDoesNotLeak(Throwable throwable, String secret) {
        Throwable current = throwable;
        while (current != null) {
            String message = current.getMessage();
            if (message != null) {
                assertFalse("exception message must not contain the credential",
                        message.contains(secret));
            }
            current = current.getCause();
        }
    }

    /**
     * Routes {@link Context#getApplicationContext()} and preferences to a test
     * file. The base context is still used for everything else.
     */
    private static final class RedirectedContext extends android.content.ContextWrapper {

        private final DelegatingPreferences preferences;

        RedirectedContext(@NonNull Context base, @NonNull DelegatingPreferences preferences) {
            super(base);
            this.preferences = preferences;
        }

        @NonNull
        @Override
        public Context getApplicationContext() {
            return this;
        }

        @NonNull
        @Override
        public SharedPreferences getSharedPreferences(@Nullable String name, int mode) {
            return preferences;
        }
    }

    /** Delegates to real preferences and can simulate a failed commit. */
    private static final class DelegatingPreferences implements SharedPreferences {

        private final SharedPreferences delegate;
        boolean failCommits;

        DelegatingPreferences(@NonNull SharedPreferences delegate) {
            this.delegate = delegate;
        }

        @Override
        public java.util.Map<String, ?> getAll() {
            return delegate.getAll();
        }

        @Nullable
        @Override
        public String getString(String key, @Nullable String defValue) {
            return delegate.getString(key, defValue);
        }

        @Nullable
        @Override
        public java.util.Set<String> getStringSet(String key,
                @Nullable java.util.Set<String> defValues) {
            return delegate.getStringSet(key, defValues);
        }

        @Override
        public int getInt(String key, int defValue) {
            return delegate.getInt(key, defValue);
        }

        @Override
        public long getLong(String key, long defValue) {
            return delegate.getLong(key, defValue);
        }

        @Override
        public float getFloat(String key, float defValue) {
            return delegate.getFloat(key, defValue);
        }

        @Override
        public boolean getBoolean(String key, boolean defValue) {
            return delegate.getBoolean(key, defValue);
        }

        @Override
        public boolean contains(String key) {
            return delegate.contains(key);
        }

        @NonNull
        @Override
        public Editor edit() {
            final Editor editor = delegate.edit();
            return new Editor() {
                @NonNull
                @Override
                public Editor putString(String key, @Nullable String value) {
                    editor.putString(key, value);
                    return this;
                }

                @NonNull
                @Override
                public Editor putStringSet(String key, @Nullable java.util.Set<String> values) {
                    editor.putStringSet(key, values);
                    return this;
                }

                @NonNull
                @Override
                public Editor putInt(String key, int value) {
                    editor.putInt(key, value);
                    return this;
                }

                @NonNull
                @Override
                public Editor putLong(String key, long value) {
                    editor.putLong(key, value);
                    return this;
                }

                @NonNull
                @Override
                public Editor putFloat(String key, float value) {
                    editor.putFloat(key, value);
                    return this;
                }

                @NonNull
                @Override
                public Editor putBoolean(String key, boolean value) {
                    editor.putBoolean(key, value);
                    return this;
                }

                @NonNull
                @Override
                public Editor remove(String key) {
                    editor.remove(key);
                    return this;
                }

                @NonNull
                @Override
                public Editor clear() {
                    editor.clear();
                    return this;
                }

                @Override
                public boolean commit() {
                    return !failCommits && editor.commit();
                }

                @Override
                public void apply() {
                    if (!failCommits) {
                        editor.apply();
                    }
                }
            };
        }

        @Override
        public void registerOnSharedPreferenceChangeListener(
                OnSharedPreferenceChangeListener listener) {
            delegate.registerOnSharedPreferenceChangeListener(listener);
        }

        @Override
        public void unregisterOnSharedPreferenceChangeListener(
                OnSharedPreferenceChangeListener listener) {
            delegate.unregisterOnSharedPreferenceChangeListener(listener);
        }
    }
}

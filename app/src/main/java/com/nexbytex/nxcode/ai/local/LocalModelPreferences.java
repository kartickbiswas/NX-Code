package com.nexbytex.nxcode.ai.local;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * Persists the metadata of the single explicitly imported on-device model.
 *
 * <p>Only descriptor metadata lives here — never model bytes, paths outside the
 * app's private model directory, prompts or credentials. A stored record that
 * no longer validates is treated as "no model" instead of failing startup;
 * the file itself is left untouched for the user to re-import.</p>
 */
public final class LocalModelPreferences {

    private static final String PREFS_NAME = "nx_local_model_prefs";

    private static final String KEY_ID = "model_id";
    private static final String KEY_DISPLAY_NAME = "display_name";
    private static final String KEY_FILE_NAME = "file_name";
    private static final String KEY_FORMAT = "format";
    private static final String KEY_SHA256 = "sha256";
    private static final String KEY_SIZE_BYTES = "size_bytes";
    private static final String KEY_ESTIMATED_MEMORY_BYTES = "estimated_memory_bytes";

    /** Minimal key/value abstraction, injectable for deterministic tests. */
    public interface Store {
        @Nullable
        String read(@NonNull String key);

        /** Replaces the complete stored snapshot with {@code values}. */
        void writeAll(@NonNull Map<String, String> values);

        /** Removes every stored value. */
        void clear();
    }

    private final Store store;

    public LocalModelPreferences(@NonNull Store store) {
        this.store = Objects.requireNonNull(store, "store");
    }

    /** Backed by a dedicated preferences file; writes are synchronous. */
    @NonNull
    public static LocalModelPreferences persistent(@NonNull Context context) {
        SharedPreferences prefs = context.getApplicationContext()
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        return new LocalModelPreferences(new Store() {
            @Nullable
            @Override
            public String read(@NonNull String key) {
                try {
                    return prefs.getString(key, null);
                } catch (ClassCastException unexpectedType) {
                    return null;
                }
            }

            @Override
            public void writeAll(@NonNull Map<String, String> values) {
                SharedPreferences.Editor editor = prefs.edit().clear();
                for (Map.Entry<String, String> entry : values.entrySet()) {
                    editor.putString(entry.getKey(), entry.getValue());
                }
                // The model file is already on disk; commit so a process kill
                // cannot leave a model installed without its metadata.
                editor.commit();
            }

            @Override
            public void clear() {
                prefs.edit().clear().commit();
            }
        });
    }

    /** In-memory store for tests. */
    @NonNull
    public static LocalModelPreferences inMemory(@NonNull Map<String, String> backing) {
        return new LocalModelPreferences(new Store() {
            @Nullable
            @Override
            public String read(@NonNull String key) {
                return backing.get(key);
            }

            @Override
            public void writeAll(@NonNull Map<String, String> values) {
                backing.clear();
                backing.putAll(values);
            }

            @Override
            public void clear() {
                backing.clear();
            }
        });
    }

    /** The stored descriptor, or {@code null} when none was imported or it is invalid. */
    @Nullable
    public LocalModelDescriptor load() {
        String id = store.read(KEY_ID);
        String displayName = store.read(KEY_DISPLAY_NAME);
        String fileName = store.read(KEY_FILE_NAME);
        String format = store.read(KEY_FORMAT);
        if (isBlank(id) || isBlank(displayName) || isBlank(fileName) || isBlank(format)) {
            return null;
        }
        try {
            return LocalModelDescriptor.builder(id, displayName, fileName, format)
                    .sha256(store.read(KEY_SHA256))
                    .sizeBytes(parseLong(store.read(KEY_SIZE_BYTES)))
                    .estimatedMemoryBytes(parseLong(store.read(KEY_ESTIMATED_MEMORY_BYTES)))
                    .build();
        } catch (RuntimeException invalid) {
            // Hand-edited or half-written metadata: treat as not installed.
            return null;
        }
    }

    public void save(@NonNull LocalModelDescriptor descriptor) {
        Map<String, String> values = new LinkedHashMap<>();
        values.put(KEY_ID, descriptor.getId());
        values.put(KEY_DISPLAY_NAME, descriptor.getDisplayName());
        values.put(KEY_FILE_NAME, descriptor.getFileName());
        values.put(KEY_FORMAT, descriptor.getFormat().toLowerCase(Locale.ROOT));
        if (descriptor.getExpectedSha256() != null) {
            values.put(KEY_SHA256, descriptor.getExpectedSha256());
        }
        if (descriptor.getExpectedSizeBytes() != null) {
            values.put(KEY_SIZE_BYTES, String.valueOf(descriptor.getExpectedSizeBytes()));
        }
        if (descriptor.getEstimatedMemoryBytes() != null) {
            values.put(KEY_ESTIMATED_MEMORY_BYTES,
                    String.valueOf(descriptor.getEstimatedMemoryBytes()));
        }
        store.writeAll(values);
    }

    public void clear() {
        store.clear();
    }

    @Nullable
    private static Long parseLong(@Nullable String raw) {
        if (isBlank(raw)) {
            return null;
        }
        try {
            long value = Long.parseLong(raw.trim());
            return value > 0 ? value : null;
        } catch (NumberFormatException invalid) {
            return null;
        }
    }

    private static boolean isBlank(@Nullable String value) {
        return value == null || value.trim().isEmpty();
    }
}

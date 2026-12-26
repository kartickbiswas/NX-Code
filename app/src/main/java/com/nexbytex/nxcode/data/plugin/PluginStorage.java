package com.nexbytex.nxcode.data.plugin;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.nexbytex.nxcode.data.model.PluginRecord;
import com.nexbytex.nxcode.data.model.PluginType;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Safe storage for plugin metadata and plugin packages.
 *
 * <p>Metadata is persisted as a single JSON document through a pluggable
 * {@link MetadataStore} (SharedPreferences in production, in-memory in JVM tests).
 * Packages live under an app-private {@code packageRoot} directory named by plugin id;
 * ids are validated against the manifest id rules and re-checked with a canonical-path
 * containment test, so a malicious id can never escape the package root.
 *
 * <p>A corrupted metadata document recovers as an empty registry (built-ins are re-seeded
 * by {@link PluginManager#init()}); individual malformed records are skipped rather than
 * discarding the rest.
 */
public final class PluginStorage {

    private static final String PACKAGE_FILE = "plugin.json";
    private static final String TEMP_FILE = "plugin.json.tmp";

    /** Pluggable persistence for the serialized registry document. */
    public interface MetadataStore {
        @Nullable
        String loadMetadata();

        void saveMetadata(@NonNull String data);
    }

    private final MetadataStore metadataStore;
    private final File packageRoot;
    private final ManifestValidator validator = new ManifestValidator();

    public PluginStorage(@NonNull MetadataStore metadataStore, @NonNull File packageRoot) {
        this.metadataStore = metadataStore;
        this.packageRoot = packageRoot;
    }

    // ---------------------------------------------------------------- metadata

    @NonNull
    public List<PluginRecord> loadRecords() {
        String data = metadataStore.loadMetadata();
        if (data == null || data.trim().isEmpty()) {
            return new ArrayList<>();
        }
        return decodeRecords(data);
    }

    public void saveRecords(@NonNull List<PluginRecord> records) {
        metadataStore.saveMetadata(encodeRecords(records));
    }

    // ---------------------------------------------------------------- packages

    /**
     * Writes a package atomically: the manifest is first written and fsynced to a temp
     * file in the plugin's own directory, read back, then moved over {@code plugin.json}.
     * A failed install therefore leaves at most a temp file, which is cleaned up, and
     * never a truncated or half-written package. An existing package stays untouched
     * unless the replacement (and its read-back check) succeeds.
     */
    @NonNull
    public PluginResult<Void> writePackage(@NonNull String pluginId, @NonNull String manifestJson) {
        File dir = dirFor(pluginId);
        if (dir == null) {
            return PluginResult.error(PluginError.INVALID_ID, "unsafe package id: " + pluginId);
        }
        byte[] bytes = manifestJson.getBytes(StandardCharsets.UTF_8);
        if (bytes.length > PluginPackageReader.MAX_PACKAGE_BYTES) {
            return PluginResult.error(PluginError.INVALID_PACKAGE,
                    "package exceeds " + PluginPackageReader.MAX_PACKAGE_BYTES + " bytes");
        }
        boolean dirCreated = false;
        if (!dir.isDirectory()) {
            if (!dir.mkdirs()) {
                return PluginResult.error(PluginError.STORAGE_FAILED,
                        "could not create package directory for " + pluginId);
            }
            dirCreated = true;
        }
        File target = new File(dir, PACKAGE_FILE);
        File temp = new File(dir, TEMP_FILE);
        byte[] previous = readPrevious(target);
        boolean hadPrevious = target.isFile();
        try {
            if (temp.exists() && !temp.delete()) {
                throw new IOException("could not clear stale temp file");
            }
            try (FileOutputStream out = new FileOutputStream(temp)) {
                out.write(bytes);
                out.flush();
                out.getFD().sync();
            }
            if (!Arrays.equals(bytes, readExact(temp, bytes.length))) {
                throw new IOException("package read-back mismatch for " + pluginId);
            }
            moveIntoPlace(temp, target);
            if (!Arrays.equals(bytes, readExact(target, bytes.length))) {
                throw new IOException("package verify-after-move failed for " + pluginId);
            }
            return PluginResult.ok(null);
        } catch (IOException | SecurityException e) {
            temp.delete();
            if (!hadPrevious) {
                target.delete();
                if (dirCreated) {
                    dir.delete();
                }
            } else if (previous != null) {
                restorePrevious(target, temp, previous);
            }
            return PluginResult.error(PluginError.STORAGE_FAILED,
                    "could not write package for " + pluginId + ": " + e.getMessage());
        }
    }

    /** Raw package manifest content, or null when absent/unreadable/oversized. */
    @Nullable
    public String readPackage(@NonNull String pluginId) {
        File file = packageFile(pluginId);
        if (file == null || !file.isFile()
                || file.length() > PluginPackageReader.MAX_PACKAGE_BYTES) {
            return null;
        }
        try (InputStream in = new FileInputStream(file)) {
            byte[] bytes = new byte[(int) file.length()];
            int read = 0;
            while (read < bytes.length) {
                int n = in.read(bytes, read, bytes.length - read);
                if (n < 0) {
                    break;
                }
                read += n;
            }
            return new String(bytes, 0, read, StandardCharsets.UTF_8);
        } catch (IOException | SecurityException e) {
            return null;
        }
    }

    /** Verifies the stored package still hashes to the recorded value. */
    public boolean verifyPackage(@NonNull String pluginId, @NonNull String expectedSha256) {
        String content = readPackage(pluginId);
        if (content == null) {
            return false;
        }
        return expectedSha256.equals(sha256(content));
    }

    /** Removes the package directory. Returns true when it is gone (or never existed). */
    public boolean deletePackage(@NonNull String pluginId) {
        File dir = dirFor(pluginId);
        if (dir == null) {
            return false;
        }
        if (!dir.exists()) {
            return true;
        }
        return deleteRecursively(dir);
    }

    public boolean hasPackage(@NonNull String pluginId) {
        File file = packageFile(pluginId);
        return file != null && file.isFile();
    }

    @NonNull
    public String sha256(@NonNull String content) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(content.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(hash.length * 2);
            for (byte b : hash) {
                hex.append(Character.forDigit((b >> 4) & 0xF, 16));
                hex.append(Character.forDigit(b & 0xF, 16));
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException e) {
            // SHA-256 is mandated on every Android/JVM platform.
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    // ---------------------------------------------------------------- helpers

    /** Resolves the package dir for a validated id, or null when the id is unsafe. */
    @Nullable
    private File dirFor(@NonNull String pluginId) {
        if (!validator.isValidId(pluginId)) {
            return null;
        }
        try {
            File dir = new File(packageRoot, pluginId);
            String rootPath = packageRoot.getCanonicalPath();
            String dirPath = dir.getCanonicalPath();
            if (!dirPath.startsWith(rootPath + File.separator)) {
                return null;
            }
            return dir;
        } catch (IOException | SecurityException e) {
            return null;
        }
    }

    @Nullable
    private File packageFile(@NonNull String pluginId) {
        File dir = dirFor(pluginId);
        return dir == null ? null : new File(dir, PACKAGE_FILE);
    }

    private boolean deleteRecursively(@NonNull File file) {
        try {
            if (file.isDirectory()) {
                File[] children = file.listFiles();
                if (children != null) {
                    for (File child : children) {
                        if (!deleteRecursively(child)) {
                            return false;
                        }
                    }
                }
            }
            return file.delete() || !file.exists();
        } catch (SecurityException e) {
            return false;
        }
    }

    @Nullable
    private static byte[] readPrevious(@NonNull File target) {
        if (!target.isFile() || target.length() > PluginPackageReader.MAX_PACKAGE_BYTES) {
            return null;
        }
        try {
            return readExact(target, (int) target.length());
        } catch (IOException | SecurityException e) {
            return null;
        }
    }

    private static void moveIntoPlace(@NonNull File temp, @NonNull File target)
            throws IOException {
        try {
            Files.move(temp.toPath(), target.toPath(),
                    StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(temp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private static void restorePrevious(@NonNull File target, @NonNull File temp,
                                        @NonNull byte[] previous) {
        try {
            temp.delete();
            try (FileOutputStream out = new FileOutputStream(temp)) {
                out.write(previous);
                out.flush();
                out.getFD().sync();
            }
            moveIntoPlace(temp, target);
        } catch (IOException | SecurityException e) {
            temp.delete();
        }
    }

    @NonNull
    private static byte[] readExact(@NonNull File file, int expectedLength) throws IOException {
        if (file.length() != expectedLength) {
            throw new IOException("unexpected package length");
        }
        byte[] data = new byte[expectedLength];
        try (InputStream in = new FileInputStream(file)) {
            int offset = 0;
            while (offset < expectedLength) {
                int n = in.read(data, offset, expectedLength - offset);
                if (n < 0) {
                    throw new IOException("package truncated");
                }
                offset += n;
            }
            if (in.read() != -1) {
                throw new IOException("package has trailing bytes");
            }
        }
        return data;
    }

    // ---------------------------------------------------------------- codec

    @NonNull
    static String encodeRecords(@NonNull List<PluginRecord> records) {
        JSONArray array = new JSONArray();
        for (PluginRecord record : records) {
            try {
                array.put(encodeRecord(record));
            } catch (JSONException e) {
                // A record with unserializable content must not break the whole document.
            }
        }
        try {
            return new JSONObject().put("version", 1).put("plugins", array).toString();
        } catch (JSONException e) {
            // Top-level object with scalar members cannot fail in practice.
            return "{\"version\":1,\"plugins\":" + array.toString() + "}";
        }
    }

    @NonNull
    static List<PluginRecord> decodeRecords(@NonNull String data) {
        List<PluginRecord> records = new ArrayList<>();
        try {
            JSONObject root = new JSONObject(data);
            JSONArray array = root.optJSONArray("plugins");
            if (array == null) {
                return records;
            }
            for (int i = 0; i < array.length(); i++) {
                JSONObject object = array.optJSONObject(i);
                if (object == null) {
                    continue;
                }
                PluginRecord record = decodeRecord(object);
                if (record != null) {
                    records.add(record);
                }
            }
        } catch (JSONException e) {
            // Corrupted metadata: recover as empty; built-ins are re-seeded on init.
            return new ArrayList<>();
        }
        return records;
    }

    @NonNull
    private static JSONObject encodeRecord(@NonNull PluginRecord record) throws JSONException {
        JSONObject object = new JSONObject();
        object.put("id", record.getId());
        object.put("name", record.getName());
        object.put("description", record.getDescription());
        object.put("version", record.getVersion());
        object.put("apiVersion", record.getApiVersion());
        object.put("type", record.getType().getManifestValue());
        object.put("entryPoint", record.getEntryPoint());
        object.put("declaredPermissions", stringArray(record.getDeclaredPermissions()));
        object.put("grantedPermissions", stringArray(record.getGrantedPermissions()));
        object.put("enabled", record.isEnabled());
        object.put("essential", record.isEssential());
        object.putOpt("error", record.getError());
        object.putOpt("packageHash", record.getPackageHash());
        object.put("installedAt", record.getInstalledAt());
        object.put("updatedAt", record.getUpdatedAt());
        return object;
    }

    @Nullable
    private static PluginRecord decodeRecord(@NonNull JSONObject object) {
        String id = object.optString("id", "");
        String version = object.optString("version", "");
        if (id.isEmpty() || version.isEmpty()) {
            return null;
        }
        PluginType type = PluginType.fromManifestValue(object.optString("type", "community"));
        if (type == null) {
            return null;
        }
        try {
            return new PluginRecord.Builder()
                    .id(id)
                    .name(object.optString("name", id))
                    .description(object.optString("description", ""))
                    .version(version)
                    .apiVersion(object.optInt("apiVersion", PluginApiVersion.CURRENT))
                    .type(type)
                    .entryPoint(object.optString("entryPoint", ""))
                    .declaredPermissions(stringList(object.optJSONArray("declaredPermissions")))
                    .grantedPermissions(stringList(object.optJSONArray("grantedPermissions")))
                    .enabled(object.optBoolean("enabled", false))
                    .essential(object.optBoolean("essential", false))
                    .error(object.isNull("error") ? null : object.optString("error", null))
                    .packageHash(object.isNull("packageHash")
                            ? null : object.optString("packageHash", null))
                    .installedAt(object.optLong("installedAt", 0L))
                    .updatedAt(object.optLong("updatedAt", 0L))
                    .build();
        } catch (RuntimeException e) {
            return null;
        }
    }

    @NonNull
    private static JSONArray stringArray(@NonNull List<String> values) {
        JSONArray array = new JSONArray();
        for (String value : values) {
            array.put(value);
        }
        return array;
    }

    @NonNull
    private static List<String> stringList(@Nullable JSONArray array) {
        List<String> values = new ArrayList<>();
        if (array == null) {
            return values;
        }
        for (int i = 0; i < array.length(); i++) {
            String value = array.optString(i, null);
            if (value != null) {
                values.add(value);
            }
        }
        return values;
    }
}

package com.nexbytex.nxcode.ai.local;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.nexbytex.nxcode.ai.AiProviderRegistry;

import java.io.File;
import java.io.InputStream;
import java.util.Locale;
import java.util.Objects;

/**
 * Owns the explicitly imported on-device model: its metadata, its file, the
 * {@link LocalAiProvider} instance and its registration in the app's provider
 * registry.
 *
 * <p>Only one model is installed at a time. Import is explicit (a caller
 * supplies an already-opened stream from the user's file picker); nothing is
 * bundled, downloaded, scanned or auto-loaded. The SHA-256 computed by the
 * store during import is pinned into the persisted descriptor, so later loads
 * detect tampering.</p>
 */
public final class LocalAiModelManager {

    /** The only model format the shipped runtime accepts. */
    public static final String MODEL_FORMAT = "litertlm";

    private static final String EXTENSION = "." + MODEL_FORMAT;
    private static final long IMPORT_HEADROOM_BYTES = 64L * 1024 * 1024;
    private static final int MAX_BASE_LENGTH = 100;
    private static final int MAX_ID_LENGTH = 64;
    private static final int MAX_DISPLAY_LENGTH = 80;

    /** Creates the runtime that owns one provider instance. */
    public interface RuntimeFactory {
        @NonNull
        LocalInferenceRuntime create();
    }

    private final LocalModelStore store;
    private final LocalModelPreferences preferences;
    private final AiProviderRegistry registry;
    private final LocalAiDeviceProfile deviceProfile;
    private final RuntimeFactory runtimeFactory;
    private final LocalAiMetricsSink metricsSink;

    private volatile LocalModelDescriptor model;
    private volatile LocalAiProvider provider;
    private volatile boolean shutDown;

    public LocalAiModelManager(@NonNull File modelDirectory,
                               @NonNull LocalModelPreferences preferences,
                               @NonNull AiProviderRegistry registry,
                               @NonNull LocalAiDeviceProfile deviceProfile,
                               @NonNull RuntimeFactory runtimeFactory) {
        this(modelDirectory, preferences, registry, deviceProfile, runtimeFactory,
                LocalAiMetricsSink.NOOP);
    }

    /**
     * @param metricsSink receives one numeric/enum record per executed local
     *                    request; injected by the app so this package stays
     *                    free of logging.
     */
    public LocalAiModelManager(@NonNull File modelDirectory,
                               @NonNull LocalModelPreferences preferences,
                               @NonNull AiProviderRegistry registry,
                               @NonNull LocalAiDeviceProfile deviceProfile,
                               @NonNull RuntimeFactory runtimeFactory,
                               @NonNull LocalAiMetricsSink metricsSink) {
        this.store = new LocalModelStore(
                Objects.requireNonNull(modelDirectory, "modelDirectory"));
        this.preferences = Objects.requireNonNull(preferences, "preferences");
        this.registry = Objects.requireNonNull(registry, "registry");
        this.deviceProfile = Objects.requireNonNull(deviceProfile, "deviceProfile");
        this.runtimeFactory = Objects.requireNonNull(runtimeFactory, "runtimeFactory");
        this.metricsSink = Objects.requireNonNull(metricsSink, "metricsSink");

        LocalModelDescriptor saved = preferences.load();
        if (saved != null) {
            install(saved);
        }
    }

    /** The installed model, or {@code null} when none has been imported. */
    @Nullable
    public LocalModelDescriptor getModel() {
        return model;
    }

    /** The registered provider, or {@code null} when no model is installed. */
    @Nullable
    public LocalAiProvider getProvider() {
        return provider;
    }

    public boolean hasModel() {
        return model != null;
    }

    /** Cheap local availability snapshot; missing when nothing is installed. */
    @NonNull
    public LocalAiAvailability availability() {
        LocalAiProvider current = provider;
        return current == null
                ? LocalAiAvailability.of(LocalAiAvailability.State.MODEL_MISSING)
                : current.getAvailability();
    }

    /**
     * Copies, verifies and installs a user-supplied model.
     *
     * <p>The caller keeps ownership of {@code source} and must close it. The
     * import runs synchronously and may hash a large file: call it off the main
     * thread.</p>
     *
     * @param sourceName        the document display name (used only to derive a
     *                          safe file name; the extension must be
     *                          {@code .litertlm})
     * @param reportedSizeBytes document size when known, {@code <= 0} otherwise
     */
    @NonNull
    public LocalModelDescriptor importModel(@NonNull InputStream source,
                                            @Nullable String sourceName,
                                            long reportedSizeBytes)
            throws LocalModelImportException {
        if (shutDown) {
            throw new LocalModelImportException(LocalModelImportException.Reason.UNAVAILABLE);
        }
        String base = baseName(sourceName);
        if (base == null) {
            throw new LocalModelImportException(
                    LocalModelImportException.Reason.UNSUPPORTED_FORMAT);
        }
        if (reportedSizeBytes == 0) {
            throw new LocalModelImportException(LocalModelImportException.Reason.EMPTY_FILE);
        }
        String fileName = safeFileName(base);
        LocalModelDescriptor draft = LocalModelDescriptor.builder(
                        safeId(fileName), displayName(base), fileName, MODEL_FORMAT)
                .build();

        LocalModelStore.ImportResult result;
        try {
            result = store.importModel(draft, source, IMPORT_HEADROOM_BYTES);
        } catch (LocalModelException failure) {
            throw new LocalModelImportException(
                    importReason(failure.getReason()), failure.getMessage(), failure.getCause());
        } catch (SecurityException denied) {
            throw new LocalModelImportException(
                    LocalModelImportException.Reason.READ_FAILED,
                    "The selected model file could not be read", denied);
        }
        if (result.getSizeBytes() <= 0) {
            // LocalModelStore treats an empty copy as a successful rename; an
            // empty file can never be loaded, so remove it instead of leaving it.
            store.delete(draft);
            throw new LocalModelImportException(LocalModelImportException.Reason.EMPTY_FILE);
        }
        if (!store.isPresent(pinnedDescriptor(draft, result))) {
            throw new LocalModelImportException(LocalModelImportException.Reason.CORRUPT);
        }

        // Pin the digest/size computed from the bytes actually imported, then
        // persist before installing so a crash cannot forget an installed file.
        LocalModelDescriptor installed = pinnedDescriptor(draft, result);
        preferences.save(installed);
        install(installed);
        return installed;
    }

    /** Unregisters and tears down the provider; idempotent. */
    public void shutdown() {
        LocalAiProvider current;
        synchronized (this) {
            if (shutDown) {
                return;
            }
            shutDown = true;
            current = provider;
            provider = null;
        }
        if (current != null) {
            registry.unregister(LocalAiProvider.ID);
            current.shutdown();
        }
    }

    // ---------------------------------------------------------------- internals

    private synchronized void install(@NonNull LocalModelDescriptor descriptor) {
        if (shutDown) {
            return;
        }
        LocalAiProvider previous = provider;
        LocalAiProvider next = new LocalAiProvider(
                runtimeFactory.create(), store, descriptor, deviceProfile, metricsSink);
        provider = next;
        model = descriptor;
        registry.unregister(LocalAiProvider.ID);
        registry.register(next);
        if (previous != null) {
            previous.shutdown();
        }
    }

    @NonNull
    private static LocalModelDescriptor pinnedDescriptor(
            @NonNull LocalModelDescriptor draft, @NonNull LocalModelStore.ImportResult result) {
        return LocalModelDescriptor.builder(draft.getId(), draft.getDisplayName(),
                        draft.getFileName(), draft.getFormat())
                .sha256(result.getSha256())
                .sizeBytes(result.getSizeBytes())
                .build();
    }

    /** Strips the supported extension; {@code null} for null/blank/wrong-extension names. */
    @Nullable
    static String baseName(@Nullable String sourceName) {
        if (sourceName == null) {
            return null;
        }
        String name = sourceName.trim();
        if (name.length() <= EXTENSION.length()
                || !name.toLowerCase(Locale.ROOT).endsWith(EXTENSION)) {
            return null;
        }
        String base = name.substring(0, name.length() - EXTENSION.length()).trim();
        return base.isEmpty() ? null : base;
    }

    /** Reduces an arbitrary display name to the store's strict file-name pattern. */
    @NonNull
    static String safeFileName(@NonNull String base) {
        StringBuilder out = new StringBuilder(Math.min(base.length(), MAX_BASE_LENGTH));
        boolean lastDash = false;
        for (int i = 0; i < base.length() && out.length() < MAX_BASE_LENGTH; i++) {
            char raw = base.charAt(i);
            boolean allowed = isAsciiLetterOrDigit(raw) || raw == '.' || raw == '_' || raw == '-';
            char mapped = allowed ? raw : '-';
            if (out.length() == 0) {
                if (!isAsciiLetterOrDigit(mapped)) {
                    continue; // the pattern requires an alphanumeric first character
                }
                out.append(mapped);
                lastDash = false;
                continue;
            }
            if (mapped == '-' && lastDash) {
                continue;
            }
            out.append(mapped);
            lastDash = mapped == '-';
        }
        if (out.length() == 0) {
            out.append("model");
        }
        return out + EXTENSION;
    }

    /** Derives a descriptor id from the sanitized file name. */
    @NonNull
    static String safeId(@NonNull String fileName) {
        String base = fileName.endsWith(EXTENSION)
                ? fileName.substring(0, fileName.length() - EXTENSION.length())
                : fileName;
        StringBuilder id = new StringBuilder(Math.min(base.length(), MAX_ID_LENGTH));
        for (int i = 0; i < base.length() && id.length() < MAX_ID_LENGTH; i++) {
            char raw = base.charAt(i);
            char mapped;
            if (isAsciiLetterOrDigit(raw) || raw == '.' || raw == '_' || raw == '-') {
                mapped = Character.toLowerCase(raw);
            } else {
                mapped = '-';
            }
            if (id.length() == 0 && !isAsciiLetterOrDigit(mapped)) {
                continue;
            }
            id.append(mapped);
        }
        while (id.length() > 0 && !isAsciiLetterOrDigit(id.charAt(id.length() - 1))) {
            id.setLength(id.length() - 1);
        }
        return id.length() == 0 ? "local-model" : id.toString();
    }

    @NonNull
    private static String displayName(@NonNull String base) {
        String trimmed = base.trim();
        if (trimmed.length() > MAX_DISPLAY_LENGTH) {
            trimmed = trimmed.substring(0, MAX_DISPLAY_LENGTH).trim();
        }
        return trimmed.isEmpty() ? "Local model" : trimmed;
    }

    @NonNull
    private static LocalModelImportException.Reason importReason(
            @NonNull LocalModelException.Reason reason) {
        switch (reason) {
            case CORRUPT:
                return LocalModelImportException.Reason.CORRUPT;
            case INCOMPATIBLE:
                return LocalModelImportException.Reason.UNSUPPORTED_FORMAT;
            case MISSING:
            case RUNTIME:
                return LocalModelImportException.Reason.READ_FAILED;
            case MEMORY:
            case STORAGE:
            default:
                return LocalModelImportException.Reason.STORAGE;
        }
    }

    private static boolean isAsciiLetterOrDigit(char value) {
        return (value >= 'a' && value <= 'z')
                || (value >= 'A' && value <= 'Z')
                || (value >= '0' && value <= '9');
    }
}

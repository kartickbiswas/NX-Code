package com.nexbytex.nxcode.ai.local;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Immutable, validated metadata describing one on-device model file.
 *
 * <p>A descriptor is the app's knowledge about a model the user imported
 * explicitly: identity, file name inside the model store, format token,
 * optional expected size and SHA-256 digest for integrity verification,
 * an estimated RAM requirement used for graceful low-memory gating, and
 * provenance fields (license, source URL) for documentation UIs.</p>
 *
 * <p>Model weights are never bundled with the APK and never downloaded
 * automatically; the descriptor only describes a file the user already
 * placed into storage through an explicit import flow.</p>
 */
public final class LocalModelDescriptor {

    private static final Pattern ID_PATTERN =
            Pattern.compile("[a-z0-9][a-z0-9._-]{0,63}");
    private static final Pattern FILE_NAME_PATTERN =
            Pattern.compile("[A-Za-z0-9][A-Za-z0-9._-]{0,127}");
    private static final Pattern FORMAT_PATTERN =
            Pattern.compile("[a-z0-9][a-z0-9._-]{0,31}");
    private static final Pattern SHA256_PATTERN =
            Pattern.compile("[0-9a-fA-F]{64}");

    private final String id;
    private final String displayName;
    private final String fileName;
    private final String format;
    @Nullable
    private final String expectedSha256;
    @Nullable
    private final Long expectedSizeBytes;
    @Nullable
    private final Long estimatedMemoryBytes;
    @Nullable
    private final String license;
    @Nullable
    private final String sourceUrl;

    private LocalModelDescriptor(Builder builder) {
        this.id = requireMatches(ID_PATTERN, builder.id, "id");
        if (builder.displayName == null || builder.displayName.trim().isEmpty()) {
            throw new IllegalArgumentException("displayName must not be blank");
        }
        this.displayName = builder.displayName;
        this.fileName = requireMatches(FILE_NAME_PATTERN, builder.fileName, "fileName");
        this.format = requireMatches(FORMAT_PATTERN, builder.format, "format");
        if (!fileName.toLowerCase(java.util.Locale.ROOT).endsWith("." + format)) {
            throw new IllegalArgumentException(
                    "fileName must end with the format extension \"." + format + "\"");
        }
        if (builder.expectedSha256 != null) {
            this.expectedSha256 = requireMatches(
                    SHA256_PATTERN, builder.expectedSha256, "expectedSha256").toLowerCase(java.util.Locale.ROOT);
        } else {
            this.expectedSha256 = null;
        }
        if (builder.expectedSizeBytes != null && builder.expectedSizeBytes <= 0) {
            throw new IllegalArgumentException("expectedSizeBytes must be positive");
        }
        this.expectedSizeBytes = builder.expectedSizeBytes;
        if (builder.estimatedMemoryBytes != null && builder.estimatedMemoryBytes <= 0) {
            throw new IllegalArgumentException("estimatedMemoryBytes must be positive");
        }
        this.estimatedMemoryBytes = builder.estimatedMemoryBytes;
        this.license = builder.license;
        if (builder.sourceUrl != null
                && !builder.sourceUrl.startsWith("https://")
                && !builder.sourceUrl.startsWith("http://")) {
            throw new IllegalArgumentException("sourceUrl must be an http(s) URL");
        }
        this.sourceUrl = builder.sourceUrl;
    }

    @NonNull
    public static Builder builder(@NonNull String id,
                                  @NonNull String displayName,
                                  @NonNull String fileName,
                                  @NonNull String format) {
        return new Builder(id, displayName, fileName, format);
    }

    @NonNull
    public String getId() {
        return id;
    }

    @NonNull
    public String getDisplayName() {
        return displayName;
    }

    /** File name inside the model store; never contains path separators. */
    @NonNull
    public String getFileName() {
        return fileName;
    }

    /** Format token accepted by the runtime adapter, e.g. {@code litertlm}. */
    @NonNull
    public String getFormat() {
        return format;
    }

    /** Expected SHA-256 (lowercase hex); {@code null} when not published. */
    @Nullable
    public String getExpectedSha256() {
        return expectedSha256;
    }

    /** Expected file size in bytes; {@code null} when unknown. */
    @Nullable
    public Long getExpectedSizeBytes() {
        return expectedSizeBytes;
    }

    /**
     * Rough RAM requirement estimate in bytes used for the low-memory
     * availability gate; {@code null} skips the size-based check.
     */
    @Nullable
    public Long getEstimatedMemoryBytes() {
        return estimatedMemoryBytes;
    }

    @Nullable
    public String getLicense() {
        return license;
    }

    @Nullable
    public String getSourceUrl() {
        return sourceUrl;
    }

    @NonNull
    @Override
    public String toString() {
        return "LocalModelDescriptor{id=" + id
                + ", fileName=" + fileName
                + ", format=" + format
                + ", expectedSizeBytes=" + expectedSizeBytes
                + ", integrityPinned=" + (expectedSha256 != null) + "}";
    }

    private static String requireMatches(Pattern pattern, String value, String field) {
        if (value == null || !pattern.matcher(value).matches()) {
            throw new IllegalArgumentException(field + " has an invalid format");
        }
        return value;
    }

    /** Fluent builder; required values are fixed at {@code builder(...)}. */
    public static final class Builder {

        private final String id;
        private final String displayName;
        private final String fileName;
        private final String format;
        @Nullable
        private String expectedSha256;
        @Nullable
        private Long expectedSizeBytes;
        @Nullable
        private Long estimatedMemoryBytes;
        @Nullable
        private String license;
        @Nullable
        private String sourceUrl;

        private Builder(String id, String displayName, String fileName, String format) {
            this.id = Objects.requireNonNull(id, "id");
            this.displayName = Objects.requireNonNull(displayName, "displayName");
            this.fileName = Objects.requireNonNull(fileName, "fileName");
            this.format = Objects.requireNonNull(format, "format");
        }

        @NonNull
        public Builder sha256(@Nullable String sha256) {
            this.expectedSha256 = sha256;
            return this;
        }

        @NonNull
        public Builder sizeBytes(@Nullable Long sizeBytes) {
            this.expectedSizeBytes = sizeBytes;
            return this;
        }

        @NonNull
        public Builder estimatedMemoryBytes(@Nullable Long estimatedMemoryBytes) {
            this.estimatedMemoryBytes = estimatedMemoryBytes;
            return this;
        }

        @NonNull
        public Builder license(@Nullable String license) {
            this.license = license;
            return this;
        }

        @NonNull
        public Builder sourceUrl(@Nullable String sourceUrl) {
            this.sourceUrl = sourceUrl;
            return this;
        }

        @NonNull
        public LocalModelDescriptor build() {
            return new LocalModelDescriptor(this);
        }
    }
}

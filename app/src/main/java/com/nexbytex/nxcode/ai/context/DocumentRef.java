package com.nexbytex.nxcode.ai.context;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/**
 * Metadata for one document returned by the system picker. It carries the
 * {@code content://} URI needed to read the bytes, but the URI is deliberately
 * excluded from {@link #toString()} so accidental logging cannot expose a
 * device path.
 */
public final class DocumentRef {

    private static final Set<String> IMAGE_EXTENSIONS = new HashSet<>(Arrays.asList(
            "png", "jpg", "jpeg", "gif", "webp", "bmp", "heic", "heif", "avif", "svg"));

    private final String uri;
    private final String displayName;
    @Nullable
    private final String mimeType;
    private final long sizeBytes;

    /**
     * @param uri         the picked document URI
     * @param displayName the provider's display name, or a URI-derived fallback
     * @param mimeType    provider MIME type, or {@code null} when unknown
     * @param sizeBytes   reported size, or a negative value when unknown
     */
    public DocumentRef(@NonNull String uri,
                       @NonNull String displayName,
                       @Nullable String mimeType,
                       long sizeBytes) {
        this.uri = uri;
        this.displayName = displayName;
        this.mimeType = mimeType;
        this.sizeBytes = sizeBytes;
    }

    @NonNull
    public String getUri() {
        return uri;
    }

    @NonNull
    public String getDisplayName() {
        return displayName;
    }

    @Nullable
    public String getMimeType() {
        return mimeType;
    }

    /** Reported size in bytes, or a negative value when the provider omitted it. */
    public long getSizeBytes() {
        return sizeBytes;
    }

    public boolean hasKnownSize() {
        return sizeBytes >= 0;
    }

    /** True when the file is an image; NX Code's request path is text-only. */
    public boolean isImage() {
        if (mimeType != null && mimeType.toLowerCase(Locale.ROOT).startsWith("image/")) {
            return true;
        }
        return IMAGE_EXTENSIONS.contains(extension());
    }

    /** True when the file is a PDF; this build has no PDF text extraction. */
    public boolean isPdf() {
        if (mimeType != null && "application/pdf".equalsIgnoreCase(mimeType.trim())) {
            return true;
        }
        return "pdf".equals(extension());
    }

    @NonNull
    private String extension() {
        String name = displayName.trim().toLowerCase(Locale.ROOT);
        int dot = name.lastIndexOf('.');
        return dot <= 0 || dot == name.length() - 1 ? "" : name.substring(dot + 1);
    }

    /** Summary only — the URI is intentionally omitted. */
    @NonNull
    @Override
    public String toString() {
        return "DocumentRef{name=" + displayName
                + ", mime=" + mimeType
                + ", size=" + sizeBytes + "}";
    }
}

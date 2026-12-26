package com.nexbytex.nxcode.ui.preview;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.nexbytex.nxcode.data.storage.WorkspaceStorage;

import java.io.UnsupportedEncodingException;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/**
 * Resolves a workspace-relative asset path to its bytes for the local preview origin.
 * All I/O goes through the storage abstraction (SAF/content URIs — never raw paths).
 *
 * <p>Security posture: paths must be safe relative paths — decoded once, then rejected
 * when any segment is empty, {@code .}, {@code ..}, or contains a separator after
 * decoding — so a crafted URL cannot climb above the preview's base directory. The
 * walk only reads: it never creates, moves or deletes anything.
 */
public final class PreviewAssetResolver {

    /** A file served to the preview: raw bytes plus the mime type derived from its name. */
    public static final class Asset {
        private final byte[] bytes;
        private final String mimeType;

        Asset(@NonNull byte[] bytes, @NonNull String mimeType) {
            this.bytes = bytes;
            this.mimeType = mimeType;
        }

        @NonNull
        public byte[] getBytes() {
            return bytes;
        }

        @NonNull
        public String getMimeType() {
            return mimeType;
        }

        /** Charset for the WebResourceResponse: UTF-8 for textual types, else empty. */
        @NonNull
        public String getEncoding() {
            return isTextMime(mimeType) ? "utf-8" : "";
        }
    }

    private final WorkspaceStorage storage;

    public PreviewAssetResolver(@NonNull WorkspaceStorage storage) {
        this.storage = storage;
    }

    /**
     * Reads the asset at {@code relativePath} under {@code baseTreeUri}, or null when
     * the path is unsafe, missing or unreadable.
     */
    @Nullable
    public Asset resolve(@NonNull String baseTreeUri, @Nullable String relativePath) {
        String[] segments = safeSegments(relativePath);
        if (segments == null || segments.length == 0) {
            return null;
        }
        String directory = walkDirectories(baseTreeUri, segments);
        if (directory == null) {
            return null;
        }
        String fileName = segments[segments.length - 1];
        byte[] bytes = storage.readFileBytes(directory, fileName);
        if (bytes == null) {
            return null;
        }
        return new Asset(bytes, mimeFor(fileName));
    }

    /** True when {@code relativePath} stays inside the preview's base directory. */
    public static boolean isSafeRelativePath(@Nullable String path) {
        return safeSegments(path) != null;
    }

    /**
     * Returns the first candidate that exists as a file under {@code baseTreeUri}, or
     * null when none do. Unsafe or blank candidates are skipped.
     */
    @Nullable
    public static String firstExistingPath(@NonNull WorkspaceStorage storage,
                                           @NonNull String baseTreeUri,
                                           @Nullable String... candidates) {
        PreviewAssetResolver resolver = new PreviewAssetResolver(storage);
        if (candidates == null) {
            return null;
        }
        for (String candidate : candidates) {
            if (candidate == null) {
                continue;
            }
            String trimmed = candidate.trim();
            String[] segments = safeSegments(trimmed);
            if (segments == null || segments.length == 0) {
                continue;
            }
            String directory = resolver.walkDirectories(baseTreeUri, segments);
            if (directory == null) {
                continue;
            }
            if (storage.fileExists(directory, segments[segments.length - 1])) {
                return trimmed;
            }
        }
        return null;
    }

    /**
     * Percent-decodes {@code path} and splits it into segments, or null when the path
     * must not be served. Decoding happens first so encoded traversal sequences such as
     * {@code %2e%2e} are caught by the same segment rules as literal ones.
     */
    @Nullable
    private static String[] safeSegments(@Nullable String path) {
        if (path == null) {
            return null;
        }
        String cleaned = path.trim();
        if (cleaned.isEmpty() || cleaned.startsWith("/") || cleaned.startsWith("\\")) {
            return null;
        }
        if (cleaned.indexOf(':') >= 0 || cleaned.indexOf('?') >= 0
                || cleaned.indexOf('#') >= 0 || cleaned.indexOf('\\') >= 0) {
            return null;
        }
        String[] raw = cleaned.split("/", -1);
        String[] segments = new String[raw.length];
        for (int i = 0; i < raw.length; i++) {
            String decoded;
            try {
                decoded = URLDecoder.decode(raw[i], StandardCharsets.UTF_8.name());
            } catch (UnsupportedEncodingException | IllegalArgumentException e) {
                return null;
            }
            if (decoded.isEmpty() || ".".equals(decoded) || "..".equals(decoded)) {
                return null;
            }
            // A decoded segment must not reintroduce a separator or scheme characters.
            if (decoded.indexOf('/') >= 0 || decoded.indexOf('\\') >= 0
                    || decoded.indexOf(':') >= 0) {
                return null;
            }
            segments[i] = decoded;
        }
        return segments;
    }

    /** Descends through directory segments; returns the containing directory or null. */
    @Nullable
    private String walkDirectories(@NonNull String baseTreeUri, @NonNull String[] segments) {
        String current = baseTreeUri;
        for (int i = 0; i < segments.length - 1; i++) {
            String child = storage.resolveChildDirectory(current, segments[i]);
            if (child == null) {
                return null;
            }
            current = child;
        }
        return current;
    }

    static boolean isTextMime(@NonNull String mimeType) {
        return mimeType.startsWith("text/")
                || "application/javascript".equals(mimeType)
                || "application/json".equals(mimeType)
                || "application/xml".equals(mimeType)
                || "image/svg+xml".equals(mimeType);
    }

    /** Mime type for a file name by extension; octet-stream when unknown. */
    @NonNull
    static String mimeFor(@NonNull String fileName) {
        int dot = fileName.lastIndexOf('.');
        String extension = dot < 0
                ? "" : fileName.substring(dot + 1).toLowerCase(Locale.US);
        switch (extension) {
            case "html":
            case "htm":
                return "text/html";
            case "css":
                return "text/css";
            case "js":
            case "mjs":
            case "cjs":
                return "application/javascript";
            case "json":
                return "application/json";
            case "txt":
            case "text":
                return "text/plain";
            case "xml":
                return "application/xml";
            case "svg":
                return "image/svg+xml";
            case "png":
                return "image/png";
            case "jpg":
            case "jpeg":
                return "image/jpeg";
            case "gif":
                return "image/gif";
            case "webp":
                return "image/webp";
            case "ico":
                return "image/x-icon";
            case "woff":
                return "font/woff";
            case "woff2":
                return "font/woff2";
            case "ttf":
                return "font/ttf";
            default:
                return "application/octet-stream";
        }
    }
}

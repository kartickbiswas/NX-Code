package com.nexbytex.nxcode.ui.preview;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * URL decisions for the preview WebView, kept as pure string logic so navigation
 * policy is JVM-testable without Android types.
 *
 * <p>The preview only ever reads from its single local origin
 * ({@code https://appassets.androidplatform.net/}, served by {@code WebViewAssetLoader}
 * from workspace files). Every other URL — external sites, {@code file://},
 * {@code content://}, {@code javascript:}, {@code data:} — is blocked rather than
 * silently followed, and subresource requests outside the local origin are denied
 * instead of reaching the network.
 */
public final class PreviewPolicy {

    /** Virtual host the local preview origin is served under. */
    public static final String ASSET_HOST = "appassets.androidplatform.net";

    /** Base URL of the local preview origin (includes the trailing slash). */
    public static final String BASE_URL = "https://" + ASSET_HOST + "/";

    private PreviewPolicy() {
    }

    /**
     * True only for URLs under the exact local origin. The trailing slash in
     * {@link #BASE_URL} keeps host-suffix lookalikes (for example
     * {@code appassets.androidplatform.net.evil.example}) out.
     */
    public static boolean isAllowedAssetUrl(@Nullable String url) {
        return url != null && url.startsWith(BASE_URL);
    }

    /** True when a top-level navigation to {@code url} must be refused. */
    public static boolean isBlockedNavigation(@Nullable String url) {
        return !isAllowedAssetUrl(url);
    }

    /** The initial URL to load for an entry file under the local origin. */
    @NonNull
    public static String assetUrl(@Nullable String entryPath) {
        String entry = entryPath == null ? "" : entryPath;
        return BASE_URL + entry;
    }
}

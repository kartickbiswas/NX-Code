package com.nexbytex.nxcode.ui.preview;

import android.webkit.WebResourceResponse;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.webkit.WebViewAssetLoader;

import com.nexbytex.nxcode.data.storage.WorkspaceStorage;

import java.io.ByteArrayInputStream;
import java.util.Collections;

/**
 * Serves workspace files to the preview WebView for the single local origin. Requests
 * are resolved against the preview's base directory through
 * {@link PreviewAssetResolver}; anything unsafe, missing or unreadable becomes an empty
 * 404 rather than a fall-through to the network.
 */
public final class PreviewAssetHandler implements WebViewAssetLoader.PathHandler {

    private final PreviewAssetResolver resolver;
    private final String baseTreeUri;

    public PreviewAssetHandler(@NonNull WorkspaceStorage storage, @NonNull String baseTreeUri) {
        this.resolver = new PreviewAssetResolver(storage);
        this.baseTreeUri = baseTreeUri;
    }

    @Nullable
    @Override
    public WebResourceResponse handle(@NonNull String path) {
        PreviewAssetResolver.Asset asset = resolver.resolve(baseTreeUri, path);
        if (asset == null) {
            return emptyResponse(404, "Not Found");
        }
        return new WebResourceResponse(
                asset.getMimeType(), asset.getEncoding(), new ByteArrayInputStream(asset.getBytes()));
    }

    /** Empty local response with a status code; used for misses and blocked requests. */
    @NonNull
    static WebResourceResponse emptyResponse(int statusCode, @NonNull String reasonPhrase) {
        return new WebResourceResponse("text/plain", "utf-8", statusCode, reasonPhrase,
                Collections.emptyMap(), new ByteArrayInputStream(new byte[0]));
    }
}

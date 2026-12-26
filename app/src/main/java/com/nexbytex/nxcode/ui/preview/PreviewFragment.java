package com.nexbytex.nxcode.ui.preview;

import android.annotation.SuppressLint;
import android.graphics.Bitmap;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.webkit.WebViewAssetLoader;

import com.nexbytex.nxcode.R;
import com.nexbytex.nxcode.data.storage.SafWorkspaceStorage;
import com.nexbytex.nxcode.data.storage.WorkspaceStorage;
import com.nexbytex.nxcode.ui.ide.IdeWorkspaceFragment;

/**
 * Website preview panel: a minimal native screen hosting one WebView that renders
 * workspace files through {@link WebViewAssetLoader}'s single local origin
 * ({@code https://appassets.androidplatform.net/}), backed by SAF storage.
 *
 * <p>Security posture: JavaScript is enabled (websites rely on it) but file/content
 * access, popups, geolocation, DOM storage and mixed content are all off; no
 * JavaScript interface is ever added. Every request outside the local origin is denied
 * locally (never reaching the network), and top-level navigation away from the local
 * origin is blocked with a message instead of being followed.
 *
 * <p>Lifecycle: the WebView is created with the view and destroyed with it — leaving
 * the preview (close, back, or switching tools) removes this fragment, so no WebView
 * outlives the screen.
 */
public class PreviewFragment extends Fragment {

    public static final String ARG_BASE_TREE_URI = "previewBaseTreeUri";
    public static final String ARG_ENTRY_PATH = "previewEntryPath";

    @Nullable
    private WebView webView;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_preview, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        ImageButton close = view.findViewById(R.id.preview_close);
        close.setOnClickListener(v -> {
            Fragment parent = getParentFragment();
            if (parent instanceof IdeWorkspaceFragment) {
                ((IdeWorkspaceFragment) parent).closePreview();
            }
        });

        Bundle args = getArguments();
        String baseTreeUri = args == null ? null : args.getString(ARG_BASE_TREE_URI);
        String entryPath = args == null ? null : args.getString(ARG_ENTRY_PATH);
        if (baseTreeUri == null || baseTreeUri.isEmpty()
                || entryPath == null || !PreviewAssetResolver.isSafeRelativePath(entryPath)) {
            // Honest failure: never show an empty page as if it had loaded.
            showLoadError();
            return;
        }

        TextView title = view.findViewById(R.id.preview_title);
        title.setText(entryPath);
        startPreview(view, baseTreeUri, entryPath);
    }

    /**
     * Builds the hardened WebView, wires interception, and loads the entry file.
     *
     * <p>JavaScript is enabled so the site under preview actually runs; this is safe
     * because file/content access, universal and file-URL access, popups, geolocation,
     * DOM storage and mixed content are all disabled, no JS interface is ever injected,
     * and every request outside the local origin is blocked by {@code shouldInterceptRequest}.
     */
    @SuppressLint("SetJavaScriptEnabled")
    private void startPreview(@NonNull View view, @NonNull String baseTreeUri,
                              @NonNull String entryPath) {
        WebView host = new WebView(requireContext());
        WebSettings settings = host.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        settings.setAllowFileAccessFromFileURLs(false);
        settings.setAllowUniversalAccessFromFileURLs(false);
        settings.setDomStorageEnabled(false);
        settings.setGeolocationEnabled(false);
        settings.setJavaScriptCanOpenWindowsAutomatically(false);
        settings.setSupportMultipleWindows(false);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);

        // App context: the handler is only referenced by this WebView, and storage is a
        // SAF wrapper that must not pin the fragment context beyond view destruction.
        WorkspaceStorage storage =
                new SafWorkspaceStorage(requireContext().getApplicationContext());
        WebViewAssetLoader loader = new WebViewAssetLoader.Builder()
                .setDomain(PreviewPolicy.ASSET_HOST)
                .addPathHandler("/", new PreviewAssetHandler(storage, baseTreeUri))
                .build();

        host.setWebViewClient(new WebViewClient() {
            @Nullable
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view,
                                                              WebResourceRequest request) {
                WebResourceResponse response = loader.shouldInterceptRequest(request.getUrl());
                if (response != null) {
                    return response;
                }
                // Outside the local origin: answer locally with a denial so the request
                // can never leave the device (no INTERNET permission, no silent egress).
                return PreviewAssetHandler.emptyResponse(403, "Blocked");
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView view,
                                                    WebResourceRequest request) {
                String url = request.getUrl().toString();
                if (!PreviewPolicy.isBlockedNavigation(url)) {
                    return false;
                }
                // External navigation is refused, never followed silently.
                view.post(() -> {
                    if (isAdded()) {
                        Toast.makeText(requireContext(), R.string.run_blocked_navigation,
                                Toast.LENGTH_SHORT).show();
                    }
                });
                return true;
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                hideProgress();
            }

            @Override
            public void onReceivedError(WebView view, WebResourceRequest request,
                                        WebResourceError error) {
                if (request.isForMainFrame()) {
                    hideProgress();
                    showLoadError();
                }
            }

            /**
             * A site under preview can render-process-crash (heavy or runaway script).
             * Returning true keeps the app alive: we tear the WebView down and show the
             * honest error state instead of letting the whole process be killed.
             */
            @Override
            public boolean onRenderProcessGone(WebView view,
                                               RenderProcessGoneDetail detail) {
                if (view != null) {
                    view.setWebViewClient(null);
                    ViewGroup parent = (ViewGroup) view.getParent();
                    if (parent != null) {
                        parent.removeView(view);
                    }
                    view.destroy();
                }
                webView = null;
                showLoadError();
                return true;
            }
        });

        FrameLayout container = view.findViewById(R.id.preview_webview_container);
        container.addView(host, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        webView = host;
        host.loadUrl(PreviewPolicy.assetUrl(entryPath));
    }

    private void showLoadError() {
        View root = getView();
        if (root == null) {
            return;
        }
        hideProgress();
        FrameLayout webviewContainer = root.findViewById(R.id.preview_webview_container);
        webviewContainer.setVisibility(View.GONE);
        if (webView != null) {
            webView.setVisibility(View.GONE);
        }
        root.findViewById(R.id.preview_error).setVisibility(View.VISIBLE);
    }

    private void hideProgress() {
        View root = getView();
        if (root != null) {
            root.findViewById(R.id.preview_progress).setVisibility(View.GONE);
        }
    }

    @Override
    public void onPause() {
        if (webView != null) {
            webView.onPause();
        }
        super.onPause();
    }

    @Override
    public void onResume() {
        super.onResume();
        if (webView != null) {
            webView.onResume();
        }
    }

    @Override
    public void onDestroyView() {
        WebView host = webView;
        webView = null;
        if (host != null) {
            // Deterministic teardown: stop in-flight work, detach, destroy. Nothing
            // keeps rendering after the preview screen is gone.
            host.stopLoading();
            host.setWebViewClient(null);
            ViewGroup parent = (ViewGroup) host.getParent();
            if (parent != null) {
                parent.removeView(host);
            }
            host.destroy();
        }
        super.onDestroyView();
    }
}

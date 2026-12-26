package com.nexbytex.nxcode.ui.preview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * External navigation and WebView security policy, as pure string decisions: only the
 * single local preview origin may load; everything else — external sites, host
 * lookalikes, and dangerous schemes — is blocked.
 */
public class PreviewPolicyTest {

    @Test
    public void localOriginUrlsAreAllowed() {
        assertFalse(PreviewPolicy.isBlockedNavigation(
                PreviewPolicy.BASE_URL + "index.html"));
        assertFalse(PreviewPolicy.isBlockedNavigation(
                PreviewPolicy.BASE_URL + "css/app.css"));
        assertTrue(PreviewPolicy.isAllowedAssetUrl(PreviewPolicy.BASE_URL));
    }

    @Test
    public void externalHttpAndHttpsUrlsAreBlocked() {
        assertTrue(PreviewPolicy.isBlockedNavigation("http://example.com/"));
        assertTrue(PreviewPolicy.isBlockedNavigation("https://example.com/index.html"));
        assertTrue(PreviewPolicy.isBlockedNavigation("https://google.com/search?q=x"));
        assertFalse(PreviewPolicy.isAllowedAssetUrl("https://example.com/"));
    }

    @Test
    public void hostSuffixLookalikesAreBlocked() {
        // The allowed prefix ends with "/", so a subdomain-style suffix cannot ride along.
        assertTrue(PreviewPolicy.isBlockedNavigation(
                "https://appassets.androidplatform.net.evil.example/x"));
        assertTrue(PreviewPolicy.isBlockedNavigation(
                "https://appassets.androidplatform.net.evil.example/"));
        assertTrue(PreviewPolicy.isBlockedNavigation(
                "https://evil.example/#https://appassets.androidplatform.net/index.html"));
    }

    @Test
    public void schemeLookalikesAreBlocked() {
        assertTrue(PreviewPolicy.isBlockedNavigation(
                "https:/appassets.androidplatform.net/index.html"));
        assertTrue(PreviewPolicy.isBlockedNavigation(
                "https://appassets.androidplatform.net.evil/x"));
        assertTrue(PreviewPolicy.isBlockedNavigation(
                "xhttps://appassets.androidplatform.net/index.html"));
    }

    @Test
    public void dangerousSchemesAreBlocked() {
        assertTrue(PreviewPolicy.isBlockedNavigation("file:///etc/passwd"));
        assertTrue(PreviewPolicy.isBlockedNavigation("content://com.android.providers/root"));
        assertTrue(PreviewPolicy.isBlockedNavigation("javascript:alert(1)"));
        assertTrue(PreviewPolicy.isBlockedNavigation("data:text/html,<script>x</script>"));
        assertTrue(PreviewPolicy.isBlockedNavigation("intent://scan/#Intent;end"));
        assertTrue(PreviewPolicy.isBlockedNavigation("ftp://example.com/"));
    }

    @Test
    public void nullAndEmptyUrlsAreBlocked() {
        assertTrue(PreviewPolicy.isBlockedNavigation(null));
        assertTrue(PreviewPolicy.isBlockedNavigation(""));
        assertFalse(PreviewPolicy.isAllowedAssetUrl(null));
    }

    @Test
    public void assetUrlJoinsEntryPathToLocalOrigin() {
        assertEquals(PreviewPolicy.BASE_URL + "index.html",
                PreviewPolicy.assetUrl("index.html"));
        assertEquals(PreviewPolicy.BASE_URL, PreviewPolicy.assetUrl(null));
        assertEquals("https://appassets.androidplatform.net/", PreviewPolicy.BASE_URL);
    }
}

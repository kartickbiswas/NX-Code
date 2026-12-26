package com.nexbytex.nxcode.ui.preview;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.nexbytex.nxcode.data.storage.FakeWorkspaceStorage;

import org.junit.Before;
import org.junit.Test;

import java.nio.charset.StandardCharsets;

/**
 * Preview asset serving on the JVM: byte-exact reads through the storage abstraction,
 * nested directory walking, mime/encoding derivation, and strict rejection of any path
 * that could climb outside the preview's base directory.
 */
public class PreviewAssetResolverTest {

    private static final String ROOT = FakeWorkspaceStorage.ROOT;
    private static final String IMG_DIR = ROOT + "/img";

    private FakeWorkspaceStorage storage;
    private PreviewAssetResolver resolver;

    @Before
    public void setUp() {
        storage = new FakeWorkspaceStorage();
        storage.grantPermission(ROOT);
        storage.addDirectory(ROOT);
        storage.writeFileAtomic(ROOT, "index.html", "<html>hi</html>");
        storage.writeFileAtomic(ROOT, "style.css", "body{}");
        storage.addDirectory(IMG_DIR);
        // Binary bytes stored via ISO-8859-1 round-trip in the fake (see readFileBytes).
        byte[] logo = new byte[] {(byte) 0x89, 0x50, 0x4E, 0x47, 0x0A, (byte) 0xFF, 0x00, 0x7F};
        storage.writeFileAtomic(IMG_DIR, "logo.png",
                new String(logo, StandardCharsets.ISO_8859_1));
        resolver = new PreviewAssetResolver(storage);
    }

    @Test
    public void servesRootFileBytesWithMimeType() {
        PreviewAssetResolver.Asset asset = resolver.resolve(ROOT, "index.html");

        assertNotNull(asset);
        assertEquals("<html>hi</html>",
                new String(asset.getBytes(), StandardCharsets.UTF_8));
        assertEquals("text/html", asset.getMimeType());
        assertEquals("utf-8", asset.getEncoding());
    }

    @Test
    public void servesCssWithCssMimeType() {
        PreviewAssetResolver.Asset asset = resolver.resolve(ROOT, "style.css");

        assertNotNull(asset);
        assertEquals("text/css", asset.getMimeType());
    }

    @Test
    public void servesNestedImageBytesExactly() {
        PreviewAssetResolver.Asset asset = resolver.resolve(ROOT, "img/logo.png");

        assertNotNull(asset);
        byte[] expected = new byte[] {(byte) 0x89, 0x50, 0x4E, 0x47, 0x0A, (byte) 0xFF, 0x00, 0x7F};
        assertArrayEquals(expected, asset.getBytes());
        assertEquals("image/png", asset.getMimeType());
        assertEquals("", asset.getEncoding());
    }

    @Test
    public void missingFileReturnsNull() {
        assertNull(resolver.resolve(ROOT, "missing.js"));
        assertNull(resolver.resolve(ROOT, "img/missing.png"));
        assertNull(resolver.resolve(ROOT, "nope/index.html"));
    }

    @Test
    public void directoryNameDoesNotResolveAsAsset() {
        assertNull(resolver.resolve(ROOT, "img"));
    }

    @Test
    public void parentTraversalIsRejected() {
        assertNull(resolver.resolve(ROOT, "../secret.txt"));
        assertNull(resolver.resolve(ROOT, "img/../../secret.txt"));
        assertNull(resolver.resolve(ROOT, "img/.."));
        assertFalse(PreviewAssetResolver.isSafeRelativePath(".."));
    }

    @Test
    public void encodedTraversalIsRejected() {
        // Decoded first, then judged: %2e%2e and %2f must not smuggle traversal.
        assertNull(resolver.resolve(ROOT, "%2e%2e/secret.txt"));
        assertNull(resolver.resolve(ROOT, "img%2f..%2fsecret.txt"));
        assertNull(resolver.resolve(ROOT, "..%5csecret.txt"));
    }

    @Test
    public void absoluteAndSchemedPathsAreRejected() {
        assertNull(resolver.resolve(ROOT, "/etc/hosts"));
        assertNull(resolver.resolve(ROOT, "\\windows\\system32"));
        assertNull(resolver.resolve(ROOT, "file:///etc/hosts"));
        assertNull(resolver.resolve(ROOT, "javascript:alert(1)"));
    }

    @Test
    public void queryAndFragmentPathsAreRejected() {
        assertNull(resolver.resolve(ROOT, "index.html?v=1"));
        assertNull(resolver.resolve(ROOT, "index.html#frag"));
    }

    @Test
    public void emptyAndTrailingSlashPathsAreRejected() {
        assertNull(resolver.resolve(ROOT, ""));
        assertNull(resolver.resolve(ROOT, "   "));
        assertNull(resolver.resolve(ROOT, "img/"));
        assertNull(resolver.resolve(ROOT, "a//b.html"));
    }

    @Test
    public void nullPathIsRejected() {
        assertNull(resolver.resolve(ROOT, null));
        assertFalse(PreviewAssetResolver.isSafeRelativePath(null));
    }

    @Test
    public void firstExistingPathPrefersConfiguredEntry() {
        storage.addDirectory(ROOT + "/site");
        storage.writeFileAtomic(ROOT + "/site", "main.html", "<h1>main</h1>");

        String found = PreviewAssetResolver.firstExistingPath(
                storage, ROOT, "site/main.html", "index.html");

        assertEquals("site/main.html", found);
    }

    @Test
    public void firstExistingPathFallsBackToIndexHtmlThenIndexHtm() {
        assertEquals("index.html", PreviewAssetResolver.firstExistingPath(
                storage, ROOT, null, "index.html", "index.htm"));

        storage.deleteFile(ROOT, "index.html");
        storage.writeFileAtomic(ROOT, "index.htm", "<h1>old</h1>");

        assertEquals("index.htm", PreviewAssetResolver.firstExistingPath(
                storage, ROOT, "missing.html", "index.html", "index.htm"));
    }

    @Test
    public void firstExistingPathSkipsUnsafeAndMissingCandidates() {
        storage.addDirectory(ROOT + "/site");
        storage.writeFileAtomic(ROOT + "/site", "main.html", "<h1>main</h1>");

        String found = PreviewAssetResolver.firstExistingPath(
                storage, ROOT, "../outside.html", "gone.html", "site/main.html");

        assertEquals("site/main.html", found);
        assertNull(PreviewAssetResolver.firstExistingPath(
                storage, ROOT, "../outside.html", "gone.html"));
    }

    @Test
    public void mimeMappingCoversCommonWebTypes() {
        assertEquals("text/html", PreviewAssetResolver.mimeFor("index.html"));
        assertEquals("text/html", PreviewAssetResolver.mimeFor("page.HTM"));
        assertEquals("text/css", PreviewAssetResolver.mimeFor("app.css"));
        assertEquals("application/javascript", PreviewAssetResolver.mimeFor("app.js"));
        assertEquals("application/json", PreviewAssetResolver.mimeFor("data.json"));
        assertEquals("image/png", PreviewAssetResolver.mimeFor("logo.png"));
        assertEquals("image/jpeg", PreviewAssetResolver.mimeFor("photo.jpeg"));
        assertEquals("image/svg+xml", PreviewAssetResolver.mimeFor("icon.svg"));
        assertEquals("application/octet-stream", PreviewAssetResolver.mimeFor("binary.dat"));
        assertEquals("application/octet-stream", PreviewAssetResolver.mimeFor("noextension"));
    }

    @Test
    public void textualMimesGetUtf8EncodingAndBinaryDoesNot() {
        assertTrue(PreviewAssetResolver.isTextMime("text/html"));
        assertTrue(PreviewAssetResolver.isTextMime("text/css"));
        assertTrue(PreviewAssetResolver.isTextMime("application/javascript"));
        assertTrue(PreviewAssetResolver.isTextMime("application/json"));
        assertTrue(PreviewAssetResolver.isTextMime("image/svg+xml"));
        assertFalse(PreviewAssetResolver.isTextMime("image/png"));
        assertFalse(PreviewAssetResolver.isTextMime("font/woff2"));
        assertFalse(PreviewAssetResolver.isTextMime("application/octet-stream"));
    }
}

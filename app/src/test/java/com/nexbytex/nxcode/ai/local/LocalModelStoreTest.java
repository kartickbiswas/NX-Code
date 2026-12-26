package com.nexbytex.nxcode.ai.local;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

/**
 * Model store: verified import, atomic replacement, size/digest rejection with
 * no partial files, storage-space failures, integrity re-verification with
 * digest memoization, deletion and missing/corrupt classification.
 */
public class LocalModelStoreTest {

    private static final byte[] CONTENT = "model-weight-bytes-v1".getBytes(StandardCharsets.UTF_8);

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    private File rootDir;
    private LocalModelStore store;

    @Before
    public void setUp() throws Exception {
        rootDir = folder.newFolder("models");
        store = new LocalModelStore(rootDir);
    }

    // ------------------------------------------------------------------ import

    @Test
    public void importWritesVerifiedFileAndReturnsDigest() {
        LocalModelDescriptor descriptor = descriptorFor(CONTENT, null);
        LocalModelStore.ImportResult result =
                store.importModel(descriptor, new ByteArrayInputStream(CONTENT), 0);

        assertTrue(result.getFile().isFile());
        assertEquals(CONTENT.length, result.getSizeBytes());
        assertEquals(LocalAiTestFakes.sha256Hex(CONTENT), result.getSha256());
        assertTrue(store.isPresent(descriptor));
        assertEquals(LocalAiTestFakes.sha256Hex(CONTENT),
                store.requireIntegrity(descriptor));
        assertNoLeftovers();
    }

    @Test
    public void importRejectsSizeMismatchAndLeavesNoFile() {
        LocalModelDescriptor descriptor = descriptorFor(CONTENT, (long) CONTENT.length + 1);

        try {
            store.importModel(descriptor, new ByteArrayInputStream(CONTENT), 0);
            fail("size mismatch must be rejected");
        } catch (LocalModelException expected) {
            assertEquals(LocalModelException.Reason.CORRUPT, expected.getReason());
        }

        assertFalse(store.fileFor(descriptor).exists());
        assertFalse("no temp file left behind", store.isPresent(descriptor));
        assertNoLeftovers();
    }

    @Test
    public void importRejectsDigestMismatchAndLeavesNoFile() {
        LocalModelDescriptor descriptor = LocalAiTestFakes.descriptorBuilder()
                .sha256(LocalAiTestFakes.sha256Hex("some-other-publish"))
                .sizeBytes((long) CONTENT.length)
                .build();

        try {
            store.importModel(descriptor, new ByteArrayInputStream(CONTENT), 0);
            fail("digest mismatch must be rejected");
        } catch (LocalModelException expected) {
            assertEquals(LocalModelException.Reason.CORRUPT, expected.getReason());
        }

        assertFalse(store.fileFor(descriptor).exists());
        assertNoLeftovers();
    }

    @Test
    public void importRejectsWhenStorageProbeReportsNoFreeSpace() {
        LocalModelDescriptor descriptor = descriptorFor(CONTENT, null);
        LocalModelStore tight = new LocalModelStore(rootDir, directory -> 8L);

        try {
            tight.importModel(descriptor, new ByteArrayInputStream(CONTENT), 8L);
            fail("storage failure must be reported");
        } catch (LocalModelException expected) {
            assertEquals(LocalModelException.Reason.STORAGE, expected.getReason());
        }

        assertFalse(descriptorWasWritten(descriptor));
    }

    @Test
    public void importFailsCleanlyWhenReadStreamBreaks() {
        LocalModelDescriptor descriptor = descriptorFor(CONTENT, null);
        InputStream broken = new InputStream() {
            private int reads;

            @Override
            public int read() throws IOException {
                if (reads++ < 64) {
                    return 'x';
                }
                throw new IOException("device disconnected");
            }
        };

        try {
            store.importModel(descriptor, broken, 0);
            fail("stream failure must be reported");
        } catch (LocalModelException expected) {
            assertEquals(LocalModelException.Reason.STORAGE, expected.getReason());
            assertNotNull(expected.getCause());
        }

        assertFalse(store.fileFor(descriptor).exists());
        assertNoLeftovers();
    }

    @Test
    public void importAtomicallyReplacesAnExistingModel() throws Exception {
        byte[] second = "replacement-weights-v2".getBytes(StandardCharsets.UTF_8);
        LocalModelDescriptor first = descriptorFor(CONTENT, null);
        store.importModel(first, new ByteArrayInputStream(CONTENT), 0);

        LocalModelDescriptor replacement = descriptorFor(second, null);
        store.importModel(replacement, new ByteArrayInputStream(second), 0);

        File file = store.fileFor(replacement);
        byte[] onDisk = readAll(file);
        assertTrue("new content wins", java.util.Arrays.equals(second, onDisk));
        assertTrue("no partial file remains", store.isPresent(replacement));
        assertNoLeftovers();
    }

    // --------------------------------------------------------------- integrity

    @Test
    public void requireIntegrityDetectsCorruptionAndMemoizesUnchangedFiles() throws Exception {
        LocalModelDescriptor descriptor = descriptorFor(CONTENT, null);
        store.importModel(descriptor, new ByteArrayInputStream(CONTENT), 0);

        // Import already computed and cached the digest, so neither of these
        // calls re-hashes the file.
        assertEquals(LocalAiTestFakes.sha256Hex(CONTENT), store.requireIntegrity(descriptor));
        assertEquals(0, store.digestRuns());
        store.requireIntegrity(descriptor);
        assertEquals("unchanged file is not re-hashed", 0, store.digestRuns());

        // Same-length tamper + explicit mtime bump: only the digest can catch it.
        File file = store.fileFor(descriptor);
        byte[] tampered = "model-weight-bytes-VX".getBytes(StandardCharsets.UTF_8);
        assertEquals(CONTENT.length, tampered.length);
        try (FileOutputStream out = new FileOutputStream(file)) {
            out.write(tampered);
        }
        assertTrue(file.setLastModified(file.lastModified() + 10_000));

        try {
            store.requireIntegrity(descriptor);
            fail("corruption must be detected");
        } catch (LocalModelException expected) {
            assertEquals(LocalModelException.Reason.CORRUPT, expected.getReason());
        }
        assertEquals("changed file re-hashed exactly once", 1, store.digestRuns());
    }

    @Test
    public void requireIntegrityReportsMissingFile() {
        LocalModelDescriptor descriptor = descriptorFor(CONTENT, null);
        store.importModel(descriptor, new ByteArrayInputStream(CONTENT), 0);
        assertTrue(store.fileFor(descriptor).delete());

        assertFalse(store.isPresent(descriptor));
        try {
            store.requireIntegrity(descriptor);
            fail("missing file must be reported");
        } catch (LocalModelException expected) {
            assertEquals(LocalModelException.Reason.MISSING, expected.getReason());
        }
    }

    @Test
    public void digestlessDescriptorStillVerifiesReadableAndPinnedSize() {
        LocalModelDescriptor unpinned = LocalAiTestFakes.descriptorBuilder()
                .sizeBytes((long) CONTENT.length)
                .build();
        store.importModel(unpinned, new ByteArrayInputStream(CONTENT), 0);

        assertTrue(store.isPresent(unpinned));
        // No published digest → integrity check passes through with actual hash.
        assertEquals(LocalAiTestFakes.sha256Hex(CONTENT),
                store.requireIntegrity(unpinned));
    }

    // ------------------------------------------------------------------ delete

    @Test
    public void deleteRemovesModelAndIsIdempotent() {
        LocalModelDescriptor descriptor = descriptorFor(CONTENT, null);
        store.importModel(descriptor, new ByteArrayInputStream(CONTENT), 0);
        File file = store.fileFor(descriptor);
        assertTrue(file.isFile());

        store.delete(descriptor);
        assertFalse(file.exists());
        store.delete(descriptor); // second delete must not throw
        assertFalse(store.isPresent(descriptor));
    }

    // ----------------------------------------------------------------- helpers

    private static LocalModelDescriptor descriptorFor(byte[] content, Long expectedSize) {
        return LocalAiTestFakes.descriptorBuilder()
                .sha256(LocalAiTestFakes.sha256Hex(content))
                .sizeBytes(expectedSize == null ? (long) content.length : expectedSize)
                .build();
    }

    private boolean descriptorWasWritten(LocalModelDescriptor descriptor) {
        return store.fileFor(descriptor).exists();
    }

    private void assertNoLeftovers() {
        File[] files = rootDir.listFiles();
        assertNotNull(files);
        for (File file : files) {
            assertFalse("temp file left behind: " + file.getName(),
                    file.getName().endsWith(".importing"));
        }
    }

    private static byte[] readAll(File file) throws IOException {
        try (InputStream in = new java.io.FileInputStream(file)) {
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            byte[] buffer = new byte[4096];
            int read;
            while ((read = in.read(buffer)) != -1) {
                out.write(buffer, 0, read);
            }
            return out.toByteArray();
        }
    }
}

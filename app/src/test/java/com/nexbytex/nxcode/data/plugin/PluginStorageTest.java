package com.nexbytex.nxcode.data.plugin;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.nexbytex.nxcode.data.model.PluginRecord;
import com.nexbytex.nxcode.data.model.PluginType;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

/** Metadata persistence and path-safe package storage. */
public class PluginStorageTest {

    @Rule
    public TemporaryFolder temporaryFolder = new TemporaryFolder();

    private final AtomicReference<String> metadata = new AtomicReference<>();

    private PluginStorage storage;

    @Before
    public void setUp() {
        metadata.set(null);
        storage = new PluginStorage(new PluginStorage.MetadataStore() {
            @Override
            public String loadMetadata() {
                return metadata.get();
            }

            @Override
            public void saveMetadata(String data) {
                metadata.set(data);
            }
        }, temporaryFolder.getRoot());
    }

    private PluginRecord record(String id) {
        return new PluginRecord.Builder()
                .id(id)
                .name("Tool " + id)
                .description("desc")
                .version("1.0.0")
                .apiVersion(1)
                .type(PluginType.COMMUNITY)
                .entryPoint("src/index.js")
                .declaredPermissions(Arrays.asList("workspace.read"))
                .grantedPermissions(Arrays.asList("workspace.read"))
                .enabled(true)
                .essential(false)
                .error("boom")
                .packageHash("abc123")
                .installedAt(10L)
                .updatedAt(20L)
                .build();
    }

    @Test
    public void metadataRoundTripPreservesEveryField() {
        List<PluginRecord> records = Arrays.asList(record("com.a"), record("org.b"));
        storage.saveRecords(records);
        List<PluginRecord> loaded = storage.loadRecords();
        assertEquals(records, loaded);
    }

    @Test
    public void emptyOrNullMetadataLoadsAsEmptyList() {
        assertTrue(storage.loadRecords().isEmpty());
        metadata.set("");
        assertTrue(storage.loadRecords().isEmpty());
        metadata.set("   ");
        assertTrue(storage.loadRecords().isEmpty());
    }

    @Test
    public void corruptedMetadataRecoversAsEmpty() {
        metadata.set("{\"version\":1,\"plugins\": [CORRUPT");
        assertTrue(storage.loadRecords().isEmpty());
        metadata.set("{\"version\":1}");
        assertTrue(storage.loadRecords().isEmpty());
    }

    @Test
    public void malformedIndividualRecordsAreSkippedNotFatal() {
        String document = "{\"version\":1,\"plugins\":["
                + "{\"id\":\"com.ok\",\"name\":\"OK\",\"version\":\"1.0.0\","
                + "\"type\":\"community\",\"enabled\":true},"
                + "{\"name\":\"no id\",\"version\":\"1.0.0\"},"
                + "{\"id\":\"bad.type\",\"name\":\"X\",\"version\":\"1.0.0\",\"type\":\"evil\"},"
                + "42"
                + "]}";
        metadata.set(document);
        List<PluginRecord> loaded = storage.loadRecords();
        assertEquals(1, loaded.size());
        assertEquals("com.ok", loaded.get(0).getId());
    }

    @Test
    public void writeReadVerifyAndDeletePackage() {
        String manifest = "{\"id\":\"com.example.tool\"}";
        assertTrue(storage.writePackage("com.example.tool", manifest).isSuccess());
        assertTrue(storage.hasPackage("com.example.tool"));
        assertEquals(manifest, storage.readPackage("com.example.tool"));

        String hash = storage.sha256(manifest);
        assertTrue(storage.verifyPackage("com.example.tool", hash));
        assertFalse(storage.verifyPackage("com.example.tool", "deadbeef"));

        assertTrue(storage.deletePackage("com.example.tool"));
        assertFalse(storage.hasPackage("com.example.tool"));
        assertNull(storage.readPackage("com.example.tool"));
        assertTrue(storage.deletePackage("com.example.tool"));
    }

    @Test
    public void rejectsPathTraversalIdsBeforeAnyFileIsTouched() {
        assertFalse(storage.writePackage("../evil", "{}").isSuccess());
        assertFalse(storage.writePackage("a/b", "{}").isSuccess());
        assertFalse(storage.writePackage("..", "{}").isSuccess());
        assertFalse(storage.writePackage("", "{}").isSuccess());
        assertFalse(storage.writePackage(".hidden", "{}").isSuccess());
        assertNull(storage.readPackage("../evil"));
        assertFalse(storage.verifyPackage("../evil", "whatever"));
        assertFalse(storage.deletePackage("../evil"));
        assertFalse(storage.hasPackage("../evil"));

        File parent = temporaryFolder.getRoot().getParentFile();
        assertNotNull(parent);
        assertFalse(new File(parent, "evil").exists());
        File[] roots = temporaryFolder.getRoot().listFiles();
        assertNotNull(roots);
        assertEquals(0, roots.length);
    }

    @Test
    public void packageLivesInItsOwnDirectory() throws Exception {
        assertTrue(storage.writePackage("com.example.tool", "{}").isSuccess());
        File dir = new File(temporaryFolder.getRoot(), "com.example.tool");
        assertTrue(dir.isDirectory());
        assertTrue(new File(dir, "plugin.json").isFile());
    }

    @Test
    public void corruptedPackageFileFailsIntegrity() throws Exception {
        assertTrue(storage.writePackage("com.example.tool", "{\"a\":1}").isSuccess());
        File file = new File(new File(temporaryFolder.getRoot(), "com.example.tool"),
                "plugin.json");
        try (OutputStream out = new FileOutputStream(file)) {
            out.write("tampered".getBytes(StandardCharsets.UTF_8));
        }
        assertFalse(storage.verifyPackage("com.example.tool", storage.sha256("{\"a\":1}")));
    }

    @Test
    public void sha256IsStableAndHexEncoded() {
        String hash = storage.sha256("nx");
        assertEquals(64, hash.length());
        assertEquals(hash, storage.sha256("nx"));
        assertFalse(hash.equals(storage.sha256("nx2")));
    }

    @Test
    public void saveRecordsWithEmptyListWritesUsableDocument() {
        storage.saveRecords(new ArrayList<>());
        assertEquals(Collections.emptyList(), storage.loadRecords());
    }

    @Test
    public void builtinRecordRoundTripsAsBuiltIn() {
        PluginRecord builtin = new PluginRecord.Builder()
                .id("builtin.website")
                .name("Website")
                .version("1.0.0")
                .type(PluginType.BUILT_IN)
                .enabled(true)
                .essential(true)
                .installedAt(1L)
                .updatedAt(1L)
                .build();
        storage.saveRecords(Collections.singletonList(builtin));
        List<PluginRecord> loaded = storage.loadRecords();
        assertEquals(1, loaded.size());
        assertEquals(PluginType.BUILT_IN, loaded.get(0).getType());
        assertTrue(loaded.get(0).isEssential());
    }

    @Test
    public void successfulAtomicWriteLeavesNoTempFile() {
        assertTrue(storage.writePackage("com.example.tool", "{\"a\":1}").isSuccess());
        File dir = new File(temporaryFolder.getRoot(), "com.example.tool");
        assertFalse(new File(dir, "plugin.json.tmp").exists());
        assertEquals("{\"a\":1}", storage.readPackage("com.example.tool"));
    }

    @Test
    public void staleTempFileFromInterruptedWriteIsReplaced() throws Exception {
        File dir = new File(temporaryFolder.getRoot(), "com.example.tool");
        assertTrue(dir.mkdirs());
        File temp = new File(dir, "plugin.json.tmp");
        try (OutputStream out = new FileOutputStream(temp)) {
            out.write("partial".getBytes(StandardCharsets.UTF_8));
        }

        assertTrue(storage.writePackage("com.example.tool", "{\"a\":1}").isSuccess());
        assertFalse(temp.exists());
        assertEquals("{\"a\":1}", storage.readPackage("com.example.tool"));
    }

    @Test
    public void failedAtomicWritePreservesPreviousPackage() throws Exception {
        assertTrue(storage.writePackage("com.example.tool", "{\"a\":1}").isSuccess());
        File dir = new File(temporaryFolder.getRoot(), "com.example.tool");
        File temp = new File(dir, "plugin.json.tmp");
        // A non-empty directory cannot be replaced by the temp file: forces the write
        // path to fail after the previous package already exists.
        assertTrue(temp.mkdir());
        File blocker = new File(temp, "blocker");
        assertTrue(blocker.createNewFile());

        try {
            PluginResult<Void> result = storage.writePackage("com.example.tool", "{\"a\":2}");
            assertEquals(PluginError.STORAGE_FAILED, result.getError());
            assertEquals("{\"a\":1}", storage.readPackage("com.example.tool"));
            assertTrue(storage.verifyPackage("com.example.tool",
                    storage.sha256("{\"a\":1}")));
        } finally {
            blocker.delete();
            temp.delete();
        }
    }

    @Test
    public void oversizedPackageIsRejectedBeforeCreatingFiles() {
        StringBuilder oversized = new StringBuilder(PluginPackageReader.MAX_PACKAGE_BYTES + 1);
        while (oversized.length() <= PluginPackageReader.MAX_PACKAGE_BYTES) {
            oversized.append('x');
        }
        PluginResult<Void> result = storage.writePackage(
                "com.example.big", oversized.toString());
        assertEquals(PluginError.INVALID_PACKAGE, result.getError());
        assertFalse(new File(temporaryFolder.getRoot(), "com.example.big").exists());
        assertFalse(storage.hasPackage("com.example.big"));
    }

    @Test
    public void oversizedStoredFileFailsIntegrityInsteadOfBeingRead() throws Exception {
        File dir = new File(temporaryFolder.getRoot(), "com.example.big");
        assertTrue(dir.mkdirs());
        File file = new File(dir, "plugin.json");
        try (OutputStream out = new FileOutputStream(file)) {
            byte[] chunk = new byte[PluginPackageReader.MAX_PACKAGE_BYTES + 1];
            out.write(chunk);
        }
        assertNull(storage.readPackage("com.example.big"));
        assertFalse(storage.verifyPackage("com.example.big", storage.sha256("anything")));
    }
}

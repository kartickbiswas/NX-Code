package com.nexbytex.nxcode.ai.context;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.nexbytex.nxcode.data.storage.TreeState;
import com.nexbytex.nxcode.data.storage.WorkspaceStorage;

import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The validating workspace-file path used by the project-file picker: text
 * allow-list before storage, byte sniff before decode, workspace-relative
 * labels, and the same permission/sensitive-file gates as the plain path.
 */
public class WorkspaceFileContextSourceValidationTest {

    private final BytesStorage storage = new BytesStorage();

    @Test
    public void decodesSupportedTextFileAndUsesRelativePathLabel() {
        storage.put("Main.java", "class Main {}\n");

        WorkspaceFileContextSource source = validatingSource(
                "Main.java", "app/src/Main.java");

        ContextReadResult result = source.readContent();

        assertTrue(result.isOk());
        assertEquals("class Main {}\n", result.getContent());
        assertEquals("workspace.file:app/src/Main.java", source.getId());
        assertEquals("Workspace file app/src/Main.java", source.getDescription());
        assertEquals(1, storage.checkTreeCalls.size());
        assertEquals(1, storage.byteReads);
        assertEquals("the legacy text read is not used when validating",
                0, storage.textReads);
    }

    @Test
    public void decodesUtf8WithoutMangling() {
        storage.put("notes.txt", "caf\u00e9 \u65e5\u672c\u8a9e");

        ContextReadResult result = validatingSource("notes.txt", null).readContent();

        assertEquals("caf\u00e9 \u65e5\u672c\u8a9e", result.getContent());
    }

    @Test
    public void unknownExtensionIsUnsupportedBeforeStorage() {
        storage.put("photo.png", "not really a png");

        ContextReadResult result = validatingSource("photo.png", null).readContent();

        assertEquals(ContextReadResult.Status.UNSUPPORTED, result.getStatus());
        assertEquals(0, storage.checkTreeCalls.size());
        assertEquals(0, storage.byteReads);
    }

    @Test
    public void supportedExtensionWithBinaryBytesIsUnsupported() {
        storage.putBytes("mislabelled.txt",
                new byte[]{'a', 'b', 0, 'c', 'd'});

        ContextReadResult result = validatingSource("mislabelled.txt", null).readContent();

        assertEquals(ContextReadResult.Status.UNSUPPORTED, result.getStatus());
        assertEquals("bytes were read once to sniff", 1, storage.byteReads);
    }

    @Test
    public void sensitiveFileIsExcludedBeforeTypeOrStorageChecks() {
        storage.put("secrets.txt", "token");

        ContextReadResult result = validatingSource(".env", null).readContent();

        assertEquals(ContextReadResult.Status.EXCLUDED, result.getStatus());
        assertEquals(0, storage.checkTreeCalls.size());
        assertEquals(0, storage.byteReads);
    }

    @Test
    public void missingBytesMapToMissing() {
        ContextReadResult result = validatingSource("gone.txt", null).readContent();

        assertEquals(ContextReadResult.Status.MISSING, result.getStatus());
    }

    @Test
    public void revokedPermissionMapsToNoPermissionAndNeverReads() {
        storage.treeState = TreeState.NO_PERMISSION;

        ContextReadResult result = validatingSource("a.txt", null).readContent();

        assertEquals(ContextReadResult.Status.NO_PERMISSION, result.getStatus());
        assertEquals(0, storage.byteReads);
    }

    @Test
    public void extensionlessSupportedNameIsAccepted() {
        storage.put("Dockerfile", "FROM alpine\n");

        ContextReadResult result = validatingSource("Dockerfile", null).readContent();

        assertTrue(result.isOk());
        assertEquals("FROM alpine\n", result.getContent());
    }

    @Test
    public void emptySupportedFileIsOkEmpty() {
        storage.put("empty.md", "");

        ContextReadResult result = validatingSource("empty.md", null).readContent();

        assertTrue(result.isOk());
        assertEquals("", result.getContent());
    }

    @Test
    public void labelNeverCarriesContentOrTreeUri() {
        storage.put("app.js", "const SECRET_VALUE = 1;");

        WorkspaceFileContextSource source = validatingSource("app.js", "src/app.js");

        assertFalse(source.getDescription().contains("SECRET_VALUE"));
        assertFalse(source.getId().contains(ContextTestFakes.TREE));
        assertFalse(source.getDescription().contains(ContextTestFakes.TREE));
        assertFalse(source.toString().contains("SECRET_VALUE"));
    }

    private WorkspaceFileContextSource validatingSource(String fileName,
                                                        @Nullable String relativePath) {
        return new WorkspaceFileContextSource("ws-1", storage, ContextTestFakes.TREE,
                fileName, relativePath, true);
    }

    /** Storage fake that supports byte reads and fails loudly on anything unexpected. */
    private static final class BytesStorage implements WorkspaceStorage {

        volatile TreeState treeState = TreeState.OK;
        final Map<String, byte[]> files = new HashMap<>();
        final List<String> checkTreeCalls = new ArrayList<>();
        int byteReads;
        int textReads;

        void put(String fileName, String content) {
            files.put(fileName, content.getBytes(StandardCharsets.UTF_8));
        }

        void putBytes(String fileName, byte[] content) {
            files.put(fileName, content);
        }

        @NonNull
        @Override
        public TreeState checkTree(@NonNull String treeUri) {
            checkTreeCalls.add(treeUri);
            return treeState;
        }

        @Nullable
        @Override
        public byte[] readFileBytes(@NonNull String parentTreeUri, @NonNull String fileName) {
            byteReads++;
            return files.get(fileName);
        }

        @Nullable
        @Override
        public String readFile(@NonNull String treeUri, @NonNull String fileName) {
            textReads++;
            byte[] bytes = files.get(fileName);
            return bytes == null ? null : new String(bytes, StandardCharsets.UTF_8);
        }

        @NonNull
        @Override
        public String describeTree(@NonNull String treeUri) {
            return "Download/MyApp";
        }

        @Override
        public boolean takePersistablePermission(@NonNull String treeUri) {
            throw new AssertionError("unexpected");
        }

        @Override
        public boolean hasPersistablePermission(@NonNull String treeUri) {
            throw new AssertionError("unexpected");
        }

        @Override
        public void releasePersistablePermission(@NonNull String treeUri) {
            throw new AssertionError("unexpected");
        }

        @Nullable
        @Override
        public String getOrCreateDirectory(@NonNull String parentTreeUri, @NonNull String name) {
            throw new AssertionError("unexpected");
        }

        @Nullable
        @Override
        public String createUniqueDirectory(@NonNull String parentTreeUri,
                                            @NonNull String desiredName) {
            throw new AssertionError("unexpected");
        }

        @Override
        public boolean deleteDirectory(@NonNull String treeUri) {
            throw new AssertionError("unexpected");
        }

        @Override
        public boolean writeFileAtomic(@NonNull String treeUri, @NonNull String fileName,
                                       @NonNull String content) {
            throw new AssertionError("context assembly is read-only");
        }

        @Override
        public boolean fileExists(@NonNull String treeUri, @NonNull String fileName) {
            throw new AssertionError("unexpected");
        }

        @Override
        public boolean deleteFile(@NonNull String treeUri, @NonNull String fileName) {
            throw new AssertionError("context assembly is read-only");
        }

        @Nullable
        @Override
        public String resolveChildDirectory(@NonNull String parentTreeUri,
                                            @NonNull String name) {
            throw new AssertionError("unexpected");
        }

        @NonNull
        @Override
        public List<Child> listChildren(@NonNull String treeUri) {
            return Collections.emptyList();
        }
    }
}

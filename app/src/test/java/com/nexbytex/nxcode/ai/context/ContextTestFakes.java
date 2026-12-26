package com.nexbytex.nxcode.ai.context;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.nexbytex.nxcode.ai.AiContextKind;
import com.nexbytex.nxcode.data.storage.TreeState;
import com.nexbytex.nxcode.data.storage.WorkspaceStorage;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

/** Hand-rolled fakes for the context package (JUnit 4 only, no mock framework). */
final class ContextTestFakes {

    static final String TREE = "content://test/tree/ws";

    private ContextTestFakes() {
    }

    /**
     * Scriptable storage: tree state, a name→content file map, and call
     * recording. Any storage method a test never expects throws, so accidental
     * access is caught loudly.
     */
    static final class FakeWorkspaceStorage implements WorkspaceStorage {

        volatile TreeState treeState = TreeState.OK;
        final Map<String, String> files = new HashMap<>();
        final List<String> checkTreeCalls = Collections.synchronizedList(new ArrayList<>());
        final List<String> readFileCalls = Collections.synchronizedList(new ArrayList<>());
        final AtomicInteger listChildrenCalls = new AtomicInteger();

        @Override
        public TreeState checkTree(@NonNull String treeUri) {
            checkTreeCalls.add(treeUri);
            return treeState;
        }

        @Override
        public String readFile(@NonNull String treeUri, @NonNull String fileName) {
            if (treeState != TreeState.OK) {
                throw new AssertionError("readFile must not be called without an OK tree");
            }
            readFileCalls.add(fileName);
            return files.get(fileName);
        }

        @Nullable
        @Override
        public byte[] readFileBytes(@NonNull String parentTreeUri, @NonNull String fileName) {
            throw new AssertionError("not used by context assembly");
        }

        @Nullable
        @Override
        public String resolveChildDirectory(@NonNull String parentTreeUri,
                                            @NonNull String name) {
            throw new AssertionError("not used by context assembly");
        }

        @Override
        public List<Child> listChildren(@NonNull String treeUri) {
            listChildrenCalls.incrementAndGet();
            return Collections.emptyList();
        }

        @Override
        public boolean takePersistablePermission(@NonNull String treeUri) {
            throw new AssertionError("not used by context assembly");
        }

        @Override
        public boolean hasPersistablePermission(@NonNull String treeUri) {
            throw new AssertionError("not used by context assembly");
        }

        @Override
        public void releasePersistablePermission(@NonNull String treeUri) {
            throw new AssertionError("not used by context assembly");
        }

        @Override
        public String describeTree(@NonNull String treeUri) {
            throw new AssertionError("not used by context assembly");
        }

        @Override
        public String getOrCreateDirectory(@NonNull String parentTreeUri, @NonNull String name) {
            throw new AssertionError("not used by context assembly");
        }

        @Override
        public String createUniqueDirectory(@NonNull String parentTreeUri,
                                            @NonNull String desiredName) {
            throw new AssertionError("not used by context assembly");
        }

        @Override
        public boolean deleteDirectory(@NonNull String treeUri) {
            throw new AssertionError("not used by context assembly");
        }

        @Override
        public boolean writeFileAtomic(@NonNull String treeUri, @NonNull String fileName,
                                       @NonNull String content) {
            throw new AssertionError("context assembly is read-only");
        }

        @Override
        public boolean fileExists(@NonNull String treeUri, @NonNull String fileName) {
            throw new AssertionError("not used by context assembly");
        }

        @Override
        public boolean deleteFile(@NonNull String treeUri, @NonNull String fileName) {
            throw new AssertionError("context assembly is read-only");
        }
    }

    /** Mutable stand-in for the open editor document. */
    static final class FakeDocument implements EditorDocumentView {

        volatile String fileName;
        volatile String content;
        volatile boolean dirty;

        FakeDocument(String fileName, String content) {
            this.fileName = fileName;
            this.content = content;
        }

        @NonNull
        @Override
        public String getFileName() {
            return fileName;
        }

        @NonNull
        @Override
        public String getContent() {
            return content;
        }

        @Override
        public boolean isDirty() {
            return dirty;
        }
    }

    /** Mutable stand-in for the editor's selection state. */
    static final class FakeSelection implements EditorSelectionView {

        volatile String selection;

        FakeSelection(String selection) {
            this.selection = selection;
        }

        @NonNull
        @Override
        public String getSelectedText() {
            return selection;
        }
    }

    /** Source with a scripted read result and a read counter. */
    static class CountingSource implements AssemblableContextSource {

        private final String id;
        private final ContextReadResult result;
        private final String workspaceId;
        private final String description;
        final AtomicInteger reads = new AtomicInteger();

        CountingSource(String id, ContextReadResult result) {
            this(id, result, null, "Source " + id);
        }

        CountingSource(String id, ContextReadResult result, String workspaceId) {
            this(id, result, workspaceId, "Source " + id);
        }

        CountingSource(String id, ContextReadResult result, String workspaceId,
                       String description) {
            this.id = id;
            this.result = result;
            this.workspaceId = workspaceId;
            this.description = description;
        }

        @NonNull
        @Override
        public String getId() {
            return id;
        }

        @NonNull
        @Override
        public AiContextKind getKind() {
            return AiContextKind.EDITOR;
        }

        @Nullable
        @Override
        public String getWorkspaceId() {
            return workspaceId;
        }

        @NonNull
        @Override
        public String getDescription() {
            return description;
        }

        @NonNull
        @Override
        public ContextReadResult readContent() {
            reads.incrementAndGet();
            return result;
        }
    }

    /** Builds a fake source bound to the given workspace with OK content. */
    static AssemblableContextSource workspaceSource(String id, String workspaceId, String content) {
        return new CountingSource(id, ContextReadResult.ok(content), workspaceId);
    }
}

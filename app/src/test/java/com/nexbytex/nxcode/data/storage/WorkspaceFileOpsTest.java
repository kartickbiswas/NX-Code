package com.nexbytex.nxcode.data.storage;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

import org.junit.Before;
import org.junit.Test;

import java.util.Collections;

/**
 * Covers the explorer file operations added to {@link WorkspaceStorage} via
 * {@link WorkspaceFileOps}: rename, copy and move, including collision refusal and the
 * guard against moving a folder into its own subtree.
 */
public class WorkspaceFileOpsTest {

    private static final String ROOT = FakeWorkspaceStorage.ROOT;
    private static final String SRC = ROOT + "/src";
    private static final String DEST = ROOT + "/dest";
    private static final String NESTED = SRC + "/nested";

    private FakeWorkspaceStorage storage;

    @Before
    public void setUp() {
        storage = new FakeWorkspaceStorage();
        storage.grantPermission(ROOT);
        storage.addDirectory(ROOT);
        storage.addDirectory(SRC);
        storage.addDirectory(DEST);
        storage.addDirectory(NESTED);
        storage.writeFileAtomic(SRC, "a.js", "A");
        storage.writeFileAtomic(NESTED, "b.js", "B");
    }

    @Test
    public void renameFileMovesContentAndRefusesOverwrite() {
        assertNotNull(storage.renameDocument(SRC, "a.js", "renamed.js"));
        assertEquals("A", storage.readFile(SRC, "renamed.js"));
        // Renaming onto an existing sibling must not clobber it.
        storage.writeFileAtomic(SRC, "taken.js", "keep");
        assertNull(storage.renameDocument(SRC, "renamed.js", "taken.js"));
        assertEquals("keep", storage.readFile(SRC, "taken.js"));
        assertEquals("A", storage.readFile(SRC, "renamed.js"));
    }

    @Test
    public void renameFolderCarriesNestedContent() {
        assertNotNull(storage.renameDocument(SRC, "nested", "inner"));
        assertEquals("B", storage.readFile(SRC + "/inner", "b.js"));
    }

    @Test
    public void copyFileLeavesSourceIntactAndRefusesCollision() {
        assertNotNull(storage.copyChild(SRC, "a.js", DEST));
        assertEquals("A", storage.readFile(DEST, "a.js"));
        assertEquals("A", storage.readFile(SRC, "a.js"));
        assertNull(storage.copyChild(SRC, "a.js", DEST));
    }

    @Test
    public void moveFileRemovesSourceAndRefusesCollision() {
        assertNotNull(storage.moveChild(SRC, "a.js", DEST));
        assertEquals("A", storage.readFile(DEST, "a.js"));
        assertNull(storage.readFile(SRC, "a.js"));
        // Collision at destination must refuse and leave both sides intact.
        storage.writeFileAtomic(SRC, "a.js", "A2");
        assertNull(storage.moveChild(SRC, "a.js", DEST));
        assertEquals("A", storage.readFile(DEST, "a.js"));
        assertEquals("A2", storage.readFile(SRC, "a.js"));
    }

    @Test
    public void moveFolderIntoOwnSubtreeIsRefused() {
        // Moving SRC into SRC/nested (its own descendant) would orphan the tree.
        assertNull(storage.moveChild(ROOT, "src", NESTED));
        // Moving into itself is likewise refused.
        assertNull(storage.moveChild(ROOT, "src", SRC));
        // A normal move into a sibling folder still works.
        assertNotNull(storage.moveChild(SRC, "nested", DEST));
        assertEquals("B", storage.readFile(DEST + "/nested", "b.js"));
    }

    @Test
    public void copyFolderIntoOwnSubtreeIsRefused() {
        // Copying SRC into SRC/nested (its own descendant) is undefined for providers:
        // it would recurse into the copy being created.
        assertNull(storage.copyChild(ROOT, "src", NESTED));
        // Copying a folder into itself is likewise refused.
        assertNull(storage.copyChild(ROOT, "src", SRC));
        // A normal copy into a sibling folder still works and keeps the source intact.
        assertNotNull(storage.copyChild(SRC, "nested", DEST));
        assertEquals("B", storage.readFile(DEST + "/nested", "b.js"));
        assertEquals("B", storage.readFile(NESTED, "b.js"));
        assertEquals("A", storage.readFile(SRC, "a.js"));
    }

    @Test
    public void missingSourceReturnsNull() {
        assertNull(storage.renameDocument(SRC, "ghost.js", "x.js"));
        assertNull(storage.copyChild(SRC, "ghost.js", DEST));
        assertNull(storage.moveChild(SRC, "ghost.js", DEST));
    }
}

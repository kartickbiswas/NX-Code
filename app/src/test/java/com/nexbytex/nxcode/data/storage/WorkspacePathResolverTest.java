package com.nexbytex.nxcode.data.storage;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;

import org.junit.Before;
import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * Covers the explorer's folder-path resolution against the fake storage in
 * document-style mode, where child URIs mirror real SAF providers and cannot be produced
 * by appending a folder name to a parent URI — exactly the bug that made every
 * sub-folder look unreadable on device.
 */
public class WorkspacePathResolverTest {

    private static final String ROOT = FakeWorkspaceStorage.ROOT;

    private FakeWorkspaceStorage storage;

    @Before
    public void setUp() {
        storage = new FakeWorkspaceStorage();
        storage.documentStyleChildUris = true;
        storage.grantPermission(ROOT);
        storage.addDirectory(ROOT);
    }

    @Test
    public void emptyPathResolvesToRoot() {
        assertEquals(ROOT,
                WorkspacePathResolver.resolve(storage, ROOT, Collections.emptyList()));
    }

    @Test
    public void nestedFoldersResolveThroughStorageNotConcatenation() {
        String docs = storage.getOrCreateDirectory(ROOT, "docs");
        String api = storage.getOrCreateDirectory(docs, "api");

        List<String> path = Arrays.asList("docs", "api");
        String resolved = WorkspacePathResolver.resolve(storage, ROOT, path);

        assertEquals(api, resolved);
        // The resolved URI comes from the provider; name-appending never produces it.
        assertNotEquals(ROOT + "/docs/api", resolved);
    }

    @Test
    public void missingFolderInPathResolvesToNull() {
        storage.getOrCreateDirectory(ROOT, "docs");

        assertNull(WorkspacePathResolver.resolve(storage, ROOT,
                Arrays.asList("docs", "gone")));
    }

    @Test
    public void missingFirstSegmentResolvesToNull() {
        assertNull(WorkspacePathResolver.resolve(storage, ROOT,
                Collections.singletonList("nope")));
    }

    @Test
    public void emptyRootResolvesToNull() {
        assertNull(WorkspacePathResolver.resolve(storage, "", Collections.emptyList()));
    }
}

package com.nexbytex.nxcode.data.workspace;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.nexbytex.nxcode.data.storage.TreeState;
import com.nexbytex.nxcode.data.storage.WorkspaceStorage;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Read-only discovery of workspace folders inside a granted storage tree.
 *
 * <p>After an uninstall the app-private registry is gone while the project folders and their
 * {@code .nxworkspace.json} files survive in shared storage. This walk re-finds those folders
 * when the user grants access again so the registry can be rebuilt from what is actually on
 * disk.
 *
 * <p>Rules, by design:
 * <ul>
 *   <li>Read-only. The walk never creates, rewrites or deletes any file, so discovery can
 *       never mutate a project folder it merely looked inside.</li>
 *   <li>Only folders carrying a valid, schema-current manifest become candidates. Generic
 *       folders without metadata are not auto-registered; opening one remains an explicit
 *       user action ({@code Open Existing Project}).</li>
 *   <li>A folder containing a manifest is a workspace boundary: the walk never descends
 *       into it.</li>
 *   <li>Scoped and bounded: only the granted tree, up to {@link #MAX_DEPTH} levels below it,
 *       with at most {@link #MAX_VISITS} directories opened per scan. Hidden directories and
 *       heavy build/vendor directories are not descended into, but are still checked for a
 *       manifest so a project folder that happens to carry such a name is still found.</li>
 *   <li>Failure-tolerant: a revoked, missing or unreadable tree simply yields no candidates.
 *       {@link WorkspaceStorage#listChildren} already returns an empty list for unreadable
 *       directories, so provider failures end the walk instead of crashing it.</li>
 * </ul>
 */
public final class WorkspaceDiscovery {

    /** Directory levels below the granted tree that the walk may enter (root is level 0). */
    public static final int MAX_DEPTH = 3;

    /** Hard cap on directories opened in one scan so a huge tree cannot stall a refresh. */
    public static final int MAX_VISITS = 256;

    /** Non-hidden directories whose subtrees are extremely unlikely to hold a workspace. */
    private static final Set<String> NO_DESCENT = Collections.unmodifiableSet(
            new HashSet<>(Arrays.asList(
                    "node_modules", "build", "dist", "out", "target", "coverage",
                    "captures", "venv", "Pods", ".gradle", ".idea", ".git", ".svn",
                    ".hg", ".dart_tool", "__pycache__", ".cxx", ".npm")));

    private WorkspaceDiscovery() {
    }

    /** A folder that carries a valid workspace manifest and is not registered yet. */
    public static final class Candidate {
        private final String folderUri;
        private final WorkspaceManifest manifest;

        Candidate(@NonNull String folderUri, @NonNull WorkspaceManifest manifest) {
            this.folderUri = folderUri;
            this.manifest = manifest;
        }

        @NonNull
        public String getFolderUri() {
            return folderUri;
        }

        @NonNull
        public WorkspaceManifest getManifest() {
            return manifest;
        }
    }

    /**
     * Walks {@code grantedTree} and returns every folder that holds a valid
     * {@code .nxworkspace.json}. The caller must hold (and has usually just re-taken) the
     * persistable permission for the tree; when the tree is not accessible the result is
     * empty. Does not modify the registry or storage in any way.
     */
    @NonNull
    public static List<Candidate> scan(@NonNull WorkspaceStorage storage,
                                       @NonNull String grantedTree) {
        List<Candidate> found = new ArrayList<>();
        if (storage.checkTree(grantedTree) != TreeState.OK) {
            return found;
        }
        Deque<Node> queue = new ArrayDeque<>();
        queue.add(new Node(grantedTree, 0, lastSegment(grantedTree)));
        int visits = 0;
        while (!queue.isEmpty() && visits < MAX_VISITS) {
            Node node = queue.poll();
            visits++;

            String json = storage.readFile(node.uri, WorkspaceManifest.FILE_NAME);
            boolean manifestPresent = json != null
                    || storage.fileExists(node.uri, WorkspaceManifest.FILE_NAME);
            if (manifestPresent) {
                // Workspace boundary. Unreadable metadata (provider failure) or metadata in
                // a damaged/newer format is skipped, never registered and never rewritten.
                if (json != null) {
                    WorkspaceManifest.Result parsed = WorkspaceManifest.parse(json);
                    if (parsed.isOk()) {
                        found.add(new Candidate(node.uri, parsed.getManifest()));
                    }
                }
                continue;
            }
            if (node.depth >= MAX_DEPTH) {
                continue;
            }
            if (node.depth > 0 && isExcluded(node.name)) {
                continue;
            }
            for (WorkspaceStorage.Child child : storage.listChildren(node.uri)) {
                if (!child.isDirectory()) {
                    continue;
                }
                String childUri = storage.resolveChildDirectory(node.uri, child.getName());
                if (childUri == null) {
                    continue;
                }
                queue.add(new Node(childUri, node.depth + 1, child.getName()));
            }
        }
        return found;
    }

    /**
     * Whether the walk should keep out of this directory's subtree. Applied after the
     * manifest check, so a project folder that carries one of these names is still found;
     * only its (irrelevant) contents are skipped.
     */
    public static boolean isExcluded(@NonNull String directoryName) {
        return directoryName.startsWith(".") || NO_DESCENT.contains(directoryName);
    }

    /**
     * Conservative URI canonicalization for identity comparisons: trims surrounding
     * whitespace and trailing slashes so two spellings of the same folder compare equal.
     * Nothing else is rewritten (no decoding, no provider-specific rewriting), because a
     * wrong guess could merge two genuinely different folders.
     */
    @NonNull
    public static String normalizeUri(@Nullable String uri) {
        if (uri == null) {
            return "";
        }
        String value = uri.trim();
        int scheme = value.indexOf("://");
        int minLength = scheme >= 0 ? scheme + 3 : 0;
        while (value.length() > minLength && value.endsWith("/")) {
            value = value.substring(0, value.length() - 1);
        }
        return value;
    }

    @NonNull
    private static String lastSegment(@NonNull String path) {
        int slash = path.lastIndexOf('/');
        String segment = slash >= 0 ? path.substring(slash + 1) : path;
        return segment.isEmpty() ? path : segment;
    }

    private static final class Node {
        final String uri;
        final int depth;
        final String name;

        Node(@NonNull String uri, int depth, @NonNull String name) {
            this.uri = uri;
            this.depth = depth;
            this.name = name;
        }
    }
}

package com.nexbytex.nxcode.data.storage;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * JVM fake for {@link WorkspaceStorage}: flat in-memory directories keyed by URI with
 * permission tracking, so workspace logic can be tested without SAF.
 */
public final class FakeWorkspaceStorage implements WorkspaceStorage, WorkspaceFileOps {

    public static final String ROOT = "content://nx.test/storage";

    private final Map<String, Map<String, String>> directories = new LinkedHashMap<>();
    private final Set<String> permissions = new LinkedHashSet<>();
    private final Map<String, TreeState> forcedStates = new LinkedHashMap<>();

    /** When true, every write fails (used for failure-path tests). */
    public boolean failWrites;

    /** When true, binary writes fail while text writes still work. */
    public boolean failBinaryWrites;

    /** When true, reads return null while the files still exist (provider failure). */
    public boolean failReads;

    /** When true, taking permissions is refused (used for recovery-path tests). */
    public boolean failPermissionTakes;

    /** When true, every directory delete fails (used for delete-failure tests). */
    public boolean failDeleteDirectory;

    /**
     * When true, child URIs are document-style (parent + "/document/" + name), the shape
     * real SAF providers return: they cannot be produced by appending a name to the
     * parent URI, so tests catch callers that build child paths by concatenation.
     */
    public boolean documentStyleChildUris;

    public void grantPermission(@NonNull String uri) {
        permissions.add(uri);
    }

    public void revokePermission(@NonNull String uri) {
        permissions.remove(uri);
    }

    public void addDirectory(@NonNull String uri) {
        directories.putIfAbsent(uri, new LinkedHashMap<>());
    }

    public void forceTreeState(@NonNull String uri, @NonNull TreeState state) {
        forcedStates.put(uri, state);
    }

    public void clearForcedStates() {
        forcedStates.clear();
    }

    public void removeDirectory(@NonNull String uri) {
        String prefix = uri.endsWith("/") ? uri : uri + "/";
        directories.keySet().removeIf(key -> key.equals(uri) || key.startsWith(prefix));
    }

    public void restoreDirectory(@NonNull String uri, @NonNull Map<String, String> files) {
        directories.put(uri, new LinkedHashMap<>(files));
    }

    @Nullable
    public String fileContent(@NonNull String uri, @NonNull String fileName) {
        Map<String, String> files = directories.get(uri);
        return files == null ? null : files.get(fileName);
    }

    public int directoryCount() {
        return directories.size();
    }

    @NonNull
    @Override
    public TreeState checkTree(@NonNull String treeUri) {
        TreeState forced = forcedStates.get(treeUri);
        if (forced != null) {
            return forced;
        }
        if (!hasPersistablePermission(treeUri)) {
            return TreeState.NO_PERMISSION;
        }
        return directories.containsKey(treeUri) ? TreeState.OK : TreeState.MISSING;
    }

    @Override
    public boolean takePersistablePermission(@NonNull String treeUri) {
        if (failPermissionTakes) {
            return false;
        }
        permissions.add(treeUri);
        return true;
    }

    @Override
    public boolean hasPersistablePermission(@NonNull String treeUri) {
        for (String granted : permissions) {
            if (treeUri.equals(granted) || treeUri.startsWith(granted + "/")) {
                return true;
            }
        }
        return false;
    }

    @Override
    public void releasePersistablePermission(@NonNull String treeUri) {
        permissions.remove(treeUri);
    }

    @NonNull
    @Override
    public String describeTree(@NonNull String treeUri) {
        if (treeUri.startsWith(ROOT)) {
            String rest = treeUri.substring(ROOT.length());
            return rest.startsWith("/") ? rest.substring(1) : rest;
        }
        return treeUri;
    }

    @Nullable
    @Override
    public String getOrCreateDirectory(@NonNull String parentTreeUri, @NonNull String name) {
        String child = childUri(parentTreeUri, sanitize(name));
        addDirectory(child);
        return child;
    }

    @Nullable
    @Override
    public String createUniqueDirectory(@NonNull String parentTreeUri,
                                        @NonNull String desiredName) {
        String base = sanitize(desiredName);
        String candidate = childUri(parentTreeUri, base);
        int attempt = 1;
        while (directories.containsKey(candidate)) {
            attempt++;
            candidate = childUri(parentTreeUri, base + " " + attempt);
        }
        addDirectory(candidate);
        return candidate;
    }

    @Override
    public boolean deleteDirectory(@NonNull String treeUri) {
        if (failDeleteDirectory) {
            return false;
        }
        boolean existed = directories.containsKey(treeUri);
        removeDirectory(treeUri);
        return existed || !directories.containsKey(treeUri);
    }

    @Nullable
    @Override
    public String readFile(@NonNull String treeUri, @NonNull String fileName) {
        return failReads ? null : fileContent(treeUri, fileName);
    }

    @Nullable
    @Override
    public byte[] readFileBytes(@NonNull String parentTreeUri, @NonNull String fileName) {
        if (failReads) {
            return null;
        }
        String content = fileContent(parentTreeUri, fileName);
        // The fake stores content as text; ISO-8859-1 keeps byte↔char mapping lossless,
        // so tests can round-trip binary assets through the same map.
        return content == null
                ? null : content.getBytes(java.nio.charset.StandardCharsets.ISO_8859_1);
    }

    @Nullable
    @Override
    public String resolveChildDirectory(@NonNull String parentTreeUri, @NonNull String name) {
        String child = childUri(parentTreeUri, name);
        return directories.containsKey(child) ? child : null;
    }

    @Override
    public boolean writeFileAtomic(@NonNull String treeUri, @NonNull String fileName,
                                   @NonNull String content) {
        if (failWrites) {
            return false;
        }
        Map<String, String> files = directories.get(treeUri);
        if (files == null) {
            return false;
        }
        files.put(fileName, content);
        return true;
    }

    @Override
    public boolean writeFileBytes(@NonNull String treeUri, @NonNull String fileName,
                                  @NonNull byte[] bytes) {
        if (failWrites || failBinaryWrites) {
            return false;
        }
        Map<String, String> files = directories.get(treeUri);
        if (files == null) {
            return false;
        }
        // Mirror readFileBytes: ISO-8859-1 is a lossless byte-to-char mapping.
        files.put(fileName, new String(bytes, java.nio.charset.StandardCharsets.ISO_8859_1));
        return true;
    }

    @Override
    public boolean fileExists(@NonNull String treeUri, @NonNull String fileName) {
        Map<String, String> files = directories.get(treeUri);
        return files != null && files.containsKey(fileName);
    }

    @Override
    public boolean deleteFile(@NonNull String treeUri, @NonNull String fileName) {
        Map<String, String> files = directories.get(treeUri);
        return files != null && files.remove(fileName) != null;
    }

    @Nullable
    @Override
    public String renameDocument(@NonNull String parentTreeUri, @NonNull String currentName,
                                 @NonNull String newName) {
        // Refuse to overwrite another document with the same name.
        if (findChildIn(parentTreeUri, currentName) == null
                || findChildIn(parentTreeUri, newName) != null) {
            return null;
        }
        String oldUri = childUri(parentTreeUri, currentName);
        String newUri = childUri(parentTreeUri, newName);
        if (directories.containsKey(oldUri)) {
            directories.put(newUri, directories.remove(oldUri));
        }
        String prefix = oldUri.endsWith("/") ? oldUri : oldUri + "/";
        for (Map.Entry<String, Map<String, String>> entry
                : new ArrayList<>(directories.entrySet())) {
            String key = entry.getKey();
            if (key.startsWith(prefix)) {
                String movedKey = newUri + "/" + key.substring(prefix.length());
                directories.put(movedKey, entry.getValue());
                directories.remove(key);
            }
        }
        Map<String, String> files = directories.get(parentTreeUri);
        if (files != null && files.containsKey(currentName)) {
            files.put(newName, files.remove(currentName));
        }
        return newUri;
    }

    @Nullable
    @Override
    public String copyChild(@NonNull String sourceParentUri, @NonNull String sourceName,
                            @NonNull String targetParentUri) {
        String source = childUri(sourceParentUri, sourceName);
        // Copying a folder into itself or its own subtree would nest it recursively,
        // mirroring the move guard above.
        String sourceAsDir = source.endsWith("/") ? source : source + "/";
        if (targetParentUri.equals(source) || targetParentUri.startsWith(sourceAsDir)) {
            return null;
        }
        String target = childUri(targetParentUri, sourceName);
        // Never overwrite an existing document at the destination.
        if (findChildIn(sourceParentUri, sourceName) == null
                || findChildIn(targetParentUri, sourceName) != null) {
            return null;
        }
        Map<String, String> sourceFiles = directories.get(sourceParentUri);
        if (sourceFiles != null && sourceFiles.containsKey(sourceName)) {
            Map<String, String> targetFiles = directories.get(targetParentUri);
            if (targetFiles == null) {
                return null;
            }
            targetFiles.put(sourceName, sourceFiles.get(sourceName));
            return target;
        }
        if (directories.containsKey(source)) {
            // Deep copy the folder: the directory key plus every nested key, each with
            // its own file map, so the copy carries the same content as the original.
            String prefix = source.endsWith("/") ? source : source + "/";
            for (String key : new ArrayList<>(directories.keySet())) {
                String destination;
                if (key.equals(source)) {
                    destination = target;
                } else if (key.startsWith(prefix)) {
                    destination = target + "/" + key.substring(prefix.length());
                } else {
                    continue;
                }
                Map<String, String> original = directories.get(key);
                directories.putIfAbsent(destination,
                        original == null ? new LinkedHashMap<>() : new LinkedHashMap<>(original));
            }
            return target;
        }
        return null;
    }

    @Nullable
    @Override
    public String moveChild(@NonNull String sourceParentUri, @NonNull String sourceName,
                            @NonNull String targetParentUri) {
        String source = childUri(sourceParentUri, sourceName);
        // Moving a folder into itself or its own subtree would orphan the target.
        String sourceAsDir = source.endsWith("/") ? source : source + "/";
        if (targetParentUri.equals(source) || targetParentUri.startsWith(sourceAsDir)) {
            return null;
        }
        if (findChildIn(sourceParentUri, sourceName) == null
                || findChildIn(targetParentUri, sourceName) != null) {
            return null;
        }
        String target = childUri(targetParentUri, sourceName);
        Map<String, String> sourceFiles = directories.get(sourceParentUri);
        if (sourceFiles != null && sourceFiles.containsKey(sourceName)) {
            Map<String, String> targetFiles = directories.get(targetParentUri);
            if (targetFiles == null) {
                return null;
            }
            targetFiles.put(sourceName, sourceFiles.remove(sourceName));
            return target;
        }
        if (directories.containsKey(source)) {
            directories.put(target, directories.remove(source));
            String prefix = source.endsWith("/") ? source : source + "/";
            for (String key : new ArrayList<>(directories.keySet())) {
                if (key.startsWith(prefix)) {
                    directories.put(target + "/" + key.substring(prefix.length()),
                            directories.remove(key));
                }
            }
            return target;
        }
        return null;
    }

    @Override
    public long fileSizeBytes(@NonNull String parentTreeUri, @NonNull String fileName) {
        String content = fileContent(parentTreeUri, fileName);
        return content == null ? -1 : content.getBytes(java.nio.charset.StandardCharsets.UTF_8).length;
    }

    @Nullable
    private Map<String, String> findChildIn(@NonNull String parentTreeUri,
                                            @NonNull String name) {
        Map<String, String> files = directories.get(parentTreeUri);
        if (files != null && files.containsKey(name)) {
            return files;
        }
        String uri = childUri(parentTreeUri, name);
        return directories.containsKey(uri) ? directories.get(uri) : null;
    }

    @NonNull
    @Override
    public List<Child> listChildren(@NonNull String treeUri) {
        List<Child> children = new ArrayList<>();
        Map<String, String> files = directories.get(treeUri);
        if (files != null) {
            for (String fileName : files.keySet()) {
                children.add(new Child(fileName, false, treeUri));
            }
        }
        String prefix = treeUri.endsWith("/") ? treeUri : treeUri + "/";
        for (String key : directories.keySet()) {
            if (!key.startsWith(prefix)) {
                continue;
            }
            String rest = key.substring(prefix.length());
            if (rest.isEmpty()) {
                continue;
            }
            String childName;
            if (documentStyleChildUris) {
                // Direct children appear as "/document/<name>"; deeper folders keep
                // their own "/document/" segment inside the remainder.
                if (!rest.startsWith("document/")) {
                    continue;
                }
                childName = rest.substring("document/".length());
                if (childName.isEmpty() || childName.contains("/")) {
                    continue;
                }
            } else {
                if (rest.contains("/")) {
                    continue;
                }
                childName = rest;
            }
            children.add(new Child(childName, true, treeUri));
        }
        return children;
    }

    @NonNull
    private String childUri(@NonNull String parent, @NonNull String name) {
        String base = parent.endsWith("/") ? parent : parent + "/";
        return documentStyleChildUris ? base + "document/" + name : base + name;
    }

    @NonNull
    private static String sanitize(@NonNull String name) {
        String cleaned = name.replaceAll("[\\\\/:*?\"<>|]", "_").trim();
        return cleaned.isEmpty() ? "Workspace" : cleaned;
    }
}

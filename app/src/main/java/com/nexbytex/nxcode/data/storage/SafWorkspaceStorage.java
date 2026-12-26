package com.nexbytex.nxcode.data.storage;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.UriPermission;
import android.database.Cursor;
import android.net.Uri;
import android.provider.DocumentsContract;
import android.text.TextUtils;

import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * SAF implementation of {@link WorkspaceStorage} built on {@link DocumentsContract}.
 * Never exposes raw filesystem paths; everything goes through content:// tree URIs with
 * persisted URI permissions.
 */
public final class SafWorkspaceStorage implements WorkspaceStorage, WorkspaceFileOps {

    private static final int MAX_UNIQUE_ATTEMPTS = 50;

    private final Context context;

    public SafWorkspaceStorage(@NonNull Context context) {
        this.context = context.getApplicationContext();
    }

    @NonNull
    @Override
    public TreeState checkTree(@NonNull String treeUri) {
        Uri uri = parse(treeUri);
        if (uri == null) {
            return TreeState.ERROR;
        }
        if (!hasPersistablePermission(treeUri)) {
            return TreeState.NO_PERMISSION;
        }
        try {
            // Works for both root tree URIs and child document URIs.
            Uri document = toDocumentUri(uri);
            try (Cursor cursor = context.getContentResolver().query(
                    document, null, null, null, null)) {
                if (cursor == null) {
                    // Providers return null when they cannot answer; that is a temporary
                    // failure, not proof that the folder was deleted.
                    return TreeState.ERROR;
                }
                return cursor.moveToFirst() ? TreeState.OK : TreeState.MISSING;
            }
        } catch (SecurityException e) {
            return TreeState.NO_PERMISSION;
        } catch (RuntimeException e) {
            return TreeState.ERROR;
        }
    }

    @Override
    public boolean takePersistablePermission(@NonNull String treeUri) {
        Uri uri = parse(treeUri);
        if (uri == null) {
            return false;
        }
        if (hasPersistablePermission(treeUri)) {
            // Child document URIs inherit the grant of their persisted parent tree.
            return true;
        }
        try {
            context.getContentResolver().takePersistableUriPermission(uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
            return true;
        } catch (SecurityException e) {
            return false;
        }
    }

    @Override
    public boolean hasPersistablePermission(@NonNull String treeUri) {
        Uri uri = parse(treeUri);
        if (uri == null) {
            return false;
        }
        for (UriPermission permission : context.getContentResolver()
                .getPersistedUriPermissions()) {
            if (!permission.isReadPermission() || !permission.isWritePermission()) {
                continue;
            }
            String granted = permission.getUri().toString();
            // Exact match, or a descendant of a persisted tree (the grant covers children).
            if (treeUri.equals(granted) || treeUri.startsWith(granted + "/")) {
                return true;
            }
            if (uri.equals(permission.getUri())) {
                return true;
            }
        }
        return false;
    }

    @Override
    public void releasePersistablePermission(@NonNull String treeUri) {
        Uri uri = parse(treeUri);
        if (uri == null) {
            return;
        }
        try {
            context.getContentResolver().releasePersistableUriPermission(uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
        } catch (SecurityException ignored) {
            // Already released or never held.
        }
    }

    @NonNull
    @Override
    public String describeTree(@NonNull String treeUri) {
        Uri uri = parse(treeUri);
        if (uri == null) {
            return treeUri;
        }
        try {
            // Prefer the document id: it carries the full path for child URIs.
            String documentId = documentIdOf(uri);
            int colon = documentId.indexOf(':');
            if (colon >= 0) {
                String volume = documentId.substring(0, colon);
                String path = documentId.substring(colon + 1);
                if ("primary".equalsIgnoreCase(volume)) {
                    return path.isEmpty() ? documentId : path;
                }
                return volume + "/" + path;
            }
            if (!documentId.isEmpty()) {
                return documentId;
            }
        } catch (RuntimeException ignored) {
            // Fall through to raw value.
        }
        return treeUri;
    }

    @Nullable
    @Override
    public String getOrCreateDirectory(@NonNull String parentTreeUri, @NonNull String name) {
        Child existing = findChild(parentTreeUri, name);
        if (existing != null) {
            if (existing.isDirectory) {
                return childTreeUri(parentTreeUri, existing.documentId).toString();
            }
            return null;
        }
        Uri created = createDocument(parentTreeUri, DocumentsContract.Document.MIME_TYPE_DIR, name);
        if (created == null) {
            return null;
        }
        Uri parent = parse(parentTreeUri);
        if (parent == null) {
            return null;
        }
        return rebuildTreeUri(parent, created).toString();
    }

    @Nullable
    @Override
    public String createUniqueDirectory(@NonNull String parentTreeUri,
                                        @NonNull String desiredName) {
        String base = sanitizeName(desiredName);
        for (int attempt = 0; attempt < MAX_UNIQUE_ATTEMPTS; attempt++) {
            String candidate = attempt == 0 ? base : base + " " + (attempt + 1);
            if (findChild(parentTreeUri, candidate) == null) {
                return getOrCreateDirectory(parentTreeUri, candidate);
            }
        }
        return null;
    }

    @Override
    public boolean deleteDirectory(@NonNull String treeUri) {
        Uri uri = parse(treeUri);
        if (uri == null) {
            return false;
        }
        try {
            Uri document = toDocumentUri(uri);
            return DocumentsContract.deleteDocument(context.getContentResolver(), document);
        } catch (IOException | RuntimeException e) {
            return false;
        }
    }

    @Nullable
    @Override
    public String readFile(@NonNull String treeUri, @NonNull String fileName) {
        byte[] bytes = readFileBytes(treeUri, fileName);
        return bytes == null ? null : new String(bytes, StandardCharsets.UTF_8);
    }

    @Nullable
    @Override
    public byte[] readFileBytes(@NonNull String parentTreeUri, @NonNull String fileName) {
        Child child = findChild(parentTreeUri, fileName);
        if (child == null || child.isDirectory) {
            return null;
        }
        Uri document = childDocumentUri(parentTreeUri, child.documentId);
        try (InputStream in = context.getContentResolver().openInputStream(document)) {
            if (in == null) {
                return null;
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int read;
            while ((read = in.read(buffer)) != -1) {
                out.write(buffer, 0, read);
            }
            return out.toByteArray();
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    @Nullable
    @Override
    public String resolveChildDirectory(@NonNull String parentTreeUri, @NonNull String name) {
        Child child = findChild(parentTreeUri, name);
        if (child == null || !child.isDirectory) {
            return null;
        }
        return childTreeUri(parentTreeUri, child.documentId).toString();
    }

    @Override
    public boolean writeFileAtomic(@NonNull String treeUri, @NonNull String fileName,
                                   @NonNull String content) {
        return writeFileBytes(treeUri, fileName, content.getBytes(StandardCharsets.UTF_8));
    }

    @Override
    public boolean writeFileBytes(@NonNull String treeUri, @NonNull String fileName,
                                  @NonNull byte[] bytes) {
        // Write in place when the file already exists; only create it when absent.
        // The existing file is never deleted first: delete-then-recreate destroyed
        // the original when the recreate or read-back failed, and an undeletable
        // original made the provider auto-rename the new copy so the read-back
        // compared the wrong document. SAF has no portable atomic rename, so the
        // write is verified by read-back; a file created here and found mismatched
        // is cleaned up, while a pre-existing file keeps its previous content on
        // any failure.
        boolean createdHere = false;
        Child file = findChild(treeUri, fileName);
        if (file != null) {
            if (file.isDirectory) {
                return false;
            }
        } else {
            file = createChildDocument(treeUri, fileName, mimeFor(fileName));
            if (file == null) {
                return false;
            }
            createdHere = true;
        }
        if (!writeContent(treeUri, file.documentId, bytes)) {
            if (createdHere) {
                deleteFileQuietly(treeUri, fileName);
            }
            return false;
        }
        byte[] readBack = readFileBytes(treeUri, fileName);
        if (!Arrays.equals(bytes, readBack)) {
            if (createdHere) {
                deleteFileQuietly(treeUri, fileName);
            }
            return false;
        }
        return true;
    }

    @NonNull
    private static String mimeFor(@NonNull String fileName) {
        if (fileName.endsWith(".json")) {
            return "application/json";
        }
        if (fileName.endsWith(".html") || fileName.endsWith(".htm")) {
            return "text/html";
        }
        if (fileName.endsWith(".txt")) {
            return "text/plain";
        }
        return "application/octet-stream";
    }

    @Override
    public boolean fileExists(@NonNull String treeUri, @NonNull String fileName) {
        return findChild(treeUri, fileName) != null;
    }

    @Override
    public boolean deleteFile(@NonNull String treeUri, @NonNull String fileName) {
        return deleteFileQuietly(treeUri, fileName);
    }

    private boolean deleteFileQuietly(@NonNull String treeUri, @NonNull String fileName) {
        Child child = findChild(treeUri, fileName);
        if (child == null) {
            return true;
        }
        try {
            Uri document = childDocumentUri(treeUri, child.documentId);
            return DocumentsContract.deleteDocument(context.getContentResolver(), document);
        } catch (IOException | RuntimeException e) {
            return false;
        }
    }

    private boolean writeContent(@NonNull String treeUri, @NonNull String documentId,
                                 @NonNull byte[] bytes) {
        Uri document = childDocumentUri(treeUri, documentId);
        OutputStream out = null;
        try {
            try {
                out = context.getContentResolver().openOutputStream(document, "wt");
            } catch (IOException | SecurityException first) {
                out = context.getContentResolver().openOutputStream(document);
            }
            if (out == null) {
                return false;
            }
            out.write(bytes);
            out.flush();
            return true;
        } catch (IOException | RuntimeException e) {
            return false;
        } finally {
            closeQuietly(out);
        }
    }

    @Nullable
    private Child createChildDocument(@NonNull String parentTreeUri, @NonNull String name,
                                      @NonNull String mimeType) {
        Uri created = createDocument(parentTreeUri, mimeType, name);
        if (created == null) {
            return null;
        }
        return new Child(lastPathSegment(created), name, mimeType);
    }

    @Nullable
    private Uri createDocument(@NonNull String parentTreeUri, @NonNull String mimeType,
                               @NonNull String name) {
        Uri parent = parse(parentTreeUri);
        if (parent == null) {
            return null;
        }
        try {
            Uri parentDocument = toDocumentUri(parent);
            Uri created = DocumentsContract.createDocument(
                    context.getContentResolver(), parentDocument, mimeType, name);
            if (created == null) {
                return null;
            }
            return rebuildTreeUri(parent, created);
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    @NonNull
    @Override
    public List<WorkspaceStorage.Child> listChildren(@NonNull String treeUri) {
        List<WorkspaceStorage.Child> children = new ArrayList<>();
        Uri parent = parse(treeUri);
        if (parent == null) {
            return children;
        }
        try {
            String parentDocId = documentIdOf(parent);
            Uri childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(parent,
                    parentDocId);
            try (Cursor cursor = context.getContentResolver().query(
                    childrenUri, null, null, null, null)) {
                if (cursor == null) {
                    return children;
                }
                int nameIndex = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME);
                int mimeIndex = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE);
                while (cursor.moveToNext()) {
                    String name = nameIndex >= 0 ? cursor.getString(nameIndex) : null;
                    if (name == null) {
                        continue;
                    }
                    String mime = mimeIndex >= 0 ? cursor.getString(mimeIndex) : null;
                    children.add(new WorkspaceStorage.Child(name,
                            DocumentsContract.Document.MIME_TYPE_DIR.equals(mime), treeUri));
                }
            }
        } catch (RuntimeException e) {
            // Unreadable directory: the explorer shows an empty listing instead of crashing.
        }
        return children;
    }

    @Nullable
    @Override
    public String renameDocument(@NonNull String parentTreeUri, @NonNull String currentName,
                                 @NonNull String newName) {
        Child child = findChild(parentTreeUri, currentName);
        if (child == null) {
            return null;
        }
        // Never let a rename overwrite another document with the same name.
        if (findChild(parentTreeUri, newName) != null) {
            return null;
        }
        Uri parent = parse(parentTreeUri);
        if (parent == null) {
            return null;
        }
        try {
            Uri document = childTreeUri(parentTreeUri, child.documentId);
            Uri renamed = DocumentsContract.renameDocument(
                    context.getContentResolver(), document, newName);
            if (renamed == null) {
                return null;
            }
            return rebuildTreeUri(parent, renamed).toString();
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    @Nullable
    @Override
    public String copyChild(@NonNull String sourceParentUri, @NonNull String sourceName,
                            @NonNull String targetParentUri) {
        Child source = findChild(sourceParentUri, sourceName);
        if (source == null) {
            return null;
        }
        // Copying a folder into itself or its own subtree is undefined for providers
        // (recursion or a provider error), exactly like the move case below.
        if (source.isDirectory) {
            String sourceUri = childTreeUri(sourceParentUri, source.documentId).toString();
            if (targetParentUri.equals(sourceUri)
                    || isDescendantUri(targetParentUri, sourceUri)) {
                return null;
            }
        }
        // Never overwrite an existing document at the destination.
        if (findChild(targetParentUri, sourceName) != null) {
            return null;
        }
        Uri parent = parse(targetParentUri);
        if (parent == null) {
            return null;
        }
        try {
            Uri document = childTreeUri(sourceParentUri, source.documentId);
            Uri copied = DocumentsContract.copyDocument(
                    context.getContentResolver(), document, parent);
            if (copied == null) {
                return null;
            }
            return rebuildTreeUri(parent, copied).toString();
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    @Nullable
    @Override
    public String moveChild(@NonNull String sourceParentUri, @NonNull String sourceName,
                            @NonNull String targetParentUri) {
        Child source = findChild(sourceParentUri, sourceName);
        if (source == null) {
            return null;
        }
        // Moving a folder into itself or its own subtree would orphan the target.
        if (source.isDirectory
                && (targetParentUri.equals(childTreeUri(sourceParentUri, source.documentId)
                        .toString())
                || isDescendantUri(targetParentUri,
                        childTreeUri(sourceParentUri, source.documentId).toString()))) {
            return null;
        }
        // Never overwrite an existing document at the destination.
        if (findChild(targetParentUri, sourceName) != null) {
            return null;
        }
        Uri parent = parse(targetParentUri);
        if (parent == null) {
            return null;
        }
        try {
            Uri sourceParent = parse(sourceParentUri);
            if (sourceParent == null) {
                return null;
            }
            Uri sourceParentDocument = toDocumentUri(sourceParent);
            Uri document = childTreeUri(sourceParentUri, source.documentId);
            Uri moved = DocumentsContract.moveDocument(
                    context.getContentResolver(), document, sourceParentDocument, parent);
            if (moved == null) {
                return null;
            }
            return rebuildTreeUri(parent, moved).toString();
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    @Override
    public long fileSizeBytes(@NonNull String parentTreeUri, @NonNull String fileName) {
        Child child = findChild(parentTreeUri, fileName);
        if (child == null || child.isDirectory) {
            return -1;
        }
        try {
            Uri document = childTreeUri(parentTreeUri, child.documentId);
            try (Cursor cursor = context.getContentResolver().query(
                    document, null, null, null, null)) {
                if (cursor != null && cursor.moveToFirst()) {
                    int index = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE);
                    if (index >= 0 && !cursor.isNull(index)) {
                        return cursor.getLong(index);
                    }
                }
            }
        } catch (RuntimeException ignored) {
            // Size is optional metadata; report unknown.
        }
        return -1;
    }

    /** True when {@code candidateUri} lives at or below {@code ancestorUri}. */
    private static boolean isDescendantUri(@NonNull String candidateUri,
                                           @NonNull String ancestorUri) {
        String ancestor = ancestorUri.endsWith("/") ? ancestorUri : ancestorUri + "/";
        return candidateUri.startsWith(ancestor);
    }

    @Nullable
    private Child findChild(@NonNull String parentTreeUri, @NonNull String name) {
        Uri parent = parse(parentTreeUri);
        if (parent == null) {
            return null;
        }
        try {
            String parentDocId = documentIdOf(parent);
            Uri children = DocumentsContract.buildChildDocumentsUriUsingTree(parent, parentDocId);
            try (Cursor cursor = context.getContentResolver().query(
                    children, null, null, null, null)) {
                if (cursor == null) {
                    return null;
                }
                int idIndex = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID);
                int nameIndex = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME);
                int mimeIndex = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE);
                while (cursor.moveToNext()) {
                    String childName = nameIndex >= 0 ? cursor.getString(nameIndex) : null;
                    if (name.equals(childName)) {
                        String documentId = idIndex >= 0 ? cursor.getString(idIndex) : null;
                        String mime = mimeIndex >= 0 ? cursor.getString(mimeIndex) : null;
                        if (documentId == null) {
                            return null;
                        }
                        boolean directory = DocumentsContract.Document.MIME_TYPE_DIR.equals(mime);
                        return new Child(documentId, childName == null ? name : childName,
                                mime == null ? "" : mime, directory);
                    }
                }
            }
            return null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    @NonNull
    private Uri childTreeUri(@NonNull String parentTreeUri, @NonNull String documentId) {
        Uri parent = parse(parentTreeUri);
        if (parent == null) {
            return Uri.parse(parentTreeUri);
        }
        return DocumentsContract.buildDocumentUriUsingTree(parent, documentId);
    }

    @NonNull
    private Uri childDocumentUri(@NonNull String parentTreeUri, @NonNull String documentId) {
        return childTreeUri(parentTreeUri, documentId);
    }

    @NonNull
    private Uri toDocumentUri(@NonNull Uri treeUri) {
        try {
            // Already a document URI (content://.../tree/<id>/document/<id>).
            DocumentsContract.getDocumentId(treeUri);
            return treeUri;
        } catch (RuntimeException ignored) {
            // Root tree URI: fall through and resolve its document form.
        }
        String documentId;
        try {
            documentId = DocumentsContract.getTreeDocumentId(treeUri);
        } catch (RuntimeException e) {
            documentId = lastPathSegment(treeUri);
        }
        return DocumentsContract.buildDocumentUriUsingTree(treeUri, documentId);
    }

    /**
     * Resolves the document id a URI points at: the child document id when present,
     * otherwise the tree's own document id (root tree URIs).
     */
    @NonNull
    private String documentIdOf(@NonNull Uri uri) {
        try {
            return DocumentsContract.getDocumentId(uri);
        } catch (RuntimeException ignored) {
            // No document segment; try the tree segment.
        }
        try {
            return DocumentsContract.getTreeDocumentId(uri);
        } catch (RuntimeException e) {
            return lastPathSegment(uri);
        }
    }

    @NonNull
    private Uri rebuildTreeUri(@NonNull Uri parentTree, @NonNull Uri createdDocument) {
        try {
            String documentId = DocumentsContract.getDocumentId(createdDocument);
            return DocumentsContract.buildDocumentUriUsingTree(parentTree, documentId);
        } catch (RuntimeException e) {
            return createdDocument;
        }
    }

    @NonNull
    private String lastPathSegment(@NonNull Uri uri) {
        String segment = uri.getLastPathSegment();
        return segment == null ? "" : segment;
    }

    @Nullable
    private Uri parse(@NonNull String value) {
        if (TextUtils.isEmpty(value)) {
            return null;
        }
        try {
            return Uri.parse(value);
        } catch (RuntimeException e) {
            return null;
        }
    }

    @NonNull
    private static String sanitizeName(@NonNull String desiredName) {
        String trimmed = desiredName == null ? "" : desiredName.trim();
        String sanitized = trimmed.replaceAll("[\\\\/:*?\"<>|]", "_");
        if (sanitized.isEmpty()) {
            sanitized = "Workspace";
        }
        if (sanitized.length() > 100) {
            sanitized = sanitized.substring(0, 100);
        }
        return sanitized;
    }

    private static void closeQuietly(@Nullable Closeable closeable) {
        if (closeable != null) {
            try {
                closeable.close();
            } catch (IOException ignored) {
                // Best effort.
            }
        }
    }

    private static final class Child {
        final String documentId;
        final String name;
        final String mimeType;
        final boolean isDirectory;

        Child(String documentId, String name, String mimeType) {
            this(documentId, name, mimeType,
                    DocumentsContract.Document.MIME_TYPE_DIR.equals(mimeType));
        }

        Child(String documentId, String name, String mimeType, boolean directory) {
            this.documentId = documentId;
            this.name = name;
            this.mimeType = mimeType;
            this.isDirectory = directory;
        }
    }
}

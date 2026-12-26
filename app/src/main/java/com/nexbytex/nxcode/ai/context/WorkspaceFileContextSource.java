package com.nexbytex.nxcode.ai.context;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.nexbytex.nxcode.ai.AiContextKind;
import com.nexbytex.nxcode.data.storage.TreeState;
import com.nexbytex.nxcode.data.storage.WorkspaceStorage;

import java.nio.charset.StandardCharsets;
import java.util.Objects;

/**
 * Context from <b>one explicitly named workspace file</b>. There is no
 * scanning, no listing and no traversal: the source reads exactly the file it
 * was constructed with, through the existing storage abstraction.
 *
 * <p>Permission boundary: the tree is checked with
 * {@link WorkspaceStorage#checkTree(String)} before any read, so a missing or
 * revoked SAF permission yields {@link ContextReadResult#noPermission()} and
 * nothing is read. Files whose names obviously hold secrets
 * ({@link SensitiveFileNames}) are refused before storage is touched at all.
 * Content URIs never leave this class — descriptions and ids carry the file
 * name (or relative path) only.</p>
 *
 * <p>With {@code validateFileType} the source additionally refuses unknown or
 * binary formats before reading and sniffs the bytes it does read, so a
 * mislabelled asset is reported as {@link ContextReadResult#unsupported()}
 * instead of being decoded into replacement characters.</p>
 */
public final class WorkspaceFileContextSource implements AssemblableContextSource {

    private final String workspaceId;
    private final WorkspaceStorage storage;
    private final String parentTreeUri;
    private final String fileName;
    @Nullable
    private final String relativePath;
    private final boolean validateFileType;

    public WorkspaceFileContextSource(@NonNull String workspaceId,
                                      @NonNull WorkspaceStorage storage,
                                      @NonNull String parentTreeUri,
                                      @NonNull String fileName) {
        this(workspaceId, storage, parentTreeUri, fileName, null, false);
    }

    /**
     * @param relativePath   workspace-relative path for the label, or
     *                       {@code null} to use the bare file name
     * @param validateFileType whether to enforce the text-format allow-list
     *                       and binary sniffing
     */
    public WorkspaceFileContextSource(@NonNull String workspaceId,
                                      @NonNull WorkspaceStorage storage,
                                      @NonNull String parentTreeUri,
                                      @NonNull String fileName,
                                      @Nullable String relativePath,
                                      boolean validateFileType) {
        this.workspaceId = Objects.requireNonNull(workspaceId, "workspaceId");
        this.storage = Objects.requireNonNull(storage, "storage");
        this.parentTreeUri = Objects.requireNonNull(parentTreeUri, "parentTreeUri");
        this.fileName = Objects.requireNonNull(fileName, "fileName");
        this.relativePath = relativePath == null || relativePath.trim().isEmpty()
                ? null
                : relativePath.trim();
        this.validateFileType = validateFileType;
    }

    @NonNull
    @Override
    public String getId() {
        return "workspace.file:" + label();
    }

    @NonNull
    @Override
    public AiContextKind getKind() {
        return AiContextKind.WORKSPACE;
    }

    @NonNull
    @Override
    public String getWorkspaceId() {
        return workspaceId;
    }

    /** Log-safe label: relative path or file name only, never content or URIs. */
    @NonNull
    @Override
    public String getDescription() {
        return "Workspace file " + label();
    }

    @NonNull
    @Override
    public ContextReadResult readContent() {
        if (SensitiveFileNames.isSensitive(fileName)) {
            return ContextReadResult.excluded();
        }
        if (validateFileType && !AiContextFileTypes.isSupported(fileName)) {
            return ContextReadResult.unsupported();
        }
        TreeState state = storage.checkTree(parentTreeUri);
        switch (state) {
            case OK:
                break;
            case MISSING:
                return ContextReadResult.missing();
            case NO_PERMISSION:
                return ContextReadResult.noPermission();
            case ERROR:
            default:
                return ContextReadResult.unreadable();
        }
        if (!validateFileType) {
            String content = storage.readFile(parentTreeUri, fileName);
            return content == null
                    ? ContextReadResult.missing()
                    : ContextReadResult.ok(content);
        }
        byte[] bytes = storage.readFileBytes(parentTreeUri, fileName);
        if (bytes == null) {
            return ContextReadResult.missing();
        }
        if (AiContextFileTypes.looksBinary(bytes)) {
            return ContextReadResult.unsupported();
        }
        return ContextReadResult.ok(new String(bytes, StandardCharsets.UTF_8));
    }

    @NonNull
    private String label() {
        return relativePath == null ? fileName : relativePath;
    }
}

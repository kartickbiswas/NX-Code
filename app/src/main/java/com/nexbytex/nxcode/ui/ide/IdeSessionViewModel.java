package com.nexbytex.nxcode.ui.ide;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.ViewModel;

import java.util.Objects;

/**
 * Shell-scoped IDE session state shared by the Files and Editor panels. The explorer
 * publishes the folder it is currently showing, so a new editor document can be saved in
 * that folder (including nested folders) instead of always landing in the workspace root.
 * The editor publishes each confirmed file write so the explorer can refresh the folder
 * that actually changed.
 */
public class IdeSessionViewModel extends ViewModel {

    private final MutableLiveData<FolderContext> folderContext = new MutableLiveData<>(null);
    /** One-shot editor write notification; null when nothing is pending. */
    private final MutableLiveData<FileChange> fileChangeEvent = new MutableLiveData<>(null);

    /** Folder currently shown by the explorer, or null when it has not resolved one yet. */
    @NonNull
    public LiveData<FolderContext> getFolderContext() {
        return folderContext;
    }

    /** Publishes the explorer's folder; an unavailable folder carries a null URI. */
    public void setFolderContext(@Nullable FolderContext context) {
        if (!Objects.equals(context, folderContext.getValue())) {
            folderContext.setValue(context);
        }
    }

    /** One-shot notification that the editor wrote a file; clear after consuming. */
    @NonNull
    public LiveData<FileChange> getFileChangeEvent() {
        return fileChangeEvent;
    }

    public void notifyFileChanged(@NonNull String workspaceId, @NonNull String parentTreeUri,
                                  @NonNull String fileName) {
        fileChangeEvent.setValue(new FileChange(workspaceId, parentTreeUri, fileName));
    }

    public void clearFileChangeEvent() {
        if (fileChangeEvent.getValue() != null) {
            fileChangeEvent.setValue(null);
        }
    }

    /**
     * The explorer's current folder. {@code folderUri} is null when the folder is known
     * but cannot be resolved (deleted, renamed, or storage access revoked); a null
     * {@code FolderContext} itself means the explorer has no folder to report yet.
     */
    public static final class FolderContext {
        private final String workspaceId;
        @Nullable
        private final String folderUri;
        private final String path;

        public FolderContext(@NonNull String workspaceId, @Nullable String folderUri,
                             @NonNull String path) {
            this.workspaceId = workspaceId;
            this.folderUri = folderUri == null || folderUri.isEmpty() ? null : folderUri;
            this.path = path;
        }

        @NonNull
        public String getWorkspaceId() {
            return workspaceId;
        }

        /** Tree URI of the folder, or null when it is unavailable. */
        @Nullable
        public String getFolderUri() {
            return folderUri;
        }

        /** Path below the workspace root; empty means the root itself. */
        @NonNull
        public String getPath() {
            return path;
        }

        public boolean isAvailable() {
            return folderUri != null;
        }

        public boolean belongsTo(@NonNull String workspaceId) {
            return this.workspaceId.equals(workspaceId);
        }

        @Override
        public boolean equals(Object other) {
            if (this == other) {
                return true;
            }
            if (!(other instanceof FolderContext)) {
                return false;
            }
            FolderContext that = (FolderContext) other;
            return workspaceId.equals(that.workspaceId)
                    && Objects.equals(folderUri, that.folderUri)
                    && path.equals(that.path);
        }

        @Override
        public int hashCode() {
            return Objects.hash(workspaceId, folderUri, path);
        }
    }

    /** One file write that the explorer may need to reflect. */
    public static final class FileChange {
        private final String workspaceId;
        private final String parentTreeUri;
        private final String fileName;

        public FileChange(@NonNull String workspaceId, @NonNull String parentTreeUri,
                          @NonNull String fileName) {
            this.workspaceId = workspaceId;
            this.parentTreeUri = parentTreeUri;
            this.fileName = fileName;
        }

        @NonNull
        public String getWorkspaceId() {
            return workspaceId;
        }

        @NonNull
        public String getParentTreeUri() {
            return parentTreeUri;
        }

        @NonNull
        public String getFileName() {
            return fileName;
        }

        /** True when this write landed in the given workspace folder. */
        public boolean targets(@NonNull String workspaceId, @NonNull String folderUri) {
            return this.workspaceId.equals(workspaceId)
                    && parentTreeUri.equals(folderUri);
        }
    }
}

package com.nexbytex.nxcode.ui.explorer;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;

import com.nexbytex.nxcode.R;
import com.nexbytex.nxcode.data.storage.WorkspaceStorage;

import java.util.LinkedHashSet;
import java.util.Set;

/**
 * Creates one file or folder below an existing folder through the storage abstraction.
 *
 * <p>The name is validated against a fresh provider listing at creation time, not only
 * against the dialog's cached names, so a file or folder that appeared in the meantime
 * is reported as a duplicate instead of being overwritten. A second existence check
 * immediately before the write narrows the remaining race. File content is written
 * through {@link WorkspaceStorage#writeFileAtomic}; folder URIs always come from the
 * provider. All methods are blocking and must run off the main thread.
 */
public final class WorkspaceEntryCreator {

    public enum Outcome {
        CREATED,
        INVALID_NAME,
        DUPLICATE,
        FAILED
    }

    public static final class Result {
        private final Outcome outcome;
        @StringRes
        private final int messageRes;
        @Nullable
        private final String directoryUri;

        private Result(@NonNull Outcome outcome, @StringRes int messageRes,
                       @Nullable String directoryUri) {
            this.outcome = outcome;
            this.messageRes = messageRes;
            this.directoryUri = directoryUri;
        }

        public boolean isCreated() {
            return outcome == Outcome.CREATED;
        }

        @NonNull
        public Outcome getOutcome() {
            return outcome;
        }

        @StringRes
        public int getMessageRes() {
            return messageRes;
        }

        /** Provider tree URI of a created folder, or null for files and failures. */
        @Nullable
        public String getDirectoryUri() {
            return directoryUri;
        }

        public boolean isNameProblem() {
            return outcome == Outcome.INVALID_NAME || outcome == Outcome.DUPLICATE;
        }
    }

    private WorkspaceEntryCreator() {
    }

    /** Creates a text file with the given content, refusing to overwrite a sibling. */
    @NonNull
    public static Result createFile(@NonNull WorkspaceStorage storage,
                                    @NonNull String parentTreeUri, @NonNull String name,
                                    @NonNull String content) {
        Result invalid = validate(storage, parentTreeUri, name);
        if (invalid != null) {
            return invalid;
        }
        String trimmed = name.trim();
        if (storage.fileExists(parentTreeUri, trimmed)) {
            return new Result(Outcome.DUPLICATE, R.string.explorer_error_name_exists, null);
        }
        if (!storage.writeFileAtomic(parentTreeUri, trimmed, content)) {
            return new Result(Outcome.FAILED, R.string.toast_create_failed, null);
        }
        return new Result(Outcome.CREATED, 0, null);
    }

    /** Creates a folder, refusing to reuse a sibling with the same name. */
    @NonNull
    public static Result createFolder(@NonNull WorkspaceStorage storage,
                                      @NonNull String parentTreeUri, @NonNull String name) {
        Result invalid = validate(storage, parentTreeUri, name);
        if (invalid != null) {
            return invalid;
        }
        String trimmed = name.trim();
        if (storage.resolveChildDirectory(parentTreeUri, trimmed) != null) {
            return new Result(Outcome.DUPLICATE, R.string.explorer_error_name_exists, null);
        }
        String created = storage.getOrCreateDirectory(parentTreeUri, trimmed);
        if (created == null) {
            return new Result(Outcome.FAILED, R.string.toast_create_failed, null);
        }
        return new Result(Outcome.CREATED, 0, created);
    }

    /** Null when the name may be created; otherwise a ready-to-show failure result. */
    @Nullable
    private static Result validate(@NonNull WorkspaceStorage storage,
                                   @NonNull String parentTreeUri, @NonNull String name) {
        if (parentTreeUri.isEmpty()) {
            return new Result(Outcome.FAILED, R.string.toast_create_failed, null);
        }
        Set<String> names = new LinkedHashSet<>();
        for (WorkspaceStorage.Child child : storage.listChildren(parentTreeUri)) {
            names.add(child.getName());
        }
        FileNameValidator.Result check = FileNameValidator.validate(name, names);
        if (check == FileNameValidator.Result.OK) {
            return null;
        }
        Outcome outcome = check == FileNameValidator.Result.EXISTS
                ? Outcome.DUPLICATE : Outcome.INVALID_NAME;
        return new Result(outcome, FileNameValidator.messageFor(check), null);
    }
}

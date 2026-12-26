package com.nexbytex.nxcode.ui.explorer;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;

import com.nexbytex.nxcode.R;
import com.nexbytex.nxcode.data.workspace.WorkspaceManifest;

import java.util.Set;

/**
 * Validation rules for file and folder names created from the explorer. Kept free of
 * Android dependencies (except resource ids for messages) so the rules stay unit testable
 * on the JVM.
 */
public final class FileNameValidator {

    /** Longest accepted display name (matches common SAF/MIME limits). */
    public static final int MAX_LENGTH = 255;

    public enum Result {
        OK,
        EMPTY,
        TOO_LONG,
        INVALID_CHARS,
        NOT_ALLOWED,
        EXISTS,
        PROTECTED
    }

    private FileNameValidator() {
    }

    /**
     * Validates a trimmed candidate name against the rules and the names already present
     * in the target folder (case-insensitive, like most file systems).
     */
    @NonNull
    public static Result validate(@NonNull String rawName, @NonNull Set<String> existingNames) {
        return validate(rawName, existingNames, null);
    }

    /**
     * Validates a candidate name for a create or rename. {@code currentName} is the name
     * already in use by the item being renamed (or null for a create); it is excluded from
     * the duplicate check so renaming an item to its own name is allowed, while renaming
     * onto a sibling's name is still rejected.
     */
    @NonNull
    public static Result validate(@NonNull String rawName, @NonNull Set<String> existingNames,
                                  @Nullable String currentName) {
        String name = rawName.trim();
        if (name.isEmpty()) {
            return Result.EMPTY;
        }
        if (name.length() > MAX_LENGTH) {
            return Result.TOO_LONG;
        }
        if (name.equals(".") || name.equals("..")) {
            return Result.NOT_ALLOWED;
        }
        if (WorkspaceManifest.FILE_NAME.equals(name)) {
            return Result.PROTECTED;
        }
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            if (c < 0x20 || c == '/' || c == '\\' || c == ':' || c == '*' || c == '?'
                    || c == '"' || c == '<' || c == '>' || c == '|') {
                return Result.INVALID_CHARS;
            }
        }
        for (String existing : existingNames) {
            if (currentName != null && existing.equalsIgnoreCase(currentName)) {
                continue;
            }
            if (existing.equalsIgnoreCase(name)) {
                return Result.EXISTS;
            }
        }
        return Result.OK;
    }

    /** Message resource shown for a failed validation result. */
    @StringRes
    public static int messageFor(@NonNull Result result) {
        switch (result) {
            case EMPTY:
                return R.string.explorer_error_name_required;
            case TOO_LONG:
                return R.string.explorer_error_name_too_long;
            case NOT_ALLOWED:
                return R.string.explorer_error_name_reserved;
            case EXISTS:
                return R.string.explorer_error_name_exists;
            case PROTECTED:
                return R.string.explorer_error_protected;
            case INVALID_CHARS:
            case OK:
            default:
                return R.string.explorer_error_name_invalid;
        }
    }
}

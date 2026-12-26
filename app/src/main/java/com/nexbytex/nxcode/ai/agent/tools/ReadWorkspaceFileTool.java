package com.nexbytex.nxcode.ai.agent.tools;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.nexbytex.nxcode.ai.AiError;
import com.nexbytex.nxcode.ai.AiErrorCode;
import com.nexbytex.nxcode.ai.AiTool;
import com.nexbytex.nxcode.ai.AiToolInvocation;
import com.nexbytex.nxcode.ai.AiToolPermission;
import com.nexbytex.nxcode.ai.AiToolResult;
import com.nexbytex.nxcode.ai.context.SensitiveFileNames;
import com.nexbytex.nxcode.data.storage.TreeState;
import com.nexbytex.nxcode.data.storage.WorkspaceStorage;

import java.util.Collections;
import java.util.EnumSet;
import java.util.Set;

/**
 * Read-only tool that reads exactly one named text file from the open
 * workspace. Requires {@link AiToolPermission#WORKSPACE_READ}; the session
 * checks permissions (with an approval prompt when needed) before this class's
 * code can run, and {@code AiToolRunner} re-checks as defense in depth.
 *
 * <p>Safety rules enforced here: the argument must be a plain file name (no
 * separators, no traversal), sensitive files are refused outright, and access
 * is gated by {@link WorkspaceStorage#checkTree} so a missing tree or revoked
 * SAF permission fails structured instead of bypassing the workspace
 * boundary. Output is size-capped.</p>
 */
public final class ReadWorkspaceFileTool implements AiTool {

    public static final String ID = "agent.read_workspace_file";

    private static final String DISPLAY_NAME = "Read workspace file";
    private static final String ARG_FILE = "file";
    private static final int MAX_FILE_NAME_LENGTH = 255;
    private static final String TRUNCATION_MARK = "\n… [truncated]";

    /** Static, sanitized messages — never built from tool arguments. */
    private static final String MSG_FILE_MISSING_ARG =
            "The \"file\" argument is required";
    private static final String MSG_FILE_ARG_LONG = "The \"file\" argument is too long";
    private static final String MSG_PLAIN_NAME =
            "The \"file\" argument must be a plain file name";
    private static final String MSG_SENSITIVE =
            "Sensitive files cannot be shared with the AI";
    private static final String MSG_NO_PERMISSION =
            "Workspace access is missing or was revoked";
    private static final String MSG_TREE_MISSING = "The workspace folder is missing";
    private static final String MSG_STORAGE = "Storage is not readable";
    private static final String MSG_FILE_NOT_FOUND = "The requested file does not exist";

    @Nullable
    private final WorkspaceStorage storage;
    @Nullable
    private final String parentTreeUri;
    @NonNull
    private final String workspaceId;
    private final int maxOutputChars;

    public ReadWorkspaceFileTool(@Nullable WorkspaceStorage storage,
                                 @Nullable String parentTreeUri,
                                 @NonNull String workspaceId,
                                 int maxOutputChars) {
        if (workspaceId == null) {
            throw new IllegalArgumentException("workspaceId must not be null");
        }
        if (maxOutputChars < 16) {
            throw new IllegalArgumentException("maxOutputChars must be at least 16");
        }
        this.storage = storage;
        this.parentTreeUri = parentTreeUri;
        this.workspaceId = workspaceId;
        this.maxOutputChars = maxOutputChars;
    }

    @NonNull
    @Override
    public String getId() {
        return ID;
    }

    @NonNull
    @Override
    public String getDisplayName() {
        return DISPLAY_NAME;
    }

    @NonNull
    @Override
    public Set<AiToolPermission> getRequiredPermissions() {
        return Collections.unmodifiableSet(EnumSet.of(AiToolPermission.WORKSPACE_READ));
    }

    @Override
    public boolean isAvailable() {
        return storage != null && parentTreeUri != null && !parentTreeUri.trim().isEmpty();
    }

    @NonNull
    @Override
    public AiToolResult execute(@NonNull AiToolInvocation invocation) {
        WorkspaceStorage current = storage;
        String tree = parentTreeUri;
        if (current == null || tree == null || tree.trim().isEmpty()) {
            return AiToolResult.failure(
                    AiError.of(AiErrorCode.TOOL_UNAVAILABLE, "No workspace is open"));
        }
        String file = invocation.getArgument(ARG_FILE);
        if (file == null || file.trim().isEmpty()) {
            return AiToolResult.failure(
                    AiError.of(AiErrorCode.INVALID_REQUEST, MSG_FILE_MISSING_ARG));
        }
        String name = file.trim();
        if (name.length() > MAX_FILE_NAME_LENGTH) {
            return AiToolResult.failure(
                    AiError.of(AiErrorCode.INVALID_REQUEST, MSG_FILE_ARG_LONG));
        }
        if (name.contains("/") || name.contains("\\")
                || name.equals(".") || name.equals("..")) {
            return AiToolResult.failure(
                    AiError.of(AiErrorCode.INVALID_REQUEST, MSG_PLAIN_NAME));
        }
        if (SensitiveFileNames.isSensitive(name)) {
            return AiToolResult.failure(
                    AiError.of(AiErrorCode.PERMISSION_DENIED, MSG_SENSITIVE));
        }
        TreeState state = current.checkTree(tree);
        switch (state) {
            case NO_PERMISSION:
                return AiToolResult.failure(
                        AiError.of(AiErrorCode.PERMISSION_DENIED, MSG_NO_PERMISSION));
            case MISSING:
                return AiToolResult.failure(
                        AiError.of(AiErrorCode.EXECUTION_FAILED, MSG_TREE_MISSING));
            case ERROR:
                return AiToolResult.failure(
                        AiError.of(AiErrorCode.EXECUTION_FAILED, MSG_STORAGE));
            case OK:
            default:
                break;
        }
        String content = current.readFile(tree, name);
        if (content == null) {
            return AiToolResult.failure(
                    AiError.of(AiErrorCode.EXECUTION_FAILED, MSG_FILE_NOT_FOUND));
        }
        String output = "workspace=" + workspaceId
                + " file=" + name + " chars=" + content.length() + "\n" + content;
        return AiToolResult.success(capped(output));
    }

    @NonNull
    private String capped(@NonNull String text) {
        if (text.length() <= maxOutputChars) {
            return text;
        }
        return text.substring(0, maxOutputChars) + TRUNCATION_MARK;
    }
}

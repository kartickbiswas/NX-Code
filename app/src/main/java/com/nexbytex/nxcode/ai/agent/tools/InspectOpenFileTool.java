package com.nexbytex.nxcode.ai.agent.tools;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.nexbytex.nxcode.ai.AiError;
import com.nexbytex.nxcode.ai.AiErrorCode;
import com.nexbytex.nxcode.ai.AiTool;
import com.nexbytex.nxcode.ai.AiToolInvocation;
import com.nexbytex.nxcode.ai.AiToolPermission;
import com.nexbytex.nxcode.ai.AiToolResult;
import com.nexbytex.nxcode.ai.context.EditorDocumentView;

import java.util.Collections;
import java.util.Set;

/**
 * Read-only tool that inspects the open editor document the user explicitly
 * attached as context. Needs no workspace permission: it can only ever see the
 * snapshot already supplied to the session — it never touches storage and
 * never opens files on its own.
 *
 * <p>Argument contract: {@code file} (optional) — when present, it must equal
 * the open file's name, so the tool refuses to answer about anything else.</p>
 */
public final class InspectOpenFileTool implements AiTool {

    public static final String ID = "agent.inspect_open_file";

    private static final String DISPLAY_NAME = "Inspect open file";
    private static final String ARG_FILE = "file";
    private static final int MAX_FILE_NAME_LENGTH = 255;
    private static final String TRUNCATION_MARK = "\n… [truncated]";

    /** Static, sanitized messages — never built from tool arguments. */
    private static final String MSG_FILE_ARG_EMPTY = "The \"file\" argument is empty";
    private static final String MSG_FILE_ARG_LONG = "The \"file\" argument is too long";
    private static final String MSG_WRONG_FILE =
            "The open-file context contains a different file";

    @Nullable
    private final EditorDocumentView document;
    private final int maxOutputChars;

    public InspectOpenFileTool(@Nullable EditorDocumentView document, int maxOutputChars) {
        if (maxOutputChars < 16) {
            throw new IllegalArgumentException("maxOutputChars must be at least 16");
        }
        this.document = document;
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

    /** The snapshot is user-supplied context; no workspace permission applies. */
    @NonNull
    @Override
    public Set<AiToolPermission> getRequiredPermissions() {
        return Collections.emptySet();
    }

    @Override
    public boolean isAvailable() {
        return document != null;
    }

    @NonNull
    @Override
    public AiToolResult execute(@NonNull AiToolInvocation invocation) {
        EditorDocumentView current = document;
        if (current == null) {
            return AiToolResult.failure(
                    AiError.of(AiErrorCode.TOOL_UNAVAILABLE, "Nothing is open in the editor"));
        }
        String file = invocation.getArgument(ARG_FILE);
        if (file != null) {
            String name = file.trim();
            if (name.isEmpty()) {
                return AiToolResult.failure(
                        AiError.of(AiErrorCode.INVALID_REQUEST, MSG_FILE_ARG_EMPTY));
            }
            if (name.length() > MAX_FILE_NAME_LENGTH) {
                return AiToolResult.failure(
                        AiError.of(AiErrorCode.INVALID_REQUEST, MSG_FILE_ARG_LONG));
            }
            if (!name.equals(current.getFileName())) {
                return AiToolResult.failure(
                        AiError.of(AiErrorCode.INVALID_REQUEST, MSG_WRONG_FILE));
            }
        }
        String content = current.getContent() == null ? "" : current.getContent();
        String output = "file=" + current.getFileName()
                + " dirty=" + current.isDirty()
                + " chars=" + content.length() + "\n" + content;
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

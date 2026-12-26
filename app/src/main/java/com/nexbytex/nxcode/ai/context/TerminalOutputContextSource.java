package com.nexbytex.nxcode.ai.context;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.nexbytex.nxcode.ai.AiContextKind;

import java.util.Objects;

/**
 * Context from the terminal output that already exists in a session. The
 * transcript is captured when the user chooses the action; nothing is executed
 * to produce output, no command is run, and no session is created.
 *
 * <p>A transcript longer than {@link #MAX_TRANSCRIPT_CHARS} keeps its
 * <b>tail</b> — the most recent output is what the user is asking about — and
 * says so explicitly in the shared text. The bound stays below the assembler's
 * per-segment cap so the snapshot is never re-truncated in a way that would
 * drop the recent lines it deliberately kept.</p>
 */
public final class TerminalOutputContextSource implements AssemblableContextSource {

    public static final int MAX_TRANSCRIPT_CHARS = 6000;

    private static final String OMISSION_MARKER = "[earlier terminal output omitted]\n";
    private static final int MAX_TITLE_CHARS = 60;

    private final String workspaceId;
    private final String sessionTitle;
    @Nullable
    private final String transcript;

    /**
     * @param workspaceId  workspace the session belongs to; required so the
     *                     assembler can reject foreign-workspace context
     * @param sessionTitle session title for the label; blank for a generic one
     * @param transcript   the session's current transcript, or {@code null}
     *                     when no session/output is available
     */
    public TerminalOutputContextSource(@NonNull String workspaceId,
                                       @Nullable String sessionTitle,
                                       @Nullable String transcript) {
        this.workspaceId = Objects.requireNonNull(workspaceId, "workspaceId");
        this.sessionTitle = shortTitle(sessionTitle);
        this.transcript = transcript == null ? null : boundedTail(transcript);
    }

    @NonNull
    @Override
    public String getId() {
        return sessionTitle.isEmpty()
                ? "terminal.output"
                : "terminal.output:" + sessionTitle;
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

    /** Log-safe label: session title only, never terminal content. */
    @NonNull
    @Override
    public String getDescription() {
        return sessionTitle.isEmpty()
                ? "Terminal output"
                : "Terminal output (" + sessionTitle + ")";
    }

    @NonNull
    @Override
    public ContextReadResult readContent() {
        if (transcript == null) {
            return ContextReadResult.unavailable();
        }
        return ContextReadResult.ok(transcript);
    }

    @Nullable
    private static String boundedTail(@NonNull String transcript) {
        if (transcript.length() <= MAX_TRANSCRIPT_CHARS) {
            return transcript;
        }
        String tail = transcript.substring(transcript.length() - MAX_TRANSCRIPT_CHARS);
        int newline = tail.indexOf('\n');
        if (newline >= 0 && newline < 200) {
            tail = tail.substring(newline + 1);
        }
        return OMISSION_MARKER + tail;
    }

    @NonNull
    private static String shortTitle(@Nullable String title) {
        if (title == null) {
            return "";
        }
        String value = title.trim().replace('\n', ' ').replace('\r', ' ');
        return value.length() <= MAX_TITLE_CHARS
                ? value
                : value.substring(0, MAX_TITLE_CHARS);
    }
}

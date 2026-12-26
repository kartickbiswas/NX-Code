package com.nexbytex.nxcode.terminal;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * One rendered line of terminal output. The kind keeps stdout/stderr/command/system
 * separation so ANSI-style coloring can be layered on top later without changing
 * the execution pipeline.
 */
public final class TerminalLine {

    public enum Kind {
        COMMAND,
        STDOUT,
        STDERR,
        SYSTEM
    }

    private final Kind kind;
    private final String text;

    public TerminalLine(@NonNull Kind kind, @NonNull String text) {
        this.kind = kind;
        this.text = text;
    }

    @NonNull
    public Kind getKind() {
        return kind;
    }

    @NonNull
    public String getText() {
        return text;
    }

    @Override
    public boolean equals(@Nullable Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof TerminalLine)) {
            return false;
        }
        TerminalLine other = (TerminalLine) o;
        return kind == other.kind && text.equals(other.text);
    }

    @Override
    public int hashCode() {
        return 31 * kind.hashCode() + text.hashCode();
    }
}

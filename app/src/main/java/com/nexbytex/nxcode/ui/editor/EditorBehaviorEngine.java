package com.nexbytex.nxcode.ui.editor;

/**
 * Pure character-level editor behaviour: what the editor inserts on top of what the
 * keyboard sends. Keeping this free of Android types lets the rules be pinned by plain
 * JVM tests; {@code EditorSurfaceView} only translates an {@code InputFilter} call into
 * one {@link #expandInsertion} call and applies the result inside the same edit pass.
 *
 * <p>Every rule here is opt-in and deliberately conservative:
 *
 * <ul>
 *   <li>An edit only ever grows the typed text — nothing is removed, so undo/redo and
 *       Find &amp; Replace keep recording exactly one step per keystroke.</li>
 *   <li>Auto close only fires for a single-character insertion at a collapsed caret, and
 *       never when the following character is already the closing character, so typing
 *       over existing code cannot double it up.</li>
 *   <li>Auto indent only fires for a newline typed at a collapsed caret. It copies the
 *       current line's leading whitespace and, when the line ends with an opening brace
 *       or bracket, adds one indent level. It deliberately does not re-indent the closing
 *       brace of the line above — that would rewrite text the user did not touch.</li>
 * </ul>
 */
public final class EditorBehaviorEngine {

    private EditorBehaviorEngine() {
        // Static behaviour rules only.
    }

    /**
     * Immutable behaviour configuration. {@code tabSize} is the indent width in
     * characters, used whenever the editor itself produces indentation.
     */
    public static final class Config {
        public final int tabSize;
        public final boolean indentWithTabs;
        public final boolean autoIndent;
        public final boolean autoCloseBrackets;
        public final boolean autoCloseQuotes;

        public Config(int tabSize, boolean indentWithTabs, boolean autoIndent,
                      boolean autoCloseBrackets, boolean autoCloseQuotes) {
            this.tabSize = tabSize;
            this.indentWithTabs = indentWithTabs;
            this.autoIndent = autoIndent;
            this.autoCloseBrackets = autoCloseBrackets;
            this.autoCloseQuotes = autoCloseQuotes;
        }

        /** Matches the editor's behaviour before these preferences existed. */
        public static Config none() {
            return new Config(4, false, false, false, false);
        }

        /** True when at least one rule can change what gets inserted. */
        public boolean anyBehaviourEnabled() {
            return autoIndent || autoCloseBrackets || autoCloseQuotes;
        }
    }

    /** One indent level in the configured indentation character. */
    public static String indentUnit(Config config) {
        if (config.indentWithTabs) {
            return "\t";
        }
        StringBuilder unit = new StringBuilder(config.tabSize);
        for (int i = 0; i < config.tabSize; i++) {
            unit.append(' ');
        }
        return unit.toString();
    }

    /**
     * Returns the text that should replace {@code source} for one edit.
     *
     * @param text   the buffer contents <em>before</em> the edit
     * @param start  start offset of the range being replaced
     * @param end    end offset of the range being replaced
     * @param source the text the keyboard/IME is about to insert
     * @return the replacement to insert; equal to {@code source} when no rule applies
     */
    public static String expandInsertion(CharSequence text, int start, int end,
                                         CharSequence source, Config config) {
        if (source == null || source.length() == 0) {
            return source == null ? "" : source.toString();
        }
        String typed = source.toString();
        if (!config.anyBehaviourEnabled() || text == null || start < 0 || end < start) {
            return typed;
        }
        // Both rules need a collapsed caret: replacing a selection is an explicit edit
        // and must stay exactly what was asked for.
        if (start != end) {
            return typed;
        }
        if (config.autoIndent && typed.length() == 1 && typed.charAt(0) == '\n') {
            // Only a bare newline (the Enter key) is indented; a multi-line paste keeps
            // exactly what was pasted.
            return applyAutoIndent(text, start, typed, config);
        }
        if (typed.length() == 1) {
            return applyAutoClose(text, start, typed.charAt(0), config);
        }
        return typed;
    }

    /** Copies the line's leading whitespace, adding one level after an opening bracket. */
    private static String applyAutoIndent(CharSequence text, int start, String typed,
                                          Config config) {
        int lineStart = start;
        while (lineStart > 0 && text.charAt(lineStart - 1) != '\n') {
            lineStart--;
        }
        StringBuilder indent = new StringBuilder();
        for (int i = lineStart; i < start; i++) {
            char c = text.charAt(i);
            if (c == ' ' || c == '\t') {
                indent.append(c);
            } else {
                break;
            }
        }
        char beforeCaret = start > 0 ? text.charAt(start - 1) : 0;
        if (beforeCaret == '{' || beforeCaret == '[' || beforeCaret == '(') {
            indent.append(indentUnit(config));
        }
        return typed + indent;
    }

    /** Adds the matching closer when the character after the caret is not already it. */
    private static String applyAutoClose(CharSequence text, int start, char typed,
                                         Config config) {
        boolean enabled = isBracket(typed) ? config.autoCloseBrackets
                : isQuote(typed) ? config.autoCloseQuotes : false;
        if (!enabled) {
            return String.valueOf(typed);
        }
        char closer = closerFor(typed);
        if (start < text.length() && text.charAt(start) == closer) {
            // The closer is already there (typed right after the pair was opened, or over
            // existing code); adding another one would corrupt the line.
            return String.valueOf(typed);
        }
        return String.valueOf(typed) + closer;
    }

    private static char closerFor(char typed) {
        switch (typed) {
            case '(':
                return ')';
            case '[':
                return ']';
            case '{':
                return '}';
            case '"':
            case '\'':
            case '`':
                return typed;
            default:
                return 0;
        }
    }

    private static boolean isBracket(char c) {
        return c == '(' || c == '[' || c == '{';
    }

    private static boolean isQuote(char c) {
        return c == '"' || c == '\'' || c == '`';
    }
}

package com.nexbytex.nxcode.editor;

import androidx.annotation.NonNull;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Built-in syntax highlighter. Classifies a source string into coloured {@link Span}s.
 *
 * <p>Implementation is a single left-to-right scan with a small, language-specific token
 * table, not a full parser. It is intentionally approximate: it never throws, always
 * terminates, and for an unknown language marks nothing. Line comments use {@code //} or
 * {@code #}; block comments use {@code /* *} for the languages that have them. Markdown
 * heading lines are marked, and SQL keywords match regardless of case.
 *
 * <p>Colour selection is left to the caller: this class returns token kinds only, so it
 * stays free of Android resources and testable on the JVM.
 */
public final class SyntaxHighlighter {

    private final EditorLanguage language;
    private final Set<String> keywords;
    private final Set<String> types;
    private final boolean hasBlockComments;
    private final boolean hasStringEscapes;
    private final boolean hashComments;

    /** One coloured run of text: {@code [start, end)} in the source. */
    public static final class Span {
        private final int start;
        private final int end;
        private final Token token;

        public Span(int start, int end, @NonNull Token token) {
            this.start = start;
            this.end = end;
            this.token = token;
        }

        public int getStart() {
            return start;
        }

        public int getEnd() {
            return end;
        }

        @NonNull
        public Token getToken() {
            return token;
        }
    }

    /** Token classes the editor colours. */
    public enum Token {
        KEYWORD,
        TYPE,
        STRING,
        COMMENT,
        NUMBER,
        TAG,
        PLAIN
    }

    public SyntaxHighlighter(@NonNull EditorLanguage language) {
        this.language = language;
        // Not every language has a word table (JSON, XML, Markdown), so fall back to an
        // empty one: classifyWord must stay total for any language.
        this.keywords = KEYWORDS.getOrDefault(language, Collections.emptySet());
        this.types = TYPES.getOrDefault(language, Collections.emptySet());
        this.hasBlockComments = BLOCK_COMMENT_LANGUAGES.contains(language);
        this.hasStringEscapes = !EnumSet.of(EditorLanguage.MARKDOWN).contains(language);
        this.hashComments = HASH_COMMENT_LANGUAGES.contains(language);
    }

    @NonNull
    public EditorLanguage getLanguage() {
        return language;
    }

    /**
     * Returns the non-PLAIN spans covering {@code source}, in ascending start order. Plain
     * text produces an empty list so the editor can skip colouring entirely.
     */
    @NonNull
    public List<Span> highlight(@NonNull String source) {
        List<Span> spans = new ArrayList<>();
        if (language == EditorLanguage.PLAIN_TEXT || source.isEmpty()) {
            return Collections.emptyList();
        }
        if (usesTagSyntax()) {
            scanMarkup(source, spans);
        } else {
            scan(source, spans);
        }
        Collections.sort(spans, (a, b) -> Integer.compare(a.getStart(), b.getStart()));
        return spans;
    }

    /**
     * Markup languages colour their structure instead of keywords: element names in
     * HTML/XML, property names in CSS/JSON, and heading/ emphasis markers in Markdown.
     */
    private void scanMarkup(@NonNull String source, @NonNull List<Span> spans) {
        switch (language) {
            case HTML:
            case XML:
                scanElements(source, spans);
                return;
            case CSS:
            case JSON:
            case MARKDOWN:
            default:
                scan(source, spans);
                return;
        }
    }

    /** Marks {@code <tag ...>} element names and their attribute names. */
    private void scanElements(@NonNull String source, @NonNull List<Span> spans) {
        int length = source.length();
        int i = 0;
        while (i < length) {
            char c = source.charAt(i);
            if (c == '<') {
                int close = source.indexOf('>', i);
                int end = close < 0 ? length : close + 1;
                markTagName(source, i, end, spans);
                i = end;
                continue;
            }
            i++;
        }
    }

    private void markTagName(@NonNull String source, int start, int end,
                             @NonNull List<Span> spans) {
        int i = start + 1;
        if (i < end && (source.charAt(i) == '/' || source.charAt(i) == '!')) {
            i++;
        }
        int nameStart = i;
        while (i < end && (Character.isLetterOrDigit(source.charAt(i))
                || source.charAt(i) == '-' || source.charAt(i) == '_')) {
            i++;
        }
        if (i > nameStart) {
            spans.add(new Span(nameStart, i, Token.TAG));
        }
    }

    private boolean usesTagSyntax() {
        return language == EditorLanguage.HTML || language == EditorLanguage.XML;
    }

    private void scan(@NonNull String source, @NonNull List<Span> spans) {
        int length = source.length();
        int i = 0;
        while (i < length) {
            char c = source.charAt(i);

            if (c == '/' && i + 1 < length && source.charAt(i + 1) == '/'
                    && hasLineComments()) {
                int end = endOfLine(source, i);
                spans.add(new Span(i, end, Token.COMMENT));
                i = end;
                continue;
            }
            if (c == '/' && i + 1 < length && source.charAt(i + 1) == '*'
                    && hasBlockComments) {
                int end = endOfBlockComment(source, i);
                spans.add(new Span(i, end, Token.COMMENT));
                i = end;
                continue;
            }
            if (c == '#' && isHeadingStart(source, i)) {
                // Markdown ATX heading: "#" only counts at the start of a line.
                int end = endOfLine(source, i);
                spans.add(new Span(i, end, Token.KEYWORD));
                i = end;
                continue;
            }
            if (c == '#' && hashComments) {
                int end = endOfLine(source, i);
                spans.add(new Span(i, end, Token.COMMENT));
                i = end;
                continue;
            }
            if (c == '"' || c == '\'' || c == '`') {
                int end = endOfString(source, i, c);
                spans.add(new Span(i, end, Token.STRING));
                i = end;
                continue;
            }
            if (Character.isDigit(c) && startsNumber(source, i)) {
                int end = endOfNumber(source, i);
                spans.add(new Span(i, end, Token.NUMBER));
                i = end;
                continue;
            }
            if (Character.isLetter(c) || c == '_' || c == '$') {
                int end = endOfWord(source, i);
                String word = source.substring(i, end);
                Token token = classifyWord(word);
                if (token != Token.PLAIN) {
                    spans.add(new Span(i, end, token));
                }
                i = end;
                continue;
            }
            i++;
        }
    }

    private boolean hasLineComments() {
        return language != EditorLanguage.HTML && language != EditorLanguage.XML
                && language != EditorLanguage.MARKDOWN;
    }

    private Token classifyWord(@NonNull String word) {
        // SQL keywords are stored uppercase but are case-insensitive in practice, so a
        // word also matches its uppercase form. Other languages keep exact matching.
        String upper = word.toUpperCase(Locale.ROOT);
        if (keywords.contains(word) || keywords.contains(upper)) {
            return Token.KEYWORD;
        }
        if (types.contains(word) || types.contains(upper)) {
            return Token.TYPE;
        }
        return Token.PLAIN;
    }

    /**
     * True when {@code index} holds a Markdown ATX heading marker: a {@code #} that is the
     * first non-whitespace character on its line. Hash-comment languages are excluded so a
     * Python or shell comment is never mistaken for a heading.
     */
    private boolean isHeadingStart(@NonNull String source, int index) {
        if (language != EditorLanguage.MARKDOWN) {
            return false;
        }
        int lineStart = index;
        while (lineStart > 0 && source.charAt(lineStart - 1) != '\n') {
            lineStart--;
        }
        for (int i = lineStart; i < index; i++) {
            if (!Character.isWhitespace(source.charAt(i))) {
                return false;
            }
        }
        return true;
    }

    private static int endOfLine(@NonNull String source, int start) {
        int length = source.length();
        int i = start;
        while (i < length && source.charAt(i) != '\n') {
            i++;
        }
        return i;
    }

    private static int endOfBlockComment(@NonNull String source, int start) {
        int length = source.length();
        int i = start + 2;
        while (i + 1 < length) {
            if (source.charAt(i) == '*' && source.charAt(i + 1) == '/') {
                return i + 2;
            }
            i++;
        }
        return length;
    }

    private int endOfString(@NonNull String source, int start, char quote) {
        int length = source.length();
        int i = start + 1;
        while (i < length) {
            char c = source.charAt(i);
            if (c == '\n') {
                // Unterminated string: stop at the line so it does not bleed downwards.
                return i;
            }
            if (c == '\\' && hasStringEscapes && i + 1 < length) {
                i += 2;
                continue;
            }
            if (c == quote) {
                return i + 1;
            }
            i++;
        }
        return length;
    }

    private boolean startsNumber(@NonNull String source, int index) {
        if (index == 0) {
            return true;
        }
        char before = source.charAt(index - 1);
        return !Character.isLetter(before) && before != '_' && before != '.';
    }

    private static int endOfNumber(@NonNull String source, int start) {
        int length = source.length();
        int i = start;
        while (i < length) {
            char c = source.charAt(i);
            if (Character.isDigit(c) || c == '.' || c == '_') {
                i++;
                continue;
            }
            if ((c == 'x' || c == 'X' || c == 'e' || c == 'E')
                    && i + 1 < length && isHexDigit(source.charAt(i + 1))) {
                i += 2;
                continue;
            }
            if (isHexDigit(c) && i > start
                    && (source.charAt(i - 1) == 'x' || source.charAt(i - 1) == 'X')) {
                i++;
                continue;
            }
            break;
        }
        return i;
    }

    private static boolean isHexDigit(char c) {
        return (c >= '0' && c <= '9') || (c >= 'a' && c <= 'f') || (c >= 'A' && c <= 'F');
    }

    private static int endOfWord(@NonNull String source, int start) {
        int length = source.length();
        int i = start;
        while (i < length) {
            char c = source.charAt(i);
            if (Character.isLetterOrDigit(c) || c == '_' || c == '$') {
                i++;
            } else {
                break;
            }
        }
        return i;
    }

    private static final Set<EditorLanguage> BLOCK_COMMENT_LANGUAGES = EnumSet.of(
            EditorLanguage.JAVASCRIPT, EditorLanguage.TYPESCRIPT, EditorLanguage.JAVA,
            EditorLanguage.CSS, EditorLanguage.SHELL, EditorLanguage.SQL);

    private static final Set<EditorLanguage> HASH_COMMENT_LANGUAGES = EnumSet.of(
            EditorLanguage.PYTHON, EditorLanguage.SHELL);

    private static final java.util.Map<EditorLanguage, Set<String>> KEYWORDS = new java.util.EnumMap<>(
            EditorLanguage.class);
    private static final java.util.Map<EditorLanguage, Set<String>> TYPES = new java.util.EnumMap<>(
            EditorLanguage.class);

    private static Set<String> setOf(String... words) {
        return Collections.unmodifiableSet(new HashSet<>(Arrays.asList(words)));
    }

    static {
        KEYWORDS.put(EditorLanguage.JAVASCRIPT, setOf(
                "var", "let", "const", "function", "return", "if", "else", "for", "while",
                "do", "switch", "case", "break", "continue", "new", "delete", "typeof",
                "instanceof", "in", "of", "class", "extends", "super", "this", "import",
                "export", "from", "default", "try", "catch", "finally", "throw", "async",
                "await", "yield", "static", "get", "set"));
        TYPES.put(EditorLanguage.JAVASCRIPT, setOf(
                "String", "Number", "Boolean", "Object", "Array", "Map", "Set", "Promise",
                "null", "undefined", "true", "false", "NaN", "Infinity"));

        KEYWORDS.put(EditorLanguage.TYPESCRIPT, setOf(
                "var", "let", "const", "function", "return", "if", "else", "for", "while",
                "do", "switch", "case", "break", "continue", "new", "delete", "typeof",
                "instanceof", "in", "of", "class", "extends", "super", "this", "import",
                "export", "from", "default", "try", "catch", "finally", "throw", "async",
                "await", "yield", "static", "interface", "type", "enum", "namespace",
                "declare", "readonly", "public", "private", "protected", "implements",
                "abstract", "as", "keyof", "infer"));
        TYPES.put(EditorLanguage.TYPESCRIPT, setOf(
                "String", "number", "boolean", "object", "any", "unknown", "never", "void",
                "string", "symbol", "bigint", "null", "undefined", "true", "false"));

        KEYWORDS.put(EditorLanguage.JAVA, setOf(
                "package", "import", "class", "interface", "enum", "extends", "implements",
                "public", "private", "protected", "static", "final", "abstract", "native",
                "synchronized", "volatile", "transient", "new", "return", "if", "else",
                "for", "while", "do", "switch", "case", "break", "continue", "try",
                "catch", "finally", "throw", "throws", "this", "super", "instanceof",
                "default", "void", "record", "sealed", "permits"));
        TYPES.put(EditorLanguage.JAVA, setOf(
                "String", "Integer", "Long", "Double", "Float", "Boolean", "Byte", "Short",
                "Character", "Object", "List", "Map", "Set", "int", "long", "double",
                "float", "boolean", "byte", "short", "char", "null", "true", "false"));

        KEYWORDS.put(EditorLanguage.PYTHON, setOf(
                "def", "class", "return", "if", "elif", "else", "for", "while", "break",
                "continue", "import", "from", "as", "pass", "raise", "try", "except",
                "finally", "with", "lambda", "yield", "global", "nonlocal", "assert",
                "del", "in", "is", "not", "and", "or", "async", "await"));
        TYPES.put(EditorLanguage.PYTHON, setOf(
                "str", "int", "float", "bool", "list", "dict", "set", "tuple", "None",
                "True", "False", "self", "cls"));

        KEYWORDS.put(EditorLanguage.SHELL, setOf(
                "if", "then", "elif", "else", "fi", "for", "in", "do", "done", "while",
                "case", "esac", "function", "return", "exit", "local", "export", "source",
                "echo", "read", "cd", "set", "unset", "shift", "trap", "declare"));
        TYPES.put(EditorLanguage.SHELL, setOf(
                "true", "false", "null"));

        KEYWORDS.put(EditorLanguage.SQL, setOf(
                "SELECT", "FROM", "WHERE", "INSERT", "INTO", "VALUES", "UPDATE", "SET",
                "DELETE", "CREATE", "TABLE", "DROP", "ALTER", "ADD", "PRIMARY", "KEY",
                "FOREIGN", "REFERENCES", "NOT", "NULL", "UNIQUE", "INDEX", "JOIN",
                "INNER", "LEFT", "RIGHT", "OUTER", "ON", "GROUP", "BY", "ORDER", "HAVING",
                "LIMIT", "OFFSET", "AND", "OR", "IN", "AS", "DISTINCT", "CASE", "WHEN",
                "THEN", "ELSE", "END", "BEGIN", "COMMIT", "ROLLBACK", "CONSTRAINT"));
        TYPES.put(EditorLanguage.SQL, setOf(
                "INT", "INTEGER", "VARCHAR", "TEXT", "BOOLEAN", "DATE", "DATETIME",
                "TIMESTAMP", "DECIMAL", "REAL", "BLOB", "SERIAL"));
        KEYWORDS.put(EditorLanguage.CSS, setOf(
                "color", "background", "background-color", "border", "margin", "padding",
                "font", "font-size", "font-family", "display", "flex", "grid", "width",
                "height", "position", "top", "left", "right", "bottom", "z-index",
                "opacity", "overflow", "text-align", "line-height", "box-shadow"));
        TYPES.put(EditorLanguage.CSS, setOf(
                "auto", "inherit", "initial", "none", "block", "inline", "relative",
                "absolute", "fixed", "sticky", "center", "solid", "px", "em", "rem",
                "vh", "vw", "percent"));
        KEYWORDS.put(EditorLanguage.JSON, setOf(
                "true", "false", "null"));
        KEYWORDS.put(EditorLanguage.MARKDOWN, setOf(
                "true", "false"));
    }
}

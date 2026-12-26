package com.nexbytex.nxcode.ai.context;

import androidx.annotation.NonNull;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Deterministic, order-stable masking of obvious secrets in context text. Runs
 * over every included byte before size accounting; the amount or kind of what
 * was removed is never logged — only a boolean/count is carried on the segment.
 *
 * <p>The patterns are a pragmatic allowlist of well-known secret shapes plus a
 * conservative {@code key = value} assignment rule. This cannot catch every
 * secret — it is one layer of a local-first privacy boundary, documented in
 * {@code docs/architecture/ai-context.md}.</p>
 */
public final class SecretRedactor {

    /** Replacement written in place of every detected secret. */
    public static final String MASK = "[REDACTED]";

    // Whole-match masks, applied in this exact order (PEM first so key material
    // inside a block cannot survive via a nested token pattern).
    private static final Pattern[] MASK_PATTERNS = {
            // PEM blocks: "-----BEGIN … KEY----- … -----END … KEY-----"
            Pattern.compile("-----BEGIN[^-\\r\\n]*-----[\\s\\S]*?-----END[^-\\r\\n]*-----"),
            // AWS access key id.
            Pattern.compile("\\bAKIA[0-9A-Z]{16}\\b"),
            // GitHub token (ghp_/gho_/ghu_/ghs_/ghr_).
            Pattern.compile("\\bgh[pousr]_[A-Za-z0-9]{36,}\\b"),
            // Slack token.
            Pattern.compile("\\bxox[abprs]-[A-Za-z0-9-]{10,}\\b"),
            // JWT (three base64url segments with the common header).
            Pattern.compile("\\beyJ[A-Za-z0-9_-]{6,}\\.[A-Za-z0-9_-]{6,}\\.[A-Za-z0-9_-]{6,}\\b"),
            // Authorization bearer token.
            Pattern.compile("(?i)\\bbearer\\s+[A-Za-z0-9._~+/=-]{16,}"),
    };

    // key/value assignments: only the value side is masked, the key name is kept
    // so code context stays readable. Values shorter than 8 chars are left alone
    // to avoid mangling ordinary short identifiers.
    private static final Pattern ASSIGNMENT_PATTERN = Pattern.compile(
            "(\\b(?:api[_-]?key|apikey|secret[_-]?key|secret|access[_-]?token"
                    + "|auth[_-]?token|token|passwd|password|pwd)\\b\\s*[=:]\\s*)"
                    + "([\"']?)([^\\s\"',;]{8,})\\2");

    private SecretRedactor() {
    }

    /** Result of a redaction pass: the masked text and how many masks were written. */
    public static final class Result {
        private final String content;
        private final int replacements;

        Result(@NonNull String content, int replacements) {
            this.content = content;
            this.replacements = replacements;
        }

        @NonNull
        public String getContent() {
            return content;
        }

        public int getReplacements() {
            return replacements;
        }

        public boolean isRedacted() {
            return replacements > 0;
        }
    }

    /** Masks every detected secret; returns the text unchanged when none were found. */
    @NonNull
    public static Result redact(@NonNull String content) {
        if (content.isEmpty()) {
            return new Result(content, 0);
        }
        String current = content;
        int total = 0;
        for (Pattern pattern : MASK_PATTERNS) {
            int matches = countMatches(pattern, current);
            if (matches > 0) {
                total += matches;
                current = pattern.matcher(current)
                        .replaceAll(Matcher.quoteReplacement(MASK));
            }
        }
        Matcher assignment = ASSIGNMENT_PATTERN.matcher(current);
        if (assignment.find()) {
            // StringBuffer (not StringBuilder): the StringBuilder overloads of
            // appendReplacement/appendTail only exist on API 34+, minSdk is 26.
            StringBuffer out = new StringBuffer();
            int count = 0;
            do {
                String quote = assignment.group(2) == null ? "" : assignment.group(2);
                assignment.appendReplacement(out, Matcher.quoteReplacement(
                        assignment.group(1) + quote + MASK + quote));
                count++;
            } while (assignment.find());
            assignment.appendTail(out);
            current = out.toString();
            total += count;
        }
        return new Result(current, total);
    }

    private static int countMatches(Pattern pattern, String input) {
        Matcher matcher = pattern.matcher(input);
        int count = 0;
        while (matcher.find()) {
            count++;
        }
        return count;
    }
}

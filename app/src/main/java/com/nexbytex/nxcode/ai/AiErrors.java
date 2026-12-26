package com.nexbytex.nxcode.ai;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.regex.Pattern;

/**
 * Redacts secret-looking material from free text before it reaches errors,
 * events or logs, and caps length so a runaway provider cannot flood logcat.
 *
 * <p>Patterns are deliberately conservative: common bearer/API-key shapes and
 * {@code key=value} style pairs whose key names signal secrets. This is a
 * defense-in-depth net — providers must not put secrets into messages in the
 * first place.</p>
 */
public final class AiErrors {

    private static final int MAX_LENGTH = 500;
    private static final String TRUNCATION_MARK = "… (truncated)";

    private static final Pattern BEARER = Pattern.compile(
            "(?i)\\bbearer\\s+[A-Za-z0-9\\-._~+/]+=*");
    private static final Pattern API_KEY_STYLE = Pattern.compile(
            "(?i)\\bsk-[A-Za-z0-9_\\-]{6,}");
    private static final Pattern SECRET_PAIR = Pattern.compile(
            "(?i)\\b(api[_-]?key|apikey|access[_-]?token|token|secret|password|authorization)"
                    + "(\\s*[=:]\\s*)\\S+");

    private AiErrors() {
    }

    /** Returns {@code text} with secret-looking substrings redacted. Never null. */
    @NonNull
    public static String sanitize(@Nullable String text) {
        if (text == null || text.isEmpty()) {
            return "";
        }
        String result = BEARER.matcher(text).replaceAll("Bearer [redacted]");
        result = API_KEY_STYLE.matcher(result).replaceAll("sk-[redacted]");
        result = SECRET_PAIR.matcher(result).replaceAll("$1=[redacted]");
        if (result.length() > MAX_LENGTH) {
            result = result.substring(0, MAX_LENGTH) + TRUNCATION_MARK;
        }
        return result;
    }
}

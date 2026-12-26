package com.nexbytex.nxcode.terminal;

import androidx.annotation.NonNull;

import java.nio.charset.StandardCharsets;

/**
 * Byte sequences for special terminal keys, including modifier handling for the
 * extra-key bar. Pure logic (no Android dependencies) so it can be unit tested.
 *
 * <p>Sources: xterm/VT100 control sequences. Arrow and function keys switch to
 * SS3 (ESC O x) form when the application requests it (DECCKM).</p>
 */
public final class KeySequences {

    /** Special keys the extra-key bar and IME can send. */
    public enum Key {
        ESC,
        TAB,
        ENTER,
        BACKSPACE,
        DEL,
        UP,
        DOWN,
        LEFT,
        RIGHT,
        HOME,
        END,
        PGUP,
        PGDN,
        INSERT
    }

    private static final byte ESC_BYTE = 0x1b;

    private KeySequences() {
    }

    /** Bytes for a special key, honouring application cursor-key mode. */
    @NonNull
    public static byte[] forKey(@NonNull Key key, boolean applicationCursorKeys) {
        switch (key) {
            case ESC:
                return new byte[]{ESC_BYTE};
            case TAB:
                return new byte[]{0x09};
            case ENTER:
                return new byte[]{0x0d};
            case BACKSPACE:
                return new byte[]{0x7f};
            case DEL:
                return utf8("[3~");
            case UP:
                return arrow('A', applicationCursorKeys);
            case DOWN:
                return arrow('B', applicationCursorKeys);
            case RIGHT:
                return arrow('C', applicationCursorKeys);
            case LEFT:
                return arrow('D', applicationCursorKeys);
            case HOME:
                return applicationCursorKeys ? utf8("OH") : utf8("[H");
            case END:
                return applicationCursorKeys ? utf8("OF") : utf8("[F");
            case PGUP:
                return utf8("[5~");
            case PGDN:
                return utf8("[6~");
            case INSERT:
                return utf8("[2~");
            default:
                return new byte[0];
        }
    }

    /**
     * Ctrl+letter control character (Ctrl+C = 0x03). Returns {@code null} when the
     * character has no control representation.
     */
    public static byte[] ctrl(char c) {
        char lower = Character.toLowerCase(c);
        if (lower >= 'a' && lower <= 'z') {
            return new byte[]{(byte) (lower - 'a' + 1)};
        }
        switch (lower) {
            case '@':
            case ' ':
                return new byte[]{0};
            case '[':
                return new byte[]{27};
            case '\\':
                return new byte[]{28};
            case ']':
                return new byte[]{29};
            case '^':
                return new byte[]{30};
            case '_':
            case '/':
            case '?':
                return new byte[]{31};
            default:
                return null;
        }
    }

    /** Alt+key: prefixes the sequence with ESC. */
    @NonNull
    public static byte[] alt(byte[] base) {
        if (base == null || base.length == 0) {
            return new byte[]{ESC_BYTE};
        }
        byte[] out = new byte[base.length + 1];
        out[0] = ESC_BYTE;
        System.arraycopy(base, 0, out, 1, base.length);
        return out;
    }

    /**
     * Combines latched Ctrl/Alt state with a printable character. Ctrl maps the
     * character to its control code; Alt prefixes the sequence with ESC.
     */
    @NonNull
    public static byte[] composePrintable(char c, boolean ctrl, boolean alt) {
        byte[] base;
        if (ctrl) {
            byte[] controlled = ctrl(c);
            base = controlled != null ? controlled : new byte[]{(byte) c};
        } else {
            base = String.valueOf(c).getBytes(StandardCharsets.UTF_8);
        }
        return alt ? alt(base) : base;
    }

    @NonNull
    private static byte[] arrow(char letter, boolean applicationCursorKeys) {
        String prefix = applicationCursorKeys ? "O" : "[";
        byte[] out = new byte[]{ESC_BYTE, (byte) prefix.charAt(0), (byte) letter};
        return out;
    }

    @NonNull
    private static byte[] utf8(String s) {
        byte[] body = s.getBytes(StandardCharsets.UTF_8);
        byte[] out = new byte[body.length + 1];
        out[0] = ESC_BYTE;
        System.arraycopy(body, 0, out, 1, body.length);
        return out;
    }
}

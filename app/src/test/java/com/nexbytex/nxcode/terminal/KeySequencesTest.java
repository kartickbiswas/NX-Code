package com.nexbytex.nxcode.terminal;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

import java.nio.charset.StandardCharsets;

/**
 * Byte-level coverage for the special key sequences the extra-key bar and
 * hardware keys send to the shell. ESC is written as the octal escape
 * {@code \033} so this file stays plain ASCII.
 */
public class KeySequencesTest {

    private static String text(byte[] bytes) {
        return new String(bytes, StandardCharsets.UTF_8);
    }

    @Test
    public void simpleKeys() {
        assertArrayEquals(new byte[]{0x1b}, KeySequences.forKey(KeySequences.Key.ESC, false));
        assertArrayEquals(new byte[]{0x09}, KeySequences.forKey(KeySequences.Key.TAB, false));
        assertArrayEquals(new byte[]{0x0d}, KeySequences.forKey(KeySequences.Key.ENTER, false));
        assertArrayEquals(new byte[]{0x7f}, KeySequences.forKey(KeySequences.Key.BACKSPACE, false));
    }

    @Test
    public void arrowsUseCsiByDefault() {
        assertEquals("\033[A", text(KeySequences.forKey(KeySequences.Key.UP, false)));
        assertEquals("\033[B", text(KeySequences.forKey(KeySequences.Key.DOWN, false)));
        assertEquals("\033[C", text(KeySequences.forKey(KeySequences.Key.RIGHT, false)));
        assertEquals("\033[D", text(KeySequences.forKey(KeySequences.Key.LEFT, false)));
    }

    @Test
    public void arrowsUseSs3InApplicationCursorMode() {
        assertEquals("\033OA", text(KeySequences.forKey(KeySequences.Key.UP, true)));
        assertEquals("\033OB", text(KeySequences.forKey(KeySequences.Key.DOWN, true)));
        assertEquals("\033OC", text(KeySequences.forKey(KeySequences.Key.RIGHT, true)));
        assertEquals("\033OD", text(KeySequences.forKey(KeySequences.Key.LEFT, true)));
    }

    @Test
    public void homeEndRespectApplicationCursorMode() {
        assertEquals("\033[H", text(KeySequences.forKey(KeySequences.Key.HOME, false)));
        assertEquals("\033[F", text(KeySequences.forKey(KeySequences.Key.END, false)));
        assertEquals("\033OH", text(KeySequences.forKey(KeySequences.Key.HOME, true)));
        assertEquals("\033OF", text(KeySequences.forKey(KeySequences.Key.END, true)));
    }

    @Test
    public void pagingAndEditKeys() {
        assertEquals("\033[5~", text(KeySequences.forKey(KeySequences.Key.PGUP, false)));
        assertEquals("\033[6~", text(KeySequences.forKey(KeySequences.Key.PGDN, false)));
        assertEquals("\033[2~", text(KeySequences.forKey(KeySequences.Key.INSERT, false)));
        assertEquals("\033[3~", text(KeySequences.forKey(KeySequences.Key.DEL, false)));
    }

    @Test
    public void ctrlLettersMapToControlCodes() {
        assertArrayEquals(new byte[]{0x03}, KeySequences.ctrl('c'));
        assertArrayEquals(new byte[]{0x03}, KeySequences.ctrl('C'));
        assertArrayEquals(new byte[]{0x01}, KeySequences.ctrl('a'));
        assertArrayEquals(new byte[]{0x1a}, KeySequences.ctrl('z'));
        assertArrayEquals(new byte[]{0x0d}, KeySequences.ctrl('m'));
    }

    @Test
    public void ctrlSymbolsAndUnsupported() {
        assertArrayEquals(new byte[]{27}, KeySequences.ctrl('['));
        assertArrayEquals(new byte[]{31}, KeySequences.ctrl('/'));
        assertArrayEquals(new byte[]{0}, KeySequences.ctrl(' '));
        assertNull(KeySequences.ctrl('1'));
        assertNull(KeySequences.ctrl('~'));
    }

    @Test
    public void altPrefixesEscape() {
        assertArrayEquals(new byte[]{0x1b, 'x'}, KeySequences.alt(new byte[]{'x'}));
        assertArrayEquals(new byte[]{0x1b}, KeySequences.alt(new byte[0]));
        assertArrayEquals(new byte[]{0x1b}, KeySequences.alt(null));
    }

    @Test
    public void composePrintableCombinesLatches() {
        assertArrayEquals(new byte[]{'x'},
                KeySequences.composePrintable('x', false, false));
        assertArrayEquals(new byte[]{0x03},
                KeySequences.composePrintable('c', true, false));
        assertArrayEquals(new byte[]{0x1b, 'x'},
                KeySequences.composePrintable('x', false, true));
        assertArrayEquals(new byte[]{0x1b, 0x03},
                KeySequences.composePrintable('c', true, true));
    }

    @Test
    public void composePrintableKeepsUtf8ForUncontrolledChars() {
        assertArrayEquals("é".getBytes(StandardCharsets.UTF_8),
                KeySequences.composePrintable('é', false, false));
        // Ctrl + non-letter falls back to the literal character bytes.
        assertArrayEquals(new byte[]{'1'},
                KeySequences.composePrintable('1', true, false));
    }
}

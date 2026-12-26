package com.nexbytex.nxcode.ai.context;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.nio.charset.StandardCharsets;

/**
 * Text allow-list and binary sniff used by the project-file picker and the
 * validating workspace source. Unknown extensions are refused rather than
 * decoded blind.
 */
public class AiContextFileTypesTest {

    @Test
    public void supportsCommonSourceAndConfigFormats() {
        String[] files = {"Main.java", "app.js", "style.css", "build.gradle.kts",
                "AndroidManifest.xml", "data.json", "README.md", "notes.txt",
                "index.html", "script.py", "run.sh", "query.sql", "config.yml",
                "app.properties", ".gitignore", "Dockerfile", "Makefile", "gradlew"};
        for (String file : files) {
            assertTrue("expected supported: " + file, AiContextFileTypes.isSupported(file));
        }
    }

    @Test
    public void refusesUnknownAndBinaryishExtensions() {
        String[] files = {"photo.png", "model.tflite", "archive.zip", "app.apk",
                "font.ttf", "video.mp4", "blob", "trailingdot.", ".env", "secrets"};
        for (String file : files) {
            assertFalse("expected unsupported: " + file, AiContextFileTypes.isSupported(file));
        }
        assertFalse(AiContextFileTypes.isSupported(null));
        assertFalse(AiContextFileTypes.isSupported(""));
        assertFalse(AiContextFileTypes.isSupported("   "));
    }

    @Test
    public void extensionMatchingIsCaseInsensitive() {
        assertTrue(AiContextFileTypes.isSupported("Main.JAVA"));
        assertTrue(AiContextFileTypes.isSupported("README.MD"));
        assertEquals("java", AiContextFileTypes.extensionOf("Main.JAVA"));
    }

    @Test
    public void sniffAcceptsTextWithWhitespaceControlCharacters() {
        byte[] text = "line one\r\n\tindented\fform feed\nline two"
                .getBytes(StandardCharsets.UTF_8);

        assertFalse(AiContextFileTypes.looksBinary(text));
        assertFalse(AiContextFileTypes.looksBinary(new byte[0]));
        assertFalse(AiContextFileTypes.looksBinary(null));
    }

    @Test
    public void sniffRejectsNulBytesEvenInTinyFiles() {
        assertTrue(AiContextFileTypes.looksBinary(new byte[]{'a', 0, 'b'}));
    }

    @Test
    public void sniffRejectsControlHeavyContent() {
        byte[] control = new byte[128];
        for (int i = 0; i < control.length; i++) {
            control[i] = 0x01;
        }

        assertTrue(AiContextFileTypes.looksBinary(control));
    }

    @Test
    public void sniffAllowsASingleStrayControlCharacterInShortText() {
        byte[] text = "short text with one \u0001 control"
                .getBytes(StandardCharsets.UTF_8);

        assertFalse("a tiny file is not declared binary on one byte",
                AiContextFileTypes.looksBinary(text));
    }

    @Test
    public void extensionOfIgnoresLeadingDotsAndTrailingDot() {
        assertNull(AiContextFileTypes.extensionOf(".gitignore"));
        assertNull(AiContextFileTypes.extensionOf("Makefile"));
        assertNull(AiContextFileTypes.extensionOf("name."));
        assertEquals("md", AiContextFileTypes.extensionOf("docs/readme.md"));
    }
}

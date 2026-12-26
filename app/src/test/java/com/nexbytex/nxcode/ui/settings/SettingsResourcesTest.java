package com.nexbytex.nxcode.ui.settings;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/**
 * Guards the corrected Settings copy: built-in editor languages must not be
 * presented as missing plugins, and behaviour claims must match MotionPolicy.
 */
public class SettingsResourcesTest {

    @Test
    public void coreLanguageRowsDescribeBuiltInEditorSupport() throws Exception {
        String strings = read(moduleFile("src/main/res/values/strings.xml"));
        String javaSub = stringValue(strings, "plugin_java_lang_sub");
        String webSub = stringValue(strings, "plugin_web_langs_sub");

        assertTrue(javaSub, javaSub.contains("Java syntax highlighting"));
        assertTrue(javaSub, javaSub.contains("core editor"));
        assertTrue(javaSub, javaSub.contains("no plugin"));
        assertFalse(javaSub, javaSub.contains("Not yet implemented"));

        assertTrue(webSub, webSub.contains("HTML, CSS, and JavaScript"));
        assertTrue(webSub, webSub.contains("core editor"));
        assertTrue(webSub, webSub.contains("no plugin"));
        assertFalse(webSub, webSub.contains("Not yet implemented"));

        String source = read(moduleFile(
                "src/main/java/com/nexbytex/nxcode/ui/settings/PluginsSettingsFragment.java"));
        assertTrue(source.contains(
                "bindCoreCapabilityRow(view.findViewById(R.id.plugin_java_lang)"));
        assertTrue(source.contains(
                "bindCoreCapabilityRow(view.findViewById(R.id.plugin_web_langs)"));
        assertFalse("built-in highlighting must not use the missing-plugin label",
                source.contains(
                        "bindPlaceholderRow(view.findViewById(R.id.plugin_java_lang)"));
        assertFalse("built-in highlighting must not use the missing-plugin label",
                source.contains(
                        "bindPlaceholderRow(view.findViewById(R.id.plugin_web_langs)"));

        for (String id : new String[]{"plugin_markdown_row", "plugin_git_row", "plugin_rest_row"}) {
            assertTrue(id + " is still unimplemented",
                    source.contains("bindPlaceholderRow(view.findViewById(R.id." + id + ")"));
        }
    }

    @Test
    public void reduceMotionCopyMatchesMotionPolicy() throws Exception {
        String strings = read(moduleFile("src/main/res/values/strings.xml"));
        String subtitle = stringValue(strings, "appearance_reduce_motion_sub");

        assertTrue(subtitle, subtitle.contains("splash"));
        assertTrue(subtitle, subtitle.contains("entrance"));
        assertFalse("MotionPolicy does not gate scrolling", subtitle.contains("scroll"));
    }

    @Test
    public void backupNoteListsTerminalPreferences() throws Exception {
        String strings = read(moduleFile("src/main/res/values/strings.xml"));
        String note = stringValue(strings, "storage_backup_note");

        assertTrue(note, note.contains("terminal preferences"));
    }

    private String stringValue(String xml, String name) {
        String marker = "name=\"" + name + "\"";
        int nameIndex = xml.indexOf(marker);
        assertTrue("missing string: " + name, nameIndex >= 0);
        int start = xml.indexOf('>', nameIndex);
        int end = xml.indexOf("</string>", start);
        assertTrue("unterminated string: " + name, start >= 0 && end > start);
        return xml.substring(start + 1, end);
    }

    private File moduleFile(String path) {
        File file = new File(path);
        if (!file.isFile()) {
            file = new File("app", path);
        }
        assertTrue("missing file: " + path + " from " + new File(".").getAbsolutePath(),
                file.isFile());
        return file;
    }

    private String read(File file) throws IOException {
        return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
    }
}

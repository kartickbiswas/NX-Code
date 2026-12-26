package com.nexbytex.nxcode.ui.settings;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Collections;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Guards the claim that English is the only translated language: every
 * locale-qualified values directory must be declared here, and the Language
 * screen must not expose a selector for languages whose resources do not ship.
 */
public class LanguageResourcesTest {

    private static final Pattern LOCALE_DIR =
            Pattern.compile("^values-([a-z]{2,3})(?:-r([A-Z]{2}))?$");
    private static final Pattern BCP47_DIR =
            Pattern.compile("^values-b\\+(.+)$");

    @Test
    public void onlyEnglishTranslationsExist() {
        Set<String> locales = new TreeSet<>();
        locales.add("en");

        File[] dirs = resourceRoot().listFiles(File::isDirectory);
        assertNotNull(dirs);
        for (File dir : dirs) {
            Matcher locale = LOCALE_DIR.matcher(dir.getName());
            if (locale.matches()) {
                locales.add(locale.group(1).toLowerCase(Locale.ROOT));
            }
            Matcher bcp47 = BCP47_DIR.matcher(dir.getName());
            if (bcp47.matches()) {
                locales.add(bcp47.group(1).split("\\+")[0].toLowerCase(Locale.ROOT));
            }
        }

        assertEquals("adding a translation requires updating the language UI and tests",
                Collections.singleton("en"), locales);
    }

    @Test
    public void languageScreenHasNoSelectorForUnsupportedLanguages() throws Exception {
        File layout = new File(resourceRoot(), "layout/fragment_settings_language.xml");
        String xml = new String(Files.readAllBytes(layout.toPath()), StandardCharsets.UTF_8);

        assertFalse("no language radio selector may ship without translations",
                xml.contains("<RadioGroup") || xml.contains("<RadioButton"));
        assertFalse(xml.contains("language_system"));
        assertFalse(xml.contains("language_group"));
        assertTrue(xml.contains("@string/language_english"));
        assertTrue(xml.contains("@string/language_only_available"));
    }

    @Test
    public void languageScreenShowsTheOnlySupportedLanguage() throws Exception {
        File layout = new File(resourceRoot(), "layout/fragment_settings_language.xml");
        String xml = new String(Files.readAllBytes(layout.toPath()), StandardCharsets.UTF_8);
        assertTrue(xml.contains("android:id=\"@+id/language_current\""));
        assertTrue(xml.contains("@string/language_note"));
    }

    private File resourceRoot() {
        File res = new File("src/main/res");
        if (!res.isDirectory()) {
            res = new File("app/src/main/res");
        }
        assertTrue("resource directory not found from " + new File(".").getAbsolutePath(),
                res.isDirectory());
        return res;
    }
}

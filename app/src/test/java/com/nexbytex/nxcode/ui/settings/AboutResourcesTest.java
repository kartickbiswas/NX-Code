package com.nexbytex.nxcode.ui.settings;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.regex.Pattern;

/**
 * Guards the About screen against invented destinations. Only application
 * metadata, the notices document that ships in the build, the release notes for
 * this version and the locally generated diagnostic report may be presented as
 * actions; every other row has to state that it is not configured.
 */
public class AboutResourcesTest {

    /** Rows that must read as inert facts rather than buttons. */
    private static final String[] UNAVAILABLE_ROW_IDS = {
            "about_check_updates", "about_documentation", "about_privacy",
            "about_terms", "about_follow_us"
    };

    /** Rows that must lead somewhere real. */
    private static final String[] FUNCTIONAL_ROW_IDS = {
            "about_licenses", "about_whats_new", "about_report_problem"
    };

    private static final Pattern EXTERNAL_URL =
            Pattern.compile("https?://(?!schemas\\.android\\.com/)[^\\s\"<]+");

    @Test
    public void metadataIsReadFromApplicationPackage() throws Exception {
        String source = read(moduleFile(
                "src/main/java/com/nexbytex/nxcode/ui/settings/AppBuildInfo.java"));

        assertTrue("version must come from PackageManager",
                source.contains("getPackageInfo"));
        assertTrue("build number must use the long version code",
                source.contains("PackageInfoCompat.getLongVersionCode"));
        assertFalse("no hardcoded version string may ship", source.contains("\"1.0\""));
        assertFalse("no hardcoded build number may ship", source.contains("versionCode = 1"));

        String screen = read(moduleFile(
                "src/main/java/com/nexbytex/nxcode/ui/settings/AboutSettingsFragment.java"));
        assertTrue("the screen must read the installed package, not restate it",
                screen.contains("AppBuildInfo.read"));

        String layout = read(moduleFile("src/main/res/layout/fragment_settings_about.xml"));
        assertTrue(layout.contains("android:id=\"@+id/about_name\""));
        assertTrue(layout.contains("android:id=\"@+id/about_version\""));
        assertTrue(layout.contains("android:id=\"@+id/about_build\""));
    }

    @Test
    public void unavailableRowsAreLabelledAndNotClickable() throws Exception {
        String layout = read(moduleFile("src/main/res/layout/fragment_settings_about.xml"));
        String strings = read(moduleFile("src/main/res/values/strings.xml"));
        for (String id : UNAVAILABLE_ROW_IDS) {
            String row = rowBlock(layout, id);
            assertTrue(id + " must point at its own not-configured string",
                    row.contains("@string/" + id + "_unavailable"));
            assertFalse(id + " must not show an action chevron",
                    row.contains("rowShowChevron=\"true\""));

            int valueStart = strings.indexOf("name=\"" + id + "_unavailable\"");
            assertTrue(id + " must define its not-configured string", valueStart >= 0);
            String value = strings.substring(valueStart, strings.indexOf("</string>", valueStart));
            assertTrue(id + " must say it is not configured",
                    value.contains("Not configured"));
        }

        String source = read(moduleFile(
                "src/main/java/com/nexbytex/nxcode/ui/settings/AboutSettingsFragment.java"));
        for (String id : UNAVAILABLE_ROW_IDS) {
            assertFalse(id + " must not be bound to an action",
                    source.contains("R.id." + id));
        }
    }

    @Test
    public void everyOfferedActionIsBoundToARealDestination() throws Exception {
        String layout = read(moduleFile("src/main/res/layout/fragment_settings_about.xml"));
        String source = read(moduleFile(
                "src/main/java/com/nexbytex/nxcode/ui/settings/AboutSettingsFragment.java"));
        for (String id : FUNCTIONAL_ROW_IDS) {
            assertTrue(id + " must show an action chevron",
                    rowBlock(layout, id).contains("rowShowChevron=\"true\""));
            assertTrue(id + " must be wired", source.contains("R.id." + id));
        }

        String nav = read(moduleFile("src/main/res/navigation/nav_graph.xml"));
        assertTrue(nav.contains("android:id=\"@+id/licensesFragment\""));
        assertTrue(nav.contains("com.nexbytex.nxcode.ui.settings.LicensesFragment"));
        assertTrue(nav.contains("android:id=\"@+id/whatsNewFragment\""));
        assertTrue(nav.contains("com.nexbytex.nxcode.ui.settings.WhatsNewFragment"));

        String licenses = read(moduleFile(
                "src/main/java/com/nexbytex/nxcode/ui/settings/LicensesFragment.java"));
        assertTrue(licenses.contains("THIRD_PARTY_NOTICES.md"));
        assertTrue(licenses.contains("getAssets().open"));

        String gradle = read(rootFile("app/build.gradle.kts"));
        assertTrue("the notices document must be packaged into assets",
                gradle.contains("THIRD_PARTY_NOTICES.md"));
        assertTrue(gradle.contains("copyThirdPartyNotices"));

        String notices = read(rootFile("THIRD_PARTY_NOTICES.md"));
        assertTrue(notices.contains("# Third-Party Notices"));
        assertTrue(notices.contains("Termux terminal-emulator"));
        assertTrue(notices.contains("LiteRT-LM Android"));
    }

    @Test
    public void releaseNotesComeFromTheShippedHighlightArray() throws Exception {
        String screen = read(moduleFile(
                "src/main/java/com/nexbytex/nxcode/ui/settings/WhatsNewFragment.java"));
        assertTrue("the list must render the packaged array",
                screen.contains("R.array.whats_new_highlights"));
        assertTrue("the heading must use the installed version",
                screen.contains("AppBuildInfo.read"));
        assertFalse("no release date may be invented", screen.contains("2026-"));

        String strings = read(moduleFile("src/main/res/values/strings.xml"));
        int arrayStart = strings.indexOf("<string-array name=\"whats_new_highlights\">");
        int arrayEnd = strings.indexOf("</string-array>", arrayStart);
        assertTrue("the highlight array must ship", arrayStart >= 0 && arrayEnd > arrayStart);
        String array = strings.substring(arrayStart, arrayEnd);
        int items = array.split("<item>", -1).length - 1;
        assertTrue("the release notes must not be empty", items >= 5);
        assertTrue("the scope note must admit that only this build is covered",
                strings.contains("earlier versions are not listed"));
    }

    @Test
    public void reportProblemStaysOnTheDevice() throws Exception {
        String source = read(moduleFile(
                "src/main/java/com/nexbytex/nxcode/ui/settings/AboutSettingsFragment.java"));
        assertTrue("the report must be copyable locally",
                source.contains("ClipboardManager") && source.contains("ClipData.newPlainText"));
        assertTrue("the dialog must state that submission is not configured",
                source.contains("R.string.about_report_problem_note"));

        String strings = read(moduleFile("src/main/res/values/strings.xml"));
        assertTrue("the note must say submission is not configured",
                strings.contains("cannot submit this report"));

        String dialog = read(moduleFile("src/main/res/layout/dialog_diagnostic_report.xml"));
        assertTrue("the report must be readable on screen",
                dialog.contains("android:textIsSelectable=\"true\""));
    }

    @Test
    public void licensesScreenStatesItsScope() throws Exception {
        String layout = read(moduleFile("src/main/res/layout/fragment_settings_licenses.xml"));
        assertTrue(layout.contains("android:id=\"@+id/licenses_scope_note\""));
        assertTrue(layout.contains("android:id=\"@+id/licenses_body\""));
        assertTrue(layout.contains("android:textIsSelectable=\"true\""));
        assertTrue(layout.contains("@string/licenses_scope_note"));

        String strings = read(moduleFile("src/main/res/values/strings.xml"));
        assertTrue("the notices list must not claim to be exhaustive",
                strings.contains("not a complete dependency inventory"));
    }

    @Test
    public void noInventedExternalDestinationShips() throws Exception {
        String[] files = {
                "src/main/java/com/nexbytex/nxcode/ui/settings/AboutSettingsFragment.java",
                "src/main/java/com/nexbytex/nxcode/ui/settings/WhatsNewFragment.java",
                "src/main/java/com/nexbytex/nxcode/ui/settings/AppBuildInfo.java",
                "src/main/java/com/nexbytex/nxcode/ui/settings/DiagnosticReport.java",
                "src/main/java/com/nexbytex/nxcode/ui/settings/LicensesFragment.java",
                "src/main/res/layout/fragment_settings_about.xml",
                "src/main/res/layout/fragment_settings_whats_new.xml",
                "src/main/res/layout/fragment_settings_licenses.xml"
        };
        for (String name : files) {
            String text = read(moduleFile(name));
            assertFalse(name + " must not reference an external URL",
                    EXTERNAL_URL.matcher(text).find() || text.contains("mailto:"));
            assertFalse(name + " must not launch external intents",
                    text.contains("startActivity") || text.contains("ACTION_VIEW"));
        }

        String strings = read(moduleFile("src/main/res/values/strings.xml"));
        int aboutStart = strings.indexOf("<!-- Settings: about -->");
        int aboutEnd = strings.indexOf("<!-- Settings: third-party licenses -->");
        assertTrue(aboutStart >= 0 && aboutEnd > aboutStart);
        String aboutStrings = strings.substring(aboutStart, aboutEnd);
        assertFalse("the About screen must not advertise unverified URLs",
                aboutStrings.contains("http://") || aboutStrings.contains("https://")
                        || aboutStrings.contains("mailto:"));
    }

    private String rowBlock(String xml, String id) {
        int idIndex = xml.indexOf("android:id=\"@+id/" + id + "\"");
        assertTrue("row not found: " + id, idIndex >= 0);
        int start = xml.lastIndexOf("<com.nexbytex.nxcode.ui.settings.SettingsRowView", idIndex);
        int end = xml.indexOf("/>", idIndex);
        assertTrue("row not terminated: " + id, end > idIndex);
        return xml.substring(start, end);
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

    private File rootFile(String path) {
        File file = new File(repoRoot(), path);
        assertTrue("missing file: " + path + " from " + repoRoot(), file.isFile());
        return file;
    }

    private File repoRoot() {
        File dir = new File(".").getAbsoluteFile();
        while (dir != null) {
            if (new File(dir, "THIRD_PARTY_NOTICES.md").isFile()) {
                return dir;
            }
            dir = dir.getParentFile();
        }
        throw new AssertionError("repository root not found from "
                + new File(".").getAbsolutePath());
    }

    private String read(File file) throws IOException {
        return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
    }
}

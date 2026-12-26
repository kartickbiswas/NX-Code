package com.nexbytex.nxcode.ui.settings;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.nexbytex.nxcode.data.AppSettings;

import org.junit.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/**
 * Guards the Android auto-backup policy: the shipped rules must stay explicit
 * (no template TODOs) and must keep secrets and re-installable payloads out of
 * both cloud backup and device transfer.
 */
public class BackupPolicyTest {

    private static final String[] EXCLUDED_PREFS = {
            "nx_ai_credentials.xml",
            "nx_ai_permissions.xml",
            "nx_local_model_prefs.xml",
            "nx_plugin_prefs.xml",
    };

    @Test
    public void legacyRulesBackUpSettingsAndRegistryOnly() throws Exception {
        String xml = read("backup_rules.xml");

        assertFalse("template guidance must not ship as the policy",
                xml.contains("Sample backup rules file") || xml.contains("TODO"));
        assertTrue(xml.contains("<full-backup-content>"));
        assertTrue("settings must still be backed up",
                xml.contains("<include domain=\"sharedpref\" path=\".\" />"));
        assertTrue("the workspace registry must still be backed up",
                xml.contains("<include domain=\"database\" path=\".\" />"));
        assertFalse("private file storage must not be backed up",
                xml.contains("<include domain=\"file\""));
        for (String fileName : EXCLUDED_PREFS) {
            assertTrue("missing exclusion for " + fileName,
                    xml.contains("path=\"" + fileName + "\""));
        }
    }

    @Test
    public void modernRulesCoverCloudBackupAndDeviceTransfer() throws Exception {
        String xml = read("data_extraction_rules.xml");

        assertFalse("template guidance must not ship as the policy",
                xml.contains("Sample data extraction rules file") || xml.contains("TODO"));
        assertTrue(xml.contains("<cloud-backup>"));
        assertTrue(xml.contains("<device-transfer>"));
        assertFalse("private file storage must not be transferred",
                xml.contains("<include domain=\"file\""));
        for (String fileName : EXCLUDED_PREFS) {
            int first = xml.indexOf("path=\"" + fileName + "\"");
            int second = first < 0 ? -1 : xml.indexOf("path=\"" + fileName + "\"", first + 1);
            assertTrue("missing exclusion for " + fileName, first >= 0);
            assertTrue("device transfer must exclude " + fileName, second > first);
        }
    }

    @Test
    public void manifestDeclaresBothPolicies() throws Exception {
        File manifest = new File(projectRoot(), "AndroidManifest.xml");
        String xml = new String(Files.readAllBytes(manifest.toPath()), StandardCharsets.UTF_8);

        assertTrue(xml.contains("android:fullBackupContent=\"@xml/backup_rules\""));
        assertTrue(xml.contains("android:dataExtractionRules=\"@xml/data_extraction_rules\""));
        assertTrue(xml.contains("android:allowBackup=\"true\""));
    }

    @Test
    public void permissionGrantsUseTheExcludedPreferencesFile() {
        assertEquals("nx_ai_permissions.xml", AppSettings.PERMISSION_PREFS_NAME + ".xml");
        assertFalse("the main settings file must not be excluded from backup",
                AppSettings.PREFS_NAME.equals(AppSettings.PERMISSION_PREFS_NAME));
    }

    private static String read(String fileName) throws Exception {
        File file = new File(projectRoot(), "res/xml/" + fileName);
        assertTrue("missing " + file, file.isFile());
        return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
    }

    private static File projectRoot() {
        File root = new File("src/main");
        if (!root.isDirectory()) {
            root = new File("app/src/main");
        }
        assertTrue("source root not found from " + new File(".").getAbsolutePath(),
                root.isDirectory());
        return root;
    }
}

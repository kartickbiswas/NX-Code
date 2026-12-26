package com.nexbytex.nxcode;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.nexbytex.nxcode.data.AppSettings;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

/**
 * Device coverage for the auto-backup exclusion of agent permission grants:
 * grants are written to nx_ai_permissions (excluded by the backup rules), not to
 * the settings file that Android backs up, and legacy grants are migrated lazily.
 */
@RunWith(AndroidJUnit4.class)
public class AiPermissionBackupIsolationTest {

    private static final String READ_KEY = "ai_permission_workspace.read";
    private static final String WRITE_KEY = "ai_permission_workspace.write";

    private Context context;
    private SharedPreferences settingsPrefs;
    private SharedPreferences permissionPrefs;
    private Snapshot originalSettings;
    private Snapshot originalPermissions;

    @Before
    public void setUp() {
        context = ApplicationProvider.getApplicationContext();
        settingsPrefs = context.getSharedPreferences(
                AppSettings.PREFS_NAME, Context.MODE_PRIVATE);
        permissionPrefs = context.getSharedPreferences(
                AppSettings.PERMISSION_PREFS_NAME, Context.MODE_PRIVATE);
        originalSettings = Snapshot.take(settingsPrefs);
        originalPermissions = Snapshot.take(permissionPrefs);
        settingsPrefs.edit().remove(READ_KEY).remove(WRITE_KEY).commit();
        permissionPrefs.edit().remove(READ_KEY).remove(WRITE_KEY).commit();
    }

    @After
    public void tearDown() {
        originalSettings.restore(settingsPrefs);
        originalPermissions.restore(permissionPrefs);
    }

    /** Preserves and restores the two grant keys without touching other preferences. */
    private static final class Snapshot {
        private final boolean readPresent;
        private final String readValue;
        private final boolean writePresent;
        private final String writeValue;

        private Snapshot(SharedPreferences prefs) {
            readPresent = prefs.contains(READ_KEY);
            readValue = prefs.getString(READ_KEY, null);
            writePresent = prefs.contains(WRITE_KEY);
            writeValue = prefs.getString(WRITE_KEY, null);
        }

        static Snapshot take(SharedPreferences prefs) {
            return new Snapshot(prefs);
        }

        void restore(SharedPreferences prefs) {
            SharedPreferences.Editor editor = prefs.edit().remove(READ_KEY).remove(WRITE_KEY);
            if (readPresent && readValue != null) {
                editor.putString(READ_KEY, readValue);
            }
            if (writePresent && writeValue != null) {
                editor.putString(WRITE_KEY, writeValue);
            }
            editor.commit();
        }
    }

    @Test
    public void grantsAreWrittenOnlyToTheExcludedPreferencesFile() {
        AppSettings settings = AppSettings.persisted(context);
        settings.aiPermissionGranted("workspace.read", true);

        assertTrue(settings.aiPermissionGranted("workspace.read"));
        assertFalse("the backed-up settings file must not hold grants",
                settingsPrefs.contains(READ_KEY));
        assertTrue(permissionPrefs.contains(READ_KEY));
        assertEquals("true", permissionPrefs.getString(READ_KEY, null));

        settings.aiPermissionGranted("workspace.read", false);

        assertFalse(settings.aiPermissionGranted("workspace.read"));
        assertFalse(settingsPrefs.contains(READ_KEY));
        assertEquals("false", permissionPrefs.getString(READ_KEY, null));
    }

    @Test
    public void legacyGrantInTheSettingsFileIsMigratedOnRead() {
        settingsPrefs.edit().putString(WRITE_KEY, "true").commit();
        permissionPrefs.edit().remove(WRITE_KEY).commit();

        AppSettings settings = AppSettings.persisted(context);

        assertTrue("a grant saved by an older build must keep working",
                settings.aiPermissionGranted("workspace.write"));
        assertFalse("migration must clear the backed-up copy",
                settingsPrefs.contains(WRITE_KEY));
        assertTrue(permissionPrefs.contains(WRITE_KEY));
        assertEquals("true", permissionPrefs.getString(WRITE_KEY, null));
    }
}

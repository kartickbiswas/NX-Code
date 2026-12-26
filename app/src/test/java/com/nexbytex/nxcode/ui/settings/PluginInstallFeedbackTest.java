package com.nexbytex.nxcode.ui.settings;

import static org.junit.Assert.assertEquals;

import com.nexbytex.nxcode.data.plugin.PluginError;

import org.junit.Test;

/** Install/update feedback stays actionable: distinct categories for distinct user actions. */
public class PluginInstallFeedbackTest {

    @Test
    public void validationFailuresCollapseIntoInvalidPackage() {
        PluginError[] validationErrors = {
                PluginError.INVALID_PACKAGE,
                PluginError.INVALID_MANIFEST,
                PluginError.INVALID_ID,
                PluginError.INVALID_NAME,
                PluginError.INVALID_VERSION,
                PluginError.INVALID_API_VERSION,
                PluginError.INVALID_ENTRY_POINT,
                PluginError.UNKNOWN_PERMISSION,
                PluginError.UNKNOWN_EXTENSION_POINT,
                PluginError.UNSUPPORTED_EXTENSION,
                PluginError.INVALID_EXTENSION
        };
        for (PluginError error : validationErrors) {
            assertEquals(error.name(),
                    PluginInstallFeedback.Kind.INVALID_PACKAGE,
                    PluginInstallFeedback.kindFor(error));
        }
    }

    @Test
    public void actionableFailuresKeepTheirOwnCategory() {
        assertEquals(PluginInstallFeedback.Kind.INCOMPATIBLE,
                PluginInstallFeedback.kindFor(PluginError.INCOMPATIBLE_API));
        assertEquals(PluginInstallFeedback.Kind.ALREADY_INSTALLED,
                PluginInstallFeedback.kindFor(PluginError.ALREADY_INSTALLED));
        assertEquals(PluginInstallFeedback.Kind.RESERVED_ID,
                PluginInstallFeedback.kindFor(PluginError.RESERVED_ID));
        assertEquals(PluginInstallFeedback.Kind.PROTECTED,
                PluginInstallFeedback.kindFor(PluginError.BUILT_IN_PROTECTED));
        assertEquals(PluginInstallFeedback.Kind.PERMISSION,
                PluginInstallFeedback.kindFor(PluginError.PERMISSION_DENIED));
        assertEquals(PluginInstallFeedback.Kind.STORAGE,
                PluginInstallFeedback.kindFor(PluginError.STORAGE_FAILED));
        assertEquals(PluginInstallFeedback.Kind.STORAGE,
                PluginInstallFeedback.kindFor(PluginError.READ_FAILED));
    }

    @Test
    public void packageStateAndDowngradeAreReportedSeparately() {
        assertEquals(PluginInstallFeedback.Kind.PACKAGE_STATE,
                PluginInstallFeedback.kindFor(PluginError.MISSING_PACKAGE));
        assertEquals(PluginInstallFeedback.Kind.PACKAGE_STATE,
                PluginInstallFeedback.kindFor(PluginError.INTEGRITY_FAILED));
        assertEquals(PluginInstallFeedback.Kind.DOWNGRADE,
                PluginInstallFeedback.kindFor(PluginError.VERSION_DOWNGRADE));
    }

    @Test
    public void lifecycleFailuresFallBackToGeneric() {
        assertEquals(PluginInstallFeedback.Kind.GENERIC,
                PluginInstallFeedback.kindFor(PluginError.NOT_FOUND));
        assertEquals(PluginInstallFeedback.Kind.GENERIC,
                PluginInstallFeedback.kindFor(PluginError.ACTIVATION_FAILED));
        assertEquals(PluginInstallFeedback.Kind.GENERIC,
                PluginInstallFeedback.kindFor(PluginError.PLUGIN_DISABLED));
        assertEquals(PluginInstallFeedback.Kind.GENERIC,
                PluginInstallFeedback.kindFor(PluginError.INVALID_PATH));
    }
}

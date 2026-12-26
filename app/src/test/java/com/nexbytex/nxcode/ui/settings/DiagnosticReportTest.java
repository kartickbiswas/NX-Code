package com.nexbytex.nxcode.ui.settings;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * The diagnostic report must read as a labelled block and must never present a
 * fact that was not supplied, which is what makes it safe to copy out of the app.
 */
public class DiagnosticReportTest {

    @Test
    public void fieldsAreLabelledInInsertionOrder() {
        DiagnosticReport report = DiagnosticReport.builder("NX Code diagnostic report")
                .addField("Version", "1.0")
                .addField("Build number", "1")
                .addField("Android", "14 (API 34)")
                .build();

        String[] lines = report.getText().split("\n");
        assertEquals("NX Code diagnostic report", lines[0]);
        assertEquals("", lines[1]);
        assertEquals("Version: 1.0", lines[2]);
        assertEquals("Build number: 1", lines[3]);
        assertEquals("Android: 14 (API 34)", lines[4]);
        assertEquals(3, report.getFieldCount());
    }

    @Test
    public void missingValuesAreOmitted() {
        DiagnosticReport report = DiagnosticReport.builder("Title")
                .addField("Version", "1.0")
                .addField("Build number", null)
                .addField("Device", "   ")
                .build();

        assertFalse("an unmeasured field must not appear",
                report.getText().contains("Build number"));
        assertFalse("a blank field must not appear", report.getText().contains("Device"));
        assertEquals(1, report.getFieldCount());
    }

    @Test
    public void noteIsSeparateFromFields() {
        String text = DiagnosticReport.builder("Title")
                .addField("Version", "1.0")
                .setNote("Submission is not configured for this build.")
                .build()
                .getText();

        assertTrue(text.endsWith("Submission is not configured for this build."));
        assertTrue("the note must sit below a blank line",
                text.contains("Version: 1.0\n\nSubmission"));
    }

    @Test
    public void emptyReportIsNotANullAndNotAWhitespaceStub() {
        String text = DiagnosticReport.builder(null).build().getText();
        assertEquals("", text);
    }

    @Test
    public void builderIsReusableAndReportsAreIndependent() {
        DiagnosticReport.Builder builder = DiagnosticReport.builder("Title")
                .addField("Version", "1.0");
        String first = builder.build().getText();
        builder.addField("Theme", "dark");
        String second = builder.build().getText();

        assertFalse("an earlier report must not change afterwards",
                second.equals(first));
        assertTrue(first.contains("Version: 1.0"));
        assertFalse(first.contains("Theme"));
    }
}

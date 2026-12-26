package com.nexbytex.nxcode.ui.settings;

import java.util.ArrayList;
import java.util.List;

/**
 * The plain-text summary offered by About → Report a Problem. Formatting is kept
 * free of Android types so the layout of the report is unit-testable; the values
 * themselves are gathered by the screen from this device and this package only.
 */
public final class DiagnosticReport {

    private static final String BLANK_LINE = "\n\n";

    private final String title;
    private final List<String> fields;
    private final String note;

    private DiagnosticReport(String title, List<String> fields, String note) {
        this.title = title;
        this.fields = fields;
        this.note = note;
    }

    public static Builder builder(String title) {
        return new Builder(title);
    }

    public String getText() {
        StringBuilder text = new StringBuilder();
        if (!isBlank(title)) {
            text.append(title);
        }
        if (!fields.isEmpty()) {
            if (text.length() > 0) {
                text.append(BLANK_LINE);
            }
            for (int i = 0; i < fields.size(); i++) {
                if (i > 0) {
                    text.append('\n');
                }
                text.append(fields.get(i));
            }
        }
        if (!isBlank(note)) {
            if (text.length() > 0) {
                text.append(BLANK_LINE);
            }
            text.append(note);
        }
        return text.toString();
    }

    public int getFieldCount() {
        return fields.size();
    }

    public static final class Builder {

        private final String title;
        private final List<String> fields = new ArrayList<>();
        private String note;

        private Builder(String title) {
            this.title = title;
        }

        /**
         * A field with no value is left out rather than reported as empty, so the
         * summary never implies that something was checked when it was not.
         */
        public Builder addField(String label, String value) {
            if (isBlank(label) || isBlank(value)) {
                return this;
            }
            fields.add(label + ": " + value);
            return this;
        }

        public Builder setNote(String note) {
            this.note = note;
            return this;
        }

        public DiagnosticReport build() {
            return new DiagnosticReport(title, new ArrayList<>(fields), note);
        }
    }

    private static boolean isBlank(String value) {
        return value == null || value.trim().isEmpty();
    }
}

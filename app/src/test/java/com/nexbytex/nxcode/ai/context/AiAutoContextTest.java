package com.nexbytex.nxcode.ai.context;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import com.nexbytex.nxcode.ai.AiContextKind;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public class AiAutoContextTest {

    @Test
    public void combineKeepsExplicitOrderAndAppendsAutomatic() {
        AiContextAttachment explicit = attachment("editor.open-file:a.java", "a.java");
        AiContextAttachment automatic = attachment("workspace.file:b.java", "b.java");

        List<AiContextAttachment> merged =
                AiAutoContext.combine(Collections.singletonList(explicit),
                        Collections.singletonList(automatic));

        assertEquals(2, merged.size());
        assertEquals(explicit, merged.get(0));
        assertEquals(automatic, merged.get(1));
    }

    @Test
    public void combineNeverDuplicatesAnExplicitlyAttachedFile() {
        AiContextAttachment explicit = attachment("workspace.file:b.java", "b.java");
        AiContextAttachment sameFile = attachment("workspace.file:b.java", "b.java");

        List<AiContextAttachment> merged =
                AiAutoContext.combine(Collections.singletonList(explicit),
                        Collections.singletonList(sameFile));

        assertEquals(1, merged.size());
        assertEquals(explicit, merged.get(0));
    }

    @Test
    public void combineDropsDuplicatesInsideTheAutomaticList() {
        AiContextAttachment first = attachment("workspace.file:b.java", "b.java");
        AiContextAttachment second = attachment("workspace.file:b.java", "b.java");

        List<AiContextAttachment> merged = AiAutoContext.combine(
                Collections.emptyList(), Arrays.asList(first, second));

        assertEquals(1, merged.size());
    }

    @Test
    public void combineReturnsTheExplicitListWhenNothingIsAutomatic() {
        List<AiContextAttachment> explicit =
                Collections.singletonList(attachment("editor.open-file:a.java", "a.java"));

        assertEquals(explicit,
                AiAutoContext.combine(explicit, Collections.emptyList()));
    }

    @Test
    public void sanitizePathAcceptsPlainWorkspacePaths() {
        assertEquals("app/src/Main.java", AiAutoContext.sanitizePath("app/src/Main.java"));
        assertEquals("app/src/Main.java", AiAutoContext.sanitizePath("  app\\src\\Main.java "));
        assertEquals("Main.java", AiAutoContext.sanitizePath("./Main.java"));
    }

    @Test
    public void sanitizePathRefusesUnsafeOrUnsupportedValues() {
        String[] rejected = {
                "",
                "/etc/passwd",
                "../outside.java",
                "app/../../outside.java",
                "app//Main.java",
                "app/./Main.java",
                "notes.bin",
                "image.png",
                "config/.env",
                "secrets/release.jks"
        };
        for (String value : rejected) {
            assertEquals("must reject: " + value, "", AiAutoContext.sanitizePath(value));
        }
        assertEquals("", AiAutoContext.sanitizePath(null));
    }

    @Test
    public void sanitizePathsDropsInvalidEntriesAndDuplicates() {
        List<String> sanitized = AiAutoContext.sanitizePaths(Arrays.asList(
                "app/Main.java",
                "app/Main.java",
                "/absolute.java",
                "docs/readme.md",
                ""));

        assertEquals(Arrays.asList("app/Main.java", "docs/readme.md"), sanitized);
    }

    @Test
    public void sanitizePathsCapsTheCount() {
        List<String> many = new ArrayList<>();
        for (int i = 0; i < AiAutoContext.MAX_PROJECT_FILES + 4; i++) {
            many.add("src/File" + i + ".java");
        }

        List<String> sanitized = AiAutoContext.sanitizePaths(many);

        assertEquals(AiAutoContext.MAX_PROJECT_FILES, sanitized.size());
        assertTrue(sanitized.contains("src/File0.java"));
    }

    @Test
    public void sanitizePathsHandlesNullAndEmpty() {
        assertEquals(Collections.emptyList(), AiAutoContext.sanitizePaths(null));
        assertEquals(Collections.emptyList(),
                AiAutoContext.sanitizePaths(Collections.emptyList()));
    }

    private static AiContextAttachment attachment(String id, String label) {
        return new AiContextAttachment(AiContextAttachment.Kind.PROJECT_FILES, label,
                new StubSource(id, label));
    }

    /** Minimal source with a fixed id so duplicate rules can be tested. */
    private static final class StubSource implements AssemblableContextSource {
        private final String id;
        private final String label;

        StubSource(String id, String label) {
            this.id = id;
            this.label = label;
        }

        @Override
        public String getId() {
            return id;
        }

        @Override
        public AiContextKind getKind() {
            return AiContextKind.WORKSPACE;
        }

        @Override
        public String getWorkspaceId() {
            return "ws";
        }

        @Override
        public String getDescription() {
            return label;
        }

        @Override
        public ContextReadResult readContent() {
            return ContextReadResult.ok(label);
        }
    }
}

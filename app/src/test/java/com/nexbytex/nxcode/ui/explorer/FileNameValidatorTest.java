package com.nexbytex.nxcode.ui.explorer;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;

import com.nexbytex.nxcode.R;
import com.nexbytex.nxcode.data.workspace.WorkspaceManifest;

import org.junit.Test;

import java.util.Collections;
import java.util.Set;

public class FileNameValidatorTest {

    private static final Set<String> NONE = Collections.emptySet();

    @Test
    public void acceptsSimpleName() {
        assertEquals(FileNameValidator.Result.OK,
                FileNameValidator.validate("index.js", NONE));
        assertEquals(FileNameValidator.Result.OK,
                FileNameValidator.validate("my folder", NONE));
        assertEquals(FileNameValidator.Result.OK,
                FileNameValidator.validate("main.py", NONE));
    }

    @Test
    public void trimsWhitespaceAroundName() {
        assertEquals(FileNameValidator.Result.OK,
                FileNameValidator.validate("   notes.md   ", NONE));
        assertEquals(FileNameValidator.Result.EXISTS,
                FileNameValidator.validate("  app.js  ", Collections.singleton("app.js")));
    }

    @Test
    public void rejectsEmptyName() {
        assertEquals(FileNameValidator.Result.EMPTY, FileNameValidator.validate("", NONE));
        assertEquals(FileNameValidator.Result.EMPTY, FileNameValidator.validate("    ", NONE));
    }

    @Test
    public void rejectsTooLongName() {
        StringBuilder name = new StringBuilder();
        for (int i = 0; i <= FileNameValidator.MAX_LENGTH; i++) {
            name.append('a');
        }
        assertEquals(FileNameValidator.Result.TOO_LONG,
                FileNameValidator.validate(name.toString(), NONE));
        assertEquals(FileNameValidator.Result.OK,
                FileNameValidator.validate(name.substring(0, FileNameValidator.MAX_LENGTH),
                        NONE));
    }

    @Test
    public void rejectsDotNames() {
        assertEquals(FileNameValidator.Result.NOT_ALLOWED, FileNameValidator.validate(".", NONE));
        assertEquals(FileNameValidator.Result.NOT_ALLOWED,
                FileNameValidator.validate("..", NONE));
        assertEquals(FileNameValidator.Result.OK,
                FileNameValidator.validate("...file", NONE));
    }

    @Test
    public void rejectsInvalidCharacters() {
        String control = String.valueOf((char) 1);
        String[] invalid = {"/", "\\", ":", "*", "?", "\"", "<", ">", "|", "\n", "\t",
                control};
        for (String c : invalid) {
            assertEquals("char " + (int) c.charAt(0),
                    FileNameValidator.Result.INVALID_CHARS,
                    FileNameValidator.validate("bad" + c + "name", NONE));
        }
    }

    @Test
    public void rejectsDuplicateNamesCaseInsensitively() {
        Set<String> existing = Collections.singleton("Script.js");
        assertEquals(FileNameValidator.Result.EXISTS,
                FileNameValidator.validate("script.js", existing));
        assertEquals(FileNameValidator.Result.EXISTS,
                FileNameValidator.validate("SCRIPT.JS", existing));
        assertEquals(FileNameValidator.Result.OK,
                FileNameValidator.validate("other.js", existing));
    }

    @Test
    public void rejectsManifestNameAsProtected() {
        assertEquals(FileNameValidator.Result.PROTECTED,
                FileNameValidator.validate(WorkspaceManifest.FILE_NAME, NONE));
    }

    @Test
    public void allowsRenameToOwnNameButRejectsRenameOntoSibling() {
        Set<String> existing = new java.util.HashSet<>();
        existing.add("notes.md");
        existing.add("app.js");
        // Renaming notes.md to its own name is a no-op, not a collision.
        assertEquals(FileNameValidator.Result.OK,
                FileNameValidator.validate("notes.md", existing, "notes.md"));
        // Renaming app.js onto notes.md collides with the sibling.
        assertEquals(FileNameValidator.Result.EXISTS,
                FileNameValidator.validate("notes.md", existing, "app.js"));
        // Renaming to a free name is fine.
        assertEquals(FileNameValidator.Result.OK,
                FileNameValidator.validate("readme.md", existing, "app.js"));
    }

    @Test
    public void mapsResultsToMessageResources() {
        assertEquals(R.string.explorer_error_name_required,
                FileNameValidator.messageFor(FileNameValidator.Result.EMPTY));
        assertEquals(R.string.explorer_error_name_too_long,
                FileNameValidator.messageFor(FileNameValidator.Result.TOO_LONG));
        assertEquals(R.string.explorer_error_name_reserved,
                FileNameValidator.messageFor(FileNameValidator.Result.NOT_ALLOWED));
        assertEquals(R.string.explorer_error_name_exists,
                FileNameValidator.messageFor(FileNameValidator.Result.EXISTS));
        assertEquals(R.string.explorer_error_name_invalid,
                FileNameValidator.messageFor(FileNameValidator.Result.INVALID_CHARS));
        assertEquals(R.string.explorer_error_protected,
                FileNameValidator.messageFor(FileNameValidator.Result.PROTECTED));
        assertNotEquals(R.string.explorer_error_name_required,
                FileNameValidator.messageFor(FileNameValidator.Result.OK));
    }
}

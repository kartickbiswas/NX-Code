package com.nexbytex.nxcode.data.workspace;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.nexbytex.nxcode.data.model.WorkspaceRecord;
import com.nexbytex.nxcode.data.storage.FakeWorkspaceStorage;
import com.nexbytex.nxcode.data.storage.WorkspaceStorage;

import org.junit.Before;
import org.junit.Test;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

public class WorkspaceScaffoldTest {

    private static final String ROOT = FakeWorkspaceStorage.ROOT;

    private FakeWorkspaceStorage storage;
    private String directory;

    @Before
    public void setUp() {
        storage = new FakeWorkspaceStorage();
        storage.addDirectory(ROOT);
        storage.grantPermission(ROOT);
        directory = storage.getOrCreateDirectory(ROOT, "Project");
    }

    @Test
    public void websiteWritesStarterFilesWithEscapedTitle() {
        boolean ok = WorkspaceScaffold.write(storage, directory,
                WorkspaceRecord.TYPE_WEBSITE, "A <Site> & Co", Collections.emptyMap());

        assertTrue(ok);
        String index = storage.fileContent(directory, "index.html");
        assertNotNull(index);
        assertTrue(index.contains("<title>A &lt;Site&gt; &amp; Co</title>"));
        assertNotNull(storage.fileContent(directory, "style.css"));
        String script = storage.fileContent(directory, "script.js");
        assertNotNull(script);
        assertTrue(script.contains("A <Site> & Co"));
    }

    @Test
    public void blankAndAndroidWriteNoFiles() {
        assertTrue(WorkspaceScaffold.write(storage, directory,
                WorkspaceRecord.TYPE_BLANK, "Empty", Collections.emptyMap()));
        assertTrue(storage.listChildren(directory).isEmpty());

        assertTrue(WorkspaceScaffold.write(storage, directory,
                WorkspaceRecord.TYPE_ANDROID, "App", Collections.emptyMap()));
        assertTrue(storage.listChildren(directory).isEmpty());
    }

    @Test
    public void pythonWritesMainFile() {
        boolean ok = WorkspaceScaffold.write(storage, directory,
                WorkspaceRecord.TYPE_PYTHON, "PyTool", Collections.emptyMap());

        assertTrue(ok);
        String main = storage.fileContent(directory, "main.py");
        assertNotNull(main);
        assertTrue(main.contains("def main():"));
        assertTrue(main.contains("PyTool"));
        assertTrue(storage.listChildren(directory).size() == 1);
    }

    @Test
    public void nodeJavaScriptWritesPackageAndEntry() {
        Map<String, String> config = new HashMap<>();
        config.put(WorkspaceScaffold.KEY_TECHNOLOGY, "JavaScript");

        boolean ok = WorkspaceScaffold.write(storage, directory,
                WorkspaceRecord.TYPE_NODEJS, "Cool Api", config);

        assertTrue(ok);
        String packageJson = storage.fileContent(directory, "package.json");
        assertNotNull(packageJson);
        assertTrue(packageJson.contains("\"name\": \"cool-api\""));
        assertTrue(packageJson.contains("\"main\": \"index.js\""));
        assertNotNull(storage.fileContent(directory, "index.js"));
        assertNull(storage.fileContent(directory, "tsconfig.json"));
        for (WorkspaceStorage.Child child : storage.listChildren(directory)) {
            assertFalse(child.isDirectory());
        }
    }

    @Test
    public void nodeDefaultsToJavaScriptWithoutTechnology() {
        boolean ok = WorkspaceScaffold.write(storage, directory,
                WorkspaceRecord.TYPE_NODEJS, "Plain", Collections.emptyMap());

        assertTrue(ok);
        assertNotNull(storage.fileContent(directory, "index.js"));
        assertNull(storage.fileContent(directory, "tsconfig.json"));
    }

    @Test
    public void nodeTypeScriptWritesConfigAndSrcEntry() {
        Map<String, String> config = new HashMap<>();
        config.put(WorkspaceScaffold.KEY_TECHNOLOGY, "TypeScript");

        boolean ok = WorkspaceScaffold.write(storage, directory,
                WorkspaceRecord.TYPE_NODEJS, "Cool Api", config);

        assertTrue(ok);
        String packageJson = storage.fileContent(directory, "package.json");
        assertNotNull(packageJson);
        assertTrue(packageJson.contains("\"typescript\""));
        assertNotNull(storage.fileContent(directory, "tsconfig.json"));
        String src = storage.getOrCreateDirectory(directory, "src");
        assertNotNull(storage.fileContent(src, "index.ts"));
        assertNull(storage.fileContent(directory, "index.js"));
    }

    @Test
    public void returnsFalseWhenAnyWriteFails() {
        storage.failWrites = true;

        assertFalse(WorkspaceScaffold.write(storage, directory,
                WorkspaceRecord.TYPE_WEBSITE, "Site", Collections.emptyMap()));
    }

    @Test
    public void slugRules() {
        assertEquals("my-cool-site", WorkspaceScaffold.slug("My Cool Site"));
        assertEquals("my-cool-site", WorkspaceScaffold.slug("My  Cool!!Site"));
        assertEquals("workspace", WorkspaceScaffold.slug("!!!"));
        assertEquals("workspace", WorkspaceScaffold.slug("   "));
        assertEquals("api-2", WorkspaceScaffold.slug("API 2"));
    }
}

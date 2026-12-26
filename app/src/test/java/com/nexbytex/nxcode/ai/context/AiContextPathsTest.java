package com.nexbytex.nxcode.ai.context;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

/**
 * Workspace-relative path derivation from storage labels. Every fallback keeps
 * the bare file name; a traversing or non-nesting path is never produced.
 */
public class AiContextPathsTest {

    @Test
    public void nestsParentBelowRoot() {
        assertEquals("app/src/Main.java",
                AiContextPaths.relativize("Download/MyApp", "Download/MyApp/app/src",
                        "Main.java"));
    }

    @Test
    public void fileAtRootUsesBareName() {
        assertEquals("README.md",
                AiContextPaths.relativize("Download/MyApp", "Download/MyApp", "README.md"));
    }

    @Test
    public void normalizesBackslashesAndOuterSlashes() {
        assertEquals("lib/util.js",
                AiContextPaths.relativize("\\Download\\MyApp\\",
                        "Download/MyApp/lib/", "util.js"));
    }

    @Test
    public void fallsBackToNameWhenLabelsDoNotNest() {
        assertEquals("Main.java",
                AiContextPaths.relativize("Download/One", "Download/Two/src",
                        "Main.java"));
        assertEquals("Main.java",
                AiContextPaths.relativize("Download/MyApp", "Other/MyApp/src",
                        "Main.java"));
        assertEquals("Main.java",
                AiContextPaths.relativize("Download/MyAppSuffix", "Download/MyApp",
                        "Main.java"));
    }

    @Test
    public void fallsBackToNameWhenLabelsAreMissing() {
        assertEquals("Main.java", AiContextPaths.relativize(null, "a/b", "Main.java"));
        assertEquals("Main.java", AiContextPaths.relativize("a/b", null, "Main.java"));
        assertEquals("Main.java", AiContextPaths.relativize("", "", "Main.java"));
    }

    @Test
    public void neverProducesTraversingDirectories() {
        assertEquals("Main.java",
                AiContextPaths.relativize("root", "root/../elsewhere", "Main.java"));
        assertEquals("Main.java",
                AiContextPaths.relativize("root", "root/src/..hidden", "Main.java"));
        assertEquals("the bare file name is the last-resort fallback",
                "..Main.java",
                AiContextPaths.relativize("root", "root/src", "..Main.java"));
    }

    @Test
    public void trimsFileNameAndKeepsNestedRelativeDirectory() {
        assertEquals("src/Main.java",
                AiContextPaths.relativize("ws", "ws/src", "  Main.java  "));
        assertEquals("", AiContextPaths.relativize("ws", "ws", "   "));
    }
}

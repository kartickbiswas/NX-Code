package com.nexbytex.nxcode.ui.common;

import static org.junit.Assert.assertEquals;

import com.nexbytex.nxcode.data.plugin.ExtensionContribution;
import com.nexbytex.nxcode.data.plugin.ExtensionPoint;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Core/plugin project-type merge rules consumed by Create and Project Settings. */
public class ProjectTypeOptionsTest {

    private static final List<ProjectTypeOptions.Option> BUILT_INS = Arrays.asList(
            new ProjectTypeOptions.Option("blank", "Blank"),
            new ProjectTypeOptions.Option("website", "Website"));

    private static ExtensionContribution contribution(String pluginId, String extensionId,
                                                      String type, String label) {
        Map<String, String> data = new HashMap<>();
        data.put(ProjectTypeOptions.DATA_TYPE, type);
        data.put(ProjectTypeOptions.DATA_LABEL, label);
        return new ExtensionContribution(pluginId, ExtensionPoint.PROJECT_TYPE,
                extensionId, data);
    }

    @Test
    public void keepsBuiltinsFirstAndAppendsPluginTypes() {
        List<ProjectTypeOptions.Option> options = ProjectTypeOptions.merge(BUILT_INS,
                Collections.singletonList(
                        contribution("com.example.tool", "formatterType",
                                "formatter", "Formatter")));
        assertEquals(3, options.size());
        assertEquals("blank", options.get(0).getType());
        assertEquals("website", options.get(1).getType());
        assertEquals("formatter", options.get(2).getType());
        assertEquals("Formatter", options.get(2).getLabel());
    }

    @Test
    public void builtinTypesCannotBeReplacedByPlugins() {
        List<ProjectTypeOptions.Option> options = ProjectTypeOptions.merge(BUILT_INS,
                Arrays.asList(
                        contribution("com.example.a", "a", "website", "Hijacked Website"),
                        contribution("com.example.a", "b", "formatter", "Formatter")));
        assertEquals(3, options.size());
        assertEquals("Website", options.get(1).getLabel());
        assertEquals("formatter", options.get(2).getType());
    }

    @Test
    public void skipsMalformedAndDuplicateContributions() {
        Map<String, String> missingLabel = new HashMap<>();
        missingLabel.put(ProjectTypeOptions.DATA_TYPE, "unlabeled");
        List<ProjectTypeOptions.Option> options = ProjectTypeOptions.merge(BUILT_INS, Arrays.asList(
                new ExtensionContribution("com.example.a", ExtensionPoint.PROJECT_TYPE,
                        "missingLabel", missingLabel),
                new ExtensionContribution("com.example.a", ExtensionPoint.EDITOR,
                        "editor", Collections.singletonMap(
                                ProjectTypeOptions.DATA_TYPE, "editorType")),
                contribution("com.example.a", "blankType", "  ", "Blank-ish"),
                contribution("com.example.a", "formatterType", "formatter", "  "),
                contribution("com.example.a", "dup1", "formatter", "Formatter"),
                contribution("com.example.a", "dup2", "formatter", "Duplicate")));
        assertEquals(3, options.size());
        assertEquals("formatter", options.get(2).getType());
        assertEquals("Formatter", options.get(2).getLabel());
    }

    @Test
    public void trimsPluginValuesAndHandlesNullContributions() {
        List<ProjectTypeOptions.Option> nullOptions =
                ProjectTypeOptions.merge(BUILT_INS, null);
        assertEquals(2, nullOptions.size());

        List<ProjectTypeOptions.Option> options = ProjectTypeOptions.merge(BUILT_INS,
                Collections.singletonList(
                        contribution("com.example.a", "f", "  formatter  ", "  Formatter  ")));
        assertEquals("formatter", options.get(2).getType());
        assertEquals("Formatter", options.get(2).getLabel());
        assertEquals("blank", options.get(0).getType());
    }
}

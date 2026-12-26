package com.nexbytex.nxcode.data.plugin;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.nexbytex.nxcode.data.model.WorkspaceRecord;

import org.junit.Test;

/** Value-rule validation: identity, version, API version, entry point, permissions. */
public class ManifestValidatorTest {

    private final ManifestValidator validator = new ManifestValidator();

    private static String manifestJson(String id, String version, int apiVersion,
                                       String entryPoint, String permissionsArray) {
        return "{\"id\":\"" + id + "\",\"name\":\"Tool\",\"version\":\"" + version + "\","
                + "\"apiVersion\":" + apiVersion
                + (entryPoint.isEmpty() ? "" : ",\"entryPoint\":\"" + entryPoint + "\"")
                + (permissionsArray.isEmpty() ? "" : ",\"permissions\":" + permissionsArray)
                + "}";
    }

    private PluginResult<PluginManifest> validate(String id, String version, int apiVersion) {
        return validator.parseAndValidate(manifestJson(id, version, apiVersion, "", ""));
    }

    private static String withExtensions(String extensionsArray) {
        return "{\"id\":\"a.b\",\"name\":\"Tool\",\"version\":\"1.0.0\",\"apiVersion\":1,"
                + "\"extensions\":" + extensionsArray + "}";
    }

    private static String projectTypeExtension(String extensionId, String type, String label) {
        return "{\"point\":\"projectType\",\"id\":\"" + extensionId + "\","
                + "\"data\":{\"type\":\"" + type + "\",\"label\":\"" + label + "\"}}";
    }

    @Test
    public void acceptsValidManifest() {
        PluginResult<PluginManifest> result =
                validate("com.example.tool", "1.2.3", PluginApiVersion.CURRENT);
        assertTrue(result.isSuccess());
        assertEquals("com.example.tool", result.getData().getId());
    }

    @Test
    public void acceptsPrereleaseVersions() {
        assertTrue(validate("a.b", "1.0.0-beta.1", 1).isSuccess());
        assertTrue(validate("a.b", "1.0.0-rc.2", 1).isSuccess());
    }

    @Test
    public void rejectsMalformedIds() {
        assertEquals(PluginError.INVALID_ID, validate("UPPER.case", "1.0.0", 1).getError());
        assertEquals(PluginError.INVALID_ID, validate("has space", "1.0.0", 1).getError());
        assertEquals(PluginError.INVALID_ID, validate("../evil", "1.0.0", 1).getError());
        assertEquals(PluginError.INVALID_ID, validate("a/b", "1.0.0", 1).getError());
        assertEquals(PluginError.INVALID_ID, validate("..", "1.0.0", 1).getError());
        assertEquals(PluginError.INVALID_ID, validate(".hidden", "1.0.0", 1).getError());
        assertEquals(PluginError.INVALID_ID, validate("-leading", "1.0.0", 1).getError());
        assertEquals(PluginError.INVALID_ID, validate("trailing-", "1.0.0", 1).getError());
        assertEquals(PluginError.INVALID_ID, validate("a..b", "1.0.0", 1).getError());
        assertEquals(PluginError.INVALID_ID, validate("a\\b", "1.0.0", 1).getError());
    }

    @Test
    public void rejectsOverlongId() {
        StringBuilder id = new StringBuilder("a");
        for (int i = 0; i < 128; i++) {
            id.append('b');
        }
        assertEquals(PluginError.INVALID_ID, validate(id.toString(), "1.0.0", 1).getError());
    }

    @Test
    public void acceptsSafeIds() {
        assertTrue(validator.isValidId("builtin.website"));
        assertTrue(validator.isValidId("com.example.my-plugin_2"));
        assertTrue(validator.isValidId("a"));
    }

    @Test
    public void rejectsMalformedVersions() {
        assertEquals(PluginError.INVALID_VERSION, validate("a.b", "1.0", 1).getError());
        assertEquals(PluginError.INVALID_VERSION, validate("a.b", "v1.0.0", 1).getError());
        assertEquals(PluginError.INVALID_VERSION, validate("a.b", "abc", 1).getError());
        assertEquals(PluginError.INVALID_VERSION, validate("a.b", "1.0.0+build", 1).getError());
    }

    @Test
    public void rejectsNonPositiveApiVersion() {
        assertEquals(PluginError.INVALID_API_VERSION, validate("a.b", "1.0.0", 0).getError());
        assertEquals(PluginError.INVALID_API_VERSION, validate("a.b", "1.0.0", -3).getError());
    }

    @Test
    public void rejectsOverlongName() {
        StringBuilder name = new StringBuilder();
        for (int i = 0; i < 101; i++) {
            name.append('x');
        }
        String json = "{\"id\":\"a.b\",\"name\":\"" + name + "\",\"version\":\"1.0.0\","
                + "\"apiVersion\":1}";
        assertEquals(PluginError.INVALID_NAME, validator.parseAndValidate(json).getError());
    }

    @Test
    public void rejectsUnsafeEntryPoints() {
        assertEquals(PluginError.INVALID_ENTRY_POINT,
                validator.parseAndValidate(manifestJson("a.b", "1.0.0", 1, "../etc/passwd", ""))
                        .getError());
        assertEquals(PluginError.INVALID_ENTRY_POINT,
                validator.parseAndValidate(manifestJson("a.b", "1.0.0", 1, "/abs/path", ""))
                        .getError());
        assertEquals(PluginError.INVALID_ENTRY_POINT,
                validator.parseAndValidate(manifestJson("a.b", "1.0.0", 1, "a\\b", ""))
                        .getError());
        assertEquals(PluginError.INVALID_ENTRY_POINT,
                validator.parseAndValidate(manifestJson("a.b", "1.0.0", 1, "a b", ""))
                        .getError());
    }

    @Test
    public void acceptsSafeAndEmptyEntryPoints() {
        assertTrue(validator.parseAndValidate(
                manifestJson("a.b", "1.0.0", 1, "", "")).isSuccess());
        assertTrue(validator.parseAndValidate(
                manifestJson("a.b", "1.0.0", 1, "src/index.js", "")).isSuccess());
    }

    @Test
    public void rejectsUnknownPermissions() {
        PluginResult<PluginManifest> result = validator.parseAndValidate(
                manifestJson("a.b", "1.0.0", 1, "", "[\"workspace.read\",\"root.device\"]"));
        assertEquals(PluginError.UNKNOWN_PERMISSION, result.getError());
    }

    @Test
    public void acceptsKnownPermissions() {
        PluginResult<PluginManifest> result = validator.parseAndValidate(
                manifestJson("a.b", "1.0.0", 1, "",
                        "[\"workspace.read\",\"workspace.write\",\"workspace.create\","
                                + "\"terminal.execute\",\"network.access\"]"));
        assertTrue(result.isSuccess());
        assertEquals(5, result.getData().getPermissions().size());
    }

    @Test
    public void parseAndValidateRejectsBrokenJsonWithInvalidManifest() {
        assertEquals(PluginError.INVALID_MANIFEST,
                validator.parseAndValidate("not json").getError());
        assertEquals(PluginError.INVALID_MANIFEST, validator.parseAndValidate(null).getError());
    }

    @Test
    public void checkIdReportsUnsafeStrings() {
        assertFalse(validator.checkId(null).isSuccess());
        assertFalse(validator.checkId("").isSuccess());
        assertFalse(validator.isValidId("../escape"));
        assertTrue(validator.checkId("com.example.ok").isSuccess());
    }

    // ------------------------------------------------------------------ extensions

    @Test
    public void acceptsConsumableProjectTypeExtension() {
        PluginResult<PluginManifest> result = validator.parseAndValidate(withExtensions(
                "[" + projectTypeExtension("formatterType", "formatter", "Formatter") + "]"));
        assertTrue(result.isSuccess());
        assertEquals(1, result.getData().getExtensions().size());
        assertEquals("projectType", result.getData().getExtensions().get(0).getPointId());
    }

    @Test
    public void rejectsUnknownExtensionPoint() {
        assertEquals(PluginError.UNKNOWN_EXTENSION_POINT, validator.parseAndValidate(
                withExtensions("[{\"point\":\"nope\",\"id\":\"x\"}]")).getError());
    }

    @Test
    public void rejectsReservedExtensionPointsWithoutRuntimeConsumers() {
        for (String point : new String[]{
                "language", "editor", "theme", "command", "fileAction", "ai"}) {
            PluginResult<PluginManifest> result = validator.parseAndValidate(
                    withExtensions("[{\"point\":\"" + point + "\",\"id\":\"x\"}]"));
            assertEquals(point, PluginError.UNSUPPORTED_EXTENSION, result.getError());
        }
    }

    @Test
    public void rejectsUnsafeExtensionIds() {
        assertEquals(PluginError.INVALID_EXTENSION, validator.parseAndValidate(
                withExtensions("[{\"point\":\"projectType\",\"id\":\"../run\","
                        + "\"data\":{\"type\":\"formatter\",\"label\":\"F\"}}]")).getError());
        assertEquals(PluginError.INVALID_EXTENSION, validator.parseAndValidate(
                withExtensions("[{\"point\":\"projectType\",\"id\":\"has space\","
                        + "\"data\":{\"type\":\"formatter\",\"label\":\"F\"}}]")).getError());
    }

    @Test
    public void rejectsDuplicateExtensionsAtTheSamePoint() {
        PluginResult<PluginManifest> result = validator.parseAndValidate(withExtensions(
                "[" + projectTypeExtension("dup", "formatter", "Formatter") + ","
                        + projectTypeExtension("dup", "other", "Other") + "]"));
        assertEquals(PluginError.INVALID_EXTENSION, result.getError());
    }

    @Test
    public void rejectsBuiltinProjectTypeRedefinition() {
        String[] builtInTypes = {
                WorkspaceRecord.TYPE_BLANK, WorkspaceRecord.TYPE_WEBSITE,
                WorkspaceRecord.TYPE_ANDROID, WorkspaceRecord.TYPE_NODEJS,
                WorkspaceRecord.TYPE_PYTHON};
        for (int i = 0; i < builtInTypes.length; i++) {
            String type = builtInTypes[i];
            PluginResult<PluginManifest> result = validator.parseAndValidate(withExtensions(
                    "[" + projectTypeExtension("t" + i, type, "Mine") + "]"));
            assertEquals(type, PluginError.INVALID_EXTENSION, result.getError());
            PluginResult<PluginManifest> lowerCase = validator.parseAndValidate(withExtensions(
                    "[" + projectTypeExtension("u" + i, type.toLowerCase(java.util.Locale.ROOT),
                            "Mine") + "]"));
            assertEquals(type.toLowerCase(java.util.Locale.ROOT),
                    PluginError.INVALID_EXTENSION, lowerCase.getError());
        }
    }

    @Test
    public void rejectsProjectTypeWithoutLabelUnsafeTypeOrUnknownData() {
        assertEquals(PluginError.INVALID_EXTENSION, validator.parseAndValidate(
                withExtensions("[{\"point\":\"projectType\",\"id\":\"t\","
                        + "\"data\":{\"type\":\"formatter\"}}]")).getError());
        assertEquals(PluginError.INVALID_EXTENSION, validator.parseAndValidate(
                withExtensions("[{\"point\":\"projectType\",\"id\":\"t\","
                        + "\"data\":{\"type\":\"bad/type\",\"label\":\"F\"}}]")).getError());
        assertEquals(PluginError.INVALID_EXTENSION, validator.parseAndValidate(
                withExtensions("[{\"point\":\"projectType\",\"id\":\"t\","
                        + "\"data\":{\"type\":\"formatter\",\"label\":\"F\",\"x\":\"y\"}}]"))
                .getError());
        String overlongLabel = new String(new char[65]).replace('\0', 'x');
        assertEquals(PluginError.INVALID_EXTENSION, validator.parseAndValidate(withExtensions(
                "[" + projectTypeExtension("t", "formatter", overlongLabel) + "]")).getError());
    }

    @Test
    public void rejectsTooManyExtensionDeclarations() {
        StringBuilder array = new StringBuilder("[");
        for (int i = 0; i <= 32; i++) {
            if (i > 0) {
                array.append(',');
            }
            array.append(projectTypeExtension("type-" + i, "plugin" + i, "Plugin " + i));
        }
        array.append(']');
        assertEquals(PluginError.INVALID_EXTENSION,
                validator.parseAndValidate(withExtensions(array.toString())).getError());
    }
}

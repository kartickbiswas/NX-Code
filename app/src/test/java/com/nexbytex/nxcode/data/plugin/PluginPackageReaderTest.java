package com.nexbytex.nxcode.data.plugin;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/** Local package format v1: a bounded, strict UTF-8 JSON manifest document. */
public class PluginPackageReaderTest {

    private static final String VALID_MANIFEST = "{"
            + "\"id\":\"com.example.tool\","
            + "\"name\":\"Example Tool\","
            + "\"description\":\"Tools\","
            + "\"version\":\"1.2.3\","
            + "\"apiVersion\":1,"
            + "\"type\":\"community\","
            + "\"permissions\":[\"workspace.read\"]"
            + "}";

    private final PluginPackageReader reader = new PluginPackageReader();

    @Test
    public void readsValidPackageAndNormalizesSurroundingWhitespace() {
        PluginResult<PluginPackageReader.PackageData> result =
                reader.read(utf8("\n  " + VALID_MANIFEST + "\n"));

        assertTrue(result.getDetail(), result.isSuccess());
        PluginPackageReader.PackageData data = result.getData();
        assertNotNull(data);
        assertEquals(VALID_MANIFEST, data.getJson());
        assertEquals("com.example.tool", data.getManifest().getId());
        assertEquals("1.2.3", data.getManifest().getVersion());
        assertEquals(1, data.getManifest().getApiVersion());
        assertEquals(Arrays.asList("workspace.read"),
                data.getManifest().getPermissions());
    }

    @Test
    public void stripsUtf8Bom() {
        byte[] json = VALID_MANIFEST.getBytes(StandardCharsets.UTF_8);
        byte[] withBom = new byte[json.length + 3];
        withBom[0] = (byte) 0xEF;
        withBom[1] = (byte) 0xBB;
        withBom[2] = (byte) 0xBF;
        System.arraycopy(json, 0, withBom, 3, json.length);

        PluginResult<PluginPackageReader.PackageData> result = reader.read(withBom);
        assertTrue(result.getDetail(), result.isSuccess());
        assertEquals(VALID_MANIFEST, result.getData().getJson());
    }

    @Test
    public void rejectsEmptyAndWhitespaceOnlyPackages() {
        assertEquals(PluginError.INVALID_PACKAGE, reader.read(new byte[0]).getError());
        assertEquals(PluginError.INVALID_PACKAGE, reader.read(utf8("   \n\t")).getError());
        assertEquals(PluginError.INVALID_PACKAGE, reader.read((byte[]) null).getError());
        assertEquals(PluginError.INVALID_PACKAGE, reader.read((InputStream) null).getError());
    }

    @Test
    public void rejectsOversizedPackagesFromBytesAndStreams() {
        byte[] oversized = new byte[PluginPackageReader.MAX_PACKAGE_BYTES + 1];
        Arrays.fill(oversized, (byte) ' ');
        assertEquals(PluginError.INVALID_PACKAGE, reader.read(oversized).getError());
        assertEquals(PluginError.INVALID_PACKAGE,
                reader.read(new ByteArrayInputStream(oversized)).getError());
    }

    @Test
    public void rejectsArchivesAndBinaryContent() {
        byte[] zip = {(byte) 'P', (byte) 'K', 3, 4, 0, 0, 0, 0};
        assertEquals(PluginError.INVALID_PACKAGE, reader.read(zip).getError());

        byte[] gzip = {(byte) 0x1F, (byte) 0x8B, 8, 0, 0, 0};
        assertEquals(PluginError.INVALID_PACKAGE, reader.read(gzip).getError());

        byte[] withNul = "{ \"id\": \"a.b\" \0 }".getBytes(StandardCharsets.UTF_8);
        assertEquals(PluginError.INVALID_PACKAGE, reader.read(withNul).getError());
    }

    @Test
    public void rejectsMalformedUtf8() {
        byte[] invalid = {'{', (byte) 0xC3, 0x28, '}'};
        assertEquals(PluginError.INVALID_PACKAGE, reader.read(invalid).getError());
    }

    @Test
    public void rejectsNonObjectDocumentsAsPackages() {
        assertEquals(PluginError.INVALID_PACKAGE, reader.read(utf8("[]")).getError());
        assertEquals(PluginError.INVALID_PACKAGE, reader.read(utf8("\"text\"")).getError());
    }

    @Test
    public void rejectsTrailingContentAfterTheManifest() {
        assertEquals(PluginError.INVALID_PACKAGE,
                reader.read(utf8(VALID_MANIFEST + " trailing")).getError());
        assertEquals(PluginError.INVALID_PACKAGE,
                reader.read(utf8(VALID_MANIFEST + "{}")).getError());
        // Only JSON whitespace may follow the manifest.
        assertTrue(reader.read(utf8(VALID_MANIFEST + " \n\t")).isSuccess());
    }

    @Test
    public void delegatesManifestAndExtensionValidation() {
        String brokenJson = "{\"id\":\"com.example.tool\"";
        assertEquals(PluginError.INVALID_MANIFEST, reader.read(utf8(brokenJson)).getError());

        String unknownPermission = "{\"id\":\"com.example.tool\",\"name\":\"T\","
                + "\"version\":\"1.0.0\",\"apiVersion\":1,\"type\":\"community\","
                + "\"permissions\":[\"root.access\"]}";
        assertEquals(PluginError.UNKNOWN_PERMISSION,
                reader.read(utf8(unknownPermission)).getError());

        String unconsumed = "{\"id\":\"com.example.tool\",\"name\":\"T\","
                + "\"version\":\"1.0.0\",\"apiVersion\":1,\"type\":\"community\","
                + "\"extensions\":[{\"point\":\"editor\",\"id\":\"ed\"}]}";
        assertEquals(PluginError.UNSUPPORTED_EXTENSION,
                reader.read(utf8(unconsumed)).getError());
    }

    @Test
    public void reportsStreamReadFailuresSeparately() {
        InputStream failing = new InputStream() {
            @Override
            public int read() throws IOException {
                throw new IOException("disk went away");
            }
        };
        PluginResult<PluginPackageReader.PackageData> result = reader.read(failing);
        assertEquals(PluginError.READ_FAILED, result.getError());
        assertFalse(result.isSuccess());
    }

    private static ByteArrayInputStream utf8(String value) {
        return new ByteArrayInputStream(value.getBytes(StandardCharsets.UTF_8));
    }
}

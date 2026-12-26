package com.nexbytex.nxcode.ai.local;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Test;

/**
 * Descriptor validation: unsafe or inconsistent metadata is rejected at build
 * time so a malformed descriptor can never reach the store or the runtime.
 */
public class LocalModelDescriptorTest {

    private static final String SHA =
            "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef";

    @Test
    public void validDescriptorCarriesAllFields() {
        LocalModelDescriptor descriptor = LocalModelDescriptor.builder(
                        "llama-3.2-1b", "Llama 3.2 1B", "llama-3.2-1b.litertlm", "litertlm")
                .sha256(SHA)
                .sizeBytes(1_024L)
                .estimatedMemoryBytes(2_048L)
                .license("Meta Llama 3.2 Community License")
                .sourceUrl("https://example.invalid/llama")
                .build();

        assertEquals("llama-3.2-1b", descriptor.getId());
        assertEquals("Llama 3.2 1B", descriptor.getDisplayName());
        assertEquals("llama-3.2-1b.litertlm", descriptor.getFileName());
        assertEquals("litertlm", descriptor.getFormat());
        assertEquals(SHA, descriptor.getExpectedSha256());
        assertEquals(Long.valueOf(1_024L), descriptor.getExpectedSizeBytes());
        assertEquals(Long.valueOf(2_048L), descriptor.getEstimatedMemoryBytes());
        assertEquals("Meta Llama 3.2 Community License", descriptor.getLicense());
        assertEquals("https://example.invalid/llama", descriptor.getSourceUrl());
    }

    @Test
    public void optionalFieldsDefaultToNull() {
        LocalModelDescriptor descriptor = LocalModelDescriptor.builder(
                "m", "Model", "m.litertlm", "litertlm").build();

        assertNull(descriptor.getExpectedSha256());
        assertNull(descriptor.getExpectedSizeBytes());
        assertNull(descriptor.getEstimatedMemoryBytes());
        assertNull(descriptor.getLicense());
        assertNull(descriptor.getSourceUrl());
    }

    @Test
    public void rejectsUnsafeFileNames() {
        // Path traversal / separators can never reach the store.
        assertRejects(builderFor("../escape.litertlm", "litertlm"));
        assertRejects(builderFor("sub/dir.litertlm", "litertlm"));
        assertRejects(builderFor("..litertlm", "litertlm"));
        assertRejects(builderFor("", "litertlm"));
    }

    @Test
    public void rejectsFormatExtensionMismatch() {
        // A .bin file must not be claimed as a litertlm model.
        assertRejects(builderFor("model.bin", "litertlm"));
    }

    @Test
    public void rejectsInvalidIdentifiersAndDigests() {
        assertRejects(LocalModelDescriptor.builder(
                "UPPER-CASE", "Model", "m.litertlm", "litertlm"));
        assertRejects(LocalModelDescriptor.builder(
                "m", "   ", "m.litertlm", "litertlm"));
        assertRejects(builderFor("m.litertlm", "litertlm").sha256("not-a-hash"));
        assertRejects(builderFor("m.litertlm", "litertlm").sha256(SHA + "ff"));
        assertRejects(builderFor("m.litertlm", "litertlm").sizeBytes(0L));
        assertRejects(builderFor("m.litertlm", "litertlm").estimatedMemoryBytes(-1L));
        assertRejects(builderFor("m.litertlm", "litertlm").sourceUrl("ftp://model"));
    }

    @Test
    public void sha256IsNormalizedToLowercase() {
        LocalModelDescriptor descriptor = builderFor("m.litertlm", "litertlm")
                .sha256(SHA.toUpperCase(java.util.Locale.ROOT))
                .build();

        assertEquals(SHA, descriptor.getExpectedSha256());
    }

    @Test
    public void toStringDoesNotExposeTheDigest() {
        LocalModelDescriptor descriptor = builderFor("m.litertlm", "litertlm")
                .sha256(SHA)
                .build();

        String shown = descriptor.toString();
        assertFalse("digest must not leak via toString", shown.contains(SHA));
        assertTrue("integrity state is still visible", shown.contains("integrityPinned=true"));
        assertTrue(shown.contains("m.litertlm"));
    }

    // ------------------------------------------------------------------ helpers

    private static LocalModelDescriptor.Builder builderFor(String fileName, String format) {
        return LocalModelDescriptor.builder("test-model", "Test Model", fileName, format);
    }

    private static void assertRejects(LocalModelDescriptor.Builder builder) {
        try {
            builder.build();
            fail("expected IllegalArgumentException for " + builder);
        } catch (IllegalArgumentException expected) {
            // Structured rejection at build time.
        }
    }
}

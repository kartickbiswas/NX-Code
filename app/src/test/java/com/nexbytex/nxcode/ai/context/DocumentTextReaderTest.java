package com.nexbytex.nxcode.ai.context;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Phase 6 ingestion rules: bounded reads, content-first type checks, strict
 * decoding and precise failure statuses. No Android provider is involved; the
 * byte source is a deterministic fake.
 */
public class DocumentTextReaderTest {

    private static final String URI = "content://picked/document";

    @Test
    public void readsUtf8TextVerbatim() {
        byte[] bytes = "class A {\n  int x = 1;\n}\n".getBytes(StandardCharsets.UTF_8);

        DocumentReadResult result = reader(bytes)
                .read(document("A.java", "text/x-java", bytes.length));

        assertEquals(DocumentReadResult.Status.OK, result.getStatus());
        assertEquals("class A {\n  int x = 1;\n}\n", result.getText());
    }

    @Test
    public void acceptsUnknownSizeWhenContentIsValid() {
        byte[] bytes = "plain text".getBytes(StandardCharsets.UTF_8);

        DocumentReadResult result = reader(bytes)
                .read(document("notes.txt", null, -1L));

        assertEquals(DocumentReadResult.Status.OK, result.getStatus());
        assertEquals("plain text", result.getText());
    }

    @Test
    public void stripsUtf8Bom() {
        byte[] text = "hello".getBytes(StandardCharsets.UTF_8);
        byte[] bytes = new byte[text.length + 3];
        bytes[0] = (byte) 0xEF;
        bytes[1] = (byte) 0xBB;
        bytes[2] = (byte) 0xBF;
        System.arraycopy(text, 0, bytes, 3, text.length);

        DocumentReadResult result = reader(bytes)
                .read(document("notes.txt", "text/plain", bytes.length));

        assertEquals(DocumentReadResult.Status.OK, result.getStatus());
        assertEquals("hello", result.getText());
    }

    @Test
    public void decodesUtf16WithBomInsteadOfCallingItBinary() {
        byte[] text = "héllo".getBytes(StandardCharsets.UTF_16LE);
        byte[] bytes = new byte[text.length + 2];
        bytes[0] = (byte) 0xFF;
        bytes[1] = (byte) 0xFE;
        System.arraycopy(text, 0, bytes, 2, text.length);

        DocumentReadResult result = reader(bytes)
                .read(document("notes.txt", "text/plain", bytes.length));

        assertEquals(DocumentReadResult.Status.OK, result.getStatus());
        assertEquals("héllo", result.getText());
    }

    @Test
    public void emptyFileIsReportedEmpty() {
        DocumentReadResult result = reader(new byte[0])
                .read(document("empty.txt", "text/plain", 0L));

        assertEquals(DocumentReadResult.Status.EMPTY, result.getStatus());
        assertNull(result.getText());
    }

    @Test
    public void whitespaceOnlyFileIsReportedEmpty() {
        byte[] bytes = "  \n\t\n".getBytes(StandardCharsets.UTF_8);

        DocumentReadResult result = reader(bytes)
                .read(document("blank.txt", "text/plain", bytes.length));

        assertEquals(DocumentReadResult.Status.EMPTY, result.getStatus());
    }

    @Test
    public void nulByteMarksContentBinary() {
        byte[] bytes = "abc\u0000def".getBytes(StandardCharsets.UTF_8);

        DocumentReadResult result = reader(bytes)
                .read(document("notes.txt", "text/plain", bytes.length));

        assertEquals(DocumentReadResult.Status.BINARY, result.getStatus());
    }

    @Test
    public void imageBytesNamedTxtAreRejectedByContent() {
        byte[] bytes = new byte[]{
                (byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 'x', 'y'};

        DocumentReadResult result = reader(bytes)
                .read(document("notes.txt", "text/plain", bytes.length));

        assertEquals(DocumentReadResult.Status.BINARY, result.getStatus());
    }

    @Test
    public void malformedUtf8IsRejectedInsteadOfReplaced() {
        byte[] bytes = new byte[]{'A', (byte) 0xC3, 0x28};

        DocumentReadResult result = reader(bytes)
                .read(document("notes.txt", "text/plain", bytes.length));

        assertEquals(DocumentReadResult.Status.UNSUPPORTED_ENCODING, result.getStatus());
        assertNull(result.getText());
    }

    @Test
    public void reportedOversizeIsRejectedBeforeOpening() {
        AtomicInteger opens = new AtomicInteger();
        DocumentTextReader reader = new DocumentTextReader(uri -> {
            opens.incrementAndGet();
            return new ByteArrayInputStream("small".getBytes(StandardCharsets.UTF_8));
        }, 10, 100);

        DocumentReadResult result = reader.read(document("big.txt", "text/plain", 100L));

        assertEquals(DocumentReadResult.Status.TOO_LARGE, result.getStatus());
        assertEquals("no bytes should be read for a known oversize file",
                0, opens.get());
    }

    @Test
    public void unannouncedOversizeStreamIsRejected() {
        byte[] bytes = "0123456789A".getBytes(StandardCharsets.UTF_8);
        DocumentTextReader reader = new DocumentTextReader(
                uri -> new ByteArrayInputStream(bytes), 10, 100);

        DocumentReadResult result = reader.read(document("big.txt", "text/plain", -1L));

        assertEquals(DocumentReadResult.Status.TOO_LARGE, result.getStatus());
    }

    @Test
    public void tooManyCharactersIsRejectedNotTruncated() {
        byte[] bytes = "abcdef".getBytes(StandardCharsets.UTF_8);
        DocumentTextReader reader = new DocumentTextReader(
                uri -> new ByteArrayInputStream(bytes), 1024, 5);

        DocumentReadResult result = reader.read(document("long.txt", "text/plain", 6L));

        assertEquals(DocumentReadResult.Status.TOO_LARGE, result.getStatus());
        assertNull(result.getText());
    }

    @Test
    public void missingDocumentIsReported() {
        DocumentReadResult result = new DocumentTextReader(uri -> {
            throw new FileNotFoundException("gone");
        }).read(document("gone.txt", "text/plain", 10L));

        assertEquals(DocumentReadResult.Status.MISSING, result.getStatus());
    }

    @Test
    public void revokedPermissionIsReported() {
        DocumentReadResult result = new DocumentTextReader(uri -> {
            throw new SecurityException("denied");
        }).read(document("private.txt", "text/plain", 10L));

        assertEquals(DocumentReadResult.Status.NO_PERMISSION, result.getStatus());
    }

    @Test
    public void streamFailureIsReportedUnreadable() {
        DocumentReadResult result = new DocumentTextReader(uri -> {
            throw new IOException("broken");
        }).read(document("broken.txt", "text/plain", 10L));

        assertEquals(DocumentReadResult.Status.UNREADABLE, result.getStatus());
    }

    @Test
    public void sensitiveFileNameIsRefusedBeforeOpening() {
        AtomicInteger opens = new AtomicInteger();
        DocumentTextReader reader = new DocumentTextReader(uri -> {
            opens.incrementAndGet();
            return Bytes.stream("SECRET=1");
        });

        DocumentReadResult result = reader.read(
                document("credentials.json", "application/json", 8L));

        assertEquals(DocumentReadResult.Status.EXCLUDED, result.getStatus());
        assertEquals("sensitive files must not be opened", 0, opens.get());
    }

    @Test
    public void resultToStringNeverContainsTheText() {
        DocumentReadResult result =
                reader("TOP_SECRET_BODY".getBytes(StandardCharsets.UTF_8))
                        .read(document("notes.txt", "text/plain", 15L));

        assertTrue(result.isOk());
        assertFalse(result.toString().contains("TOP_SECRET_BODY"));
    }

    private static DocumentTextReader reader(byte[] bytes) {
        return new DocumentTextReader(uri -> new ByteArrayInputStream(bytes));
    }

    private static DocumentRef document(String name, String mime, long size) {
        return new DocumentRef(URI, name, mime, size);
    }

    /** Small helper so inline byte sources stay readable. */
    private static final class Bytes {
        private Bytes() {
        }

        static InputStream stream(String text) {
            return new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8));
        }
    }
}

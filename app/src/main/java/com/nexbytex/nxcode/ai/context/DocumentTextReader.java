package com.nexbytex.nxcode.ai.context;

import android.content.ContentResolver;
import android.net.Uri;

import androidx.annotation.NonNull;

import java.io.ByteArrayOutputStream;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.Objects;

/**
 * Reads one picked document as text through a small, testable byte source.
 *
 * <p>Safety properties:</p>
 * <ul>
 *   <li><b>Bounded.</b> At most {@code maxBytes} are read into memory and at
 *       most {@code maxChars} decoded characters are accepted; a larger
 *       document is reported as {@link DocumentReadResult.Status#TOO_LARGE}
 *       instead of being silently truncated.</li>
 *   <li><b>Content-first.</b> File extensions are only a hint: binary magic
 *       numbers, NUL bytes and control-character density are checked on the
 *       actual bytes, and unknown MIME types do not make a file text.</li>
 *   <li><b>Honest decoding.</b> UTF-8 (with optional BOM) and UTF-16 with a
 *       BOM are decoded strictly; malformed input is rejected rather than
 *       replaced with U+FFFD.</li>
 *   <li><b>Read-only and private.</b> The reader never logs content, and its
 *       exceptions are mapped to statuses without messages.</li>
 * </ul>
 */
public final class DocumentTextReader {

    /** 256 KiB upper bound before decoding; keeps attachment memory predictable. */
    public static final int DEFAULT_MAX_BYTES = 256 * 1024;

    /** Matches the per-segment assembly limit, so one document is never truncated. */
    public static final int DEFAULT_MAX_CHARS = AiContextLimits.DEFAULT_MAX_SEGMENT_CHARS;

    /** Opens the byte stream for a URI; implemented by ContentResolver in the app. */
    public interface Opener {
        @NonNull
        InputStream open(@NonNull String uri) throws IOException;
    }

    private final Opener opener;
    private final int maxBytes;
    private final int maxChars;

    public DocumentTextReader(@NonNull Opener opener) {
        this(opener, DEFAULT_MAX_BYTES, DEFAULT_MAX_CHARS);
    }

    public DocumentTextReader(@NonNull Opener opener, int maxBytes, int maxChars) {
        this.opener = Objects.requireNonNull(opener, "opener");
        if (maxBytes <= 0) {
            throw new IllegalArgumentException("maxBytes must be positive");
        }
        if (maxChars <= 0) {
            throw new IllegalArgumentException("maxChars must be positive");
        }
        this.maxBytes = maxBytes;
        this.maxChars = maxChars;
    }

    /** Reader backed by the app's content resolver; read on a background thread. */
    @NonNull
    public static DocumentTextReader forContentResolver(@NonNull ContentResolver resolver) {
        Objects.requireNonNull(resolver, "resolver");
        return new DocumentTextReader(uri -> {
            InputStream stream = resolver.openInputStream(Uri.parse(uri));
            if (stream == null) {
                throw new FileNotFoundException("no stream for the selected document");
            }
            return stream;
        });
    }

    @NonNull
    public DocumentReadResult read(@NonNull DocumentRef document) {
        Objects.requireNonNull(document, "document");
        if (SensitiveFileNames.isSensitive(document.getDisplayName())) {
            return DocumentReadResult.excluded();
        }
        if (document.hasKnownSize() && document.getSizeBytes() > maxBytes) {
            return DocumentReadResult.tooLarge();
        }

        final InputStream stream;
        try {
            stream = opener.open(document.getUri());
        } catch (SecurityException denied) {
            return DocumentReadResult.noPermission();
        } catch (FileNotFoundException missing) {
            return DocumentReadResult.missing();
        } catch (IOException failure) {
            return DocumentReadResult.unreadable();
        }
        if (stream == null) {
            return DocumentReadResult.unreadable();
        }

        final byte[] bytes;
        try (InputStream input = stream) {
            bytes = readBounded(input, maxBytes);
        } catch (SecurityException denied) {
            return DocumentReadResult.noPermission();
        } catch (IOException failure) {
            return DocumentReadResult.unreadable();
        }
        if (bytes == null) {
            return DocumentReadResult.tooLarge();
        }
        if (bytes.length == 0) {
            return DocumentReadResult.empty();
        }
        // UTF-16 text contains NUL bytes by construction; its BOM is the
        // authoritative signal that the file is text, not binary.
        if (!hasUtf16Bom(bytes)
                && (hasBinaryMagic(bytes) || AiContextFileTypes.looksBinary(bytes))) {
            return DocumentReadResult.binary();
        }

        final String text;
        try {
            text = decode(bytes);
        } catch (CharacterCodingException malformed) {
            return DocumentReadResult.unsupportedEncoding();
        }
        if (text.trim().isEmpty()) {
            return DocumentReadResult.empty();
        }
        if (text.length() > maxChars) {
            return DocumentReadResult.tooLarge();
        }
        return DocumentReadResult.ok(text);
    }

    /** @return all bytes, or {@code null} when the stream exceeds {@code limit} */
    private static byte[] readBounded(@NonNull InputStream stream, int limit) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream(Math.min(limit, 8192));
        byte[] buffer = new byte[8192];
        int total = 0;
        int read;
        while ((read = stream.read(buffer)) != -1) {
            total += read;
            if (total > limit) {
                return null;
            }
            out.write(buffer, 0, read);
        }
        return out.toByteArray();
    }

    @NonNull
    private static String decode(@NonNull byte[] bytes) throws CharacterCodingException {
        Charset charset = StandardCharsets.UTF_8;
        int offset = 0;
        if (bytes.length >= 3 && (bytes[0] & 0xFF) == 0xEF
                && (bytes[1] & 0xFF) == 0xBB && (bytes[2] & 0xFF) == 0xBF) {
            offset = 3;
        } else if (bytes.length >= 2 && (bytes[0] & 0xFF) == 0xFF
                && (bytes[1] & 0xFF) == 0xFE) {
            charset = StandardCharsets.UTF_16LE;
            offset = 2;
        } else if (bytes.length >= 2 && (bytes[0] & 0xFF) == 0xFE
                && (bytes[1] & 0xFF) == 0xFF) {
            charset = StandardCharsets.UTF_16BE;
            offset = 2;
        }
        CharsetDecoder decoder = charset.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT);
        return decoder.decode(
                ByteBuffer.wrap(bytes, offset, bytes.length - offset)).toString();
    }

    private static boolean hasUtf16Bom(@NonNull byte[] bytes) {
        return bytes.length >= 2
                && (((bytes[0] & 0xFF) == 0xFF && (bytes[1] & 0xFF) == 0xFE)
                || ((bytes[0] & 0xFF) == 0xFE && (bytes[1] & 0xFF) == 0xFF));
    }

    /**
     * Recognises common binary container magic numbers. A file named
     * {@code notes.txt} can still be a renamed archive or image; this check
     * catches that before any decoding happens.
     */
    private static boolean hasBinaryMagic(@NonNull byte[] bytes) {
        return startsWith(bytes, 0x25, 0x50, 0x44, 0x46)      // %PDF
                || startsWith(bytes, 0x89, 0x50, 0x4E, 0x47)  // PNG
                || startsWith(bytes, 0xFF, 0xD8, 0xFF)        // JPEG
                || startsWith(bytes, 0x47, 0x49, 0x46, 0x38)  // GIF8
                || startsWith(bytes, 0x50, 0x4B, 0x03, 0x04)  // ZIP / OOXML
                || startsWith(bytes, 0x1F, 0x8B)              // GZIP
                || startsWith(bytes, 0x7F, 0x45, 0x4C, 0x46)  // ELF
                || startsWith(bytes, 0x52, 0x49, 0x46, 0x46); // RIFF
    }

    private static boolean startsWith(@NonNull byte[] bytes, int... prefix) {
        if (bytes.length < prefix.length) {
            return false;
        }
        for (int i = 0; i < prefix.length; i++) {
            if ((bytes[i] & 0xFF) != prefix[i]) {
                return false;
            }
        }
        return true;
    }
}

package com.nexbytex.nxcode.data.plugin;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.json.JSONException;
import org.json.JSONTokener;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;

/**
 * Reads and validates a local NX Code plugin package.
 *
 * <p>Package format v1 is a single plain-text file containing the plugin manifest as one
 * UTF-8 JSON object, at most {@value #MAX_PACKAGE_BYTES} bytes. The recommended file
 * extension is {@code .nxplugin}; a plain {@code .json} file with identical content is
 * accepted because the extension carries no behavior. Archives, binary payloads, dex,
 * scripts and asset files are not read, installed or executed.
 *
 * <p>Content is normalized before installation: a leading UTF-8 BOM is dropped and
 * surrounding whitespace is trimmed, so the stored package is exactly the text that was
 * validated and hashed. Unrecognized top-level keys are ignored so newer manifests stay
 * readable, but every field that drives installation is validated by
 * {@link ManifestValidator}.
 */
public final class PluginPackageReader {

    /** Hard size limit for one package file. */
    public static final int MAX_PACKAGE_BYTES = 64 * 1024;

    /** Recommended file extension for a package handed to the document picker. */
    public static final String RECOMMENDED_EXTENSION = ".nxplugin";

    private final ManifestValidator validator;

    public PluginPackageReader() {
        this(new ManifestValidator());
    }

    PluginPackageReader(@NonNull ManifestValidator validator) {
        this.validator = validator;
    }

    /** Validated package content plus its parsed manifest. */
    public static final class PackageData {
        private final String json;
        private final PluginManifest manifest;

        PackageData(@NonNull String json, @NonNull PluginManifest manifest) {
            this.json = json;
            this.manifest = manifest;
        }

        /** Normalized manifest JSON exactly as it should be persisted. */
        @NonNull
        public String getJson() {
            return json;
        }

        @NonNull
        public PluginManifest getManifest() {
            return manifest;
        }
    }

    /**
     * Reads a bounded package from a stream and validates it. The stream is not closed.
     */
    @NonNull
    public PluginResult<PackageData> read(@Nullable InputStream input) {
        if (input == null) {
            return PluginResult.error(PluginError.INVALID_PACKAGE, "no package selected");
        }
        try {
            return read(readBounded(input));
        } catch (OversizeException e) {
            return PluginResult.error(PluginError.INVALID_PACKAGE, e.getMessage());
        } catch (IOException e) {
            return PluginResult.error(PluginError.READ_FAILED,
                    "could not read package: " + e.getMessage());
        }
    }

    /** Validates raw package bytes. */
    @NonNull
    public PluginResult<PackageData> read(@Nullable byte[] bytes) {
        if (bytes == null || bytes.length == 0) {
            return PluginResult.error(PluginError.INVALID_PACKAGE, "package is empty");
        }
        if (bytes.length > MAX_PACKAGE_BYTES) {
            return PluginResult.error(PluginError.INVALID_PACKAGE,
                    "package exceeds " + MAX_PACKAGE_BYTES + " bytes");
        }
        if (looksBinary(bytes)) {
            return PluginResult.error(PluginError.INVALID_PACKAGE,
                    "package is binary; only a UTF-8 JSON manifest is supported");
        }
        String decoded;
        try {
            decoded = StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes))
                    .toString();
        } catch (CharacterCodingException e) {
            return PluginResult.error(PluginError.INVALID_PACKAGE,
                    "package is not valid UTF-8");
        }
        if (!decoded.isEmpty() && decoded.charAt(0) == '\uFEFF') {
            decoded = decoded.substring(1);
        }
        decoded = decoded.trim();
        if (decoded.isEmpty()) {
            return PluginResult.error(PluginError.INVALID_PACKAGE, "package is empty");
        }
        if (decoded.charAt(0) != '{') {
            return PluginResult.error(PluginError.INVALID_PACKAGE,
                    "package must contain a JSON manifest object");
        }
        // org.json accepts trailing bytes after the first value; a package must be exactly
        // one manifest document, with nothing appended.
        try {
            JSONTokener tokener = new JSONTokener(decoded);
            tokener.nextValue();
            if (tokener.nextClean() != 0) {
                return PluginResult.error(PluginError.INVALID_PACKAGE,
                        "package contains trailing content after the manifest");
            }
        } catch (JSONException e) {
            return PluginResult.error(PluginError.INVALID_MANIFEST,
                    "manifest is not valid JSON: " + e.getMessage());
        }
        PluginResult<PluginManifest> validation = validator.parseAndValidate(decoded);
        if (!validation.isSuccess()) {
            return PluginResult.error(validation.getError(), validation.getDetail());
        }
        return PluginResult.ok(new PackageData(decoded, validation.getData()));
    }

    @NonNull
    private static byte[] readBounded(@NonNull InputStream input) throws IOException {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        byte[] chunk = new byte[4096];
        int total = 0;
        int read;
        while ((read = input.read(chunk)) >= 0) {
            total += read;
            if (total > MAX_PACKAGE_BYTES) {
                throw new OversizeException();
            }
            buffer.write(chunk, 0, read);
        }
        return buffer.toByteArray();
    }

    private static final class OversizeException extends IOException {
        OversizeException() {
            super("package exceeds " + MAX_PACKAGE_BYTES + " bytes");
        }
    }

    private static boolean looksBinary(@NonNull byte[] bytes) {
        for (byte b : bytes) {
            if (b == 0) {
                return true;
            }
        }
        if (bytes.length >= 4 && bytes[0] == 'P' && bytes[1] == 'K'
                && (bytes[2] == 3 || bytes[2] == 5 || bytes[2] == 7)) {
            return true;
        }
        return bytes.length >= 2 && bytes[0] == (byte) 0x1F && bytes[1] == (byte) 0x8B;
    }
}

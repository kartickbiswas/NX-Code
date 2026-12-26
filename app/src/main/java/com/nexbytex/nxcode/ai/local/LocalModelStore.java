package com.nexbytex.nxcode.ai.local;

import androidx.annotation.NonNull;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

/**
 * File-backed store for explicitly imported on-device models.
 *
 * <p>Design rules (Step 8 scope):</p>
 * <ul>
 *   <li><b>No networking.</b> The store has no URL/download code at all —
 *       models arrive only through {@link #importModel}, which consumes a
 *       caller-provided stream (the UI layer decides where it comes from, e.g.
 *       a Storage Access Framework document).</li>
 *   <li><b>No automatic anything.</b> Import and delete happen only on
 *       explicit caller action; nothing scans directories or self-heals.</li>
 *   <li><b>Single copy.</b> A model exists at exactly one deterministic path
 *       ({@code rootDir/fileName}); re-import replaces it atomically via a
 *       temp file + rename.</li>
 *   <li><b>Integrity.</b> SHA-256 is computed while importing and compared
 *       against the descriptor's published digest; {@link #requireIntegrity}
 *       re-verifies before load, memoizing by path+size+mtime so unchanged
 *       files are hashed once.</li>
 * </ul>
 */
public final class LocalModelStore {

    private static final Pattern SAFE_FILE_NAME =
            Pattern.compile("[A-Za-z0-9][A-Za-z0-9._-]{0,127}");
    private static final String TEMP_SUFFIX = ".importing";
    private static final int BUFFER_SIZE = 64 * 1024;
    private static final char[] HEX = "0123456789abcdef".toCharArray();

    /** Probe for usable storage; injectable for deterministic tests. */
    public interface StorageProbe {
        long usableBytes(@NonNull File directory);
    }

    /** Result of a successful import. */
    public static final class ImportResult {

        private final File file;
        private final String sha256;
        private final long sizeBytes;

        ImportResult(@NonNull File file, @NonNull String sha256, long sizeBytes) {
            this.file = file;
            this.sha256 = sha256;
            this.sizeBytes = sizeBytes;
        }

        @NonNull
        public File getFile() {
            return file;
        }

        @NonNull
        public String getSha256() {
            return sha256;
        }

        public long getSizeBytes() {
            return sizeBytes;
        }

        @NonNull
        @Override
        public String toString() {
            return "ImportResult{file=" + file.getName()
                    + ", sha256=" + sha256.substring(0, 12) + "…"
                    + ", sizeBytes=" + sizeBytes + "}";
        }
    }

    /** Memoized digest of an unchanged file. */
    private static final class Verification {

        final String sha256;
        final long length;
        final long lastModified;

        Verification(String sha256, long length, long lastModified) {
            this.sha256 = sha256;
            this.length = length;
            this.lastModified = lastModified;
        }

        boolean matches(File file) {
            return length == file.length() && lastModified == file.lastModified();
        }
    }

    private final File rootDir;
    private final StorageProbe probe;
    private final Map<String, Verification> verified = new ConcurrentHashMap<>();
    private final Object ioLock = new Object();

    // Test hook: counts digest computations to prove the memoization works.
    private volatile int digestRuns;

    public LocalModelStore(@NonNull File rootDir) {
        this(rootDir, File::getUsableSpace);
    }

    public LocalModelStore(@NonNull File rootDir, @NonNull StorageProbe probe) {
        this.rootDir = java.util.Objects.requireNonNull(rootDir, "rootDir");
        this.probe = java.util.Objects.requireNonNull(probe, "probe");
    }

    /** Resolved path for the descriptor's model; rejects unsafe names again. */
    @NonNull
    public File fileFor(@NonNull LocalModelDescriptor descriptor) {
        String name = descriptor.getFileName();
        if (!SAFE_FILE_NAME.matcher(name).matches()) {
            throw new IllegalArgumentException("unsafe model file name");
        }
        return new File(rootDir, name);
    }

    /**
     * Cheap presence check (exists + non-empty + expected size when pinned).
     * Does not hash — integrity is verified at load time via
     * {@link #requireIntegrity}.
     */
    public boolean isPresent(@NonNull LocalModelDescriptor descriptor) {
        File file = fileFor(descriptor);
        if (!file.isFile() || file.length() <= 0) {
            return false;
        }
        Long expected = descriptor.getExpectedSizeBytes();
        return expected == null || file.length() == expected;
    }

    /**
     * Verifies the file against the descriptor's pinned digest and returns the
     * file's actual SHA-256 (lowercase hex).
     *
     * @throws LocalModelException MISSING when absent, CORRUPT on digest mismatch
     */
    @NonNull
    public String requireIntegrity(@NonNull LocalModelDescriptor descriptor) {
        File file = fileFor(descriptor);
        if (!file.isFile()) {
            throw new LocalModelException(LocalModelException.Reason.MISSING,
                    "The model file is missing from local storage");
        }
        String actual = sha256Cached(file);
        String expected = descriptor.getExpectedSha256();
        if (expected != null && !expected.equalsIgnoreCase(actual)) {
            throw new LocalModelException(LocalModelException.Reason.CORRUPT,
                    "The model file failed SHA-256 integrity verification");
        }
        return actual;
    }

    /**
     * Copies {@code source} into the store, verifying it against the
     * descriptor's pinned size/digest. Replaces an existing model atomically;
     * a failed import leaves no partial file behind.
     *
     * @param requiredFreeBytes free space that must remain after the import
     * @throws LocalModelException STORAGE (no space/IO), CORRUPT (mismatch)
     */
    @NonNull
    public ImportResult importModel(@NonNull LocalModelDescriptor descriptor,
                                    @NonNull InputStream source,
                                    long requiredFreeBytes) {
        synchronized (ioLock) {
            File target = fileFor(descriptor);
            File temp = new File(rootDir, descriptor.getFileName() + TEMP_SUFFIX);
            //noinspection ResultOfMethodCallIgnored
            rootDir.mkdirs();
            long usable = probe.usableBytes(rootDir);
            if (usable >= 0 && usable <= requiredFreeBytes) {
                throw new LocalModelException(LocalModelException.Reason.STORAGE,
                        "Not enough free storage to import the model");
            }
            //noinspection ResultOfMethodCallIgnored
            temp.delete();
            String sha256;
            long size;
            try {
                DigestOutputStream out = new DigestOutputStream(temp);
                size = copy(source, out);
                sha256 = out.finish();
            } catch (IOException io) {
                //noinspection ResultOfMethodCallIgnored
                temp.delete();
                throw new LocalModelException(LocalModelException.Reason.STORAGE,
                        "Model import failed (" + io.getClass().getSimpleName() + ")", io);
            } catch (LocalModelException direct) {
                //noinspection ResultOfMethodCallIgnored
                temp.delete();
                throw direct;
            }
            Long expectedSize = descriptor.getExpectedSizeBytes();
            String expectedSha = descriptor.getExpectedSha256();
            boolean sizeOk = expectedSize == null || expectedSize == size;
            boolean shaOk = expectedSha == null || expectedSha.equalsIgnoreCase(sha256);
            if (!sizeOk || !shaOk) {
                //noinspection ResultOfMethodCallIgnored
                temp.delete();
                throw new LocalModelException(LocalModelException.Reason.CORRUPT,
                        "The imported file does not match the model's published checksum");
            }
            if (target.exists() && !target.delete()) {
                //noinspection ResultOfMethodCallIgnored
                temp.delete();
                throw new LocalModelException(LocalModelException.Reason.STORAGE,
                        "The existing model file could not be replaced");
            }
            if (!temp.renameTo(target)) {
                //noinspection ResultOfMethodCallIgnored
                temp.delete();
                throw new LocalModelException(LocalModelException.Reason.STORAGE,
                        "The imported model file could not be moved into place");
            }
            verified.remove(target.getPath());
            verified.put(target.getPath(),
                    new Verification(sha256, target.length(), target.lastModified()));
            return new ImportResult(target, sha256, size);
        }
    }

    /** Deletes the descriptor's model file; idempotent. */
    public void delete(@NonNull LocalModelDescriptor descriptor) {
        synchronized (ioLock) {
            File file = fileFor(descriptor);
            if (file.exists() && !file.delete()) {
                throw new LocalModelException(LocalModelException.Reason.STORAGE,
                        "The model file could not be deleted");
            }
            verified.remove(file.getPath());
        }
    }

    // ---------------------------------------------------------------- internals

    private String sha256Cached(File file) {
        Verification memo = verified.get(file.getPath());
        if (memo != null && memo.matches(file)) {
            return memo.sha256;
        }
        String actual;
        try {
            actual = sha256(file);
        } catch (IOException io) {
            throw new LocalModelException(LocalModelException.Reason.STORAGE,
                    "The model file could not be read ("
                            + io.getClass().getSimpleName() + ")", io);
        }
        verified.put(file.getPath(), new Verification(actual, file.length(), file.lastModified()));
        return actual;
    }

    private String sha256(File file) throws IOException {
        digestRuns++;
        try (InputStream in = new FileInputStream(file)) {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] buffer = new byte[BUFFER_SIZE];
            int read;
            while ((read = in.read(buffer)) != -1) {
                digest.update(buffer, 0, read);
            }
            return toHex(digest.digest());
        } catch (NoSuchAlgorithmException impossible) {
            // SHA-256 is mandated on every Android/JVM platform we support.
            throw new IllegalStateException("SHA-256 unavailable", impossible);
        }
    }

    private static long copy(InputStream source, DigestOutputStream sink) throws IOException {
        byte[] buffer = new byte[BUFFER_SIZE];
        long total = 0;
        int read;
        try {
            while ((read = source.read(buffer)) != -1) {
                sink.write(buffer, 0, read);
                total += read;
            }
        } finally {
            try {
                sink.close();
            } catch (IOException ignored) {
                // Best effort — errors surface through the digest/verify path.
            }
        }
        return total;
    }

    private static String toHex(byte[] bytes) {
        char[] out = new char[bytes.length * 2];
        for (int i = 0; i < bytes.length; i++) {
            int value = bytes[i] & 0xFF;
            out[i * 2] = HEX[value >>> 4];
            out[i * 2 + 1] = HEX[value & 0x0F];
        }
        return new String(out);
    }

    /** File output stream that digests everything written and closes cleanly. */
    private static final class DigestOutputStream extends OutputStream {

        private final MessageDigest digest;
        private final OutputStream delegate;
        private boolean closed;

        DigestOutputStream(File file) {
            MessageDigest created;
            try {
                created = MessageDigest.getInstance("SHA-256");
            } catch (NoSuchAlgorithmException impossible) {
                // SHA-256 is mandated on every Android/JVM platform we support.
                throw new IllegalStateException("SHA-256 unavailable", impossible);
            }
            this.digest = created;
            try {
                this.delegate = new FileOutputStream(file);
            } catch (IOException io) {
                throw new LocalModelException(LocalModelException.Reason.STORAGE,
                        "The model file could not be created ("
                                + io.getClass().getSimpleName() + ")", io);
            }
        }

        @Override
        public void write(int b) throws IOException {
            digest.update((byte) b);
            delegate.write(b);
        }

        @Override
        public void write(byte[] b, int off, int len) throws IOException {
            digest.update(b, off, len);
            delegate.write(b, off, len);
        }

        @Override
        public void close() throws IOException {
            if (!closed) {
                closed = true;
                delegate.close();
            }
        }

        String finish() {
            return toHex(digest.digest());
        }
    }

    // Visible for tests: how many times a file was actually hashed.
    int digestRuns() {
        return digestRuns;
    }
}

package com.nexbytex.nxcode.ui.editor;

import android.content.Context;

import androidx.annotation.NonNull;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.List;

/**
 * Draft store in app-internal storage: one file per workspace, never inside the user's
 * SAF tree, so recovery works even when the workspace itself is unreachable.
 *
 * <p>The file is a versioned header plus one tab-separated, Base64-encoded line per
 * draft. Writes go to a sibling temp file that is fsynced and atomically moved over the
 * previous snapshot, so a crash leaves either the old or the new complete file, never a
 * half-written one. Damaged files are moved aside instead of being parsed roughly; a
 * single malformed line only costs that draft.
 */
public final class FileEditorDraftStore implements EditorDraftStore {

    static final String DIRECTORY_NAME = "editor-drafts";
    static final String HEADER = "NXCODE-DRAFTS 1";
    static final int MAX_DRAFTS = 20;
    static final int MAX_DRAFT_CHARS = 500_000;
    static final long MAX_FILE_BYTES = 8L * 1024L * 1024L;

    private static final int FIELD_COUNT = 10;
    private static final String EXTENSION = ".drafts";
    private static final String TEMP_SUFFIX = ".tmp";
    private static final String CORRUPT_MARKER = ".corrupt-";

    private final File directory;
    private final File draftFile;
    private final File tempFile;
    private final int maxDrafts;
    private final int maxDraftChars;
    private final long maxFileBytes;

    public FileEditorDraftStore(@NonNull Context context, @NonNull String workspaceId) {
        this(new File(context.getApplicationContext().getFilesDir(), DIRECTORY_NAME),
                workspaceId);
    }

    /** Test seam: caller supplies the directory instead of app-internal storage. */
    FileEditorDraftStore(@NonNull File directory, @NonNull String workspaceId) {
        this(directory, workspaceId, MAX_DRAFTS, MAX_DRAFT_CHARS, MAX_FILE_BYTES);
    }

    FileEditorDraftStore(@NonNull File directory, @NonNull String workspaceId, int maxDrafts,
                         int maxDraftChars, long maxFileBytes) {
        this.directory = directory;
        this.draftFile = new File(directory, fileNameFor(workspaceId));
        this.tempFile = new File(directory, draftFile.getName() + TEMP_SUFFIX);
        this.maxDrafts = maxDrafts;
        this.maxDraftChars = maxDraftChars;
        this.maxFileBytes = maxFileBytes;
    }

    @NonNull
    @Override
    public synchronized LoadResult load() {
        if (!draftFile.isFile()) {
            return LoadResult.empty();
        }
        if (draftFile.length() > maxFileBytes) {
            quarantine();
            return LoadResult.of(new ArrayList<>(), true);
        }
        String text;
        try {
            text = new String(Files.readAllBytes(draftFile.toPath()), StandardCharsets.UTF_8);
        } catch (IOException e) {
            // Unreadable is not the same as corrupt: leave the file for a later attempt.
            return LoadResult.empty();
        }
        String[] lines = text.replace("\r\n", "\n").split("\n", -1);
        if (lines.length == 0 || !HEADER.equals(lines[0])) {
            quarantine();
            return LoadResult.of(new ArrayList<>(), true);
        }

        List<EditorDraft> drafts = new ArrayList<>();
        boolean corrupted = false;
        for (int i = 1; i < lines.length; i++) {
            String line = lines[i];
            if (line.isEmpty()) {
                continue;
            }
            EditorDraft draft = parse(line);
            if (draft == null) {
                corrupted = true;
                continue;
            }
            if (drafts.size() >= maxDrafts
                    || draft.getContent().length() > maxDraftChars
                    || draft.getSavedContent().length() > maxDraftChars) {
                corrupted = true;
                continue;
            }
            drafts.add(draft);
        }
        return LoadResult.of(drafts, corrupted);
    }

    @NonNull
    @Override
    public synchronized SaveResult save(@NonNull List<EditorDraft> drafts) {
        if (drafts.isEmpty()) {
            // No unsaved work left: the snapshot itself is the deletion.
            clear();
            return SaveResult.of(0, 0);
        }

        int skipped = 0;
        List<EditorDraft> accepted = new ArrayList<>();
        for (EditorDraft draft : drafts) {
            if (draft.getContent().length() > maxDraftChars
                    || draft.getSavedContent().length() > maxDraftChars) {
                skipped++;
            } else {
                accepted.add(draft);
            }
        }
        accepted.sort(Comparator.comparingLong(EditorDraft::getUpdatedAt).reversed());
        if (accepted.size() > maxDrafts) {
            skipped += accepted.size() - maxDrafts;
            accepted = new ArrayList<>(accepted.subList(0, maxDrafts));
        }

        List<String> lines = new ArrayList<>(accepted.size());
        long totalBytes = HEADER.getBytes(StandardCharsets.UTF_8).length + 1L;
        for (EditorDraft draft : accepted) {
            String line = encode(draft);
            lines.add(line);
            totalBytes += line.getBytes(StandardCharsets.UTF_8).length + 1L;
        }
        // Oldest drafts lose the byte budget first; a draft that does not fit alone is
        // skipped rather than half-written.
        while (!accepted.isEmpty() && totalBytes > maxFileBytes) {
            int last = accepted.size() - 1;
            totalBytes -= lines.remove(last).getBytes(StandardCharsets.UTF_8).length + 1L;
            accepted.remove(last);
            skipped++;
        }
        if (accepted.isEmpty()) {
            // Everything exceeded a limit. Keep the previous snapshot instead of
            // replacing recoverable drafts with nothing.
            return SaveResult.of(0, skipped);
        }

        StringBuilder content = new StringBuilder(HEADER).append('\n');
        for (String line : lines) {
            content.append(line).append('\n');
        }
        byte[] bytes = content.toString().getBytes(StandardCharsets.UTF_8);
        if (!writeAtomically(bytes)) {
            return SaveResult.failed();
        }
        return SaveResult.of(accepted.size(), skipped);
    }

    @Override
    public synchronized void clear() {
        deleteQuietly(tempFile);
        deleteQuietly(draftFile);
    }

    @NonNull
    File getDraftFile() {
        return draftFile;
    }

    @NonNull
    File getTempFile() {
        return tempFile;
    }

    private boolean writeAtomically(@NonNull byte[] bytes) {
        if (!directory.isDirectory() && !directory.mkdirs()) {
            return false;
        }
        try (FileOutputStream out = new FileOutputStream(tempFile)) {
            out.write(bytes);
            out.flush();
            // The move below is only atomic once the bytes themselves are durable.
            out.getFD().sync();
        } catch (IOException e) {
            deleteQuietly(tempFile);
            return false;
        }
        try {
            Files.move(tempFile.toPath(), draftFile.toPath(),
                    StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            return true;
        } catch (AtomicMoveNotSupportedException e) {
            // Some providers cannot do an atomic replace; fall back to a plain move.
        } catch (IOException e) {
            deleteQuietly(tempFile);
            return false;
        }
        try {
            Files.move(tempFile.toPath(), draftFile.toPath(),
                    StandardCopyOption.REPLACE_EXISTING);
            return true;
        } catch (IOException e) {
            deleteQuietly(tempFile);
            return false;
        }
    }

    /**
     * Moves an unreadable snapshot aside so it is never parsed again and never blocks a
     * fresh write. Only the most recent damaged copy is kept.
     */
    private void quarantine() {
        File parent = draftFile.getParentFile();
        String prefix = draftFile.getName() + CORRUPT_MARKER;
        if (parent != null) {
            File[] previous = parent.listFiles((dir, name) -> name.startsWith(prefix));
            if (previous != null) {
                for (File file : previous) {
                    deleteQuietly(file);
                }
            }
            File target = new File(parent, prefix + System.currentTimeMillis());
            if (!draftFile.renameTo(target)) {
                deleteQuietly(draftFile);
            }
        } else {
            deleteQuietly(draftFile);
        }
    }

    private static void deleteQuietly(@NonNull File file) {
        try {
            Files.deleteIfExists(file.toPath());
        } catch (IOException ignored) {
            // Best effort: the next successful atomic write replaces the file anyway.
        }
    }

    @NonNull
    private String encode(@NonNull EditorDraft draft) {
        return encodeField(draft.getDraftId())
                + '\t' + (draft.isFileBacked() ? '1' : '0')
                + '\t' + encodeField(draft.getParentTreeUri())
                + '\t' + encodeField(draft.getFileName())
                + '\t' + encodeField(draft.getDisplayName())
                + '\t' + encodeField(draft.getContent())
                + '\t' + encodeField(draft.getSavedContent())
                + '\t' + draft.getSelectionStart()
                + '\t' + draft.getSelectionEnd()
                + '\t' + draft.getUpdatedAt();
    }

    /** Returns null when one line is malformed; the rest of the snapshot still loads. */
    private EditorDraft parse(@NonNull String line) {
        String[] fields = line.split("\t", -1);
        if (fields.length != FIELD_COUNT) {
            return null;
        }
        try {
            String draftId = decodeField(fields[0]);
            boolean fileBacked;
            if ("1".equals(fields[1])) {
                fileBacked = true;
            } else if ("0".equals(fields[1])) {
                fileBacked = false;
            } else {
                return null;
            }
            String parentTreeUri = decodeField(fields[2]);
            String fileName = decodeField(fields[3]);
            String displayName = decodeField(fields[4]);
            String content = decodeField(fields[5]);
            String savedContent = decodeField(fields[6]);
            int selectionStart = Integer.parseInt(fields[7]);
            int selectionEnd = Integer.parseInt(fields[8]);
            long updatedAt = Long.parseLong(fields[9]);
            if (draftId.isEmpty() || displayName.isEmpty()) {
                return null;
            }
            if (fileBacked && (parentTreeUri.isEmpty() || fileName.isEmpty())) {
                return null;
            }
            if (selectionStart < 0 || selectionEnd < 0) {
                return null;
            }
            return new EditorDraft(draftId, fileBacked, parentTreeUri, fileName,
                    displayName, content, savedContent, selectionStart, selectionEnd,
                    updatedAt);
        } catch (IllegalArgumentException e) {
            // Bad Base64 or a non-numeric field.
            return null;
        }
    }

    @NonNull
    private static String encodeField(@NonNull String value) {
        return Base64.getEncoder().encodeToString(value.getBytes(StandardCharsets.UTF_8));
    }

    @NonNull
    private static String decodeField(@NonNull String value) {
        return new String(Base64.getDecoder().decode(value), StandardCharsets.UTF_8);
    }

    @NonNull
    static String fileNameFor(@NonNull String workspaceId) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(workspaceId.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(hash.length * 2);
            for (byte b : hash) {
                hex.append(Character.forDigit((b >> 4) & 0xF, 16));
                hex.append(Character.forDigit(b & 0xF, 16));
            }
            return hex.append(EXTENSION).toString();
        } catch (NoSuchAlgorithmException e) {
            // SHA-256 is part of every supported Android runtime.
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }
}

package com.nexbytex.nxcode.ui.editor;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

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
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Session store in app-internal storage: one versioned file per workspace, separate from
 * both the SAF tree and the draft snapshots.
 *
 * <p>Only tab identity and order are stored, never file contents. Writes go to a sibling
 * temp file that is fsynced and atomically moved over the previous snapshot; a damaged
 * file is moved aside and the editor simply starts with no restored tabs, while drafts
 * remain untouched.
 */
public final class FileEditorSessionStore implements EditorSessionStore {

    static final String DIRECTORY_NAME = "editor-sessions";
    static final String HEADER = "NXCODE-SESSION 1";
    static final int MAX_TABS = 50;
    static final long MAX_FILE_BYTES = 256L * 1024L;

    private static final String WORKSPACE_PREFIX = "workspace\t";
    private static final String SELECTED_PREFIX = "selected\t";
    private static final int FIELD_COUNT = 5;
    private static final String EXTENSION = ".session";
    private static final String TEMP_SUFFIX = ".tmp";
    private static final String CORRUPT_MARKER = ".corrupt-";

    private final File directory;
    private final File sessionFile;
    private final File tempFile;

    public FileEditorSessionStore(@NonNull Context context, @NonNull String workspaceId) {
        this(new File(context.getApplicationContext().getFilesDir(), DIRECTORY_NAME),
                workspaceId);
    }

    /** Test seam: caller supplies the directory instead of app-internal storage. */
    FileEditorSessionStore(@NonNull File directory, @NonNull String workspaceId) {
        this.directory = directory;
        this.sessionFile = new File(directory, fileNameFor(workspaceId));
        this.tempFile = new File(directory, sessionFile.getName() + TEMP_SUFFIX);
    }

    @NonNull
    @Override
    public synchronized LoadResult load() {
        if (!sessionFile.isFile()) {
            return LoadResult.empty();
        }
        if (sessionFile.length() > MAX_FILE_BYTES) {
            quarantine();
            return LoadResult.of(null, true);
        }
        String text;
        try {
            text = new String(Files.readAllBytes(sessionFile.toPath()), StandardCharsets.UTF_8);
        } catch (IOException e) {
            // Unreadable is not corrupt: keep the file for a later attempt.
            return LoadResult.empty();
        }
        String[] lines = text.replace("\r\n", "\n").split("\n", -1);
        if (lines.length < 3 || !HEADER.equals(lines[0])
                || !lines[1].startsWith(WORKSPACE_PREFIX)
                || !lines[2].startsWith(SELECTED_PREFIX)) {
            quarantine();
            return LoadResult.of(null, true);
        }
        String workspaceId;
        String selectedTabId;
        try {
            workspaceId = decodeField(lines[1].substring(WORKSPACE_PREFIX.length()));
            selectedTabId = decodeField(lines[2].substring(SELECTED_PREFIX.length()));
        } catch (IllegalArgumentException e) {
            quarantine();
            return LoadResult.of(null, true);
        }
        if (workspaceId.isEmpty()) {
            quarantine();
            return LoadResult.of(null, true);
        }

        List<EditorSession.Tab> tabs = new ArrayList<>();
        Set<String> ids = new HashSet<>();
        boolean corrupted = false;
        for (int i = 3; i < lines.length; i++) {
            String line = lines[i];
            if (line.isEmpty()) {
                continue;
            }
            EditorSession.Tab tab = parse(line);
            if (tab == null || !ids.add(tab.getTabId())) {
                corrupted = true;
                continue;
            }
            if (tabs.size() >= MAX_TABS) {
                corrupted = true;
                continue;
            }
            tabs.add(tab);
        }
        EditorSession session = new EditorSession(workspaceId, tabs,
                selectedTabId.isEmpty() ? null : selectedTabId);
        return LoadResult.of(session, corrupted);
    }

    @Override
    public synchronized boolean save(@NonNull EditorSession session) {
        List<EditorSession.Tab> accepted = new ArrayList<>(session.getTabs());
        if (accepted.size() > MAX_TABS) {
            accepted = new ArrayList<>(accepted.subList(0, MAX_TABS));
        }
        if (accepted.isEmpty()) {
            // No tabs open: the snapshot itself is the deletion.
            clear();
            return true;
        }

        String selected = session.getSelectedTabId();
        if (selected != null && !containsTab(accepted, selected)) {
            selected = null;
        }
        List<String> encoded = new ArrayList<>(accepted.size());
        long totalBytes = HEADER.getBytes(StandardCharsets.UTF_8).length + 1L
                + WORKSPACE_PREFIX.getBytes(StandardCharsets.UTF_8).length
                + encodeField(session.getWorkspaceId()).getBytes(StandardCharsets.UTF_8).length
                + 1L
                + SELECTED_PREFIX.getBytes(StandardCharsets.UTF_8).length
                + encodeField(selected == null ? "" : selected)
                .getBytes(StandardCharsets.UTF_8).length
                + 1L;
        for (EditorSession.Tab tab : accepted) {
            String line = encode(tab);
            encoded.add(line);
            totalBytes += line.getBytes(StandardCharsets.UTF_8).length + 1L;
        }
        // Never half-write a snapshot: shed the least-recently appended tabs until the
        // complete file fits. A single oversized tab leaves the previous session intact.
        while (!accepted.isEmpty() && totalBytes > MAX_FILE_BYTES) {
            int last = accepted.size() - 1;
            totalBytes -= encoded.remove(last).getBytes(StandardCharsets.UTF_8).length + 1L;
            accepted.remove(last);
        }
        if (accepted.isEmpty()) {
            return false;
        }
        if (selected != null && !containsTab(accepted, selected)) {
            selected = null;
        }

        StringBuilder content = new StringBuilder(HEADER).append('\n');
        content.append(WORKSPACE_PREFIX)
                .append(encodeField(session.getWorkspaceId())).append('\n');
        content.append(SELECTED_PREFIX)
                .append(encodeField(selected == null ? "" : selected)).append('\n');
        for (String line : encoded) {
            content.append(line).append('\n');
        }
        return writeAtomically(content.toString().getBytes(StandardCharsets.UTF_8));
    }

    @Override
    public synchronized void clear() {
        deleteQuietly(tempFile);
        deleteQuietly(sessionFile);
    }

    @NonNull
    File getSessionFile() {
        return sessionFile;
    }

    @NonNull
    File getTempFile() {
        return tempFile;
    }

    private static boolean containsTab(@NonNull List<EditorSession.Tab> tabs,
                                       @NonNull String tabId) {
        for (EditorSession.Tab tab : tabs) {
            if (tab.getTabId().equals(tabId)) {
                return true;
            }
        }
        return false;
    }

    private boolean writeAtomically(@NonNull byte[] bytes) {
        if (!directory.isDirectory() && !directory.mkdirs()) {
            return false;
        }
        try (FileOutputStream out = new FileOutputStream(tempFile)) {
            out.write(bytes);
            out.flush();
            out.getFD().sync();
        } catch (IOException e) {
            deleteQuietly(tempFile);
            return false;
        }
        try {
            Files.move(tempFile.toPath(), sessionFile.toPath(),
                    StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            return true;
        } catch (AtomicMoveNotSupportedException e) {
            // Some filesystems cannot do an atomic replace; fall back to a plain move.
        } catch (IOException e) {
            deleteQuietly(tempFile);
            return false;
        }
        try {
            Files.move(tempFile.toPath(), sessionFile.toPath(),
                    StandardCopyOption.REPLACE_EXISTING);
            return true;
        } catch (IOException e) {
            deleteQuietly(tempFile);
            return false;
        }
    }

    /** Keeps the most recent damaged snapshot beside the live file, never parsed again. */
    private void quarantine() {
        File parent = sessionFile.getParentFile();
        String prefix = sessionFile.getName() + CORRUPT_MARKER;
        if (parent != null) {
            File[] previous = parent.listFiles((dir, name) -> name.startsWith(prefix));
            if (previous != null) {
                for (File file : previous) {
                    deleteQuietly(file);
                }
            }
            File target = new File(parent, prefix + System.currentTimeMillis());
            if (!sessionFile.renameTo(target)) {
                deleteQuietly(sessionFile);
            }
        } else {
            deleteQuietly(sessionFile);
        }
    }

    private static void deleteQuietly(@NonNull File file) {
        try {
            Files.deleteIfExists(file.toPath());
        } catch (IOException ignored) {
            // Best effort: the next successful snapshot replaces the file anyway.
        }
    }

    @NonNull
    private static String encode(@NonNull EditorSession.Tab tab) {
        return encodeField(tab.getTabId())
                + '\t' + (tab.isFileBacked() ? '1' : '0')
                + '\t' + encodeField(tab.getParentTreeUri())
                + '\t' + encodeField(tab.getFileName())
                + '\t' + encodeField(tab.getDisplayName());
    }

    /** Returns null when one line is malformed; the remaining tabs still load. */
    @Nullable
    private static EditorSession.Tab parse(@NonNull String line) {
        String[] fields = line.split("\t", -1);
        if (fields.length != FIELD_COUNT) {
            return null;
        }
        try {
            String tabId = decodeField(fields[0]);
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
            if (tabId.isEmpty() || displayName.isEmpty()) {
                return null;
            }
            if (fileBacked && (parentTreeUri.isEmpty() || fileName.isEmpty())) {
                return null;
            }
            return new EditorSession.Tab(tabId, fileBacked, parentTreeUri, fileName,
                    displayName);
        } catch (IllegalArgumentException e) {
            // Bad Base64 in one of the fields.
            return null;
        }
    }

    @NonNull
    private static String encodeField(@NonNull String value) {
        return java.util.Base64.getEncoder()
                .encodeToString(value.getBytes(StandardCharsets.UTF_8));
    }

    @NonNull
    private static String decodeField(@NonNull String value) {
        return new String(java.util.Base64.getDecoder().decode(value),
                StandardCharsets.UTF_8);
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
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }
}

package com.nexbytex.nxcode.terminal;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.nexbytex.nxcode.data.storage.TreeState;
import com.nexbytex.nxcode.data.storage.WorkspaceStorage;
import com.nexbytex.nxcode.data.storage.WorkspaceFileOps;

import java.io.File;
import java.io.IOException;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.Consumer;

/**
 * Keeps the native terminal's app-private workspace mirror in sync with the SAF
 * workspace, because a forked POSIX shell cannot use a {@code content://} tree as its
 * working directory.
 *
 * <p>Sync is snapshot based: the SHA-256 of every file at the last successful sync is
 * persisted next to the mirror. A file changed on only one side is copied to the other;
 * a file changed on both sides is reported as a conflict and left untouched. Deletions
 * are applied only when the other side still matches the snapshot, and mirror-side
 * deletions are suppressed when a suspiciously large batch would be removed. Unsafe
 * names, symlinks and oversized files are skipped and reported.</p>
 *
 * <p>All methods are blocking; {@link #synchronizeAsync} moves work to a daemon thread.
 * The class is intentionally Android-free so it can be tested on the JVM.</p>
 */
public final class TerminalWorkspaceSync {

    public enum Status {
        /** Everything that could be synchronized is in sync. */
        SYNCED,
        /** The run completed, but some files changed on both sides and were left alone. */
        CONFLICTS,
        /** The workspace has no registered storage root. */
        NO_WORKSPACE,
        /** The registered workspace folder no longer exists. */
        STORAGE_MISSING,
        /** Read/write permission for the workspace folder is not held. */
        STORAGE_PERMISSION,
        /** The provider failed while opening the workspace folder. */
        STORAGE_ERROR,
        /** At least one file operation failed; see the reported problems. */
        FAILED,
        /** No sync service is configured (terminal-only mode). */
        NOT_CONFIGURED
    }

    /** Resolves the current SAF root for a workspace. Called on the sync thread. */
    public interface RootProvider {
        @Nullable
        String rootUriFor(@NonNull String workspaceId);
    }

    public static final class Result {
        private final Status status;
        private final int pulled;
        private final int pushed;
        private final int deletedFromMirror;
        private final int deletedFromWorkspace;
        private final int conflicts;
        private final int skipped;
        private final int recovered;
        private final boolean scanIncomplete;
        @Nullable
        private final String error;
        private final List<String> problems;

        private Result(@NonNull Status status, int pulled, int pushed, int deletedFromMirror,
                       int deletedFromWorkspace, int conflicts, int skipped, int recovered,
                       boolean scanIncomplete, @Nullable String error,
                       @NonNull List<String> problems) {
            this.status = status;
            this.pulled = pulled;
            this.pushed = pushed;
            this.deletedFromMirror = deletedFromMirror;
            this.deletedFromWorkspace = deletedFromWorkspace;
            this.conflicts = conflicts;
            this.skipped = skipped;
            this.recovered = recovered;
            this.scanIncomplete = scanIncomplete;
            this.error = error;
            this.problems = new ArrayList<>(problems);
        }

        @NonNull
        public Status getStatus() {
            return status;
        }

        public int getPulled() {
            return pulled;
        }

        public int getPushed() {
            return pushed;
        }

        public int getDeletedFromMirror() {
            return deletedFromMirror;
        }

        public int getDeletedFromWorkspace() {
            return deletedFromWorkspace;
        }

        public int getConflicts() {
            return conflicts;
        }

        public int getSkipped() {
            return skipped;
        }

        /** Files moved into a recovery folder because the workspace root changed. */
        public int getRecovered() {
            return recovered;
        }

        /** True when part of the tree could not be read; deletions were not trusted. */
        public boolean isScanIncomplete() {
            return scanIncomplete;
        }

        @Nullable
        public String getError() {
            return error;
        }

        @NonNull
        public List<String> getProblems() {
            return new ArrayList<>(problems);
        }

        public int changedCount() {
            return pulled + pushed + deletedFromMirror + deletedFromWorkspace;
        }

        @NonNull
        static Result failed(@NonNull Status status, @Nullable String error) {
            return new Result(status, 0, 0, 0, 0, 0, 0, 0, false, error,
                    new ArrayList<>());
        }

        @NonNull
        public static Result notConfigured() {
            return failed(Status.NOT_CONFIGURED, null);
        }
    }

    private static final String STATE_HEADER = "NX-TERMINAL-SYNC 1";
    private static final long MAX_FILE_BYTES = 8L * 1024 * 1024;
    private static final int MAX_FILES = 2000;
    private static final int MAX_DEPTH = 32;
    private static final int MAX_REPORTED_PROBLEMS = 12;
    private static final int MASS_DELETE_LIMIT = 20;

    private final WorkspaceStorage storage;
    private final File baseDir;
    private final RootProvider roots;
    private final ExecutorService executor;

    public TerminalWorkspaceSync(@NonNull WorkspaceStorage storage, @NonNull File baseDir,
                                 @NonNull RootProvider roots) {
        this.storage = storage;
        this.baseDir = baseDir;
        this.roots = roots;
        this.executor = Executors.newSingleThreadExecutor(runnable -> {
            Thread thread = new Thread(runnable, "nx-terminal-workspace-sync");
            thread.setDaemon(true);
            return thread;
        });
    }

    /** Runs a sync on a background thread; the callback (when non-null) runs there. */
    public void synchronizeAsync(@NonNull String workspaceId,
                                 @Nullable Consumer<Result> callback) {
        try {
            executor.execute(() -> {
                Result result;
                try {
                    result = synchronize(workspaceId);
                } catch (RuntimeException e) {
                    result = Result.failed(Status.FAILED,
                            "Project sync failed: " + messageOf(e));
                }
                if (callback != null) {
                    callback.accept(result);
                }
            });
        } catch (RejectedExecutionException e) {
            if (callback != null) {
                callback.accept(Result.failed(Status.FAILED,
                        "Project sync is not available."));
            }
        }
    }

    public void shutdown() {
        executor.shutdownNow();
    }

    /** Synchronizes the mirror for one workspace. Safe to call repeatedly. */
    @NonNull
    public synchronized Result synchronize(@NonNull String workspaceId) {
        String rootUri;
        try {
            rootUri = roots.rootUriFor(workspaceId);
        } catch (RuntimeException e) {
            return Result.failed(Status.FAILED, "Workspace lookup failed: " + messageOf(e));
        }
        if (rootUri == null || rootUri.trim().isEmpty()) {
            return Result.failed(Status.NO_WORKSPACE, null);
        }
        TreeState state = storage.checkTree(rootUri);
        switch (state) {
            case OK:
                break;
            case MISSING:
                return Result.failed(Status.STORAGE_MISSING, null);
            case NO_PERMISSION:
                return Result.failed(Status.STORAGE_PERMISSION, null);
            case ERROR:
            default:
                return Result.failed(Status.STORAGE_ERROR,
                        "The storage provider did not respond.");
        }

        File mirrorDir = TerminalWorkspacePaths.mirrorDirectory(baseDir, workspaceId);
        boolean mirrorExisted = mirrorDir.isDirectory();
        if (!mirrorExisted && !mirrorDir.mkdirs() && !mirrorDir.isDirectory()) {
            return Result.failed(Status.FAILED,
                    "The terminal workspace folder could not be created.");
        }

        PersistedState persisted = mirrorExisted ? readState(mirrorDir) : null;
        boolean rootChanged = persisted != null && persisted.rootUri != null
                && !persisted.rootUri.equals(rootUri);
        Map<String, String> base = persisted != null && !rootChanged
                ? persisted.hashes : new LinkedHashMap<String, String>();
        int recovered = 0;
        if (rootChanged) {
            try {
                recovered = relocateMirrorContents(mirrorDir);
            } catch (IOException e) {
                return Result.failed(Status.FAILED,
                        "Previous terminal files could not be preserved: " + messageOf(e));
            }
        }

        Scan saf = new Scan();
        scanSaf(rootUri, "", saf, 0);
        Scan mirror = new Scan();
        scanMirror(mirrorDir, "", mirror, 0);

        Run run = new Run(mirrorDir, rootUri, base, saf, mirror);
        run.execute();
        PersistedState next = new PersistedState(rootUri, run.nextBase);
        try {
            writeState(mirrorDir, next);
        } catch (IOException e) {
            run.addProblem("The sync snapshot could not be saved: " + messageOf(e));
        }
        return run.toResult(recovered);
    }

    // ------------------------------------------------------------------- run

    private enum Outcome {
        OK, CONFLICT, FAILED
    }

    private final class Run {
        private final File mirrorDir;
        private final String rootUri;
        private final Map<String, String> base;
        private final Scan saf;
        private final Scan mirror;
        private final Map<String, String> nextBase = new LinkedHashMap<>();
        private final List<String> problems = new ArrayList<>();
        private final List<String> pendingWorkspaceDeletions = new ArrayList<>();
        private int pulled;
        private int pushed;
        private int deletedFromMirror;
        private int deletedFromWorkspace;
        private int conflicts;
        private int skipped;
        private boolean failed;

        Run(@NonNull File mirrorDir, @NonNull String rootUri,
            @NonNull Map<String, String> base, @NonNull Scan saf, @NonNull Scan mirror) {
            this.mirrorDir = mirrorDir;
            this.rootUri = rootUri;
            this.base = base;
            this.saf = saf;
            this.mirror = mirror;
        }

        void addProblem(@NonNull String problem) {
            if (problems.size() < MAX_REPORTED_PROBLEMS) {
                problems.add(problem);
            } else if (problems.size() == MAX_REPORTED_PROBLEMS) {
                problems.add("Further problems were not listed.");
            }
        }

        void execute() {
            for (String problem : saf.problems) {
                addProblem(problem);
            }
            for (String problem : mirror.problems) {
                addProblem(problem);
            }
            skipped = saf.skipped + mirror.skipped;

            Set<String> paths = new TreeSet<>();
            paths.addAll(base.keySet());
            paths.addAll(saf.hashes.keySet());
            paths.addAll(mirror.hashes.keySet());

            for (String path : paths) {
                if (saf.unreadable.contains(path) || mirror.unreadable.contains(path)) {
                    preserve(path);
                    continue;
                }
                String before = base.get(path);
                String inWorkspace = saf.hashes.get(path);
                String inMirror = mirror.hashes.get(path);
                if (Objects.equals(inWorkspace, inMirror)) {
                    if (inWorkspace != null) {
                        nextBase.put(path, inWorkspace);
                    }
                    continue;
                }
                boolean workspaceChanged = !Objects.equals(inWorkspace, before);
                boolean mirrorChanged = !Objects.equals(inMirror, before);
                if (workspaceChanged && mirrorChanged) {
                    conflicts++;
                    addProblem("Changed in both the terminal and the project: " + path);
                    preserve(path);
                    continue;
                }
                if (workspaceChanged) {
                    applyWorkspaceChange(path, before, inWorkspace);
                } else {
                    applyMirrorChange(path, before, inMirror);
                }
            }

            applyWorkspaceDeletions();
        }

        @NonNull
        Result toResult(int recovered) {
            Status status;
            if (failed) {
                status = Status.FAILED;
            } else if (conflicts > 0) {
                status = Status.CONFLICTS;
            } else {
                status = Status.SYNCED;
            }
            String error = failed
                    ? (problems.isEmpty() ? "Some files could not be synchronized." : problems.get(0))
                    : null;
            boolean incomplete = !saf.complete || !mirror.complete;
            return new Result(status, pulled, pushed, deletedFromMirror,
                    deletedFromWorkspace, conflicts, skipped, recovered, incomplete, error,
                    problems);
        }

        private void preserve(@NonNull String path) {
            String before = base.get(path);
            if (before != null) {
                nextBase.put(path, before);
            }
        }

        /** The project file changed (or appeared); the mirror still matches the snapshot. */
        private void applyWorkspaceChange(@NonNull String path, @Nullable String before,
                                          @Nullable String inWorkspace) {
            if (inWorkspace == null) {
                if (!saf.complete) {
                    addProblem("Not deleting the terminal copy because the project "
                            + "listing was incomplete: " + path);
                    preserve(path);
                    return;
                }
                Outcome outcome = deleteMirrorFile(path, before);
                if (outcome == Outcome.OK) {
                    deletedFromMirror++;
                } else {
                    recordFailure(outcome, "Could not remove the terminal copy of " + path);
                }
                return;
            }
            Outcome outcome = writeMirrorFile(path, inWorkspace);
            if (outcome == Outcome.OK) {
                pulled++;
                nextBase.put(path, inWorkspace);
            } else {
                recordFailure(outcome, "Could not update the terminal copy of " + path);
            }
        }

        /** The mirror changed; the project file still matches the snapshot. */
        private void applyMirrorChange(@NonNull String path, @Nullable String before,
                                       @Nullable String inMirror) {
            if (inMirror == null) {
                if (!mirror.complete) {
                    addProblem("Not deleting the project file because the terminal "
                            + "listing was incomplete: " + path);
                    preserve(path);
                    return;
                }
                pendingWorkspaceDeletions.add(path);
                return;
            }
            Outcome outcome = writeWorkspaceFile(path, inMirror);
            if (outcome == Outcome.OK) {
                pushed++;
                nextBase.put(path, inMirror);
            } else {
                recordFailure(outcome, "Could not write " + path + " to the project");
            }
        }

        private void recordFailure(@NonNull Outcome outcome, @NonNull String message) {
            if (outcome == Outcome.CONFLICT) {
                conflicts++;
                addProblem("Changed while syncing: " + message);
            } else {
                failed = true;
                addProblem(message);
            }
        }

        private void applyWorkspaceDeletions() {
            if (pendingWorkspaceDeletions.isEmpty()) {
                return;
            }
            int count = pendingWorkspaceDeletions.size();
            boolean suspicious = count > MASS_DELETE_LIMIT
                    && count * 2 >= Math.max(base.size(), count);
            if (suspicious) {
                addProblem("Did not remove " + count + " project files deleted in the "
                        + "terminal because the batch looks accidental. Delete them from "
                        + "the file explorer or sync again after checking.");
                for (String path : pendingWorkspaceDeletions) {
                    preserve(path);
                }
                return;
            }
            for (String path : pendingWorkspaceDeletions) {
                String before = base.get(path);
                Outcome outcome = deleteWorkspaceFile(path, before);
                if (outcome == Outcome.OK) {
                    deletedFromWorkspace++;
                } else {
                    recordFailure(outcome, "Could not remove " + path + " from the project");
                }
            }
        }

        private Outcome writeMirrorFile(@NonNull String path, @NonNull String expectedHash) {
            String parentUri = saf.parents.get(path);
            if (parentUri == null) {
                return Outcome.CONFLICT;
            }
            byte[] bytes = storage.readFileBytes(parentUri, leaf(path));
            if (bytes == null || !hash(bytes).equals(expectedHash)) {
                return Outcome.CONFLICT;
            }
            File target = mirrorFile(mirrorDir, path);
            if (target == null) {
                return Outcome.FAILED;
            }
            if (!Objects.equals(mirrorHash(target), base.get(path))) {
                return Outcome.CONFLICT;
            }
            return writeMirrorBytes(target, bytes) ? Outcome.OK : Outcome.FAILED;
        }

        private Outcome deleteMirrorFile(@NonNull String path, @Nullable String expectedHash) {
            if (!workspaceFileStillMissing(path)) {
                return Outcome.CONFLICT;
            }
            File target = mirrorFile(mirrorDir, path);
            if (target == null) {
                return Outcome.FAILED;
            }
            if (!Objects.equals(mirrorHash(target), expectedHash)) {
                return Outcome.CONFLICT;
            }
            try {
                Files.deleteIfExists(target.toPath());
                return Outcome.OK;
            } catch (IOException e) {
                return Outcome.FAILED;
            }
        }

        private Outcome writeWorkspaceFile(@NonNull String path, @NonNull String expectedHash) {
            File source = mirrorFile(mirrorDir, path);
            if (source == null) {
                return Outcome.FAILED;
            }
            if (!Objects.equals(mirrorHash(source), expectedHash)) {
                return Outcome.CONFLICT;
            }
            byte[] bytes;
            try {
                bytes = Files.readAllBytes(source.toPath());
            } catch (IOException e) {
                return Outcome.FAILED;
            }
            String parentUri = ensureSafParent(path);
            if (parentUri == null) {
                return Outcome.FAILED;
            }
            byte[] current = storage.readFileBytes(parentUri, leaf(path));
            String currentHash = current == null ? null : hash(current);
            if (!Objects.equals(currentHash, base.get(path))) {
                return Outcome.CONFLICT;
            }
            return storage.writeFileBytes(parentUri, leaf(path), bytes)
                    ? Outcome.OK : Outcome.FAILED;
        }

        private Outcome deleteWorkspaceFile(@NonNull String path, @Nullable String expectedHash) {
            String parentUri = resolveSafParent(path);
            if (parentUri == null) {
                return Outcome.OK;
            }
            byte[] current = storage.readFileBytes(parentUri, leaf(path));
            if (current == null) {
                return Outcome.OK;
            }
            if (!Objects.equals(hash(current), expectedHash)) {
                return Outcome.CONFLICT;
            }
            return storage.deleteFile(parentUri, leaf(path)) ? Outcome.OK : Outcome.FAILED;
        }

        private boolean workspaceFileStillMissing(@NonNull String path) {
            String parentUri = resolveSafParent(path);
            if (parentUri == null) {
                return true;
            }
            return storage.readFileBytes(parentUri, leaf(path)) == null;
        }

        @Nullable
        private String resolveSafParent(@NonNull String path) {
            String[] segments = safeSegments(path);
            if (segments.length < 2) {
                return segments.length == 1 ? rootUri : null;
            }
            String current = rootUri;
            for (int i = 0; i < segments.length - 1; i++) {
                current = storage.resolveChildDirectory(current, segments[i]);
                if (current == null) {
                    return null;
                }
            }
            return current;
        }

        @Nullable
        private String ensureSafParent(@NonNull String path) {
            String[] segments = safeSegments(path);
            if (segments.length < 2) {
                return segments.length == 1 ? rootUri : null;
            }
            String current = rootUri;
            for (int i = 0; i < segments.length - 1; i++) {
                current = storage.getOrCreateDirectory(current, segments[i]);
                if (current == null) {
                    return null;
                }
            }
            return current;
        }
    }

    // ---------------------------------------------------------------- mirror io

    @Nullable
    private File mirrorFile(@NonNull File mirrorDir, @NonNull String relativePath) {
        String[] segments = safeSegments(relativePath);
        if (segments.length == 0) {
            return null;
        }
        File root;
        try {
            root = mirrorDirCanonical(mirrorDir);
        } catch (IOException e) {
            return null;
        }
        File cursor = root;
        for (String segment : segments) {
            cursor = new File(cursor, segment);
            if (Files.isSymbolicLink(cursor.toPath())) {
                return null;
            }
        }
        try {
            String canonical = cursor.getCanonicalPath();
            String rootPath = root.getCanonicalPath();
            if (!canonical.equals(rootPath)
                    && !canonical.startsWith(rootPath + File.separator)) {
                return null;
            }
        } catch (IOException e) {
            return null;
        }
        return cursor;
    }

    private File mirrorDirCanonical(@NonNull File mirrorDir) throws IOException {
        if (!mirrorDir.isDirectory() && !mirrorDir.mkdirs() && !mirrorDir.isDirectory()) {
            throw new IOException("terminal workspace folder unavailable");
        }
        return mirrorDir.getCanonicalFile();
    }

    private boolean writeMirrorBytes(@NonNull File target, @NonNull byte[] bytes) {
        File parent = target.getParentFile();
        if (parent == null) {
            return false;
        }
        Path temp = null;
        try {
            Files.createDirectories(parent.toPath());
            if (Files.isSymbolicLink(target.toPath())) {
                return false;
            }
            temp = Files.createTempFile(parent.toPath(), ".nxcode-tmp-", ".part");
            Files.write(temp, bytes);
            try {
                Files.move(temp, target.toPath(), StandardCopyOption.REPLACE_EXISTING,
                        StandardCopyOption.ATOMIC_MOVE);
            } catch (IOException atomicFailure) {
                Files.move(temp, target.toPath(), StandardCopyOption.REPLACE_EXISTING);
            }
            return Arrays.equals(Files.readAllBytes(target.toPath()), bytes);
        } catch (IOException | RuntimeException e) {
            return false;
        } finally {
            if (temp != null) {
                try {
                    Files.deleteIfExists(temp);
                } catch (IOException ignored) {
                    // Best effort cleanup.
                }
            }
        }
    }

    @Nullable
    private String mirrorHash(@NonNull File file) {
        if (!file.isFile() || Files.isSymbolicLink(file.toPath())) {
            return null;
        }
        try {
            return hash(Files.readAllBytes(file.toPath()));
        } catch (IOException e) {
            return null;
        }
    }

    // ------------------------------------------------------------------ scans

    private static final class Scan {
        private final Map<String, String> hashes = new LinkedHashMap<>();
        private final Map<String, String> parents = new LinkedHashMap<>();
        private final Set<String> unreadable = new LinkedHashSet<>();
        private final List<String> problems = new ArrayList<>();
        private boolean complete = true;
        private int skipped;
        private int files;

        private void problem(@NonNull String message) {
            if (problems.size() < MAX_REPORTED_PROBLEMS) {
                problems.add(message);
            }
        }
    }

    private void scanSaf(@NonNull String treeUri, @NonNull String prefix,
                         @NonNull Scan scan, int depth) {
        if (depth > MAX_DEPTH) {
            scan.complete = false;
            scan.problem("Project folders are nested too deeply under: "
                    + (prefix.isEmpty() ? "/" : prefix));
            return;
        }
        TreeState state = storage.checkTree(treeUri);
        if (state != TreeState.OK) {
            scan.complete = false;
            scan.problem("Could not read project folder " + (prefix.isEmpty() ? "/" : prefix)
                    + " (" + state.name().toLowerCase(Locale.ROOT) + ")");
            return;
        }
        for (WorkspaceStorage.Child child : storage.listChildren(treeUri)) {
            String name = child.getName();
            if (TerminalWorkspacePaths.isInternalName(name)) {
                continue;
            }
            if (!isSafeName(name)) {
                scan.skipped++;
                scan.problem("Skipped unsupported file name in the project: " + name);
                continue;
            }
            String path = prefix.isEmpty() ? name : prefix + "/" + name;
            if (child.isDirectory()) {
                String childUri = storage.resolveChildDirectory(treeUri, name);
                if (childUri == null) {
                    scan.complete = false;
                    scan.problem("Could not open project folder: " + path);
                    continue;
                }
                scanSaf(childUri, path, scan, depth + 1);
                continue;
            }
            if (scan.files >= MAX_FILES) {
                scan.complete = false;
                scan.problem("Too many files to sync (limit " + MAX_FILES + ").");
                return;
            }
            scan.files++;
            long size = storage instanceof WorkspaceFileOps
                    ? ((WorkspaceFileOps) storage).fileSizeBytes(treeUri, name) : -1L;
            if (size > MAX_FILE_BYTES) {
                scan.skipped++;
                scan.unreadable.add(path);
                scan.problem("Skipped a project file larger than 8 MB: " + path);
                continue;
            }
            byte[] bytes = storage.readFileBytes(treeUri, name);
            if (bytes == null) {
                scan.complete = false;
                scan.unreadable.add(path);
                scan.problem("Could not read project file: " + path);
                continue;
            }
            if (bytes.length > MAX_FILE_BYTES) {
                scan.skipped++;
                scan.unreadable.add(path);
                scan.problem("Skipped a project file larger than 8 MB: " + path);
                continue;
            }
            scan.hashes.put(path, hash(bytes));
            scan.parents.put(path, treeUri);
        }
    }

    private void scanMirror(@NonNull File dir, @NonNull String prefix,
                            @NonNull Scan scan, int depth) {
        if (depth > MAX_DEPTH) {
            scan.complete = false;
            scan.problem("Terminal folders are nested too deeply under: "
                    + (prefix.isEmpty() ? "/" : prefix));
            return;
        }
        File[] children = dir.listFiles();
        if (children == null) {
            scan.complete = false;
            scan.problem("Could not read the terminal folder "
                    + (prefix.isEmpty() ? "/" : prefix));
            return;
        }
        Arrays.sort(children, (left, right) ->
                left.getName().compareToIgnoreCase(right.getName()));
        for (File child : children) {
            String name = child.getName();
            if (TerminalWorkspacePaths.isInternalName(name)) {
                continue;
            }
            if (!isSafeName(name)) {
                scan.skipped++;
                scan.problem("Skipped unsupported file name in the terminal: " + name);
                continue;
            }
            String path = prefix.isEmpty() ? name : prefix + "/" + name;
            if (Files.isSymbolicLink(child.toPath())) {
                scan.skipped++;
                scan.unreadable.add(path);
                scan.problem("Skipped symbolic link in the terminal: " + path);
                continue;
            }
            if (child.isDirectory()) {
                scanMirror(child, path, scan, depth + 1);
                continue;
            }
            if (!child.isFile()) {
                scan.unreadable.add(path);
                scan.problem("Skipped unsupported terminal entry: " + path);
                continue;
            }
            if (scan.files >= MAX_FILES) {
                scan.complete = false;
                scan.problem("Too many terminal files to sync (limit " + MAX_FILES + ").");
                return;
            }
            scan.files++;
            if (child.length() > MAX_FILE_BYTES) {
                scan.skipped++;
                scan.unreadable.add(path);
                scan.problem("Skipped a terminal file larger than 8 MB: " + path);
                continue;
            }
            String fileHash = mirrorHash(child);
            if (fileHash == null) {
                scan.complete = false;
                scan.unreadable.add(path);
                scan.problem("Could not read terminal file: " + path);
                continue;
            }
            scan.hashes.put(path, fileHash);
        }
    }

    // ------------------------------------------------------------------ state

    private static final class PersistedState {
        @Nullable
        private final String rootUri;
        private final Map<String, String> hashes;

        PersistedState(@NonNull String rootUri, @NonNull Map<String, String> hashes) {
            this.rootUri = rootUri;
            this.hashes = new LinkedHashMap<>(hashes);
        }
    }

    @Nullable
    private PersistedState readState(@NonNull File mirrorDir) {
        File stateFile = new File(mirrorDir, TerminalWorkspacePaths.SYNC_STATE_FILE);
        if (!stateFile.isFile()) {
            return null;
        }
        try {
            List<String> lines = Files.readAllLines(stateFile.toPath(), StandardCharsets.UTF_8);
            if (lines.isEmpty() || !STATE_HEADER.equals(lines.get(0)) || lines.size() < 2) {
                return null;
            }
            String rootUri = decode(lines.get(1));
            if (rootUri == null) {
                return null;
            }
            Map<String, String> hashes = new LinkedHashMap<>();
            for (int i = 2; i < lines.size(); i++) {
                String line = lines.get(i);
                int tab = line.indexOf('\t');
                if (tab <= 0 || tab == line.length() - 1) {
                    continue;
                }
                String fileHash = line.substring(0, tab);
                String path = decode(line.substring(tab + 1));
                if (path == null || !isSafeNamePath(path) || !isSha256(fileHash)) {
                    continue;
                }
                hashes.put(path, fileHash);
            }
            return new PersistedState(rootUri, hashes);
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    private void writeState(@NonNull File mirrorDir, @NonNull PersistedState state)
            throws IOException {
        List<String> lines = new ArrayList<>();
        lines.add(STATE_HEADER);
        lines.add(encode(state.rootUri == null ? "" : state.rootUri));
        for (Map.Entry<String, String> entry : state.hashes.entrySet()) {
            lines.add(entry.getValue() + "\t" + encode(entry.getKey()));
        }
        Path target = new File(mirrorDir,
                TerminalWorkspacePaths.SYNC_STATE_FILE).toPath();
        Path temp = Files.createTempFile(mirrorDir.toPath(),
                TerminalWorkspacePaths.SYNC_STATE_FILE + ".tmp", ".part");
        try {
            Files.write(temp, lines, StandardCharsets.UTF_8);
            try {
                Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING,
                        StandardCopyOption.ATOMIC_MOVE);
            } catch (IOException atomicFailure) {
                Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    private int relocateMirrorContents(@NonNull File mirrorDir) throws IOException {
        File[] children = mirrorDir.listFiles();
        if (children == null || children.length == 0) {
            return 0;
        }
        List<File> movable = new ArrayList<>();
        for (File child : children) {
            if (TerminalWorkspacePaths.isInternalName(child.getName())) {
                continue;
            }
            movable.add(child);
        }
        if (movable.isEmpty()) {
            return 0;
        }
        File recovery = new File(mirrorDir,
                TerminalWorkspacePaths.RECOVERED_PREFIX + System.currentTimeMillis());
        int suffix = 1;
        while (recovery.exists()) {
            recovery = new File(mirrorDir,
                    TerminalWorkspacePaths.RECOVERED_PREFIX + System.currentTimeMillis()
                            + "-" + suffix++);
        }
        if (!recovery.mkdirs() && !recovery.isDirectory()) {
            throw new IOException("recovery folder could not be created");
        }
        int moved = 0;
        for (File child : movable) {
            File target = new File(recovery, child.getName());
            if (child.renameTo(target)) {
                moved++;
            } else {
                throw new IOException("could not preserve " + child.getName());
            }
        }
        return moved;
    }

    // ----------------------------------------------------------------- helpers

    @Nullable
    private static String[] safeSegments(@NonNull String path) {
        if (path.isEmpty()) {
            return new String[0];
        }
        String[] parts = path.split("/", -1);
        for (String part : parts) {
            if (!isSafeName(part)) {
                return new String[0];
            }
        }
        return parts;
    }

    private static boolean isSafeNamePath(@NonNull String path) {
        return safeSegments(path).length > 0;
    }

    private static boolean isSafeName(@Nullable String name) {
        if (name == null || name.isEmpty() || ".".equals(name) || "..".equals(name)) {
            return false;
        }
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            if (c == '/' || c == '\\' || c == '\0') {
                return false;
            }
        }
        return true;
    }

    @NonNull
    private static String leaf(@NonNull String path) {
        int slash = path.lastIndexOf('/');
        return slash < 0 ? path : path.substring(slash + 1);
    }

    @NonNull
    private static String hash(@NonNull byte[] bytes) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] value = digest.digest(bytes);
            StringBuilder out = new StringBuilder(value.length * 2);
            for (byte b : value) {
                out.append(Character.forDigit((b >> 4) & 0xF, 16));
                out.append(Character.forDigit(b & 0xF, 16));
            }
            return out.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    private static boolean isSha256(@Nullable String value) {
        if (value == null || value.length() != 64) {
            return false;
        }
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            boolean hex = (c >= '0' && c <= '9') || (c >= 'a' && c <= 'f');
            if (!hex) {
                return false;
            }
        }
        return true;
    }

    @NonNull
    private static String encode(@NonNull String value) {
        try {
            return URLEncoder.encode(value, "UTF-8");
        } catch (java.io.UnsupportedEncodingException e) {
            throw new IllegalStateException("UTF-8 unavailable", e);
        }
    }

    @Nullable
    private static String decode(@NonNull String value) {
        try {
            return URLDecoder.decode(value, "UTF-8");
        } catch (java.io.UnsupportedEncodingException | IllegalArgumentException e) {
            return null;
        }
    }

    @NonNull
    private static String messageOf(@NonNull Throwable throwable) {
        String message = throwable.getMessage();
        return message == null || message.isEmpty()
                ? throwable.getClass().getSimpleName() : message;
    }
}

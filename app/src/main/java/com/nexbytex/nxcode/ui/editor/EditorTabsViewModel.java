package com.nexbytex.nxcode.ui.editor;

import android.app.Application;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.ViewModel;

import com.nexbytex.nxcode.NxCodeApplication;
import com.nexbytex.nxcode.R;
import com.nexbytex.nxcode.data.AppSettings;
import com.nexbytex.nxcode.data.model.WorkspaceRecord;
import com.nexbytex.nxcode.data.storage.SafWorkspaceStorage;
import com.nexbytex.nxcode.data.storage.TreeState;
import com.nexbytex.nxcode.data.storage.WorkspaceFileOps;
import com.nexbytex.nxcode.data.storage.WorkspaceStorage;
import com.nexbytex.nxcode.ui.explorer.WorkspaceEntryCreator;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Editor state for one IDE shell: the open tabs, which tab is selected, and the document
 * behind each tab. Files are read and written through the storage abstraction off the main
 * thread, confined to the workspace that opened them.
 *
 * <p>Each tab starts life as a title-only stub (so the tab strip works with no file), and
 * gains a {@link EditorDocument} once content is loaded or the user types. A tab is
 * "dirty" only when it has a document with unsaved edits, which keeps the unsaved-close
 * prompt honest.
 */
public class EditorTabsViewModel extends ViewModel {

    /** Maximum staleness while typing; an isolated edit is written on the next loop turn. */
    private static final long DRAFT_SAVE_DELAY_MS = 500L;

    /** Backoff for a local snapshot that failed to reach app-internal storage. */
    private static final long DRAFT_RETRY_DELAY_MS = 5_000L;
    private static final int MAX_DRAFT_SAVE_RETRIES = 3;

    /**
     * Largest file the editor will open as text (4 MiB). Files are loaded whole into
     * memory, so without a cap a single tap on a large binary in the explorer would take
     * the app out with an OOM; bigger files are refused with an explicit message instead.
     */
    private static final long MAX_OPEN_FILE_BYTES = 4L * 1024 * 1024;

    /** How a tab came to be open, used to decide whether closing it can lose work. */
    public enum TabKind {
        UNTITLED,
        FILE
    }

    private static final class TabState {
        private final String id;
        private final String displayName;
        private final TabKind kind;
        @Nullable
        private final EditorDocument document;

        private TabState(String id, String displayName, TabKind kind,
                         @Nullable EditorDocument document) {
            this.id = id;
            this.displayName = displayName;
            this.kind = kind;
            this.document = document;
        }

        @Nullable
        private TabState withDocument(@NonNull EditorDocument document) {
            return new TabState(id, displayName, kind, document);
        }
    }

    /**
     * Marshals state mutations back onto the main thread. Narrowed to the single call the
     * editor needs so tests can run work inline instead of depending on a real Looper,
     * which the JVM stubs do not provide.
     */
    interface MainThread {
        void post(@NonNull Runnable work);

        /** Runs later on the same thread; tests may treat this as an immediate post. */
        default void postDelayed(@NonNull Runnable work, long delayMs) {
            post(work);
        }
    }

    /** Production main thread: hands work to the main Looper's Handler. */
    private static final class LooperMainThread implements MainThread {
        private final Handler handler = new Handler(Looper.getMainLooper());

        @Override
        public void post(@NonNull Runnable work) {
            handler.post(work);
        }

        @Override
        public void postDelayed(@NonNull Runnable work, long delayMs) {
            handler.postDelayed(work, delayMs);
        }
    }

    private final WorkspaceStorage storage;
    private final ExecutorService executor;
    private final MainThread mainThread;

    private final MutableLiveData<List<EditorTab>> tabs =
            new MutableLiveData<>(Collections.emptyList());
    private final MutableLiveData<String> selectedTabId = new MutableLiveData<>(null);
    /** Live document for the selected tab, or null when the tab has no content yet. */
    private final MutableLiveData<EditorDocument> selectedDocument = new MutableLiveData<>(null);
    private final MutableLiveData<String> messageEvent = new MutableLiveData<>(null);
    /** One-shot Save As request for a tab with no storage file yet; tab id, or null. */
    private final MutableLiveData<String> saveAsRequestEvent = new MutableLiveData<>(null);
    /** One-shot confirmed-write notification used to refresh the explorer folder. */
    private final MutableLiveData<FileChange> fileChangeEvent = new MutableLiveData<>(null);
    /**
     * Bumped on every open request. Only used as a latest-request marker: a completed
     * read still becomes a tab and its errors are still shown, but only the newest
     * request (or the first when nothing is selected) moves the selection.
     */
    private final java.util.concurrent.atomic.AtomicInteger loadGeneration =
            new java.util.concurrent.atomic.AtomicInteger();

    private final List<TabState> states = new ArrayList<>();
    /** One undo/redo history per open tab, keyed by tab id, so tabs never share steps. */
    private final Map<String, EditHistory> histories = new HashMap<>();
    /** Non-null when this shell belongs to a workspace and can persist recovery drafts. */
    @Nullable
    private final EditorDraftStore draftStore;
    /** Non-null when this shell can persist which tabs were open. */
    @Nullable
    private final EditorSessionStore sessionStore;
    /** False when the user turned off restoring the previous tab set on open. */
    private final boolean restoreSession;
    /** Resolves the workspace's SAF root off the main thread for session validation. */
    @Nullable
    private final WorkspaceRootLookup rootLookup;
    private final String workspaceId;
    /** Localized suffix distinguishing a recovered copy from the source file's own tab. */
    private final String recoveredSuffix;
    /** Last caret/selection per tab, so restored tabs reopen where the user left off. */
    private final Map<String, int[]> selections = new HashMap<>();
    /** Selections captured by a draft load, consumed once when the surface binds the tab. */
    private final Map<String, int[]> restoredSelections = new HashMap<>();
    /** Last edit time per tab; the store sheds the oldest drafts when over its limits. */
    private final Map<String, Long> draftTouchedAt = new HashMap<>();
    /** File tabs closed before the load finished; never resurrect them. */
    private final Set<String> closedFileDrafts = new HashSet<>();
    /** Untitled tab ids closed before the load finished; their drafts must not resurface. */
    private final Set<String> closedUntitledTabs = new HashSet<>();
    /** Untitled draft key to the tab id chosen on restore, so session and draft merge. */
    private final Map<String, String> draftKeyToTabId = new HashMap<>();
    private boolean draftsLoaded;
    private boolean draftsDiscarded;
    private boolean sessionLoaded;
    private boolean sessionDiscarded;
    /** True while the stored session cannot be attributed to a registered workspace. */
    private boolean sessionWritesBlocked;
    /** Stored file tabs skipped only because their folder is currently unreachable. */
    private final List<EditorSession.Tab> retainedSessionTabs = new ArrayList<>();
    private boolean pendingDraftSave;
    private boolean pendingSessionSave;
    private boolean draftSaveArmed;
    private boolean sessionSaveArmed;
    private boolean draftRetryArmed;
    private boolean draftSaveFailureReported;
    private boolean draftLimitReported;
    private int draftSaveRetries;
    /** Enqueue time of the newest snapshot, used to keep the first edit of a burst fresh. */
    private long lastDraftWriteAt;
    /** Restored file drafts whose on-disk baseline is rechecked before the first save. */
    private final Set<String> pendingBaseVerification = new HashSet<>();

    private int nextId = 1;
    private int nextUntitled = 1;

    /** Looks up the SAF root of a workspace; called on the editor's background executor. */
    public interface WorkspaceRootLookup {
        @Nullable
        String rootUriFor(@NonNull String workspaceId);
    }

    /**
     * Production wiring, used by {@link EditorTabsViewModelFactory}: real SAF storage and a
     * background executor, with no Application dependency so the class stays a plain
     * {@link ViewModel} that JVM tests can construct directly. Drafts live in app-internal
     * storage keyed by workspace, separate from the SAF tree they describe; the session
     * file stores only tab identity and is validated against the workspace root.
     */
    @NonNull
    static EditorTabsViewModel createFor(@NonNull Context context, @NonNull String workspaceId) {
        return createFor(context, workspaceId,
                AppSettings.persisted(context).restoreOpenFiles());
    }

    @NonNull
    static EditorTabsViewModel createFor(@NonNull Context context, @NonNull String workspaceId,
                                         boolean restoreSession) {
        Context appContext = context.getApplicationContext();
        boolean persist = !workspaceId.isEmpty();
        EditorDraftStore drafts = persist ? new FileEditorDraftStore(appContext, workspaceId) : null;
        EditorSessionStore sessions = persist
                ? new FileEditorSessionStore(appContext, workspaceId) : null;
        WorkspaceRootLookup lookup = null;
        Application application = appContext instanceof Application
                ? (Application) appContext : null;
        if (application instanceof NxCodeApplication) {
            NxCodeApplication app = (NxCodeApplication) application;
            lookup = id -> {
                WorkspaceRecord record = app.getWorkspaceRepository().getById(id);
                return record == null ? null : record.getRootUri();
            };
        }
        return new EditorTabsViewModel(
                new SafWorkspaceStorage(appContext),
                Executors.newSingleThreadExecutor(),
                new LooperMainThread(),
                drafts,
                sessions,
                lookup,
                workspaceId,
                appContext.getString(R.string.editor_draft_recovered_suffix),
                restoreSession);
    }

    /**
     * Test seam: the editor's I/O and threading are injected so the tab, dirty-state and
     * save flows can be exercised on the JVM without SAF or a main-thread Looper.
     */
    EditorTabsViewModel(@NonNull WorkspaceStorage storage, @NonNull ExecutorService executor,
                        @NonNull MainThread mainThread) {
        this(storage, executor, mainThread, null, "", " (recovered)");
    }

    /** Full seam, including the draft store used by recovery tests. */
    EditorTabsViewModel(@NonNull WorkspaceStorage storage, @NonNull ExecutorService executor,
                        @NonNull MainThread mainThread, @Nullable EditorDraftStore draftStore,
                        @NonNull String workspaceId) {
        this(storage, executor, mainThread, draftStore, workspaceId, " (recovered)");
    }

    /** Full seam with the recovered-tab suffix supplied by the caller's resources. */
    EditorTabsViewModel(@NonNull WorkspaceStorage storage, @NonNull ExecutorService executor,
                        @NonNull MainThread mainThread, @Nullable EditorDraftStore draftStore,
                        @NonNull String workspaceId, @NonNull String recoveredSuffix) {
        this(storage, executor, mainThread, draftStore, null, null, workspaceId,
                recoveredSuffix);
    }

    /** Full seam including the session store and workspace root lookup. */
    EditorTabsViewModel(@NonNull WorkspaceStorage storage, @NonNull ExecutorService executor,
                        @NonNull MainThread mainThread, @Nullable EditorDraftStore draftStore,
                        @Nullable EditorSessionStore sessionStore,
                        @Nullable WorkspaceRootLookup rootLookup,
                        @NonNull String workspaceId, @NonNull String recoveredSuffix) {
        this(storage, executor, mainThread, draftStore, sessionStore, rootLookup,
                workspaceId, recoveredSuffix, true);
    }

    /**
     * Full seam with the restore preference. With {@code restoreSession} false the stored
     * session is neither read nor cleared: unsaved drafts still recover, and the session
     * file keeps recording the current tabs so re-enabling the option works later.
     */
    EditorTabsViewModel(@NonNull WorkspaceStorage storage, @NonNull ExecutorService executor,
                        @NonNull MainThread mainThread, @Nullable EditorDraftStore draftStore,
                        @Nullable EditorSessionStore sessionStore,
                        @Nullable WorkspaceRootLookup rootLookup,
                        @NonNull String workspaceId, @NonNull String recoveredSuffix,
                        boolean restoreSession) {
        super();
        this.storage = storage;
        this.executor = executor;
        this.mainThread = mainThread;
        this.draftStore = draftStore;
        this.sessionStore = sessionStore;
        this.rootLookup = rootLookup;
        this.workspaceId = workspaceId;
        this.recoveredSuffix = recoveredSuffix;
        this.restoreSession = restoreSession;
        loadState();
    }

    public LiveData<List<EditorTab>> getTabs() {
        return tabs;
    }

    public LiveData<String> getSelectedTabId() {
        return selectedTabId;
    }

    @NonNull
    public LiveData<EditorDocument> getSelectedDocument() {
        return selectedDocument;
    }

    /**
     * Undo/redo history for one open tab. The editor records deltas here and applies the
     * returned steps to its surface; a tab that has never been edited still gets an empty
     * history. Returns null for an unknown or already-closed tab.
     */
    @Nullable
    public EditHistory getEditHistory(@NonNull String tabId) {
        if (indexOf(tabId) < 0) {
            return null;
        }
        EditHistory history = histories.get(tabId);
        if (history == null) {
            history = new EditHistory();
            histories.put(tabId, history);
        }
        return history;
    }

    /** One-shot user-facing message (toast); clear after consuming. */
    @NonNull
    public LiveData<String> getMessageEvent() {
        return messageEvent;
    }

    public void clearMessageEvent() {
        if (messageEvent.getValue() != null) {
            messageEvent.setValue(null);
        }
    }

    /**
     * One-shot request to complete a Save As for a tab that has no file on storage yet.
     * The editor shows its create/save dialog for the given tab id; clear after showing.
     */
    @NonNull
    public LiveData<String> getSaveAsRequestEvent() {
        return saveAsRequestEvent;
    }

    public void clearSaveAsRequestEvent() {
        if (saveAsRequestEvent.getValue() != null) {
            saveAsRequestEvent.setValue(null);
        }
    }

    /** One-shot notification that a file was written; clear after consuming. */
    @NonNull
    public LiveData<FileChange> getFileChangeEvent() {
        return fileChangeEvent;
    }

    public void clearFileChangeEvent() {
        if (fileChangeEvent.getValue() != null) {
            fileChangeEvent.setValue(null);
        }
    }

    /** A write that the explorer may need to show without a manual refresh. */
    public static final class FileChange {
        private final String workspaceId;
        private final String parentTreeUri;
        private final String fileName;

        public FileChange(@NonNull String workspaceId, @NonNull String parentTreeUri,
                          @NonNull String fileName) {
            this.workspaceId = workspaceId;
            this.parentTreeUri = parentTreeUri;
            this.fileName = fileName;
        }

        @NonNull
        public String getWorkspaceId() {
            return workspaceId;
        }

        @NonNull
        public String getParentTreeUri() {
            return parentTreeUri;
        }

        @NonNull
        public String getFileName() {
            return fileName;
        }
    }

    public void addUntitledTab(String namePrefix) {
        String id = nextTabId();
        String displayName = namePrefix + nextUntitled;
        nextUntitled++;
        states.add(new TabState(id, displayName, TabKind.UNTITLED, null));
        publish();
        selectedTabId.setValue(id);
        // A "+" tab must start empty: without this the surface keeps showing the
        // previously selected file (only the tab strip re-renders here), and the first
        // keystroke would feed that whole text back in as this tab's buffer.
        selectedDocument.setValue(null);
        scheduleSessionSave();
    }

    /**
     * Opens a workspace file, reusing an existing tab when the same file is already open.
     * Returns the tab id, or null when the read failed (the caller surfaces the error).
     */
    @Nullable
    public String openFile(@NonNull String workspaceId, @NonNull String parentTreeUri,
                           @NonNull String fileName) {
        for (TabState state : states) {
            if (state.kind == TabKind.FILE && state.document != null
                    && state.document.getParentTreeUri().equals(parentTreeUri)
                    && state.document.getFileName().equals(fileName)) {
                selectedTabId.setValue(state.id);
                selectedDocument.setValue(state.document);
                scheduleSessionSave();
                return state.id;
            }
        }
        String id = nextTabId();
        int generation = loadGeneration.incrementAndGet();
        executor.execute(() -> {
            if (storage.checkTree(parentTreeUri) != TreeState.OK) {
                mainThread.post(() -> messageEvent.setValue(
                        message(R.string.explorer_error_unreadable)));
                return;
            }
            if (isOpenTooLarge(parentTreeUri, fileName)) {
                mainThread.post(() -> messageEvent.setValue(
                        message(R.string.editor_file_too_large)));
                return;
            }
            String content = storage.readFile(parentTreeUri, fileName);
            if (content == null) {
                mainThread.post(() -> messageEvent.setValue(
                        message(R.string.toast_op_failed)));
                return;
            }
            if (looksBinary(content)) {
                mainThread.post(() -> messageEvent.setValue(
                        message(R.string.editor_file_binary)));
                return;
            }
            EditorDocument document =
                    new EditorDocument(workspaceId, parentTreeUri, fileName, content);
            mainThread.post(() -> {
                // Every completed request becomes a tab: rapid successive opens must not
                // silently drop the earlier file (its own request generation is stale by
                // the time the read finishes). Errors are always surfaced for the same
                // reason — a failed open is never swallowed just because another open
                // started afterwards.
                boolean latest = generation == loadGeneration.get();
                int existing = indexOfFile(parentTreeUri, fileName);
                if (existing >= 0) {
                    // A faster duplicate read already created the tab: reuse it instead
                    // of splitting the same file into two tabs.
                    TabState state = states.get(existing);
                    if (latest || selectedTabId.getValue() == null) {
                        selectedTabId.setValue(state.id);
                        selectedDocument.setValue(state.document);
                    }
                    return;
                }
                states.add(new TabState(id, fileName, TabKind.FILE, document));
                publish();
                // Only the newest request moves the selection; an earlier one still wins
                // when nothing is selected yet, so the user always sees a result.
                if (latest || selectedTabId.getValue() == null) {
                    selectedTabId.setValue(id);
                    selectedDocument.setValue(document);
                }
                scheduleSessionSave();
            });
        });
        return id;
    }

    /**
     * True when storage can report a size that exceeds the open limit. Files are loaded
     * whole, so this runs before the read; unknown sizes (-1) fall through to the read.
     */
    private boolean isOpenTooLarge(@NonNull String parentTreeUri, @NonNull String fileName) {
        return storage instanceof WorkspaceFileOps
                && ((WorkspaceFileOps) storage).fileSizeBytes(parentTreeUri, fileName)
                        > MAX_OPEN_FILE_BYTES;
    }

    /**
     * Heuristic binary check for already-decoded content: NUL bytes never occur in text,
     * so their presence means the file is binary and must not be edited as text. Cheap
     * because the size gate above already bounded the read.
     */
    private static boolean looksBinary(@NonNull String content) {
        return content.indexOf('\u0000') >= 0;
    }

    public void selectTab(String tabId) {
        boolean changed = !tabId.equals(selectedTabId.getValue());
        selectedTabId.setValue(tabId);
        selectedDocument.setValue(documentOf(tabId));
        if (changed) {
            scheduleSessionSave();
        }
    }

    public void closeTab(String tabId) {
        int index = indexOf(tabId);
        if (index < 0) {
            return;
        }
        TabState closing = states.get(index);
        if (!draftsLoaded) {
            if (closing.kind == TabKind.FILE && closing.document != null) {
                // A load still in flight would otherwise recreate this tab from its draft.
                closedFileDrafts.add(fileKey(closing.document.getParentTreeUri(),
                        closing.document.getFileName()));
            } else if (closing.kind == TabKind.UNTITLED) {
                closedUntitledTabs.add(tabId);
            }
        }
        boolean wasSelected = tabId.equals(selectedTabId.getValue());
        states.remove(index);
        // Closing a tab discards its history with it; a later reopen starts clean.
        histories.remove(tabId);
        selections.remove(tabId);
        restoredSelections.remove(tabId);
        draftTouchedAt.remove(tabId);
        pendingBaseVerification.remove(tabId);
        // An explicit close is a discard: rewrite now so a crash cannot resurrect it.
        flushDraftsNow();
        scheduleSessionSave();
        publish();
        if (wasSelected) {
            if (states.isEmpty()) {
                selectedTabId.setValue(null);
            } else {
                int next = Math.min(index, states.size() - 1);
                String nextIdValue = states.get(next).id;
                selectedTabId.setValue(nextIdValue);
                selectedDocument.setValue(documentOf(nextIdValue));
            }
        }
    }

    /** True when closing {@code tabId} would discard unsaved edits. */
    public boolean hasUnsavedChanges(@NonNull String tabId) {
        EditorDocument document = documentOf(tabId);
        return document != null && document.isDirty();
    }

    public boolean hasAnyUnsavedChanges() {
        for (TabState state : states) {
            if (state.document != null && state.document.isDirty()) {
                return true;
            }
        }
        return false;
    }

    /** Replaces the in-memory text of a tab; marks it dirty only when the text differs. */
    public void updateContent(@NonNull String tabId, @NonNull String content) {
        int index = indexOf(tabId);
        if (index < 0) {
            return;
        }
        TabState state = states.get(index);
        EditorDocument document = state.document;
        if (document != null && content.equals(document.getContent())) {
            // Nothing actually changed (echo of a rebind, or an edit undone) — leave
            // the document, its dirty flag and the tab strip untouched.
            return;
        }
        if (document == null) {
            if (content.isEmpty()) {
                // An untitled stub with no text yet has nothing to track.
                return;
            }
            // An untitled stub has no storage handle yet; hold the text in a scratch
            // document so the dirty flag still tracks unsaved work.
            document = new EditorDocument("", "", state.displayName, "");
        }
        document.updateContent(content);
        states.set(index, state.withDocument(document));
        draftTouchedAt.put(tabId, System.currentTimeMillis());
        // A fresh edit deserves a fresh retry budget after a transient local failure.
        draftSaveRetries = 0;
        scheduleDraftSave();
        publish();
        if (tabId.equals(selectedTabId.getValue())) {
            selectedDocument.setValue(document);
        }
    }

    /**
     * Records the caret or selection of a tab so a recovered draft reopens where the user
     * left off. Clean tabs keep the position in memory only; only dirty tabs are drafted.
     */
    public void updateSelection(@NonNull String tabId, int start, int end) {
        if (indexOf(tabId) < 0) {
            return;
        }
        int safeStart = Math.max(0, start);
        int safeEnd = Math.max(safeStart, end);
        int[] current = selections.get(tabId);
        if (current != null && current[0] == safeStart && current[1] == safeEnd) {
            return;
        }
        selections.put(tabId, new int[]{safeStart, safeEnd});
        EditorDocument document = documentOf(tabId);
        if (document != null && document.isDirty()) {
            draftTouchedAt.put(tabId, System.currentTimeMillis());
            scheduleDraftSave();
        }
    }

    /**
     * One-shot selection captured by draft recovery for {@code tabId}, consumed by the
     * editor surface when it binds that tab. Returns null when there is nothing to restore.
     */
    @Nullable
    public int[] takeRestoredSelection(@NonNull String tabId) {
        return restoredSelections.remove(tabId);
    }

    /**
     * Explicitly drops every unsaved draft and closes the open tabs. Used when the user
     * confirms leaving the project; a later session must not resurrect the work.
     */
    public void discardAllDrafts() {
        draftsDiscarded = true;
        pendingDraftSave = false;
        draftsLoaded = true;
        sessionDiscarded = true;
        pendingSessionSave = false;
        sessionLoaded = true;
        sessionWritesBlocked = false;
        retainedSessionTabs.clear();
        states.clear();
        histories.clear();
        selections.clear();
        restoredSelections.clear();
        draftTouchedAt.clear();
        pendingBaseVerification.clear();
        draftKeyToTabId.clear();
        draftSaveFailureReported = false;
        draftLimitReported = false;
        draftSaveRetries = 0;
        lastDraftWriteAt = 0L;
        publish();
        selectedTabId.setValue(null);
        selectedDocument.setValue(null);
        EditorDraftStore store = draftStore;
        if (store != null) {
            executor.execute(store::clear);
        }
        EditorSessionStore sessions = sessionStore;
        if (sessions != null) {
            executor.execute(sessions::clear);
        }
    }

    /**
     * Ends this tab session without touching any drafts. Used when the user explicitly
     * closes a project that has no unsaved work, so a later visit starts with no tabs.
     */
    public void discardSession() {
        sessionDiscarded = true;
        pendingSessionSave = false;
        sessionLoaded = true;
        sessionWritesBlocked = false;
        retainedSessionTabs.clear();
        EditorSessionStore store = sessionStore;
        if (store != null) {
            executor.execute(store::clear);
        }
    }

    /**
     * Writes the current dirty buffers now instead of waiting for the debounce. Called
     * when the editor view goes away, so a backgrounded app still has its newest work.
     */
    public void flushDraftsNow() {
        EditorDraftStore store = draftStore;
        if (store == null || draftsDiscarded) {
            return;
        }
        // Before the load finishes, remember that a rewrite is owed; applyLoadedState
        // performs it after the stored drafts are known, so nothing is wiped unseen.
        pendingDraftSave = true;
        if (!draftsLoaded) {
            return;
        }
        pendingDraftSave = false;
        writeDraftSnapshot();
    }

    /**
     * Writes the current tab structure now instead of waiting for the next structural
     * change. Called when the shell pauses so a process death keeps the visible tabs.
     */
    public void flushSessionNow() {
        EditorSessionStore store = sessionStore;
        if (!restoreSession || store == null || sessionDiscarded || sessionWritesBlocked) {
            return;
        }
        pendingSessionSave = true;
        if (!sessionLoaded) {
            return;
        }
        pendingSessionSave = false;
        writeSessionSnapshot();
    }

    /**
     * Resolves a user-facing message to its English text. The editor emits these through
     * a message event, so the Fragment is free to re-resolve them against localized
     * resources for its own locale.
     */
    @NonNull
    private String message(@StringRes int resId) {
        return EditorMessages.textFor(resId);
    }

    @NonNull
    private String message(@StringRes int resId, Object... args) {
        return EditorMessages.textFor(resId, args);
    }

    /** Saves the selected tab's document through storage on a background thread. */
    public void saveSelected() {
        saveSelected(null);
    }

    /**
     * Saves the selected tab and reports the outcome, so an explicit Save can confirm
     * success only after the write is confirmed. A tab that still needs a file routes
     * to Save As and reports failure here: its success callback belongs to that flow.
     */
    public void saveSelected(@Nullable SaveCallback callback) {
        String id = selectedTabId.getValue();
        if (id == null) {
            messageEvent.setValue(message(R.string.toast_op_failed));
            if (callback != null) {
                callback.onSaveFailed();
            }
            return;
        }
        EditorDocument document = documentOf(id);
        if (document == null) {
            // A brand-new "+" tab has no buffer or storage handle yet; Save creates its
            // file through the Save As flow instead of failing silently.
            saveAsRequestEvent.setValue(id);
            if (callback != null) {
                callback.onSaveFailed();
            }
            return;
        }
        saveDocument(id, document, callback);
    }

    /**
     * Outcome of a save request. Run uses it to refuse executing stale content when a
     * write fails; the legacy {@link Runnable} overload only needs the success case.
     */
    public interface SaveCallback {
        void onSaved();

        void onSaveFailed();
    }

    /**
     * Saves one tab by id and runs {@code onSaved} only after the write is confirmed.
     * Used by the unsaved-close flow, which must not discard work on a failed save.
     */
    public void saveTab(@NonNull String tabId, @Nullable Runnable onSaved) {
        saveTabWithOutcome(tabId, new SaveCallback() {
            @Override
            public void onSaved() {
                if (onSaved != null) {
                    onSaved.run();
                }
            }

            @Override
            public void onSaveFailed() {
                // Unchanged legacy behavior: the save-failed message event already
                // informs the caller, and no continuation may run.
            }
        });
    }

    /**
     * Saves one tab by id and reports the outcome either way, so callers can stop a
     * save-before-run flow on failure instead of acting on stale content. Named
     * distinctly from the {@link Runnable} overload so a {@code null} callback argument
     * stays unambiguous.
     */
    public void saveTabWithOutcome(@NonNull String tabId, @NonNull SaveCallback callback) {
        EditorDocument document = documentOf(tabId);
        if (document == null) {
            messageEvent.setValue(message(R.string.toast_op_failed));
            callback.onSaveFailed();
            return;
        }
        saveDocument(tabId, document, callback);
    }

    /** Display name for the selected tab, or null when nothing is selected. */
    @Nullable
    public String findSelectedDisplayName() {
        String selected = selectedTabId.getValue();
        return selected == null ? null : findSelectedDisplayNameFor(selected);
    }

    /** Display name for a specific tab, regardless of which tab is selected. */
    @Nullable
    public String findSelectedDisplayNameFor(@NonNull String tabId) {
        int index = indexOf(tabId);
        if (index < 0) {
            return null;
        }
        TabState state = states.get(index);
        return state.document != null && state.document.isDirty()
                ? state.displayName + " •"
                : state.displayName;
    }

    /** Raw display name for a tab, without the unsaved-edits marker. */
    @Nullable
    public String findTabNameFor(@NonNull String tabId) {
        int index = indexOf(tabId);
        return index < 0 ? null : states.get(index).displayName;
    }

    private void saveDocument(@NonNull String tabId, @NonNull EditorDocument document,
                              @Nullable SaveCallback callback) {
        if (document.getParentTreeUri().isEmpty()) {
            // No storage handle: the tab was never bound to a workspace file, so
            // there is nowhere to write. The editor completes the save through a
            // Save As/create flow instead; the buffer and dirty state are untouched.
            saveAsRequestEvent.setValue(tabId);
            if (callback != null) {
                callback.onSaveFailed();
            }
            return;
        }
        String parent = document.getParentTreeUri();
        String name = document.getFileName();
        String content = document.getContent();
        String savedContent = document.getSavedContent();
        boolean verifyBase = pendingBaseVerification.contains(tabId);
        executor.execute(() -> {
            if (verifyBase) {
                BaselineCheck check = checkRestoredBaseline(parent, name, savedContent, content);
                if (check == BaselineCheck.UNAVAILABLE) {
                    // Access is still unavailable (or the tree is gone). Nothing is
                    // written, and the recovered draft stays file-backed for a retry.
                    mainThread.post(() -> finishSaveFailure(callback));
                    return;
                }
                if (check == BaselineCheck.CONFLICT) {
                    // The source changed since the draft was captured. Never overwrite
                    // it: keep the user's text in a separate tab that needs Save As.
                    mainThread.post(() -> handleSaveConflict(tabId, document, callback));
                    return;
                }
            }
            boolean ok = storage.writeFileAtomic(parent, name, content);
            mainThread.post(() -> {
                if (!ok) {
                    // Leave dirty state exactly as it was: the edit is still only in
                    // memory and the user must be able to retry or keep working.
                    finishSaveFailure(callback);
                    return;
                }
                pendingBaseVerification.remove(tabId);
                draftSaveRetries = 0;
                // Baseline is the text that actually reached disk, so edits typed while
                // the write was in flight keep the document dirty.
                document.markSaved(content);
                publish();
                if (tabId.equals(selectedTabId.getValue())) {
                    selectedDocument.setValue(document);
                }
                fileChangeEvent.setValue(
                        new FileChange(document.getWorkspaceId(), parent, name));
                // The write is confirmed, so this tab's draft must disappear now rather
                // than at the next debounce; a crash in between must not resurrect it.
                flushDraftsNow();
                if (callback != null) {
                    callback.onSaved();
                }
            });
        });
    }

    private enum BaselineCheck {
        MATCH,
        UNAVAILABLE,
        CONFLICT
    }

    /**
     * Rechecks a restored draft's source before its first write. A missing file is safe
     * to create; a readable file must still match the draft's baseline (or the text about
     * to be written) or the source has moved on and must not be clobbered. A file that
     * exists but cannot be read, and an unreadable tree, are reported as unavailable so
     * neither can be mistaken for a content conflict or for a safe blank target.
     */
    @NonNull
    private BaselineCheck checkRestoredBaseline(@NonNull String parent, @NonNull String name,
                                                @NonNull String savedContent,
                                                @NonNull String content) {
        if (storage.checkTree(parent) != TreeState.OK) {
            return BaselineCheck.UNAVAILABLE;
        }
        String onDisk = storage.readFile(parent, name);
        if (onDisk == null) {
            // Unreadable is not the same as absent: writing now could clobber a source
            // whose content was never verified.
            return storage.fileExists(parent, name)
                    ? BaselineCheck.UNAVAILABLE : BaselineCheck.MATCH;
        }
        if (onDisk.equals(savedContent) || onDisk.equals(content)) {
            return BaselineCheck.MATCH;
        }
        return BaselineCheck.CONFLICT;
    }

    /** Keeps the dirty tab and draft, checkpoints the newest buffer, and reports failure. */
    private void finishSaveFailure(@Nullable SaveCallback callback) {
        // The local draft store is still healthy even when the SAF write failed, so
        // checkpoint the newest text instead of waiting for the next edit.
        flushDraftsNow();
        messageEvent.setValue(message(R.string.toast_save_failed));
        if (callback != null) {
            callback.onSaveFailed();
        }
    }

    /**
     * Converts a conflicting restored file tab into an untitled recovered tab. The
     * source file is left untouched and the user can Save As under a new name, while a
     * non-null callback still learns the original save did not happen.
     */
    private void handleSaveConflict(@NonNull String tabId, @NonNull EditorDocument document,
                                    @Nullable SaveCallback callback) {
        pendingBaseVerification.remove(tabId);
        int index = indexOf(tabId);
        if (index >= 0) {
            TabState state = states.get(index);
            String displayName = recoveredName(state.displayName);
            EditorDocument recovered = new EditorDocument("", "", document.getFileName(),
                    document.getSavedContent());
            recovered.updateContent(document.getContent());
            states.set(index, new TabState(tabId, displayName, TabKind.UNTITLED, recovered));
            draftTouchedAt.put(tabId, System.currentTimeMillis());
            if (tabId.equals(selectedTabId.getValue())) {
                selectedDocument.setValue(recovered);
            }
            publish();
            flushDraftsNow();
            scheduleSessionSave();
        }
        messageEvent.setValue(message(R.string.editor_draft_file_conflict,
                document.getFileName()));
        if (callback != null) {
            callback.onSaveFailed();
        }
    }

    @NonNull
    private String recoveredName(@NonNull String name) {
        return name.endsWith(recoveredSuffix) ? name : name + recoveredSuffix;
    }

    /**
     * Outcome of a Save As request. The name errors keep the dialog open so the user
     * can correct the name without losing the buffer.
     */
    public interface SaveAsCallback {
        /** The file was created on storage and the tab is now bound to it. */
        void onSaved();

        /** The candidate name failed validation; {@code messageRes} explains why. */
        void onNameError(@StringRes int messageRes);

        /** Storage could not create or verify the file; the buffer is untouched. */
        void onFailed();
    }

    /**
     * Creates the tab's file under {@code parentTreeUri} with {@code fileName} and
     * rebinds the tab to the persisted document, so every later save updates that same
     * file. The name is validated against the destination's existing children with the
     * same rules the explorer uses; a failed or cancelled save leaves the tab untitled,
     * dirty and intact — an in-memory tab is never treated as proof a file exists.
     */
    public void saveDocumentAs(@NonNull String tabId, @NonNull String workspaceId,
                               @NonNull String parentTreeUri, @NonNull String fileName,
                               @NonNull SaveAsCallback callback) {
        int index = indexOf(tabId);
        if (index < 0 || parentTreeUri.isEmpty() || fileName.trim().isEmpty()) {
            callback.onFailed();
            return;
        }
        String name = fileName.trim();
        EditorDocument scratch = states.get(index).document;
        String content = scratch == null ? "" : scratch.getContent();
        executor.execute(() -> {
            // Re-validates against a fresh listing at creation time, so a sibling that
            // appeared after the dialog opened is reported instead of overwritten.
            WorkspaceEntryCreator.Result result =
                    WorkspaceEntryCreator.createFile(storage, parentTreeUri, name, content);
            if (!result.isCreated()) {
                int messageRes = result.getMessageRes();
                boolean nameProblem = result.isNameProblem();
                mainThread.post(() -> {
                    if (nameProblem) {
                        callback.onNameError(messageRes);
                    } else {
                        callback.onFailed();
                    }
                });
                return;
            }
            mainThread.post(() -> {
                int current = indexOf(tabId);
                if (current >= 0) {
                    TabState state = states.get(current);
                    EditorDocument bound =
                            new EditorDocument(workspaceId, parentTreeUri, name, content);
                    EditorDocument live = state.document;
                    if (live != null && !live.getContent().equals(content)) {
                        // Edits typed while the write was in flight are newer than
                        // what reached disk; keep them and keep the tab dirty.
                        bound.updateContent(live.getContent());
                    }
                    states.set(current, new TabState(state.id, name, TabKind.FILE, bound));
                    pendingBaseVerification.remove(tabId);
                    publish();
                    scheduleSessionSave();
                    if (state.id.equals(selectedTabId.getValue())) {
                        selectedDocument.setValue(bound);
                    }
                }
                fileChangeEvent.setValue(
                        new FileChange(workspaceId, parentTreeUri, name));
                // The buffer now has a confirmed file: its former untitled draft is
                // obsolete and is removed with the same immediate snapshot.
                flushDraftsNow();
                callback.onSaved();
            });
        });
    }

    /** Saves every dirty file-backed tab. */
    public void saveAll() {
        List<TabState> snapshot = new ArrayList<>(states);
        String firstUntitled = null;
        for (TabState state : snapshot) {
            if (state.document == null || !state.document.isDirty()) {
                continue;
            }
            if (state.kind == TabKind.FILE) {
                saveDocument(state.id, state.document, null);
            } else if (firstUntitled == null) {
                firstUntitled = state.id;
            }
        }
        if (firstUntitled != null) {
            // An untitled tab has no file on disk yet, so it cannot be written
            // directly; route it to Save As instead of silently skipping it. The
            // remaining untitled tabs follow on the next Save all.
            selectTab(firstUntitled);
            saveAsRequestEvent.setValue(firstUntitled);
        }
    }

    // ---------------------------------------------------- drafts and tab session

    private static final String UNTITLED_DRAFT_PREFIX = "untitled:";

    /** One stored draft plus how its source file looked when recovery started. */
    private static final class LoadedDraft {
        private final EditorDraft draft;
        private final boolean conflictingFile;

        private LoadedDraft(@NonNull EditorDraft draft, boolean conflictingFile) {
            this.draft = draft;
            this.conflictingFile = conflictingFile;
        }
    }

    /** A stored session tab that can be restored, plus its file text when applicable. */
    private static final class RestoredSessionTab {
        private final EditorSession.Tab tab;
        @Nullable
        private final String fileContent;

        private RestoredSessionTab(@NonNull EditorSession.Tab tab,
                                   @Nullable String fileContent) {
            this.tab = tab;
            this.fileContent = fileContent;
        }
    }

    /** Validated session state: only tabs that belong to the current workspace root. */
    private static final class SessionLoad {
        private final List<RestoredSessionTab> tabs;
        @Nullable
        private final String selectedTabId;
        private final boolean rewrite;
        /** File tabs skipped because their folder is unreachable right now. */
        private final List<EditorSession.Tab> retained;
        private final boolean blockWrites;

        private SessionLoad(@NonNull List<RestoredSessionTab> tabs,
                            @Nullable String selectedTabId, boolean rewrite,
                            @NonNull List<EditorSession.Tab> retained, boolean blockWrites) {
            this.tabs = tabs;
            this.selectedTabId = selectedTabId;
            this.rewrite = rewrite;
            this.retained = retained;
            this.blockWrites = blockWrites;
        }

        @NonNull
        private static SessionLoad empty() {
            return new SessionLoad(Collections.emptyList(), null, false,
                    Collections.emptyList(), false);
        }
    }

    /**
     * Loads the stored tab session and unsaved drafts in one background pass, then applies
     * them on the main thread. Nothing on storage is written: saving stays an explicit
     * user action. A draft whose content already matches the file on disk (a save
     * completed just before the process died) is dropped instead of shadowing the saved
     * content. A draft whose source changed since its baseline reopens as a separate tab,
     * so it can never overwrite that source.
     */
    private void loadState() {
        EditorDraftStore draftsStore = draftStore;
        EditorSessionStore sessionsStore = restoreSession ? sessionStore : null;
        if (draftsStore == null && sessionsStore == null) {
            draftsLoaded = true;
            sessionLoaded = true;
            return;
        }
        executor.execute(() -> {
            SessionLoad session = loadSession(sessionsStore);
            List<LoadedDraft> restorable = new ArrayList<>();
            boolean droppedSavedDraft = false;
            boolean conflictingFile = false;
            boolean draftsCorrupted = false;
            if (draftsStore != null) {
                EditorDraftStore.LoadResult result = draftsStore.load();
                String draftRoot = rootLookup == null ? null
                        : rootLookup.rootUriFor(workspaceId);
                for (EditorDraft draft : result.getDrafts()) {
                    if (!draft.isFileBacked()) {
                        restorable.add(new LoadedDraft(draft, false));
                        continue;
                    }
                    if (draftRoot != null && !draftRoot.isEmpty()
                            && !isInsideWorkspace(draftRoot, draft.getParentTreeUri())) {
                        // A reconnected folder makes the old path unable to belong here.
                        // Skip the restore but leave the stored draft untouched — exactly
                        // like a session tab — so no read of ours can erase unsaved work.
                        continue;
                    }
                    String onDisk = storage.readFile(
                            draft.getParentTreeUri(), draft.getFileName());
                    if (onDisk != null && onDisk.equals(draft.getContent())) {
                        droppedSavedDraft = true;
                        continue;
                    }
                    boolean conflict = onDisk != null
                            && !onDisk.equals(draft.getSavedContent());
                    conflictingFile |= conflict;
                    restorable.add(new LoadedDraft(draft, conflict));
                }
                draftsCorrupted = result.isCorrupted();
            }
            boolean rewriteDrafts = droppedSavedDraft || draftsCorrupted || conflictingFile;
            boolean corruptedDrafts = draftsCorrupted;
            mainThread.post(() -> applyLoadedState(
                    session, restorable, corruptedDrafts, rewriteDrafts));
        });
    }

    /**
     * Reads the stored session and keeps only tabs it can prove belong to this workspace.
     * File tabs are restored only when their folder is under the registry root and still
     * readable; an unavailable tree skips the tab without discarding the stored session,
     * while a tab that cannot belong to the reconnected root is dropped on the next write.
     */
    @NonNull
    private SessionLoad loadSession(@Nullable EditorSessionStore store) {
        if (store == null || workspaceId.isEmpty()) {
            return SessionLoad.empty();
        }
        EditorSessionStore.LoadResult result = store.load();
        if (result.getSession() == null) {
            return new SessionLoad(Collections.emptyList(), null, result.isCorrupted(),
                    Collections.emptyList(), false);
        }
        EditorSession session = result.getSession();
        if (!workspaceId.equals(session.getWorkspaceId())) {
            // The file name already scopes this store to the workspace, so a different
            // id cannot describe this workspace; drop it instead of showing foreign tabs.
            store.clear();
            return SessionLoad.empty();
        }
        String root = rootLookup == null ? null : rootLookup.rootUriFor(workspaceId);
        if (root == null || root.isEmpty()) {
            // The registry no longer knows this workspace, so none of the stored tabs can
            // be proven to belong to it. Leave the file untouched: a record reconnected to
            // the same id can still use it, and no write of ours may erase it.
            return new SessionLoad(Collections.emptyList(), null, false,
                    Collections.emptyList(), true);
        }
        List<RestoredSessionTab> tabs = new ArrayList<>();
        List<EditorSession.Tab> retained = new ArrayList<>();
        boolean rewrite = result.isCorrupted();
        for (EditorSession.Tab tab : session.getTabs()) {
            if (!tab.isFileBacked()) {
                tabs.add(new RestoredSessionTab(tab, null));
                continue;
            }
            if (!isInsideWorkspace(root, tab.getParentTreeUri())) {
                // A reconnected folder makes the old path unable to belong here.
                rewrite = true;
                continue;
            }
            if (storage.checkTree(tab.getParentTreeUri()) != TreeState.OK) {
                // Revoked or temporarily unavailable access: skip now, keep the entry.
                retained.add(tab);
                continue;
            }
            if (isOpenTooLarge(tab.getParentTreeUri(), tab.getFileName())) {
                // Too large to open as text: skip now but keep the stored entry, exactly
                // like an unavailable file, so nothing is dropped just because it grew.
                retained.add(tab);
                continue;
            }
            String content = storage.readFile(tab.getParentTreeUri(), tab.getFileName());
            if (content == null) {
                if (storage.fileExists(tab.getParentTreeUri(), tab.getFileName())) {
                    // Still there but unreadable: do not treat it as deleted.
                    retained.add(tab);
                } else {
                    // A deleted file must not be recreated from the session.
                    rewrite = true;
                }
                continue;
            }
            if (looksBinary(content)) {
                // Binary content cannot be edited as text; keep the stored entry.
                retained.add(tab);
                continue;
            }
            tabs.add(new RestoredSessionTab(tab, content));
        }
        return new SessionLoad(tabs, session.getSelectedTabId(), rewrite, retained, false);
    }

    /** True when {@code candidate} is the workspace root or a document/tree below it. */
    private static boolean isInsideWorkspace(@NonNull String root,
                                            @NonNull String candidate) {
        String base = root.endsWith("/") ? root.substring(0, root.length() - 1) : root;
        if (base.isEmpty()) {
            return false;
        }
        return candidate.equals(base)
                || candidate.startsWith(base + "/")
                // Nested SAF tree URIs encode the child path into the same segment.
                || candidate.startsWith(base + "%2F")
                || candidate.startsWith(base + "%2f");
    }

    /**
     * Rebuilds tabs from the session first, then layers drafts on top: safe file drafts
     * merge into the session's clean tab for the same file, untitled drafts fill their
     * restored stub, and a conflicted file draft becomes a separate untitled copy.
     * Restored dirty tabs stay dirty until the user saves or discards them.
     */
    private void applyLoadedState(@NonNull SessionLoad sessionLoad,
                                  @NonNull List<LoadedDraft> drafts,
                                  boolean draftsCorrupted, boolean rewriteDrafts) {
        if (draftsLoaded || sessionLoaded) {
            return;
        }
        draftsLoaded = true;
        sessionLoaded = true;
        if (draftsDiscarded || sessionDiscarded) {
            // The user confirmed discard while the stores were loading.
            return;
        }
        sessionWritesBlocked = sessionLoad.blockWrites;
        retainedSessionTabs.clear();
        retainedSessionTabs.addAll(sessionLoad.retained);

        reserveSessionIds(sessionLoad.tabs);
        Map<String, String> restoredSessionIds = new HashMap<>();
        String firstSessionTabId = null;

        for (RestoredSessionTab restored : sessionLoad.tabs) {
            EditorSession.Tab tab = restored.tab;
            String id;
            if (tab.isFileBacked()) {
                if (closedFileDrafts.contains(
                        fileKey(tab.getParentTreeUri(), tab.getFileName()))) {
                    continue;
                }
                int existing = indexOfFile(tab.getParentTreeUri(), tab.getFileName());
                if (existing >= 0) {
                    // The user opened the same file while the session was loading.
                    id = states.get(existing).id;
                } else {
                    id = reserveTabId(tab.getTabId());
                    EditorDocument document = new EditorDocument(workspaceId,
                            tab.getParentTreeUri(), tab.getFileName(),
                            restored.fileContent == null ? "" : restored.fileContent);
                    states.add(new TabState(id, tab.getDisplayName(), TabKind.FILE,
                            document));
                    pendingBaseVerification.add(id);
                }
            } else {
                if (closedUntitledTabs.contains(tab.getTabId())) {
                    continue;
                }
                id = reserveTabId(tab.getTabId());
                states.add(new TabState(id, tab.getDisplayName(), TabKind.UNTITLED, null));
                draftKeyToTabId.put(UNTITLED_DRAFT_PREFIX + tab.getTabId(), id);
                // Keep future "+" names clear of the restored numbering.
                bumpNextUntitled(tab.getDisplayName());
            }
            restoredSessionIds.put(tab.getTabId(), id);
            if (firstSessionTabId == null) {
                firstSessionTabId = id;
            }
        }

        int recovered = 0;
        int conflicts = 0;
        String firstRecoveredId = null;
        for (LoadedDraft loaded : drafts) {
            EditorDraft draft = loaded.draft;
            String restoredId = null;
            if (draft.isFileBacked()) {
                if (closedFileDrafts.contains(
                        fileKey(draft.getParentTreeUri(), draft.getFileName()))) {
                    continue;
                }
                if (loaded.conflictingFile) {
                    if (isFileDraftOpenDirty(draft)) {
                        // A dirty tab already holds newer work than this snapshot.
                        continue;
                    }
                    String id = nextTabId();
                    states.add(new TabState(id, recoveredName(draft.getFileName()),
                            TabKind.UNTITLED, restoreRecoveredCopy(draft)));
                    rememberRestored(id, draft);
                    conflicts++;
                    recovered++;
                    restoredId = id;
                } else {
                    int existing = indexOfFile(
                            draft.getParentTreeUri(), draft.getFileName());
                    if (existing >= 0 && states.get(existing).document != null) {
                        TabState state = states.get(existing);
                        if (!state.document.isDirty()) {
                            EditorDocument document = restoreDocument(draft);
                            states.set(existing, state.withDocument(document));
                            if (state.id.equals(selectedTabId.getValue())) {
                                selectedDocument.setValue(document);
                            }
                            rememberRestored(state.id, draft);
                            pendingBaseVerification.add(state.id);
                            recovered++;
                            restoredId = state.id;
                        }
                        // A dirty open tab already holds newer work than the snapshot.
                    } else {
                        String id = nextTabId();
                        states.add(new TabState(id, draft.getFileName(), TabKind.FILE,
                                restoreDocument(draft)));
                        rememberRestored(id, draft);
                        pendingBaseVerification.add(id);
                        recovered++;
                        restoredId = id;
                    }
                }
            } else {
                String draftTabId = untitledTabId(draft.getDraftId());
                if (!draftTabId.isEmpty() && closedUntitledTabs.contains(draftTabId)) {
                    continue;
                }
                String mappedId = draftKeyToTabId.get(draft.getDraftId());
                int mappedIndex = mappedId == null ? -1 : indexOf(mappedId);
                if (mappedIndex >= 0) {
                    TabState state = states.get(mappedIndex);
                    if (state.document == null) {
                        EditorDocument document = restoreDocument(draft);
                        states.set(mappedIndex, state.withDocument(document));
                        rememberRestored(state.id, draft);
                        if (state.id.equals(selectedTabId.getValue())) {
                            selectedDocument.setValue(document);
                        }
                        recovered++;
                        restoredId = state.id;
                    }
                    // A bound tab already holds the newer buffer.
                } else {
                    String id = reserveTabId(draftTabId);
                    states.add(new TabState(id, draft.getDisplayName(), TabKind.UNTITLED,
                            restoreDocument(draft)));
                    rememberRestored(id, draft);
                    // Keep future "+" names clear of the restored numbering.
                    bumpNextUntitled(draft.getDisplayName());
                    recovered++;
                    restoredId = id;
                }
            }
            if (firstRecoveredId == null) {
                firstRecoveredId = restoredId;
            }
        }

        if (!sessionLoad.tabs.isEmpty() || recovered > 0) {
            publish();
        }
        if (selectedTabId.getValue() == null) {
            // Prefer the tab that was selected when the app died, then newly recovered
            // work, then the first restored session tab.
            String preferred = null;
            if (sessionLoad.selectedTabId != null) {
                preferred = restoredSessionIds.get(sessionLoad.selectedTabId);
                if (preferred == null && indexOf(sessionLoad.selectedTabId) >= 0) {
                    preferred = sessionLoad.selectedTabId;
                }
            }
            if (preferred == null) {
                preferred = firstRecoveredId != null ? firstRecoveredId : firstSessionTabId;
            }
            if (preferred != null) {
                selectedTabId.setValue(preferred);
                selectedDocument.setValue(documentOf(preferred));
            }
        }
        if (recovered > 0) {
            if (conflicts > 0) {
                messageEvent.setValue(message(R.string.editor_drafts_recovered_conflicts));
            } else {
                messageEvent.setValue(message(R.string.editor_drafts_recovered, recovered));
            }
        } else if (draftsCorrupted) {
            messageEvent.setValue(message(R.string.editor_drafts_corrupted));
        }
        if (rewriteDrafts || pendingDraftSave) {
            // Rewrite once so salvaged drafts replace malformed lines and dropped
            // drafts disappear from the snapshot.
            scheduleDraftSave();
        }
        if (sessionLoad.rewrite || pendingSessionSave) {
            // Only rewrite for malformed or provably stale entries; a tab skipped because
            // its folder is transiently unavailable stays stored for the next launch.
            scheduleSessionSave();
        }
    }

    @NonNull
    private static String untitledTabId(@NonNull String draftId) {
        return draftId.startsWith(UNTITLED_DRAFT_PREFIX)
                ? draftId.substring(UNTITLED_DRAFT_PREFIX.length()) : "";
    }

    /** True when the same file is already open with newer, unsaved in-memory work. */
    private boolean isFileDraftOpenDirty(@NonNull EditorDraft draft) {
        int existing = indexOfFile(draft.getParentTreeUri(), draft.getFileName());
        return existing >= 0 && states.get(existing).document != null
                && states.get(existing).document.isDirty();
    }

    @NonNull
    private EditorDocument restoreDocument(@NonNull EditorDraft draft) {
        boolean fileBacked = draft.isFileBacked();
        String fileName = draft.getFileName().isEmpty()
                ? draft.getDisplayName() : draft.getFileName();
        EditorDocument document = new EditorDocument(
                fileBacked ? workspaceId : "",
                fileBacked ? draft.getParentTreeUri() : "",
                fileName,
                draft.getSavedContent());
        document.updateContent(draft.getContent());
        return document;
    }

    /** Rebuilds a file draft as an untitled tab so a save cannot reach the source file. */
    @NonNull
    private EditorDocument restoreRecoveredCopy(@NonNull EditorDraft draft) {
        EditorDocument document = new EditorDocument(
                "", "", draft.getFileName(), draft.getSavedContent());
        document.updateContent(draft.getContent());
        return document;
    }

    private void rememberRestored(@NonNull String tabId, @NonNull EditorDraft draft) {
        selections.put(tabId, selectionOf(draft));
        restoredSelections.put(tabId, selectionOf(draft));
        draftTouchedAt.put(tabId, draft.getUpdatedAt());
    }

    @NonNull
    private static int[] selectionOf(@NonNull EditorDraft draft) {
        return new int[]{draft.getSelectionStart(), draft.getSelectionEnd()};
    }

    private int indexOfFile(@NonNull String parentTreeUri, @NonNull String fileName) {
        for (int i = 0; i < states.size(); i++) {
            TabState state = states.get(i);
            if (state.kind == TabKind.FILE && state.document != null
                    && state.document.getParentTreeUri().equals(parentTreeUri)
                    && state.document.getFileName().equals(fileName)) {
                return i;
            }
        }
        return -1;
    }

    @NonNull
    private String nextTabId() {
        String id = "tab-" + nextId;
        while (!isTabIdFree(id)) {
            nextId++;
            id = "tab-" + nextId;
        }
        nextId++;
        return id;
    }

    /**
     * Claims every id the stored session is about to restore before drafts allocate any
     * new ones, so a draft-only tab can never take an id the session still needs.
     */
    private void reserveSessionIds(@NonNull List<RestoredSessionTab> tabs) {
        for (RestoredSessionTab restored : tabs) {
            bumpNextId(restored.tab.getTabId());
            if (!restored.tab.isFileBacked()) {
                bumpNextUntitled(restored.tab.getDisplayName());
            }
        }
    }

    /**
     * Keeps a stored tab id when it is still free, so an untitled draft keyed by that id
     * merges into the restored tab; otherwise allocates a fresh id.
     */
    @NonNull
    private String reserveTabId(@Nullable String storedId) {
        if (storedId != null && !storedId.isEmpty() && isTabIdFree(storedId)) {
            bumpNextId(storedId);
            return storedId;
        }
        return nextTabId();
    }

    private boolean isTabIdFree(@NonNull String tabId) {
        return indexOf(tabId) < 0;
    }

    /** Advances the id counter past a restored {@code tab-<n>} so new ids never collide. */
    private void bumpNextId(@NonNull String tabId) {
        int number = trailingNumber(tabId, "tab-");
        if (number > 0) {
            nextId = Math.max(nextId, number + 1);
        }
    }

    /** Advances the "+" numbering past a restored {@code untitled-<n>} name. */
    private void bumpNextUntitled(@NonNull String displayName) {
        int end = displayName.length();
        int start = end;
        while (start > 0 && Character.isDigit(displayName.charAt(start - 1))) {
            start--;
        }
        if (start == end || end - start > 6) {
            return;
        }
        nextUntitled = Math.max(nextUntitled,
                Integer.parseInt(displayName.substring(start, end)) + 1);
    }

    private static int trailingNumber(@NonNull String value, @NonNull String prefix) {
        if (!value.startsWith(prefix) || value.length() == prefix.length()) {
            return -1;
        }
        int number = 0;
        for (int i = prefix.length(); i < value.length(); i++) {
            char c = value.charAt(i);
            if (c < '0' || c > '9') {
                return -1;
            }
            number = number * 10 + (c - '0');
            if (number > 100_000) {
                return -1;
            }
        }
        return number;
    }

    @NonNull
    private static String fileKey(@NonNull String parentTreeUri, @NonNull String fileName) {
        return parentTreeUri + "\n" + fileName;
    }

    /**
     * Coalesces rapid edits into one draft write; persistence never blocks typing. The
     * first edit after a quiet period is written on the next loop turn instead of waiting
     * out the debounce, so an abrupt process death loses at most the current burst.
     */
    private void scheduleDraftSave() {
        if (draftStore == null || draftsDiscarded) {
            return;
        }
        pendingDraftSave = true;
        if (!draftsLoaded || draftSaveArmed) {
            // Before load, doing nothing is essential: a snapshot now would replace
            // recoverable drafts with only the tabs created since launch.
            return;
        }
        long sinceLastWrite = System.currentTimeMillis() - lastDraftWriteAt;
        long delay = sinceLastWrite >= DRAFT_SAVE_DELAY_MS
                ? 0L : DRAFT_SAVE_DELAY_MS - sinceLastWrite;
        armDraftSave(delay);
    }

    private void armDraftSave(long delayMs) {
        draftSaveArmed = true;
        if (delayMs <= 0L) {
            mainThread.post(this::runScheduledDraftSave);
        } else {
            mainThread.postDelayed(this::runScheduledDraftSave, delayMs);
        }
    }

    private void runScheduledDraftSave() {
        draftSaveArmed = false;
        if (!pendingDraftSave || draftsDiscarded || !draftsLoaded) {
            return;
        }
        pendingDraftSave = false;
        writeDraftSnapshot();
    }

    private void writeDraftSnapshot() {
        EditorDraftStore store = draftStore;
        if (store == null || draftsDiscarded || !draftsLoaded) {
            return;
        }
        List<EditorDraft> snapshot = buildDraftSnapshot();
        lastDraftWriteAt = System.currentTimeMillis();
        executor.execute(() -> {
            EditorDraftStore.SaveResult result = store.save(snapshot);
            mainThread.post(() -> reportDraftSaveResult(result));
        });
    }

    /** Retries a failed snapshot a few times; new edits arm their own normal write. */
    private void scheduleDraftRetry() {
        if (draftRetryArmed || draftsDiscarded || !draftsLoaded) {
            return;
        }
        if (draftSaveRetries >= MAX_DRAFT_SAVE_RETRIES || !hasAnyUnsavedChanges()) {
            return;
        }
        draftRetryArmed = true;
        mainThread.postDelayed(() -> {
            if (!draftRetryArmed) {
                // A later write succeeded and made this retry obsolete.
                return;
            }
            draftRetryArmed = false;
            if (draftsDiscarded || !draftsLoaded || !hasAnyUnsavedChanges()) {
                return;
            }
            if (draftSaveRetries >= MAX_DRAFT_SAVE_RETRIES) {
                return;
            }
            draftSaveRetries++;
            writeDraftSnapshot();
        }, DRAFT_RETRY_DELAY_MS);
    }

    @NonNull
    private List<EditorDraft> buildDraftSnapshot() {
        long now = System.currentTimeMillis();
        List<EditorDraft> drafts = new ArrayList<>();
        for (TabState state : states) {
            EditorDocument document = state.document;
            if (document == null || !document.isDirty()) {
                continue;
            }
            if (state.kind == TabKind.UNTITLED && document.getContent().isEmpty()) {
                // A blank untitled tab has no work worth recovering.
                continue;
            }
            int[] selection = selections.get(state.id);
            int selectionStart = selection == null ? 0 : selection[0];
            int selectionEnd = selection == null ? 0 : selection[1];
            Long touched = draftTouchedAt.get(state.id);
            drafts.add(new EditorDraft(
                    state.kind == TabKind.FILE
                            ? "file:" + fileKey(document.getParentTreeUri(),
                                    document.getFileName())
                            : "untitled:" + state.id,
                    state.kind == TabKind.FILE,
                    document.getParentTreeUri(),
                    document.getFileName(),
                    state.displayName,
                    document.getContent(),
                    document.getSavedContent(),
                    selectionStart,
                    selectionEnd,
                    touched == null ? now : touched));
        }
        return drafts;
    }

    /**
     * Coalesces session writes to the next loop turn. Structural changes are rare (open,
     * close, select, Save As), and the snapshot holds no text, so a short debounce is
     * enough to keep repeated tab switches from touching the disk on every tap.
     */
    private void scheduleSessionSave() {
        if (!restoreSession || sessionStore == null || sessionDiscarded
                || sessionWritesBlocked) {
            return;
        }
        pendingSessionSave = true;
        if (!sessionLoaded || sessionSaveArmed) {
            return;
        }
        sessionSaveArmed = true;
        mainThread.post(this::runScheduledSessionSave);
    }

    private void runScheduledSessionSave() {
        sessionSaveArmed = false;
        if (!restoreSession || !pendingSessionSave || sessionDiscarded
                || sessionWritesBlocked || !sessionLoaded) {
            return;
        }
        pendingSessionSave = false;
        writeSessionSnapshot();
    }

    private void writeSessionSnapshot() {
        EditorSessionStore store = sessionStore;
        if (!restoreSession || store == null || sessionDiscarded || sessionWritesBlocked
                || !sessionLoaded) {
            return;
        }
        EditorSession snapshot = buildSessionSnapshot();
        executor.execute(() -> store.save(snapshot));
    }

    @NonNull
    private EditorSession buildSessionSnapshot() {
        List<EditorSession.Tab> restored = new ArrayList<>(states.size());
        for (TabState state : states) {
            EditorDocument document = state.document;
            if (state.kind == TabKind.FILE) {
                if (document == null) {
                    // No storage identity yet, so there is nothing safe to reopen.
                    continue;
                }
                restored.add(new EditorSession.Tab(state.id, true,
                        document.getParentTreeUri(), document.getFileName(),
                        state.displayName));
            } else {
                restored.add(new EditorSession.Tab(state.id, false, "", "",
                        state.displayName));
            }
        }
        // Tabs skipped only because their folder was unreachable stay in the snapshot so
        // a later launch can restore them once access returns.
        for (EditorSession.Tab tab : retainedSessionTabs) {
            if (indexOf(tab.getTabId()) >= 0) {
                continue;
            }
            if (tab.isFileBacked()
                    && indexOfFile(tab.getParentTreeUri(), tab.getFileName()) >= 0) {
                continue;
            }
            restored.add(tab);
        }
        return new EditorSession(workspaceId, restored, selectedTabId.getValue());
    }

    private void reportDraftSaveResult(@NonNull EditorDraftStore.SaveResult result) {
        if (result.isFailed()) {
            if (!draftSaveFailureReported && !draftsDiscarded) {
                draftSaveFailureReported = true;
                messageEvent.setValue(message(R.string.editor_drafts_not_persisted));
            }
            scheduleDraftRetry();
            return;
        }
        draftSaveFailureReported = false;
        draftSaveRetries = 0;
        draftRetryArmed = false;
        if (result.getSkipped() > 0) {
            if (!draftLimitReported && !draftsDiscarded) {
                draftLimitReported = true;
                messageEvent.setValue(message(R.string.editor_drafts_limit_reached));
            }
        } else {
            draftLimitReported = false;
        }
    }

    @Nullable
    private EditorDocument documentOf(@NonNull String tabId) {
        int index = indexOf(tabId);
        return index < 0 ? null : states.get(index).document;
    }

    private int indexOf(@NonNull String tabId) {
        for (int i = 0; i < states.size(); i++) {
            if (states.get(i).id.equals(tabId)) {
                return i;
            }
        }
        return -1;
    }

    private void publish() {
        List<EditorTab> visible = new ArrayList<>(states.size());
        for (TabState state : states) {
            String name = state.document != null && state.document.isDirty()
                    ? state.displayName + " •"
                    : state.displayName;
            visible.add(new EditorTab(state.id, name));
        }
        tabs.setValue(Collections.unmodifiableList(visible));
    }

    @Override
    protected void onCleared() {
        EditorDraftStore store = draftStore;
        if (store != null && draftsLoaded && !draftsDiscarded) {
            // Capture the final Snapshot on the main thread, then queue the write and
            // let the executor drain it before shutting down. shutdownNow() would drop
            // the very work this call exists to preserve.
            List<EditorDraft> snapshot = buildDraftSnapshot();
            executor.execute(() -> store.save(snapshot));
        }
        EditorSessionStore sessions = sessionStore;
        if (sessions != null && sessionLoaded && !sessionDiscarded
                && !sessionWritesBlocked) {
            EditorSession snapshot = buildSessionSnapshot();
            executor.execute(() -> sessions.save(snapshot));
        }
        executor.shutdown();
    }
}

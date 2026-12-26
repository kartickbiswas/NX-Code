package com.nexbytex.nxcode.ui.editor;

import androidx.annotation.NonNull;

import java.util.Collections;
import java.util.List;

/**
 * Durable storage for unsaved editor drafts. Implementations must never overwrite
 * workspace files: a draft is a separate recovery copy that a save or an explicit discard
 * removes.
 */
public interface EditorDraftStore {

    /** Drafts read back from storage, plus whether any persisted data was damaged. */
    final class LoadResult {
        private final List<EditorDraft> drafts;
        private final boolean corrupted;

        private LoadResult(@NonNull List<EditorDraft> drafts, boolean corrupted) {
            this.drafts = drafts;
            this.corrupted = corrupted;
        }

        @NonNull
        public static LoadResult empty() {
            return new LoadResult(Collections.emptyList(), false);
        }

        @NonNull
        public static LoadResult of(@NonNull List<EditorDraft> drafts, boolean corrupted) {
            return new LoadResult(Collections.unmodifiableList(drafts), corrupted);
        }

        @NonNull
        public List<EditorDraft> getDrafts() {
            return drafts;
        }

        public boolean isCorrupted() {
            return corrupted;
        }
    }

    /** Outcome of a snapshot write; skipped drafts exceeded a configured limit. */
    final class SaveResult {
        private final int saved;
        private final int skipped;
        private final boolean failed;

        private SaveResult(int saved, int skipped, boolean failed) {
            this.saved = saved;
            this.skipped = skipped;
            this.failed = failed;
        }

        @NonNull
        public static SaveResult of(int saved, int skipped) {
            return new SaveResult(saved, skipped, false);
        }

        @NonNull
        public static SaveResult failed() {
            return new SaveResult(0, 0, true);
        }

        public int getSaved() {
            return saved;
        }

        public int getSkipped() {
            return skipped;
        }

        public boolean isFailed() {
            return failed;
        }
    }

    @NonNull
    LoadResult load();

    @NonNull
    SaveResult save(@NonNull List<EditorDraft> drafts);

    void clear();
}

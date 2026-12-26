package com.nexbytex.nxcode.ui.editor;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * Durable storage for the open-tab structure of one workspace. Implementations must be
 * safe to clear at any time: the session is a convenience, never the only copy of text.
 */
public interface EditorSessionStore {

    final class LoadResult {
        @Nullable
        private final EditorSession session;
        private final boolean corrupted;

        private LoadResult(@Nullable EditorSession session, boolean corrupted) {
            this.session = session;
            this.corrupted = corrupted;
        }

        @NonNull
        public static LoadResult empty() {
            return new LoadResult(null, false);
        }

        @NonNull
        public static LoadResult of(@Nullable EditorSession session, boolean corrupted) {
            return new LoadResult(session, corrupted);
        }

        @Nullable
        public EditorSession getSession() {
            return session;
        }

        public boolean isCorrupted() {
            return corrupted;
        }
    }

    @NonNull
    LoadResult load();

    /** Returns false when the snapshot could not be written; the previous one stays. */
    boolean save(@NonNull EditorSession session);

    void clear();
}

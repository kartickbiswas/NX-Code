package com.nexbytex.nxcode.data.explore;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/** Testable boundary between the Store UI and the local catalogue. */
public interface ExploreDataSource {

    /**
     * Builds a snapshot for the given query and category.
     *
     * @throws RuntimeException when the plugin registry or catalogue cannot be read
     */
    @NonNull
    ExploreSnapshot load(@Nullable String query, @NonNull ExploreCategory category);
}

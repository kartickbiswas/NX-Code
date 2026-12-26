package com.nexbytex.nxcode.ai.local;

import androidx.annotation.NonNull;

import java.io.File;
import java.io.FilenameFilter;

/**
 * Best-effort check for an XNNPACK compilation cache next to a model file.
 *
 * <p>LiteRT-LM writes the cache beside the model (observed file name:
 * {@code <model>_<hash>_<size>.xnnpack_cache}) when it uses the default engine
 * configuration. The naming is runtime-internal, so this probe only reports
 * whether <em>any</em> cache file exists in the model directory; it cannot
 * prove the cache matches the current model, and it is only consulted before a
 * cold load. An unreadable directory is reported as
 * {@link LocalAiRequestMetrics.CacheAtLoad#UNKNOWN} instead of guessing.</p>
 *
 * <p>Cost: one directory listing, outside the generation loop.</p>
 */
final class XnnpackCacheProbe {

    static final String SUFFIX = ".xnnpack_cache";

    private XnnpackCacheProbe() {
    }

    @NonNull
    static LocalAiRequestMetrics.CacheAtLoad probe(@NonNull File modelFile) {
        File directory = modelFile.getParentFile();
        if (directory == null) {
            return LocalAiRequestMetrics.CacheAtLoad.UNKNOWN;
        }
        FilenameFilter cacheFiles = (dir, name) -> name.endsWith(SUFFIX);
        File[] matches = directory.listFiles(cacheFiles);
        if (matches == null) {
            return LocalAiRequestMetrics.CacheAtLoad.UNKNOWN;
        }
        return matches.length > 0
                ? LocalAiRequestMetrics.CacheAtLoad.PRESENT
                : LocalAiRequestMetrics.CacheAtLoad.ABSENT;
    }
}

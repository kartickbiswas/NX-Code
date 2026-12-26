package com.nexbytex.nxcode.data.workspace;

/** Supplies the current time; injectable so tests get deterministic timestamps. */
public interface TimeSource {
    long now();
}

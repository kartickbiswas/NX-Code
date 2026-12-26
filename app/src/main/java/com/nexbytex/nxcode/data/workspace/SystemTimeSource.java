package com.nexbytex.nxcode.data.workspace;

/** Wall-clock time source used by the workspace manager. */
public final class SystemTimeSource implements TimeSource {

    @Override
    public long now() {
        return System.currentTimeMillis();
    }
}

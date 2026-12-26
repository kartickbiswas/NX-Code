package com.nexbytex.nxcode.terminal;

import androidx.annotation.NonNull;

/**
 * UI strings the terminal core needs. Kept as plain strings so the terminal core
 * stays free of Android dependencies and can be unit tested on the JVM.
 */
public final class TerminalTextProvider {

    public final String bannerTitle;
    public final String cwdLineFormat;
    public final String exitCodeFormat;
    public final String interruptedMarker;
    public final String startFailedFormat;
    public final String alreadyRunningMessage;
    public final String blockedMessageFormat;
    public final String shellStartFailedFormat;

    public TerminalTextProvider(@NonNull String bannerTitle,
                                @NonNull String cwdLineFormat,
                                @NonNull String exitCodeFormat,
                                @NonNull String interruptedMarker,
                                @NonNull String startFailedFormat,
                                @NonNull String alreadyRunningMessage,
                                @NonNull String blockedMessageFormat) {
        this(bannerTitle, cwdLineFormat, exitCodeFormat, interruptedMarker, startFailedFormat,
                alreadyRunningMessage, blockedMessageFormat, "Shell could not start: %s");
    }

    public TerminalTextProvider(@NonNull String bannerTitle,
                                @NonNull String cwdLineFormat,
                                @NonNull String exitCodeFormat,
                                @NonNull String interruptedMarker,
                                @NonNull String startFailedFormat,
                                @NonNull String alreadyRunningMessage,
                                @NonNull String blockedMessageFormat,
                                @NonNull String shellStartFailedFormat) {
        this.bannerTitle = bannerTitle;
        this.cwdLineFormat = cwdLineFormat;
        this.exitCodeFormat = exitCodeFormat;
        this.interruptedMarker = interruptedMarker;
        this.startFailedFormat = startFailedFormat;
        this.alreadyRunningMessage = alreadyRunningMessage;
        this.blockedMessageFormat = blockedMessageFormat;
        this.shellStartFailedFormat = shellStartFailedFormat;
    }
}

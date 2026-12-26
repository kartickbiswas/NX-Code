package com.termux.terminal;

/**
 * The interface for communication between the terminal session and its client. It is used to
 * send callbacks to the client when the terminal state changes or for sending other
 * back data to the client like logs.
 *
 * <p>Adapted from Termux (Apache License 2.0): the original {@code TerminalSession}-typed
 * parameters were changed to {@link Object} because this vendored copy does not include
 * Termux's JNI-backed session implementation.</p>
 */
public interface TerminalSessionClient {

    void onTextChanged(Object changedSession);

    void onTitleChanged(Object changedSession);

    void onSessionFinished(Object finishedSession);

    void onCopyTextToClipboard(Object session, String text);

    void onPasteTextFromClipboard(Object session);

    void onBell(Object session);

    void onColorsChanged(Object session);

    void onTerminalCursorStateChange(boolean state);

    Integer getTerminalCursorStyle();

    void logError(String tag, String message);

    void logWarn(String tag, String message);

    void logInfo(String tag, String message);

    void logDebug(String tag, String message);

    void logVerbose(String tag, String message);

    void logStackTraceWithMessage(String tag, String message, Exception e);

    void logStackTrace(String tag, Exception e);
}

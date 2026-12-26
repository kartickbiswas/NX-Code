package com.nexbytex.nxcode.terminal;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * Outcome of a {@link CommandRequest}: status plus captured stdout/stderr and
 * the exit code - everything the future AI Agent needs to observe a command.
 */
public final class CommandResult {

    public enum Status {
        /** Exit code 0. */
        COMPLETED,
        /** Process ran but exited non-zero (or was killed by a signal). */
        FAILED,
        /** Wall-clock timeout elapsed; the process was destroyed. */
        TIMED_OUT,
        /** The permission policy denied the command. */
        POLICY_DENIED,
        /** Empty or missing command. */
        INVALID_REQUEST,
        /** Working directory is outside the requested workspace. */
        INVALID_SCOPE,
        /** The process could not be started. */
        START_FAILED,
        /** The waiting thread was interrupted (cancellation). */
        CANCELLED
    }

    private final Status status;
    private final int exitCode;
    private final String stdout;
    private final String stderr;
    @Nullable
    private final String detail;

    private CommandResult(@NonNull Status status, int exitCode,
                          @NonNull String stdout, @NonNull String stderr,
                          @Nullable String detail) {
        this.status = status;
        this.exitCode = exitCode;
        this.stdout = stdout;
        this.stderr = stderr;
        this.detail = detail;
    }

    @NonNull
    public static CommandResult completed(int exitCode, @NonNull String stdout,
                                          @NonNull String stderr) {
        return new CommandResult(exitCode == 0 ? Status.COMPLETED : Status.FAILED,
                exitCode, stdout, stderr, null);
    }

    @NonNull
    public static CommandResult timedOut(@NonNull String stdout, @NonNull String stderr) {
        return new CommandResult(Status.TIMED_OUT, -1, stdout, stderr, null);
    }

    @NonNull
    public static CommandResult policyDenied(@NonNull String reason) {
        return new CommandResult(Status.POLICY_DENIED, -1, "", "", reason);
    }

    @NonNull
    public static CommandResult invalidRequest() {
        return new CommandResult(Status.INVALID_REQUEST, -1, "", "", null);
    }

    @NonNull
    public static CommandResult invalidScope(@NonNull String detail) {
        return new CommandResult(Status.INVALID_SCOPE, -1, "", "", detail);
    }

    @NonNull
    public static CommandResult startFailed(@NonNull String detail) {
        return new CommandResult(Status.START_FAILED, -1, "", "", detail);
    }

    @NonNull
    public static CommandResult cancelled(@NonNull String stdout, @NonNull String stderr) {
        return new CommandResult(Status.CANCELLED, -1, stdout, stderr, null);
    }

    @NonNull
    public Status getStatus() {
        return status;
    }

    public int getExitCode() {
        return exitCode;
    }

    @NonNull
    public String getStdout() {
        return stdout;
    }

    @NonNull
    public String getStderr() {
        return stderr;
    }

    /** Human-readable detail for denials/failures (never a stack trace). */
    @Nullable
    public String getDetail() {
        return detail;
    }

    public boolean isSuccess() {
        return status == Status.COMPLETED;
    }

    @Override
    public String toString() {
        return "CommandResult{status=" + status + ", exitCode=" + exitCode + '}';
    }
}

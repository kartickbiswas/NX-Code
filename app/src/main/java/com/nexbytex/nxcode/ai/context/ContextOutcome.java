package com.nexbytex.nxcode.ai.context;

/**
 * Structured per-source outcome of a context assembly. Every requested source
 * always yields exactly one segment carrying one of these outcomes, so callers
 * can show the user precisely what was shared, what was not, and why — instead
 * of guessing from missing text.
 */
public enum ContextOutcome {
    /** Content was included in full. */
    INCLUDED,
    /** Content exceeded the size limits and was safely truncated (head kept). */
    TRUNCATED,
    /** The source was available but its content was empty. */
    EMPTY,
    /** The source was not included because the total context budget ran out. */
    OMITTED,
    /** Nothing to share right now (no open file, no active selection). */
    UNAVAILABLE,
    /** The requested file no longer exists in storage. */
    MISSING,
    /** The workspace's SAF permission is missing or was revoked. */
    NO_PERMISSION,
    /** Reading the requested file failed with an unexpected I/O error. */
    UNREADABLE,
    /** The document changed after the context snapshot was taken (stale reference). */
    CHANGED,
    /** Excluded by policy before reading (sensitive file, e.g. {@code .env}). */
    EXCLUDED,
    /** The file is binary or of a type that cannot be shared as text context. */
    UNSUPPORTED,
    /** The source belongs to a different workspace than the one being served. */
    OUT_OF_SCOPE,
    /** Assembly was cancelled before this source could be read. */
    CANCELLED
}

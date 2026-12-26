package com.nexbytex.nxcode.ai;

/** Stable, structured error codes surfaced to UI and tests. */
public enum AiErrorCode {
    /** No provider with the requested id is registered. */
    PROVIDER_NOT_FOUND,
    /** The provider exists but cannot serve requests right now. */
    PROVIDER_UNAVAILABLE,
    /** The request itself is malformed (caught before reaching a provider). */
    INVALID_REQUEST,
    /** Provider configuration is missing required settings or secrets. */
    CONFIG_INVALID,
    /** The request was cancelled; not a failure. */
    CANCELLED,
    /** The provider threw, timed out, or violated its terminal-result contract. */
    EXECUTION_FAILED,
    /** No tool with the requested id is registered. */
    TOOL_NOT_FOUND,
    /** The tool exists but reports itself unavailable. */
    TOOL_UNAVAILABLE,
    /** The tool requires a permission the current policy has not granted. */
    PERMISSION_DENIED
}

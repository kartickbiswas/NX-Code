package com.nexbytex.nxcode.ai;

/** Speaker of an {@link AiMessage}. */
public enum AiRole {
    /** Instructions the host app injects before the conversation. */
    SYSTEM,
    /** Input typed by the user (or produced by a future agent step). */
    USER,
    /** Output produced by an AI provider. */
    ASSISTANT,
    /** Result of a future {@link AiTool} invocation fed back into the conversation. */
    TOOL
}

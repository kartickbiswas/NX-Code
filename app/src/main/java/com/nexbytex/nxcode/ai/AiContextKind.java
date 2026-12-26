package com.nexbytex.nxcode.ai;

/**
 * Broad origin of a future context snippet. Kept as an enum so later milestones
 * can apply per-kind policy (for example: editor context allowed, workspace
 * context requires a permission) instead of guessing from free text.
 */
public enum AiContextKind {
    /** Content originating from the open workspace (files, project metadata). */
    WORKSPACE,
    /** Content originating from the active editor (buffer, selection). */
    EDITOR,
    /** A document the user picked from device storage; not workspace-bound. */
    DOCUMENT
}

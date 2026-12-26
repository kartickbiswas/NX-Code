/**
 * Workspace-aware AI context assembly (Step 9).
 *
 * <p>Turns explicitly selected editor/workspace state into one deterministic,
 * size-bounded, secret-redacted block that the Step 7 request path can carry
 * ({@code AiRequest.getContext()}) and the Step 8 local provider folds into
 * its prompt. Pure JVM code — no Android framework dependencies.</p>
 *
 * <p>Privacy boundaries of this package:</p>
 * <ul>
 *   <li>Only explicitly passed sources are read; nothing scans a workspace.</li>
 *   <li>Workspace files are read through {@code WorkspaceStorage} only, behind
 *       a {@code checkTree} permission gate; content URIs never leave the
 *       source classes and no raw filesystem paths are used or exposed.</li>
 *   <li>Secret-shaped content is refused at the file-name layer and masked by
 *       {@link com.nexbytex.nxcode.ai.context.SecretRedactor} at the content
 *       layer; segments and results never log content.</li>
 *   <li>Nothing here sends anything anywhere — the assembled block is handed
 *       to the caller, which is local-only on-device AI today.</li>
 * </ul>
 */
package com.nexbytex.nxcode.ai.context;

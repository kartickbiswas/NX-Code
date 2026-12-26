/**
 * Narrow, read-only tools for the agent (Step 10): inspect the explicitly
 * supplied open-file snapshot, read one named workspace file, and return
 * minimal workspace metadata. All validate their arguments, declare their
 * required permissions, cap their output, refuse sensitive files, and stay
 * inside the SAF workspace boundary — no writes, no deletes, no commands, no
 * workspace scanning.
 */
package com.nexbytex.nxcode.ai.agent.tools;

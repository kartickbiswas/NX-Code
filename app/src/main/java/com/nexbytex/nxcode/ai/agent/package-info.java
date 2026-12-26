/**
 * Controlled AI agent foundation (Step 10).
 *
 * <p>{@link com.nexbytex.nxcode.ai.agent.AgentSession} orchestrates one
 * bounded provider turn per task ({@link com.nexbytex.nxcode.ai.agent.AgentState}),
 * enforces iteration/tool/context/time limits, and executes <b>user-invoked</b>
 * tools only — model text is never treated as a tool call, because no current
 * provider exposes structured tool requests (see
 * {@link com.nexbytex.nxcode.ai.agent.AgentCapabilities}). Ungranted tool
 * permissions go through an explicit user approval boundary
 * ({@link com.nexbytex.nxcode.ai.agent.AgentApprovalHandler}); without a
 * handler every approval is denied. This package is pure JVM (no Android
 * dependencies) and builds on the Step 7 AI Core contracts.</p>
 */
package com.nexbytex.nxcode.ai.agent;

/**
 * Provider-independent AI core for NX Code (Step 7 foundation).
 *
 * <h2>Architecture</h2>
 *
 * <pre>
 * AiRequest ──► AiExecutor ──worker──► AiProvider.execute(...)
 *                  │                        │ AiProviderObserver
 *                  ▼                        ▼
 *             AiRequestExecution (state machine) ──callbackExecutor──► AiStreamListener
 *                  ▲
 *                  │ cancel()
 *             AiExecution (handle)
 * </pre>
 *
 * <ul>
 *   <li><b>Contracts</b> ({@code AiRequest}, {@code AiMessage}, {@code AiResponse},
 *       {@code AiStreamEvent}, {@code AiProviderCapabilities}, {@code AiError}):
 *       provider-neutral immutable models. UI, providers and future agent code
 *       exchange only these types — no provider SDK type ever leaks out.</li>
 *   <li><b>{@link com.nexbytex.nxcode.ai.AiProviderRegistry}</b>: synchronized
 *       register / find / enumerate / unregister; duplicate ids are rejected
 *       (first wins); unavailability is reported per provider through
 *       {@link com.nexbytex.nxcode.ai.AiProvider#isAvailable()} instead of by
 *       hiding the entry.</li>
 *   <li><b>{@link com.nexbytex.nxcode.ai.AiExecutor}</b>: submission + lifecycle
 *       owner. State machine {@code IDLE → RUNNING → COMPLETED | CANCELLED |
 *       FAILED} (plus {@code IDLE → CANCELLED} for queued requests). State
 *       changes and event posts occur under one lock, guaranteeing strict event
 *       order and exactly one terminal event per request.</li>
 *   <li><b>Configuration</b> ({@code AiProviderConfig}, {@code AiSecret},
 *       {@code AiConfigValidator}): provider-neutral config; secrets live behind
 *       {@link com.nexbytex.nxcode.ai.AiSecret} whose {@code toString()} is
 *       redacted; validation reports missing key <i>names</i>, never values.</li>
 *   <li><b>Context boundary</b> ({@code AiContextSource}, {@code AiContextKind}):
 *       typed interfaces only. <b>Nothing here scans files or sends workspace
 *       content anywhere</b> — {@code getContent()} is never invoked in this
 *       milestone.</li>
 *   <li><b>Tool boundary</b> ({@code AiTool}, {@code AiToolRegistry},
 *       {@code AiToolRunner}, {@code AiToolPermissionPolicy}): minimal typed
 *       contract for future agent tools with deny-by-default permission checks.
 *       No shell execution and no arbitrary code execution exist in this
 *       milestone.</li>
 * </ul>
 *
 * <h2>Threading</h2>
 *
 * <ul>
 *   <li>{@code AiExecutor.submit(...)} may be called from any thread. Provider
 *       code runs on the worker executor (an owned single daemon thread named
 *       {@code nx-ai-worker} when none is injected; direct executor in tests).</li>
 *   <li>{@link com.nexbytex.nxcode.ai.AiStreamListener#onEvent} is always
 *       invoked through the injected callback executor — the main thread in the
 *       app, direct in tests — so listeners may touch views safely.</li>
 *   <li>Events of one request are delivered in submission order; a terminal
 *       event is delivered exactly once. The registry, tool registry, permission
 *       policy and request state machine are internally synchronized.</li>
 *   <li>{@link com.nexbytex.nxcode.ai.AiExecution#getState()},
 *       {@link com.nexbytex.nxcode.ai.AiExecution#cancel()} and the token are
 *       safe to call from any thread.</li>
 * </ul>
 *
 * <h2>Cancellation</h2>
 *
 * <p>{@code cancel()} flips the per-request {@link com.nexbytex.nxcode.ai.AiCancellationToken}
 * and, if no terminal state was reached, immediately transitions to
 * {@code CANCELLED} and emits the {@code CANCELLED} event — even for requests
 * still queued ({@code IDLE → CANCELLED}); the worker then skips the provider
 * entirely. Repeated cancellation and cancellation after completion are
 * no-ops. Provider callbacks that race a cancellation are dropped, because the
 * state check and the event post happen under the same lock. Providers should
 * poll {@code isCancelled()} to stop real work early.</p>
 *
 * <h2>Security boundaries</h2>
 *
 * <ul>
 *   <li>No secrets in plaintext storage or logs: config secrets are
 *       {@code AiSecret} (redacted {@code toString()}, explicit
 *       {@code expose()} at point of use); this milestone stores nothing
 *       persistently at all.</li>
 *   <li>{@link com.nexbytex.nxcode.ai.AiErrors#sanitize} redacts
 *       {@code Bearer ...}, {@code sk-...} and {@code key=value} secret pairs
 *       from every provider exception and message, and caps length — applied
 *       inside {@code AiError} at construction, so errors, events and logs are
 *       secret-safe by default.</li>
 *   <li>Local-first: nothing here opens a network socket, requires login, or
 *       downloads models. Future remote providers are opt-in.</li>
 *   <li>Tools run only after every declared permission is granted by the
 *       policy; denial returns {@code PERMISSION_DENIED} without invoking the
 *       tool.</li>
 * </ul>
 *
 * <h2>Plugging in a provider (future milestone)</h2>
 *
 * <ol>
 *   <li>Implement {@link com.nexbytex.nxcode.ai.AiProvider}: stable id,
 *       display name, capabilities, {@code isAvailable()}, and {@code execute}.</li>
 *   <li>In {@code execute} (called on the worker thread, may block): emit zero
 *       or more {@code onTextDelta(...)}, then report <b>exactly one</b>
 *       terminal outcome — {@code onCompleted(text, reason)} or
 *       {@code onFailed(error)} — before returning. Poll
 *       {@code cancellation.isCancelled()} and stop early when it flips.</li>
 *   <li>Construct it with an {@link com.nexbytex.nxcode.ai.AiProviderConfig};
 *       validate required settings/secrets via
 *       {@link com.nexbytex.nxcode.ai.AiConfigValidator} before registering.</li>
 *   <li>{@code registry.register(provider)} and
 *       {@code executor.submit(request, listener)}.</li>
 * </ol>
 *
 * <p>The full narrative document lives at {@code docs/architecture/ai-core.md}.</p>
 */
package com.nexbytex.nxcode.ai;

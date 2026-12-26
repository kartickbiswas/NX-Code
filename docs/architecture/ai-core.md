# AI Core

Provider-independent AI foundation (Step 7). Package: `com.nexbytex.nxcode.ai`
(top-level, alongside `editor/` and `terminal/`). Foundation only — no real
providers, no model downloads, no agent, no new UI.

## Architecture Implemented

```
AiRequest ──► AiExecutor ──worker──► AiProvider.execute(...)
                   │                       │ AiProviderObserver
                   ▼                       ▼
            AiRequestExecution ──callbackExecutor──► AiStreamListener
                   ▲
                   │ cancel()
             AiExecution (handle)
```

| Layer | Types |
|---|---|
| Contracts | `AiRole`, `AiMessage`, `AiRequest`, `AiFinishReason`, `AiResponse`, `AiRequestState`, `AiStreamEvent`, `AiStreamListener`, `AiProviderCapabilities`, `AiProvider`, `AiProviderObserver`, `AiCancellationToken`, `AiError`, `AiErrorCode`, `AiErrors` |
| Registry | `AiProviderRegistry` |
| Execution | `AiExecution`, `AiRequestExecution` (package-private), `AiExecutor` |
| Configuration | `AiProviderConfig`, `AiSecret`, `AiConfigValidator` |
| Context boundary | `AiContextSource`, `AiContextKind` |
| Tool boundary | `AiTool`, `AiToolInvocation`, `AiToolResult`, `AiToolRegistry`, `AiToolPermission`, `AiToolPermissionPolicy`, `DefaultAiToolPermissionPolicy`, `AiToolRunner` |

The existing AI **UI** (`ui/ai/*`, Phase 11) is untouched; its `AiViewModel`
`set*`/`append*` methods remain the future boundary this core will drive.

## Threading

- `AiExecutor.submit(...)` is callable from any thread.
- Provider code runs on the **worker executor**: an owned single daemon thread
  named `nx-ai-worker` when constructed with `workerExecutor = null`, or an
  injected executor (direct `Runnable::run` in unit tests, could be an app-wide
  pool later).
- Listener events are always delivered through the injected **callback
  executor** (main thread in the app, direct in tests). Listeners may touch
  views.
- Ordering guarantee per request: `STARTED → TEXT_DELTA* → COMPLETED | FAILED |
  CANCELLED`, terminal delivered exactly once. The state field and every event
  post happen under one lock in `AiRequestExecution`, so a cancellation can
  never interleave between "check running" and "post delta"; with a serial
  callback executor the posts keep their intended order.
- `AiProviderRegistry`, `AiToolRegistry`, `DefaultAiToolPermissionPolicy` are
  synchronized; `AiExecution.getState()`/`cancel()` and the token are
  thread-safe.

## Request lifecycle & states

`IDLE → RUNNING → COMPLETED | CANCELLED | FAILED`, plus `IDLE → CANCELLED` when
a queued request is cancelled before a worker starts it. Terminal states are
final.

Worker sequence: resolve provider (`PROVIDER_NOT_FOUND`) → availability check
(`PROVIDER_UNAVAILABLE`) → `IDLE → RUNNING` + `STARTED` event →
`provider.execute(...)` → detect contract violations (provider threw →
`EXECUTION_FAILED` with sanitized detail; provider returned without reporting a
terminal outcome → `EXECUTION_FAILED`). The executor normalizes the completed
`AiResponse` ids (request id + provider id) regardless of what a provider
reports.

## Cancellation

`AiExecution.cancel()`:

1. Flips the per-request `AiCancellationToken` (providers poll it to stop real
   work).
2. If not yet terminal, atomically transitions to `CANCELLED` and emits the
   single `CANCELLED` event — including from `IDLE` (queued) state, in which
   case the worker never enters the provider.
3. Subsequent provider callbacks are dropped (state check + post under the same
   lock).
4. Repeated `cancel()` and `cancel()` after completion are no-ops.

## Security boundaries

- **Secrets**: config secrets are `AiSecret` — `char[]` storage, redacted
  `toString()` (`[redacted]`), explicit `expose()` only at the point of use.
  Nothing is persisted in this milestone; a Keystore-backed store is deferred.
- **Sanitization**: `AiErrors.sanitize(...)` redacts `Bearer …`, `sk-…` and
  `key=value`/`key: value` secret pairs (`api_key`, `token`, `secret`,
  `password`, `authorization`, …) and caps length at 500 chars. It runs inside
  `AiError` at construction, so every message/detail delivered in events or
  logs is already redacted.
- **Config validation**: `AiConfigValidator` reports missing key *names* only —
  never values.
- **Context**: `AiContextSource.getContent()` is declared but **never invoked**;
  no file scanning, no workspace content leaves the app in this milestone.
- **Tools**: `AiToolRunner` checks unknown id → missing permission →
  availability *before* calling `tool.execute(...)`. `DefaultAiToolPermissionPolicy`
  denies everything until explicitly granted. No shell/code execution exists.
- **Local-first**: no network, no login, no downloads anywhere in this package.

## How a future provider plugs in

1. Implement `AiProvider` (stable id, display name, capabilities,
   `isAvailable()`).
2. In `execute(...)` (worker thread, blocking allowed): emit `onTextDelta(...)`
   as needed, then report **exactly one** terminal outcome —
   `onCompleted(text, finishReason)` or `onFailed(error)` — before returning;
   poll `cancellation.isCancelled()`.
3. Build it with `AiProviderConfig.builder()...build()` and verify required
   keys with `AiConfigValidator.validate(...)` at setup time.
4. `registry.register(provider)` → `executor.submit(request, listener)`.
5. Never place secrets in messages, errors or exceptions; rely on config
   secrets and `expose()` at call sites.

## Testing

JVM unit tests in `app/src/test/java/com/nexbytex/nxcode/ai/`:
`AiRequestTest`, `AiProviderRegistryTest`, `AiExecutorTest`, `AiErrorsTest`,
`AiProviderConfigTest`, `AiToolRunnerTest`. Tests inject direct executors for
deterministic synchronous runs, and a real single-thread worker + latches for
cancellation/concurrency.

## First concrete provider (Step 8)

Step 8 delivered the first real `AiProvider`: **`LocalAiProvider`** in
`com.nexbytex.nxcode.ai.local` (`id = "local.ondevice"`), an on-device
inference provider with no remote API, account or network access. It plugs in
exactly through the contract above and is documented in
[local-ai-provider.md](local-ai-provider.md).

## Workspace-aware context (Step 9)

Step 9 delivered the context assembly layer in
`com.nexbytex.nxcode.ai.context`, documented in
[ai-context.md](ai-context.md): concrete `AiContextSource` implementations for
the open editor file, an explicit editor selection, and a single explicitly
requested workspace file; a deterministic, size-bounded, secret-redacting
`AiContextAssembler` with structured outcomes and cancellation; and the
additive `AiRequest.getContext()` field (default `null`, all existing callers
unaffected) through which `LocalAiProvider` folds rendered context into one
leading system message.

## Controlled agent foundation (Step 10)

Step 10 delivered the agent orchestration layer in
`com.nexbytex.nxcode.ai.agent` (plus the read-only tools in
`com.nexbytex.nxcode.ai.agent.tools`), documented in
[ai-agent.md](ai-agent.md): `AgentSession` — one bounded provider turn per
task, explicit task states, per-task iteration/tool/context/time limits,
cancellation, timeout and deterministic cleanup; an explicit user-invoked tool
path over the Step 7 tool runner with deny-by-default permissions and a user
approval boundary; and honest capability reporting — no current provider
exposes structured tool requests, so model text is never treated as a tool
call. The local provider remains the default path; no UI wiring changed.

## Deferred Work

- Remote providers (opt-in network), model settings UI wiring.
- Persistent, Keystore-backed config storage and the AI settings UI wiring.
- Permission UI that drives `DefaultAiToolPermissionPolicy` /
  `AgentApprovalHandler` (the agent APIs are ready; the dialog is not).
- Model-driven tool calling, if/when a provider exposes structured tool
  requests (the orchestration boundary is ready; it will not be simulated).
- Wiring `AiExecutor` events and `AgentSession` into `ui/ai/AiViewModel`.

# Local AI Provider (Step 8)

NX Code's first concrete `AiProvider`: on-device inference with **no remote
API, no account, no network access**. Package: `com.nexbytex.nxcode.ai.local`
(sibling of `ai/`, plugged into the Step 7 AI core contracts unchanged).

Provider id: `local.ondevice` — display name "Local On-Device Model".

## Runtime Evaluation

Three candidate Android runtimes were evaluated before writing any adapter
code. Evidence comes from the published AARs themselves (downloaded, unpacked,
`javap`-inspected), the packages' POM/license files, `llvm-readelf` on the
native libraries, and the projects' official documentation.

| Criterion | LiteRT-LM 0.18.x (`com.google.ai.edge.litertlm:litertlm-android`; evaluated at 0.18.0, dependency now 0.18.1) | MediaPipe tasks-genai 0.10.x | llama.cpp community bindings (e.g. `com.github.hypotext:llama-android`) |
|---|---|---|---|
| Selected | **yes** | no | no |
| Maintenance | Google-recommended successor to tasks-genai (MediaPipe LLM Inference docs point to LiteRT-LM) | Still published, but Google steers new work to LiteRT-LM | Mostly individual maintainers; release cadence uneven |
| Model format | `.litertlm` (self-contained: weights + tokenizer + chat template) | `.task`/Gemma `.task` bundles | GGUF (rich ecosystem, many models) |
| ABIs in artifact | arm64-v8a, x86_64 (verified via AAR `jni/`) | arm64-v8a, armeabi-v7a, x86, x86_64 | arm64-v8a only (typical) |
| 16 KB page alignment | yes (verified: LOAD segments align 0x4000) | yes (verified: LOAD segments align 0x4000) | varies per build |
| minSdk of library | 24 (fits the app's 26) | 24 | commonly 28+ → **conflicts with the app's minSdk 26** |
| Streaming | `MessageCallback.onMessage` deltas | `Listener` on `GenerateResponse` | token callback |
| Cancellation | `Conversation.cancelProcess()` — real native interrupt (verified in API surface) | no first-class cancel; only future cancellation / session close | partial, binding-dependent |
| System prompt | `ConversationConfig.systemInstruction` (verified) | task options | chat-template messages |
| Java interop | fully callable from Java (verified with `javap` against 0.18.0) | yes | yes |
| License | Apache-2.0 (POM + LICENSE shipped inside the AAR) | Apache-2.0 | MIT |
| Extra JVM deps pulled in | gson 2.14.0, kotlin-reflect 2.4.0, kotlinx-coroutines-android 1.11.0 | gson (+ MediaPipe Tasks common) | (JNI-focused; small) |

**Decision: LiteRT-LM 0.18.0.** MediaPipe tasks-genai covers more ABIs, but its
options objects expose no cancellation/listener setters (failures arrive only
through `ListenableFuture`), and Google's own documentation directs new work to
LiteRT-LM. llama.cpp bindings offer the widest GGUF model catalog but the
common Android bindings require minSdk 28 or ship arm64-only binaries, which
would either break the app's minSdk 26 or fail on x86_64 emulators.

Honest trade-offs of the choice:

- `armeabi-v7a` devices have no native library → the provider reports
  `RUNTIME_UNSUPPORTED` instead of crashing (graceful degradation is tested).
- Three transitive JVM dependencies (gson, kotlin-reflect,
  kotlinx-coroutines-android) are added to the APK.
- Only `.litertlm`-format models load; GGUF is not supported in this step.

## Architecture Implemented

```
AiExecutor (Step 7, unchanged)
     │
LocalAiProvider            availability policy, integrity gate, session lock,
     │                     cancellation watchdog, error mapping, lifecycle
     ▼
LocalInferenceRuntime      small runtime-neutral adapter interface (+ nested
     │                     StreamListener, RuntimeResult)
     ▼
LiteRtLmRuntime            LiteRT-LM 0.18.0; one single-thread owner executor
     │                     owns Engine/Conversation; cancelProcess() wiring
     ▼
LocalModelStore            explicit-import file store, SHA-256 integrity,
                           atomic temp+rename replacement, StorageProbe hook
```

| Type | Role |
|---|---|
| `LocalAiProvider` | The `AiProvider`. Cheap availability checks per request, single session lock around load/generate/unload, watchdog-based cancellation, secret-safe error mapping, deterministic cleanup. |
| `LocalInferenceRuntime` | Adapter boundary. Swapping engines later means one new implementation; nothing else changes. |
| `LiteRtLmRuntime` | The only class importing `com.google.ai.edge.litertlm`. Implements the runtime's documented single-owner threading rule. |
| `LocalModelStore` | Model file lifecycle: import, verify, delete. Contains no network code at all. |
| `LocalModelDescriptor` | Validated immutable model metadata (id, file name, format, pinned size/SHA-256, memory estimate, license, source URL). |
| `LocalModelException` | Structured failure with a stable `Reason` (`MISSING`, `CORRUPT`, `INCOMPATIBLE`, `STORAGE`, `MEMORY`, `RUNTIME`); messages are static templates only. |
| `LocalAiAvailability` | Snapshot + reason: `READY`, `SHUT_DOWN`, `RUNTIME_UNSUPPORTED`, `MODEL_INCOMPATIBLE`, `MODEL_MISSING`, `INSUFFICIENT_MEMORY`; maps to `AiError(PROVIDER_UNAVAILABLE)`. |
| `LocalAiDeviceProfile` | Memory signals (low-RAM flag, available bytes); interface for tests, `ActivityManager` implementation for production. |
| `LocalAiRequestMetrics` | Step 19C immutable per-request timing snapshot (cold/warm, load/integrity, prompt prep, conversation, first token, total, chars/deltas, optional token metrics). Numbers and enums only. |
| `LocalAiMetricsSink` | Injected consumer for those records (`NOOP` by default); the provider package itself never logs. |
| `XnnpackCacheProbe` | One directory listing before a cold load, reporting cache presence/absence/unknown as a heuristic. |

Key behaviors:

- **Capabilities are honest**: streaming comes from the runtime's actual
  callback support (never hardcoded); `supportsNativeCancellation()` surfaces
  whether `cancelProcess()` can truly interrupt native generation. When it
  cannot, requests still honor cancellation cooperatively — delivery stops
  immediately, the runtime drains, and the executor reports `CANCELLED` (tested
  with a fake that ignores native cancel).
- **Cancellation path**: `execute(...)` blocks in `runtime.generate(...)` while
  a watchdog daemon thread (25 ms poll) watches the request token and forwards
  `runtime.cancel()`. After cancellation the provider returns silently (the
  executor has already reported `CANCELLED`); repeated `cancel()` is a no-op.
- **Finish reasons**: LiteRT-LM does not report output-length truncation, so
  the adapter returns `lengthLimited = false` and completions are reported as
  `STOP`. Length is never guessed.
- **Threading**: all provider entry points run on the AI worker thread;
  generation never touches the main thread (`assertNotMainThread` guard in the
  adapter as defense in depth). The LiteRT-LM adapter posts `Engine`/
  `Conversation` creation, dispatch, cancellation and closing to one
  single-thread owner executor per the library's threading rule.
- **Serialization**: a `ReentrantLock` serializes load/generate/unload (and
  shutdown), so concurrent submissions can never corrupt model state — proven
  by a concurrency test with in-flight counters.

## Model Management & Licensing

- **No bundled weights.** The APK ships zero model bytes; the store has no
  URL/download code whatsoever.
- **Explicit import only.** `LocalModelStore.importModel(descriptor, stream,
  requiredFreeBytes)` consumes a stream the caller obtained from the user.
  Step 19A supplies that caller: Settings → AI Assistant → "Import model" opens
  the Storage Access Framework document picker (`OpenDocument`, `*/*` because
  `.litertlm` has no registered MIME type), and `LocalAiModelManager` validates,
  stores and registers the file. Nothing is ever auto-downloaded or
  auto-loaded; the model loads lazily on the first request after the user
  imports it, and `unloadModel()` releases it on demand.
- **Integrity.** Descriptors pin expected size and SHA-256 (both validated at
  build time; both optional, recommended). Import verifies as it streams; every
  load re-verifies (memoized by path+size+mtime so unchanged files hash once —
  proven by digest-run counting in tests). Same-length tampering is caught.
- **Single copy, atomic replace.** One deterministic path per model
  (`rootDir/fileName`); re-import writes to a temp file, then renames — a
  failed import leaves no partial file (tested, including a broken read
  stream).
- **File names** are validated twice (descriptor build + store) against a
  strict pattern — no separators, no traversal, extension must match the
  format token.
- **Format**: `.litertlm` — LiteRT-LM's self-contained bundle (weights +
  tokenizer + chat template).
- **Licensing & acquisition** (documented, not enforced in code):
  - The *runtime* (LiteRT-LM) is Apache-2.0; see `THIRD_PARTY_NOTICES.md`.
  - *Model weights* are **never redistributed** by NX Code. Each model's
    license and source URL travel in its `LocalModelDescriptor`
    (`license`, `sourceUrl`) and remain available for a future details view;
    the Step 19A import row shows only the display name and file size. Users
    acquire models from their publishers (e.g. Meta Llama 3.2 under the Meta
    Llama 3.2 Community License, Google Gemma under the Gemma Terms of Use) and
    import the files themselves; responsibility for license acceptance stays
    with the user.

## Security, Memory & Lifecycle

- **No logging inside the provider package.** No `Log`, no stdout, no
  crash-report breadcrumbs — a test executes a full request with stdout/stderr
  captured and asserts zero bytes. Step 19C adds a *sink* seam instead: the app
  injects `Log.i("NX-AI-PERF", metrics)` in `NxCodeApplication`, which emits one
  numeric/enum line per executed request and nothing else. Native informational
  logging is clamped to ERROR (`setNativeMinLogSeverity`) so the runtime cannot
  echo prompt fragments into logcat.
- **Secret-safe inference errors.** At inference time, `LocalModelException`
  messages (static templates authored in this package) pass through verbatim;
  everything else degrades to its class name only — exception *messages* never
  surface because they could embed prompt text (tested with a prompt-bearing
  `RuntimeException`). Load-time failures may attach the cause chain because no
  prompt exists yet; all `AiError`s still pass `AiErrors.sanitize(...)`.
- **Memory gating.** Availability fails gracefully with
  `INSUFFICIENT_MEMORY` when the device reports low RAM
  (`ActivityManager.isLowRamDevice`) or free memory is below the model's
  estimate + 25 % headroom; `OutOfMemoryError` at load or during generation
  maps to structured memory errors (tested deterministically with fakes).
  Estimates are heuristics — the adapter still handles real OOM.
- **Lifecycle.** `unloadModel()` → native resources released, runtime stays
  usable (reload on next request — tested). `shutdown()` → flips availability
  to `SHUT_DOWN`, cancels in-flight work (so a blocked request unwinds and
  fails explicitly instead of hanging — tested), then unloads + closes the
  runtime exactly once; idempotent (repeat calls don't double-close — tested).
  A changed file snapshot (size/mtime) triggers automatic re-verify + reload.
- **Integrity before load**: a corrupt or swapped file can never reach the
  native loader — `requireIntegrity` runs inside the load path on the worker
  thread (hashing a large model is intentionally not a per-request cost).

## Step 19A: Chat Wiring & Model Import

The provider is now reachable from the UI. Execution path for one chat send:

```
AiAssistantFragment (send button)
     ▼
AiViewModel.submitChat          guards: blank, duplicate, disabled, model not ready
     │                          builds AiRequest from visible USER/ASSISTANT turns
     ▼
AiChatSession.send             one active request, generation token, delta buffer
     ▼
NxCodeApplication.getAiExecutor()  →  AiExecutor (worker "nx-ai-worker")
     ▼
AiRequestExecution             STARTED → TEXT_DELTA* → exactly one terminal
     ▼
LocalAiProvider → LiteRtLmRuntime → local model file (no network)
```

- **Ownership.** `NxCodeApplication` constructs the registry, the executor and
  `LocalAiModelManager` once; the manager installs a saved model descriptor at
  startup (metadata-only preferences, `nx_local_model_prefs`) and registers
  `local.ondevice` in the shared registry. `onTerminate` shuts the manager,
  executor and terminal down.
- **Request construction.** Only USER messages and non-empty assistant
  messages are forwarded; the error/generating pseudo-messages are excluded.
  No workspace, file, or editor context is attached in this step.
- **Streaming UI.** `AiChatSession` translates executor events into one
  assistant bubble that accumulates deltas; the bubble is replaced (or removed
  with `ai_empty_response` when blank) on completion. Callbacks are delivered
  outside the session lock, and events from a stale generation are dropped.
- **Cancellation.** The chat Stop button (shown only while generating) calls
  `AiViewModel.stopChat()` → `AiChatSession.cancel()` → the real
  `AiExecution.cancel()`. Partial text is kept. `onCleared()` cancels, so
  leaving the screen does not leave a request running.
- **Errors.** Missing model, unsupported runtime/device, insufficient memory,
  incompatible/missing model, provider-not-found, invalid request and generic
  runtime failures map to distinct, path-free strings. Nothing fabricates a
  successful answer: when no model is installed the UI says so and points to
  Settings.
- **Import validation.** `LocalAiModelManager.importModel` requires the
  `.litertlm` extension, a non-empty source stream, a positive stored size and
  free space with 64 MB headroom; it pins SHA-256/size, deletes a zero-byte
  result, and sanitizes hostile document names into the descriptor's id and
  file name. Re-import replaces the single installed model and shuts the old
  provider down. Failure reasons (unsupported format, empty file, read failure,
  storage, corrupt, unavailable) surface as fixed strings; document names are
  never echoed in errors.

## Step 19C: Local AI Performance Instrumentation

Goal: make slow generation diagnosable without changing model behavior. Every
measurement is numeric or an enum; prompts, generated text, file names, model
bytes and credentials never enter a record. There is no polling and no logging
inside the generation loop — one record is emitted per executed request, after
the session lock is released.

### Timing points

| Field | Starts | Ends | Cold only? |
|---|---|---|---|
| `integrityMs` | SHA-256/size re-verification | verification returns (success or failure) | yes |
| `loadMs` | `runtime.load(...)` entry | engine initialized (or load failed) | yes |
| `promptPrepMs` | provider context folding | runtime message conversion finishes | no |
| `conversationMs` | `createConversation` dispatch | conversation created | no |
| `firstCallbackMs` | request execution start | first runtime callback of any kind, including channel-only messages (Step 19D) | no |
| `channelMsgs` | — | callbacks carrying channel content such as hidden reasoning (Step 19D) | no |
| `convTokens` | — | `Conversation.getTokenCount()` after completion: input + everything generated, including non-visible channels (Step 19D) | no |
| `firstTokenMs` | request execution start | first **non-empty** delta delivered to the observer | no |
| `totalMs` | request execution start | terminal outcome (completion, failure, or cancellation drain) | no |
| `chars` / `deltas` | — | output actually delivered | no |
| `tokens` / `tokensPerSecond` | — | `BenchmarkInfo.getLastDecodeTokenCount()` / `getLastDecodeTokensPerSecond()`, read after `onDone` and before conversation close | no |

- "Request execution start" is taken after the session lock is acquired;
  queueing behind another request is not counted as loading or generation.
- `firstTokenMs` is set only by a non-empty delta callback. A request that
  loads, waits, returns empty text, fails before any text, or is cancelled
  before the first delta reports `-1` — loading/waiting can never be
  misreported as output (tested).
- Token counts are never estimated: runtimes/fakes without benchmark data
  yield `null`, and a zero decode count is treated as unavailable.
- `promptPrepMs` sums the provider's context-fold time and the runtime's
  message-conversion time when both are known; an unknown half contributes
  nothing rather than a guess.

### Cold vs warm and the XNNPACK cache

`Mode.COLD` means the request began without a loaded engine for the current
file snapshot (path + size + mtime); `Mode.WARM` means it reused the loaded
engine. Immediately before a cold load, **one** directory listing records
`CacheAtLoad.PRESENT/ABSENT/UNKNOWN` for `*.xnnpack_cache` beside the model file
(observed on device: `<model>_<hash>_<size>.xnnpack_cache`, written by
LiteRT-LM's default engine configuration). This is a presence heuristic only:
the cache name is runtime-internal, so a present file is not proof the engine
will reuse it, and warm requests report `NOT_PROBED`.

### Thinking configuration

The installed LiteRT-LM 0.18.1 `ConversationConfig` constructor's 11th
parameter is a nullable `ThinkingConfig(enableThinking, thinkingTokenBudget)`
(`javap`-verified, including `ThinkingConfig(boolean)` and `ThinkingConfig()`
defaults). NX Code passes `null`, which keeps the model's chat-template default
(Qwen3-family templates default to thinking on). The API therefore does expose
the option; this step deliberately does not change thinking behavior, and the
finding is recorded in `LiteRtLmRuntime` as a comment.

### Sink wiring

`LocalAiProvider` hands one immutable `LocalAiRequestMetrics` to an injected
`LocalAiMetricsSink` (default `NOOP`); `LocalAiModelManager` forwards the sink
to every provider it installs. `NxCodeApplication` supplies
`Log.i("NX-AI-PERF", metrics.toString())`, producing exactly one line per
executed request. The provider package still contains no logging calls, and a
throwing sink cannot affect inference (tested).

### Honest limits

- Timings describe phases on the AI worker thread; they exclude executor
  queueing and UI frame time.
- `BenchmarkInfo` counters are only as reliable as the runtime's report; they
  are read once after completion and never derived from character counts.
- The records have only been exercised through fakes; no device baseline could
  be captured in this step (no tablet attached).

## Step 19D: Diagnosing First-Token Latency

Observed cold request (TB330FU, Qwen3-0.6B, cache present): integrity 1,351 ms,
load 3,731 ms, conversation 16 ms, **first non-empty delta 112,137 ms** of a
119,796 ms request, 42 characters in 13 deltas, token metrics unavailable.

### What could not be distinguished

Step 19C measured request start → first *visible* delta and request start →
total. That leaves three candidates indistinguishable: a long native
warm-up/prefill, hidden decoding, or callback delivery delay. The planned
benchmark counters were inert: `ExperimentalFlags.enableBenchmark` defaults to
`false` and `Engine` passes it to native initialization (javap-verified), so
`BenchmarkInfo` reported no usable decode counters on device. Enabling that
experimental flag was deliberately rejected as a behavior-affecting change.

### Evidence gathered (no behavior change)

- `ConversationConfig`'s 11th parameter is the nullable thinking config
  (javap-verified field order). NX Code passes `null`, which preserves the
  model's chat-template default.
- `ThinkingConfig`'s own defaults are `enableThinking=true` and
  `thinkingTokenBudget=-1` (javap-verified synthetic constructor), for callers
  that construct one without arguments.
- The Qwen3-0.6B model card states thinking mode is enabled by default in the
  chat template (`enable_thinking` defaults to `True`), so `null` means the
  installed model reasons before answering.
- LiteRT-LM's public documentation states thinking tokens are exposed in
  `channels['thought']`. `MessageCallback` fires for messages carrying
  `content` **or** `channels` (javap-verified), while the adapter renders only
  `Content.Text` parts — so hidden reasoning is neither displayed nor previously
  counted, and an empty-text callback was indistinguishable from no callback.

### Diagnostic additions (numeric only)

- `firstCallbackMs` — first callback of any kind (a channel-only message still
  locates native startup). Comparing it with `firstTokenMs` separates
  warm-up/prefill from visible output.
- `channelMsgs` — callbacks carrying channel content. A non-zero count means
  the runtime was producing non-visible output during the wait.
- `convTokens` — `Conversation.getTokenCount()` read after completion (stable
  API, no experimental opt-in). It counts input plus everything generated,
  including channels; a value far above prompt + visible answer indicates
  hidden generation. Reported `-1` when unavailable.

Interpretation: `firstCallbackMs` close to `firstTokenMs` with no channel
messages points at native startup/prefill; an early `firstCallbackMs` plus
non-zero `channelMsgs` and/or a large `convTokens` points at hidden
channel decoding. These are observations, not assumptions — the cold/warm
device comparison below records which one the device actually exhibits.

No model, cache, prompt, generation-limit, thinking or dependency change is
made; callback text is never logged.

### Observed cold/warm comparison (TB330FU)

Two "Say Hi" prompts in one app process, same model file, cache present, no
data cleared:

| Field | Cold | Warm |
|---|---|---|
| `integrityMs` | 1,367 | — |
| `loadMs` | 2,742 | — |
| `promptPrepMs` | 0 | 0 |
| `conversationMs` | 25 | 98 |
| `firstCallbackMs` | 12,423 | 10,284 |
| `channelMsgs` | 149 | 147 |
| `convTokens` | 176 | 197 |
| `firstTokenMs` | 111,894 | 104,193 |
| `totalMs` | 119,656 | 111,284 |
| chars / deltas | 42 / 13 | 36 / 12 |

Conclusion: the wait is **hidden reasoning decoding**, not startup. The
first runtime callback arrives after ~10–12 s (native load/prefill), then
~150 channel-only messages stream while no visible text exists; the first
visible delta lands only ~92 s later at ~1.6 channel messages per second,
which is also roughly one token per second as suggested by `convTokens`.
Warm mode removes only ~3 s of integrity/load out of ~110 s. `promptPrepMs`
and `conversationMs` rule out prompt assembly, history size (two-message
request) and dispatcher/executor delay; the early `firstCallbackMs` rules out
callback-delivery delay. The XNNPACK cache being present does not change
this because the time is spent in autoregressive decode, not graph setup.

Caveat: `channelMsgs` counts callbacks, not tokens, and `convTokens` is read
once after completion (input + thinking + answer); the two are consistent
with one token per channel callback but the runtime does not expose a
per-phase token breakdown with benchmarking disabled.

## Step 19E: Thinking A/B Test (experiment build only)

Goal: measure whether disabling Qwen3 thinking reduces first-visible-text
latency, without changing the shipped default.

### API evidence (LiteRT-LM 0.18.1, local AAR)

- `ThinkingConfig` (javap): `ThinkingConfig(boolean enableThinking,
  int thinkingTokenBudget)`, plus `@JvmOverloads` overloads
  `ThinkingConfig(boolean)` and `ThinkingConfig()`. The single-argument form
  keeps the default budget of `-1`; the no-argument form keeps
  `enableThinking=true`. `ThinkingConfig` carries no `@ExperimentalApi`; only
  `@JvmOverloads` is present.
- `ConversationConfig`'s 14-argument constructor takes a nullable
  `ThinkingConfig` as its 11th parameter; every `sendMessage`/
  `sendMessageAsync` overload also takes an optional per-send
  `ThinkingConfig`.
- `LiteRtLmJni.nativeCreateConversation(..., ThinkingConfig, ...)` and
  `nativeSendMessageAsync(..., ThinkingConfig, ...)` prove the value is
  marshalled to native. The arm64 JNI library contains the strings
  `enable_thinking`, `thinking_end_token_ids` and
  `ThinkingBudgetConstraint` (plus a `nativeSupportsThinking` probe), i.e.
  the runtime injects `enable_thinking` into the chat template rather than
  ignoring the flag. Qwen3 templates define that variable (model card:
  `enable_thinking` defaults to `True`), and the device run below confirms it
  takes effect (`channelMsgs` drops to zero).

### Experiment patch (not in the repository)

The experiment build is an isolated copy of the same source with a single
file changed — `LiteRtLmRuntime.java`:

1. import `com.google.ai.edge.litertlm.ThinkingConfig`;
2. pass `new ThinkingConfig(false)` as the `ConversationConfig` thinking
   argument (was `null`);
3. pass `new ThinkingConfig(false)` as the per-send thinking argument (was
   `null`).

Everything else — model, quantization, prompt, generation limit, cache
directory, dependency version — is identical. The repository copy still
passes `null`, so the shipped default is unchanged. After the run the
control APK was reinstalled on the tablet; app data and model files were
never cleared.

### Measured results (TB330FU, same model and cache)

| Request | Mode | firstCallbackMs | channelMsgs | firstTokenMs | totalMs | chars / deltas |
|---|---|---|---|---|---|---|
| Control, "Say Hi" | COLD | 11,957 | 149 | 111,734 | 119,416 | 42 / 13 |
| Control, "Say Hi" | WARM | 10,204 | 147 | 103,494 | 110,510 | 36 / 12 |
| Control, coding prompt | WARM | 11,768 | 455 | 300,415 | 375,380 | 490 / 117 |
| Thinking off, "Say Hi" | COLD | 10,871 | 0 | 15,394 | 37,623 | 122 / 35 |
| Thinking off, "Say Hi" | WARM | 8,790 | 0 | 8,790 | 31,057 | 122 / 35 |
| Thinking off, coding prompt | WARM | 9,393 | 0 | 9,394 | 75,924 | 456 / 102 |

`convTokens` for the same rows: 176 / 197 / 638 (control) and 50 / 97 / 216
(thinking off).

Measured effect:

- First visible text: 111.7 s → 15.4 s cold (7.3x), 103.5 s → 8.8 s warm
  (11.8x); coding prompt 300.4 s → 9.4 s (32x).
- Total request: 119.4 s → 37.6 s cold, 110.5 s → 31.1 s warm; coding
  375.4 s → 75.9 s.
- `channelMsgs` is exactly zero in every thinking-off run, so the model no
  longer decodes hidden reasoning. The remaining total is visible decoding
  at roughly the same per-token speed as before (e.g. 122 chars in ~22 s
  after the first token).

### Quality observation (single example, not a broad conclusion)

Both modes rendered complete, correctly formatted answers in the chat UI.
For the coding prompt, the control answer used a `StringBuilder` loop and
returned the result; the thinking-off answer used `input.reverse()` without
a `return`, which is not valid Java. This is one example and cannot establish
a general quality difference, but it does show that disabling thinking can
degrade code correctness on this model, which is why the default was not
changed.

### Limitations

- One device, one model (Qwen3-0.6B), one short prompt and one coding prompt;
  no sampling/quality benchmark.
- `BenchmarkInfo` remains inert, so token rates are still unavailable; the
  decode rate is inferred from delta counts and wall-clock.
- The experiment patched the source in an isolated build rather than adding a
  runtime switch, so no shipped code path can select thinking off yet.
- Per-send and conversation-level flags were both set to the same value; this
  run proves the pair works, not which single flag is sufficient.

## Verification Status

Verified in this environment:

- JVM unit tests (`app/src/test/java/com/nexbytex/nxcode/ai/local/`):
  `LocalAiProviderTest`, `LocalModelStoreTest`, `LocalModelDescriptorTest` —
  registration/availability reasons, streaming order (directly and through
  `AiExecutor`), missing/corrupt/incompatible models, load/generation/OOM
  failures, cancellation (native + cooperative), shutdown-during-inference,
  repeated init/unload/reload, serialization under concurrency, cleanup counts,
  secret-safe errors, no-console-output proof, digest memoization, atomic
  replace, descriptor validation.
- Step 19A JVM tests: `LocalAiModelManagerTest` (import registers the provider
  and pins integrity, metadata persists across restarts, wrong extension and
  empty documents are rejected without leaving files, hostile names are
  sanitized, re-import replaces and shuts the old provider down, unsupported
  runtime and shutdown states), `LocalModelPreferencesTest` (round-trip, missing
  data, hand-edited metadata rejected, replace/clear) and `AiChatSessionTest`
  (accumulated streaming and single terminal event, duplicate send rejected,
  cancel keeps partial text and stops output, failure keeps partial text,
  provider returning without a terminal is reported as failure, late deltas
  ignored, next request starts clean, request carries the user message).
- Step 19C JVM tests: `LocalAiRequestMetricsTest` (numeric-only formatting,
  unmeasured defaults, token-count/rate pairing, cache probe
  present/absent/unknown) and `LocalAiProviderTest` additions (cold vs warm
  phases across repeated requests, cache present, missing callbacks never
  reported as output, failure after partial output, cancellation still emits
  one record, runtime token metrics propagation, diagnostic line privacy,
  throwing sink isolation). `AiUiStateTest` also asserts that a generating
  state carries no assistant text — the waiting row is a separate synthetic
  entry, so UI output can only come from real deltas.
- Step 19D JVM tests: `LocalAiRequestMetricsTest` (defaults for
  `firstCallbackMs`/`channelMsgs`/`convTokens`, numeric formatting, hidden
  output described numerically) and `LiteRtLmMessageTest` (a channel-only
  `Message` yields no visible text, text still renders, channels never
  suppress text), plus `LocalAiProviderTest` propagation of the new runtime
  diagnostics into one metrics record.
- Step 19D device evidence: instrumented cold/warm "Say Hi" requests on the
  TB330FU produced one `NX-AI-PERF` line each (table above). The line contains
  numbers and enums only; prompt text, generated text and model file names
  were absent.
- Step 19E A/B evidence: the experiment build (thinking forced off in an
  isolated source copy) produced the measured table above; the repository
  source and shipped default were not modified. The experiment build compiled
  successfully, which validates the `ThinkingConfig(false)` call against the
  0.18.1 AAR. The control APK was reinstalled afterwards. The control JVM
  suite, lint and `assembleDebug` reported above were run against the
  unchanged repository source (`diff -rq` parity against the isolated build
  copy).
- Full project compile (`assembleDebug`) including the LiteRT-LM dependency
  and Java-callable API usage (the published AAR was `javap`-verified
  beforehand: 14-arg `ConversationConfig`, `sendMessageAsync` overload and its
  nullability, `MessageCallback`, `Message`/`Contents` companions,
  `EngineConfig(String)`, `cancelProcess()`, close-once semantics).
- `lintDebug` (0 errors; the only Step 19A warnings are the two intentional
  `SharedPreferences.commit()` calls in `LocalModelPreferences`, chosen for
  durability) and `assembleDebug` both succeed.

**Not verified here (honest limits):**

- **Real-model generation was observed on a physical device (Steps 19B, 19D
  and 19E).** A user-imported Qwen3-0.6B `.litertlm` (344 MB, with a matching
  `.xnnpack_cache` written beside it in `files/models/`) produced completed
  responses on a TB330FU tablet (Android 13, arm64-v8a, 4 GB RAM). Steps 19D
  and 19E measured the runs in the tables above. The Stop path, thermal
  behavior and a runtime-reported token rate (`BenchmarkInfo` remains inert)
  are still unmeasured.
- `channelMsgs` is a callback count and `convTokens` a single post-run total;
  without benchmark counters the split between prefill and decode is inferred
  from wall-clock gaps, not reported by the runtime.
- Delta semantics of `MessageCallback.onMessage`: treated as incremental
  deltas (consistent with the LiteRT-LM sample app, which prints each emission
  without de-duplication). If a future runtime version emitted cumulative text,
  the provider's final-text assembly would need a compatibility review.
- Per-request `createConversation` cost is assumed acceptable for chat-style
  usage; no benchmark exists yet.
- Temperature from `AiRequest` is **not** forwarded (the adapter uses runtime
  defaults); only `maxTokens` is forwarded per send. This is a documented gap,
  not a silent one.

## Deferred Work

- Decide the thinking-mode product policy. Step 19E measured a ~7–12x
  first-token improvement with thinking off, at the cost of at least one
  observed code-quality regression, so a user-visible choice (or a
  `thinkingTokenBudget` cap) is the likely design; any such change needs its
  own measured A/B and must state the trade-off in the UI.
- Determine whether the per-send `ThinkingConfig` alone is sufficient or the
  conversation-level value is also required (Step 19E set both).
- Measure the Stop path and thermal behavior on device, and obtain a genuine
  decode token rate if a runtime release exposes one without experimental
  flags.
- Real-model verification beyond Qwen3-0.6B: importing other supported
  `.litertlm` models and confirming chat output on an arm64 device.
- Model catalog / model details UI (multiple models, editing descriptors,
  showing license/source URL), plus model deletion and size reporting in
  Settings.
- Forwarding workspace/file/editor context into chat requests, and any agent or
  tool-calling behavior (deliberately out of scope in Step 19A).
- Temperature/sampling forwarding once the sampler configuration is validated
  on device.
- Alternative runtimes (GGUF/llama.cpp) behind `LocalInferenceRuntime` if
  minSdk/ABI constraints ever allow.

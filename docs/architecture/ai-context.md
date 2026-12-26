# Workspace-Aware AI Context (Step 9)

Package: `com.nexbytex.nxcode.ai.context`
Status: implemented and covered by JVM unit tests (535-test suite green).

Step 9 turns explicitly selected editor/workspace state into one deterministic,
size-bounded, secret-redacted block that the Step 7 request path carries
(`AiRequest.getContext()`) and the Step 8 local provider folds into its prompt.
Pure JVM code — no Android framework dependencies, no tools, no commands, no
file writes.

## Context sources (explicit selection only)

All three implement the Step 7 `AiContextSource` contract plus the richer
`AssemblableContextSource`, whose `readContent()` returns a structured
`ContextReadResult` instead of a bare `null`.

| Source | Kind | Reads from | Notes |
|---|---|---|---|
| `OpenFileContextSource` | `EDITOR` | `EditorDocumentView` (implemented by `EditorDocument`) | Snapshot at construction; content re-verified at assembly — a document that changed in between is rejected as `CHANGED`, never silently shared. |
| `SelectedCodeContextSource` | `EDITOR` | `EditorSelectionView` (implemented by `EditorSurfaceView`) | Selection captured at construction. The current surface is a plain, non-selectable TextView, so production reports `UNAVAILABLE` honestly (see Limitations). |
| `WorkspaceFileContextSource` | `WORKSPACE` | `WorkspaceStorage.readFile` behind `checkTree` | One explicitly named file per source. No listing, no scanning, no traversal — the fake storage in tests throws on any unexpected call and asserts `listChildren` is never invoked. |

Sources are only ever read if explicitly passed to the assembler. Nothing
discovers files on its own.

## Assembly

`AiContextAssembler.assemble(sources[, workspaceId, cancellation])`:

- **Deterministic** — segments appear in the exact source order; identical
  inputs produce identical output (no timestamps, ids, randomness).
- **Size limits** (`AiContextLimits`, defaults: 8 000 chars per segment,
  20 000 total) — a segment over its cap keeps its head with an omission note
  (`TRUNCATED`, "omitted N trailing characters (content continues at line L)");
  when the total budget is exhausted later sources become `OMITTED` with a
  "budget exhausted" note. Nothing is dropped silently.
- **Redaction before accounting** — `SecretRedactor` runs over every byte, and
  size math uses the redacted length.
- **Workspace isolation** — with a target `workspaceId`, sources bound to a
  different workspace are excluded as `OUT_OF_SCOPE` and their content is
  never read into the result. Unscoped sources (editor buffers) are allowed.
- **Cancellation** — the token is polled before every read; once cancelled,
  remaining sources become `CANCELLED` while earlier segments are kept and
  the result is flagged `cancelled`.
- **Concurrency** — all state is local to the call; concurrent assemblies of
  the same inputs are safe and identical (tested).
- **Structured outcomes** — every requested source yields exactly one
  `ContextSegment`: `INCLUDED`, `TRUNCATED`, `EMPTY`, `OMITTED`,
  `UNAVAILABLE`, `MISSING`, `NO_PERMISSION`, `UNREADABLE`, `CHANGED`,
  `EXCLUDED`, `OUT_OF_SCOPE`, `CANCELLED`.

`AiContextRunner` provides background execution (owned daemon thread
`nx-ai-context`, or injected executors) so SAF reads never block the Android
main thread; it returns the per-call `AiCancellationToken` and delivers the
result through the callback executor.

`AiContextRenderer.render()` produces the deterministic prompt block (source
labels, included content, truncation/omission/exclusion notes — no paths, URIs
or timestamps) and `prependToMessages()` bridges it into the message pipeline.

## Privacy & permission boundaries

- **No scanning** — exactly the passed sources are read; `listChildren` is
  never called by any context code.
- **SAF scope only** — workspace files are read through
  `WorkspaceStorage`/`checkTree`; a missing or revoked permission yields
  `NO_PERMISSION` before any read. No raw filesystem paths are used or
  exposed; `content://` URIs never leave the source classes, and ids,
  descriptions, render output and `toString()` carry file names only.
- **Sensitive-file exclusion** — `SensitiveFileNames` refuses `.env*`,
  `*.pem`, `*.key`, `*.p12/pfx`, `*.jks`, `*.keystore`, `*.ppk`, `*.kdbx`,
  `*.asc/gpg`, `id_rsa` etc. **before storage is touched** (`EXCLUDED`).
- **Secret redaction** — `SecretRedactor` masks PEM blocks, AWS access keys,
  GitHub/Slack tokens, JWTs, bearer headers, and
  `password/token/secret/api_key = …` assignment values (≥ 8-char values, key
  names kept). Deterministic and count-reporting; the *what* of a redaction is
  never logged, only the flag on the segment. This is a pragmatic heuristic
  layer, not a guarantee against every secret shape.
- **No logging** — nothing in this package logs. `ContextReadResult`,
  `ContextSegment`, `AssembledAiContext` and `AiMessage` `toString()` are
  summary-only (content never appears, not even truncated).
- **No network** — the assembled block is handed to the caller; the only
  provider today is the on-device `LocalAiProvider`.
- **Stale rejection** — open-file snapshots are re-verified; changed documents
  yield `CHANGED` instead of stale content.

## AI integration (additive)

- `AiRequest.Builder.context(AssembledAiContext)` + `getContext()` —
  optional, default `null`; all pre-existing builders and callers are
  byte-for-byte unchanged (regression-tested by the full suite).
- `LocalAiProvider.execute` folds a non-null, non-empty context into **one
  leading system message** via `AiContextRenderer.prependToMessages`; with no
  context the original message list is forwarded untouched (proven by test).
- `ui/ai` still has no request-building consumer (`AiViewModel.submitChat`
  surfaces "provider unavailable"), so Step 9 delivers the context APIs and a
  tested integration boundary rather than an AI screen (per instructions).

## Minimal integration fixes (behavior-neutral)

- `EditorDocument implements EditorDocumentView` — existing getters, no
  behavior change.
- `EditorSurfaceView implements EditorSelectionView` — added read-only
  `getSelectedText()` over the platform TextView selection state; returns `""`
  when nothing is selected. Editor behavior unchanged.

## Limitations & unsupported context types

- **Selected code in production**: the editor surface is a plain
  non-selectable `TextView` (no `setTextIsSelectable`), so real user
  selections cannot exist yet; `EditorSurfaceView.getSelectedText()` returns
  `""` and the source reports `UNAVAILABLE`. The full path (capture, assembly,
  redaction, truncation, folding) is implemented and tested against fake
  selection views. Enabling actual selection in the editor is an editor
  decision deferred — it was not enabled here because it would change
  completed editor touch/scroll behavior.
- **Unsupported `AiContextKind` types**: `WORKSPACE` beyond one explicitly
  named file (e.g. whole-project or multi-file context) and any
  cursor/cross-file symbol context have no safe API path today and are
  deliberately not implemented. No new kinds were invented.
- **No context preview UI**: showing/redacting context before sending remains
  a future `ui/ai` task; nothing in Step 9 changes approved layouts.
- Redaction is heuristic; callers must still treat prompts as sensitive.

## Tests

`app/src/test/java/com/nexbytex/nxcode/ai/context/`: `AiContextAssemblerTest`
(14), `SecretRedactorTest` (10), `WorkspaceFileContextSourceTest` (10),
`AiContextRendererTest` (7), `AiContextRunnerTest` (6),
`OpenFileContextSourceTest` (6), `SelectedCodeContextSourceTest` (5), plus
`ContextTestFakes` — 58 new context tests. Integration: `AiRequestTest` +2
(context round-trip) and `LocalAiProviderTest` +2 (context folding: folded /
empty). Full suite: 535 tests, 0 failures (was 473 before Step 9).

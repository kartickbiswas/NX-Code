# AI Agent Foundation (Step 10)

Package: `com.nexbytex.nxcode.ai.agent` (+ tools in
`com.nexbytex.nxcode.ai.agent.tools`). Pure JVM, no Android dependencies,
built on the [AI Core](ai-core.md) contracts (Step 7/8/9).

The agent is a **controlled orchestrator**, not an autonomous actor: the user
submits a task, one bounded provider turn runs, and the user explicitly invokes
tools when needed. Every dangerous capability is out of scope for this
milestone (no writes, no deletes, no terminal, no code execution).

---

## 1. What the agent is (and is not)

| It does | It never does |
| --- | --- |
| Runs one bounded provider turn per task through the existing `AiExecutor`/`AiProviderRegistry` (local provider default) | Call providers directly or bypass `AiExecutor` lifecycle |
| Keeps a bounded conversation across turns | Persist anything (all state is in-memory) |
| Executes **user-invoked** read-only tools via `AiToolRunner` | Parse model text as tool calls |
| Gates ungranted tool permissions behind an explicit user decision | Auto-grant anything, ever |
| Enforces iteration/tool/context/time bounds | Retry indefinitely |

**Model-driven tool calling is reported as unsupported, not simulated.** No
current provider exposes structured tool requests (`AiStreamEvent` has no tool
kind; `AiProviderCapabilities` has no tool-calling flag).
`AgentCapabilities.isModelDrivenToolCallingSupported()` returns `false`, the
orchestration has a ready iteration boundary for a future provider that does,
and ordinary model text containing tool-call-looking syntax is delivered
verbatim as assistant text. Verified by test
(`modelTextIsNeverTreatedAsAToolCall`).

---

## 2. Orchestration

### Classes

- **`AgentSession`** — the orchestrator. Builder-configured with the existing
  `providerId`, `AiProviderRegistry`, `AiExecutor`, `AiToolRegistry`,
  `AiToolRunner`, `AiToolPermissionPolicy`, plus optional `AgentConfig`,
  `AgentApprovalHandler`, worker/callback/timer executors and context
  assembler. Owns the bounded conversation and the single active task.
- **`AgentTask`** — handle of one turn: id, state machine, cancellation token,
  iteration/tool counters, assembled context, last error. Transitions are
  validated and the terminal transition (`finish`) is atomic and exactly-once.
- **`AgentState`** — `IDLE → RUNNING → COMPLETED | CANCELLED | FAILED`.
  `WAITING_FOR_APPROVAL` is a *session overlay* shown while a user-invoked
  tool awaits a grant/deny decision (tool approval happens between turns, so
  it is not a task state). Terminal states are absorbing.
- **`AgentUpdate` / `AgentListener`** — ordered updates: `STATE_CHANGED`,
  `TEXT_DELTA`, `TOOL_RESULT`, `APPROVAL_REQUEST`. Exactly one terminal
  `STATE_CHANGED` per turn; updates stop afterwards; `toString()` prints only
  kind + task id (never text, output or errors).
- **`AgentConfig`** — validated bounds (fail fast at build time):

  | Bound | Default | Enforced where |
  | --- | --- | --- |
  | `maxIterationsPerTask` | 3 | before each provider turn |
  | `maxToolCallsPerTask` | 8 | per task, counted on every attempt |
  | `maxConversationMessages` | 24 | oldest dropped on append |
  | `maxMessageChars` | 4000 | user text + stored assistant replies |
  | `maxToolOutputChars` | 4000 | recorded tool results |
  | `taskTimeoutMs` | 120 000 | watchdog per turn |

### Task pipeline

`submitTask(text, sources, workspaceId, listener)` validates (blank text →
`FAILED INVALID_REQUEST` without calling the provider), moves to `RUNNING`
and enqueues on the session worker — the caller is never blocked. The worker:

1. bails out (`CANCELLED`) if cancelled before start;
2. assembles Step 9 context from the *explicitly supplied* sources (cancelled
   assembly → `CANCELLED`); workspace-scoped sources from another workspace
   are excluded by the assembler;
3. pre-checks the provider (`PROVIDER_NOT_FOUND` / `PROVIDER_UNAVAILABLE`
   — structured, no provider code runs);
4. enforces the iteration bound, snapshots the conversation + the capped user
   message into an `AiRequest` (context attached additively), submits through
   `AiExecutor`;
5. forwards `TEXT_DELTA`, records the assistant reply (capped), and finishes
   exactly once: `COMPLETED`, `FAILED` (sanitized provider error, or the
   static timeout message), or `CANCELLED`.

**Timeout** is deterministic: the watchdog marks the task timed out *before*
cancelling the in-flight execution, so the outcome is always
`FAILED` + "The agent task exceeded its time limit" — even though the
cancellation event races through the executor. The timeout future is
cancelled on any terminal (`clearTimeout`), and late provider work is
dropped by the exactly-once gate.

**Cancellation**: `AgentTask.cancel()` / `AgentSession.cancel()` are
idempotent, safe from any thread, and work before the worker runs, during
assembly, and mid-execution. `close()` cancels the task, resolves any pending
approval, then releases owned executors; after shutdown only terminal
`STATE_CHANGED` updates are delivered (so a cleanup-cancelled turn still
reports its final state) while all stragglers are dropped.

---

## 3. Tools and permission enforcement

Tools implement the Step 7 `AiTool` contract and run only through
`AiSession.executeTool(task, invocation, listener)` → `AiToolRunner.invoke`
(the single gateway). The check order for every call:

1. task must be `COMPLETED` (tools run between turns) → else `INVALID_REQUEST`;
2. per-task tool budget → else `INVALID_REQUEST`;
3. unknown tool id → `TOOL_NOT_FOUND`;
4. **missing permissions → approval boundary, or `PERMISSION_DENIED` —
   the tool's `execute` is never invoked** (re-checked by the runner as
   defense in depth);
5. tool unavailable → `TOOL_UNAVAILABLE`; tool threw → sanitized
   `EXECUTION_FAILED`.

Every outcome (success or failure) is delivered as a `TOOL_RESULT` update and
recorded into the bounded conversation as an `AiRole.TOOL` message, so the
next turn can use it. Model text can never trigger any of this.

### The three shipped tools (all read-only, output-capped)

| Tool id | Permission | Input contract | Behavior |
| --- | --- | --- | --- |
| `agent.inspect_open_file` | none (user-supplied snapshot) | optional `file` must equal the open file's name | Returns name/dirty/chars + content of the Step 9 `EditorDocumentView` snapshot; `TOOL_UNAVAILABLE` with no document |
| `agent.read_workspace_file` | `workspace.read` | required `file`: plain name only (no `/`, `\`, `.`/`..`, ≤255 chars), not a `SensitiveFileNames` match | `checkTree`-gated single-file read via `WorkspaceStorage`; `NO_PERMISSION` → `PERMISSION_DENIED`, `MISSING`/`ERROR` → structured failure; never lists or scans |
| `agent.workspace_info` | `workspace.read` | none | Workspace id + tree state only — no paths, no `content://` URIs, no listings |

No tool writes, deletes, executes commands, opens URIs, or scans the
workspace. Sensitive names (`.env*`, keys, keystores, …) are refused before
any storage call. Argument validation always happens before storage access.

---

## 4. Approval boundary

`AgentApprovalHandler` is the user-facing grant/deny prompt (a future
permission dialog drives it). Flow when a user-invoked tool needs ungranted
permissions:

1. the session enters the `WAITING_FOR_APPROVAL` overlay and delivers an
   `APPROVAL_REQUEST` update (`AgentApprovalRequest`: task id, tool id +
   display name, the exact missing permissions, log-safe `toString`);
2. the handler replies through `AgentApprovalDecision` — **first call wins**,
   later calls are no-ops, callable from any thread;
3. `grant()` grants *exactly the missing permissions* to the deny-by-default
   policy (on the session worker), then runs the tool through the runner;
4. `deny()`, a cancelling `cancel()`/`close()`, or a throwing handler
   resolves to a structured denial and the tool never executes.

**No handler attached ⇒ every approval is denied.** A missing UI is never
treated as consent. A second approval requested while one is pending is
rejected (`INVALID_REQUEST`) — approvals are strictly serialized.

---

## 5. Threading

- `submitTask`/`executeTool` enqueue on the session worker (owned daemon
  thread `nx-agent` by default) and never block the caller.
- Updates are delivered through the callback executor (direct by default; the
  app would inject the main thread) in order, stopping at the terminal state.
- The timeout watchdog uses a separate daemon timer (`nx-agent-timer`); both
  owned executors are released by `close()`.
- Conversation, budgets and approval state are guarded by one lock; task
  state by the task's own lock. All decisions are first-wins/atomic, so racing
  finishers (timeout vs. cancellation, double approval) are deterministic.

---

## 6. Security and privacy

- Local-first: no login, no network, no remote sending; the default provider
  is the on-device `LocalAiProvider`.
- Context is explicit-only (Step 9 assembler): nothing is discovered, listed
  or scanned; workspace-scoped sources from other workspaces are excluded.
- Nothing is logged: no prompts, model output, file contents or secrets.
  `AgentUpdate.toString()`, `AgentApprovalRequest.toString()` and all agent
  error messages are static or truncated — verified by tests.
- Errors are structured (`AiErrorCode`) and sanitized at construction
  (`AiErrors`), including provider exceptions and tool crashes.
- Model output is untrusted data: it is displayed/stored as text and can
  never become an action.
- No plugin code execution, no shell, no autonomous workspace modification.

---

## 7. Integration boundary (UI)

`ui/ai/AiViewModel` remains untouched (it has no consumer for these APIs;
wiring it would require UI redesign outside this milestone). Integration
contract for the future UI:

```java
AgentSession session = AgentSession.builder(
        LocalAiProvider.ID, providerRegistry, executor,
        toolRegistry, toolRunner, permissionPolicy)
    .approvalHandler(request -> showPermissionDialog(request, decision))
    .callbackExecutor(mainThreadExecutor)   // deliver updates on main
    .build();

AgentTask task = session.submitTask(text, contextSources, workspaceId, listener);
task.cancel();                 // or session.cancel()
session.executeTool(task, invocation, listener);
session.close();               // releases owned threads
```

Missing pieces for a full product surface: a permission dialog implementing
`AgentApprovalHandler`, a tool-invocation UI entry point, and ViewModel
plumbing. The APIs, states and updates are stable and fully tested.

---

## 8. Tests

JVM unit tests in `app/src/test/java/com/nexbytex/nxcode/ai/agent/`:
`AgentStateTest`, `AgentConfigTest`, `AgentSessionTaskTest`,
`AgentSessionToolTest`, `AgentApprovalTest`, `AgentToolsTest`, with shared
hand-rolled fakes in `AgentTestFakes` (scriptable provider, counting tools,
manual worker/scheduler for deterministic cancellation and timeout tests;
real executor/runner/registry/policy). Covered: state transitions and
invalid ones; task success/failure/cancel/timeout; iteration, tool-call,
context and history bounds; permission checks before tool execution; denied
permissions never executing tools; malformed/unsupported requests; sanitized
provider/tool errors; cancellation mid-operation; concurrent-task rejection
and cleanup; the no-model-tool-calling guarantee; and the three tools'
contracts.

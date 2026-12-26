/**
 * NX Code's first concrete AI provider: on-device inference with no remote
 * API, no account and no network access.
 *
 * <h2>Architecture</h2>
 *
 * <pre>
 * AiExecutor (Step 7, unchanged)
 *      |
 * LocalAiProvider            policy: availability, integrity, session lock,
 *      |                     cancellation watchdog, error mapping, lifecycle
 * LocalInferenceRuntime      small runtime-neutral adapter interface
 *      |
 * LiteRtLmRuntime            Google LiteRT-LM 0.18.0 (Apache-2.0)
 *   |                        single-owner executor, real cancelProcess(),
 *   |                        streaming MessageCallback
 * LocalModelStore            explicit-import file store, SHA-256 integrity,
 *                            atomic replace, no network code at all
 * </pre>
 *
 * <h2>Honesty rules encoded in this package</h2>
 *
 * <ul>
 *   <li>Streaming is reported from the runtime's actual callback support —
 *       never hardcoded.</li>
 *   <li>{@code supportsNativeCancellation()} distinguishes real native
 *       interruption from cooperative drain-and-drop.</li>
 *   <li>Inference-stage errors surface only static messages or exception
 *       class names; prompt/content/credential text never reaches logs or
 *       error details. This package performs no logging.</li>
 *   <li>Finish reasons: LiteRT-LM does not report output-length truncation,
 *       so length-limited completion is never guessed — {@code STOP} is
 *       reported instead.</li>
 * </ul>
 *
 * <h2>Model handling</h2>
 *
 * No model weights are bundled with the APK and nothing is ever
 * auto-downloaded or auto-loaded. Models arrive through explicit user import
 * ({@link com.nexbytex.nxcode.ai.local.LocalModelStore#importModel}), are
 * pinned by size/SHA-256 from the descriptor, and are verified before every
 * load. Licensing and acquisition details live in
 * {@code docs/architecture/local-ai-provider.md} and
 * {@code THIRD_PARTY_NOTICES.md}; weight files are never redistributed by
 * NX Code.
 *
 * <h2>Verification limits</h2>
 *
 * {@link com.nexbytex.nxcode.ai.local.LiteRtLmRuntime} is exercised by
 * compilation, lint and API-shape verification against the published AAR.
 * Actual on-device inference (speed, RAM, delta semantics) is not verified in
 * this environment and is documented as such — see the Step 8 report.
 *
 * @see com.nexbytex.nxcode.ai.local.LocalAiProvider
 * @see com.nexbytex.nxcode.ai.AiProvider
 */
package com.nexbytex.nxcode.ai.local;

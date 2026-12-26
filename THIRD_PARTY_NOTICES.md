# Third-Party Notices

## Termux terminal-emulator and terminal-view

Files under:

- `app/src/main/java/com/termux/terminal/`
- `app/src/main/java/com/termux/view/`
- `app/src/main/cpp/nxpty.c` (JNI layer ported from Termux's `terminal-emulator` JNI)

are derived from the [termux/termux-app](https://github.com/termux/termux-app)
project, version **0.118.1**.

Per `LICENSE.md` of that project, the terminal-emulator and terminal-view
libraries are an explicit exception to the repository's GPLv3 license and are
released under the **Apache License, Version 2.0**:

> - Terminal Emulator for Android
>   (https://github.com/jackpal/Android-Terminal-Emulator) code is used which is
>   released under Apache License 2.0. Check `terminal-view` and
>   `terminal-emulator` libraries.

Original project: https://github.com/termux/termux-app
Upstream libraries: `terminal-emulator` and `terminal-view`
License: https://www.apache.org/licenses/LICENSE-2.0

### Modifications made by NX Code

- Package names kept as `com.termux.terminal` / `com.termux.view` so the
  upstream sources remain diffable against future releases.
- `TerminalSessionClient.java`: the `TerminalSession` parameter types were
  replaced with `Object` because NX Code implements the client callback without
  vendoring Termux's `TerminalSession` (which depends on their JNI layer).
- `nxpty.c` was ported from Termux's JNI `terminal-emulator` C sources; JNI
  symbol names were renamed from `com_termux_terminal_*` to
  `Java_com_nexbytex_nxcode_terminal_pty_PtyNative_*`.
- One lint fix in `TerminalEmulator.java` (explicit locale in `String.format`).

No other functional changes were made to the vendored emulator sources.

---

## LiteRT-LM Android

Dependency:

- `com.google.ai.edge.litertlm:litertlm-android:0.18.1` (Gradle coordinate in
  `gradle/libs.versions.toml`), used by
  `app/src/main/java/com/nexbytex/nxcode/ai/local/LiteRtLmRuntime.java` as the
  on-device inference engine for the local AI provider (Step 8).

Upstream project: https://ai.google.dev/edge/litert/litert_lm
License: Apache License, Version 2.0 (the license text ships inside the
published AAR as `LICENSE`/`NOTICE`; no source modifications were made).

NX Code does **not** bundle, redistribute or download any model weights.
Models in the `.litertlm` format are acquired by the user from their
publishers and imported explicitly; each model's license terms are the
publisher's (for example the Meta Llama 3.2 Community License or the Gemma
Terms of Use) and are shown via the model descriptor's license/source fields.

Transitive dependencies of this artifact (Apache-2.0 or compatible):

- `com.google.code.gson:gson:2.14.0` (Apache-2.0)
- `org.jetbrains.kotlin:kotlin-reflect:2.4.0` (Apache-2.0)
- `org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0` (Apache-2.0)

---

Apache License text

Copyright 2026 NX Code

Licensed under the Apache License, Version 2.0 (the "License");
you may not use these files except in compliance with the License.
You may obtain a copy of the License at

    http://www.apache.org/licenses/LICENSE-2.0

Unless required by applicable law or agreed to in writing, software
distributed under the License is distributed on an "AS IS" BASIS,
WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
See the License for the specific language governing permissions and
limitations under the License.

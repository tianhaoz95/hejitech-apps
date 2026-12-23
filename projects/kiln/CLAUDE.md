# Kiln

An agent-native phone OS. There are no apps: you talk to an agent (DeepSeek Harness, `dsh`) that
uses the phone's hardware and your data through a capability broker, and builds anything you'll
want again as a **plugin**: a small web surface it writes, tests and installs with your approval.
The shell is an agent console (conversation, tool calls, approvals), not a browser; the browser
only presents what the agent made. Decisions and why: `docs/decisions.md`.

- **Phase 1** (`apps/android`): Kiln is a launcher app (default HOME) on a stock Android phone.
- **Phase 2** (`aosp/`): Kiln as the system: an AOSP product (Cuttlefish arm64) where it's a
  persistent privileged system app with pre-granted permissions, and the launcher and stock apps
  are gone. Checked on the AOSP emulator image (`scripts/aosp_emulator.sh`); a full AOSP build
  needs a Linux host (see `aosp/README.md`).

No backend (`BACKEND=none`). Version: `package.json` (the app's versionName reads it).

## Layout

```
runtime/                 dsh for android-arm64, packaged into the app
  scripts/build_runtime.sh   Termux Node (node.lock, SHA-256) → jniLibs/libnode.so + libs (sonames
                             renamed), dsh npm install for android-arm64, shims, flock addon (NDK),
                             → app assets runtime.zip + runtime.version; the on-phone model and
                             llama.cpp's server (phone-model.lock) → jniLibs/libkilnmodel.so,
                             libllama-server.so + libs; the speech model (voice-model.lock,
                             build_voice_model.sh) → jniLibs/libkilnstt-*.so (all git-ignored output)
  profile/                   the "kiln" dsh profile: ACP app, persona, providers, disabled tools
  shims/ patches/ kiln-preload.mjs   what makes dsh run on Android (see Pitfalls)
runtime/terminal.lock + scripts/build_terminal.sh   Origami Terminal's Linux: Termux's proot (+ libtalloc,
                             libandroid-shmem) as lib*.so, Alpine's aarch64 minirootfs as an asset
apps/android/            Gradle: :core (pure Kotlin/JVM, unit tests), :app (Compose) and :terminal
  core/…/acp            ACP client (JSON-RPC over stdio to dsh)
  core/…/timeline       conversation model folded from session/update
  core/…/mcp            MCP server core (initialize, tools/list, tools/call)
  core/…/caps           capabilities + risk, plugin manifest (kiln.json), Policy (who may do what)
  core/…/plugins        PluginStore: versions, test reports, approvals, rollback
  core/…/data           DataStore: the person's collections, shared by plugins with grants
  core/…/route          Router: quick lane (on-phone model) or main model (dsh)
  core/…/term           FileBundle: how files move between Origami and the terminal (a pipe)
  app/…/runtime         AgentRuntime (installs runtime.zip, spawns node+dsh, ACP session), Settings,
                        PhoneModel (llama.cpp server on the bundled model), QuickLane
  app/…/broker          Broker (policy → approval sheet → action → audit), PhoneActions, Approvals
  app/…/mcp             McpHttpServer (127.0.0.1, random port, bearer token), KilnTools
  app/…/surface         Surfaces: WebViews for plugins/presented UI, kiln.js bridge, CSP, origins
  app/…/voice           Dictation (mic → Moonshine v2 streaming small, bundled) and SpeechModel
  app/…/home            Home's fixed widgets (PhoneFacts: calendar, weather, texts, battery) and choices
  app/…/ui              the shell (Compose): HomeScreen (carousel), the conversation sheet, Edit Home,
                        SettingsScreen (Home's paper look), VoiceInput (the recorder inside the
                        ask bar and the conversation's text box)
  app/…/term            Terminal: Origami's client for Origami Terminal (binder, copy in/out)
  app/…/connectors      Connectors: the person's MCP servers (encrypted list, check, OAuth sign-in)
  app/src/main/assets   kiln.js (plugin bridge), agents.md (the agent's guide → workspace AGENTS.md)
  terminal/             Origami Terminal (com.hejitech.kiln.terminal): a second app, targetSdk 28,
                        only INTERNET; TerminalService runs commands in Alpine under proot
aosp/device/heji/kiln/   phase 2 product tree (drop into an AOSP checkout at device/heji/kiln)
scripts/                 ask.sh, test-device.mjs, aosp_prebuilt.sh, aosp_emulator.sh, grow_super.py
```

## Commands

```sh
export JAVA_HOME=/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home
runtime/scripts/build_runtime.sh                 # once, and after node.lock / dsh / profile changes (~4 min)
runtime/scripts/build_terminal.sh                # once, and after terminal.lock changes
cd apps/android && ./gradlew :core:test :app:assembleDebug :terminal:assembleDebug
adb install -r terminal/build/outputs/apk/debug/terminal-debug.apk   # first: it defines the permission
adb install -r app/build/outputs/apk/debug/app-debug.apk
node scripts/test-terminal.mjs                   # 13 checks: Alpine, apk add, copy in/out, isolation
node scripts/test-device.mjs                     # 22 checks on the attached phone, no model needed
KILN_LOCAL=qwen3:14b scripts/ask.sh --new "Build me a tea timer"   # drive the agent (Ollama on this Mac)
scripts/aosp_prebuilt.sh [debug]                 # fill aosp/…/prebuilt from a build
scripts/aosp_emulator.sh                         # phase 2 layout on the AOSP emulator + checks
```

Debug builds only: launch extras `provider`, `localModel`, `localUrl`, `model`, `newConversation`,
`prompt64` (base64; `am start` splits plain strings), and `files/debug-mcp.json` (MCP port + token).
Debug extras also take `phoneModel` (bool), `theme` (System|Light|Dark) and `connector` (`name|url`, adds one).
Debug builds: `files/debug-voice.wav` (16 kHz mono float, `say -o x.wav --data-format=LEF32@16000 "…"`,
pushed with `run-as … cp`) stands in for the microphone, played in real time; delete it to use the mic.
The main model is set in Settings: a DeepSeek API key (the person adds it; never type keys for them)
or an OpenAI-compatible endpoint. The on-phone model (LFM3 Omni 2B, bundled) is on by default and
works without either. Over USB, `adb reverse tcp:11434 tcp:11434` reaches Ollama on the Mac.

## How it fits together

- `AgentRuntime` spawns `libnode.so --use-bundled-ca --expose-internals --import kiln-preload.mjs
  dsh/lib/bin.js --profile kiln` (cwd = `files/workspace`, `DSH_HOME=files/dsh-home`) and speaks
  ACP. `session/new` passes Kiln's MCP server as an HTTP server named `kiln` with the bearer token.
- Tools: `phone_*` (one per broker action), `plugin_install/open/list/rollback/remove`, `present`,
  and `terminal_run/copy_in/copy_out/reset` when Origami Terminal is installed and Settings →
  Terminal is on (decision #30). Commands run as the terminal app's own Linux user (no permissions
  but INTERNET, no access to Origami's files); every call is in the audit log.
- **Connectors** (Settings → Connectors, decision #31): the person's own remote MCP servers. Each
  session gets the enabled ones that answer a quick check, as more HTTP servers next to `kiln`;
  dsh's MCP client names their tools `mcp__<id>__<tool>`. Origami keeps the list (Keystore-encrypted),
  refreshes tokens and signs in itself (MCP authorization: protected-resource metadata, dynamic
  client registration, PKCE, a one-off redirect listener on 127.0.0.1). Their tools don't pass the
  broker: they reach the server, not the phone. Requests naming a connector skip the quick lane.
- **Two lanes** (`core/route/Router`): quick requests go to `QuickLane`, which calls the bundled
  model (`PhoneModel`: `libllama-server.so --model libkilnmodel.so --jinja` on 127.0.0.1) with only
  the phone tools (same handlers, so same broker and approvals) and a `hand_off` tool; building
  and everything it hands off goes to dsh. dsh's own prompt is far too long for the phone's CPU
  (~90 tokens/s), hence the separate lane.
- **Policy** (`core/caps/Policy.kt`): agent → LOW runs, MEDIUM asks once per conversation, HIGH asks
  every time; plugin → only the capabilities the person approved at install, HIGH still asks every
  time. The approval sheet is drawn by Kiln above all surfaces; every call lands in the audit log
  (Activity), and medium/high use shows live as chips on Home, the conversation and every screen.
- **Home** (`ui/HomeScreen.kt`): the first screen. The phone's own widgets (`home/PhoneFacts`, read
  by Kiln, not through the broker; weather asks open-meteo.com hourly, logged as `kiln`), then
  "Made by Kiln": the last-used plugin live, the others as **glances** (`kiln.glance(…)` →
  `PluginStore.setGlance`, drawn natively, `core/plugins/Glance.kt`), a dock and the ask bar, which
  opens the conversation as a sheet. Debug extra `screen`: home|agent|plugins|activity|settings|edithome.
- **Plugins**: the agent writes `workspace/plugins/<id>/` (kiln.json + files). `plugin_install`
  snapshots a new version, runs it headless with mocked capabilities (`kilnSelfTest`, undeclared
  capability use fails), asks the person to approve its capabilities, then makes it current.
  Each plugin has its own origin `https://<id>.p.kiln.local`, a CSP, and no network except
  `kiln.fetch` through `net:<host>` grants. Presented views: `https://present.kiln.local`.
- **Voice** (`voice/Dictation.kt`, `ui/VoiceInput.kt`): the mic in Home's ask bar and in the
  conversation's text box turns that panel into the recorder (✕ · wave · timer · ✓); the words type
  themselves in as they're spoken. ✓ leaves them in the field to fix or send, ✕ drops what was just
  said. Kiln's own AudioRecord loop feeds Moonshine v2 streaming small (English, MIT) through
  Moonshine's Android library (`ai.moonshine:moonshine-voice`, only its Transcriber); nothing is
  stored or sent. No Google speech service, so it works on the phase 2 image too.

## Pitfalls

- Android can't exec from app data: node and its libraries ship as `jniLibs/arm64-v8a/lib*.so`
  with `useLegacyPackaging` (extracted). Versioned sonames are renamed (`rename-sonames.mjs`).
- dsh on Android needs: `node-addon-require-builtin` → JS shim + `--expose-internals`; the flock
  addon compiled with the NDK and its loader patched for `android`; hard links (SELinux denies)
  → `kiln-preload.mjs` copy fallback; `--use-bundled-ca` for TLS.
- Small local models wander: the profile disables bash, jobs, teams, workflow and goal tools, and
  subagents unless `KILN_SUBAGENTS=1` (Settings → Subagents on and a cloud main model, decision #29). qwen3:4b still loops on tools; use DeepSeek or a ≥14B local model for real runs.
- The debug APK is ~1.37 GB (the models); a 1.1 GB native "library" is extracted at install, so
  installs take longer. The APK's `rename-sonames` step must run before the model is copied in.
- The speech model's files ship as `libkilnstt-<name>.so` (jniLibs, like the LFM3 model) and are
  symlinked back under their own names in `files/stt/`, because the library loads a folder. Its
  catalog lists `decoder_kv_with_attention.ort` too: only for word timestamps, left out (82 MB).
- Ollama's Android build can't be used as the model server: it only finds its runner next to its
  own binary. llama.cpp's server reads the model's own chat template (`--jinja`) for tool calls.
- OnePlus refuses `pm grant`: the app asks for runtime permissions itself (AndroidPermissions).
- A bundled system app's native libraries are not extracted by the package manager: phase 2
  installs them next to the APK (`kiln.mk` PRODUCT_COPY_FILES), and node as the executable
  `/system/bin/kiln-node` (copied files are 0644: exec fails with EACCES). The runtime prefers it.
- Phase 2: llama.cpp's server is the binary module `/system/bin/kiln-llama-server`, and the model
  sits next to the APK, not in it: the system APK is built with `-PkilnSystem` (a presigned APK
  can't be stripped later), so the image carries the 1.1 GB model once.
- Phase 2 emulator: `adb remount` puts the writable /system layer in `super`'s spare space, ~300 MB
  in the stock image. The check boots a copy with super grown by 5 GiB (`scripts/grow_super.py`
  rewrites only the GPT and liblp tables; `~/.android/kiln-sysimg`, an APFS clone) and 4 GB of
  RAM. Default permissions only apply to a newly set-up user (the check creates one); stop the
  framework before replacing the APK. Local Ollama models need `num_ctx` ≥ 16K (Ollama's 4K default silently truncates).
- Origami Terminal targets Android 9 (API 28) so programs `apk add` installs can run from its data
  folder (newer targets forbid exec there). Google Play Protect blocks its first install ("built for
  an older version of Android"); More details → Install anyway is the owner's call. Updates install
  without the prompt. Install it before Origami: it defines the signature permission Origami uses.
- An isolated process (`android:isolatedProcess`) was tried first and dropped: it has no writable
  place at all and can't be handed a folder. The OnePlus kernel has no Landlock, so a filtered shell
  inside Origami could still rewrite Origami's files (decision #30).
- The Android packager stores `.gz` assets decompressed: `alpine.tar.gz` ships as `alpine.tar`.
- `scripts/ask.sh --new` without `KILN_LOCAL` switches the main model to DeepSeek; name the local
  model (`KILN_LOCAL=kiln-qwen3-14b`) to keep it.
- The quick lane's 2B model will claim it used a tool it doesn't have (it "used" DeepWiki). The
  router sends anything naming a connector, "connector" or "MCP" to the main agent.

## Releasing

`scripts/cut_release.sh kiln --dry-run`, then without `--dry-run`: bumps `package.json`, tags
`kiln-v<version>`. No store workflow yet.

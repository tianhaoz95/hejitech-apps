# Kiln

An agent-native phone OS. There are no apps: you talk to an agent (DeepSeek Harness, `dsh`) that
uses the phone's hardware and your data through a capability broker, and builds anything you'll
want again as a **plugin**: a small web surface it writes, tests and installs with your approval.
The shell is an agent console (conversation, tool calls, approvals), not a browser; the browser
only presents what the agent made. Decisions and why: `docs/decisions.md`.

- **Phase 1** (`apps/android`): Kiln is a launcher app (default HOME) on a stock Android phone.
- **One codebase, two variants** (decision #98): `os` (the image and sideloaded APKs) and `play` (the Play Store
  app: no privileged permissions, models in asset packs). Features follow `Powers` at run time: the
  default-app roles Origami holds (Home, phone, messages, assistant) and the image's grants.
- **Phase 2** (`aosp/`): Kiln as the system: an AOSP product (Cuttlefish arm64, and a GSI for real
  Treble devices) where it's a persistent privileged system app with pre-granted permissions, and
  the launcher and stock apps are gone. Checked on the AOSP emulator image
  (`scripts/aosp_emulator.sh`) and running on a Lenovo Yoga Tab 13 as a GSI over its vendor
  (decision #32, `aosp/README.md` "Real devices"); a full AOSP build needs a Linux host.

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
runtime/tts-model.lock + scripts/build_tts_model.sh   Origami's voice: Kokoro → jniLibs/libkilntts-*.so,
                             misaki's lexicons → assets/tts/lexicon.tsv (git-ignored output)
runtime/wake-model.lock + scripts/build_wake_model.sh   the wake word's models → assets/wake/, and
                             Microsoft's libonnxruntime.so → jniLibs; runtime/wake/hey_ori.onnx (ml/wake)
runtime/terminal.lock + scripts/build_terminal.sh   Origami Terminal's Linux: Termux's proot (+ libtalloc,
                             libandroid-shmem) as lib*.so, Alpine's aarch64 minirootfs as an asset
apps/android/            Gradle: :core (pure Kotlin/JVM, unit tests), :app (Compose) and :terminal
  core/…/acp            ACP client (JSON-RPC over stdio to dsh)
  core/…/timeline       conversation model folded from session/update
  core/…/mcp            MCP server core (initialize, tools/list, tools/call)
  core/…/caps           capabilities + risk, plugin manifest (kiln.json), Policy (who may do what)
  core/…/plugins        PluginStore: versions, test reports, approvals, rollback
  core/…/data           DataStore: the person's collections, shared by plugins with grants
  core/…/skills         Skills: the SKILL.md folders dsh loads, as Settings → Skills lists them (#51)
  core/…/route          Router: quick lane (on-phone model) or main model (dsh)
  core/…/sip            SipCall: Origami's own phone line (SIP over UDP, RTP, G.711, keypad tones; #93);
                        CallWorker: the call worker's prompt, streamed reply reader, end-of-turn rule (#95)
  core/…/term           FileBundle: how files move between Origami and the terminal (a pipe)
  app/…/runtime         AgentRuntime (installs runtime.zip, spawns node+dsh, ACP session), Settings,
                        PhoneModel (llama.cpp server on the bundled model), QuickLane, ModelDownload (the
                        model on first use where the build has none: the image, #150; core/…/models/PhoneModelSource)
  app/…/broker          Broker (policy → approval sheet → action → audit), PhoneActions, Approvals
  app/…/mcp             McpHttpServer (127.0.0.1, random port, bearer token), KilnTools
  app/…/surface         Surfaces: WebViews for plugins/presented UI, kiln.js bridge, CSP, origins
  app/…/runtime         also Attachments (the composer's "+": photos, files into workspace/attachments, links; ui/AttachSheet, #48)
  app/…/voice           Dictation (mic → Moonshine v2 streaming small, bundled), SpeechModel, Tidy
                        (the main model's pass over what was heard, decision #40), ReadAloud (#52;
                        core/…/voice/Spoken: a reply as it should sound), OrigamiVoice + Kokoro: the
                        system's speech engine (#59; core/…/voice/G2p: words → phonemes)
  app/…/keyboard        Origami Keyboard (#54; the image's only keyboard, #55): the input method
                        (OrigamiKeyboard), its panel (KeyboardUi; split halves on wide screens, #149), KeyboardSetup;
                        core/…/keyboard: layouts, typing rules
  app/…/wake            "Hey Ori": Wake (settings, the hand-off), WakeService (the listener), WakeModel
                        (ONNX Runtime); core/…/wake: WakeStream, WakeGate, WakePhrase (decision #44)
  app/…/lock            Lock (sources, the on-phone composer, triggers) and LockActivity (decision #38)
  core/…/lock           LockLayouts: the ranked stack's grammar, validation, fallback
  app/…/calendar        OrigamiCalendar: Origami's own local calendar in Android's calendar store, read/add/change/remove (#96);
                        core/…/calendar/EventTime: times as the agent writes them. Its view is a plugin (#97)
  app/…/clock           Alarms (alarm clocks: setAlarmClock, the ringing service and screen, Android's clock
                        intents) and Reminders (due notifications), #99; core/…/clock: the rules. Views: plugins
  app/…/passkeys        Origami's passkey provider (#104): Passkeys (Keystore), OrigamiPasskeys, PasskeyActivity;
                        core/…/passkey/WebAuthn
  app/…/browser         Origami's browser (#100): Browser (tabs the agent and the person share, WebView behind
                        open/read/act/picture), BrowserActivity (the screen, take over, hand-off);
                        assets/browser/page.js (what the agent reads, refs, the sign-in/payment guard)
  core/…/platform        Powers: what this phone lets Origami do (roles, phone line, the image's grants), #98
  app/…/platform        PhonePowers: reads Powers; the role requests
  app/…/phone           the default phone app: OrigamiInCallService, InCallActivity, DialActivity (#98)
  app/…/messages        the default messages app: Sms (Android's SMS store), receivers, MessagesActivity (#98)
                        and picture messages: Mms (#103; core/…/mms/MmsPdu reads and writes the PDUs)
  app/…/assist          the digital assistant: OrigamiAssistService (screen attached), OrigamiRecognition (#98)
  app/…/calls           SipTelecom: SIP calls as a self-managed phone account (#98)
  app/src/os, src/play  the variants: os manifest (privileged permissions, Terminal); EditionModels per variant
  phonemodel/, voicemodels/  the play variant's model asset packs (models.gradle links the jniLibs in)
  app/…/home            Home's fixed widgets (PhoneFacts: calendar, weather, texts, battery) and choices
  app/…/ui              the shell (Compose): HomeScreen (carousel), the conversation sheet (+ HistorySheet), Edit Home,
                        SettingsScreen (Home's paper look), VoiceInput (the recorder inside the
                        ask bar and the conversation's text box), ModelPicker (the model in both, #56)
  app/…/term            Terminal: Origami's client for Origami Terminal (binder, copy in/out); Shell: the person's
                        live shell on a pty, which the Terminal plugin (xterm.js) attaches to (#148)
  app/…/connectors      Connectors: the person's MCP servers (encrypted list, check, OAuth sign-in)
  app/src/main/assets   kiln.js (plugin bridge), agents.md (the agent's guide → workspace AGENTS.md),
                        kit/origami.css (the plugin kit, served at kit.kiln.local, decision #45),
                        bundled/<id>/ (plugins that come with Origami: calendar, alarms, reminders, browser, terminal (#147); installed and on Home
                        at first start, Kiln.preinstallBundled, #109)
  terminal/             Origami Terminal (com.hejitech.kiln.terminal): a second app, targetSdk 28,
                        only INTERNET; TerminalService runs commands in Alpine under proot, and
                        interactive shells on a pty (src/main/cpp/pty.c, Pty.kt; #148)
aosp/device/heji/kiln/   phase 2 product tree (drop into an AOSP checkout at device/heji/kiln)
aosp/patches/            Origami's changes to AOSP (series: project, pinned commit, patch, module)
site/                    Origami's site (#151), the Worker `origami` (origami.hejitech.workers.dev, Workers Builds on push):
                         landing, docs, web installer; `node site/build.mjs` writes the pages,
                         public/js/fold.js the folding boat; site/public/releases.json lists the Pixel builds the installer accepts
scripts/                 ask.sh, test-device.mjs, aosp_prebuilt.sh, aosp_patch.sh, aosp_emulator.sh, grow_super.py,
                         gsi_debug.sh, gsi_overlay.sh, flash_gsi.sh (Origami as a GSI on a real device)
```

## Commands

```sh
export JAVA_HOME=/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home
runtime/scripts/build_runtime.sh                 # once, and after node.lock / dsh / profile changes (~4 min)
runtime/scripts/build_terminal.sh                # once, and after terminal.lock changes
runtime/scripts/build_wake_model.sh              # once, and after wake-model.lock or a new hey_ori.onnx
ml/wake/train.sh --mac                           # train "hey Ori" on this Mac (or without --mac: the Spark)
cd apps/android && ./gradlew :core:test :app:assembleOsDebug :terminal:assembleDebug
adb install -r terminal/build/outputs/apk/debug/terminal-debug.apk   # first: it defines the permission
adb install -r app/build/outputs/apk/os/debug/app-os-debug.apk
./gradlew :app:assemblePlayDebug        # the Play variant, no models (~180 MB); :app:bundlePlayRelease with the packs
node scripts/test-terminal.mjs                   # 13 checks: Alpine, apk add, copy in/out, isolation
node scripts/test-device.mjs                     # 22 checks on the attached phone, no model needed
scripts/test-quick-lane.sh                       # 12 everyday requests on the on-phone model (declines every sheet)
KILN_LOCAL=qwen3:14b scripts/ask.sh --new "Build me a tea timer"   # drive the agent (Ollama on this Mac)
scripts/aosp_prebuilt.sh [debug]                 # fill aosp/…/prebuilt from a build
scripts/aosp_emulator.sh                         # phase 2 layout on the AOSP emulator + checks
scripts/aosp_patch.sh /mnt/dev/aosp14                   # Linux: aosp/patches → patched APKs in prebuilt/ (e.g. Quickstep)
scripts/gsi_debug.sh system.img d.img && scripts/gsi_overlay.sh d.img aosp/device/heji/kiln o.img \
  && scripts/flash_gsi.sh o.img vbmeta.img <serial>   # Linux: Origami onto a real device (wipes it)
```

Debug builds only: launch extras `provider`, `localModel`, `localUrl`, `model`, `newConversation`,
`prompt64` (base64; `am start` splits plain strings), and `files/debug-mcp.json` (MCP port + token).
Debug extras also take `phoneModel` (bool), `theme` (System|Light|Dark) and `connector` (`name|url`, adds one),
`wake` (bool: the "hey Ori" listener on/off), `wakeName` (a stand-in model's phrase, e.g. `jarvis`; `-` for Ori),
`lockPreview` (bool: the lock screen without a keyguard) and `lockCompose` (bool: order it now; log tag KilnLock).
Debug builds: `files/wake/model.onnx` replaces the "hey Ori" classifier and `files/debug-wake.wav` plays
once as the listener's microphone (both via `run-as … cp`).
Debug builds: `files/debug-call.wav` (same format) plays as the call for `phone_call_audio` (a device with
no phone line); copy it in with `run-as … cp`, then `restorecon` it, or the listener can't open it.
Debug extra `permissionDefault` (ask|auto|full, #94) sets the default permission mode (full: unattended test calls).
Debug extra `sip` (`server|user|password|caller name`, quote it for adb's shell) sets a test calling account; the
test PBX: `scripts/sip-test-pbx/run.sh <ssh-host>`, `SIP_TEST_SERVER=<ip> ./gradlew :core:test --tests '*SipLiveTest'`.
Debug builds: `files/debug-voice.wav` (16 kHz mono float, `say -o x.wav --data-format=LEF32@16000 "…"`,
pushed with `run-as … cp`) stands in for the microphone, played in real time; delete it to use the mic.
The main model is set in Settings: a DeepSeek API key (the person adds it; never type keys for them)
or an OpenAI-compatible endpoint. The on-phone model (LFM3 Omni 2B, bundled) is on by default and
works without either. Over USB, `adb reverse tcp:11434 tcp:11434` reaches Ollama on the Mac.

## How it fits together

- `AgentRuntime` spawns `libnode.so --use-bundled-ca --expose-internals --import kiln-preload.mjs
  dsh/lib/bin.js --profile kiln` (cwd = `files/workspace`, `DSH_HOME=files/dsh-home`) and speaks
  ACP. `session/new` passes Kiln's MCP server as an HTTP server named `kiln` with the bearer token.
- Tools: `phone_*` (one per broker action), `call_transcript`/`call_stop` (the call `phone_call_audio`
  started listening to, agent-only, decision #91), `call_say`/`call_keys`/`call_hang_up`/`call_continue` (a call Origami holds over SIP, `phone_call_dial`, #93; with a `goal` its fast call worker holds the conversation, #95), `plugin_install/open/list/rollback/remove/reset`, `present`,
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
- **Policy** (`core/caps/Policy.kt`): agent in Ask mode → LOW runs, MEDIUM asks once per conversation, HIGH asks
  every time (Auto review and Full access: decision #94, `broker/Permissions.kt`); plugin → only the capabilities the person approved at install, HIGH still asks every
  time. The approval sheet is drawn by Kiln above all surfaces; every call lands in the audit log
  (Activity), and medium/high use shows live as chips on Home, the conversation and every screen.
- **Home** (`ui/HomeScreen.kt`): the first screen. The phone's own widgets (`home/PhoneFacts`, read
  by Kiln, not through the broker; weather asks open-meteo.com hourly, logged as `kiln`), then
  "Made by Kiln": the last-used plugin live, the others as **glances** (`kiln.glance(…)` →
  `PluginStore.setGlance`, drawn natively, `core/plugins/Glance.kt`), a dock and the ask bar, which
  opens the conversation as a sheet. Debug extra `screen`: home|agent|plugins|activity|settings|edithome|calendar|alarms|reminders.
- **Plugins**: the agent writes `workspace/plugins/<id>/` (kiln.json + files). `plugin_install`
  snapshots a new version, runs it headless with mocked capabilities (`kilnSelfTest`, undeclared
  capability use fails), asks the person to approve its capabilities, then makes it current.
  Each plugin has its own origin `https://<id>.p.kiln.local`, a CSP, and no network except
  `kiln.fetch` through `net:<host>` grants. Presented views: `https://present.kiln.local`.
- **Voice** (`voice/Dictation.kt`, `ui/VoiceInput.kt`): the mic in Home's ask bar and in the
  conversation's text box turns that panel into the recorder (✕ · wave · timer · ✓); the words type
  themselves in as they're spoken. ✓ leaves them in the field to fix or send, ✕ drops what was just
  said. After ✓, two passes (Settings → Voice, decision #40): the whole recording again, then the
  main model's tidy. Kiln's own AudioRecord loop feeds Moonshine v2 streaming small (English, MIT) through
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
- dsh's grep/glob need ripgrep (decision #63): Termux's rg is `librg.so` (APK) or `/system/bin/kiln-rg`
  (image), passed as `KILN_RG`. A remount push of the APK alone doesn't put kiln-rg in /system/bin.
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
  It also sends anything naming an installed plugin (name or id), except opening it (decision #62).
  Right after a turn that changed a plugin, a request starting with an edit verb goes there too (#69).

- Real devices (GSI): the Android version must still support the vendor's level and kernel
  (`kernel/configs/<release>/r` for an Android 11 vendor): the Yoga Tab 13's 4.19 kernel needs
  Android ≤ 15. fuse2fs turns modes into POSIX ACLs that lock out "other" (Android then can't read
  the APK): the GSI scripts strip them. Google GSIs share blocks; unsharing needs ~30% more room.
- Photos (decision #33): the phone's dsh has no real sharp. `runtime/shims/sharp.cjs` only reads
  PNG/JPEG headers, so an image dsh would have to re-encode (EXIF, ICC profile, too big, WebP)
  fails with "could not be converted". Origami strips those itself (`core/…/media/Jpeg.kt`);
  Android's encoder always writes an ICC profile. The photo button shows only when dsh reports
  `promptCapabilities.image` (a local model: Ollama says "vision", e.g. `lfm3-omni`), then follows
  the model chosen in the picker (decisions #35, #56).
- Slash commands (decision #36) need Kiln's dsh-acp patch (`patch-acp-commands.mjs`): stock dsh-acp
  neither lists nor runs commands, and without it dsh's user questions (ask_user_question, the
  plan review) have no answerer and small models retry them for ever.
- Image defaults (decision #37) come from the Settings-provider overlay; they apply when settings
  are first created, so only after a wipe (every GSI flash wipes).
- Model picker (decisions #35, #56): dsh lists only the models its providers name, so the local provider
  gets every model the server has through `KILN_LOCAL_MODELS` (read at runtime start: a model
  pulled later shows after a restart). DeepSeek lists nothing without a key. Reasoning effort
  shows only for models whose catalog has efforts.
- Navigation (decision #42): never remove Launcher3QuickStep from an image. It draws the taskbar
  (a large screen's only nav buttons) and handles gesture navigation's swipe up; SystemUI binds it
  only as a system app. Origami's HOME filter priority keeps Origami the Home app.
  Its taskbar tutorial is patched off (#153); Launcher3's step is `launcher.taskbar_edu_tooltip_step` in its
  prefs, and `dumpsys activity service TouchInteractionService` shows `isTooltipEnabled`.
- Origami Keyboard (#54): UI Automator can't see an input method's window; test it by tapping
  positions from a screenshot. Its first-boot default is a device-protected flag (`keyboard`
  prefs): clear Origami's data, or wipe, to see it again. `adb root` on the Yoga Tab makes files
  you copy in (debug-voice.wav) root's: chown them to the app.
- Google's GSI ships no text-to-speech engine: Origami is one (#59, `OrigamiVoice`). Debug builds:
  `files/debug-tts-model.onnx` replaces its model (to time another export; log tag OrigamiVoice).
  A remount push of the APK alone keeps the old `libkilntts-*.so`: push those next to it too. The image carries Origami Terminal (#53) from `prebuilt/terminal/`:
  rebuild the prebuilt after `build_terminal.sh`, or it's left out. Its libraries land 0644 on the
  image; TerminalService copies them to its code cache to run proot.
- Google's GSI ships the emulator's setup app (`com.android.sdksetup`), which turned the lock screen
  off; it is removed (`overrides`) and Origami marks the device set up instead (decision #43).
  An unprovisioned device keeps tasks out of recents.
- Lock screen (decision #38): a phone whose screen lock is "None" has no keyguard, so LockActivity
  closes at once (use the `lockPreview` extra). Composing it on the on-phone model evicts the quick
  lane's cached prompt (one slot); the lane is re-warmed after each compose.
  A swipe up from the bottom edge is the system's Home gesture: Quickstep steals the touch and sends Home,
  which can't show over the keyguard, so Android's own lock screen came up. MainActivity sends it back to
  LockActivity (`EXTRA_UNLOCK`), which asks for the unlock itself: asked by the hidden Home, Android often ignores it.
  Test swipes at finger speed (`input swipe … 600`): the swipe counts its whole distance, once.
- Animated sheets (decision #39): springs overshoot; clamp anything that can't go negative (corners,
  padding) or the launcher crashes, and Android then asks which Home app to use.
- Voice tidy (decision #40): fence the transcript as data and turn thinking off, or a local model
  answers the request instead of correcting it. Check with `files/debug-voice.wav` and log tag
  KilnDictation; delete the file afterwards or the mic stays replaced.
- Before the first unlock (decision #46) `KilnApp.kiln` must not be touched: only `LockActivity`
  (direct-boot aware, `DirectBoot`) and `LockedBootReceiver` run then; check `KilnApp.ready`. On the
  Yoga Tab, `adb remount` pushes are lost at every reboot (the overlay doesn't persist on the GSI):
  test anything that needs a reboot on an emulator or a new image.
- System colours (decision #49): SystemUI re-makes its palette overlay when the seed setting changes,
  so Origami re-registers `origami_palette` after it (SystemLook). The public `FabricatedOverlay`
  constructor leaves the owner blank and system_server refuses it: use the hidden Builder. On the
  Yoga Tab a framework restart after a push can take ~3 min before `sys.boot_completed`.
- Plugin kit (decision #45): plugin colours are `var(--o-…)` only; `PluginStyle` fails an install
  that hard-codes one. The theme reaches live pages through `window.__kilnTheme` (Surfaces keeps
  the open WebViews); `prefers-color-scheme` in a WebView is fixed at creation, so don't rely on it.
- Wake word (decision #44): two ONNX Runtimes. Moonshine's `libonnxruntime.so` lacks the NNAPI
  symbols Microsoft's Java binding links (UnsatisfiedLinkError at OrtEnvironment): the app's own
  jniLib (build_wake_model.sh) must be Microsoft's full build of the same version. A hands-free
  request read state at first composition once and was dropped: read `enabled` through
  `rememberUpdatedState`. openWakeWord's pretrained models are CC BY-NC-SA: test only, never ship.
- Sheets (decision #57): a Compose `Dialog` window is sized inside the system bars whatever its
  flags; Settings' sheets draw at the shell's root through `SheetLayer` (`GlassSheet`). The taskbar
  is clear by the launcher overlay plus `launcher3-taskbar-clear.patch`; a clear colour alone draws black.
- MCP tool calls (decision #58): dsh gives each one 60 s and Node's HTTP client 5 minutes without
  headers. Origami's server streams `tools/call` (keep-alives every 15 s) and `patch-acp-mcp-timeout.mjs`
  gives the `kiln` server 31 minutes; an approval waits 10. A local model can end a turn after only
  thinking: AgentRuntime nudges it, up to twice, whenever the turn ends in a thought (`Timeline.endedInThought`, #64).
- Live replies (decision #60): stock dsh-acp streams nothing; `patch-acp-stream.mjs` sends `_kiln/stream`
  (AcpUpdate.Live → `AgentRuntime.live`). The live row is not part of the timeline: don't save it.
- Interactive terminal (#148): the shell's pty lives in Origami Terminal, so a new Origami needs the
  new Origami Terminal too (an old one answers OPEN with nothing: "too old"). Android hides /proc/stat,
  loadavg, uptime, version and vmstat from apps; TerminalService binds stand-ins (top needs them). xterm.js
  on Android: text that arrives without a key press (keydown 229 + input) is sent once by terminal.js, or
  xterm sends it twice; Gboard's compositions stay with xterm. Drive the live shell in tests with
  `kiln.terminal.write(...)` over WebView DevTools (adb `input text` garbles quotes and `;`).
- Terminal and Browser plugins (#147): their capabilities (`terminal`, `browser.tabs`) are `onlyFor` their own
  plugin id and never the agent's, and their actions (`OwnPluginActions`) are kept out of the agent's phone tools.
  Broker action names share one map: a new action named like an existing one (`browser.tabs` was the agent's)
  silently replaces it. An install's test run shares the plugin's origin; kiln.js keeps its storage in memory.
- Plugin WebViews (#97): CSS `vh` is 0 and height media queries see a 0 px page on full-screen
  plugins (`innerHeight` is right), and so is `height: 100%` on html/body: size with flex in the page's
  flow, or set a height from `innerHeight` (the Terminal plugin), and gate small-card rules on `data-surface`.
  A bundled plugin nobody changed is updated from a new app build at start (#110); one the agent or
  the person changed stays as it is (`plugin_reset` puts the original back).
  Cards: style with `[data-surface=card]` and send actions that need room to the full view with
  `kiln.expand('new')` (#110); `SurfaceTarget.Plugin.suffix` carries the query and hash to the page.
- Gradle's incremental packager can leave a removed 1 GB model's space inside the APK: after
  switching to `-PkilnSystem`, delete `app/build/intermediates/apk/osDebug` before building.
- Browser (#100): touch a WebView only on the main thread (tab url/title are cached from its
  callbacks). The agent's refs come from the last `browser_read`; it must read again after acting.
  Passkeys (#101) need a credential provider that allowlists Origami as a browser (Google Password
  Manager by Google's approval, or Origami's own provider, #104). Log tag KilnBrowser.
- Passkey provider (#104): the capability name is `androidx.credentials.TYPE_PUBLIC_KEY_CREDENTIAL`. Enable it on an
  emulator with `settings put secure credential_service` and `credential_service_primary` =
  `com.hejitech.kiln/com.hejitech.kiln.passkeys.OrigamiPasskeys`; debug extra `passkeyTest` (create|get) asks
  Credential Manager as a browser would. AOSP's own WebView 133 says "Not implemented" to WebAuthn. Debug builds
  turn on WebView debugging (`adb forward tcp:9229 localabstract:webview_devtools_remote_<pid>`). Log tag KilnPasskeys.
- Roles (#98): test phone and messages on an emulator with a modem (`adb emu sms send`, `adb emu gsm call`);
  `cmd role add-role-holder android.app.role.SMS com.hejitech.kiln 0` stands in for the person's choice. Use
  `RoleManager.isRoleHeld`, not `Telephony.Sms.getDefaultSmsPackage` (null right after a role change).
  A role's first holder from `KilnFrameworkOverlay` applies only when a user is first set up (a flash).
- GSI images (#107): Google's GSI declares no `android.software.credentials`, so Credential Manager doesn't run
  until the image adds it; its WebView (113) has no WebAuthn. Copy `scripts/gsi_*.sh` from the repo to the Linux
  host before each image: an old copy there left the Framework and Telecom overlays out of image 11 (no default
  phone or assistant). The tablet has no network time, and its clock goes back at every reboot.
  Sync a new device tree onto the host's copy of the last one without `--delete`: the host's `prebuilt/` holds
  the patched `Launcher3QuickStep.apk` (`aosp_patch.sh`, not in the repo), and an image without it has a black taskbar.
- The image has no on-phone model (#150): it downloads on first use (log tag KilnModelDownload) into
  `files/models/`. To test that path on a phone or emulator, build the os APK with `-PkilnSystem` (no model
  inside; delete `app/build/intermediates/apk/osDebug` first, see above) and send a request.
- Images carry the release build (#145): `scripts/aosp_prebuilt.sh` without `debug`, so the debug launch
  extras (provider, localModel, screen, …) do nothing on the tablet; set the model in Settings → Main
  model. Use `aosp_prebuilt.sh debug` for an image that needs them. Its `Kiln.dm` (the baseline profile)
  comes from AGP's intermediates: build the release prebuilt before an image, not just the APK.
- MMS (#103): the emulator can't deliver a WAP push and its carrier config has MMS off (result 7):
  `cmd phone cc set-value -p enabledMMS true` as root, force-stop `com.android.mms.service`, then the
  debug extra `mmsNotify` (base64 notification PDU) and `files/debug-mmsc.txt` (a test MMS centre for sends).
  Log tag KilnMms.

## Releasing

`scripts/cut_release.sh kiln --dry-run`, then without `--dry-run`: bumps `package.json`, tags
`kiln-v<version>`, which runs `kiln-play-internal.yml`: the Play edition, built with the runtime and
every model, to Google Play's internal testing track (decision #106; Play app "Origami: AI Phone Agent",
`com.hejitech.kiln`, app ID 4973867883773005154; upload key in `~/Credentials/kiln/` and the
`KILN_ANDROID_*` secrets). Between releases, `scripts/play_upload.sh` uploads from this Mac (#102).

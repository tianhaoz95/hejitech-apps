# Decisions

Started 2026-12-22 from the owner's brief: *no apps; everything is a DeepSeek Harness plugin built
on the fly that uses the phone's hardware, plus a browser for presentation; the UI is an AI agent
system like the dsh desktop app or Claude Code, not a browser. Build phase 1 (a launcher on a stock
phone) and phase 2 (an AOSP build) autonomously.*

## Product

1. **Name: Kiln** (`com.hejitech.kiln`). Things are made in it, on demand. No backend
   (`BACKEND=none`), no account.
2. **The shell is an agent console.** Conversation, collapsible thinking, one row per tool call
   (status, tool, gist; tap for input/output), a context meter, stop. Presented views and plugins
   appear *inside* the conversation as cards; a plugin can also go full screen under a native bar
   that names it and lists what it may use. Tabs: agent, plugins (what was built), activity (the
   audit log), settings.
3. **Do it now, or build it.** One-off requests use `phone_*` tools directly; anything the person
   will come back to becomes a plugin. Throwaway visuals use `present` (no phone access, no network).
4. **Generate once, test, pin.** A plugin isn't regenerated on each use: `plugin_install` snapshots
   a version, tests it, and the person approves it; later changes are new versions, with rollback.
5. **Some things are never generated.** Approvals, the audit log, settings and emergency calling are
   Kiln's own (in phase 2 the Dialer stays for emergency calls).
6. **One data store.** Plugins don't own data; the person does. Collections (`data:<name>`) are
   shared by every plugin granted them, so a new grocery plugin sees the old list.

## Security model

7. **Capability broker, not direct hardware access.** Everything (agent and plugins) goes through
   one broker: capability → risk → policy → Kiln's approval sheet → action → audit.
8. **Policy table.** Agent: LOW (device status, vibrate, torch, speak, sensors, clipboard write)
   runs; MEDIUM (notifications, alarms, location, camera, contacts, clipboard read, data, net) asks
   once per conversation; HIGH (send/read texts, calls) asks every time. Plugin: only capabilities
   approved at install; HIGH still asks every time.
9. **The approval sheet is native.** Drawn by Kiln above every web surface, so a plugin can't
   draw or fake it. In phase 2 Kiln holds `START_ACTIVITIES_FROM_BACKGROUND` and the sheet comes up
   over anything; as an app it posts a high-priority notification.
10. **Plugins are web surfaces, not dsh plugins.** In-process cordis plugins would run with the
    agent's full power; WebViews give each plugin an origin (`https://<id>.p.kiln.local`), a CSP,
    no file access, and no network except `kiln.fetch` through `net:<host>` grants.
11. **The install test is real.** The plugin runs headless with mocked capabilities; console
    errors, unhandled rejections and any undeclared capability fail it before the person is asked.

## Runtime

12. **dsh on the phone, over ACP.** dsh's `acp` app speaks the Agent Client Protocol on stdio; the
    native shell is an ACP client. Kiln's phone tools reach dsh as an HTTP MCP server on 127.0.0.1
    (random port, bearer token) passed in `session/new`.
13. **Node from Termux.** `nodejs-lts` 24 and its libraries, pinned by SHA-256 (`runtime/node.lock`),
    shipped as `lib*.so` in jniLibs because apps can't exec from their data directory.
14. **Profile `kiln`.** dsh-base + dsh-acp-app, Kiln's persona, DeepSeek route plus a `kiln-local`
    OpenAI-compatible route, and no bash/jobs/subagent/team/workflow/goal tools (a phone has no
    shell for the agent, and small models wander into them).
15. **Model is the person's choice.** DeepSeek with their API key (stored encrypted with an Android
    Keystore key), or their own server. Development uses Ollama on the Mac over `adb reverse`.

## Phase 2

16. **Cuttlefish arm64** (`kiln_cf_arm64`): the same APK as phase 1, installed as a persistent
    priv-app with pre-granted runtime permissions and a privapp allowlist; the Kiln module
    `overrides` the launcher and stock apps. Node is a system binary (`/system/bin/kiln-node`):
    the emulator showed a copied 0644 file next to the APK can't be exec'd.
17. **No AOSP build here.** AOSP doesn't build on macOS and the Linux box (DGX Spark) was offline,
    so phase 2 was checked by laying out exactly what the product installs on the stock AOSP
    arm64 emulator image (test-keys, writable system) with `scripts/aosp_emulator.sh` (17/17
    since #22, and dsh ran as `priv_app` under enforcing SELinux). The full `m` build and Cuttlefish
    boot are the next step on a Linux host (the owner will provide an x86-64 one); see
    `aosp/README.md`.

## On-phone model (2026-12-22)

18. **A model bundled in the app, for quick actions.** The owner asked for Liquid AI's LFM3 Omni 2B
    on the phone, bundled rather than downloaded. Kiln ships its text weights (Q4_K_M, 1.1 GB; the
    0.95 GB vision/audio projector is left out until Kiln sends images or audio) and llama.cpp's
    server from Termux's `ollama` package, pinned in `runtime/phone-model.lock`. Both are native
    libraries (`libkilnmodel.so`, `libllama-server.so`) so Android extracts them at install and
    the server opens the model in place. Ollama itself isn't used: it only looks for its runner
    next to its own binary, which Android's native-library folder can't hold. License: LFM Open
    License v1.0 (free below US$10M annual revenue; its text ships in `assets/phone-model/`).
19. **A quick lane beside dsh, not through it.** The phone's CPU reads ~90 prompt tokens/s, so
    dsh's ~7K-token prompt would take over a minute per request (measured on the OnePlus Open:
    14.7K tokens in 175 s; a cached follow-up still 16 s). The quick lane (`QuickLane`) calls the
    model directly with a short prompt and only the `phone_*` and plugin-opening tools (~2K
    tokens, warmed into the server's cache at start), through the same tool handlers, broker,
    approvals and audit log; requests took 0.6–3 s. It has a `hand_off` tool for anything more.
20. **Routing.** `core/route/Router` sends obvious build/change requests, long requests and
    requests from plugins to the main model; everything else tries the quick lane first, which
    hands off when needed. The main agent is told what the quick lane did on its next turn.
    With no main model configured Kiln still works: the quick lane alone, in a conversation
    Kiln keeps itself (`phone-…`), and building plugins asks for a main model.
21. **Light and dark.** Settings → Appearance (System, Light, Dark). The shell's palette is
    snapshot state (`ui/Theme.kt`), system bars follow it, and plugin/presented WebViews are
    created with a light or dark context theme so a page's `prefers-color-scheme` matches;
    AGENTS.md tells the agent to style plugins for both.
22. **The model in the phase 2 check (2026-12-22).** The stock emulator image leaves `adb remount`
    ~300 MB for the writable /system layer, too little for the model. Rather than rebuild Google's
    filesystems, `scripts/grow_super.py` grows the image's `super` partition by 5 GiB and rewrites
    only its partition tables (GPT, liblp), so Android gives the layer 2.6 GB and the signed
    partitions stay as they are. The system APK no longer carries the model (`-PkilnSystem`; a
    presigned APK can't be stripped later): the model sits next to it with the other libraries,
    so the image holds it once. Found there: llama.cpp loads its CPU backends from the
    executable's folder or the working directory, and `/system/bin/kiln-llama-server` has them in
    neither, so Kiln starts the server in its library folder.

## Home (2026-12-22)

23. **Home first, the conversation as a sheet.** The owner picked candidate 10, "Carousel", in the
    shell review (`reports/2026-12-22-kiln-shell-ui`, round 2: "combined Home and Canvas, a fixed set
    of widgets showing common useful information and then agent made ones"). Home is the first
    screen: clock (and the next alarm), the phone's own widgets, then "Made by Kiln": the plugin used
    last runs live (one WebView), the others are glance cards in a swipeable row, a dock of the four
    most recent, and the ask bar (mic = Android speech input). The ask bar opens the conversation as
    a sheet; Plugins, Activity and Settings are a tap away. The tabs are gone.
24. **The fixed widgets are Kiln's own, not broker calls.** Next event (calendar), Weather, Messages
    (unread texts) and Battery are read by the shell, shown only on Home and never handed to the
    agent or plugins, which still go through the broker for the same data. Weather is the one network
    call: the last known location rounded to ~1 km, to api.open-meteo.com (no key), at most hourly,
    logged in Activity as caller `kiln`. Each widget asks for its Android permission when tapped.
    The person turns each on or off in Edit Home.
25. **Plugin glances, drawn natively.** A plugin publishes `kiln.glance({ value, text, rows,
    progress, until, doneText })`; the shell stores it (`<plugin>/glance.json`) and draws it as plain
    text under the plugin's own icon and name, so nothing plugin-made runs on Home except the one
    live card, and a glance can't pass for Kiln. Limits: value 16, text and ≤ 3 rows 48 characters,
    `until` within 7 days (Home counts down itself), at most every 2 s. No capability needed. A bad
    glance is a page error, so it fails the install test. The install sheet has "Show on Home" (on).
26. **Settings in Home's look.** The owner picked candidate 06, "Home glass", from the Settings
    review (`reports/2026-12-22-kiln-settings`): Settings draws on Home's gradient and glass cards
    (`ui/SettingsScreen.kt`). The two models sit side by side: the on-phone switch saves and restarts
    at once, the main model's provider and fields open in a sheet with Save and restart. The theme is
    picked from three previews, and the runtime log opens in a sheet. Pressing the Home button while
    Kiln is in front goes back to Home, as a launcher should.
27. **Voice inside the input panel, on the phone.** The owner picked 07, "Live in the box", from the
    voice review (`reports/2026-12-22-kiln-voice`), asking for "the sound wave and the text directly
    in the text input panel". The mic turns the ask bar (and the conversation's text box, which had no
    mic) into the recorder; words appear as they're spoken, ✓ keeps them to fix or send. The words
    come from Moonshine v2 streaming small (English, MIT, ~136 MB, `runtime/voice-model.lock`) run by
    Moonshine's own Android library, not Android's speech service: that is usually Google's, may send
    audio off the phone, and isn't on the phase 2 image. Chosen over LFM3 Omni's audio projector
    (option 08: more languages, but words only after you stop, and untested in the bundled llama.cpp)
    because live words were the point. English only for now.
28. **Named Origami, with a paper boat; the UI is folded paper.** After five rounds of names
    (`reports/2026-12-22-kiln-name`: fire, stone and gem names were all turned down) the owner picked
    Origami and, from its seven logo redesigns, 11, the paper boat (coral and white on pale sky), and
    asked for the UI "to match the style too". What people see says Origami: the app label, Home
    ("Made by Origami"), Settings, prompts, approvals, errors and the agent's own instructions
    (`assets/agents.md`, `QuickLane`). The codename stays `kiln` (folder, package
    `com.hejitech.kiln`, `kiln.json`, `window.kiln`, tags): renaming those would break installs and
    plugins for no visible gain. The look: Home's frosted glass became paper, white (light) or navy
    (dark) sheets with a hard 3 dp fold shade (`Modifier.paper`) on a sky ground, smaller corners,
    and a coral accent (`#D9543E` light, `#F2735A` dark) in place of ember. Plugins are told the same
    palette so what the agent builds matches. Not yet renamed: the phase 2 image's product name and
    boot animation, the docs site, and the folder.
29. **Subagents with any cloud model, behind a switch.** The owner asked why the desktop dsh's
    subagents weren't on the phone. They were switched off in the profile (#14) for small local
    models, not for a technical reason: dsh's subagents run in its own process (`dsh-subagent-spawn-
    in-process`), need no shell, and the ACP app already waits for and tears down child agents. Now
    `tool-subagent`, `tool-subagent-fork` and `tool-subagent-control` follow `KILN_SUBAGENTS`, which
    the app sets to 1 when Settings → Subagents is on (the default) and the main model is a cloud
    one: DeepSeek, or an OpenAI-compatible endpoint that isn't loopback, the LAN, the tailnet or
    `.local` (`isLocalHost`). With a local main model the switch is greyed out. Teams, workflows,
    goals, jobs and the shell stay off. Open: whether a child agent gets the phone's tools (the MCP
    server is mounted on the session's agent), and the conversation shows only the subagent call
    and its result, not the child's own steps.
30. **The agent's terminal is a second app.** The owner asked why the phone had no terminal when
    Termux does, then for a sandboxed one. A shell inside Origami runs with Origami's permissions
    (texts, contacts, calls, camera as the default SMS/phone/home app) and could rewrite Origami's
    files, such as which capabilities each plugin was approved for. An isolated process was tried on
    the OnePlus: texts, contacts, network and storage were all refused, but it has no writable place
    at all and can't be handed a folder, so nothing could be saved. Seccomp could block binder, but
    the kernel has no Landlock to fence Origami's files. So the terminal is **Origami Terminal**
    (`apps/android/terminal`, `com.hejitech.kiln.terminal`): its own Linux user, no permission but
    INTERNET, Alpine Linux (minirootfs, `runtime/terminal.lock`) under Termux's proot, targeting
    Android 9 like Termux so `apk add` can install and run programs (Origami is a sideloaded hacker
    preview, never on a store; Play Protect warns on the first install). Only apps signed with the
    same key may bind to it (signature permission). Files move as a FileBundle over a pipe:
    `terminal_copy_in/copy_out`, no shared folder; plugins are still installed from Origami's
    workspace with the usual test and approval. Settings → Terminal turns the tools on or off. Phase
    2 can build the same thing into the image, where the security policy is ours.
31. **Connectors: the person's own MCP servers, as on the desktop.** Asked to bring the next thing
    the desktop dsh has and Origami doesn't. dsh's MCP manager and account pages are desktop UI
    (its Plugins page), but its MCP client already takes servers from ACP's `session/new`, which is
    how Origami's own `kiln` server arrives. So Origami keeps the list itself (Settings →
    Connectors: name, URL, optional token; encrypted with the Keystore key like the model keys) and
    passes the enabled ones to each session. Before a session each is checked (initialize +
    tools/list, 8 s): one that doesn't answer or wants a sign-in is left out, so it can't stop the
    agent from starting. Sign-in is MCP's authorization flow done by Origami: the server's
    protected-resource metadata → its authorization server → dynamic client registration → the
    browser with PKCE → a one-off listener on 127.0.0.1 for the redirect (RFC 8252) → tokens,
    refreshed before each session. Connector tools don't go through the broker or approvals: they
    act on the person's account at that service, which the person chose to connect, not on the
    phone. Remote servers only (Streamable HTTP); local stdio servers would need the terminal and
    are left for later. Checked on the OnePlus: DeepWiki (no sign-in) answered the main agent's
    tool call; Folio's sign-in got as far as its sign-in page (the sign-in itself is the owner's).
32. **Phase 2 on a real device: Origami as a GSI on the Yoga Tab 13.** The owner connected a
    Lenovo Yoga Tab 13 to framework-linux and asked for the image to run there; the tablet is only
    the test device, the goal is AOSP with Origami as the system. No maintained device tree or
    kernel source exists for it, so instead of a device build Origami goes in as a generic system
    image over Lenovo's vendor and kernel (Treble). The Android version is set by the vendor: an
    Android 11 vendor with kernel 4.19 is supported up to Android 15, and Android 16 requires 5.4
    for it (it hung before USB came up). Google's Android 14 GSI booted at once, and with Origami
    laid on (`scripts/gsi_overlay.sh`) the tablet boots into Origami as the only HOME. Debug images
    carry adb without the prompt and a watchdog that returns a failed boot to fastboot, so the
    device can be worked on without anyone pressing buttons (`scripts/gsi_debug.sh`,
    `scripts/flash_gsi.sh`). The source build is `kiln_gsi_arm64` from `android14-gsi`. See
    `aosp/README.md` "Real devices".
33. **Photos in the conversation.** The first gap closed from `docs/dsh-gaps.md`: dsh takes images
    in ACP prompts when the model can see them, and a phone is where the pictures are (a receipt,
    a whiteboard, a label). The conversation's box gets a photo button (the system photo picker,
    no permission), up to four per message, shown in the timeline. It appears only when dsh's
    `initialize` says `promptCapabilities.image`, because an image sent to a text-only model fails
    the whole turn: for a local model Origami asks Ollama's `/api/show` whether it has "vision" and
    tells the profile (`KILN_LOCAL_VISION`); DeepSeek's catalog says it for its own models. Photos
    skip the phone's quick lane and go to the main model. Each is re-encoded by Origami as a plain
    JPEG (long side ≤ 1568 px, no EXIF or ICC profile), which matters on Android: dsh reads and
    normalizes images with sharp (libvips), which has no Android build, so the runtime carries a
    header-only stand-in (`runtime/shims/sharp.cjs`) that lets exactly those plain images through,
    and a patch so dsh's attachment store stops trying to sync directories above the app's own
    (`runtime/patches/patch-sync-directory.mjs`). Checked on the OnePlus with lfm3-omni on the Mac.
34. **Home on wide screens.** On the tablet Home was a phone column stretched to 1350 px with most
    of the screen empty. From 600 dp wide (tablets, an unfolded OnePlus Open) the widgets share one
    row, the plugin used last runs live and large, the others' glances sit three to a row instead
    of the carousel, the dock shows eight, and the page and ask bar are held to a readable width.
    Phones are unchanged.
35. **Model and reasoning effort per conversation.** The second gap closed from `docs/dsh-gaps.md`.
    Switching models meant Settings and a runtime restart, though dsh's ACP agent already offers
    both as session config options. The conversation's status line now carries a chip for the
    model and, when the chosen model has them (DeepSeek's), one for reasoning effort; the menus are
    dsh's own `configOptions`, a pick goes through `session/set_config_option` and applies from the
    next model step, and `config_option_update` keeps the chips current. dsh keeps the choice with
    the session, so a resumed conversation keeps its model; Settings still sets what a new one
    starts with. For the choice to mean anything with a local server, Origami lists every model the
    server has (`/v1/models`, Ollama's `:latest` folded in, `/api/show` for "vision") and hands them
    to the profile (`KILN_LOCAL_MODELS`); the photo button follows the chosen model. Checked on the
    OnePlus with the Mac's Ollama: lfm3-omni → qwen3:14b, the next turn ran on qwen3:14b, and the
    choice survived a restart.
36. **Slash commands over ACP.** The third gap from `docs/dsh-gaps.md`. The phone's dsh already
    loads its command runtime (`/compact`, `/plan`, `/feedback`, `/permission`, skills), but dsh's
    ACP agent neither lists nor runs it, and its user questions had no answerer at all: the
    `ask_user_question` tool and plan mode's reviewed exit failed with "no user-questions answerer",
    and a small model then retried for ever. One Kiln patch to dsh-acp
    (`runtime/patches/patch-acp-commands.mjs`, applied by `build_runtime.sh`) sends the session's
    commands as ACP's standard `available_commands_update`, runs a prompt that starts with a
    registered `/name` through dsh's own `commands.execute` (its result comes back as a message
    marked `_meta.kiln.command`, which Origami shows as a notice; a command that starts a turn,
    like `/plan <task>`, keeps the prompt open until the turn ends, and stop cancels both), and
    answers dsh's questions with ACP's `session/request_permission`, which Origami already shows as
    its approval sheet (the plan to review scrolls above Approve / Keep planning). Commands skip the
    quick lane. `/goal` is turned off with the goal tool (decision on small models). Checked on the
    OnePlus with kiln-qwen3-14b: the menu, `/plan` on/off, `/compact`, and `/plan <task>` through
    the review sheet to the first build step.
37. **The image's defaults: auto-rotate and the lock screen on.** On the Yoga Tab the owner found
    the screen didn't rotate and there was no lock screen: Google's GSI starts with rotation locked
    and the lock screen set to "None". A static resource overlay on the Settings provider
    (`overlay/settings`, `KilnSettingsOverlay`: `def_accelerometer_rotation` true,
    `def_lockscreen_disabled` false) gives every Origami image both from first boot; the source
    build makes it from `Android.bp`, the prebuilt route installs the APK `aosp_prebuilt.sh` builds
    into `/system/product/overlay`. The lock screen is the system's (swipe; a PIN in Settings), not
    an Origami one. Gesture navigation also didn't go Home on the image, because the stock
    launcher that implements it (Launcher3 Quickstep) was removed: fixed in #42.
38. **Origami's lock screen is a ranked stack the agent orders.** From the lock-screen review
    (`reports/2026-12-23-kiln-lock-screen`, framework 08): the owner wanted it in the app's style,
    showing the most important glanceable thing, and agent-driven inside a loose framework that
    keeps it legible. Android's keyguard stays (it owns the PIN, notifications and emergency
    calls); `lock/LockActivity` is drawn over it (`showWhenLocked`) on SCREEN_OFF and SCREEN_ON.
    The framework (`core/…/lock/LockLayout.kt`) takes an order of refs, `fact:event|weather|
    messages|battery|alarm` and `glance:<plugin id>`, and draws the first big, the next two as
    cards and the rest as rows (5 on a phone, 6 wide), with Home's clock, the ask bar and "swipe up
    to unlock". What it may show while locked is fixed by Origami, not the model: the event's time
    but not its title (a Settings switch), "N new" texts without senders, plugins' own glances.
    The on-phone model orders it when things change (debounced, at most every 10 minutes unless
    the screen just went off; a sloppy ref like `glance:tea: Tea timer` is read as `glance:tea`),
    falling back to urgency then a fixed order; the main agent can see and set it with
    `lock_sources` / `lock_compose`, including a pin on top for up to 48 hours, which the on-phone
    model then leaves alone. Composing evicts the quick lane's cached prompt from the model's one
    slot, so the lane re-warms after. Checked on the OnePlus (it has no keyguard, so through the
    debug `lockPreview` extra; the activity did start from the background), and on the Yoga Tab
    image over a real keyguard (`isKeyguardShowing=true`, LockActivity on top; swipe up unlocks).
    There the lock screen was off again after the flash despite #37: Google's GSI ships the
    emulator's setup app (`com.android.sdksetup`), which disables it on first boot.
39. **The conversation grows out of the ask bar and goes full screen.** Tapping the ask bar now
    morphs it (its rectangle, corners and paper colour, with a spring) into the conversation
    sheet; the conversation is laid out at its final size and revealed, not squashed, and closing
    shrinks it back into the bar. Dragging the handle up makes it full screen (status line only
    above it), down goes back to the sheet, and down again closes it; the header has a full-screen
    button too. A spring overshoots past 1: corners, colours and padding use the value clamped
    (a negative corner crashed the launcher, which made Android ask for a Home app again).
40. **Two voice passes after ✓, each a switch.** The live words come from Moonshine's streaming
    pass and are sometimes wrong. After ✓ (Settings → Voice): "Listen again when you stop" runs
    the same model over the whole recording at once (`transcribeWithoutStreaming`, on the phone,
    about 1.6 s for 12 s of speech; up to 10 minutes are kept in memory, nothing is stored), then
    "Tidy with `<main model>`" sends the words to the main model (OpenAI-compatible chat, not
    through dsh) to fix misheard words, punctuation and capitals (`voice/Tidy.kt`). The transcript
    is fenced as data in `<transcript>` tags, because without that qwen3 answered the request
    (Python code for a tea timer); thinking is turned off for local models; an answer much
    shorter or longer than what was heard is refused. The bar says "Listening again…" /
    "Tidying…" meanwhile; a pass that fails leaves the words before it. Both default on.
41. **Long-press a plugin for its sheet.** Removing a plugin was only possible by asking the
    agent or through a small "details" label in All plugins, and that one removed with no
    confirmation. A long press on any plugin (Home's live card, glance cards, the dock, All
    plugins) opens one sheet in Home's paper style: what it can do, its versions (run an older
    approved one), Open, and Remove, which asks once more; it goes in Activity. Data collections
    stay, as with the agent's `plugin_remove`.
42. **Both navigation modes: Quickstep stays as the recents provider.** On the Yoga Tab neither mode
    worked: three-button navigation showed no buttons, and in gesture navigation back worked but
    swiping up didn't go Home. Both come from the stock launcher, which the image removed
    (`Launcher3QuickStep` in `overrides`). On a large screen SystemUI never draws its own nav bar;
    it hands navigation to the taskbar (`NavigationBarController.initializeTaskbarIfNecessary`),
    which Quickstep draws, buttons included. And the swipe up is Quickstep's
    `TouchInteractionService`, which SystemUI only binds in a *system* app (`MATCH_SYSTEM_ONLY`,
    so a test install as an app doesn't count). Quickstep is therefore kept in every Origami image
    and runs in its fallback mode for a third-party Home (its own RecentsActivity, swipe up goes to
    Origami). Origami stays Home because the Home role's first holder is the system Home activity
    with the highest intent-filter priority: Origami's HOME filter has `android:priority="10"`
    (ignored for a phase 1 install). The cost: Quickstep is a second Home app in Settings, 28 MB.
43. **Origami is the device's setup.** Google's GSI ships the emulator's setup app
    (`com.android.sdksetup`), a Home activity at priority 3 that marks the device set up, and also
    turns the lock screen off and adb on. With #42's priority Origami won first boot, the setup app
    never ran, and the device stayed unprovisioned: Android then keeps every task started before
    setup out of recents ("No recent items"), and the taskbar stays in its setup layout. Origami now
    finishes setup itself: on start, as a system app holding `WRITE_SECURE_SETTINGS` (privileged,
    allowlisted), it sets `DEVICE_PROVISIONED` and `USER_SETUP_COMPLETE` if they're 0, and
    `SdkSetup` is in `overrides`. That also keeps #37's lock screen on, which the setup app had
    turned off. Checked on the Yoga Tab: 3-button navigation (buttons in the taskbar, Home, Back,
    Recents with the apps), gesture navigation (swipe up goes to Origami, the edge swipe goes back),
    the lock screen over the keyguard.
44. **"Hey Ori": an always-on wake word, on the phone.** Settings → Voice → Listen for "hey Ori"
    (off by default). `WakeService`, a foreground service of type microphone, streams 80 ms steps
    through openWakeWord's layout (`core/wake/WakeStream`): a mel spectrogram and Google's speech
    embedding, shared and downloaded (`runtime/wake-model.lock`), then Origami's own small "hey Ori"
    classifier (`ml/wake`, trained on synthetic voices and CC BY data; openWakeWord's pretrained
    models are non-commercial and aren't used). A score past the sensitivity (0.7/0.5/0.3) is a
    candidate; Moonshine then reads the last 3 s and must find the phrase (`WakePhrase`: "hey
    Ori/Orie/Ory…", not "hey Siri/Rory/Lori"), which removes most false wakes for ~0.3 s.
    A wake hands the microphone to Dictation hands-free: the 3 s before (so "hey Ori, set a timer"
    in one breath is heard), the phrase left out, and an end after a 1.3 s pause, then the
    conversation opens and sends it (waiting for the agent if it is still starting). Over a locked
    screen Origami asks for the unlock at once and shows only what it heard until then.
    On our image Origami holds `CAPTURE_AUDIO_HOTWORD` and records from Android's hotword source:
    with `ro.hotword.detection_service_required` unset (it is, on the GSI) that is
    `OP_RECORD_AUDIO_HOTWORD`, which lights no mic indicator and gives way when another app records.
    Android's sandboxed HotwordDetectionService would be stricter; it can come later. On a phone
    (phase 1) it is the voice recognition source, with the indicator on. No DSP: the OnePlus's and
    the Yoga Tab's only take their makers' models. Origami also answers the assist gesture
    (`ACTION_ASSIST`) the same way, if chosen as the digital assistant. ONNX Runtime: Moonshine
    bundles a 1.23.2 without the NNAPI symbols Microsoft's Java binding needs; the app ships
    Microsoft's full 1.23.2 as its own jniLib, which serves both. Checked on the OnePlus with
    openWakeWord's "hey Jarvis" as a stand-in (debug only, never shipped): score 1.00, confirmed,
    woke, ended by itself, sent. Battery cost and real-voice recall: still to be measured.

45. **Plugins look like Origami: one kit, the OS's theme, checked at install.** A plugin is a piece
    of the OS, not an app with its own brand, so it can't pick its own look. Origami serves its kit
    at `https://kit.kiln.local/origami.css` (`assets/kit/`) and links it into every plugin and
    presented page before the plugin's own styles. Its colours are CSS variables written from the
    same `Palette` the app draws with (`--o-bg`, `--o-paper`, `--o-text`, `--o-accent` coral for
    actions, `--o-tint`: the plugin's own colour from Home's fixed set, the one its glance is drawn in),
    and the theme is `<html data-theme>`: when the person switches Light/Dark, every live page
    changes in place, without a reload (a running timer survives), and `kiln.onTheme` tells a
    canvas to redraw. `prefers-color-scheme` can't do that: a WebView fixes it when it's created.
    The kit has paper cards with the fold shadow, buttons, lists, check/switch, a segmented choice,
    chips, progress, a ring, an empty state, a readable page width for tablets and a compact mode
    for Home's live card (`data-surface="card|page|inline"`); bare buttons and inputs are already
    styled. AGENTS.md says to use it, with no title bar or close (Origami draws them). Small models
    skip guidelines, so `plugin_install` fails a version whose CSS hard-codes a colour or uses
    `prefers-color-scheme` (`core/…/plugins/PluginStyle`, CSS only: SVG fills and scripts are free),
    before the person is asked: the fix is mechanical, so the agent can always make it.

46. **The lock screen from the first moment, also before the first unlock.** Origami showed its lock
    screen only when the screen turned off or on, so after a boot the stock keyguard stayed until the
    first time-out; `Lock.start()` now takes over at once if the device starts locked. Before the
    first unlock after a restart (a PIN set) Android keeps the person's storage closed and starts no
    app that isn't direct-boot aware, so the stock keyguard was all there was. Now the lock screen and
    a `LOCKED_BOOT_COMPLETED` receiver are direct-boot aware: `KilnApp` sees the user still locked,
    starts nothing else (no settings, runtime, plugins), opens the lock screen and starts Origami on
    the first access after the unlock (Android can open Home before `USER_UNLOCKED` arrives).
    Before the unlock the screen shows only what needs no personal storage: the clock, the next alarm,
    the battery, and "Unlock once to start Origami". Two switches (theme, lock screen on/off) are
    mirrored to device-protected storage; nothing personal (events, texts, glances) is copied there,
    so a stolen phone after a restart shows nothing of the person's. Opening an activity from a boot
    receiver is a background start, which Android blocks for a non-Home app (Origami becomes Home
    only after the unlock): our image grants the privileged `START_ACTIVITIES_FROM_BACKGROUND`; a
    phone (phase 1) keeps the stock keyguard until the first unlock. Checked on the Medium Phone
    emulator with a PIN: before-unlock screen drawn (opened via adb, debug builds export it), PIN,
    Home, no crash.

47. **No "All apps" button.** Launcher3QuickStep stays for navigation (#42), and with it came its
    taskbar's "All apps" button, which floats up for a moment after every unlock (the transient
    taskbar showing, then stashing) and opens Android's app drawer: not part of Origami, which has
    no apps. A static resource overlay on `com.android.launcher3` (`overlay/launcher`,
    `KilnLauncherOverlay`) replaces its layout (`taskbar_all_apps_button`, Android 14) with the same
    view class, gone and sized to nothing; Launcher3 only ever fades it, so it never comes back.
    Launcher3's code is untouched; the nav buttons and gestures stay. Android accepts overlays on
    Launcher3 only when they're preinstalled (an `adb install`ed one is refused), so it needs an
    image: the source build (Android.bp) or `aosp_prebuilt.sh` + `gsi_overlay.sh` (product/overlay).

48. **Attach anything, from a "+" like the Claude app's.** The conversation's input is laid out like
    the Claude mobile app: the words on top, then "+" on the left and the mic and send on the right;
    what's attached waits above the words as thumbnails and chips. "+" opens a sheet: recent photos in
    a row with the camera first (recent photos need `READ_MEDIA_IMAGES`, asked for only when the
    person taps "Show recent"), then Camera, Photos, Files and Link. Camera is Origami's own
    viewfinder (CameraX): our image has no camera app to hand off to. Photos go to the model as
    images when it sees images; otherwise they go as files instead of the button disappearing.
    Files (any type, up to 25 MB each, 10 at a time) are copied into the workspace's `attachments/`
    and the message tells the agent their paths, which its file tools read; links go as links (a URL
    on the clipboard is filled in). The timeline shows them as chips under the person's words.
    Anything attached sends to the main model (the quick lane has no file tools).

49. **The notification shade and Settings in Origami's colours.** Android 14 colours SystemUI and
    Settings from one palette that SystemUI generates from a single seed (normally the wallpaper's).
    Origami has two colours (blue paper, coral), which one seed can't give. So Origami sets the seed
    to its blue (`theme_customization_overlay_packages`), then registers its own fabricated overlay on
    `android`, `com.hejitech.kiln:origami_palette`. That overlay holds the five tonal ramps and
    Android 14's light/dark tokens from `core/look/SystemPalette` (CIELAB tones; coral for accent1/2,
    blue for accent3 and the neutrals). It is registered after SystemUI's, and again whenever the
    seed setting changes, so it stays on top. Origami's Light/Dark also sets the system's night mode
    (`MODIFY_DAY_NIGHT_MODE`). The overlay needs `CHANGE_OVERLAY_PACKAGES` and the hidden
    `FabricatedOverlay.Builder` / `OverlayManagerTransaction.Builder`: the image's privapp file grants
    the permission and lists Origami as `hidden-api-whitelisted-app`. On a stock phone none of this
    applies and the system keeps its own look.

50. **On Home, Home does nothing.** Pressing Home (the key, or the taskbar's button) while Origami's
    Home is showing just reaches it as `onNewIntent`. A swipe up with gesture navigation went through
    Quickstep's fallback path, though: Origami isn't Launcher3, so Quickstep played the recents
    animation on Home's task and then started Home again. Origami keeps Quickstep for navigation (#42),
    so the fix is a three-line Launcher3 patch (`aosp/patches/launcher3-home-gesture.patch`, against
    `android14-gsi`): over another Home app's task the swipe-up gesture does nothing, as on Launcher3's
    own Home; recents is still a swipe from any app. Launcher3QuickStep is built from the patched source
    (`scripts/aosp_patch.sh <tree>`, which applies `aosp/patches/series` at its pinned commits), and `gsi_overlay.sh` puts it in the image when
    `prebuilt/Launcher3QuickStep.apk` exists. It is signed with the same test platform key as Google's
    GSI. Home's ask bar also got the conversation's "+" (#48), which opens the conversation with the
    attach sheet up.

51. **Conversation history, About you and Skills, from the dsh-gaps branch.** An earlier pass at the
    gaps (`docs/dsh-gaps.md`) lived on a side branch built before #33–#36, with its own loopback
    bridge into dsh for slash commands and questions. Main has since done those through ACP and
    Kiln's dsh-acp patch (#35, #36), and the lock screen differently (#38, #46), so the bridge, its
    model chip, photo path and lock screen were dropped with the branch. Three parts still filled
    gaps and needed nothing from it: **History** (the clock in the conversation's header lists
    Origami's saved timelines, titled by the first request; tapping one resumes its dsh session over
    ACP, and an on-phone-model conversation comes back as a record under a new session), **About
    you** (Settings: dsh's user-global `$DSH_HOME/AGENTS.md`, which dsh reads with the workspace's
    own, rewritten each start, at the start of a conversation) and **Skills** (Settings: lists and
    removes what dsh would load from its skill folders). Checked on the Yoga Tab: a saved
    conversation reopened from History, About you saved to `dsh-home/AGENTS.md`, Skills empty.

52. **Read aloud, with the phone's own speech engine.** The last gap with desktop dsh that mattered
    on a phone (`docs/dsh-gaps.md`). A speaker under every finished reply reads it with Android's
    TextToSpeech; a second tap stops it. What is read is the reply as it sounds, not as it's
    written (`core/…/voice/Spoken`: Markdown marks dropped, links by their words, code blocks named,
    split at sentences under the engine's 4000-character limit). The button shows only where an
    engine answers: Google's GSI ships none, so on the Origami image it stays hidden (as the agent's
    `speak` action fails there) until the image carries an engine of its own. Checked on the
    OnePlus with Google's engine: reads, shows "Reading…", stops on a second tap, resets at the end.

53. **Origami Terminal is in the image.** Images up to 8 carried Origami but not Origami Terminal,
    so Settings → Terminal was greyed out on the tablet. The terminal goes in as an ordinary system
    app (`/system/app/OrigamiTerminal`, not privileged: it should have nothing but INTERNET), built
    by `aosp_prebuilt.sh` with the same variant and key as Origami, since Origami uses the signature
    permission it defines. A system app's native libraries aren't extracted, so its proot libraries
    go next to the APK (gsi_overlay.sh, kiln.mk), as Origami's do. Files placed there are 0644, so
    proot couldn't run ("error=13"); TerminalService copies its libraries once into its own code
    cache and marks them executable when the installed ones aren't. It still targets API 28, so it
    runs as an untrusted app that may exec from its data. Checked on image 9: `terminal_run` gives
    Alpine 3.25.1 on aarch64 (packages untested: the wiped tablet had no Wi-Fi).

54. **Origami Keyboard: our own, voice first, in the Origami app.** The owner found Android's
    keyboard poor and wants an AI- and voice-first keyboard built into the OS. It is an input method
    inside Origami's own APK, not a separate app, so it shares what makes Origami's voice good: the
    on-device speech model, the two passes after ✓ (#40) and the main model's tidy, and Origami's
    paper look and Light/Dark. The top strip is voice: **Speak** streams the words into the field as
    composing text while you talk; ✓ replaces them with the finished words, ✕ drops them. Below
    it: letters, numbers and more symbols, shift and caps lock (double tap), long-press accents,
    double space for ". ", held delete that speeds up, capitals where the field asks for them
    (Android's own caps mode), and Enter that does the field's action (Go, Search, Send, Next,
    Done). On a tablet the keys keep a phone-like span (≤ 880 dp), centred. No voice in password
    fields. It is direct-boot aware (it must type a password before the first unlock); voice waits
    until Origami is running. On the image Origami turns it on and makes it the default once per
    device (KeyboardSetup, WRITE_SECURE_SETTINGS); Android's keyboard stays installed as the
    fallback, and switching back sticks. On a phone, Settings → Keyboard opens Android's keyboard
    list. The AI half (rewrite, reply, ask Origami from any field) comes next, in the strip.
    Checked on the Yoga Tab: typing with shift, ". " and delete, the numbers page, auto-capitals,
    and dictation streaming into the conversation's box.

55. **Origami Keyboard is the image's only keyboard.** The owner asked for it to be the only option
    and Android's keyboard gone from Settings, which replaces #54's "Android's keyboard stays as the
    fallback". LatinIME joins the Kiln module's `overrides` (gsi_overlay.sh removes it from
    `/system/product/app`). Android then lists one on-screen keyboard and won't let it be turned
    off, so there's no switch button under the keys, and Origami's own Settings → Keyboard row is
    hidden where it is the only one. The price: if Origami Keyboard fails, the image has no
    keyboard until it's fixed (a hardware keyboard still types), which is why it is direct-boot
    aware and its voice can fail without taking the keys with it. Checked on the Yoga Tab with
    LatinIME removed: Settings → On-screen keyboard shows only Origami Keyboard; typing and Enter
    (Search) work in Android's Settings. On image 10 (flashed 2026-12-23): no LatinIME, Origami
    Keyboard the default from first boot, and a password typed on it before the first unlock
    (no Speak in that field) unlocked the tablet.

56. **The model picker sits in the agent's input, like the Claude app's.** The owner asked for a way
    to pick the model in the input, in Home's ask bar and in the conversation (as a sheet and
    expanded). #35's chips on the status line were small and easy to miss; they move into the input
    as the model's name with a ⌄ next to the mic (`ui/ModelPicker.kt`), in Home's ask bar (idle and
    with a draft) and in the conversation's text box. A tap opens a sheet: the models dsh offers,
    under their provider, the current one checked; "Thinking" for models with reasoning effort;
    and "Models and keys" to Settings. A pick is #35's `session/set_config_option`, so nothing
    restarts, the conversation notes "model → …", and the choice stays with the session. With no
    main model the button reads "On-phone" and the sheet offers "Add a main model". The quick lane
    is unchanged: the router still sends quick things to the on-phone model, and the sheet says so.
    Checked on the Yoga Tab (image 10) against the Mac's Ollama: five models listed, qwen3:14b →
    qwen3:4b from Home, shown in the conversation in both sizes, kept across a framework restart.

57. **Settings sheets and the nav buttons cover the whole screen.** The owner pointed out that a
    Settings sheet's shade covered only Settings' centred column, then (with a Compose `Dialog`)
    left light bands at the top and bottom: Compose sizes a dialog's window inside the system bars,
    whatever its flags. Settings sheets (`GlassSheet`) now register with `SheetLayer`, drawn by
    `MainActivity` at the shell's root above every screen, so the shade fills the edge-to-edge
    window and the panel is centred, at most 760 dp wide. The last band was the taskbar: on a large
    screen Launcher3's taskbar (#42) is a window of its own with an opaque background. Origami's
    launcher overlay sets `taskbar_background` clear, and `launcher3-taskbar-clear.patch` skips
    drawing the background when it is clear (TaskbarDragLayer sets the paint's alpha itself, so a
    clear colour alone drew black). The buttons sit over the screen as on a phone; apps are still
    kept clear of them by the insets, and Android's own Settings shows its window colour there.
    The transient taskbar (gesture navigation) is unchanged. Also: Settings → Look's System /
    Light / Dark previews were 74 dp strips stretched across the row; each is now a small Home
    (clock, two cards, the ask bar) at 3:2, at most 220 dp wide, System split on the diagonal.
    Checked on the Yoga Tab (image 10, by remount pushes, which a reboot loses): the shade reaches
    every edge, Home's colours run under the buttons, the previews are in proportion.

58. **Tool calls wait as long as the person does; a silent turn is noticed.** The first run of the
    8-hour loop (the owner away, decision log as the record) asked qwen3-14b on the Mac for a tea
    timer and a water tracker on the Yoga Tab and found three ways the agent loop broke:
    - *The approval outlived the call.* dsh gives an MCP tool call 60 s, so `plugin_install` failed
      ("Request timed out") while its install sheet was still open; Node's HTTP client also gives
      up after 5 minutes without response headers. Origami's server now answers `tools/call` as
      an event stream (headers at once, a comment every 15 s, then the result:
      `mcp/McpHttpServer.stream`), and Kiln's dsh-acp patch gives the server named `kiln` 31
      minutes (`patch-acp-mcp-timeout.mjs`), longer than an approval (10) or `terminal_run` (30).
      Connectors keep dsh's 60 s.
    - *Orphaned sheets piled up.* Each failed call left its approval queued, so tapping Install
      answered a dead call and the next sheet appeared. A keep-alive that can't be written now
      cancels the call, and cancelling withdraws its sheet (`Approvals.ask`'s `finally`).
    - *A turn that only thought.* The model planned the plugin in its thinking and stopped: no
      reply, no tool call, and Origami sat at "ready". Origami now checks (`Timeline.silentSince`),
      asks the model once to go on (a hidden prompt, with a notice), and if it stops again says
      "The model stopped without answering. Try again, or pick another model."
    Also: the approval and plugin sheets now shade the whole screen like Settings' (#57).
    Checked on the Yoga Tab: a `tools/call` comes back as `text/event-stream`; the water tracker
    went through three self-test failures the agent fixed itself, then its install sheet.

59. **Origami has its own voice.** Google's GSI ships no text-to-speech engine, so read aloud (#52)
    and the agent's `speak` action were silent on the image. Origami now is one: `voice/OrigamiVoice`
    is a `TextToSpeechService` (English, US) that the system lists like any engine, and Origami's
    own read aloud and `phone_speak` ask for it by package when it's there (a phase 1 phone keeps
    its own engine otherwise). The voice is Kokoro-82M (Apache-2.0) as ONNX, voice `af_heart`, on
    the ONNX Runtime the app already carries. Phonemes come from misaki's US lexicons (Apache-2.0,
    183k words, `core/…/voice/G2p`) plus Origami's own rules: suffixes, compounds, acronyms spelled,
    numbers, times, money, and the words Origami says (Origami, Ori, plugin, Ollama…). No espeak-ng:
    it is GPL. A word the rules can't read is spelled out; better letter-to-sound is open.
    - *Which export.* Timed on the Yoga Tab (8 cores, 4 threads, warm): int8 0.9× real time, fp32
      and fp16 0.66×, uint8 0.49× (5.5 s of speech in 7.6 s wall time including playback start). The
      uint8 one ships (170 MB, `tts-model.lock`); dynamic int8 convolutions are slow on these cores.
      The Spark's ARM cores agree (uint8 0.12, int8 0.07: there int8 wins, so measure on the device).
    - *Start fast.* Text is cut into sentences before phonemes, so the first audio comes after
      0.8 s however long the reply; synthesis runs ahead of playback at about 0.5× real time.
    - Checked on the Yoga Tab: `pm query-services` lists Origami's engine; `phone_speak` plays; a
      sentence synthesized by the same model, played into Origami's dictation (Moonshine), came back
      word for word ("Remind me to water the plants tomorrow morning and turn on the flashlight").

60. **The conversation shows what the model is writing.** dsh-acp sends only committed messages:
    while qwen3-14b spent minutes writing a plugin, Origami showed nothing but "working". dsh does
    emit every streamed chunk (`agent/assistant-stream`); Kiln's patch (`patch-acp-stream.mjs`)
    forwards a summary of the live attempt as the vendor notification `_kiln/stream`, at most
    every 250 ms: the reply so far, the thinking's size and last words, and the tool being written
    with its size and target. Origami keeps it outside the timeline (`AgentRuntime.live`, never
    saved) and draws it after the last item: the reply streams in as text; otherwise one line,
    "∴ thinking · 2.1 KB …" or "✎ write index.html · 3.4 KB". The end frame rides the same queue as
    the committed updates, so the live row gives way to the real message without a gap.
    Checked on the Yoga Tab with qwen3-14b (habit tracker): thinking 1.6 KB → write 405 chars → 3.4 KB,
    then the install sheet; installed first time.

61. **The install test reads the page.** qwen3-14b's habit tracker passed its own `kilnSelfTest`
    and went to Home, where ticking the first habit turned its total into "NaN". Origami now
    checks what the person would see (`SCREEN_CHECK` in AgentRuntime): after the self-test it reads
    the page's text, then taps each of the first 8 buttons and checkboxes once (skipping ones that
    delete, reset or sign out) and reads it again. `NaN`, `undefined`, `[object Object]` or
    `Invalid Date` fail the install with the words around them and the control that caused it
    ("the page shows "NaN" after tapping "Morning Exercise": "…Your Daily Habits NaN Morning…""),
    the same way an undeclared capability does, so the agent sees the bug before the person does.
    The test page is headless with mocked capabilities, so the taps change nothing real. The
    agent's guide says so and asks for defaults. Checked on the Yoga Tab: re-installing that
    habit tracker now fails with the message above.

62. **Small models' edits land, and edits reach the agent that can make them.** Two things broke
    "fix my habit tracker" and "rename a habit" with qwen3-14b:
    - *apply_patch refused the patch.* The model wrote a hunk's last context line, `</html>`,
      without its leading space; dsh-fs-patch rejects the whole patch for that ("Expected a
      context (' ') … line"), and the model sent the same patch three times before giving up and
      rewriting the file. Kiln's patch (`patch-fs-patch-context.mjs`) reads a hunk line with no
      prefix as context, whole. Context still has to match the file, so a wrong guess fails at
      matching as before.
    - *The quick lane took a plugin edit.* "In my habit tracker, rename the habit Hydration to
      Drink water" had no build verb the router knew, so the 2B phone model got it, made four
      wrong `phone_data` calls and an approval nobody was there to answer, and gave up after 10
      minutes. The router now knows more verbs (rename, remove, move, replace, restyle, translate…)
      and the installed plugins' names and ids: a request naming one goes to the main agent
      unless it only opens or shows it ("open my habit tracker" stays on the phone).

63. **dsh's grep and glob work on the phone.** They run ripgrep from `@vscode/ripgrep`, whose
    npm install has no Android binary, so every search the agent tried failed ("grep could not
    start its search command (ripgrep launch failed)") and it fell back to reading files whole.
    Origami ships Termux's Android build of ripgrep 16 and its pcre2 (`node.lock`, SHA-256, like
    node): `librg.so` in the APK, and `/system/bin/kiln-rg` on the image (a `cc_prebuilt_binary`,
    since libraries next to a system APK are 0644 and can't be run). AgentRuntime passes the path
    as `KILN_RG`; `patch-ripgrep-path.mjs` makes `@vscode/ripgrep` use it. Checked on the Yoga Tab:
    "use grep to find which files in my plugins folder mention streak" lists both files with lines.

64. **A turn that ends in thinking is nudged wherever it stops, at most twice.** #58 only noticed a
    turn with nothing visible at all. gemma4:26b (on the Spark) planned, called `todo_write`, then
    thought "I'll write the code now" and stopped: not silent, so it sat at "ready" with nothing
    built. `Timeline.endedInThought` asks whether the last thing after the request (notices and
    blank replies aside) is a thought; AgentRuntime then asks the model to go on, twice at most,
    and the nudge says to write long files with `write` first and install by id. Checked on the
    Yoga Tab with gemma4:26b: nudged twice, wrote kiln.json and index.html, installed, answered;
    the tracker adds habits on Home.

65. **A todo list reads as progress, not JSON.** A tool row shows one argument after the tool's name;
    for `todo_write` that was the raw `todos` array. `core/…/timeline/ToolGist` (moved from the
    screen so it has tests) shows a todo list as "4 steps · 1 done · now: Write index.html" and any
    other array as its count. Checked on the Yoga Tab with gemma4:26b's habit tracker conversation.

66. **The guide says to write a plugin's files first, then install by id.** It used to offer
    `plugin_install({id, files})` as the way to skip the file tools. One call carrying a whole
    `index.html` is where local models stall: gemma4:26b planned exactly that and ended its turn in
    thinking (#64). The guide now says to `write` each file, `plugin_install` with only the id,
    and `edit` after a failed test; the inline form stays for a plugin of a few short files.
    Checked on the Yoga Tab with gemma4:26b: a tea timer written file by file, one `edit` fixing
    its own bug, at the install sheet after 248 s; installed and opened.

67. **The guide says a plugin's page runs only while it is on screen.** gemma4's tea timer counted
    down with `setInterval` and called `vibrate`/`notify` at zero; leaving Home for Settings
    rebuilt the page (a new WebView process), so the countdown was lost and the tea was never
    announced. The guide now says pages stop off screen, that anything due later is a `kiln.alarm`,
    and that a page saves what it needs (a timer's end time, its alarm's id) with `kiln.data` and
    resumes from it. Checked on the Yoga Tab: told "my tea timer stops when I leave Home", gemma4:26b
    rewrote it with `kiln.data` and `kiln.alarm` (and asked for the `alarm` capability); started,
    then left for Settings, the alarm rang on time ("Tea Timer · Origami alarm").

68. **An answered question's notification goes away.** Each approval also posts "Origami agent needs
    you" (for when Origami isn't on screen), and nothing withdrew it when the person answered in
    Origami: tonight's "Update Tea Timer to version 3?" stayed after the update was approved.
    `Approvals.onSettled` now cancels it when no question is left, or shows the next one. Checked on
    the Yoga Tab: a location request's notification is gone once "Don't allow" is tapped.

69. **A follow-up to a build goes to the main agent.** "Add a white tea preset too, 3 minutes"
    names no plugin and no thing to build, so it went to the quick lane, which handed it off: a
    detour on the phone's CPU before the real work. When the conversation's last turn wrote,
    edited or installed a plugin (`Timeline.lastTurnBuilt`), a request that starts with an edit
    verb (add, remove, change, make, put, use, rename, also…) now goes straight to the main
    agent. The quick verbs (turn on, set, call) still go to the phone's model. Checked on the Yoga
    Tab: "Also add a rooibos preset, 5 minutes." went to gemma4:26b directly; update sheet at 58 s.

70. **A relative alarm says when it really rings.** `alarm.set` with `inMinutes` counts from when
    it runs, after the person approves, but the sheet showed the time worked out when the
    request arrived ("for 11:21") and the result gave only `ringsAt`: approved five minutes later,
    the alarm rang at 11:27 while the on-phone model told the person "11:21 (2 minutes from now)".
    The sheet now says "in 2 minutes" for a relative time, and the result carries a `say` line
    ("It rings at 11:30 AM, in 2 minutes.") for the model to repeat. Checked on the Yoga Tab
    through the debug MCP server: "Set an alarm "tea" in 1 hour 30 minutes"; the result as above.

71. **"Hey Ori" trains end to end on the Spark.** `ml/wake/train.sh` (#44) had never finished there.
    In NVIDIA's arm64 PyTorch container: piper-phonemize's `-cross` build; openwakeword without
    its dependencies (no tflite-runtime wheel); PyTorch's own CUDA 13 wheels of torch, torchaudio
    and torchvision 2.10, pinned for the rest; the old checkpoint loading for piper's voice
    (`TORCH_FORCE_NO_WEIGHTS_ONLY_LOAD`). `oww.py` runs openWakeWord's trainer with what it lacks:
    CMUdict pronunciations for "hey," and "orrie" (its DeepPhonemizer download is gone), the two
    feature models in each new container (`feature_models.py`, also used by `prepare.py`), audio
    read with soundfile (torchaudio 2.10 needs FFmpeg's TorchCodec), and no TFLite conversion.
    `evaluate.py` runs the classifier one window at a time, as exported and as the phone does.
    First model (60,000 synthetic clips, 10 h of LibriSpeech for false wakes): recall on 4,000
    held-out synthetic clips 27% / 32% / 37% at Low / Normal / High, 0 / 0.1 / 0.4 false wakes
    an hour. Not good enough to ship; the model isn't in the app yet.

72. **A failed turn says what happened and what to do.** With the model's server unreachable the
    conversation showed dsh's "Internal error: turn failed: Connection error.: other side closed
    (UND_ERR_SOCKET)". `core/…/acp/TurnError` turns the common failures into a sentence that names
    the model and where it runs: can't reach it, key refused, busy, conversation too long, model
    missing, with the technical cause in brackets; anything else keeps its own words without the
    "Internal error: turn failed" prefix. Checked on the Yoga Tab with its model port pointed at
    nothing: "Couldn't reach kiln-gemma4-26b (127.0.0.1:11434). Check that it's running and this
    phone can reach it, then send again. (Connection error.: other side closed (UND_ERR_SOCKET))".

73. **No "needs you" notification over the sheet itself.** On our image Origami is Home, so a
    question usually arrives while it is in front, and its high-priority notification popped up
    over the very sheet that asks it. The notification is now posted only when Origami isn't in
    front, or when the person leaves with a question still open, and withdrawn when they come
    back (MainActivity tells `Kiln.inFront`). Checked on the Yoga Tab: a location request in front,
    no notification; Android's Settings opened, one; back on Home, none, and the sheet answered.

74. **The status line says the phone does the quick actions.** "ready · ⚡ on-phone" sat next to the
    main model's name (kiln-gemma4-26b, on a computer) and read as if that model ran on the phone.
    It now says "⚡ quick actions on the phone", the words Settings uses for the on-phone model.

75. **A better "hey Ori", tested on the tablet.** Four runs on the Spark, the same data (#71):

    | Run | Change | Recall Low / Normal / High | False wakes an hour |
    |---|---|---|---|
    | v1 | first model | 27% / 32% / 37% | 0 / 0.1 / 0.4 |
    | v2 | negatives weigh 500 (was 1500), aim 1 false wake an hour | 32% / 38% / 44% | 0.2 / 0.5 / 0.5 |
    | v3 | classifier 128 wide (was 32) | 42% / 47% / 50% | 0.9 / 1.2 / 1.4 |
    | v4 | 8 near-rhymes a batch (was 64: "hey Tori", "hey Rory"…) | 41% / 50% / 57% | 0.6 / 0.9 / 1.3 |

    Recall is on 4,000 held-out synthetic clips; false wakes are counted over 10 h of LibriSpeech before
    Moonshine's double check, which drops any wake whose words aren't "hey Ori". v4 ships (the listener
    is still off by default). On 24 clips in the Mac's own voices it woke on 16 at Normal: every
    American, British, Australian and Irish voice, not the two Indian English voices and one of three
    South African ones; never on 9 other sentences ("hey Tori, are you coming tonight?"). On the Yoga
    Tab, a "hey Ori, set a timer…" clip played as the listener's microphone scored 0.96 and Moonshine
    confirmed it. Next: real recordings in `ml/wake/real`, and more accents among the synthetic voices.
    `oww.py` now saves the model with its weights inside (torch's export writes them next to it).

76. **A plugin owns the whole screen, keyboard included.** An open plugin was padded inside the
    system bars but painted nothing there, so Home and the conversation sheet showed through under
    the taskbar and status bar; and nothing moved it for the keyboard, which covered a bottom input
    (gemma4's shopping list: "Add item…" hid under Origami Keyboard). The plugin's box now has the
    shell's colour under the bars and ends above the keyboard (`imePadding`). Checked on the Yoga
    Tab: the field rises above the keyboard, "milk" typed and added, the bars painted.

77. **Every `.o-item` is a row.** The kit made only `.o-list > .o-item` a flex row; gemma4 put a
    `label.o-item` (tick + name) inside a `div.o-item` (that + delete), and the tick sat above the
    name. `.o-item` is now a row wherever it is, and one inside another fills it.

78. **Origami Keyboard never asks a field and waits.** In a plugin the keyboard came up about 2 s
    after the tap (measured from screen recordings: focus at 0.8 s, keys at 2.9 s), and backspace
    would have stalled as long. The keyboard runs in Origami's process; its blocking questions
    (`getCursorCapsMode`, `getSelectedText`, `getTextBeforeCursor`) held the main thread, and the
    WebView can only answer on that thread, so each waited out Android's 2 s limit. Now
    `core/…/keyboard/EditorMirror` keeps the selection (from onUpdateSelection) and the last few
    characters (from what the keyboard typed; the field's opening text from EditorInfo) for
    backspace, the double-space full stop and dictation's leading space; shift is guessed from
    `initialCapsMode` and then asked on a background thread (Compose leaves `initialCapsMode` 0).
    On the Yoga Tab: the plugin's keyboard is up with the focus ring (40 ms apart), "eggs" typed with
    a backspace, and "hi" in the conversation still starts with a capital.

79. **"Open the shopping list" opens it, without the model.** The router keeps opening a plugin on
    the phone (#62), but the phone's 2B model didn't know which plugins there are and answered "I
    don't have a shopping list". `Router.opens` takes a request that is only "open/show/launch/start
    (my|the) X (app)" where X is one installed plugin's name or id, and the quick lane opens it
    straight away ("Opened Shopping list." · "on this phone", no model). Anything more ("…and add
    eggs") still goes to the model. On the Yoga Tab: the shopping list, tea timer and habit tracker
    opened at once. (The model was also given the installed plugins in each message; #83 took that out.)

80. **The time, as a person says it.** `phone_device_status` gave only `localTime`, an ISO string the
    phone's model read out: "It is 12:52 PM (2026-12-24T12:52:32.752679)". It now leads with `time`
    ("1:00 PM, Thursday, December 24"); "What time is it?" gets "It is 1:00 PM."

81. **Volume and calendar for the agent.** Asked to "turn the volume down", the phone's model had no
    tool for it and vibrated instead, then said the volume was down; asked for today's calendar, it
    said it had no access, while Home showed the calendar. Two broker actions: `volume` (low risk:
    `step` up/down/mute, or `level` 0–100 only when the person names one; media, ring, alarm,
    notification) and `calendar.events` (medium: the events from the start of today for 1–14 days,
    with day, start, end, location). Both answer with a `say` line, both are on `kiln.volume` /
    `kiln.calendar` for plugins, with test-run results. The first wording let the model send
    `level: 50` for "down"; with `step` first and its examples in the schema, on the Yoga Tab
    "turn the volume down", "make it louder", "turn down the volume" and "mute the phone" each moved
    the right way, and the calendar asked once and answered "There are no events on your calendar
    today." (the tablet has no calendar account: events themselves aren't checked on a device).

82. **Brightness and Wi-Fi for the agent.** On the Origami image Origami is a system app, which
    Android still lets turn Wi-Fi on and off (`setWifiEnabled` fails for other apps since Android 10)
    and preinstalled apps get `WRITE_SETTINGS`. `brightness` (low: `step` up/down, `level` only when
    named, `auto`) and `wifi` (`turn`: status, on, off; changing it is medium risk and its sheet
    warns the main model may be out of reach; status counts as `device`). A boolean `on` was tried
    first: "is wifi on?" became `on: false`, and only the approval sheet kept Wi-Fi on. On a stock
    phone both say the image is needed. On the Yoga Tab: "make the screen dimmer" 102 → 62 of 255;
    "is wifi on?" answered without a sheet; "turn off wifi" and "turn wifi back on" each asked once and
    worked. Do Not Disturb isn't here: Android keeps its policy access to itself.

83. **Stray words get a question, not an action.** After "hey Ori", noise can come back from the speech
    model as "said it" or "you", and the quick lane acted on it (device status, speaking "said it").
    Its prompt now says speech can mishear: a message that isn't a request gets a short question
    and no tool. Testing it showed #79's list of installed plugins in each message misled the 2B
    model: "said it" opened the habit tracker and "battery" answered "the Habit Tracker, Shopping
    list, and Tea Timer plugins are open". The list is gone (the direct open doesn't need it). On
    the Yoga Tab: "said it" and "you" → "What would you like me to do?"; "battery", "flashlight",
    "what time is it?", volume, timer, Wi-Fi status and "open the tea timer" as before.

84. **A check for the quick lane.** #79's plugin list broke the quick lane in a way only trying it
    showed. `scripts/test-quick-lane.sh` sends ten everyday requests to the on-phone model on the
    attached device, each in a new conversation (the "New" button: the `newConversation` extra only
    applies when Origami starts), declines every approval sheet, and checks the tool it reached or
    the answer: the time without an ISO string, battery, volume (not vibrate), brightness, Wi-Fi
    status without a sheet, a timer, the calendar, arithmetic, stray words asking back, and opening
    a plugin. On the Yoga Tab: 10 passed (volume and brightness restored after).

85. **A plugin's header names its access as the approval sheet does.** It showed the grant ids
    ("v1 · data:shopping-list vibrate"); `Capabilities.label` gives the catalog's names: "v1 · Your
    data (shopping-list) · Vibrate", "v5 · Vibrate · Notifications · Alarms and reminders · Your data
    (tea-timer)" on the Yoga Tab.

86. **The quick lane speaks only when asked.** The 2B model called `phone_speak` for plain answers
    ("3 plus 3 is 6", out loud as well as on screen). A prompt rule was tried both ways: "only when
    asked" stopped the arithmetic but also "say good morning out loud" (which then echoed the
    message's "[Thu 24 Dec 2026, 14:13]"); "when asked, call it" brought the arithmetic back. Now
    code decides: `phone_speak` is offered only when the request asks for speech ("out loud",
    "aloud", "speak", "say …"), and it sits last in the tool list so leaving it out keeps the model
    server's cached prompt prefix. An echoed date stamp is stripped from replies. The debug extra
    `newConversation` now starts a new conversation on its own too (it only did with `provider`).
    `scripts/test-quick-lane.sh` checks both cases: 12 passed on the Yoga Tab.

87. **A clear taskbar in the dark theme too.** In dark mode the taskbar drew a near-black band under
    every screen (Home, Settings, plugins), while in light mode it was clear (#57). Launcher3 has a
    separate `res/color-night-v31/taskbar_background.xml`, and an overlay of the default
    configuration doesn't reach it; the launcher overlay now has a `values-night` colour too, built
    with `--no-resource-deduping` (aapt2 drops a night value equal to the default, which is the
    entry that does the overriding) in both `aosp_prebuilt.sh` and the Soong module. On the Yoga Tab
    (overlay pushed by hand; the next image carries it): clear in dark and in light.

88. **Plugins, Activity, Settings and Edit Home use a tablet's width.** On the Yoga Tab these
    screens were narrow phone columns in a wide, mostly empty screen. Now:
    - **Plugins**: cards (3–4 across, 2 on a phone, ≤960dp) with the icon on the plugin's tint, the
      version, the manifest's description and its glance (value, text, progress); ⋯ opens details.
    - **Activity**: one panel per day (Today, Yesterday, a date), back-to-back identical entries
      folded into one row with ×N and the time range, callers by plugin name, an outcome dot, and a
      coloured label only when it wasn't a plain "allowed". Removing a plugin logged its name as the
      grant: fixed.
    - **Settings**: two columns from 760dp (models, agent, voice | look, this phone, agent runtime)
      under one heading style; the screen's cap went from 820 to 1160dp.
    - **Edit Home**: two panels ("Your phone", "Made by Origami") at ≤760dp, icon tiles, a "live" tag
      on the plugin Home runs, and on a tablet a sketch of Home that follows the switches.
    Built by three agents in parallel, one file each; checked on the Yoga Tab in light and dark.

89. **A second training voice for "hey Ori": VCTK.** piper-sample-generator ships one voice
    (LibriTTS-R, mostly American readers). `ml/wake/export_voice.py` turns a Piper training
    checkpoint into the generator file it loads (the checkpoint's VITS generator, weight norm
    removed, plus the voice's config); Piper's VCTK checkpoint (109 speakers from across the UK and
    Ireland, with a few from elsewhere; data CC BY 4.0, checkpoint MIT) exports with nothing missing.
    v4 on 327 clean VCTK "hey Ori" clips (no noise or reverb mixed in, unlike the 4,000-clip test
    set): recall 67% / 79% / 86% at Low / Normal / High. So British and Irish accents aren't where v4
    is weak; Indian English is (Mac voices, #75), and VCTK has only a handful of such speakers.
    `evaluate.py` now fetches the feature models itself (a fresh `train.sh evaluate` failed without
    them). Next: train with VCTK voices added and keep some of its speakers out for testing.

90. **Home, the conversation and the lock screen, polished for the tablet.** Three agents in
    parallel, one file each:
    - **Home** (`HomeScreen.kt`): in landscape the left pane holds the clock, the phone's widgets
      (empty ones, like "Nothing on your calendar", as one quiet line at the end) and the dock at its
      foot; the right pane is the plugin board, with up to 3 glances beside the live plugin. Glance
      values sit at the bottom of their cards, and the live plugin gets a "● Live" pill.
    - **Conversation** (`AgentScreen.kt`): your messages are bubbles on the right; tool calls are
      one-line rows (status, tool, gist) that open into input and output, and a failure shows its
      first error line; fenced code has a header, a Copy button and its own scroll; headings render;
      thoughts and plans are compact; the empty conversation's examples are in a grid; send is an
      icon button.
    - **Lock screen** (`LockActivity.kt`): on a wide landscape screen, a large clock on the left and
      the ranked stack in a right column (the first item smaller, so it doesn't outweigh the clock),
      with the ask bar centred below. Phones and portrait are as before.
    On the Yoga Tab in light and dark; `scripts/test-quick-lane.sh`: 12 passed.

91. **Call audio: the call as a live transcript, the first step to calls Origami holds itself.**
    The end state: "call my doctor and move tomorrow's appointment to next week" has Origami dial
    the clinic, talk with whoever answers, check the calendar for the event and next week's free
    time, agree on a slot, move the event and hang up. The first gap was hearing the call at all.
    - **`phone_call_audio`** (capability `call.audio`, HIGH): the approval sheet asks once per
      call ("Listen to this call and write down what's said, until it ends"). It starts listening
      on the call's own audio (VOICE_CALL, or only one side where that's all the driver gives) and
      returns the first turn. **`call_transcript`** (agent-only MCP tool) returns what was said since
      the last read, waiting up to `wait` s for the next turn; `listening` turns false when the
      call ends; **`call_stop`** ends it early. Every read is in Activity.
    - Pieces are cut at a 0.8 s pause after at least a second, or at 12 s (`core/…/voice/CallChunks`),
      and written down by dictation's Moonshine model on the phone; only words are kept, and an
      ongoing notification says "Origami is listening to this call".
    - **Agent-only** (`Capability.agentOnly`): no plugin can ask for it (the manifest check refuses
      it, and Policy denies it even if granted), so only the agent the person approved reads the call.
    - It needs `CAPTURE_AUDIO_OUTPUT`, a privileged permission now in the image's allowlist
      (granted on the Yoga Tab), and an audio driver that can capture calls; elsewhere it says so.
      The Yoga Tab has no phone line: debug builds play `files/debug-call.wav` as the call. A
      three-turn clinic call there: one approval, each turn read about 1–2 s after its speaker
      stopped, the end noticed, the notice shown only while listening. ("Tianhao" was heard as
      "Shia and Hago": names need a hint.) A failure in the listener once took Origami down; it
      now ends the session with the reason instead.
    - Still missing for the end state: speaking into the call (an audio policy that plays
      Origami's voice to the call's uplink: MODIFY_AUDIO_ROUTING and a driver that supports it, or a
      SIP call where Origami owns the audio), knowing and controlling the call (being the phone app:
      state, hang up, keypad tones for phone menus, hold), writing to the calendar, a low-latency
      turn loop for live conversation, telling the other side it's an AI assistant calling for the
      person, what it may disclose, and a live view where the person can listen in or take over.

92. **"Hey Ori" v5: trained with a second voice, and much better on accents it never heard.**
    v1–v4 were trained on one voice (LibriTTS-R, mostly American readers). v5 adds Piper's VCTK
    voice (#89): speakers 0–89 give 16,200 wake-phrase clips and 16,200 near misses
    (`ml/wake/add_voice.py`, the trainer's own phrases and settings; `export_voice.py first:end`
    keeps only some speakers), and speakers 90–108 are held out for testing (722 clean clips).
    `train.sh voices` does it between generate and augment.

    | | v4 | v5 |
    |---|---|---|
    | Held-out VCTK speakers, recall Low / Normal / High | 67% / 80% / 88% | 99% / 99.6% / 100% |
    | Noisy LibriTTS test set (4,000 clips) | 41% / 50% / 57% | 36% / 46% / 54% |
    | False wakes per hour (10 h of LibriSpeech) | 0.6 / 0.9 / 1.3 | 0.1 / 0.1 / 0.6 |
    | 24 English Mac voices × 2 phrases, woke at Normal | 47 / 48 | 47 / 48 |

    v5 at High beats v4 at Normal on both recall and false wakes. The Mac voices, played clean,
    didn't separate them: both missed only one Indian English clip ("hey Ori, what's the
    weather", v5 0.22 against v4 0.02). #75's 16 of 24 came from a different setup, so Indian
    English is not the gap it looked like there. On the Yoga Tab: score 0.85, confirmed by
    Moonshine. `cmu_words.py` now holds the CMUdict additions both scripts need.

93. **Calls Origami holds itself, over internet calling (SIP).** The end state (#91) is "call my
    doctor and move tomorrow's appointment": the agent dials, talks and listens. A cellular call
    lets an app speak into it only through some phones' audio drivers, so Origami has its own
    line first: a small SIP client in `core/…/sip` (RFC 3261 over UDP with digest sign-in, SDP,
    RTP with G.711 µ-law/A-law, keypad tones as RFC 4733 events, symmetric RTP for NAT; no STUN or
    ICE). Pure Kotlin, so it is tested on the Mac: unit tests (the RFC 2617 digest example, codec
    round trips) and `SipLiveTest` against a test PBX (`scripts/sip-test-pbx/`: Asterisk from
    Ubuntu's packages, run on the Spark). PJSIP and Linphone were left out: both GPL, and a call
    needs only these pieces.

    - `phone_call_dial` (broker action `call.dial`, capability `call.talk`: HIGH and agent-only,
      the person approves each call on the sheet, no plugin can place one) dials with the account
      in Settings → Calls by Origami (server, user, password typed by the person, encrypted like
      the DeepSeek key; the name Origami says it calls for). It waits for the greeting, then
      always says "Hi, this is Origami, an AI assistant calling for &lt;name&gt;" before the agent's
      own first sentence: the disclosure isn't the model's choice.
    - The rest of the call: `call_say` speaks with Kokoro (#59) and returns the reply once they
      pause (`CallAudio.nextTurn`: a turn often comes in several pieces), `call_keys` for phone
      menus, `call_hang_up`, and `call_transcript` as before. Their audio goes through CallAudio's
      transcript as a pushed feed (no capture permission or call driver needed).
    - The agent's guide has call manners: short spoken sentences, share only what the call needs,
      never card numbers or codes, agree to no fees, hang up if they want a human, confirm before
      goodbye.

    Checked on the Yoga Tab against the test PBX: an echo line heard back Origami's own disclosure;
    then kiln-gemma4-26b, asked to move tomorrow's appointment, held a five-turn call with a
    stand-in clinic (recorded prompts, each waiting for Origami to talk and pause): it disclosed,
    gave the name and date of birth when asked, asked for Tuesday afternoon, heard the slots and
    reported the result. Gaps it showed: turns take 10–30 s (mostly the model), far too slow for a
    person; it took "the clinic at 700" for a contact name and searched texts, data and the
    clipboard before dialling (it dialled once told it was the number); it reported success on the
    clinic's "you're all set" without repeating the new time back; the calendar isn't written yet.
    Still to do toward #91's end state: a fast turn loop, writing the calendar, a live view to
    listen in or take over, and a real provider account (the person's to create).

94. **Permission modes: Ask, Auto review, Full access.** As in desktop dsh, the person picks how the
    agent's requests are approved: a default in Settings → Agent → Permissions, and a per-conversation
    override from a chip next to the model in every input (Home's ask bar, the voice recorder, the
    conversation). The chip is a quiet shield for Ask and shows the name otherwise ("Auto review",
    "Full access" in amber), so a wider mode is never out of sight. Overrides are kept by
    conversation id, so a resumed conversation keeps its mode.

    - **Ask** is the rule so far (#3): low risk runs, medium asks once per conversation, high every time.
    - **Auto review**: a request Ask would show a sheet for is first checked by a model
      (`core/caps/AutoReview`): the person's requests in this conversation and the action, both
      fenced as data with the fence tags stripped from them, and "ALLOW: reason" or "DENY: reason"
      back. Only a clear ALLOW runs it (logged "auto review allowed", with the reason); DENY, an
      unclear answer, a timeout or no model all show the person the sheet with the reviewer's
      reason. So a weak reviewer only asks more. It uses the main model (Tidy's endpoint), or the
      on-phone model without one.
    - **Full access**: everything the agent asks for runs, logged "full access" in Activity and
      shown as live chips as before. It includes texts, calls and calls Origami holds (#93): the
      person chose it.
    - Plugins are never affected: they get only what was approved at install, and HIGH still asks.

    Checked on the Yoga Tab with kiln-gemma4-26b as the reviewer: in Auto review, "what's on my
    calendar for the next two days" read the calendar with no sheet ("directly fulfills the
    request"); a texts read sent into the same conversation was refused ("unrelated to the request
    about the calendar") and came to the sheet with that reason; in Full access the same read ran
    without one.

95. **Calls Origami holds: a fast call worker.** On #93's first clinic call each turn was a full
    agent step: 34 s from the clinic's greeting to Origami's first line, and the stand-in clinic
    (like a real receptionist) hung up. Now `phone_call_dial` takes a brief (`goal`, `facts`,
    `mayAgree`) and Origami's call worker (`core/sip/CallWorker`, `broker/SipPhone.hold`) holds
    the conversation: a short prompt on the main model's endpoint with thinking off, streamed
    (`broker/CallModel`). Each reply is a few tagged lines: SAY (spoken), KEYS (phone menus), ASK
    (a decision for the person: the call says "let me check, one moment", then "thanks for waiting"
    every 14 s, and the agent answers with `call_continue`), DONE (the outcome, after a goodbye).
    The agent gets `status` done / needs_you / ended with the transcript; an `ended` call carries a
    note that nothing was confirmed. Without a `goal` the agent still carries the call with
    `call_say` (slow; kept for cases the worker can't handle).

    What a turn waits on, and what changed:
    - **Hearing the end of their turn**: speech is cut at 0.4 s pauses into pieces of at most 4 s and
      written down as it comes; their turn ends 0.6 s after their last sound once every piece is
      written down (1.5 s when the words so far sound unfinished: "my date of birth is"). Some
      lines send no audio at all while the other side is quiet, so a timer also cuts the piece once
      nothing has arrived for 350 ms (without it, words slid into the next turn).
    - **The reply**: streamed, and each sentence is spoken as soon as its full stop arrives (not "2.30"
      or "Dr."), the next made while the first plays. A filler ("Okay, one moment") plays if no
      sentence is out after 1.8 s.
    - **The voice**: Kokoro (#59) makes speech at about real time on the Yoga Tab's CPU and can't
      stream, so a long first sentence held the first audio back 2–4 s. The worker opens with a short
      "Okay," / "Thank you." when it fits, and those openers are made ahead (with the disclosure and
      the fillers, from the moment a call is asked for, while the person reads the sheet); the
      cached opener plays at once while the rest is made. A first clause is also made on its own.
    - Calls that name a job ("call the clinic and move my appointment") go to the main agent, not the
      quick lane's plain dialer (Router).

    Measured on the Yoga Tab, stand-in clinic on line 700, kiln-gemma4-26b on the Spark, from the
    end of their turn (log tag KilnCallTime):

    | | Before (agent per turn) | Worker | + openers made ahead |
    |---|---|---|---|
    | End of their turn noticed | 3.7 s after their last sound | 0.6 s | 0.6 s |
    | First sentence written | 34 s | 0.6–1.1 s | 0.6–1.1 s |
    | First audio on the line | (they hung up first) | 1.6–4.3 s | 0.6–1.8 s (0.6 s when the reply opens with a ready-made word) |

    The first reply after the disclosure is still slower (about 5 s on the test line, which answers
    at once, while the voice is still being made): the disclosure itself plays as soon as their
    greeting ends, so they hear Origami at once. Set phrases are made one at a time, disclosure
    first (`phrase()`), so the rest never holds it up.

    The full call (greeting, disclosure, name and date of birth, the offered slots, Tuesday at 2:30,
    goodbye) now takes about 20 s of call time and ended with DONE. Gaps: no barge-in (if they talk
    over Origami it doesn't stop); the stand-in clinic is a recording that moves on at any sound,
    so it tests timing, not understanding; the calendar isn't written.

96. **Origami's own calendar.** The image has no calendar app and no account to sync one, so the
    calendar store was empty: Home said "Nothing on your calendar" and a call agent had nothing to
    move. Origami now keeps its own calendar, built in (not a plugin), in Android's calendar store
    (CalendarContract), which Home, the lock screen, the agent and plugins already read:

    - **Origami** is a local calendar (account type LOCAL) Origami creates on first use: no account,
      never leaves the device (`calendar/OrigamiCalendar`). New events go to the person's chosen
      default calendar, else to Origami's.
    - **Syncing with a service** (iCloud, Fastmail, Google: CalDAV, an account per service, next to
      Origami's in the same store) is the next step; nothing that reads the store changes. On a
      stock phone (the app version), Google's and Outlook's synced calendars are already there and
      show next to Origami's.
    - **The screen** (`ui/CalendarScreen`, Home's day card or `--es screen calendar`): a month next to
      the chosen day's events on a tablet, stacked on a phone; + adds, tapping an event edits or
      deletes it (date and time pickers); the calendars and which one takes new events.
    - **The agent**: `phone_calendar_events` now gives each event's `id` and `when`;
      `phone_calendar_add`, `phone_calendar_change` (a new `start` keeps the length) and
      `phone_calendar_remove`, under a new MEDIUM capability `calendar.write` ("Edit calendar").
      Times are local ISO (`2026-12-29T14:30`, a date alone is all day; `core/calendar/EventTime`,
      all-day events at UTC midnights as the store wants).
    - Home's day card refreshes whenever the store changes.

    Checked on the Yoga Tab: the clinic call (#95) with an appointment on Friday at 10 read the
    calendar, dialed with a brief, agreed Tuesday at 2:30 and then moved the event itself
    (`phone_calendar_change`); the screen and Home showed it at once. WRITE_CALENDAR is in the
    image's default permissions; a device flashed earlier needs `pm grant` or the screen's button.

97. **The calendar's view is a plugin; its data stays Origami's.** #96 drew the calendar natively.
    Origami has no apps: what the person looks at again is a plugin they can change by asking. So
    the data (the calendar store, sync, the agent's `phone_calendar_*` tools, Home's day card) stays
    in Origami, and the view became **Calendar**, a plugin that comes with Origami
    (`assets/bundled/calendar/`):

    - The first time it's needed (Home's day card, `--es screen calendar`) Origami copies it into
      `workspace/plugins/calendar/` and installs it like any plugin: the test, then the person
      approves "calendar" and "calendar.write". From then on it is theirs: "show a week view" is an
      ordinary plugin edit, `plugin_rollback` goes back one version and the new `plugin_reset` puts
      the original back as a new version.
    - Plugins reach the calendar through `kiln.calendar.events({from, days})`, `.calendars()`,
      `.add()`, `.change()`, `.remove()`, `.setDefault()` (new broker actions `calendar.calendars`
      and `calendar.default`; `calendar.events` takes `from` and returns `until`, `allDay`, `notes`,
      `color`). Any number of views can share the same events: each is approved separately (read
      only or read and edit), every call is in Activity, and removing a view never touches the events.
    - Its glance is the next event, for Home and the lock screen.

    Found on the Yoga Tab: in a full-screen plugin's WebView, CSS `vh` is 0 and height media
    queries match as if the page were 0 px tall (`innerHeight` is right). The kit's small-card rules
    (`max-height: 420px`) hid `.o-hide-small` on every full-screen page; they now apply only off
    `data-surface="page"`. The install test taps buttons, so a hidden form's `required` field
    failed it ("invalid form control … not focusable"): the calendar validates in script.

98. **One Origami for the Play Store and for its own image.** The app can hold Android's default-app
    roles (phone, messages, assistant) just as the image does, so both are one codebase that
    differs only where Android itself does:

    - **Features follow what the phone allows, read at run time, never the build.** `core/…/platform/Powers`
      (filled by `platform/PhonePowers`, re-read whenever Origami comes to the front) says which roles
      Origami holds, whether there is a phone line, and which of the image's privileged grants it has.
      The broker refuses an action the phone doesn't allow, with the reason (`Powers.unavailable`),
      and the agent's `phone_*` tools list only the ones it does: no `phone_call_audio` off the
      image, no `phone_sms_*` on a Play install until Origami is the messages app. `phone_device_status`
      says what Origami is on this phone.
    - **Two build variants, `os` and `play`, of the same app module.** `os` (the image, and sideloaded APKs) adds
      the privileged permissions and Origami Terminal (`src/os/AndroidManifest.xml`); `play` has
      neither and leaves the on-phone models to two fast-follow asset packs (`:phonemodel`,
      `:voicemodels`, hard links to the jniLibs made at build time). `runtime/ModelFiles` finds a
      model in the library folder, else in the packs (`EditionModels`, one file per variant).
    - **The roles are the same code on both.** The image names Origami the first holder of each
      (`KilnFrameworkOverlay`: `config_defaultDialer`, `config_defaultSms`, `config_defaultAssistant`);
      a Play install asks (Settings → This phone: Phone, Messages, Digital assistant).
      - Phone: `phone/OrigamiInCallService` (Android rings; the call's notification answers, declines
        and hangs up), `InCallActivity` (mute, speaker, keypad, hold, end; over the lock screen),
        `DialActivity` (tel: links). New actions `calls.recent` and `calls.block`.
      - Messages: texts are kept in Android's SMS store, received ones by `SmsDeliverReceiver` and
        sent ones by `messages/Sms` (only the default may write it), with a reply action on the
        notification and `MessagesActivity` for sms: links. Picture messages (MMS) aren't
        downloaded yet: the person is told one arrived.
      - Assistant: `assist/OrigamiAssistService`. Long-press Home or Power opens the conversation,
        listening, with the screen's text and a screenshot attached. `OrigamiRecognition` makes
        Origami's speech model the phone's recognizer too (an assistant must offer one).
    - **Calls Origami holds over SIP are told to Android's calling system** (`calls/SipTelecom`, a
      self-managed phone account), so a cellular call meanwhile is a second call and the system's
      controls can end it. Devices without Android's calling system skip it.

    Messages and the call screens are native, not plugins: texts hold sign-in codes, so a plugin
    would have to ask every time, and answering a call must not depend on a plugin working. What
    stays image-only: hearing cellular calls, "hey Ori" without the microphone indicator, system-wide
    colours, the approval sheet over other apps, Origami Terminal.

    Checked on an Android 16 emulator with the Play variant: the three roles taken, a text received
    (stored, notified, counted on Home) and answered from the messages screen (kept in Sent), a call
    answered and ended on Origami's screens (in the call log), a tel: link dialed, the assist gesture
    over Settings attaching "Screen · Settings" and a screenshot, and the agent's tools following
    the roles (dropping the messages role removes `phone_sms_*`). `Telephony.Sms.getDefaultSmsPackage`
    answered null right after the role changed, so Origami asks RoleManager.

    On the image (`scripts/aosp_emulator.sh`, which now checks the three roles for a new user): the
    stock Dialer is removed (`overrides`), and with Origami as the system's phone app Telecom bound
    the in-call service by the stock InCallUI's fixed class name, so calls rang with no screen.
    `KilnTelecomOverlay` names `OrigamiInCallService` (`incall_default_class`); the call then showed
    Origami's incoming-call notification.

99. **Alarms and reminders are Origami's; their screens are plugins.** Calendar's split (#96, #97)
    for the two other things a phone keeps on a schedule. What Android must do stays native:
    ringing at a time while the phone sleeps, sound on the alarm stream, a screen over the lock
    screen, Android's clock intents. What the person looks at is a plugin that comes with Origami
    (`assets/bundled/alarms`, `assets/bundled/reminders`), installed the first time it's opened, theirs to change.

    - **Alarms** (`clock/Alarms`, `core/…/clock`): a time with repeat days, a date, or a one-off to
      the second (a timer). Kept in device-protected storage and handed to Android with
      `setAlarmClock`, so they show in the status bar and still ring after a restart before the
      first unlock (the receivers, service and ringing screen are direct-boot aware and never touch
      Kiln). Ringing is a `systemExempted` foreground service (allowed to a clock holding
      USE_EXACT_ALARM) that loops the alarm sound and vibrates, with a full-screen ringing screen:
      Snooze (9 minutes) or Stop; after 10 minutes it gives up. Android's SET_ALARM, SET_TIMER,
      SHOW_ALARMS, DISMISS and SNOOZE intents go to `AlarmClockActivity`, so other apps and
      assistants use Origami's alarms. The one-shot alarms of `alarm.set` before #99 move over.
    - **Reminders** (`clock/Reminders`): a title, notes, a due date (told at 9:00) or date and time,
      a repeat (daily, weekdays, weekly, monthly, yearly), a list and a flag. A notification says
      when one is due, with Done and "In 1 hour"; a repeating one moves to its next due when
      ticked off, past any it missed.
    - The agent: `phone_alarm_list/set/change/cancel/stop` and `phone_reminders_list/add/change/
      complete/remove/clearDone`. Plugins: `kiln.alarms.*` and `kiln.reminders.*`, under the
      capabilities `alarm`, `reminders` and `reminders.write`.
    - Home's time opens Alarms; the next alarm already showed beside the date. A notification or a
      `screen` extra (`alarms`, `reminders`) opens either view.

    Checked on the Android 16 emulator (Play variant): a 25-second SET_TIMER rang on time over Home
    with the ringing screen and the alarm stream playing; Stop silenced it and turned it off. A
    weekday alarm and reminders set over MCP, the due ones notified, the repeating one moved a week
    on and its notification cleared. Both views installed through the usual sheet and their
    self-tests; a weekend alarm was added in the view, a reminder added and ticked off in the
    other. Snooze rang again 9 minutes later, and after a reboot every alarm was back with Android.
    The kit's `.o-btn` display beat the `hidden` attribute in the views: they say
    `[hidden] { display: none !important }`.

100. **A browser the agent and the person share.** Origami had none: the image removes Browser2,
    and the OS edition couldn't open a web link. The agent needs the web too (look something up,
    fill in a booking), but a browser it drives out of sight is one the person can't trust. So it is
    one set of tabs (`browser/Browser`) shown on one screen (`BrowserActivity`): the person browses
    with it like any browser (address or search, back, reload, tabs), and when the agent uses a tab
    the screen says "Origami is using this page" with **Take over**.

    - The engine is Android's WebView for now, behind what Origami needs from any engine (open,
      read, act, picture), so GeckoView or Servo can replace it without changing the tools or the
      screen. Tabs live off-screen at a phone's size when nobody's looking. No site gets the
      camera or microphone, file access is off, third-party cookies are off, and only http(s) opens.
    - What the agent sees (`assets/browser/page.js`, injected): the page's main text and its
      interactive elements, each with a ref (`e12`) to click or type into, not pixels; a screenshot
      is there for models that see images.
    - The agent: `phone_browser_open/read/tabs/click/type/scroll/back/screenshot/handoff/close`,
      agent-only capabilities `browser` (open, read) and `browser.act` (click, type), both MEDIUM.
    - **Never the agent's:** typing into a password, card, code or similar field, and sending a form
      that has one (a sign-in, a payment). page.js refuses both; the error tells the agent to call
      `phone_browser_handoff` with what the person needs to do. That brings the browser to the front
      with the ask and waits (up to 10 minutes) for **Done**. Sensitive fields read back as `••••`.
    - Taking over stops the agent's browser actions until the person hands it back.
    - Web links open here (http/https VIEW, APP_BROWSER, WEB_SEARCH), and the image makes Origami the
      default browser (`config_defaultBrowser`; `scripts/aosp_emulator.sh` checks the role).

    Checked on the Android 16 emulator (Play variant) over MCP: example.com read with its link;
    a DuckDuckGo search typed and sent into the page's own form; GitHub's sign-in page read
    (the password field marked sensitive), with typing the password and sending the form both
    refused; the hand-off showed the page with the ask and returned when Done was tapped; a redirect
    followed (Paper_crane → Orizuru) with the banner up; Take over made the next action fail
    until Hand back. WebView may only be touched on the main thread: tab url and title are kept
    from its callbacks.

    Home's ask bar is two rows on a phone (what to ask above; +, permissions, model and mic
    below), like the conversation's composer: one row was crowded.

101. **Sign-ins last and passkeys work, as in Chrome.** The browser (#100) kept cookies only while
    it ran its tabs, and passkeys were off (WebView's default).

    - Cookies are accepted, third-party ones too (Chrome's default: sign-in buttons and single
      sign-on in another site's frame need them), and written to disk after every page and when the
      screen pauses. Site storage (localStorage, IndexedDB) was already kept.
    - Tabs last across restarts (`files/browser-tabs.json`: address and title); a tab's page loads
      only when it's shown or the agent uses it.
    - Passkeys: `WebSettingsCompat.setWebAuthenticationSupport(…, WEB_AUTHENTICATION_SUPPORT_FOR_BROWSER)`
      (androidx.webkit 1.14) when the WebView has `WEB_AUTHENTICATION`, and the normal permission
      `CREDENTIAL_MANAGER_SET_ORIGIN`, so WebView asks Credential Manager for passkeys of the page's
      own site, as a browser does. Passwords fill through Android's autofill like any app.
    - **Limits.** Credential providers only answer browsers on their allowlist of privileged
      apps (Android 14+): Google Password Manager needs Google to approve Origami (a request form),
      Bitwarden and 1Password keep their own lists. Until then a passkey request finds no
      authenticator. On the image, Origami could also be its own passkey provider. Google may refuse to sign in inside a WebView; Origami
      doesn't hide that it is one.

    Checked on the Android 16 emulator (Play variant): a cookie with a day's Max-Age, a session
    cookie (no expiry, Secure, HttpOnly) and their tab were all back after a force-stop
    (httpbin.org/cookies showed both): WebView writes session cookies to disk too. WebView reported support level 2
    (for any site); webauthn.io's Register then reached WebView's authenticator lookup, which found
    none: the emulator's image has no Google services and no credential provider at all. A passkey
    made end to end still needs a phone with a provider that allows Origami.

102. **Origami on Google Play, internal testing.** The Play edition (#98) goes to testers through Google
    Play rather than a GitHub release: the bundle is ~1.5 GB (the models ride in asset packs, #98) and
    Play delivers them after a ~107 MB install.

    - Play app "Origami: AI Phone Agent", package `com.hejitech.kiln`, app ID 4973867883773005154,
      free, in the HEJI TECH LLC account. Internal testing track with the "HEJI owner" tester list;
      testers join at https://play.google.com/apps/internaltest/4699861025171750769.
    - The upload key is `~/Credentials/kiln/android-upload-keystore.jks` (+ `android-upload.env`), also
      in the GitHub secrets `KILN_ANDROID_KEYSTORE_BASE64`, `_PASSWORD`, `_KEY_ALIAS`. Play App
      Signing holds the real signing key.
    - Play only takes an app's first upload in the Play Console, and the browser tool uploads at most
      10 MB, so the first release on the track is a 6 KB placeholder (version code 1, same package and
      upload key). Every real build after it goes through the Play Developer API.
    - `scripts/play_upload.sh` builds the signed bundle (`versionCode` = minutes since 2020-01-01 UTC,
      `versionName` from `package.json`) and rolls it out to internal with the shared
      `play-publisher` service account, which may release this app to testing tracks only.
      `scripts/play_upload.mjs` does the API part: the shared `play.mjs` reads the whole bundle into
      memory and uses `fetch`, which stops waiting for an answer after 5 minutes, and Google takes
      longer than that to process 1.5 GB. It streams the file and waits as long as Google takes.
    - From this Mac, not CI, for now: a CI build would have to build the runtime and fetch the 1.1 GB
      on-phone model and the voice models on every run.

    First real build: 0.1.0, version code 3672132, released to internal on 2026-12-24 through the
    API (16 minutes to send from this Mac, then about 2 minutes of processing at Google). Play
    asked for no permission declarations on the internal track.

103. **Picture messages (MMS).** As the default messages app (#98) Origami got the carrier's "a picture
    message is waiting" push and could only say it couldn't download it. Now it fetches, keeps, shows
    and sends them.
    - Android's MMS service moves the bytes over the carrier's MMS network (its APN and MMS centre:
      `SmsManager.downloadMultimediaMessage` / `sendMultimediaMessage`, files handed over through a
      FileProvider). Origami reads and writes the PDUs itself: `core/…/mms/MmsPdu` (OMA MMS
      encapsulation over WSP's binary encoding; the notification, the retrieved message, the send
      request and the "retrieved" acknowledgement). No library: AOSP's PDU code is hidden API, and
      the open-source ports carry far more than a messages app needs.
    - Messages go into Android's MMS store (message, parts, addresses) beside the texts, so threads,
      backups and any other messages app see them. Threads and conversations merge both stores.
    - Fetched as soon as the push arrives, like most messages apps (no "tap to download"). A failed
      fetch (no mobile data) leaves a notification that retries when tapped. Pictures sent are
      scaled and compressed to at most 300 KB, the common carrier floor.
    - The agent: `phone_sms_send` takes `images` (workspace paths) for a picture message, still
      confirmed on the sheet every time; `phone_sms_read` lists picture messages with their words
      and how many pictures.
    - Checked on the SDK emulator with Android's real MMS service end to end: a debug extra
      (`mmsNotify`, base64) stands in for the carrier's WAP push (the emulator's modem drops raw
      PDUs), the download comes over the emulator's mobile data from a stand-in MMS centre on the
      Mac, and sends go to it through `files/debug-mmsc.txt`. The emulator's carrier config has MMS
      off: `cmd phone cc set-value -p enabledMMS true` (root), then `am force-stop
      com.android.mms.service`. Not yet tried with a real carrier and SIM.

104. **Origami keeps passkeys itself.** Passkeys in Origami's browser (#101) needed a credential
    provider that trusts Origami as a browser, and Google Password Manager does that only for apps
    Google has approved. Origami is now its own passkey provider: on the image it is enabled and
    primary from the first boot (`config_enabledCredentialProviderService` /
    `config_primaryCredentialProviderService` in the framework overlay); on Play the person turns it
    on in Settings → Passwords, passkeys & accounts.
    - Each passkey is a P-256 key made in the Android Keystore that never leaves the phone. With a
      screen lock it needs the lock (or a strong biometric) within 30 s of each use, which is
      WebAuthn's "user verification"; without one the passkey works on a tap and says so. What is
      kept beside it (site, account name, user handle) is in `files/passkeys.json`.
      Device-bound: not backed up or synced (BE/BS flags off), attestation "none".
    - It answers only Origami's own browser. Credential Manager gives a provider the page's origin
      only for callers on the provider's allowlist; Origami builds that list from its own signing
      certificates at run time, so debug, upload-key and Play-signed builds all work. Other apps'
      requests get no entries (that would need their Digital Asset Links checked).
    - `core/…/passkey/WebAuthn` builds the authenticator side (CBOR, authenticator data, the
      attestation object, assertions, Credential Manager's JSON), unit-tested by verifying an
      assertion the way a site does. `passkeys/OrigamiPasskeys` is the service,
      `PasskeyActivity` the confirm screen (site and account, then the screen lock).
    - The capability is `androidx.credentials.TYPE_PUBLIC_KEY_CREDENTIAL` (Jetpack's type name):
      with `android.credentials.…` the system skips the provider ("does not have the required
      capabilities").
    - Checked on the SDK emulator through Android's Credential Manager (debug extra `passkeyTest`
      create|get, which asks the way a browser does, with webauthn.io's origin): the system sheet
      offers Origami, the passkey is saved, and signing in with it returns a signed assertion.
      Not yet working inside the browser there: that emulator's WebView (AOSP's own
      `com.android.webview` 133) answers `navigator.credentials.create` with "NotSupportedError: Not
      implemented" before it reaches Credential Manager, even as the default browser. Chromium's
      WebView sends passkeys to Credential Manager on Android 14+ without Play services, so this
      is likely that WebView build. To check on the Yoga Tab's image.
    - Asking Google to allowlist Origami in Google Password Manager is still open: it's a form
      sent to Google, the owner's call.

105. **A size slider.** Settings → Look → Size, 80% to 120% in steps of 5%: smaller fits more on each
    screen, larger is easier to read. One setting scales the shell's density in `KilnTheme`
    (`ui/UiScale`), so Home's widgets, glances, cards, sheets, Settings, messages, calls, the
    browser's frame and the lock screen all follow; it applies when the slider is let go, not while
    dragging (the slider would move under the finger). Plugin pages follow through WebView's text
    zoom (their layout is the plugin's own). Origami Keyboard keeps its size: key size is about
    fingers, not content. Kept in device-protected storage so the lock screen reads it before the
    first unlock (#46). Separate from Android's own display and font size, which still apply under it.

106. **Play releases from CI.** `scripts/cut_release.sh kiln` publishes `kiln-v<version>`, and
    `kiln-play-internal.yml` builds the Play edition at that version and rolls it out to the
    internal testing track. It builds what Kiln CI builds (the dsh runtime, the on-phone model and
    the voice, speech and wake models, every download checked against its lock file and cached by
    the lock's hash), signs with the upload key from the `KILN_ANDROID_*` secrets and uploads with
    `scripts/play_upload.mjs` and the team's `PLAY_SERVICE_ACCOUNT_JSON`. Nothing is hosted
    anywhere new: the models come from where the lock files say, as on the Mac.
    `scripts/play_upload.sh` stays for an upload from the Mac between releases (same version-code
    rule, minutes since 2020, so the two never collide).

107. **The image declares Credential Manager.** Android 14 starts its Credential Manager service only
    on a device that declares `android.software.credentials`, and Google's GSI doesn't: on the Yoga
    Tab no app could reach Origami's passkey provider (androidx: "no provider dependencies found").
    The image adds the feature (`permissions/com.hejitech.kiln.credentials.xml`). Checked on image 13:
    the system sheet, Origami's Save screen, a passkey made for webauthn.io. Web pages still can't ask
    for one: the GSI's WebView is 113, which has no `PublicKeyCredential` at all (Origami's browser
    already turns WebView's WebAuthn on, #101). That needs a newer WebView in the image.

108. **Home's top sticks when scrolled (phone).** Once the clock and the phone's widgets scroll off,
    a compact copy stays at the top: a small clock and date, the widgets that have something to say
    as mini chips (empty ones are left out), and the next alarm. Its ground is Home's own sky, solid
    behind the chips and fading at its foot, so cards scrolling under it dissolve instead of meeting
    a hard edge. It is a fade, not a live blur: Compose can't blur what's behind a view without
    drawing the content twice, and the plugin cards are WebViews. A tap goes back to the top. Phone
    only: wide layouts keep the widgets in one short row.

109. **Calendar, Alarms and Reminders come installed, on Home.** Installed the first time they were
    opened (#97, #99), behind the approval sheet with "Show on Home" off, they were invisible on a
    new phone: Reminders had no way in at all. Now the first start installs each one that isn't
    there yet, without the sheet (they're Origami's own and reach only Origami's own data:
    `calendar`, `alarm`, `reminders`), and puts it on Home. Once per plugin (`plugins` prefs,
    `preinstalled`): one the person removes stays removed; one added to Origami later goes in at the
    next start. Still the person's and the agent's to change, and `plugin_reset` (which does ask)
    puts the original back. The Play edition still asks Android for calendar access the first time
    the Calendar card reads it; the image pre-grants it.

110. **Plugin cards on Home are summaries; plain words for live use.** Home's live card asked for
    `?surface=card`, but `SurfaceTarget` dropped the query, so every card ran as a full page: the
    Alarms card was a big title, a line of help and a floating +. Now the query and `#hash` reach
    the page, and the card's ground is paper like the glance cards around it (a card rule that
    redefined `--o-paper` while reading it had made it the darker `--o-paper-2`). The built-in
    plugins have real card layouts: Alarms the next two alarms and when the next one rings,
    Reminders today's first three, Calendar today's first three events, each with a small "+ New"
    in its header (clear of Home's ↗). A card has no sheets or floating buttons: `kiln.expand(hash)`
    opens the plugin full screen at `#new` or at the row tapped (`#alarm-<id>`), and the card
    reloads when that view closes, however it closes (a `visibilitychange`, which plugins already
    reload on). The agent's guide says the same for plugins it writes. The live-use chip under
    Home's clock said "alarm · alarms" in code type all day, because the Alarms card reads its own
    alarms: it now says who and what in words ("Alarms · Alarm clocks") in a tinted pill, and
    leaves out the built-in plugins reading Origami's own data, unless that use is high risk.
    Built-in plugins now follow the app: at start, one nobody has changed (still the version Origami
    installed, `plugins` prefs `bundled.<id>` = version and a hash of the files) whose files differ
    from this build's is installed again from them, without the sheet. One the person or the agent
    changed is theirs and stays as it is.

111. **Home's quiet asks and named dock.** A widget that needs a permission said "Show the weather
    here" over two lines in bold coral, the loudest thing on Home for something the person may not
    want. It now reads like the other widgets: what it would show in the dim type ("Local weather",
    "Unread texts") and a small coral "Tap to allow"; the tap still asks Android. The dock's tiles
    were emoji only, so two plugins with similar icons couldn't be told apart: each has its name
    under it, and the last tile is "All". The spacing around the carousel shrank a little so the
    dock still fits above the ask bar on a phone.

112. **A plugin's screen is one screen.** Its bar above the plugin was a white strip in a different
    colour from the page, with "v2 · Reminders · Edit reminders" in code type: a version number and
    capability names written for a developer. The bar now sits on the page's own ground: the icon on
    a small paper tile, the name, what it may use in plain words (or "No access to your phone or
    data"), and a 44 dp close button. The version is still in the plugin's menu and in Activity.
    The kit hides an empty `.o-sub`, which left a gap in pages that fill it in later.

113. **Plain screens: Plugins, Activity, Edit Home.** Their shared bar showed the main model's name in
    code type next to the title (on the plugin library it meant nothing), behind a ‹ glyph and over a
    rule. Now: a 44 dp back arrow and the title on the screen's ground, and Origami's state only when
    it isn't ready ("Starting…", "No model set"). The library drops the version beside each name and
    says "hold one for details" in words. Activity's rows put who and when on the first line and what
    happened in full under it (it was cut after three words by a code-type time range); the third
    line says how it was allowed, what it used ("Edit reminders", not `reminders.write`) and how
    often ("12 times since 10:44 PM").

114. **Small layout fixes: the date line and Edit Home's notes.** On a tablet the next alarm beside
    the date had room for "7:00" only and wrapped "AM" under it; the alarm now moves under the date
    as a whole when the column is narrow (one flow row, used by both layouts). Edit Home's section
    notes ("Most recently used first; the first one runs live") sat beside their titles and were cut
    off on a phone: they have their own line.

115. **The tablet board runs its side plugins live.** In landscape the board puts the plugin used last
    live beside a column of glances, each stretched to half the screen's height with one number at
    its foot. When each side slot is at least 200 dp tall (two on a Yoga Tab 13), the side plugins
    run live too, as their cards (#110): the next alarms with their switches, today's events. Smaller
    slots (three, or a short window) keep the glances. Three WebViews on a tablet is cheap; a phone's
    carousel still runs one.

116. **Settings in groups that say what they hold.** "This phone" had grown into a list of eleven
    unrelated rows: Android's default apps, Edit Home, the lock screen, the keyboard, the calling
    account, About you and Skills. Now "Default apps" (Home screen, Phone, Messages, Digital
    assistant, Keyboard, and Origami's own calling account), "Home and lock screen" (Edit Home, the
    lock screen and its event titles), and About you and Skills open the Agent group, since they are
    what the agent knows and can do.

117. **Origami's own screens: clear bars, a dial pad that says what it is.** Messages, the dial pad, the
    call screen and the browser asked for edge-to-edge without styles, so Android's three-button bar
    drew its white scrim under them; they now get Home's clear bars in the palette's ink
    (`ClearSystemBars`), and the alarm's dark ringing screen clear dark ones. The dial pad was a
    keypad under half a screen of nothing: it has a back arrow and "Phone" like the other screens,
    and "Enter a number" until there is one. A conversation with a bare number had its first digit
    as an avatar ("1", "5"); it gets a person.

118. **Calendar opens drawn.** Until its events arrived the Calendar showed "Month", an empty grid card
    and a bare "Today". It now draws the month at once and fills in the events when they come;
    "Nothing planned" waits until they have loaded, so it never flashes on a day that has plans.

119. **The lock screen says each thing once.** With Alarms and Calendar on every phone (#109), their
    glances repeated what the lock screen's own facts already show: "Alarm 7:00 AM" and, below it,
    "Alarms 7:00 AM". The lock screen leaves out the Alarms glance while there is a next alarm, and
    the Calendar glance while the next-event fact shows; with nothing planned, Calendar's "Free"
    still stands. The freed place goes to the next source (Reminders).
    Home's Calendar card names itself "Calendar" like the Alarms and Reminders cards, with the day
    ("Today, December 24") under it.
    The browser's empty page centres its note under its title and shows Reload only when there is a
    page to reload.

120. **A plugin's versions in words.** The plugin sheet listed "v3  12/24/26 11:01 PM" in code type
    with "run this" beside each. Now each is "Version 3" with when it was made ("Today, 11:01 PM"),
    marked "In use" or "Go back to this" (a real touch target). Only the newest three show, with
    "Show N older": built-in plugins gain a version each time Origami updates them (#110).

121. **An empty Alarms card offers a start.** On a new phone the Alarms card was a large box saying
    "No alarms yet." It now offers the two usual alarms as chips, "7:00 on weekdays" and "8:30 at
    weekends", each set with one tap (shown as soon as it's set, and changed or removed like any
    other); anything else is "+ New" or asking Origami.

122. **Nothing on never leads the lock screen.** On a new tablet the lock screen's large lead card
    said "Alarms: Off · No alarms": whatever came first in the order took the lead, empty or not.
    A glance can now say it has nothing going on (`kiln.glance({ …, quiet: true })`); the built-in
    plugins do when there's no alarm, no event coming up or nothing due. The lock screen puts quiet
    items after everything else and draws them only as rows (a pin still wins), and the composer
    sees them marked "[nothing on]". A running countdown is never quiet.

123. **The conversation in words, and one answer per question.** Tool rows named the tool's code
    ("phone device status"); a phone tool now reads as the audit log says it ("Read device status",
    `Broker.describeTool`), Origami's other tools have plain names ("Install plugin"), and the rest
    start with a capital. The status line no longer says "on-phone model" when the picker beside it
    already does. And a real bug: the JSON-RPC client handled each notification in its own
    coroutine while a response completed at once, so a turn's last message could land after
    `session/prompt` returned. The runtime then saw a turn that "stopped after thinking", nudged
    the model, and the person got the answer twice. Notifications and responses now go through one
    queue in the order they arrived (requests from dsh still run apart: an approval can wait
    minutes), which also keeps two updates from ever running out of order.

124. **Small things seen on the tablet.** A plugin's bar said "Alarms" under a plugin named Alarms:
    its line now reads "Uses alarms" ("Uses calendar · contacts"). Settings' right column on a
    tablet started lower than the left; "Look" now sits level with "Models". And Activity was
    flooded: 233 events in a day, nearly all the built-in plugins re-reading the calendar,
    reminders and alarms each time they refresh, interleaved so the adjacent-repeat merge never
    caught them. Routine use (allowed without asking, not high risk: the built-in plugins' calendar,
    alarm and reminder grants are medium) is now one row per day with its count; anything that
    asked or was refused keeps its own row in time. The agent's and Origami's own entries are named
    "Origami" rather than "agent" and "kiln". A plugin's version isn't part of who did it, so a
    bundled update mid-day doesn't split Alarms into two rows.

125. **Plugins' title lines up with its cards.** On a tablet the Plugins screen's back arrow and
    title sat at 1160 dp while its grid caps itself at 960 dp, so the title stood left of the
    cards. Both use 960 dp now.

126. **Alarms' + by its list.** On a tablet the Alarms page's list is a 720 px column in the middle
    and its + floated at the window's far right edge. It now sits at the list's right edge on a wide
    screen (and 24 px from the edge on a phone). Calendar's fills the width on a tablet, so its +
    stays where it is.

127. **The calendar's icon shows today.** Plugin icons are the emoji in kiln.json, and every calendar
    emoji draws a page dated July 17, so the Calendar plugin's tile on Home said July 17 on
    December 25. `PluginGlyph` draws any plugin icon; a calendar emoji (📅 📆 🗓️) becomes a small
    page with today's month and day, which turns over at midnight. Every place a plugin icon is
    drawn uses it (Home's dock and cards, Edit Home, Plugins, the plugin bar, Activity, and the
    lock screen's cards and rows).

128. **Numbers written the way people write them.** A text from a number with no contact showed as
    "5551234" on Home, in Messages, its notification and the call screen. `Sms.pretty` formats a
    number for the phone's country (Android's `PhoneNumberUtils`, by the network's country, then the
    SIM's, then the locale), for showing only: sending and matching keep the raw number. Senders with
    letters in them (a bank's short name) stay as they are. `Sms.who` is the contact's name, else that.

129. **A new text from Messages.** Messages listed threads and answered them, but there was no way to
    start one there: only an `sms:` link or the agent could. A New button by the title opens a To
    field that suggests contacts by name or number (Android's phone filter, when Origami may read
    contacts) and offers "Text 555-0199" for any number typed out; Go takes the first. It opens the
    thread with its text box, as a reply would.

130. **History tells conversations apart.** History listed each conversation by its first request
    only, so six "How's my battery?" rows looked the same, and its Delete removed one for good at a
    tap. Rows are now grouped by day ("Today", "Yesterday", a date) with the time, and carry
    how each one ended: `Timeline.preview`, the agent's last reply on one line with Markdown marks
    dropped, else the last notice (an on-phone conversation that needed the main model says so).
    Delete is a bin icon that turns into a red "Delete" to confirm.

131. **"Uses reminders, can edit".** The plugin bar listed each capability's label, so a plugin
    that reads and edits the same thing said it twice: "Uses reminders · edit reminders". `usesLine`
    folds an edit into the thing it edits ("Uses calendar, can edit"), names edits of something the
    plugin doesn't read ("Uses contacts, can edit calendar"), and an edit-only plugin reads "Can edit
    calendar". Reminders' empty note in its list was a bare line inside the list's padded panel,
    squashed against its edges; it is a list row now.

132. **A model that isn't there can't look on.** On a build without the on-phone model (the Play
    edition before its models arrive, a debug Play build) Settings showed Quick actions' switch on
    beside "not in this build". It now shows off and dimmed there, and tapping it does nothing.

133. **Knowledge questions go to the main model.** "Explain in one sentence what a GSI is" matched
    none of the router's main-model rules, so the on-phone 2B model answered from memory, wrongly
    ("a German standard for mechanical fasteners"), with the main model idle. Requests that explain,
    define, describe, compare or summarise, and what/who/why/how/when/where questions, go to the
    main model, unless they're about the phone or the person ("my", "I", battery, alarms, time,
    texts, storage…) or a sum ("what's 17 times 23?"). With no main model they still stay on the phone.

134. **Weather on a new phone.** Home's weather read only Android's last known location, which exists
    only once some app has asked for one, so a new or freshly flashed phone (the tablet, the
    emulator) said "No location yet" for ever. With none, Origami asks for one coarse fix (network
    first, up to 15 s, at most every 15 minutes while there's none). Location turned off says
    "Location is off". With no place name the card is "Weather", not "Here", and the row of small
    widgets is one height (the weather's high and low line made it taller than its neighbours).

135. **The ask bar floats; Home fades under it.** Home's content stopped at a hard line above the
    ask bar. On a phone the bar now floats over Home's foot and the content scrolls under it,
    fading out over the 56 dp above the bar (a `DstIn` gradient mask, `fadeBottom`), with room at
    the end to scroll everything clear of it. On a tablet both panes stop above the bar (the left
    pane's dock would sit under it) and fade out over their last 40 dp instead of being cut. The
    conversation's messages fade the same way above its status line, and at the top once scrolled.

136. **Alarms' card says the day, and fills its room.** An alarm a day or more away read "Next in
    2 d 23 h"; it now reads "Next on Monday" ("tomorrow", or a date past a week), on the card, the
    glance and the lock screen (there "Next alarm · Monday"). Within a day it keeps "in 5 h 13 min". A card with one alarm also
    offers the usual start it doesn't have yet ("+ 8:30 at weekends"), one tap, as the empty card does.

137. **A thread reads like a chat.** A conversation in Messages hung from the top of the screen and
    its bubbles mixed times and dates with no day between them. Texts now sit at the foot by the
    text box, a "Today" / "Yesterday" / date heading marks each day, and bubbles carry only the
    time. A new thread says "No texts with 555-0199 yet." where the first text will appear; that
    note, and the list's "No texts yet.", wait until the texts have been read, so they never flash.

138. **A dialer like a phone's.** The dial pad was digits on an empty screen. Keys now carry their
    letters (ABC … WXYZ) and a long press on 0 types "+"; the number is formatted as it's typed
    (`Sms.pretty`); and while nothing is typed the space above the keypad lists the last eight
    numbers called or calling (the call log, which the phone role may read), missed ones in red,
    with who and when. A tap puts the number in, ready to call: it doesn't dial.

139. **Make one from Plugins.** The list of what Origami made had no way to make another: that took
    knowing to go back to Home and ask. A "New plugin" tile ends the grid (and a "Make one" button
    the empty list); it starts a fresh conversation, the current one kept in History, opened on its
    build suggestions. The "hold one for details" hint is gone (every card has its ••• menu), and
    narrow cards put a glance's note under its value instead of cutting it short.

140. **A thought's preview says what it decided.** Collapsed "Thought" rows previewed the thought's
    first line, which local models spend restating the request ("Okay, the user is asking, 'How's
    my battery?'"). `ThoughtGist` picks the last real sentence instead, usually the decision ("I'll
    generate the tool call for device status"): filler openers dropped, second thoughts ("Wait, …")
    and restatements skipped, tool ids written as words. Opening the row still shows it all.

141. **An answered call gets out of the way.** The call's notification stayed a high-importance
    banner after answering and sat over the call screen it opens, covering the caller. A call in
    progress now posts on a quiet channel ("Ongoing calls": status bar and shade, no banner); only
    ringing pops up. Answer from the notification opens the call screen and answers there:
    Android 12 won't let a notification's receiver start an activity, so it had been answering
    the call with no screen. A CallStyle notification must carry a full-screen intent (Android
    refuses it otherwise); on a low-importance channel the intent neither pops up nor opens.

142. **"All apps" instead of an icon row.** Home's row of plugin icons under the cards repeated
    them: the cards already open each one. The row is gone; an "All apps" pill next to "Made by
    Origami" (beside Edit) opens the full list, on phones and tablets alike.

143. **Gesture navigation by default on the image.** Google's GSI starts in three-button navigation
    (no navigation overlay on). The image now sets `ro.boot.vendor.overlay.theme` to
    `com.android.internal.systemui.navbar.gestural` (`kiln.mk`, and `gsi_overlay.sh` writes it into
    a GSI's build.prop), the overlay Android turns on when a user is first set up, so it applies
    after a flash (every flash wipes) and Settings → System → Navigation still switches to buttons.
    Checked on the Yoga Tab (image 21): the overlay on, `navigation_mode` 2, the gesture handle in
    place of the button taskbar, a swipe up from another app goes to Origami, the edge swipe goes
    back. Over Origami's own screens a swipe up stays put (#42's patch); back and the screens' own
    arrows get you Home.

144. **Swipe up goes to Origami's Home from its own screens too.** With gesture navigation the default
    (#143), a swipe up over Origami's task did nothing (#50's patch), so from Plugins, Activity,
    Settings or an open conversation it was back or the screen's arrow. `launcher3-home-gesture.patch`
    now gives that case its own small input consumer: a swipe up past four touch slops sends the Home
    intent, and Origami, already in front, takes it as `onNewIntent` and goes to Home, closing the
    conversation (as pressing Home did). Quickstep is the recents provider, so it may start an
    activity from the background. From any other app a swipe up still goes through Quickstep as before.

145. **Smoother: a release build on the image, compiled ahead of time, less work per frame.**
    Measured on the Yoga Tab (image 22, a minute of opening the conversation, scrolling, opening
    Plugins): 37% of frames late, median 24 ms, 90th percentile 150 ms; the GPU took 8–12 ms, so
    the time went on the UI thread. `cmd package compile -m speed` alone took the median to 16 ms
    and late frames to 27%. Four changes:
    - The image carries the **release** build again (`aosp_prebuilt.sh` without `debug`): R8, and
      not debuggable, which keeps ART from optimising. The debug launch extras are gone from the
      image with it; the model is set in Settings, as a person would.
    - A **baseline profile** (`app/src/main/baseline-prof.txt`, Origami's own packages; Compose and
      AndroidX add theirs) with `androidx.profileinstaller`. On the image it ships as dex metadata
      (`Kiln.dm` next to the APK: `aosp_prebuilt.sh` copies AGP's own `.dm` for API 31+; the APK's
      `assets/dexopt/baseline.prof` is the old P format that only profileinstaller transcodes, and
      first boot ignored it), and `gsi_overlay.sh` turns the GSI's `pm.dexopt.first-boot=verify`
      into `speed-profile`, so first boot compiles the hot code (`pm art dump`: speed-profile,
      first-boot) instead of only verifying it. (The source build's `Android.bp` still has preopt off.)
    - **Home stops recomposing every second.** Its clock ticked each second and passed the time
      into every plugin card; it now changes on the minute and only while Home is resumed, and only
      a card counting down ticks each second, on its own.
    - **Plugin files are read off the UI thread.** Home and Plugins read every plugin's state and
      glance (JSON files) on each store change; `rememberRead` reads once at first composition and
      later in the background, keeping the last value meanwhile.
    After (image 25, same steps, two runs): 16–21% of frames late, median 20 ms, 90th percentile
    53–61 ms, 99th 105–117 ms (from 300). What's left is mostly opening the conversation sheet.

146. **Opening the conversation, smooth: Back never closes Origami, the sheet stays built.**
    Traced on the Yoga Tab (image 25) and on the OnePlus Open with a release APK (Origami as Home),
    opening and closing the conversation four times (`dumpsys gfxinfo` framestats, `atrace`):
    - **Back with nothing to close finished the activity.** The `BackHandler` was off on Home, so
      Back fell through to `MainActivity`, which finished; Android, Origami being Home, started it
      again: ~300 ms on the main thread rebuilding Home and the live card's WebView, every time.
      The handler is now always on: it closes what is open, and on Home it does nothing (Origami is
      the Home app) or moves the task back (opened as an app), never destroying anything.
    - **The sheet rebuilt the whole conversation in the first frame of every open** (~40 ms of
      measure/compose in one frame on the OnePlus). It's now built once, 1.5 s after Home appears,
      and kept: closed, it's measured but not placed (not drawn, not touchable). `LocalSheetActive`
      tells its contents whether it's open: read-aloud prepares on open and stops on close, Home's
      "+" attach request is taken only when open, and closing cancels a recording in its text box.
    - **Nothing animates while idle.** `StatusDot` ran its endless pulse even when not pulsing (a
      frame callback every vsync), and `LiveUse` recomposed every second with no chip to show. The
      pulse now exists only while busy and the tick only while a use is under 20 s old: Home draws
      0 frames in 10 s idle.
    Results, same steps: OnePlus, the old debug build 15.2% late, p90 36 ms, p99 105 ms (4 of 4 Backs
    rebuilt Origami); release before these changes 9.1%, 36 ms, 73 ms; after 2.6%, 8 ms, 38 ms. Yoga
    Tab (Back fix only, image 26): 26.6% late, p99 350 ms → 3.8%, 65 ms.

147. **Terminal and Browser plugins: the person's way into the agent's terminal and browser.**
    Both come with Origami (`assets/bundled/terminal`, `assets/bundled/browser`) and share the
    agent's: the same Alpine sandbox, `/workspace` and `apk` installs, and the same browser tabs.
    - **Terminal**: looks like a desktop terminal (a dark window in both themes, `you@origami:~$`
      prompt, plain scrollback, typing on the last line; the kit's colours mixed, decision #45), with
      history (↑ ↓) and failed commands' exit codes. Origami Terminal runs
      one command at a time (`sh -c`), so `terminal.run` wraps each one to report the directory it
      ended in (`TerminalScript`), and `cd` carries over; programs that take over the screen (vim,
      top) can't run. Only preinstalled where Origami Terminal is (the OS edition).
    - **Browser**: a plugin page has no network of its own, so it doesn't show pages: it searches or
      goes to an address, and lists, switches and closes the shared tabs, opening Origami's own
      browser screen (#100) to read them. Its card on Home is the search box and the first tabs.
    - **Capabilities only those plugins hold.** `terminal` and `browser.tabs` are `onlyFor` their
      plugin id: no other plugin may ask for them (the terminal reaches any host, a way around
      `net:<host>` grants), and the agent is denied them and doesn't get them as phone tools, since
      it has `terminal_*` and `phone_browser_*`. The bridge is `kiln.terminal` and `kiln.browser`.
    - Plugin WebViews size `100%` heights from the same 0 px viewport as `vh` (#97): the Terminal
      sets its window's height from `innerHeight`.
    - Found while testing: an install's test run (`kilnSelfTest`) uses the plugin's real origin, so
      what it clicked through was saved in `localStorage` and showed up in the real plugin. During a
      test run kiln.js now keeps `localStorage`/`sessionStorage` in memory. And a new action named
      `browser.tabs` had replaced the agent's own `browser.tabs` and `browser.close` (one map): the
      plugin's are `browser.list`, `browser.show` and `browser.closeTab`.

148. **A real interactive terminal: a pty in Origami Terminal, xterm.js in the Terminal plugin.**
    #147's Terminal ran one command at a time (`sh -c`) and returned its output, so nothing that
    needs a terminal could run: no ssh session, vim, top, password prompt or Ctrl-C.
    - **The pty is in Origami Terminal**, the app whose Linux user runs the shell (decision #30):
      `src/main/cpp/pty.c` (posix_openpt, a new session with the pty as controlling terminal, then
      proot → `sh -l`, or bash once installed) behind binder codes OPEN, RESIZE and HANG_UP. OPEN
      hands Origami two pipes, keys in and output out, which TerminalService copies to and from the
      pty: Origami never holds the other app's pty itself. Origami closing its end hangs up.
    - **One shell that outlives the page** (`term/Shell`): Origami keeps the session and the last
      256 KB it printed. The plugin attaches when it opens and gets that first, so a reopened
      Terminal shows the screen it left, with whatever ran meanwhile. `exit` ends it; the next key
      starts a new one. It ends with Origami's process.
    - **Its own channel, not the broker per key.** `terminal.open` is a broker call (the
      `terminal` capability, only the Terminal plugin's, #147; checked and logged once). Then
      Surfaces streams output into that page (batched per frame, base64) and takes keys back
      through `KilnNative.termWrite`, so typing doesn't fill the activity log.
    - **xterm.js 6** (MIT, `bundled/terminal/vendor/`, its CSS recoloured with the kit's variables)
      in the dark desktop-style window, with a key bar: esc, tab, sticky ctrl and alt, arrows
      (application cursor mode aware), `- / | ~`. The shell's prompt sets the window title to the
      folder. Home's card shows the last lines the full view saw; Home runs no shell.
    - **Android in the way, and how:** /proc/stat, loadavg, uptime, version and vmstat are hidden
      from apps, so top failed; TerminalService binds stand-ins with the real CPU count, uptime and
      kernel, as Termux's distributions do (CPU times and load are fixed). Text that arrives without
      a key press (a hardware keyboard, the keyboard's space) came as keydown 229 plus an input
      event, and xterm.js sent it twice; terminal.js sends that once and leaves Gboard's word
      compositions to xterm.js. Built-in plugins may now have folders (`Kiln.bundledFiles` walks).
    - Checked on the OnePlus: typing with Gboard (with backspace) and injected keys, `top` live, `vi`
      editing and saving, Ctrl-C from the key bar, `/dev/pts/0`, resize following the keyboard
      (21 → 40 rows), hidden input (`stty -echo; read`), OpenSSH 10.6 installed and running, the
      shell living on while the plugin was closed. An ssh login to another machine wasn't tried.

149. **Origami Keyboard: a split keyboard on wide screens, and a real Delete key on empty fields.**
    - **Split.** On a screen wider than 700 dp (the tablet, a foldable's inner screen, a phone held
      sideways) the strip above the keys has **Split** / **Join**. Split puts the two halves at the
      screen's edges, each about a third of the width, and leaves the middle clear, for typing with
      two thumbs while holding it. `Layouts.split` (core, tested) cuts each row where the halves come
      closest to even, the left taking the extra key on a tie (q w e r t | y u i o p,
      a s d f g | h j k l, ⇧ z x c v | b n m ⌫), and puts half a space bar on each side; every layer
      splits by the same rule. A half's short rows keep to its outer edge. The choice is kept in the
      keyboard's device-protected prefs (`split`), so it holds before the first unlock too; narrow
      screens always show the whole keyboard.
    - **Delete with nothing before the cursor** sends a real Delete key (as other keyboards do)
      instead of `deleteSurroundingText`, which does nothing there. The Terminal plugin's xterm.js
      (#148) keeps no text in its field, so backspace did nothing in it with the Origami Keyboard.
    - Checked on the emulator (landscape): Split and Join, typing across both halves, the symbols
      layer split. On the tablet with image 31.

150. **The on-phone model downloads on first use; the image doesn't carry it.**
    - **Why.** Origami ships like GrapheneOS (people flash it onto a Pixel from a web installer that
      reads a file they downloaded from GitHub Releases), and a release file must stay under 2 GiB.
      The 1.1 GB model would push the image over that, and every update would carry it although it
      rarely changes. The owner chose to download it when it's first needed.
    - **Where from.** The same blob `runtime/phone-model.lock` pins: Liquid AI's LFM3 Omni 2B
      (Q4_K_M) from Ollama's registry, which serves blobs by digest without an account (checked:
      1,099,630,080 bytes). So we neither host nor redistribute the model. `core/…/models/PhoneModelSource`
      holds its size, SHA-256 and URLs, and a test keeps them equal to the lock.
    - **How.** `runtime/ModelDownload` writes `files/models/libkilnmodel.so.part`, resumes with an HTTP
      Range, and keeps the file only when its size and SHA-256 match; then the model server starts and
      warms as usual. `ModelFiles` finds it there after the library folder and Play's packs.
    - **When.** The first request after setup, if the model is missing: on Wi-Fi (an uncounted network)
      it starts by itself and the conversation says so; on mobile data it says how to start it
      (Settings → Quick actions → Download, beside its size). The status line shows "downloading on-phone model 34%".
      Until it's done, requests go to the main model if there is one.
    - **Which builds.** Only builds without the model: the image (`aosp_prebuilt.sh` no longer copies
      it) and an os APK built with `-PkilnSystem`. A sideloaded os APK still has the model inside, and
      the Play edition keeps its asset pack (`EditionModels.DOWNLOADS` is false there).
    - Checked on the emulator with a `-PkilnSystem` debug build: the first request started the download,
      the status line counted up, the file was checked and the quick lane then answered on the phone.

151. **Origami's site: a landing page, docs and the web installer, drawn as folding instructions.**
    - **Why.** People will install Origami themselves from a browser, so the product needs one place that
      says what it is, documents it, and installs it. Of the looks reviewed, the owner picked "Folding
      instructions" (line art, dashed folds, coral only for the active fold) and asked for the folds to move.
    - **What.** `site/`, served by its own Worker, `origami` (https://origami.hejitech.workers.dev; static
      assets only, `site/wrangler.jsonc`, deployed by Cloudflare Workers Builds on push). GitHub Pages keeps
      only Kiln's project page and internal docs, like the other projects. The site:
      `public/`: `index.html`, `docs/*.html` (14 pages) and `install/`, all written by `site/build.mjs` so the header,
      docs nav and pager stay in step. `js/fold.js` folds a sheet into Origami's boat in five real folds (each
      flap turns about its crease and shows the paper's back past halfway), then the boat fills in colour; the
      install steps are the same five folds. It stills for `prefers-reduced-motion` and only runs on screen.
    - **The installer.** Reads `site/public/releases.json` (empty until the first Pixel build: the page says so and
      lists the phones as planned). The picked file is hashed in a worker (`sha256-worker.js`, streamed in 8 MB
      slices, about 50 MB/s) and matched to a release; the phone is read over WebUSB in fastboot
      (`getvar product`, `unlocked`) and must match the file's device. Writing the image is left for the first
      release, so it's tested against a real build. Nothing is uploaded.
    - The site says plainly that there's no Pixel release yet and where Origami runs today.

152. **The site's paper moves: folds driven by scrolling, cards that unfold, page turns, a boat that sails.**
    - **Why.** The owner wants folding paper to carry the site's motion, so every animation is something paper
      does: fold, unfold, turn, float.
    - **What.** The hero's loop ends with the boat sailing off on a dashed wave and a fresh sheet sliding in, and
      the sheet tilts toward the pointer. "Install in five folds" is a pinned section where scrolling folds one
      large sheet (`Fold.mount(svg, { mode: "manual" }).at(p)`, p from 0 to 6) and lights each step in turn.
      Feature cards and table rows unfold from their top edge as they come into view, and headings draw a
      dashed crease. Moving between pages turns the page (cross-document view transitions, Chrome and Edge),
      as do the installer's steps and the light/dark switch. A small boat sails along a dashed sea above the
      footer as you scroll down the page.
    - With `prefers-reduced-motion` all of it stays still: the folds show their finished state and the pinned
      section becomes an ordinary list. Animation loops run only while their drawing is on screen.

153. **No taskbar tutorial on Origami's images.**
    - **Why.** After the first unlock, Launcher3's taskbar tutorial ("swipe up for the taskbar", then "drag
      apps to split the screen") came up over Origami's Home. It explains a dock that Origami doesn't use.
    - **What.** `aosp/patches/launcher3-no-taskbar-edu.patch` turns the tutorial off in
      `TaskbarEduTooltipController` (`isTooltipEnabled` is always false). Launcher3QuickStep stays for
      navigation (#42). Checked on the Yoga Tab with the tutorial's step reset to its first-start value.

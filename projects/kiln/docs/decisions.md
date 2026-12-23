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

// Kiln voice input: config + candidates. Each candidate's CSS is scoped to `.scr.<id>` in css/candidates.css.
(() => {
  const { icon: I, statusBar, homeBar, V } = KIT;
  const phone = (body) => `${statusBar()}${body}${homeBar()}`;

  // Kiln's Home (the Carousel), dimmed behind whatever the voice UI draws.
  const home = (dim = true) => `<div class="home ${dim ? "dim" : ""}">
      <div class="clk">11:38</div><div class="dt">Tuesday, December 22 · ⏰ 6:30</div>
      <div class="wide"></div><div class="row3"><i></i><i></i><i></i></div>
      <div class="mk">✦ Made by Kiln</div><div class="car"></div>
      <div class="dock"><i>🍵</i><i>🛒</i><i>🏃</i><i>${I("grid", 16)}</i></div></div>`;
  const askBar = (mic = "") => `<div class="ask">${I("spark", 17)}<span>Ask or build anything</span><b class="mic ${mic}">${I("mic", 18)}</b></div>`;
  const wave = (n = 28, live = true) => `<div class="wave ${live ? "on" : ""}">${Array.from({ length: n }, (_, i) => `<i style="--h:${(Math.abs(Math.sin(i * 1.7)) * 0.8 + 0.2).toFixed(2)}"></i>`).join("")}</div>`;
  const lane = (txt) => `<div class="lane">${I("bolt", 12)} ${txt}</div>`;
  const acts = () => V.actions.map((a) => `<div class="act ${a.ask ? "asks" : ""}">${I(a.icon, 15)}<span>${a.text}</span>${a.ask ? `<em>asks first</em>` : `<em class="ok">${I("check", 13)}</em>`}</div>`).join("");
  const sheet = (inner) => `<div class="scrim"></div><div class="vsheet">${inner}</div>`;

  // Table and chart shared by the design sections.
  const engineTable = { kind: "table", title: "Bundled speech models compared (sizes from the Hugging Face file listings, 2026-12-22)", head: ["Model", "Adds to the APK", "Accuracy (model card)", "Languages", "Live text"],
    rows: V.engines.map((e) => [e.name, `${e.mb} MB`, e.wer, e.langs, e.stream ? "yes" : "no, after you stop"]),
    note: "Sizes are the model files only; sherpa-onnx / ONNX Runtime adds about 15–20 MB, whisper.cpp about 3 MB. Accuracy figures are each vendor's own and on different test sets, so they compare loosely." };
  const sizeChart = { kind: "chart", title: "What each option adds to Kiln's 1.27 GB APK", type: "bar", unit: "MB", x: V.engines.map((e) => e.name.replace(/ \(.*\)/, "").replace("Moonshine v2 streaming", "Moonshine").replace(" int8", "").replace(" q5_1", "")),
    series: [{ name: "Model file", values: V.engines.map((e) => e.mb), basis: "measured", source: "Hugging Face file listings (ggml-org/LFM3-Omni-2B-GGUF, moonshine-ai, ggerganov/whisper.cpp, sherpa-onnx releases)" }] };

  // ── 0 · Today ──
  const now = {
    page: () => phone(`${home(true)}<div class="scrim"></div><div class="gdlg"><div class="gmic">${I("mic", 30)}</div><b>Speak now</b><small>Android's speech service</small></div>`),
  };

  // ── 1 · One model hears ──
  const omni = {
    listen: () => phone(`${home(true)}${sheet(`<div class="lh"><span class="pulse"></span><b>Listening</b><span class="where">${I("phone", 13)} on this phone</span></div>
        ${wave()}<div class="hint">Release to send · slide away to cancel</div>
        <div class="hold"><div class="big">${I("mic", 30)}</div><small>Hold to talk</small></div>`)}`),
    heard: () => phone(`${home(true)}${sheet(`<div class="lh"><b>Heard</b><span class="where">${I("bolt", 13)} LFM3 Omni 2B · 1.9 s</span></div>
        <div class="heard">“${V.said}”</div>${acts()}
        ${lane("on this phone · audio in, no transcript step · 4.2 s of speech")}
        <div class="two"><span class="kb">Edit text</span><span class="kb pri">Done</span></div>`)}`),
  };

  // ── 2 · Live captions ──
  const moon = {
    listen: () => phone(`${home(true)}${sheet(`<div class="lh"><span class="pulse"></span><b>Listening</b><span class="where">Moonshine · on this phone</span></div>
        <div class="lt">${V.partial[3]}<span class="cur"></span></div>
        <div class="ghost">words appear as you say them</div>
        ${wave(36)}<div class="auto"><span class="ring"></span>Sends when you pause · <b>Stop</b></div>`)}`),
    edit: () => phone(`${home(true)}${sheet(`<div class="lh"><b>Check it</b><span class="where">paused 1 s</span></div>
        <div class="lt ed">Set an alarm for six thirty and text <u>Sam</u> I'm running late</div>
        <div class="vchips"><span>Sam</span><span>Sam Lee</span><span>Pam</span></div>
        <div class="two"><span class="kb">${I("mic", 15)} Keep talking</span><span class="kb pri">Send</span></div>
        <div class="setx">${I("gear", 13)} Auto-send after a pause: <b>on</b></div>`)}`),
  };

  // ── 3 · Whisper, any language ──
  const wsp = {
    listen: () => phone(`${home(true)}${sheet(`<div class="lh"><span class="pulse"></span><b>Listening</b><span class="lang">${I("globe", 13)} Auto</span></div>
        ${wave(30)}<div class="tm">0:04</div>
        <div class="stopb">${I("stop", 22)}</div><div class="hint">Tap to stop · silence is trimmed before Whisper reads it</div>`)}`),
    lang: () => phone(`${home(true)}${sheet(`<div class="lh"><b>Heard</b><span class="lang on">${I("globe", 13)} Deutsch</span></div>
        <div class="heard">“Stell einen Wecker auf halb sieben und schreib Sam, dass ich mich verspäte”</div>
        ${lane("Whisper small · on this phone · 2.4 s")}
        <div class="act">${I("alarm", 15)}<span>Wecker 6:30</span><em class="ok">${I("check", 13)}</em></div>
        <div class="act asks">${I("chat", 15)}<span>SMS an Sam: „Ich verspäte mich“</span><em>asks first</em></div>
        <div class="langs"><span class="on">Auto</span><span>English</span><span>Deutsch</span><span>中文</span><span>+95</span></div>`)}`),
  };

  // ── 4 · Parakeet, most accurate ──
  const pk = {
    listen: () => phone(`${home(true)}${sheet(`<div class="lh"><span class="pulse"></span><b>Listening</b><span class="where">Parakeet · 25 languages</span></div>
        <div class="lt">Set an alarm for 6:30, and text Sam: "I'm running late."<span class="cur"></span></div>
        <div class="ghost">punctuation and numbers as you speak</div>${wave(36)}
        <div class="meter"><span>Model</span><b>Parakeet TDT 0.6B v3</b><span>APK</span><b>+640 MB</b></div>`)}`),
  };

  // ── 5 · Hey Kiln ──
  const hey = {
    page: () => phone(`<div class="lock"><div class="clk">11:38</div><div class="dt">Tuesday, December 22</div>
        <div class="pill"><span class="pulse"></span>Hey Kiln · listening for its name</div></div>
        ${sheet(`<div class="lh"><b>Hey Kiln</b><span class="where">heard its name</span></div>
        <div class="lt">${V.partial[2]}<span class="cur"></span></div>${wave(34)}
        <div class="hint">Stops when you stop talking</div>`)}`),
    settings: () => phone(`<div class="set"><div class="top">${I("chev", 18)}<b>Voice</b></div>
        <div class="gc"><div class="it"><div><b>Hey Kiln</b><small>Listens for its name on this phone; nothing leaves it</small></div><span class="ksw on"><i></i></span></div>
          <div class="it"><div><b>While the screen is off</b><small>Uses more battery</small></div><span class="ksw"><i></i></span></div>
          <div class="it"><div><b>Only when charging</b><small></small></div><span class="ksw on"><i></i></span></div></div>
        <div class="gc"><div class="it"><div><b>Speech model</b><small>Moonshine small · 150 MB · English</small></div>${I("chev", 15)}</div>
          <div class="it"><div><b>Microphone</b><small>Allowed · the green dot shows while Kiln listens</small></div></div></div></div>`),
  };

  // ── 6 · Talk back ──
  const talk = {
    page: () => phone(`<div class="voice"><div class="vt">Voice</div><div class="orb"><i></i><i></i><i></i></div>
        <div class="you">“What's on tomorrow, and set my alarm half an hour earlier”</div>
        <div class="kiln">${I("speaker", 15)} <span>Dentist at 3:30. Alarm moved to 6:00.</span></div>
        <div class="vcap">${I("bolt", 12)} LFM3 Omni hears and speaks · on this phone</div>
        <div class="ctl"><span>${I("x", 20)}</span><b>${I("mic", 26)}</b><span>${I("chat", 20)}</span></div></div>`),
    approval: () => phone(`<div class="voice"><div class="vt">Voice</div><div class="orb quiet"><i></i><i></i><i></i></div>
        <div class="kiln">${I("speaker", 15)} <span>I'll text Sam “I'm running late”. Check the screen.</span></div></div>
        ${sheet(`<div class="ap"><small>KILN · ASKS FIRST</small><b>Send a text to Sam?</b><p>“I'm running late”</p><div class="two"><span class="kb">Don't send</span><span class="kb pri">Send</span></div><div class="hint">Texts, calls and anything high-risk are confirmed on screen, never by voice.</div></div>`)}`),
  };

  // ── Round 2: the wave and the words inside the input panel (owner: "the same way as Claude Code mobile app") ──
  // Kiln's two input panels: Home's ask bar (HomeScreen.kt AskBar, has the mic) and the conversation's
  // Composer (AgentScreen.kt, no mic yet). Dictation happens in place: no sheet, no popup.
  const ibox = ({ text = "", cur = true, ph = "", state = "rec", t = "0:04", raw = false }) => `<div class="ibox ${state}">
      <div class="itx ${raw ? "raw" : ""}">${text || `<span class="iph">${ph}</span>`}${cur ? `<span class="cur"></span>` : ""}</div>
      <div class="irow">${state === "rec" ? `<span class="ib">${I("x", 17)}</span>${wave(34)}<span class="tmr">${t}</span><b class="ib ok">${I("check", 18)}</b>`
        : state === "fill" ? `<span class="ib">${I("x", 17)}</span><div class="shim">Writing it down…</div><b class="ib dim">${I("check", 18)}</b>`
        : `<span class="ib">${I("mic", 17)}</span><span class="grow"></span><b class="ib send">${I("arrowUp", 18)}</b>`}</div></div>`;
  const onHome = (box) => phone(`${home(false)}<div class="ihome">${box}</div>`);
  const inConvo = (box) => phone(`${home(true)}<div class="scrim"></div><div class="csheet">
      <div class="ch"><b>Conversation</b><span>${I("x", 16)}</span></div>
      <div class="msg me">Is my alarm on for tomorrow?</div>
      <div class="msg kl">Yes, 6:45. It's on for weekdays.</div>
      <div class="cbox">${box}</div></div>`);
  const tidy = `Set an alarm for <mark>6:30</mark> and text <mark>Sam</mark>: <mark>“I'm running late.”</mark>`;

  const r2 = [
    {
      id: "inlive", n: 7, name: "Live in the box", round: 2, mine: true,
      tagline: "Tap the mic: the wave runs inside the ask bar and your words type themselves into it",
      concept: "Your direction: no popup, no sheet. The ask bar (and the conversation's text box) turns into the recorder: a live wave along the bottom, and the words appear in the field as you say them, streamed by Moonshine v2. Tap ✓ to stop and the text stays there to fix or send; ✕ throws it away. Works with the phone model off; English only.",
      moves: ["Mic in both input panels: Home's ask bar and the conversation's text box (which has none today)", "While talking: ✕ · live wave · timer · ✓, the words typing into the field above", "✓ stops; the text stays in the field, editable, with the keyboard a tap away; ↑ sends", "Optional: send on ✓ directly (a Settings switch)", "Moonshine v2 streaming small, bundled (~150 MB)"],
      palette: [["Glass", "#FBF8F4"], ["Ember", "#E8743B"], ["Wave", "#E8743B"], ["Night", "#16171B"]],
      facts: { Type: "Inline dictation in AskBar + Composer", Effort: "M", Needs: "ONNX Runtime (~15 MB) + Moonshine v2 streaming small int8 (~150 MB), Silero VAD, RECORD_AUDIO, a mic in Composer" },
      render: () => onHome(ibox({ text: V.partial[3] })),
      views: [
        { name: "In a conversation", render: () => inConvo(ibox({ text: "Move it to six thirty and text Sam I'm", t: "0:03" })) },
        { name: "Stopped: fix or send", render: () => onHome(ibox({ text: V.said, state: "done", cur: true })) },
      ],
      spec: {
        today: ["HomeScreen.kt AskBar: the mic calls onMic → MainActivity.listen() → RecognizerIntent popup; the result is sent as a prompt at once.", "AgentScreen.kt Composer: BasicTextField + send/stop; no mic."],
        proposed: ["A shared Dictation state (Idle | Recording(partial, level, elapsed) | Done(text)) in voice/Dictation.kt, fed by voice/Streamer (AudioRecord 16 kHz → Moonshine v2 streaming via ONNX Runtime, 80 ms steps; level = RMS per frame for the wave).", "AskBar: tapping the mic expands the bar in place into the recording state (it becomes a text field); Composer gets the same mic and the same states.", "✓ ends the recording; the text goes into the field's TextFieldValue (cursor at the end); ↑ sends via runtime.prompt(). ✕ discards.", "Silence for ~1.5 s doesn't stop by itself (like typing, you decide), unless 'Stop on pause' is on in Settings."],
        files: ["apps/android/app/…/voice/Dictation.kt, Streamer.kt (new)", "apps/android/app/…/ui/HomeScreen.kt (AskBar becomes a field while dictating)", "apps/android/app/…/ui/AgentScreen.kt (Composer mic)", "apps/android/app/build.gradle.kts (onnxruntime-android)", "runtime/voice-model.lock (new) + build_runtime.sh", "ui/MainActivity.kt (drop RecognizerIntent)"],
        risks: ["English only.", "Moonshine small's accuracy on casual speech (AMI 12.5 WER, model card) is below LFM3 Omni's; names often come out wrong (fixable in the field).", "Mic + Moonshine + LFM3 loaded together: memory on the OnePlus to measure."],
        verify: ["OnePlus: first word on screen within ~300 ms of speaking (estimate today), real-time factor with the phone model loaded.", "Device test: start/stop dictation in both panels; ✕ leaves the field as it was."],
      },
      design: [
        { kind: "steps", title: "One dictation", steps: [
          { actor: "Person", text: "Taps the mic in the ask bar (or the conversation's text box)" },
          { actor: "Input panel", text: "Turns into the recorder in place: ✕ · wave · 0:00 · ✓" },
          { actor: "Streamer", text: "Moonshine streams words into the field as they're spoken; the wave follows the mic level" },
          { actor: "Person", text: "Taps ✓: recording stops, the text stays, editable" },
          { actor: "Person", text: "Fixes a word or not, taps ↑: it goes to the router like typed text" },
        ] },
        engineTable,
      ],
    },
    {
      id: "inomni", n: 8, name: "Words when you stop", round: 2,
      tagline: "Same panel and wave; LFM3 Omni writes the words the moment you tap ✓",
      concept: "The same in-place recorder, but the bundled LFM3 Omni does the hearing (option 1's 292 MB projector, no second speech model, many languages). While you talk only the wave moves; on ✓ the words fill in after about a second, then they're editable like typed text. More accurate and multilingual, but you don't see words while talking, and it needs the phone model on.",
      moves: ["Same ✕ · wave · timer · ✓ inside the ask bar and the text box", "While talking: 'Listening…' in the field, the wave moving", "On ✓: 'Writing it down…' for ~1–2 s (estimate), then the text appears in the field", "No second speech model: the 292 MB projector on the model Kiln already has", "Falls back to option 7's engine (or says why) when the phone model is off"],
      palette: [["Glass", "#FBF8F4"], ["Ember", "#E8743B"], ["Wave", "#E8743B"], ["Night", "#16171B"]],
      facts: { Type: "Inline dictation, transcribe on stop", Effort: "M", Needs: "mmproj-LFM3-Omni-2B-Q4_K_M.gguf (292 MB) bundled, the bundled llama.cpp reading LFM3's audio encoder (untested), RECORD_AUDIO" },
      render: () => onHome(ibox({ ph: "Listening…", cur: false })),
      views: [
        { name: "After ✓: writing it down", render: () => onHome(ibox({ ph: "", state: "fill", cur: false })) },
        { name: "Done: fix or send", render: () => onHome(ibox({ text: V.said, state: "done" })) },
        { name: "In a conversation", render: () => inConvo(ibox({ ph: "Listening…", cur: false, t: "0:02" })) },
      ],
      spec: {
        today: ["As option 7: RecognizerIntent from the ask bar only."],
        proposed: ["Same Dictation states and panel UI as option 7, plus Transcribing.", "Recorder (AudioRecord 16 kHz PCM, ≤ 60 s) → on ✓ a WAV goes to PhoneModel's llama-server (started with --mmproj) with the system prompt 'Perform ASR in English.' (or the person's language) at temperature 0 → text into the field.", "The wave is drawn from the mic level; no partial text."],
        files: ["runtime/phone-model.lock (+ projector) + build_runtime.sh", "apps/android/app/…/runtime/PhoneModel.kt (--mmproj, transcribe())", "apps/android/app/…/voice/Dictation.kt, Recorder.kt (new)", "ui/HomeScreen.kt, ui/AgentScreen.kt"],
        risks: ["Untested: whether the bundled llama.cpp (1.2.0-dev, 22089e2) reads LFM3 Omni's audio encoder; first thing to try.", "+292 MB APK and ~300 MB RAM with the projector loaded.", "Waiting after ✓ grows with the clip's length; a 20 s message may take several seconds (unmeasured)."],
        verify: ["OnePlus: seconds from ✓ to text for 3 s, 10 s and 30 s clips; 20 commands' word accuracy.", "Phone model off → falls back or explains."],
      },
      design: [engineTable],
    },
    {
      id: "inboth", n: 9, name: "Live, then tidied", round: 2,
      tagline: "Moonshine types as you talk; on ✓ LFM3 Omni rewrites it properly in place",
      concept: "Both: live words while you talk (Moonshine, like option 7), and on ✓ LFM3 Omni re-reads the same audio and replaces the draft with a clean version (numbers, names, punctuation), with the changed bits briefly highlighted. Best feel and best text; costs both models (~440 MB) and the most work.",
      moves: ["Live words in the field while talking, plain and unpunctuated", "On ✓ the draft is replaced by LFM3 Omni's version of the same audio", "Changed words flash ember for a moment so you see what was fixed", "Phone model off: the live draft just stays", "Your edits are never overwritten: tidy only runs before you touch the text"],
      palette: [["Glass", "#FBF8F4"], ["Ember", "#E8743B"], ["Fix", "#F3B27A"], ["Night", "#16171B"]],
      facts: { Type: "Inline dictation, streaming + final pass", Effort: "L", Needs: "Both option 7's Moonshine stack (~165 MB) and option 8's projector (292 MB), RECORD_AUDIO" },
      render: () => onHome(ibox({ text: "set an alarm for six thirty and text sam im running", raw: true })),
      views: [{ name: "After ✓: tidied", render: () => onHome(ibox({ text: tidy, state: "done" })) }],
      spec: {
        today: ["As option 7."],
        proposed: ["Option 7's Streamer for partial text, while the Recorder keeps the clip.", "On ✓: show the draft at once (editable), and in the background send the clip to LFM3 Omni (option 8's transcribe()); if the person hasn't edited the field yet, swap in the result and highlight the word-level diff for ~1.5 s."],
        files: ["Option 7's and option 8's files", "apps/android/app/…/voice/Tidy.kt (new: word diff + swap)"],
        risks: ["Two models in memory while dictating.", "Text changing under the person's eyes can surprise them; the highlight and the never-after-edit rule are there for that."],
        verify: ["How often tidy changes anything, and the accuracy gain over the draft on 20 commands."],
      },
      design: [sizeChart],
    },
  ];

  window.REVIEW = {
    key: "2026-12-22-kiln-voice-v1",
    dir: "reports/2026-12-22-kiln-voice",
    repo: "tianhaoz95/hejitech-apps",
    port: 8847,
    project: "projects/kiln",
    context: [
      "projects/kiln/CLAUDE.md",
      "projects/kiln/runtime/phone-model.lock (what the on-phone model bundles today: text weights, no projector)",
      "projects/kiln/runtime/scripts/build_runtime.sh (how llama.cpp's server and the model become jniLibs)",
      "projects/kiln/apps/android/app/src/main/kotlin/com/hejitech/kiln/runtime/PhoneModel.kt + QuickLane.kt",
      "projects/kiln/apps/android/app/src/main/kotlin/com/hejitech/kiln/ui/MainActivity.kt (listen(): RecognizerIntent today)",
      "projects/kiln/apps/android/app/src/main/kotlin/com/hejitech/kiln/ui/HomeScreen.kt (AskBar mic)",
    ],
    brief: "Round 2, owner: \"I would rather the sound wave and the text directly in the text input panel, the same way as Claude Code mobile app.\" Round 1 ask: \"For kiln I want voice input, with bundled on device model, research and give me proposals.\" Today the mic on Home's ask bar opens Android's RecognizerIntent: Google's speech service on most phones, which may send audio off the phone and is missing on the phase 2 AOSP image (no Google apps). Kiln already bundles LFM3 Omni 2B (text weights only, 1.10 GB Q4_K_M) and llama.cpp's server 1.2.0-dev with --mmproj support; the APK is ~1.27 GB. Research found: LFM3 Omni's own projector (vision + audio in + speech out) is 292 MB at Q4_K_M and transcribes with the system prompt 'Perform ASR in English'; Moonshine v2 streaming (34M/123M params, English, live words), Whisper (99 languages, batch), Parakeet TDT 0.6B v3 (25 European languages, most accurate, 640 MB). Nothing measured on the OnePlus yet: latencies are estimates.",
    title: "Kiln voice input",
    subtitle: "Round 2: voice inside the input panel",
    heading: "How should Kiln hear you?",
    intro: "Every option runs a speech model bundled in Kiln, on the phone, offline. Each mock shows the moment you speak, on Home; open one for its other views and its design (sizes, accuracy, how it plugs into the quick lane). Heart the ones you like, note what you'd change, crown a winner, then <b>Copy summary</b>.",
    legend: ["Sample: <b>“" + V.said + "”</b>", "Sizes: Hugging Face file listings · latencies: estimates, not yet measured on the OnePlus"],
    round: 2,
    frame: "phone",
    candidates: [
      {
        id: "now", n: 0, name: "Today", baseline: true,
        tagline: "The mic opens Android's speech popup (Google on most phones)",
        render: now.page,
      },
      ...r2,
      {
        id: "omni", n: 1, name: "One model hears", round: 1,
        tagline: "Give the bundled LFM3 Omni its ears: speech goes straight to the quick lane",
        concept: "Kiln's on-phone model is already an omni model; it ships without its audio projector. Adding that one 292 MB file lets the same model hear: hold the mic, let go, and your words go to the quick lane as audio, with no separate speech model and no transcript round-trip. Fewest moving parts and the same file also brings vision and speech output; but no live words while you talk, and it needs the phone model on.",
        moves: ["Hold the ask bar's mic to talk, release to send, slide away to cancel", "Audio goes to llama.cpp's server (--mmproj) and the quick lane in one request", "Kiln shows what it heard, then the actions (texts still ask first)", "One model file for hearing, and later seeing (camera) and speaking", "Hand-offs to the main model carry the transcript"],
        palette: [["Glass", "#FBF8F4"], ["Ember", "#E8743B"], ["Live", "#3F9B6B"], ["Night", "#16171B"]],
        facts: { Type: "Hold-to-talk sheet over Home", Effort: "M", Needs: "mmproj-LFM3-Omni-2B-Q4_K_M.gguf (292 MB) bundled; RECORD_AUDIO; check the bundled llama.cpp build reads LFM3's audio encoder" },
        render: omni.listen,
        views: [{ name: "Heard → actions", render: omni.heard }],
        spec: {
          today: ["MainActivity.listen() launches RecognizerIntent.ACTION_RECOGNIZE_SPEECH; the text goes to runtime.prompt().", "PhoneModel runs libllama-server.so --model libkilnmodel.so --jinja on 127.0.0.1 (text only; phone-model.lock notes 'no vision/audio projector')."],
          proposed: ["Bundle mmproj-LFM3-Omni-2B-Q4_K_M.gguf as jniLibs/libkilnmmproj.so (same trick as the model) and start the server with --mmproj.", "A Recorder (AudioRecord, 16 kHz mono PCM16, hold-to-talk, max 30 s) writes WAV in memory; QuickLane sends it as an input_audio content part with the user turn.", "Two modes: 'act' (audio straight into the quick lane's tool-calling turn) and 'transcribe' (system prompt 'Perform ASR in English.') for the main model and the visible 'Heard' line.", "RECORD_AUDIO joins the manifest and the phase 2 default permissions."],
          files: ["runtime/phone-model.lock (+ projector blob)", "runtime/scripts/build_runtime.sh", "apps/android/app/…/runtime/PhoneModel.kt (--mmproj)", "apps/android/app/…/runtime/QuickLane.kt (audio parts)", "apps/android/app/…/voice/Recorder.kt (new)", "apps/android/app/…/ui/HomeScreen.kt, HomeSheets.kt (hold-to-talk sheet)", "aosp/device/heji/kiln/kiln.mk (projector next to the APK)"],
          risks: ["The bundled llama.cpp (1.2.0-dev, commit 22089e2) must support LFM3 Omni's audio encoder; the model card asks for a recent build. First step: try it on the phone.", "+292 MB APK (to ~1.56 GB) and ~300 MB more RAM while the projector is loaded.", "Not streaming: nothing shows until you let go; long dictation (> 30 s) needs chunking.", "Only works with the phone model on."],
          verify: ["On the OnePlus: 20 recorded commands → transcript accuracy and seconds from release to first action.", "Phone model off → the mic falls back (or says why).", "Device test: a WAV pushed to the quick lane produces the expected tool call."],
        },
        design: [
          { kind: "flow", title: "From your voice to an action",
            today: { nodes: [{ id: "m", label: "Mic", sub: "ask bar", col: 0, row: 0, type: "ui" }, { id: "g", label: "Android speech service", sub: "Google on most phones", col: 1, row: 0, type: "external" }, { id: "r", label: "Router", sub: "quick or main", col: 2, row: 0 }, { id: "q", label: "Quick lane", sub: "LFM3 Omni (text)", col: 3, row: 0, type: "model" }],
              edges: [{ from: "m", to: "g", label: "audio" }, { from: "g", to: "r", label: "text" }, { from: "r", to: "q" }] },
            proposed: { nodes: [{ id: "m", label: "Mic", sub: "hold to talk", col: 0, row: 0, type: "ui", state: "changed" }, { id: "rec", label: "Recorder", sub: "16 kHz PCM, ≤ 30 s", col: 1, row: 0, state: "new" }, { id: "q", label: "Quick lane", sub: "LFM3 Omni + projector", col: 2, row: 0, type: "model", state: "changed" }, { id: "d", label: "Main model", sub: "dsh", col: 3, row: 1, type: "model" }, { id: "a", label: "Actions", sub: "broker, approvals", col: 3, row: 0 }],
              edges: [{ from: "m", to: "rec", state: "new" }, { from: "rec", to: "q", label: "audio", state: "new" }, { from: "q", to: "a", label: "tool calls" }, { from: "q", to: "d", label: "hand_off + transcript", state: "changed" }] } },
          engineTable, sizeChart,
        ],
      },
      {
        id: "moon", n: 2, name: "Live captions", round: 1,
        tagline: "Moonshine v2 streams your words as you speak and sends when you pause",
        concept: "A small streaming speech model just for hearing: words appear while you talk, a pause sends it, and you can fix a word before it goes. Feels the fastest and works even with the phone model off, for 80–150 MB; English only, and it's a second model next to LFM3.",
        moves: ["Tap the mic: live words in a sheet over Home", "A pause of ~1 s sends it (switchable); Stop sends at once", "Tap a word to fix it; names suggested from contacts", "Text goes to the router like typed text: quick lane or main model", "Works with the phone model off"],
        palette: [["Glass", "#FBF8F4"], ["Ember", "#E8743B"], ["Caption", "#1B1C1E"], ["Night", "#16171B"]],
        facts: { Type: "Live caption sheet, 22/500", Effort: "M", Needs: "ONNX Runtime (~15 MB) + Moonshine v2 streaming tiny (80 MB) or small (~150 MB) int8, Silero VAD (2 MB), RECORD_AUDIO" },
        render: moon.listen,
        views: [{ name: "Check before sending", render: moon.edit }],
        spec: {
          today: ["RecognizerIntent popup; no live text inside Kiln."],
          proposed: ["voice/Streamer: AudioRecord → Moonshine v2 streaming (ONNX Runtime Android, int8) in 80 ms steps → partial text StateFlow; Silero VAD ends the utterance after ~1 s of silence.", "Final text → runtime.prompt(), as if typed; the sheet shows partials, an edit state and Send.", "Model choice in Settings: tiny (fast) or small (more accurate)."],
          files: ["apps/android/app/build.gradle.kts (onnxruntime-android)", "apps/android/app/…/voice/Streamer.kt (new)", "runtime/voice-model.lock (new) + build_runtime.sh", "apps/android/app/…/ui/HomeSheets.kt (caption sheet)"],
          risks: ["English only.", "Tiny's accuracy (AMI 19.0 WER) is noticeably worse than small (12.5) on conversational speech; commands are easier than meetings.", "Two models in memory when the phone model is on (~+150 MB RAM)."],
          verify: ["OnePlus: real-time factor of tiny vs small while the phone model is loaded.", "20 commands: word accuracy and time from last word to action."],
        },
        design: [
          { kind: "steps", title: "One utterance", steps: [
            { actor: "Person", text: "Taps the mic and starts talking" },
            { actor: "Streamer", text: "Feeds 80 ms frames to Moonshine; partial words appear within ~150–300 ms (estimate)" },
            { actor: "VAD", text: "Hears ~1 s of silence and ends the utterance" },
            { actor: "Kiln", text: "Shows the final text for a moment (or the edit state), then sends it to the router" },
            { actor: "Quick lane", text: "Sets the alarm; asks before texting Sam" },
          ] },
          engineTable,
        ],
      },
      {
        id: "wsp", n: 3, name: "Any language", round: 1,
        tagline: "Whisper hears 99 languages; you tap to stop and it reads the whole clip",
        concept: "The multilingual pick: Whisper (base 57 MB or small 181 MB) through whisper.cpp, which shares llama.cpp's engine. It detects the language and the quick lane answers in it. No live words, and it can invent text on silence, so voice activity detection trims the clip first.",
        moves: ["Tap to talk, tap to stop (or stop on silence)", "Language detected and shown (Auto, or pin one)", "Silence trimmed before Whisper reads the clip", "The transcript goes to the router like typed text", "Language list in Settings → Voice"],
        palette: [["Glass", "#FBF8F4"], ["Ember", "#E8743B"], ["Globe", "#4C86D8"], ["Night", "#16171B"]],
        facts: { Type: "Timer + stop button, language chip", Effort: "M", Needs: "whisper.cpp built for Android arm64 (~3 MB, its own ggml soname), Whisper small q5_1 (181 MB) or base (57 MB), Silero VAD, RECORD_AUDIO" },
        render: wsp.listen,
        views: [{ name: "Another language", render: wsp.lang }],
        spec: {
          today: ["RecognizerIntent popup, language from the system settings."],
          proposed: ["Build whisper.cpp with the NDK as libkilnwhisper.so (its ggml renamed so it can't clash with llama.cpp's libggml.so) and a small JNI bridge.", "Recorder → VAD trim → whisper_full on the clip (language auto) → text + language → runtime.prompt().", "Settings → Voice: model (base/small), language (Auto or fixed)."],
          files: ["runtime/scripts/build_whisper.sh (new)", "apps/android/app/src/main/cpp/whisper_jni.cpp (new)", "apps/android/app/…/voice/Whisper.kt (new)", "runtime/voice-model.lock (new)"],
          risks: ["Batch only: a 5 s clip waits for the whole read (small on a phone CPU: estimate 1.5–3 s).", "Hallucinated text on silence or noise without the VAD.", "The NDK build and the ggml soname clash with the bundled llama.cpp libraries."],
          verify: ["OnePlus: base vs small seconds per 5 s clip with the phone model loaded.", "German and Chinese commands reach the quick lane and run."],
        },
        design: [engineTable, sizeChart],
      },
      {
        id: "pk", n: 4, name: "Most accurate", round: 1,
        tagline: "Parakeet TDT 0.6B: live, punctuated, 25 languages, and 640 MB",
        concept: "The accuracy pick: NVIDIA's Parakeet TDT 0.6B v3 through sherpa-onnx streams punctuated text with numbers written as numbers, in 25 European languages. One measured run on a Snapdragon 870 phone kept up with live speech (real-time factor 0.42–0.73). The cost is size: 640 MB more, on top of an APK that's already 1.27 GB.",
        moves: ["Live, punctuated text with numbers as digits", "25 European languages", "Same caption sheet and pause-to-send as Live captions", "Shown in Settings with its size", "Works with the phone model off"],
        palette: [["Glass", "#FBF8F4"], ["Ember", "#E8743B"], ["Ink", "#1B1C1E"], ["Night", "#16171B"]],
        facts: { Type: "Live caption sheet", Effort: "M", Needs: "sherpa-onnx Android (~20 MB) + Parakeet TDT 0.6B v3 int8 (640 MB), RECORD_AUDIO" },
        render: pk.listen,
        spec: {
          today: ["RecognizerIntent popup."],
          proposed: ["sherpa-onnx's Kotlin OnlineRecognizer with the Parakeet TDT 0.6B v3 int8 transducer; Silero VAD for the end of speech; same caption sheet as Live captions."],
          files: ["apps/android/app/build.gradle.kts (sherpa-onnx AAR)", "apps/android/app/…/voice/Parakeet.kt (new)", "runtime/voice-model.lock (new)"],
          risks: ["APK to ~1.93 GB; install and first launch get slower.", "The only phone measurement found is one 6-minute session on a Snapdragon 870 (RTF 0.42–0.73): it should keep up on the OnePlus, unmeasured with LFM3 loaded beside it."],
          verify: ["OnePlus: real-time factor with the phone model loaded; memory headroom."],
        },
        design: [engineTable, sizeChart],
      },
      {
        id: "hey", n: 5, name: "Hey Kiln", round: 1,
        tagline: "Hands-free: say its name, then talk (any engine underneath)",
        concept: "Adds a wake word on top of one of the engines: a tiny keyword spotter listens for 'Hey Kiln' on the phone, then the speech model takes over until you stop. Closest to a voice-first phone; costs battery, needs a visible listening indicator, and is the most work.",
        moves: ["'Hey Kiln' from Home or the lock screen (optional: screen off, only when charging)", "A pill says Kiln is listening for its name", "After the wake word: the caption sheet, stop on silence", "Settings → Voice: wake word, screen-off, speech model", "Nothing is recorded or kept until the name is heard"],
        palette: [["Glass", "#FBF8F4"], ["Ember", "#E8743B"], ["Live", "#3F9B6B"], ["Night", "#16171B"]],
        facts: { Type: "Listening pill + caption sheet + Voice settings", Effort: "L", Needs: "sherpa-onnx keyword spotter (~3–5 MB), a foreground service with microphone type, one of options 1–4, RECORD_AUDIO" },
        render: hey.page,
        views: [{ name: "Voice settings", render: hey.settings }],
        spec: {
          today: ["No hands-free voice."],
          proposed: ["A foreground service (type microphone) runs sherpa-onnx keyword spotting on 16 kHz audio with the keyword 'hey kiln'; a hit wakes the chosen speech engine and shows the caption sheet over Home or the lock screen.", "Off by default; options for screen-off and only-while-charging."],
          files: ["apps/android/app/…/voice/WakeService.kt (new)", "AndroidManifest.xml (FOREGROUND_SERVICE_MICROPHONE)", "ui/SettingsScreen.kt (Voice section)"],
          risks: ["Battery: an always-on mic and model; measure per hour.", "False wakes from TV or conversation; a custom keyword without training data is weaker.", "Android 14+ restricts starting microphone services from the background: phase 1 needs the service running from boot; phase 2 can make it a privileged system service."],
          verify: ["Battery drain per hour, screen on/off.", "False wakes over an hour of TV audio; misses over 50 spoken wakes."],
        },
      },
      {
        id: "talk", n: 6, name: "Talk back", round: 1,
        tagline: "A voice mode: Omni hears you and answers aloud; risky steps still on screen",
        concept: "Takes option 1 all the way: LFM3 Omni's projector also does speech output, so Kiln can answer out loud ('Dentist at 3:30. Alarm moved to 6:00.') in a full-screen voice mode. Approvals never go by voice: texts, calls and anything high-risk wait for a tap. Most delightful; most RAM and the least-proven path in the bundled llama.cpp.",
        moves: ["A full-screen voice mode from a long-press on the mic", "Kiln answers short quick-lane replies aloud", "Approvals show on screen and are never taken by voice", "Turn-taking: talk again to interrupt", "Same 292 MB projector as option 1"],
        palette: [["Night", "#101114"], ["Ember", "#E8743B"], ["Glow", "#F3B27A"], ["Paper", "#FBF8F4"]],
        facts: { Type: "Full-screen voice mode, orb", Effort: "L", Needs: "Option 1, plus LFM3 Omni's speech output (llama-server /tts), audio playback, RECORD_AUDIO" },
        render: talk.page,
        views: [{ name: "An approval in voice mode", render: talk.approval }],
        spec: {
          today: ["Replies are text only."],
          proposed: ["Option 1's audio input, plus the projector's audio output path: the quick lane's final reply goes to llama-server's /tts and plays through AudioTrack.", "Voice mode is a full-screen state of the conversation sheet; the transcript is kept."],
          files: ["As option 1", "apps/android/app/…/voice/Speaker.kt (new)", "apps/android/app/…/ui/VoiceMode.kt (new)"],
          risks: ["The bundled llama.cpp may not expose LFM3 Omni's speech output yet: test before building UI.", "RAM with projector + speech output; battery in long sessions.", "Never act on spoken 'yes' for high-risk actions."],
          verify: ["OnePlus: time from end of speech to first audio of the reply.", "High-risk tool calls always raise the on-screen approval sheet in voice mode."],
        },
      },
    ],
  };
})();

// Origami lock screen candidates. Each candidate draws one screen shown over Android's lock screen
// (an Activity with showWhenLocked; the system keeps the PIN and the unlock). Phone = 390×844
// (the OnePlus Open's cover screen is the same shape), tablet = the Yoga Tab 13 in landscape.
(() => {
  const { icon: I, mark, statusBar, gestureBar, now, facts: F, glances: G, agent: A, ask, lockNote, glance } = KIT;
  const screen = (wide, body) => `<div class="ls${wide ? " wide" : ""}">${statusBar()}<div class="body">${body}</div>${gestureBar()}</div>`;
  const both = (body) => ({
    render: () => screen(false, body(false)),
    views: [
      { name: "Phone, light", render: () => screen(false, body(false)), dark: false },
      { name: "Phone, dark", render: () => screen(false, body(false)), dark: true },
      { name: "Tablet, landscape", render: () => screen(true, body(true)), frame: "tablet" },
    ],
  });

  // What every candidate needs: the same plumbing, different looks.
  const SPEC = {
    today: [
      "The GSI image's lock screen is Android's own (SystemUI keyguard), set to swipe from decision #37's overlay; Origami appears only after unlock, as HOME (ui/HomeScreen.kt).",
      "Home's facts come from home/PhoneFacts (event, weather, messages, battery, alarm) and plugin glances from PluginStore (core/plugins/Glance.kt).",
      "The ask bar opens the conversation sheet; QuickLane / dsh run with the full Policy (core/caps/Policy.kt).",
    ],
    proposed: [
      "New LockActivity (showWhenLocked, turnScreenOn) started on SCREEN_ON while the keyguard is up; the system's keyguard stays underneath and keeps the PIN, biometrics and emergency call.",
      "Locked mode: facts and glances drawn with private fields hidden (message senders, event titles, glance rows) unless the person turns them on in Settings → Lock screen.",
      "The ask bar works locked: QuickLane runs with a locked Policy that allows only LOW, non-personal tools (time, weather, timers, flashlight, open camera). Anything else calls KeyguardManager.requestDismissKeyguard; on success the conversation opens unlocked with the same text, already sent.",
      "Swipe up or the lock chip = requestDismissKeyguard, then Home. Plugins never render on the lock screen: only their glances, drawn natively.",
      "Phase 1 (OnePlus, Origami as launcher) uses the same Activity; on the image it is also the system default (no stock lock screen art shows through).",
    ],
    files: [
      "projects/kiln/apps/android/app/src/main/kotlin/com/hejitech/kiln/ui/LockScreen.kt (new)",
      "projects/kiln/apps/android/app/src/main/kotlin/com/hejitech/kiln/ui/LockActivity.kt (new)",
      "projects/kiln/apps/android/core/src/main/kotlin/com/hejitech/kiln/core/caps/Policy.kt (locked mode)",
      "projects/kiln/apps/android/app/src/main/kotlin/com/hejitech/kiln/runtime/QuickLane.kt",
      "projects/kiln/apps/android/app/src/main/kotlin/com/hejitech/kiln/home/PhoneFacts.kt (private fields marked)",
      "projects/kiln/apps/android/app/src/main/kotlin/com/hejitech/kiln/ui/SettingsScreen.kt (Lock screen section)",
      "projects/kiln/apps/android/app/src/main/AndroidManifest.xml",
    ],
    risks: [
      "A screen shown over the keyguard must never leak: everything private is hidden by default, and the locked Policy is tested on its own (a tool outside the list must ask to unlock, not run).",
      "Voice while locked: the on-phone speech model runs locally, so nothing leaves the device, but it should be a choice (default on).",
      "Starting an Activity on screen-on needs care on OnePlus (background activity start limits): as HOME it is allowed; check on the device.",
      "Battery: the screen is up only while the display is; no wake locks.",
    ],
    verify: [
      "OnePlus and Yoga Tab: screen on → Origami's lock screen over the keyguard; swipe up → PIN → Home.",
      "Locked: \"what's the weather\" answers; \"read my texts\" asks to unlock, then answers after unlock in the same conversation.",
      "With a PIN set, nothing private shows (message senders, event titles, grocery rows); unit tests for the locked Policy.",
      "Emergency call and camera shortcut still work from the lock screen.",
    ],
  };
  const DESIGN = [
    { kind: "flow", title: "From screen on to an answer",
      today: { nodes: [
        { id: "k", label: "Android keyguard", sub: "clock, notifications", col: 0, row: 0, type: "ui" },
        { id: "u", label: "Unlock", sub: "swipe / PIN", col: 1, row: 0 },
        { id: "h", label: "Origami Home", sub: "HOME intent", col: 2, row: 0, type: "ui" },
        { id: "q", label: "Ask bar → QuickLane", sub: "full Policy", col: 3, row: 0 } ],
        edges: [{ from: "k", to: "u" }, { from: "u", to: "h" }, { from: "h", to: "q" }] },
      proposed: { nodes: [
        { id: "k", label: "Android keyguard", sub: "keeps PIN, underneath", col: 0, row: 0, type: "ui", state: "changed" },
        { id: "l", label: "LockActivity", sub: "showWhenLocked", col: 1, row: 0, type: "ui", state: "new" },
        { id: "q", label: "QuickLane", sub: "locked Policy", col: 2, row: 0, state: "changed" },
        { id: "d", label: "requestDismissKeyguard", sub: "PIN / face", col: 2, row: 1, state: "new" },
        { id: "h", label: "Conversation / Home", sub: "unlocked, same text", col: 3, row: 1, type: "ui" } ],
        edges: [{ from: "k", to: "l", label: "screen on", state: "new" }, { from: "l", to: "q", label: "ask", state: "new" },
          { from: "q", to: "d", label: "needs data", state: "new" }, { from: "l", to: "d", label: "swipe up", state: "new" }, { from: "d", to: "h", label: "unlocked" }] } },
    { kind: "table", title: "What shows while locked", head: ["Field", "Locked (default)", "Unlocked / allowed in Settings"], rows: [
      ["Clock, date, next alarm, battery", "shown", "shown"],
      ["Weather", "shown", "shown"],
      ["Next event", "time and \"in 7 h\" only", "title too"],
      ["Messages", "count only", "senders"],
      ["Plugin glances", "value and text", "rows too"],
      ["Agent's running task", "title and status", "and its approval sheet"],
      ["Ask bar", "time, weather, timers, flashlight, camera", "everything (Policy as today)"] ] },
  ];

  const lockChip = (t = "Swipe up to unlock") => `<div class="unlock">${I("chevup", 16)}<span>${t}</span></div>`;
  const corners = () => `<div class="corners"><span>${I("flash", 18)}</span><span>${I("camera", 18)}</span></div>`;

  const C = [];

  // ── 0. Today: Android's own lock screen on the image
  C.push({
    id: "now", n: 0, name: "Android's lock screen", baseline: true,
    tagline: "What the tablet shows today (decision #37): stock AOSP keyguard",
    ...both((w) => `
      <div class="clk"><b>7</b><b>42</b></div>
      <div class="dt">${now.date} · ${I("cloud", 14)} 4°</div>
      <div class="notis">
        <div class="n"><span class="nic">${I("msg", 14)}</span><div><b>Messages</b><small>2 new messages</small></div></div>
        <div class="n"><span class="nic">${I("cal", 14)}</span><div><b>Calendar</b><small>Event at 3:30 PM</small></div></div>
      </div>
      <div class="lk">${I("lock", 20)}</div>
      ${corners()}`),
  });

  // ── 1. Home, locked
  C.push({
    id: "home", n: 1, name: "Home, locked", round: 1,
    tagline: "Origami's Home as you know it, with the private parts folded away",
    concept: "Waking the device shows the Home you already use: clock, the day's facts, the glances, the ask bar. Only what's private is hidden until you unlock, so there's nothing new to learn. The trade-off: it barely says \"this is locked\", and on a big tablet it is the busiest of the candidates.",
    moves: ["Home's clock, facts row and glances, same order", "Private fields replaced by counts (\"2 texts\", \"4 to buy\")", "The ask bar stays at the bottom, with one quiet line about the lock", "Swipe up anywhere to unlock"],
    palette: [["Night", "#0F1A30"], ["Panel", "#1B2A47"], ["Ember", "#F2735A"], ["Paper", "#EAF2FA"]],
    facts: { Type: "Home's own: thin display clock, Inter", Effort: "M", Needs: "LockActivity, locked Policy, private fields marked in PhoneFacts" },
    ...both((w) => `
      <div class="top"><div class="clk">${now.time}</div><div class="dt">${now.dateLong}<span>${I("alarm", 13)} ${F.alarm}</span></div></div>
      <div class="facts">
        <div class="f">${I("cloud", 16)}<b>${F.weather.value}</b><small>${F.weather.sub}</small></div>
        <div class="f">${I("cal", 16)}<b>${F.event.value}</b><small>Event · ${F.event.sub}</small></div>
        <div class="f">${I("msg", 16)}<b>${F.messages.count} texts</b><small>Unlock to read</small></div>
        ${w ? `<div class="f">${I("bolt", 16)}<b>${F.battery}</b><small>Charging</small></div>` : ""}
      </div>
      <div class="lab">Made by Origami</div>
      <div class="gls">${G.map((g) => glance(g)).join("")}</div>
      <div class="bottom">${ask()}${lockNote()}</div>`),
    spec: SPEC, design: DESIGN,
  });

  // ── 2. One line
  C.push({
    id: "line", n: 2, name: "One line", round: 1,
    tagline: "A huge clock, one sentence about your day, and the ask bar",
    concept: "The on-phone model turns the facts into one sentence (with nothing private in it), so a glance at the lock screen is enough. Everything else is a question away. Calm and fast to read, but you see less at once, and the sentence is only as good as the 2B model.",
    moves: ["Clock at full width, nothing else on top", "One generated line from the facts, refreshed on screen on", "Ask bar in the middle of the screen, the first thing under your thumb", "Only a live timer gets a pill; other glances are a swipe away"],
    palette: [["Ink", "#0B1222"], ["Mist", "#EEF3F8"], ["Ember", "#F2735A"]],
    facts: { Type: "Clock 168px, weight 200", Effort: "M", Needs: "A summary prompt for the quick lane (facts in, one line out), cached per minute" },
    prefers: "dark",
    ...both((w) => `
      <div class="clk">${now.time}</div>
      <div class="dt">${now.date} · ${I("alarm", 13)} ${F.alarm}</div>
      <p class="sum">${KIT.summaryLocked}</p>
      ${ask("big", "Ask anything")}
      <div class="pill live">${I("leaf", 14)} Tea timer · <b>3:12</b></div>
      ${lockChip()}
      ${corners()}`),
    spec: SPEC, design: DESIGN,
  });

  // ── 3. Morning paper
  C.push({
    id: "paper", n: 3, name: "Morning paper", round: 1,
    tagline: "A front page for the day: masthead, headlines, columns",
    concept: "Home's paper look taken all the way: the lock screen reads like a small newspaper. The facts are headlines, glances are columns, the agent's overnight work is a \"from the workshop\" box. Distinctive and very legible on the tablet; on a phone it has to cut to two columns.",
    moves: ["Masthead with the date and the weather as the \"forecast\"", "The next event as the lead story (time only while locked)", "Glances as columns with rules between them", "The agent's unfinished task in a boxed corner", "Serif display type"],
    palette: [["Newsprint", "#F4EFE6"], ["Ink", "#1E1B17"], ["Ember", "#D9543E"], ["Night paper", "#18150F"]],
    facts: { Type: "Fraunces display + Inter", Effort: "M", Needs: "A serif font bundled in the app (~200 KB)" },
    ...both((w) => `
      <div class="mast"><span>${now.dateLong}</span><b>The Day</b><span>${I("cloud", 13)} 4° · rain from 4</span></div>
      <div class="lead"><small>Next</small><h2>3:30 PM</h2><p>An appointment this afternoon, then a pick-up at 5:15.</p></div>
      <div class="cols">${G.map((g) => `<div class="col" data-item><small>${g.name}</small><b>${g.value}</b><p>${g.text}${g.private ? " · 4 items" : ""}</p></div>`).join("")}</div>
      <div class="shop"><small>From the workshop</small><b>${A.title}</b><p>${A.status}. ${A.note}.</p></div>
      ${ask("paper", "Ask the paper")}
      ${lockChip("Swipe up to read the rest")}`),
    spec: SPEC, design: DESIGN,
  });

  // ── 4. Live stack
  C.push({
    id: "live", n: 4, name: "Live stack", round: 1,
    tagline: "Only what's running right now, as big live cards",
    concept: "The lock screen is for things in motion: a timer counting down, a bus arriving, the agent halfway through building something. Each is a large card that updates by itself; static facts shrink to one line at the top. Great when something is running; when nothing is, it falls back to the clock and the ask bar.",
    moves: ["Clock and facts squeezed into one header line", "Running glances as large cards, live countdowns and progress bars", "The agent's task as a card with its status and an \"approve after unlock\" button", "Cards stack; the newest on top"],
    palette: [["Deep", "#0A1426"], ["Card", "#17243F"], ["Ember", "#F2735A"], ["Go", "#6CC28A"]],
    facts: { Type: "Inter, tabular numbers", Effort: "M", Needs: "Glance `until` drives the countdown (exists); an \"is running\" rule per glance" },
    prefers: "dark",
    ...both((w) => `
      <div class="hdr"><b>${now.time}</b><span>${now.date}</span><span>${I("cloud", 13)} 4°</span><span>${I("alarm", 13)} ${F.alarm}</span></div>
      <div class="stack">
        <div class="card tea" data-item><div class="gh">${I("leaf", 15)} Tea timer</div><b class="big">3:12</b><small>Assam · 4 min</small><i class="pbar"><i style="width:20%"></i></i></div>
        <div class="card bus" data-item><div class="gh">${I("bus", 15)} Bus 14</div><b class="big">6 min</b><small>Elm St stop · then 21 min</small></div>
        <div class="card ag" data-item><div class="gh">${mark(15)} Origami is building</div><b>${A.title}</b><small>${A.status}</small><i class="pbar"><i style="width:60%"></i></i><span class="lbtn">${I("lock", 13)} Approve after unlock</span></div>
      </div>
      ${ask()}
      ${corners()}`),
    spec: SPEC, design: DESIGN,
  });

  // ── 5. Folds
  C.push({
    id: "folds", n: 5, name: "Folds", round: 1,
    tagline: "Private things arrive folded; unlocking opens them",
    concept: "Origami's name made literal: each fact and glance is a paper card. What's safe is flat and readable; what's private is folded corner-over, showing only its kind and count, and unfolds with a small animation when you unlock. It explains the privacy rule without a word, and no other phone looks like it. More motion and art to build.",
    moves: ["Cards as paper with a soft shadow and a folded corner", "Private cards folded in half: label + count only", "Unlock unfolds them in place (the same screen becomes Home)", "Ask bar as a paper strip"],
    palette: [["Washi", "#F6F1E7"], ["Fold", "#E4DACA"], ["Ember", "#D9543E"], ["Night washi", "#1A1814"]],
    facts: { Type: "Inter 600, clock in a light grotesk", Effort: "L", Needs: "Fold/unfold animation in Compose, card art in both themes" },
    ...both((w) => `
      <div class="clk">${now.time}</div>
      <div class="dt">${now.dateLong}</div>
      <div class="sheet">
        <div class="pc" data-item>${I("cloud", 16)}<b>4°</b><small>Rain from 4 PM</small></div>
        <div class="pc folded" data-item>${I("cal", 16)}<b>3:30 PM</b><small>Folded · 2 events</small></div>
        <div class="pc folded" data-item>${I("msg", 16)}<b>2 texts</b><small>Folded</small></div>
        <div class="pc live" data-item>${I("leaf", 16)}<b>3:12</b><small>Tea timer</small></div>
        <div class="pc" data-item>${I("bus", 16)}<b>6 min</b><small>Bus 14 · Elm St</small></div>
        <div class="pc folded" data-item>${I("cart", 16)}<b>4 to buy</b><small>Folded · Groceries</small></div>
      </div>
      ${ask("strip")}
      ${lockChip("Unlock to unfold")}`),
    spec: SPEC, design: DESIGN,
  });

  // ── 6. Ambient
  C.push({
    id: "amb", n: 6, name: "Ambient", round: 1,
    tagline: "Dark and still; a ring shows what the agent is doing",
    concept: "Built to sit on a desk or a stand (the tablet's daily life): near-black, low light, a clock inside a thin ember ring. The ring is the agent: idle, listening, working (it fills as a background task advances). Say \"Origami\" or tap the ring to ask. Most restful, least information.",
    moves: ["Near-black background, dim text, OLED-friendly", "Clock inside a ring; the ring shows the agent's state and the running task's progress", "One small line for the next event and the weather", "Tap the ring to talk; swipe up to unlock"],
    palette: [["Black", "#05070C"], ["Dim", "#5E6F88"], ["Ember", "#F2735A"]],
    facts: { Type: "Clock weight 200, all text ≤ 60% white", Effort: "M", Needs: "A dark-only design (the light theme gets a pale version); optional wake word later" },
    prefers: "dark",
    ...both((w) => `
      <div class="ring"><svg viewBox="0 0 200 200"><circle cx="100" cy="100" r="92" class="track"/><circle cx="100" cy="100" r="92" class="prog" pathLength="100" stroke-dasharray="60 100"/></svg>
        <div class="in"><b>${now.time}</b><span>${now.date}</span></div></div>
      <div class="state">${mark(13)} Building ${A.title} · ${A.status}</div>
      <div class="line">${I("cloud", 13)} 4°, rain from 4 · ${I("cal", 13)} 3:30 PM · ${I("leaf", 13)} 3:12</div>
      <div class="talk">${I("mic", 16)} Tap the ring to ask</div>
      ${lockChip()}`),
    spec: SPEC, design: DESIGN,
  });

  window.REVIEW = {
    key: "2026-12-23-kiln-lock-screen-v1",
    dir: "reports/2026-12-23-kiln-lock-screen",
    repo: "tianhaoz95/hejitech-apps",
    port: 8787,
    project: "projects/kiln",
    context: [
      "projects/kiln/CLAUDE.md",
      "projects/kiln/docs/decisions.md (#34 wide Home, #37 image defaults)",
      "projects/kiln/apps/android/app/src/main/kotlin/com/hejitech/kiln/ui/HomeScreen.kt",
      "projects/kiln/apps/android/app/src/main/kotlin/com/hejitech/kiln/ui/Theme.kt",
      "projects/kiln/apps/android/app/src/main/kotlin/com/hejitech/kiln/home/PhoneFacts.kt",
      "projects/kiln/apps/android/core/src/main/kotlin/com/hejitech/kiln/core/plugins/Glance.kt",
      "projects/kiln/apps/android/core/src/main/kotlin/com/hejitech/kiln/core/caps/Policy.kt",
    ],
    brief: "The owner asked whether Origami's lock screen can be customized, then: \"Make design candidates for the lock screen first.\" Settled: an Origami screen shown over Android's lock screen (an Activity with showWhenLocked), so the system keeps the PIN, biometrics and emergency call. It shows the clock, next alarm, facts and plugin glances, and the ask bar works while locked for harmless requests; anything personal asks to unlock and then continues. Must work on the OnePlus (Origami as launcher, phase 1) and the Yoga Tab 13 image (phase 2, landscape). Nothing private shows by default.",
    title: "Origami lock screen",
    subtitle: "6 directions + Android's lock screen today",
    heading: "Pick a lock screen",
    intro: "Each mock is live HTML: open one to see it on the phone in light and dark, and on the tablet in landscape. Every candidate shares the same rules (the system keeps the PIN; private things stay hidden until you unlock; the ask bar answers harmless questions locked), shown in the design section under each. Heart the ones you like, rate them, write what you'd change in the box under each candidate, crown a winner, then <b>Copy summary</b> and paste it to any agent.",
    legend: ["Wednesday 7:42 AM", "<b>3</b> glances", "<b>1</b> task the agent left running"],
    round: 1,
    frame: "phone",
    candidates: C,
  };
})();

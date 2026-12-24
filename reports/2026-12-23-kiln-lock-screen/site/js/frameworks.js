// Round 2 (the owner's feedback): the lock screen is in Origami's own style, shows the one most
// important glanceable thing, and is agent-driven: a loose framework that guarantees it renders
// well, while the agent decides the content, its arrangement and when it changes.
// Each candidate below is a framework (a small layout grammar) shown with what the agent composed at
// three moments of the same day, plus the tablet. Style tokens are Origami's (ui/Theme.kt,
// ui/HomeScreen.kt: homeBrush, paper() with its 3 dp fold shade, ember labels, plugin tints).
(() => {
  const { icon: I, mark } = KIT;
  const esc = (s) => String(s).replace(/[&<>"]/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;" })[c]);

  // ── The day, as the composer sees it while locked (private details already removed).
  const MOMENTS = {
    morning: {
      name: "7:42 AM, before the bus", time: "7:42", date: "Wednesday, December 23",
      blocks: {
        bus: { icon: "bus", label: "Bus 14 · Elm St", value: "6 min", sub: "Leave now · next one in 21 min", live: true, tint: "#4C86D8", src: "glance:bus" },
        rain: { icon: "cloud", label: "Weather", value: "4°", sub: "Rain from 4 PM: take an umbrella", src: "fact:weather" },
        next: { icon: "cal", label: "Next", value: "3:30 PM", sub: "An appointment · then 5:15", src: "fact:event" },
        texts: { icon: "msg", label: "Texts", value: "2 new", sub: "Unlock to read", src: "fact:messages" },
        build: { icon: "mark", label: "Origami", value: "Step counter", sub: "Built overnight · approve after unlock", progress: 100, src: "agent:task" },
      },
      say: "Your bus is {bus} out. Rain from 4: take an umbrella.",
    },
    afternoon: {
      name: "3:05 PM, time to go", time: "3:05", date: "Wednesday, December 23",
      blocks: {
        leave: { icon: "cal", label: "3:30 appointment · 14 min walk", value: "Leave in 10 min", sub: "Rain starts around 4", live: true, tint: "ember", src: "fact:event + agent" },
        tea: { icon: "leaf", label: "Tea timer", value: "2:40", sub: "Assam · 4 min", progress: 35, live: true, tint: "#5BA36B", src: "glance:tea" },
        rain: { icon: "cloud", label: "Weather", value: "Rain at 4", sub: "in 55 min · 6°", src: "fact:weather" },
        then: { icon: "cal", label: "Then", value: "5:15 PM", sub: "A pick-up", src: "fact:event" },
        texts: { icon: "msg", label: "Texts", value: "1 new", sub: "Unlock to read", src: "fact:messages" },
      },
      say: "Leave in {leave} for 3:30. Your tea is done in {tea}.",
    },
    evening: {
      name: "9:40 PM, winding down", time: "9:40", date: "Wednesday, December 23",
      blocks: {
        alarm: { icon: "alarm", label: "Alarm", value: "6:45", sub: "9 h 5 min from now", src: "fact:alarm" },
        battery: { icon: "bolt", label: "Battery", value: "18%", sub: "Plug in before bed", tint: "warn", src: "fact:battery" },
        build: { icon: "mark", label: "Origami", value: "Step counter", sub: "Waiting for your approval", progress: 100, src: "agent:task" },
        tomorrow: { icon: "cal", label: "Tomorrow", value: "9:00 AM", sub: "First of 3 events", src: "fact:event" },
      },
      say: "Alarm at 6:45. Battery {battery}: plug in before bed.",
    },
  };

  const ico = (n, s = 16) => (n === "mark" ? mark(s) : I(n, s));
  const tint = (b) => (b.tint === "ember" ? "var(--ember)" : b.tint === "warn" ? "var(--warn)" : b.tint || "var(--text)");
  const bar = (b) => (b.progress != null ? `<i class="pb"><i style="width:${b.progress}%;background:${b.tint && b.tint !== "warn" ? tint(b) : "var(--ember)"}"></i></i>` : "");
  const liveDot = (b) => (b.live ? `<i class="ld" title="updates by itself"></i>` : "");

  // Block renderers: the framework owns these; the agent only says which block goes where and how big.
  const B = {
    hero: (b) => `<div class="paper hero" data-item><div class="lbl">${ico(b.icon, 15)}<span>${esc(b.label)}</span>${liveDot(b)}</div>
      <b class="hv${b.value.length > 12 ? " xl" : b.value.length > 7 ? " l" : ""}" style="color:${tint(b)}">${esc(b.value)}</b><small>${esc(b.sub)}</small>${bar(b)}</div>`,
    card: (b) => `<div class="paper card" data-item><div class="lbl">${ico(b.icon, 14)}<span>${esc(b.label)}</span>${liveDot(b)}</div>
      <b class="cv" style="color:${tint(b)}">${esc(b.value)}</b><small>${esc(b.sub)}</small>${bar(b)}</div>`,
    row: (b) => `<div class="row" data-item><span class="ri">${ico(b.icon, 15)}</span><span class="rl">${esc(b.label)}</span><b style="color:${tint(b)}">${esc(b.value)}</b></div>`,
    chip: (b) => `<span class="chip" data-item>${ico(b.icon, 13)}<span>${esc(b.label.split(" · ")[0])}</span><b style="color:${tint(b)}">${esc(b.value)}</b></span>`,
  };
  // Home's clock (60 sp light) with the date under it: the framework always shows it.
  const clockSmall = (m) => `<div class="cs"><b>${m.time}</b><span>${m.date}</span></div>`;
  const clockBig = (m) => `<div class="cb"><b>${m.time}</b><span>${m.date}</span></div>`;
  const ask = () => `<div class="paper askb"><span class="am">${mark(16)}</span><span class="at">Ask Origami</span><span class="mic">${I("mic", 18)}</span></div>`;
  const unlock = (more) => `<div class="ul">${I("chevup", 15)}<span>${more ? `${more} more after you unlock · ` : ""}Swipe up to unlock</span></div>`;
  const sb = () => `<div class="sb"><span>Mint</span><span class="sbr">${I("lock", 12, 2.4)} 5G ▮ 80%</span></div><div class="gb"></div>`;
  const shell = (wide, body) => `<div class="os${wide ? " wide" : ""}"><div class="sbw">${sb()}</div><div class="ob">${body}</div><div class="gbar"></div></div>`;

  // ── The four frameworks. Each has its layout shape (what lock_compose takes) and the agent's
  // compositions for the three moments.
  const F = {};

  F.hero = {
    layouts: {
      morning: { hero: "bus", lines: ["rain", "next", "texts"] },
      afternoon: { hero: "leave", lines: ["tea", "rain", "then"] },
      evening: { hero: "clock", lines: ["alarm", "battery", "build"] },
    },
    render: (m, L, wide) => {
      const lines = L.lines.map((id) => B.row(m.blocks[id])).join("");
      const heroHtml = L.hero === "clock" ? clockBig(m) : B.hero(m.blocks[L.hero]);
      return shell(wide, `${L.hero === "clock" ? "" : clockSmall(m)}<div class="main">${heroHtml}<div class="paper rows">${lines}</div></div>${ask()}${unlock()}`);
    },
  };

  F.ranked = {
    layouts: {
      morning: { order: ["bus", "rain", "next", "build", "texts"] },
      afternoon: { order: ["leave", "tea", "rain", "then", "texts"] },
      evening: { order: ["battery", "alarm", "build", "tomorrow"] },
    },
    render: (m, L, wide) => {
      const o = L.order.map((id) => m.blocks[id]);
      const max = wide ? 6 : 5, shown = o.slice(0, max), more = o.length - shown.length;
      const [a, ...rest] = shown;
      const mid = rest.slice(0, 2), low = rest.slice(2);
      return shell(wide, `${clockSmall(m)}<div class="main">${B.hero(a)}<div class="pair">${mid.map(B.card).join("")}</div>${low.length ? `<div class="paper rows">${low.map(B.row).join("")}</div>` : ""}</div>${ask()}${unlock(more)}`);
    },
  };

  F.grid = {
    layouts: {
      morning: { tiles: [["clock", "m"], ["bus", "m"], ["rain", "s"], ["next", "s"], ["build", "w"]] },
      afternoon: { tiles: [["leave", "l"], ["tea", "m"], ["clock", "m"], ["rain", "s"], ["then", "s"]] },
      evening: { tiles: [["clock", "l"], ["alarm", "s"], ["battery", "s"], ["build", "w"]] },
    },
    render: (m, L, wide) => {
      const tile = ([id, size]) => {
        if (id === "clock") return `<div class="paper tile ${size} tclock" data-item><b>${m.time}</b><span>${m.date.replace("Wednesday, ", "Wed, ")}</span></div>`;
        const b = m.blocks[id];
        return `<div class="paper tile ${size}" data-item><div class="lbl">${ico(b.icon, 14)}<span>${esc(b.label)}</span>${liveDot(b)}</div><b class="tv" style="color:${tint(b)}">${esc(b.value)}</b>${size === "s" ? "" : `<small>${esc(b.sub)}</small>`}${bar(b)}</div>`;
      };
      return shell(wide, `<div class="main"><div class="lgrid">${L.tiles.map(tile).join("")}</div></div>${ask()}${unlock()}`);
    },
  };

  F.headline = {
    layouts: {
      morning: { say: "Your bus is {bus} out. Rain from 4: take an umbrella.", chips: ["next", "texts", "build"] },
      afternoon: { say: "Leave in {leave} for 3:30. Your tea is done in {tea}.", chips: ["rain", "then", "texts"] },
      evening: { say: "Alarm at 6:45. Battery {battery}: plug in before bed.", chips: ["build", "tomorrow"] },
    },
    render: (m, L, wide) => {
      const tok = { bus: "6 min", leave: "10 min", tea: "2:40", battery: "18%" };
      const say = esc(L.say).replace(/\{(\w+)\}/g, (_, k) => `<b class="tok">${tok[k] || k}</b>`);
      return shell(wide, `${clockBig(m)}<div class="main"><p class="say">${say}</p><div class="chips">${L.chips.map((id) => B.chip(m.blocks[id])).join("")}</div></div>${ask()}${unlock()}`);
    },
  };

  // ── Shared spec and design: the parts every framework has.
  const SPEC = {
    today: [
      "Home's layout is fixed (ui/HomeScreen.kt): clock, the facts row from home/PhoneFacts, then \"Made by Origami\" with plugin glances (core/plugins/Glance.kt). Nothing chooses what matters most.",
      "The image's lock screen is Android's own (decision #37); Origami only appears after unlock.",
    ],
    proposed: [
      "Framework-owned, never up to the agent: the status bar, Origami's style (homeBrush, paper(), K tokens, Roboto), the clock's presence, the ask bar, the unlock hint, text limits, the privacy filter, and a layout that fits phone (cover and inner) and tablet.",
      "Agent-owned: which blocks appear, their order and size (in this framework's grammar), one optional sentence, and when it changes. It sends that with a new MCP tool `lock_compose(layout)` (KilnTools), which validates it (core/lock/LockLayout.kt: shape, block count, ≤ 90 characters of text, every reference exists) and stores it with an `expires` time.",
      "Who composes: LockComposer runs the on-phone model (quick lane, no network) with a short prompt whenever something that matters changes: screen off, an event within 2 h, a glance with a countdown starts or ends, an alarm is set, battery under 20%, new messages, and every 30 min while the screen is off. Its input is the locked-safe snapshot, so it can't write anything private.",
      "Live values update without the agent: a block refers to its source (a glance's `until`, a fact, the agent's task), and the framework redraws countdowns, progress and values from that source. The agent recomposes only when the shape of the day changes.",
      "Pinning: in a conversation (\"keep my flight on the lock screen until I land\") the main agent calls `lock_compose` with `pin` and `until`; the composer keeps pinned blocks first.",
      "Fallback: if the model fails, times out or sends something invalid, a fixed composition (running countdown → next event → weather → clock) shows, so the lock screen is never empty.",
      "Shown over the system keyguard (LockActivity, showWhenLocked), so the PIN, face unlock and emergency call stay Android's.",
    ],
    files: [
      "projects/kiln/apps/android/core/src/main/kotlin/com/hejitech/kiln/core/lock/LockLayout.kt (new: grammar, validation, fallback)",
      "projects/kiln/apps/android/core/src/test/kotlin/com/hejitech/kiln/core/LockLayoutTest.kt (new)",
      "projects/kiln/apps/android/app/src/main/kotlin/com/hejitech/kiln/lock/LockComposer.kt (new: triggers, prompt, on-phone model)",
      "projects/kiln/apps/android/app/src/main/kotlin/com/hejitech/kiln/ui/LockScreen.kt (new: the framework's renderer, Home's style)",
      "projects/kiln/apps/android/app/src/main/kotlin/com/hejitech/kiln/ui/LockActivity.kt (new)",
      "projects/kiln/apps/android/app/src/main/kotlin/com/hejitech/kiln/mcp/KilnTools.kt (lock_compose)",
      "projects/kiln/apps/android/app/src/main/kotlin/com/hejitech/kiln/home/PhoneFacts.kt (locked-safe snapshot)",
      "projects/kiln/apps/android/app/src/main/assets/agents.md (how and when to use lock_compose)",
    ],
    risks: [
      "The 2B model picking well: the prompt gives it the snapshot and a ranked hint list; an eval of ~30 day moments (fixtures) checks its picks against what a person would want before shipping.",
      "Battery: composing runs only on triggers, at most every few minutes, with the screen off; ~1–3 s of the on-phone model each time.",
      "Churn: a lock screen that rearranges itself is confusing. The composer keeps the last layout unless the top block changes, and never recomposes while the screen is on (live values still tick).",
      "Privacy: the composer never sees private fields while a PIN is set, so even its free text can't leak them; tested with fixtures that contain private data.",
    ],
    verify: [
      "Unit: LockLayout rejects too many blocks, unknown references, over-long text; fallback renders for an empty snapshot.",
      "Eval: 30 fixture moments → the on-phone model's composition; the top block matches the expected one in ≥ 25.",
      "OnePlus (cover and inner screen) and Yoga Tab landscape: start a tea timer, lock, wake → the timer is the hero and counts down; it ends → the layout changes at the next wake.",
      "Ask in a conversation to pin something until a time → it stays on top until then.",
    ],
  };
  const DESIGN = (shape) => [
    { kind: "flow", title: "Who decides what",
      today: { nodes: [
        { id: "f", label: "PhoneFacts + glances", sub: "fixed order", col: 0, row: 0, type: "store" },
        { id: "h", label: "HomeScreen", sub: "same layout always", col: 1, row: 0, type: "ui" } ],
        edges: [{ from: "f", to: "h" }] },
      proposed: { nodes: [
        { id: "t", label: "Triggers", sub: "screen off, events, timers, battery", col: 0, row: 0, state: "new" },
        { id: "s", label: "Locked-safe snapshot", sub: "facts, glances, tasks", col: 1, row: 0, type: "store", state: "new" },
        { id: "c", label: "LockComposer", sub: "on-phone model", col: 2, row: 0, type: "model", state: "new" },
        { id: "a", label: "Main agent", sub: "pin until …", col: 2, row: 1, type: "model" },
        { id: "v", label: "lock_compose", sub: "validate, store, expire", col: 3, row: 0, state: "new" },
        { id: "r", label: "LockScreen", sub: "framework renders", col: 4, row: 0, type: "ui", state: "new" },
        { id: "l", label: "Live sources", sub: "until, progress, values", col: 3, row: 1, type: "store" } ],
        edges: [{ from: "t", to: "s", state: "new" }, { from: "s", to: "c", state: "new" }, { from: "c", to: "v", label: "layout", state: "new" },
          { from: "a", to: "v", label: "pin", state: "new" }, { from: "v", to: "r", state: "new" }, { from: "l", to: "r", label: "ticks", state: "new" }] } },
    { kind: "code", title: "What the agent sends (this framework)", lang: "json", after: shape },
    { kind: "table", title: "Blocks the agent can place", head: ["Block", "From", "Updates by itself"], rows: [
      ["clock", "the phone", "every minute"],
      ["countdown / glance", "a plugin's glance (value, text, progress, until)", "yes, from `until` and new glances"],
      ["event, weather, alarm, battery, messages", "PhoneFacts (private fields removed while locked)", "yes"],
      ["task", "the agent's running or finished work", "yes, from its status"],
      ["sentence", "the composer's own words (≤ 90 characters, may embed live values)", "only its live values"] ] },
    { kind: "steps", title: "A tea timer starts", steps: [
      { actor: "Plugin", text: "kiln.glance({ value: \"4:00\", until: … }) as today" },
      { actor: "Origami", text: "a countdown glance started: trigger the composer" },
      { actor: "LockComposer", text: "on-phone model gets the snapshot, sends lock_compose with the timer on top" },
      { actor: "Framework", text: "validates it, renders it at the next wake, ticks the countdown every second" },
      { actor: "Timer ends", text: "trigger again: the agent puts the next most important thing back on top" } ] },
  ];

  const MO = ["morning", "afternoon", "evening"];
  const mk = (id, n, name, tagline, concept, moves, facts, shape) => {
    const f = F[id];
    const r = (k, wide) => () => f.render(MOMENTS[k], f.layouts[k], wide);
    return {
      id: "fw-" + id, n, name, tagline, concept, moves, facts, round: 2,
      render: r("morning", false),
      views: [...MO.map((k) => ({ name: MOMENTS[k].name, render: r(k, false) })), { name: "Tablet · " + MOMENTS.afternoon.name, render: r("afternoon", true), frame: "tablet" }],
      spec: SPEC, design: DESIGN(shape),
    };
  };

  const R2 = [
    mk("hero", 7, "One thing, then three", "The agent picks the single most important thing; three short lines under it",
      "The strictest grammar: one hero and at most three lines. It forces the agent to decide what matters most, which is exactly the glance you want, and it can't get busy. When nothing is pressing, the hero is the clock. Least freedom for the agent, so least that can go wrong.",
      ["Hero: any one block, drawn big on a paper card", "Up to three lines on one card under it", "The clock shrinks to a header unless it is the hero", "Ask bar and unlock hint are fixed at the bottom"],
      { Type: "Roboto: hero 56 sp light, labels 13 sp ember", Effort: "M", Needs: "lock_compose, LockComposer, a locked-safe snapshot" },
      `{ "hero": "glance:bus",\n  "lines": ["fact:weather", "fact:event", "fact:messages"],\n  "expires": "08:00" }`),
    mk("ranked", 8, "Ranked stack", "The agent only orders things; the framework sizes them by rank",
      "The agent returns an ordered list and nothing else. The first is drawn big, the next two as a pair of cards, the rest as rows, and whatever doesn't fit becomes \"2 more after you unlock\". Ordering is the easiest decision for a small model to get right, and the screen always fills well.",
      ["Rank 1 → hero card, 2–3 → two cards side by side, 4+ → rows", "What doesn't fit is counted, not squeezed", "Clock is always the small header", "Tablet shows one more rank"],
      { Type: "Roboto, Home's card sizes", Effort: "M", Needs: "lock_compose, LockComposer, a locked-safe snapshot" },
      `{ "order": ["glance:bus", "fact:weather", "fact:event",\n            "task:step-counter", "fact:messages"],\n  "expires": "08:00" }`),
    mk("grid", 9, "Tile grid", "The agent places tiles of four sizes; the framework packs them",
      "The most freedom: the agent chooses tiles (small, medium, large, wide), including how big the clock is, and the framework packs them into a 4-column grid (8 on the tablet). Good for a day with several equal things; it also makes the most varied, least predictable screen, and relies most on the model's taste.",
      ["Tiles: s (half width), m (half, tall), l (full, tall), w (full width)", "The clock is a tile like any other", "The framework packs and drops what doesn't fit", "More columns on the tablet, same tiles"],
      { Type: "Roboto, tiles on paper()", Effort: "L", Needs: "A packer that never overflows; lock_compose, LockComposer" },
      `{ "tiles": [["clock", "m"], ["glance:bus", "m"],\n            ["fact:weather", "s"], ["fact:event", "s"],\n            ["task:step-counter", "w"]],\n  "expires": "08:00" }`),
    mk("headline", 10, "Headline", "The agent writes one sentence with live values in it, plus a few chips",
      "The glance is a sentence the agent writes for this moment, with live values inside it that keep ticking (\"Leave in 10 min\"). A few chips hold the rest. Reads like a person telling you what matters; depends on the 2B model writing a good sentence, and is less scannable than cards.",
      ["One sentence, ≤ 90 characters, with {live} tokens", "Up to four chips under it", "Big clock above", "Same on the tablet, wider measure"],
      { Type: "Roboto 28 sp for the sentence", Effort: "M", Needs: "Live tokens in text; lock_compose, LockComposer" },
      `{ "say": "Your bus is {glance:bus} out. Rain from 4: take an umbrella.",\n  "chips": ["fact:event", "fact:messages", "task:step-counter"],\n  "expires": "08:00" }`),
  ];

  // Round 1 candidates stay (same key, so nothing is lost), after the new ones.
  for (const c of REVIEW.candidates) if (!c.baseline) c.tagline = "Round 1 · " + c.tagline;
  const base = REVIEW.candidates.filter((c) => c.baseline), old = REVIEW.candidates.filter((c) => !c.baseline);
  REVIEW.candidates = [...base, ...R2, ...old];
  REVIEW.round = 2;
  REVIEW.subtitle = "Round 2: 4 agent-driven frameworks · round 1's 6 looks below";
  REVIEW.brief += " Round 2 feedback (the owner, verbatim): \"the UI style should be consistent with the app itself. And then the idea is that it should be the most important glanceable thing to the user. And also it should be agent driven. So it should not be a fixed set of stuff. It should be a loose framework that can make sure things renders well on the screen. But then the content and how it arranges and how it updates should be decided by the agent.\"";
  REVIEW.context.push("projects/kiln/apps/android/app/src/main/kotlin/com/hejitech/kiln/mcp/KilnTools.kt", "projects/kiln/apps/android/app/src/main/kotlin/com/hejitech/kiln/runtime/QuickLane.kt");
  REVIEW.heading = "Pick a framework";
  REVIEW.subtitle = "Decided: 08 Ranked stack, built in Origami (decision #38)";
  REVIEW.intro = "<p><b>Decided 2026-12-23: 08 Ranked stack</b>, now in the app (decision #38, <code>lock/</code>). On the OnePlus the on-phone model ordered it itself (the device-test glance first, battery second), and the agent pinned it with <code>lock_compose</code>:</p><p style=\"display:flex;gap:12px;flex-wrap:wrap\"><img src=\"media/oneplus-lock-light.jpg\" style=\"width:220px;border-radius:14px\" alt=\"Lock screen, light\"><img src=\"media/oneplus-lock-dark.jpg\" style=\"width:220px;border-radius:14px\" alt=\"Lock screen, dark\"></p>" + "<b>Round 2</b>, after your notes: every candidate is now in Origami's own style and is a <b>framework</b>, not a fixed screen. The framework guarantees it fits and looks right; the agent decides what goes on it, in what order and size, and when it changes. Open one to see what the agent composed at three moments of one day (7:42 before the bus, 3:05 time to leave, 9:40 winding down) and on the tablet. The design section under each says who composes, how live values update, and what the agent sends. Round 1's looks are still below. Heart, rate, write notes, crown a winner, then <b>Copy summary</b>.";
  REVIEW.legend = ["<b>3</b> moments of one day", "<b>4</b> frameworks", "the agent composes, the framework renders"];
})();

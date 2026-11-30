// Agent-era planner: 5 phone UI directions. Every candidate shows the same Monday-morning scene (kit.js)
// on four screens: Home, Day (lanes), Landings (review queue), Spaces (switcher + org display policy).
(() => {
  const K = KIT, I = K.icon;
  const tabs = (on, items) => `<nav class="tabs">${items.map(([ic, t], i) => `<span class="${i === on ? "on" : ""}">${I(ic, 20)}<small>${t}</small></span>`).join("")}</nav>`;
  const T = [["bolt", "Now"], ["cal", "Day"], ["inbox", "Landings"], ["moon", "Launch"]];
  const pct = (p) => Math.round(p * 100) + "%";
  const views = (home, homeName = "Home · Now") => [
    { name: homeName, render: home },
    { name: "Day · lanes", render: () => K.phone(`<div class="hd"><h2>Day</h2><span class="pill">${K.date}</span></div>${K.lanes()}`, tabs(1, T)) },
    { name: "Landings · review queue", render: () => K.phone(`<div class="hd"><h2>Landings</h2></div>${K.landingsHead()}${K.landings.map((l) => K.landingCard(l, { when: true })).join("")}`, tabs(2, T)) },
    { name: "Spaces · switcher + org policy", render: (o) => K.spacesSheet(home(o)) },
  ];

  // ── 1 · Control Tower
  const tower = () => K.phone(`
    <div class="top"><span>${K.date.toUpperCase()} · 09:41</span><span class="chip">${I("layers", 12)} ALL</span></div>
    <section class="you">
      <div class="lbl">YOU · FOCUS</div>
      <b>${K.focus.title}</b>
      <div class="meter"><i style="width:${pct(K.focus.pct)}"></i></div>
      <div class="row2"><span>${K.focus.left} MIN LEFT</span><span>ENDS ${K.focus.end}</span></div>
      <div class="guard">${I("hand", 13)} 1 ping held · next check-in window 10:00</div>
    </section>
    <div class="lbl">RUNNING · ${K.runs.length}</div>
    ${K.runs.map((r) => `<div class="run ${r.health} sp-${r.space}" data-item>
      <span class="led"></span>
      <div><b>${r.title}</b><small>${r.lane.toUpperCase()} · ${r.mode === "Supervise" ? "SUP" : "DEL"} · ${r.next}</small>${K.bar(r.pct)}</div>
      <span class="eta">${r.health === "asks" ? "ASKS" : r.eta}</span></div>`).join("")}
    <div class="lbl">LANDED · ${K.stats.landed} · ${K.stats.skim} MIN SKIM</div>
    ${K.landings.map((l) => `<div class="lnd sp-${l.space}" data-item><span>${l.skim}′</span><b>${l.title}</b><small>⇢${l.blocks}</small></div>`).join("")}
    <div class="idle">${I("alert", 14)} 1 AGENT SLOT IDLE SINCE ${K.idle.since}<button>Launch “${K.idle.next}”</button></div>
  `, tabs(0, T));

  // ── 2 · Lanes
  const lanes = () => K.phone(`
    <div class="hd"><div><small>Monday</small><h2>Dec 1</h2></div><span class="pill">${I("layers", 13)} All spaces</span></div>
    <div class="week">${["M", "T", "W", "T", "F", "S", "S"].map((d, i) => `<span class="${i ? "" : "on"}"><small>${d}</small>${i + 1}</span>`).join("")}</div>
    <div class="sumrow"><span><b>79m</b> focus left</span><span><b>3</b> landed</span><span><b>1</b> idle slot</span></div>
    ${K.lanes()}
    <div class="float">${I("inbox", 15)} 3 landings · 13 min skim <span>Review</span></div>
  `, tabs(1, [["bolt", "Now"], ["cal", "Day"], ["inbox", "Landings"], ["moon", "Launch"]]));

  // ── 3 · Ticket Rail
  const ticket = (head, title, foot, cls = "") => `<div class="tk ${cls}" data-item><div class="th">${head}</div><b>${title}</b><div class="tf">${foot}</div></div>`;
  const rail = () => K.phone(`
    <div class="hd"><h2>The Pass</h2><span class="pill">09:41</span></div>
    <div class="sec">YOU'RE ON</div>
    ${ticket(`FOCUS · ${K.focus.start}–${K.focus.end}`, K.focus.title, `<span>${K.focus.left} min left</span><span>1 ping held</span>`, "mine sp-work")}
    <div class="sec">PASS · READY FOR YOU <em>${K.stats.skim} min skim</em></div>
    <div class="rail">${K.landings.map((l) => ticket(`${K.sp(l.space).short.toUpperCase()} · ${l.at}`, l.title, `<span>skim ${l.skim}′</span><span>deep ${l.cal || l.deep}′</span><span>⇢ ${l.blocks}</span>`, `pass sp-${l.space}`)).join("")}</div>
    <div class="sec">ON THE LINE</div>
    <div class="rail">${K.runs.map((r) => ticket(`${r.lane.toUpperCase()} · ${r.mode.toUpperCase()}`, r.title, r.health === "asks" ? `<span class="hot">ASKS YOU</span>` : `<span>${pct(r.pct)}</span><span>~${r.eta}</span>`, `line ${r.health} sp-${r.space}`)).join("")}</div>
    <div class="sec">FIRE NEXT</div>
    ${ticket("IDLE SLOT · SINCE 9:05", K.idle.next, `<span>ready to delegate</span><span class="go">FIRE ▸</span>`, "fire")}
  `, tabs(0, [["bolt", "Pass"], ["cal", "Day"], ["inbox", "Tickets"], ["moon", "Tonight"]]));

  // ── 4 · Morning Brief
  const brief = () => K.phone(`
    <div class="mast"><small>${K.date} · Edition 9:41</small><h1>The Brief</h1></div>
    <p class="lede">Overnight your agents worked <b>${K.stats.agentH} hours</b>. They need about <b>${K.stats.skim} minutes</b> of you.</p>
    <article class="lead sp-work" data-item>
      <small>FIRST, AFTER YOUR FOCUS BLOCK · 11:00</small>
      <h3>${K.landings[0].title}</h3>
      <p>${K.landings[0].decision} Agent C recommends <i>${K.landings[0].rec}</i>. Three tasks wait on it.</p>
      <div class="acts"><button>Accept B</button><button class="ghost">Read · 42 min</button></div>
    </article>
    <div class="cols">
      ${K.landings.slice(1).map((l) => `<article class="sp-${l.space}" data-item><small>${K.sp(l.space).short.toUpperCase()} · ${l.skim} MIN</small><h4>${l.title}</h4><p>${l.rec}</p></article>`).join("")}
    </div>
    <div class="rule">Now running</div>
    ${K.runs.map((r) => `<p class="wire sp-${r.space}" data-item><b>${r.title.split(" · ").pop()}.</b> ${r.health === "asks" ? `<em>Waiting on you:</em> ${r.q}` : r.next + "."}</p>`).join("")}
    <div class="rule">Before you sleep</div>
    <p class="wire">${K.tonight.filter((t) => t.ready).length} tasks are ready to run overnight. <u>Rewrite onboarding copy</u> needs 3 answers first.</p>
  `, tabs(0, [["bolt", "Brief"], ["cal", "Day"], ["inbox", "Decide"], ["moon", "Tonight"]]));

  // ── 5 · Focus Ring
  const ring = () => {
    const R = 104, C = 2 * Math.PI * R;
    const arc = (a, b, cls) => `<circle class="${cls}" r="${R}" cx="130" cy="130" stroke-dasharray="${(b - a) * C} ${C}" stroke-dashoffset="${-a * C}"/>`;
    // 3-hour face from 9:41: focus to 11:00 (0–0.44), landings 11:00–11:55 (0.44–0.75), free after
    const ticks = [0.11, 0.27].map((p) => { const t = p * 2 * Math.PI - Math.PI / 2; return `<circle class="tick" r="6" cx="${130 + R * Math.cos(t)}" cy="${130 + R * Math.sin(t)}"/>`; }).join("");
    return K.phone(`
      <div class="hd"><div class="seg2"><span class="on">All</span><span>Personal</span><span>Work</span></div></div>
      <div class="dial">
        <svg viewBox="0 0 260 260" width="260" height="260"><g transform="rotate(-90 130 130)">
          <circle class="trk" r="${R}" cx="130" cy="130"/>${arc(0, 0.43, "f")}${arc(0.45, 0.74, "l")}</g>${ticks}</svg>
        <div class="mid"><small>Focus</small><b>${K.focus.left}<i>min</i></b><span>${K.focus.title.split(":")[0]}</span></div>
      </div>
      <div class="legend"><span class="f">Focus</span><span class="l">Landings 11:00</span><span class="t">Check-ins</span></div>
      <div class="card next sp-work" data-item><small>Up next for you · 11:00</small><b>${K.landings[0].title}</b><p>Skim 5 min · or deep 42 min · unblocks 3</p></div>
      <div class="agents">${K.runs.map((r) => `<div class="ag ${r.health} sp-${r.space}" data-item><svg viewBox="0 0 36 36" width="44" height="44"><circle r="15" cx="18" cy="18" class="t"/><circle r="15" cx="18" cy="18" class="p" stroke-dasharray="${r.pct * 94} 94" transform="rotate(-90 18 18)"/></svg><small>${r.short}</small></div>`).join("")}
        <div class="ag idle"><svg viewBox="0 0 36 36" width="44" height="44"><circle r="15" cx="18" cy="18" class="t"/></svg><small>+ idle</small></div></div>
      <div class="ask sp-work">${I("hand", 15)} <div><b>Agent B asks</b><small>${K.runs[0].q}</small></div></div>
    `, tabs(0, T));
  };

  window.REVIEW = {
    key: "2026-11-30-agent-planner-ui-v1",
    dir: "reports/2026-11-30-agent-planner-ui",
    repo: "tianhaoz95/hejitech-apps",
    port: 8837,
    project: "projects/<new: agent-era planner, not created yet>",
    context: ["reports/2026-11-30-agent-planner-ui/site/mcp-schema.md (MCP tool + object draft)", "reports/2026-11-30-agent-planner-ui/site/js/kit.js (sample scene, shared builders)"],
    brief: "A new to-do + calendar for the agent era: tasks are Focus (needs you throughout), Supervise (agent runs, needs periodic check-ins) or Delegate (agent runs alone; you only launch and land). Two queues: what should be running (machine time, launch long work first) vs what you should do (attention). Day view puts your lane beside agent lanes with check-in dots; finished agent work arrives as Landings (a decision, recommendation, skim/deep minutes, what it unblocks) placed by the backend via MCP. Companies self-host the backend; the phone merges spaces locally (org policy: side by side / busy blocks / separate) and switches fast. Mobile only (iPhone + Android). This round: 5 visual directions for the same screens; pick one to refine or as the winner.",
    title: "Agent-era planner · phone UI directions",
    subtitle: "5 candidates · 4 screens each",
    heading: "Pick a direction",
    intro: "Each candidate shows the same Monday 9:41 scene: you're in a focus block, Agent B is asking a question, three things landed overnight, one agent slot is idle. Open a candidate to see all four screens (Now, Day lanes, Landings, Spaces). The MCP schema draft is <a href=\"mcp-schema.md\" target=\"_blank\">mcp-schema.md</a>. Heart and rate, write notes under each, crown a winner, then <b>Copy summary</b>.",
    legend: ["<b>4</b> runs", "<b>3</b> landings", "<b>2</b> spaces"],
    round: 1,
    frame: "phone",
    candidates: [
      {
        id: "tower", n: 1, name: "Control Tower", round: 1, prefers: "dark",
        tagline: "Instrument panel: everything live, at a glance",
        concept: "A dark ops console. Your focus block is the top panel and every run below has a status light, progress bar and ETA. Fits people who supervise several agents and want the state of all of them on one screen. It's dense and a little cold for personal use.",
        moves: ["Status LEDs per run (ok / asks / quiet)", "Held-pings guard under your focus block", "Idle agent slot as an amber alarm with a one-tap launch", "Monospace caps labels"],
        palette: [["Console", "#0C0F12"], ["Panel", "#151A1F"], ["Signal", "#3DDC97"], ["Amber", "#F5B83D"], ["Alert", "#FF5D5D"]],
        facts: { Type: "JetBrains Mono labels + Inter", Effort: "M", Needs: "Live heartbeats (MCP heartbeat) for the LEDs" },
        render: tower, views: views(tower),
      },
      {
        id: "lanes", n: 2, name: "Lanes", round: 1,
        tagline: "Calendar-first: your lane beside the agents'",
        concept: "The home screen is the day: your lane next to the Local, CI and Cloud agent lanes, with check-in dots on yours. It looks like a calendar app, so it's easy to learn, and it shows conflicts (two check-ins inside a focus block) directly. With many runs it gets crowded.",
        moves: ["Swimlane day as the home screen", "Week strip + three summary numbers", "Floating “3 landings” pill opens the review queue", "Space colors on every block"],
        palette: [["Paper", "#FFFFFF"], ["Ink", "#14213D"], ["Focus", "#3B6FF6"], ["Agent", "#8FA3C7"], ["Personal", "#F08A4B"]],
        facts: { Type: "Inter", Effort: "M", Needs: "Lane assignment per run (MCP register_run.lane)" },
        render: lanes, views: views(lanes, "Home · Day lanes").filter((_, i) => i !== 1),
      },
      {
        id: "rail", n: 3, name: "Ticket Rail", round: 1,
        tagline: "A kitchen pass: fire, cooking, ready",
        concept: "Work moves across a restaurant ticket rail. FIRE NEXT is what to launch, ON THE LINE is running, and PASS is ready for you, with skim and deep minutes printed on each ticket. The metaphor makes “launch long work first” feel natural and the tickets are fun to swipe. The time-of-day view comes second.",
        moves: ["Paper tickets with perforated tops", "Horizontal rails per stage", "“FIRE ▸” on the idle slot", "Your focus ticket pinned on top"],
        palette: [["Paper", "#F6F1E7"], ["Ticket", "#FFFDF7"], ["Ink", "#2A2620"], ["Fire", "#E4572E"], ["Work", "#2E6F95"]],
        facts: { Type: "IBM Plex Mono + Space Grotesk", Effort: "M", Needs: "Nothing beyond the schema" },
        render: rail, views: views(rail, "Home · The Pass"),
      },
      {
        id: "brief", n: 4, name: "Morning Brief", round: 1,
        tagline: "An editorial digest you read, then act on",
        concept: "The app writes you a short newspaper: a lede with agent hours versus your minutes, a lead story for the most-blocking decision with one-tap accept, and short items for everything else. It's calm, fits the morning landing ritual, and fits the “agents propose, you decide” model well. It's weaker for minute-to-minute supervision during the day.",
        moves: ["Serif masthead + generated lede", "Lead story = top landing with Accept recommendation", "Wire-style one-liners for runs", "“Before you sleep” launch section"],
        palette: [["Newsprint", "#F7F3EA"], ["Ink", "#1B1A17"], ["Rule", "#C9BFAD"], ["Accent", "#A23B2A"]],
        facts: { Type: "Newsreader + Inter", Effort: "M", Needs: "On-device summary writer for the lede (or a template)" },
        render: brief, views: views(brief, "Home · The Brief"),
      },
      {
        id: "ring", n: 5, name: "Focus Ring", round: 1,
        tagline: "Your next three hours as one dial",
        concept: "A big dial shows your next three hours of attention: the focus arc, the landings arc and check-in ticks. Agents are small progress rings below it. It's the most consumer-friendly and personal option and works well on a watch or widget. It hides detail behind taps.",
        moves: ["3-hour attention dial as the hero", "One “up next” card", "Agent progress rings with an empty idle ring", "The asking agent as a soft banner"],
        palette: [["Mist", "#F3F1FA"], ["Ink", "#22203A"], ["Focus", "#6C5CE7"], ["Land", "#00B894"], ["Ask", "#FD7E5C"]],
        facts: { Type: "Manrope", Effort: "M", Needs: "Attention plan for the next 3 h (device planner)" },
        render: ring, views: views(ring),
      },
    ],
  };
})();

// ── Round 2: the owner liked none of round 1. Five new directions on schema v1
// (no mid-run asks; agents plan your free time; your entries solid, agent-placed blocks dashed).
(() => {
  const K = KIT, I = K.icon, R = window.REVIEW;
  const tabs = (on, items) => `<nav class="tabs">${items.map(([ic, t], i) => `<span class="${i === on ? "on" : ""}">${I(ic, 20)}<small>${t}</small></span>`).join("")}</nav>`;
  const T2 = (first = ["bolt", "Today"]) => [first, ["cal", "Day"], ["inbox", "Review"], ["layers", "Plan"]];
  const pct = (p) => Math.round(p * 100) + "%";
  const views = (home, homeName, first) => [
    { name: homeName, render: home },
    { name: "Day · yours solid, agents' dashed", render: () => K.phone(`<div class="hd"><h2>Monday</h2><span class="pill">Dec 1</span></div>${K.capBar()}<div class="agl">${K.agenda()}</div>`, tabs(1, T2(first))) },
    { name: "Review queue", render: () => K.phone(`<div class="hd"><h2>Review</h2></div>${K.landingsHead()}${K.landings.map((l) => K.landingCard(l, { when: true })).join("")}`, tabs(2, T2(first))) },
    { name: "Morning plan draft", render: () => K.phone(K.planDraft(), tabs(3, T2(first))) },
  ];
  const f = K.day.find((d) => d.now);

  // 6 · Thread
  const thread = () => K.phone(`
    <div class="th2"><span class="av">${I("layers", 16)}</span><div><b>Planner</b><small>plans your free time · 2 spaces</small></div></div>
    <div class="msgs">
      <div class="m bot"><p>Morning. I planned <b>2h 35m</b> of you today, under your 3h cap. Your entries didn't move.</p>
        <div class="mini">${K.day.filter((d) => d.who === "agent").slice(1, 4).map((d) => `<span><b>${d.t}</b> ${d.title}</span>`).join("")}<em>+2 more</em></div>
        <div class="chips"><span class="ok">${I("check", 12)} Accepted 7:52</span></div></div>
      <div class="m bot card sp-work"><small>Landed 2:47 am · Agent C</small><b>${K.landings[0].title}</b><p>Recommends ${K.landings[0].rec}</p>
        <div class="chips"><span class="pri">Accept B</span><span>Skim 5m</span><span>Deep 42m</span></div></div>
      <div class="m me"><p>Push the benchmark review to after lunch</p></div>
      <div class="m bot"><p>Your 1:1 is 13:00–14:00, so I moved it to <b>14:30</b>. The GPU reservation still holds until Fri.</p></div>
      <div class="m sys">${I("clock", 12)} Agent B is waiting on you in Claude</div>
    </div>
    <div class="inp"><span>Tell the planner…</span>${I("bolt", 16)}</div>
  `, tabs(0, T2(["bolt", "Planner"])));

  // 7 · Deck
  const deck = () => K.phone(`
    <div class="dtop"><small>NOW · until 11:00</small><b>${f.title}</b>${K.bar(0.2)}</div>
    <div class="strip">${K.day.slice(0, 7).map((d) => `<span class="${d.who}${d.now ? " now" : ""}"><b>${d.t}</b>${d.title.split(":")[0]}</span>`).join("")}</div>
    <div class="dh"><b>3 decisions</b><small>13 min if you take the recommendations</small></div>
    <div class="stack">
      <div class="cd c3"></div><div class="cd c2"></div>
      <div class="cd c1 sp-work" data-item><small>WORK · AGENT C · 2:47 AM</small><h3>${K.landings[0].title}</h3><p>${K.landings[0].decision}</p>
        <div class="rec">${I("check", 14)} ${K.landings[0].rec}</div>
        <div class="meta"><span>unblocks 3</span><span>deep 42 min</span></div></div>
    </div>
    <div class="sw3"><span class="l">← Tomorrow</span><span class="u">↑ Deep review</span><span class="r">Accept →</span></div>
    <div class="runs">${K.runs2.map((r) => `<span class="${r.waiting ? "w" : ""} sp-${r.space}"><i style="width:${pct(r.pct)}"></i>${r.short}${r.waiting ? " · waiting" : ""}</span>`).join("")}</div>
  `, tabs(0, T2()));

  // 8 · Native
  const native = () => K.phone(`
    <div class="lt2"><small>Monday, Dec 1</small><h1>Today</h1></div>
    <div class="grp"><div class="gh">NOW</div><div class="gl">
      <div class="nr focus" data-item><div><b>${f.title}</b><small>Until 11:00 · 79 min left · placed by Planner</small>${K.bar(0.2)}</div></div></div></div>
    <div class="grp"><div class="gh">UP NEXT</div><div class="gl">${K.day.slice(3, 8).map((d) => `<div class="nr ${d.who}" data-item><span class="tm">${d.t}</span><div><b>${d.title}</b><small>${d.who === "agent" ? "Planner · " + d.why : "Yours"}</small></div>${I("chevron", 14)}</div>`).join("")}</div></div>
    <div class="grp"><div class="gh">AGENTS · ${K.runs2.length} RUNNING</div><div class="gl">${K.runs2.map((r) => `<div class="nr run" data-item><span class="tm">${r.waiting ? "—" : r.eta}</span><div><b>${r.title}</b><small>${r.waiting ? K.waitingNote : `${r.lane} · ${pct(r.pct)}`}</small></div></div>`).join("")}</div></div>
    <div class="foot">${K.cap.booked} of ${K.cap.cap} min booked by agents · plan accepted 7:52</div>
  `, tabs(0, T2()));

  // 9 · Bento
  const bento = () => K.phone(`
    <div class="bh"><b>Mon 1</b><span class="pill">${I("layers", 12)} All</span></div>
    <div class="grid">
      <div class="t big now" data-item><small>Now</small><b>${f.title.replace("Focus: ", "")}</b><div class="num">79<i>min left</i></div>${K.bar(0.2)}</div>
      <div class="t cap2" data-item><small>Agents booked</small><div class="num">2h35<i>of 3h</i></div></div>
      <div class="t land2" data-item><small>To review</small><div class="num">3<i>· 13 min</i></div></div>
      <div class="t wide next" data-item><small>Next · 11:00</small><b>Review: cache layer A or B</b><span>unblocks 3 · recommends B</span></div>
      <div class="t runs3" data-item><small>Running</small>${K.runs2.map((r) => `<div class="rr ${r.waiting ? "w" : ""}"><span>${r.short}</span>${K.bar(r.pct)}</div>`).join("")}</div>
      <div class="t free" data-item><small>Free</small><b>14:30–16:45</b><span>agents won't book after 18:00</span></div>
      <div class="t wide night" data-item>${I("moon", 16)}<div><small>Tonight · 21:30</small><b>2 runs ready · 9 agent-hours</b></div></div>
    </div>
  `, tabs(0, T2()));

  // 10 · Swiss
  const hours = (t) => { const [h, m] = t.split(":").map(Number); return h + m / 60; };
  const swiss = () => K.phone(`
    <div class="sx"><small>MONDAY 1 DECEMBER</small><div class="clock">09:41</div></div>
    <div class="ribbon">${K.day.map((d) => `<i class="${d.who}${d.now ? " now" : ""}" style="left:${(hours(d.t) - 8) / 14 * 100}%;width:${Math.max((hours(d.e) - hours(d.t)) / 14 * 100, 0.8)}%"></i>`).join("")}<b style="left:${(9.68 - 8) / 14 * 100}%"></b></div>
    <div class="rl"><span>08</span><span>12</span><span>16</span><span>20</span><span>22</span></div>
    <div class="key"><span class="me">Yours</span><span class="agent">Placed by agents</span></div>
    <ol class="sl">${K.day.slice(2, 8).map((d, i) => `<li class="${d.who}${d.now ? " now" : ""}" data-item><span class="n">${String(i + 1).padStart(2, "0")}</span><div><b>${d.title}</b><small>${d.t}–${d.e}${d.why ? " · " + d.why : ""}</small></div></li>`).join("")}</ol>
    <div class="sfoot"><span>4 RUNNING</span><span>1 WAITING</span><span>155/180 MIN</span></div>
  `, tabs(0, T2()));

  const fresh = [
    { id: "thread", n: 6, name: "Thread", round: 2,
      tagline: "Your planner is a conversation",
      concept: "The home screen is a chat with the Planner. It posts the morning plan, landings arrive as message cards with one-tap answers, and you change the day in plain words (\"push the benchmark review after lunch\"). It suits the agents-plan-your-day model and needs almost no UI to learn. Getting an overview takes the Day tab.",
      moves: ["Planner posts the plan, you accept in-thread", "Landing cards with Accept / Skim / Deep chips", "Natural-language changes to the day", "Waiting runs shown as a system line that links out to Claude"],
      palette: [["Canvas", "#F4F2EE"], ["Bubble", "#FFFFFF"], ["You", "#1F6FEB"], ["Ink", "#1C1B19"]],
      facts: { Type: "DM Sans", Effort: "M", Needs: "A planner agent that can re-plan from text (propose_plan / move_block)" },
      render: thread },
    { id: "deck", n: 7, name: "Deck", round: 2,
      tagline: "One decision at a time, swipe to clear",
      concept: "Landings are a card stack: swipe right to take the recommendation, left to defer to tomorrow, up to book a deep review. Your day is a thin strip above the cards and the agents are a progress row below. It's quick and satisfying for the review step, the real bottleneck. The calendar takes a back seat.",
      moves: ["Stacked decision cards with gestures", "Day strip: yours solid, agents' outlined", "\"13 min if you take the recommendations\"", "Agent progress pills; waiting ones are flagged"],
      palette: [["Cream", "#FFF7EC"], ["Card", "#FF6B3D"], ["Ink", "#1E1A16"], ["Mint", "#B8F0D2"]],
      facts: { Type: "Bricolage Grotesque", Effort: "M", Needs: "Nothing beyond schema v1" },
      render: deck },
    { id: "native", n: 8, name: "Native", round: 2,
      tagline: "Looks like it shipped with iOS",
      concept: "Plain iOS: a large title, grouped inset lists, system font and colors. Agent-placed items are the only new idea: a dashed edge and a \"Planner · why\" caption. It's the quietest and most trustworthy-looking option and the cheapest to build in SwiftUI. It's also the least distinctive.",
      moves: ["Large title + inset grouped sections", "Now / Up next / Agents sections", "Dashed edge + reason caption on agent-placed rows", "\"Waiting on you · answer in Claude ↗\" on a run"],
      palette: [["Grouped", "#F2F2F7"], ["Cell", "#FFFFFF"], ["Tint", "#007AFF"], ["Agent", "#AF52DE"]],
      facts: { Type: "SF Pro (system)", Effort: "S", Needs: "Nothing beyond schema v1" },
      render: native },
    { id: "bento", n: 9, name: "Bento", round: 2,
      tagline: "Your day as a grid of glanceable tiles",
      concept: "The home screen is a bento grid of tiles: Now, how much of you agents booked, the review count, the next item, running agents, the free window and tonight's launches. Every tile can be a home-screen widget, a Lock Screen glance or a watch complication. Great for glancing, but it doesn't show the order of the day; the Day tab does that.",
      moves: ["2×2 Now tile with countdown", "Cap tile: 2h35 of 3h booked by agents", "Tiles map 1:1 to widgets", "Tonight tile for the launch window"],
      palette: [["Base", "#EEF0F5"], ["Now", "#2B2D42"], ["Lilac", "#D9D2FF"], ["Lime", "#DDF58A"], ["Peach", "#FFD8C2"]],
      facts: { Type: "Outfit", Effort: "M", Needs: "WidgetKit / Glance widgets for each tile" },
      render: bento },
    { id: "swiss", n: 10, name: "Swiss", round: 2, prefers: "dark",
      tagline: "Huge type, one ribbon, nothing else",
      concept: "Black and white with one signal red. A giant clock, a single ribbon for the whole day (solid = yours, outlined = placed by agents) and a numbered list of what's next. Strict and distinctive, with no cards or icons. Some people will find it too austere.",
      moves: ["Giant clock as the header", "Whole-day ribbon, 8:00–22:00", "Numbered list with times and reasons", "One-line status footer"],
      palette: [["Black", "#0A0A0A"], ["White", "#F5F5F0"], ["Signal", "#FF3B1F"], ["Grey", "#7A7A75"]],
      facts: { Type: "Archivo (condensed weights)", Effort: "S", Needs: "Nothing beyond schema v1" },
      render: swiss },
  ];
  const homes = { thread: "Home · Planner thread", deck: "Home · decision deck", native: "Home · Today", bento: "Home · tiles", swiss: "Home · clock + ribbon" };
  fresh.forEach((c) => { c.views = views(c.render, homes[c.id], c.id === "thread" ? ["bolt", "Planner"] : undefined); });

  R.round = 2;
  R.subtitle = "Round 2 · 5 new directions (round 1 below)";
  R.legend = ["<b>10</b> entries", "<b>3</b> landings", "<b>4</b> runs"];
  R.intro = "<b>Round 2:</b> five new directions on schema v1. Agents no longer interrupt mid-run (their own app does that); instead they plan your free time. Your entries are solid, agent-placed blocks are dashed/movable, and the morning plan is a draft you accept. Each candidate has four screens: Home, Day, Review queue, Morning plan. Round 1 (01–05) is kept below for reference. Schema: <a href=\"mcp-schema.md\" target=\"_blank\">mcp-schema.md</a>.";
  R.brief += " Round 2 (2026-11-30): the owner liked none of round 1; schema v1 removes mid-run interruptions (the agent's own app pings) and lets agents plan the owner's free time (propose_plan / move_block, daily cap, the owner's own entries never move).";
  R.candidates.unshift(...fresh);
})();

// ── Round 3: the owner picked 08 Native ("closer to what I had in mind") but it lacks a calendar view.
// Three ways to add one, all in the Native look; calendar shows your entries solid, agent-placed dashed.
(() => {
  const K = KIT, I = K.icon, R = window.REVIEW;
  const nat = R.candidates.find((c) => c.id === "native");
  const tabs = (on) => `<nav class="tabs">${[["bolt", "Today"], ["cal", "Calendar"], ["inbox", "Review"], ["layers", "Plan"]].map(([ic, t], i) => `<span class="${i === on ? "on" : ""}">${I(ic, 20)}<small>${t}</small></span>`).join("")}</nav>`;
  const strip = () => `<div class="wk">${["M", "T", "W", "T", "F", "S", "S"].map((d, i) => `<span class="${i ? "" : "on"}"><small>${d}</small><b>${i + 1}</b></span>`).join("")}</div>`;
  const calHead = (mode) => `<div class="ch"><span class="bk">${I("chevron", 14)} December</span><div class="seg3">${["Day", "Week", "Month"].map((m) => `<span class="${m === mode ? "on" : ""}">${m}</span>`).join("")}</div></div>`;
  const legend = () => `<div class="lgd"><span class="me">Yours</span><span class="agent">Placed by Planner</span><span class="run">Agent runs</span></div>`;
  const dayView = () => K.phone(`${calHead("Day")}${strip()}<div class="dtt">Monday, December 1</div>${K.allDay()}${K.dayGrid()}`, tabs(1));
  const weekView = () => K.phone(`${calHead("Week")}${legend()}${K.weekGrid()}<div class="wsum">This week agents booked <b>6h 50m</b> of you · 4 overnight runs</div>`, tabs(1));
  const monthView = () => K.phone(`${calHead("Month")}<h2 class="mt">December 2026</h2>${K.monthGrid()}${legend()}`, tabs(1));
  const review = nat.views[2], plan = nat.views[3];
  const rows = (from, to) => K.day.slice(from, to).map((d) => `<div class="nr ${d.who}${d.now ? " focus" : ""}" data-item><span class="tm">${d.t}</span><div><b>${d.title}</b><small>${d.who === "agent" ? "Planner · " + d.why : "Yours"}</small></div>${I("chevron", 14)}</div>`).join("");

  // 12 · split home: compact calendar on top, lists below
  const split = () => K.phone(`
    <div class="lt2"><small>Monday, Dec 1</small><h1>Today</h1></div>
    ${strip()}
    <div class="gl mini">${K.dayGrid({ from: 9, to: 15, px: 40, rail: true })}</div>
    <div class="grp"><div class="gh">AGENTS · 4 RUNNING</div><div class="gl">${K.runs2.slice(0, 3).map((r) => `<div class="nr run" data-item><span class="tm">${r.waiting ? "—" : r.eta}</span><div><b>${r.title}</b><small>${r.waiting ? K.waitingNote : r.lane + " · " + Math.round(r.pct * 100) + "%"}</small></div></div>`).join("")}</div></div>
  `, tabs(0));

  // 13 · month + agenda home (iOS Calendar list mode)
  const month = () => K.phone(`
    <div class="ch"><h2 class="mt" style="margin:0">December</h2><span class="pill">${I("layers", 12)} All</span></div>
    ${K.monthGrid()}
    <div class="dtt">Monday, Dec 1 · <span>79 min left in focus</span></div>
    <div class="gl">${rows(2, 8)}</div>
  `, tabs(0));

  const base = { round: 3, palette: nat.palette };
  const fresh = [
    { ...base, id: "ncal", n: 11, name: "Native + Calendar tab",
      tagline: "08 as is, plus an iOS-Calendar tab (Day / Week / Month)",
      concept: "Keeps 08's Today list as home and adds a Calendar tab that works like Apple Calendar: a Day grid with hour rows, a Week grid and a Month view. Your entries are solid, Planner-placed blocks are dashed, and agent runs are thin bars on the right edge. It's familiar, and the calendar is one tap away.",
      moves: ["Calendar tab with a Day / Week / Month switch", "Day grid: solid = yours, dashed = Planner, side rail = agent runs", "Overnight landings in the all-day row", "Week grid with overnight-run moons"],
      facts: { Type: "SF Pro (system)", Effort: "M", Needs: "Calendar read of the owner's own calendars (EventKit) for their entries" },
      render: nat.render,
      views: [{ name: "Home · Today (as 08)", render: nat.render }, { name: "Calendar · Day", render: dayView }, { name: "Calendar · Week", render: weekView }, { name: "Calendar · Month", render: monthView }, plan] },
    { ...base, id: "nsplit", n: 12, name: "Native · calendar on Today",
      tagline: "The home screen opens with a compact day calendar",
      concept: "The calendar moves onto the home screen: a week strip and a compact 9–3 grid of the day at the top, running agents below. You see the shape of the day before the list. The full Day and Week views are under Calendar.",
      moves: ["Week strip + compact day grid at the top of Today", "Agent runs as a rail beside the grid", "Running agents list below", "Calendar tab for full Day / Week"],
      facts: { Type: "SF Pro (system)", Effort: "M", Needs: "EventKit read" },
      render: split,
      views: [{ name: "Home · Today with calendar", render: split }, { name: "Calendar · Day", render: dayView }, { name: "Calendar · Week", render: weekView }, review, plan] },
    { ...base, id: "nmonth", n: 13, name: "Native · month + agenda",
      tagline: "Month grid on top, the selected day's agenda below",
      concept: "Apple Calendar's list mode: a month grid with dots (filled = yours, ring = placed by agents), and the selected day as a Native list underneath. Good for seeing how much of each day agents booked across the month. The hour-by-hour Day grid is one tap away.",
      moves: ["Month grid with yours / agent dots", "Selected day's agenda as grouped rows", "Day and Week grids under Calendar", "Same dashed edge for agent-placed rows"],
      facts: { Type: "SF Pro (system)", Effort: "M", Needs: "EventKit read" },
      render: month,
      views: [{ name: "Home · month + agenda", render: month }, { name: "Calendar · Day", render: dayView }, { name: "Calendar · Week", render: weekView }, plan] },
  ];
  R.round = 3;
  R.subtitle = "Round 3 · Native + calendar (rounds 1–2 below)";
  R.intro = "<b>Round 3:</b> you picked <b>08 Native</b> but it lacked a calendar view. Here are three ways to add one in the same iOS look: 11 adds a Calendar tab (Day / Week / Month), 12 puts a compact calendar on the Today screen, 13 is a month grid with the day's agenda. Your entries are solid, Planner-placed blocks dashed, agent runs a thin rail. Earlier rounds are below. Schema: <a href=\"mcp-schema.md\" target=\"_blank\">mcp-schema.md</a>.";
  R.brief += " Round 3 (2026-11-30): owner picked 08 Native as closest but it lacks a calendar view; 11–13 add one three ways.";
  R.candidates.unshift(...fresh);
})();

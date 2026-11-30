// Shared sample data + builders for the agent-planner candidates.
// Data follows the MCP schema draft (mcp-schema.md): Task / Run / Attention request / Landing / Space.
// Scene: Monday Dec 1, 9:41. You are in a focus block; overnight work has landed; two spaces (Personal, Halcyon Labs).
window.KIT = window.KIT || {};

(() => {
  const P = {
    check: '<path d="M20 6 9 17l-5-5"/>',
    plus: '<path d="M12 5v14M5 12h14"/>',
    chevron: '<path d="m9 18 6-6-6-6"/>',
    down: '<path d="m6 9 6 6 6-6"/>',
    bolt: '<path d="M13 2 4 14h7l-1 8 9-12h-7z"/>',
    clock: '<circle cx="12" cy="12" r="9"/><path d="M12 7v5l3 2"/>',
    eye: '<path d="M2 12s4-7 10-7 10 7 10 7-4 7-10 7S2 12 2 12z"/><circle cx="12" cy="12" r="3"/>',
    hand: '<path d="M18 11V6a2 2 0 0 0-4 0M14 10V4a2 2 0 0 0-4 0v2M10 10.5V6a2 2 0 0 0-4 0v8"/><path d="M18 8a2 2 0 1 1 4 0v6a8 8 0 0 1-8 8h-2c-2.8 0-4.5-.86-5.99-2.34l-3.6-3.6a2 2 0 0 1 2.83-2.82L7 15"/>',
    moon: '<path d="M21 12.8A9 9 0 1 1 11.2 3a7 7 0 0 0 9.8 9.8z"/>',
    inbox: '<path d="M22 12h-6l-2 3h-4l-2-3H2"/><path d="M5.5 5.1 2 12v6a2 2 0 0 0 2 2h16a2 2 0 0 0 2-2v-6l-3.5-6.9A2 2 0 0 0 16.8 4H7.2a2 2 0 0 0-1.7 1.1z"/>',
    layers: '<path d="m12 2 10 5-10 5L2 7z"/><path d="m2 17 10 5 10-5M2 12l10 5 10-5"/>',
    alert: '<path d="M12 9v4M12 17h.01"/><path d="M10.3 3.9 1.8 18a2 2 0 0 0 1.7 3h17a2 2 0 0 0 1.7-3L13.7 3.9a2 2 0 0 0-3.4 0z"/>',
    play: '<path d="m6 4 14 8-14 8z"/>',
    lock: '<rect x="4" y="11" width="16" height="10" rx="2"/><path d="M8 11V7a4 4 0 0 1 8 0v4"/>',
    grid: '<rect x="3" y="3" width="7" height="7"/><rect x="14" y="3" width="7" height="7"/><rect x="3" y="14" width="7" height="7"/><rect x="14" y="14" width="7" height="7"/>',
    swap: '<path d="M7 16V4M3 8l4-4 4 4M17 8v12M21 16l-4 4-4-4"/>',
    cal: '<rect x="3" y="4" width="18" height="18" rx="2"/><path d="M16 2v4M8 2v4M3 10h18"/>',
    link: '<path d="M10 13a5 5 0 0 0 7.5.5l3-3a5 5 0 0 0-7-7l-1.7 1.7"/><path d="M14 11a5 5 0 0 0-7.5-.5l-3 3a5 5 0 0 0 7 7l1.7-1.7"/>',
    server: '<rect x="2" y="3" width="20" height="8" rx="2"/><rect x="2" y="13" width="20" height="8" rx="2"/><path d="M6 7h.01M6 17h.01"/>',
    user: '<circle cx="12" cy="8" r="4"/><path d="M4 21a8 8 0 0 1 16 0"/>',
  };
  KIT.icon = (name, size = 18, sw = 2) =>
    `<svg width="${size}" height="${size}" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="${sw}" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">${P[name] || ""}</svg>`;
  const I = KIT.icon;

  KIT.statusBar = () => `<div class="sb"><b>9:41</b><span>●●● ▮</span></div>`;
  KIT.homeBar = () => `<div class="hb"></div>`;
  KIT.phone = (body, tabs = "") => `${KIT.statusBar()}<div class="body">${body}</div>${tabs}${KIT.homeBar()}`;

  // ── Spaces (one backend each; merged only on the phone)
  KIT.spaces = [
    { id: "me", name: "Personal", host: "Hosted", short: "Me" },
    { id: "work", name: "Halcyon Labs", host: "Self-hosted · plan.halcyon.internal", short: "Work", policy: "Busy blocks outside Work" },
  ];
  KIT.date = "Mon, Dec 1";

  // ── You, right now (Task kind: focus)
  KIT.focus = { title: "Design review: sync conflict model", space: "work", start: "9:20", end: "11:00", left: 79, pct: 0.2 };

  // ── Runs (Run: lane, mode, progress, eta, health)
  KIT.runs = [
    { id: "r2", short: "B", title: "Agent B · hunt the flaky sync test", space: "work", mode: "Supervise", lane: "CI", health: "asks", pct: 0.3, eta: "—", next: "Asked a question 4 min ago", q: "Quarantine test_merge_retry, or keep retrying with a seed?" },
    { id: "r1", short: "A", title: "Agent A · migrate Settings to the new store", space: "work", mode: "Supervise", lane: "Local", health: "ok", pct: 0.64, eta: "10:30", next: "Check-in at 10:00" },
    { id: "r3", short: "Docs", title: "Docs refresh for v2 API", space: "work", mode: "Delegate", lane: "Cloud", health: "ok", pct: 0.2, eta: "11:40", next: "Lands ~11:40 · 10 min review" },
    { id: "r4", short: "Tahoe", title: "Tahoe weekend: lodging shortlist", space: "me", mode: "Delegate", lane: "Cloud", health: "ok", pct: 0.45, eta: "12:15", next: "Lands ~12:15 · 10 min" },
  ];

  // ── Landings (decision, recommendation, skim/deep, blocks, expiry, calibration)
  KIT.landings = [
    { id: "l1", title: "Cache layer: pick approach A or B", space: "work", decision: "Write-through (A) or event-sourced (B)?", rec: "B: 3× fewer conflicts in the replay test", skim: 5, deep: 30, cal: 42, blocks: 3, from: "Agent C", at: "2:47 am", when: "11:00" },
    { id: "l2", title: "GPU benchmark v3 results", space: "work", decision: "Accept the new baseline or rerun batch 4?", rec: "Accept: variance within 2%", skim: 5, deep: 20, blocks: 2, expires: "GPU reservation lapses Fri", from: "Benchmark · cluster", at: "3:12 am", when: "11:35" },
    { id: "l3", title: "Daycare comparison: 3 options", space: "me", decision: "Which 2 should you tour this week?", rec: "Maple St + Bright Path", skim: 3, deep: 15, blocks: 1, from: "Personal agent", at: "11:58 pm", when: "12:30" },
  ];
  KIT.idle = { slots: 1, since: "9:05", next: "Profile cold start on Android", ready: true };
  KIT.tonight = [
    { title: "Nightly eval sweep · 4 configs", ready: true, run: "6 h" },
    { title: "Backfill usage metrics for Q4", ready: true, run: "3 h" },
    { title: "Rewrite onboarding copy", ready: false, q: 3 },
  ];
  KIT.stats = { landed: 3, skim: 13, deep: 65, agentH: 11.5, leverage: 6.2 };

  // ── helpers
  KIT.sp = (id) => KIT.spaces.find((s) => s.id === id);
  KIT.bar = (pct, cls = "pb") => `<span class="${cls}"><i style="width:${Math.round(pct * 100)}%"></i></span>`;
  KIT.tag = (txt, cls = "") => `<span class="tag ${cls}">${txt}</span>`;

  // ── Shared builder: the day in lanes (time runs down, lanes across). 8:00–14:00, 80px/h.
  const H0 = 8, PX = 80;
  const y = (t) => { const [h, m] = t.split(":").map(Number); return Math.round((h - H0 + m / 60) * PX); };
  const blocks = [
    // [lane, start, end, title, cls]
    [0, "9:00", "9:20", "Launch", "you launch"],
    [0, "9:20", "11:00", "Focus · sync review", "you focus sp-work"],
    [0, "11:00", "11:35", "Land · cache", "you land sp-work"],
    [0, "11:35", "11:55", "Land · bench", "you land sp-work"],
    [0, "12:30", "12:45", "Land · daycare", "you land sp-me"],
    [0, "13:00", "13:20", "Check-ins", "you win"],
    [1, "9:05", "10:30", "Agent A · Settings", "run sp-work"],
    [1, "10:35", "13:30", "Idle slot", "run idle"],
    [2, "8:40", "12:00", "Agent B · asks", "run sp-work asks"],
    [3, "9:10", "11:40", "Docs v2", "run sp-work"],
    [3, "9:30", "12:15", "Tahoe", "run sp-me off"],
  ];
  const dots = [["10:00", "Agent A check-in"], ["9:37", "Agent B asks"]];
  KIT.lanes = ({ heads = ["You", "Local", "CI", "Cloud"], busyOnly = false } = {}) => {
    const hours = Array.from({ length: 7 }, (_, i) => `<div class="hr" style="top:${i * PX}px"><span>${H0 + i > 12 ? H0 + i - 12 : H0 + i}${H0 + i >= 12 ? "p" : "a"}</span></div>`).join("");
    const bl = blocks.map(([l, s, e, t, c]) => {
      const work = c.includes("sp-work");
      const label = busyOnly && work ? "Work · busy" : t;
      return `<div class="blk l${l} ${c}${busyOnly && work ? " busy" : ""}" style="top:${y(s)}px;height:${Math.max(y(e) - y(s) - 2, 16)}px"><b>${label}</b></div>`;
    }).join("");
    const dt = dots.map(([t, n]) => `<div class="dot" style="top:${y(t) - 5}px" title="${n}"></div>`).join("");
    return `<div class="lanes">
      <div class="lh"><span></span>${heads.map((h) => `<span>${h}</span>`).join("")}</div>
      <div class="lg" style="height:${6 * PX + 10}px">
        ${hours}${bl}${dt}
        <div class="landed" style="top:-2px">▲ overnight: benchmark landed 3:12 · Agent C landed 2:47</div>
        <div class="nowl" style="top:${y("9:41")}px"><span>9:41</span></div>
      </div></div>`;
  };

  // ── Shared builder: the review queue (Landings).
  KIT.landingCard = (l, opts = {}) => `
    <div class="land sp-${l.space}" data-item>
      <div class="lt"><span class="spd"></span><small>${KIT.sp(l.space).short} · ${l.from} · ${l.at}</small>${l.expires ? `<em class="exp">${I("clock", 12)} ${l.expires}</em>` : ""}</div>
      <b class="ltt">${l.title}</b>
      <p class="ld">${l.decision}</p>
      <p class="lr">${I("check", 13)} <span>Recommends ${l.rec}</span></p>
      <div class="lm">
        <button class="skim">Skim · ${l.skim} min</button>
        <button class="deep">Deep · ${l.cal || l.deep} min${l.cal ? `<s>${l.deep}</s>` : ""}</button>
        <span class="blk2">unblocks ${l.blocks}</span>
      </div>
      ${opts.when ? `<div class="lw">${I("cal", 12)} Planned ${l.when}${l.space === "work" ? ` · <span>${I("lock", 11)} opens in Halcyon workspace</span>` : ""}</div>` : ""}
    </div>`;
  KIT.landingsHead = () => `<div class="lsum"><b>${KIT.stats.landed} landed overnight</b><span>${KIT.stats.skim} min to skim · ${KIT.stats.deep} min deep</span></div>`;

  // ── Shared builder: space switcher sheet + display mode set by the org.
  KIT.spacesSheet = (under = "") => `
    <div class="under">${under}</div>
    <div class="scrim"></div>
    <div class="sheet">
      <div class="grab"></div>
      <h3>Spaces</h3>
      <div class="spc on all"><span class="sw">${I("layers", 16)}</span><div><b>All spaces</b><small>Planned together on this phone</small></div>${I("check", 16)}</div>
      ${KIT.spaces.map((s) => `<div class="spc sp-${s.id}"><span class="sw">${I(s.id === "me" ? "user" : "server", 16)}</span><div><b>${s.name}</b><small>${s.host}</small></div></div>`).join("")}
      <div class="spc add"><span class="sw">${I("plus", 16)}</span><div><b>Add a space</b><small>Scan the QR code from your admin</small></div></div>
      <h4>How Halcyon Labs shows in All</h4>
      <div class="seg"><span>Side by side</span><span class="on">Busy blocks</span><span>Separate</span></div>
      <p class="pol">${I("lock", 12)} Set by Halcyon Labs. Work items show as “Work · 30 min” outside the Work space. Face ID to open Work.</p>
    </div>`;
})();

// ── Round 2 (schema v1): no mid-run asks (the agent's own app pings you; we only show "waiting"),
// and agents plan your day: your entries are fixed (solid), agent-placed blocks are movable (dashed).
(() => {
  const I = KIT.icon;
  KIT.cap = { cap: 180, booked: 155, quiet: "18:00" };
  KIT.plan = { by: "Planner", drafted: "7:40", accepted: "7:52", reshuffles: 2 };
  // who: "me" = your entry (fixed), "agent" = placed by a plan (movable)
  KIT.day = [
    { t: "9:00", e: "9:15", title: "Standup", who: "me", space: "work" },
    { t: "9:15", e: "9:25", title: "Launch Agent A + docs refresh", who: "agent", kind: "launch", space: "work", why: "both land before your 11:00 review" },
    { t: "9:25", e: "11:00", title: "Focus: sync conflict model", who: "agent", kind: "focus", space: "work", why: "3 tasks wait on this design", now: true },
    { t: "11:00", e: "11:35", title: "Review: cache layer A or B", who: "agent", kind: "review", space: "work", why: "unblocks 3 · landed 2:47 am" },
    { t: "11:35", e: "11:55", title: "Review: GPU benchmark v3", who: "agent", kind: "review", space: "work", why: "reservation lapses Fri" },
    { t: "12:00", e: "13:00", title: "Lunch with Sam", who: "me", space: "me" },
    { t: "13:00", e: "14:00", title: "1:1 with Priya", who: "me", space: "work" },
    { t: "14:15", e: "14:30", title: "Review: docs v2 + daycare shortlist", who: "agent", kind: "review", space: "work", why: "both land by 14:10" },
    { t: "16:45", e: "17:30", title: "School pickup", who: "me", space: "me" },
    { t: "21:30", e: "21:40", title: "Launch tonight: eval sweep + Q4 backfill", who: "agent", kind: "launch", space: "work", why: "9 agent-hours overnight, lands by 8:00" },
  ];
  KIT.runs2 = [
    { id: "a", short: "A", title: "Migrate Settings to the new store", space: "work", lane: "Local", pct: 0.64, eta: "10:30" },
    { id: "b", short: "B", title: "Hunt the flaky sync test", space: "work", lane: "CI", pct: 0.3, eta: "—", waiting: true },
    { id: "d", short: "Docs", title: "Docs refresh for v2 API", space: "work", lane: "Cloud", pct: 0.2, eta: "14:10" },
    { id: "t", short: "Tahoe", title: "Tahoe weekend: lodging shortlist", space: "me", lane: "Cloud", pct: 0.45, eta: "12:15" },
  ];
  KIT.waitingNote = `${I("clock", 12)} Waiting on you · answer in Claude ↗`;

  KIT.agenda = ({ from = 0, to = 99 } = {}) => KIT.day.slice(from, to).map((d) => `
    <div class="ag2 ${d.who} sp-${d.space}${d.now ? " now" : ""}" data-item>
      <div class="agt"><b>${d.t}</b><small>${d.e}</small></div>
      <div class="agb"><b>${d.title}</b>${d.who === "agent" ? `<small>${I("layers", 11)} Placed by Planner · ${d.why}</small>` : `<small>${I("lock", 11)} Yours · ${KIT.sp(d.space).short}</small>`}</div>
    </div>`).join("");

  KIT.capBar = () => `<div class="cap"><div class="capt"><b>Your time booked by agents</b><span>${Math.floor(KIT.cap.booked / 60)}h ${KIT.cap.booked % 60}m of ${KIT.cap.cap / 60}h</span></div><span class="capb"><i style="width:${Math.round(KIT.cap.booked / KIT.cap.cap * 100)}%"></i></span><small>No reviews after ${KIT.cap.quiet} · your entries never move</small></div>`;

  KIT.planDraft = () => `
    <div class="pd">
      <small>Drafted by ${KIT.plan.by} · ${KIT.plan.drafted}</small>
      <h3>Your Monday plan</h3>
      ${KIT.capBar()}
      ${KIT.day.filter((d) => d.who === "agent").map((d) => `<div class="pdr k-${d.kind}"><span>${d.t}</span><div><b>${d.title}</b><small>${d.why}</small></div></div>`).join("")}
      <div class="pdx">${I("alert", 13)} Not placed: <b>Rewrite onboarding copy</b> (needs 3 answers first) → tomorrow</div>
      <div class="pda"><button class="pri">Accept plan</button><button class="sec">Adjust</button></div>
    </div>`;
})();

// ── Round 3: calendar views for the Native direction (iOS Calendar idiom).
(() => {
  const I = KIT.icon;
  const hr = (t) => { const [h, m] = t.split(":").map(Number); return h + m / 60; };
  const lab = (h) => (h % 12 || 12) + (h < 12 ? " AM" : h === 12 ? " PM" : " PM");

  // Day grid: hour rows, your entries solid, agent-placed dashed, agent runs as a thin rail on the right.
  KIT.dayGrid = ({ from = 8, to = 22, px = 54, rail = true } = {}) => {
    const y = (t) => Math.round((hr(t) - from) * px);
    const rows = Array.from({ length: to - from + 1 }, (_, i) => `<div class="gr" style="top:${i * px}px"><span>${lab(from + i)}</span></div>`).join("");
    const ev = KIT.day.filter((d) => hr(d.t) >= from && hr(d.t) < to).map((d) => `<div class="ge ${d.who} sp-${d.space}${d.now ? " now" : ""}" style="top:${y(d.t)}px;height:${Math.max(y(d.e) - y(d.t) - 1, 6)}px">${y(d.e) - y(d.t) >= 12 ? `<b class="${y(d.e) - y(d.t) < 20 ? "tiny" : ""}">${d.title}</b>` : ""}${y(d.e) - y(d.t) > 34 ? `<small>${d.who === "agent" ? "Planner · " + d.why : d.t + "–" + d.e}</small>` : ""}</div>`).join("");
    const runs = [["A", "9:15", "10:30", ""], ["Docs", "9:15", "14:10", ""], ["B", "8:00", "12:00", "w"], ["Tahoe", "9:30", "12:15", "me"]];
    const rl = rail ? runs.map(([n, s, e, c], i) => `<div class="gx ${c}" style="top:${y(s)}px;height:${y(e) - y(s)}px;right:${4 + i * 9}px" title="${n}"></div>`).join("") : "";
    return `<div class="dg${rail ? " rail" : ""}" style="height:${(to - from) * px + 8}px">${rows}${ev}${rl}<div class="gnow" style="top:${y("9:41")}px"><span>9:41</span></div></div>`;
  };
  KIT.allDay = () => `<div class="alld"><span>overnight</span><div>${I("check", 11)} Benchmark v3 landed 3:12</div><div>${I("check", 11)} Agent C landed 2:47</div></div>`;

  // Week: Mon 1 – Sun 7.
  KIT.week = [
    KIT.day.map((d) => [d.t, d.e, d.who, d.title, d.space]),
    [["9:00", "9:15", "me", "Standup", "work"], ["9:30", "11:30", "agent", "Focus: API v3", "work"], ["13:00", "13:30", "agent", "Review: eval sweep", "work"], ["15:00", "16:00", "me", "Design crit", "work"], ["21:30", "21:40", "agent", "Launch", "work"]],
    [["9:00", "9:15", "me", "Standup", "work"], ["10:00", "12:00", "me", "Offsite prep", "work"], ["14:00", "14:30", "agent", "Review", "work"], ["18:30", "20:00", "me", "Dinner", "me"]],
    [["9:00", "9:15", "me", "Standup", "work"], ["9:30", "11:00", "agent", "Focus", "work"], ["11:00", "11:20", "agent", "Review", "work"], ["16:45", "17:30", "me", "Pickup", "me"], ["21:30", "21:40", "agent", "Launch", "work"]],
    [["9:00", "9:15", "me", "Standup", "work"], ["10:00", "10:30", "agent", "Review: GPU", "work"], ["12:00", "13:00", "me", "Team lunch", "work"]],
    [["10:00", "12:00", "me", "Soccer", "me"]],
    [["17:00", "17:20", "agent", "Plan week", "me"]],
  ];
  KIT.weekGrid = ({ from = 8, to = 22, px = 30 } = {}) => {
    const y = (t) => Math.round((hr(t) - from) * px);
    const days = ["M", "T", "W", "T", "F", "S", "S"];
    const head = `<div class="wh"><span></span>${days.map((d, i) => `<span class="${i ? "" : "on"}"><small>${d}</small><b>${i + 1}</b></span>`).join("")}</div>`;
    const rows = Array.from({ length: (to - from) / 2 + 1 }, (_, i) => `<div class="gr" style="top:${i * 2 * px}px"><span>${(from + i * 2) % 12 || 12}${from + i * 2 < 12 ? "a" : "p"}</span></div>`).join("");
    const cols = KIT.week.map((evs, di) => `<div class="wc" style="left:calc(28px + ${di} * (100% - 28px) / 7)">${evs.map(([s, e, who, t, sp]) => `<div class="ge ${who} sp-${sp}" style="top:${y(s)}px;height:${Math.max(y(e) - y(s) - 1, 6)}px"><b>${y(e) - y(s) > 22 ? t : ""}</b></div>`).join("")}${[0, 1, 3].includes(di) ? `<div class="night" style="top:${y("21:45")}px;height:${y("22:00") - y("21:45") + 6}px">${I("moon", 9)}</div>` : ""}</div>`).join("");
    return `${head}<div class="wg" style="height:${(to - from) * px + 8}px">${rows}${cols}<div class="gnow" style="top:${y("9:41")}px;left:28px;width:calc((100% - 28px)/7)"></div></div>`;
  };

  // Month: December with dots (filled = yours, ring = placed by agents, moon = overnight runs).
  KIT.monthGrid = () => {
    const marks = { 1: "mam", 2: "mam", 3: "ma", 4: "mam", 5: "ma", 6: "m", 7: "a", 8: "ma", 9: "mam", 10: "ma", 11: "ma", 12: "m", 15: "ma", 16: "ma", 17: "a", 18: "m" };
    const cells = [...Array(31)].map((_, i) => { const d = i + 1, mk = marks[d] || ""; return `<span class="${d === 1 ? "sel" : ""}"><b>${d}</b><i>${mk.includes("m") ? "<u class=m></u>" : ""}${mk.includes("a") ? "<u class=a></u>" : ""}</i></span>`; }).join("");
    return `<div class="mg"><div class="mh">${["M", "T", "W", "T", "F", "S", "S"].map((d) => `<span>${d}</span>`).join("")}</div><div class="mc">${cells}</div></div>`;
  };
})();

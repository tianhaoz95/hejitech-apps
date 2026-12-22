// Kiln shell UI: today's shell (baseline) + 7 directions (round 1) + 3 Home + Canvas combos (round 2). Each render() returns one 390×844 Android
// screen; styles live in css/candidates.css under `.scr.<id>` (and `.scr.<id>.dark`).
(() => {
  const { icon: I, statusBar, homeBar, turns, running, approval: A, plugins, activity, status: S, md, teaTimer, capFor } = KIT;
  const phone = (body) => `${statusBar()}${body}${homeBar()}`;
  const sheet = (base, inner) => base.replace(/<div class="hb"><\/div>$/, "") + `<div class="scrim"></div>${inner}${homeBar()}`;

  // ─── 0 · Today's shell (AgentScreen.kt, Components.kt, Screens.kt) ───────────────────────────
  const now = {
    strip: (tab) => `<div class="strip"><div class="r1"><i class="dot"></i><b>kiln</b><span class="mono dim">${S.model}</span><span class="live">● ${S.live.grant} · ${S.live.who}</span></div>
      <div class="ktabs">${["agent", "plugins", "activity", "settings"].map((t) => `<span class="${t === tab ? "on" : ""}">${t}</span>`).join("")}</div></div>`,
    turn: (t, dark) => `<div class="u"><i>›</i>${t.ask}</div>
      ${t.thought ? `<div class="th">∴ ${t.thought.slice(0, 88)}…</div>` : ""}
      ${t.tools.map((x) => `<div class="tool"><i class="${x.status}">✓</i><b>${x.name}</b><span>${x.gist}</span></div>`).join("")}
      ${t.surface ? `<div class="surf"><div class="sh"><b>${t.surface.title}</b><span>open ↗</span></div>${teaTimer(dark, 170)}</div>` : ""}
      <div class="a">${md(t.reply)}</div><div class="n">${t.lane.label} · ${t.lane.secs}</div>`,
    shell: (dark, tab, body, bottom = true) => phone(`${now.strip(tab)}<div class="main">${body}</div>${bottom ? `<div class="st"><i class="dot"></i>ready · ${S.used}/${S.size} · ⚡ on-phone<span>+ new</span></div>
      <div class="comp"><span>Ask, or describe something to build…</span><i>↑</i></div>` : ""}`),
    agent: (dark) => now.shell(dark, "agent", turns.map((t) => now.turn(t, dark)).join("")),
    approval: (dark) => sheet(now.agent(dark), `<div class="sheet"><small>KILN · AGENT</small><h3>Install “Tea Timer” v1</h3>
      <p>·  Show notifications</p><p>·  Keep the screen on while a timer runs</p><p>·  Self-test passed (6/6)</p>
      <div class="kb pri">Install and allow</div><div class="kb bad">Don't install</div></div>`),
    plugins: (dark) => now.shell(dark, "plugins", `<div class="kgrid">${plugins.map((p) => `<div class="pl"><div class="ic">${p.icon}</div><b>${p.name}</b><small>details</small></div>`).join("")}</div>`, false),
    activity: (dark) => now.shell(dark, "activity", activity.map((e) => `<div class="act"><div><i class="o ${e.outcome}"></i><b>${e.who}</b><span>${e.t}</span></div><small>${e.grant} · ${e.action} · ${e.outcome}</small></div>`).join(""), false),
    settings: (dark) => now.shell(dark, "settings", `<div class="set"><h6>APPEARANCE</h6><div class="kseg"><span>System</span><span class="on">${dark ? "Dark" : "Light"}</span><span>${dark ? "Light" : "Dark"}</span></div>
      <h6>ON THIS PHONE</h6><b>Quick actions on the phone's own model</b><p>LFM3 Omni 2B, bundled with Kiln. Torch, alarms, messages, battery and other phone actions in a second or two, offline.</p><small>ready</small>
      <h6>MAIN MODEL</h6><div class="kseg"><span class="on">DeepSeek</span><span>Local / OpenAI-compatible</span></div><label>DeepSeek API key</label><div class="inp"></div><label>Model</label><div class="inp">deepseek-v4-flash</div><div class="kb pri">Save and restart the agent</div></div>`, false),
  };

  // ─── 1 · Console ──────────────────────────────────────────────────────────────────────────────
  const con = {
    turn: (t, dark) => `<div class="u">› ${t.ask}</div>
      ${t.thought ? `<div class="th">✻ ${t.thought.slice(0, 70)}…</div>` : ""}
      ${t.tools.map((x) => `<div class="tl"><i>⏺</i><b>${x.name}</b><span>(${x.gist})</span></div>`).join("")}
      ${t.tools.length ? `<div class="res">⎿ ${t.tools.length === 1 ? "done" : `${t.tools.length} calls · done`}</div>` : ""}
      ${t.surface ? `<div class="surf"><div class="sh">┌ ${t.surface.plugin} <span>open ↗</span></div>${teaTimer(dark, 150)}</div>` : ""}
      <div class="a">${md(t.reply)}</div><div class="lane l-${t.lane.kind}">${t.lane.kind === "phone" ? "⚡ phone" : "◆ deepseek"} · ${t.lane.secs}</div>`,
    shell: (tab, body, comp = true) => phone(`<div class="hd"><b>kiln</b><i class="dot"></i><span>${S.state}</span><span class="r">${S.model} <em>+ ⚡</em></span></div>
      <div class="main">${body}</div>
      ${comp ? `<div class="comp"><div class="in">› <span>ask or build…</span><u></u></div><div class="meter"><i style="width:7%"></i><span>${S.used}/${S.size} · ● ${S.live.grant}·${S.live.who}</span></div></div>` : ""}
      <div class="keys">${["agent", "plugins", "activity", "settings"].map((t, i) => `<span class="${t === tab ? "on" : ""}"><kbd>${i + 1}</kbd>${t}</span>`).join("")}</div>`),
    agent: (dark) => con.shell("agent", turns.map((t) => con.turn(t, dark)).join("") + `<div class="u">› ${running.ask}</div><div class="tl run"><i>⏺</i><b>${running.tool.name}</b><span>(${running.tool.gist})</span></div><div class="res">⎿ running… <kbd>esc</kbd> to stop</div>`),
    approval: (dark) => sheet(con.agent(dark), `<div class="sheet"><div class="bx">agent wants to install</div><div class="pl">🍵 <b>tea-timer</b> v1 <span>✓ self-test 6/6</span></div><div class="cap">+ notify · show notifications</div><div class="cap">+ wake · keep the screen on</div><div class="opt on">❯ 1. Install and allow</div><div class="opt">&nbsp; 2. Don't install</div></div>`),
    plugins: () => con.shell("plugins", `<div class="ls">${plugins.map((p) => `<div class="pr"><span class="e">${p.icon}</span><b>${p.id}</b><em>v${p.v}</em><span class="caps">${p.caps.join(" ")}</span></div>`).join("")}</div>`, false),
    activity: () => con.shell("activity", `<div class="log">${activity.map((e) => `<div class="klg"><span class="t">${e.t}</span><span class="o ${e.outcome}">${{ allowed: "allowed", "asked-allowed": "you ✓", "asked-denied": "you ✗", failed: "failed" }[e.outcome]}</span><b>${e.who}</b> ${e.grant}<div class="ac">${e.action}</div></div>`).join("")}</div>`, false),
  };

  // ─── 2 · Task cards ───────────────────────────────────────────────────────────────────────────
  const task = {
    card: (t, dark, open) => `<div class="card"><div class="q">${t.ask}</div>
      ${open ? `<div class="steps">${t.tools.map((x) => `<div class="s">${I("check", 14, 2.5)}<span>${x.name === "write" ? `Wrote ${x.gist.split("/").pop()}` : x.name === "plugin install" ? "Installed, self-test 6/6" : x.name === "plugin open" ? "Opened it" : x.name}</span></div>`).join("")}</div>`
        : `<div class="sum">${I("check", 14, 2.5)} ${t.tools.length} step${t.tools.length > 1 ? "s" : ""} · ${t.tools[0].name} ${I("down", 14)}</div>`}
      ${t.surface ? `<div class="surf">${teaTimer(dark, 168)}<div class="sb2"><b>🍵 ${t.surface.title}</b><span>Open</span></div></div>` : ""}
      <div class="a">${md(t.reply)}</div>
      <div class="lane l-${t.lane.kind}">${I(t.lane.kind === "phone" ? "bolt" : "cloud", 13)} ${t.lane.kind === "phone" ? "On this phone" : "DeepSeek"} · ${t.lane.secs}</div></div>`,
    nav: (tab) => `<div class="nav">${[["agent", "chat", "Ask"], ["plugins", "grid", "Built"], ["activity", "pulse", "Activity"], ["settings", "gear", "Settings"]].map(([t, ic, l]) => `<span class="${t === tab ? "on" : ""}">${I(ic, 20)}<small>${l}</small></span>`).join("")}</div>`,
    shell: (tab, title, body, comp = true) => phone(`<div class="hd"><h1>${title}</h1><span class="pill"><i class="dot"></i>Ready</span></div><div class="main">${body}</div>
      ${comp ? `<div class="comp"><span>Ask, or describe something to build</span><i>${I("up", 18, 2.5)}</i></div>` : ""}${task.nav(tab)}`),
    agent: (dark) => task.shell("agent", "Today", task.card(turns[0], dark, false) + task.card(turns[1], dark, true) +
      `<div class="card run"><div class="q">${running.ask}</div><div class="sum"><i class="spin"></i> Reading your calendar…</div></div>`),
    approval: (dark) => sheet(task.agent(dark), `<div class="sheet"><div class="grab"></div><div class="ph">🍵</div><h3>Install Tea Timer?</h3><p class="sub">The agent built it and its self-test passed (6 of 6).</p>
      <div class="caps"><div>${I("bell", 18)} Show notifications</div><div>${I("sun", 18)} Keep the screen on while timing</div></div>
      <div class="kb pri">Install</div><div class="kb">Not now</div></div>`),
    plugins: () => task.shell("plugins", "Built for you", `<div class="pls">${plugins.map((p) => `<div class="pc"><span class="e">${p.icon}</span><div><b>${p.name}</b><small>${p.desc}</small></div><em>${p.used}</em></div>`).join("")}</div>`, false),
  };

  // ─── 3 · Home ─────────────────────────────────────────────────────────────────────────────────
  const home = {
    widgets: () => `<div class="wg"><div class="w big" style="--t:${plugins[0].tint}"><span>🍵 Tea Timer</span><b>3:12</b><small>left · Green</small></div>
      <div class="w" style="--t:${plugins[1].tint}"><span>🛒 Groceries</span><b>4</b><small>to buy</small></div>
      <div class="w" style="--t:${plugins[3].tint}"><span>🚌 Bus times</span><b>6 min</b><small>Line 14</small></div></div>`,
    dock: () => `<div class="dock">${plugins.slice(2).map((p) => `<span><i>${p.icon}</i><small>${p.name}</small></span>`).join("")}<span><i class="all">${I("grid", 20)}</i><small>All</small></span></div>`,
    ask: () => `<div class="ask"><span>${I("spark", 18)} Ask or build anything</span><i>${I("mic", 20)}</i></div>`,
    agent: () => phone(`<div class="main"><div class="clock"><b>11:38</b><span>Tuesday, December 22</span></div>${home.widgets()}
      <div class="last"><small>${I("bolt", 12)} Just now, on this phone</small><p><b>Turn on the flashlight</b> · The flashlight is on.</p></div>${home.dock()}</div>${home.ask()}`),
    convo: (dark) => phone(`<div class="main dimmed"><div class="clock"><b>11:38</b><span>Tuesday, December 22</span></div>${home.widgets()}</div>
      <div class="cs"><div class="grab"></div><div class="csh"><b>Conversation</b><span>New</span></div>
      <div class="u">${turns[1].ask}</div><div class="work">${I("check", 13, 2.5)} Built Tea Timer · 4 steps · DeepSeek 38 s ${I("down", 13)}</div>
      <div class="surf">${teaTimer(dark, 150)}</div><div class="a">${md(turns[1].reply)}</div>${home.ask()}</div>`),
    approval: (dark) => sheet(home.agent(dark), `<div class="sheet"><div class="ph">🍵</div><h3>Add Tea Timer to your phone?</h3>
      <div class="caps"><span>${I("bell", 14)} Notifications</span><span>${I("sun", 14)} Screen on</span></div><p class="sub">Built by the agent · self-test passed</p>
      <div class="row"><div class="kb">Not now</div><div class="kb pri">Add</div></div></div>`),
    plugins: () => phone(`<div class="main"><h2 class="ttl">All plugins</h2><div class="kgrid">${plugins.map((p) => `<span><i style="--t:${p.tint}">${p.icon}</i><small>${p.name}</small></span>`).join("")}</div>
      <p class="hint">Long-press one to see what it can use, its versions, or remove it.</p></div>${home.ask()}`),
  };

  // ─── 4 · Canvas ───────────────────────────────────────────────────────────────────────────────
  const canvas = {
    top: (tab) => `<div class="hd"><div class="kseg">${["Canvas", "Thread"].map((t) => `<span class="${t === tab ? "on" : ""}">${t}</span>`).join("")}</div><span class="st"><i class="dot"></i>${I("bolt", 12)}</span></div>`,
    agent: (dark) => phone(`${canvas.top("Canvas")}<div class="main">
      <div class="big">${teaTimer(dark, 300)}<div class="cap"><b>🍵 Tea Timer</b><span>just built · v1</span></div></div>
      <div class="mini"><div class="m">${I("torch", 18)}<b>Flashlight</b><small>on</small></div><div class="m">🛒<b>Groceries</b><small>4 to buy</small></div><div class="m">🚌<b>Line 14</b><small>6 min</small></div></div></div>
      <div class="thread"><div class="tq">${turns[1].ask}</div><div class="ta">${md(turns[1].reply)}</div><div class="tw">${I("check", 12, 2.5)} 4 steps · DeepSeek · 38 s</div></div>
      <div class="comp"><span>Ask, or describe something to build</span><i>${I("up", 18, 2.5)}</i></div>`),
    thread: () => phone(`${canvas.top("Thread")}<div class="main th">${turns.map((t) => `<div class="tq">${t.ask}</div><div class="tw">${I("check", 12, 2.5)} ${t.tools.length} step${t.tools.length > 1 ? "s" : ""} · ${t.lane.kind === "phone" ? "on this phone" : "DeepSeek"} · ${t.lane.secs}</div>${t.surface ? `<div class="chip">🍵 ${t.surface.title} ↗</div>` : ""}<div class="ta">${md(t.reply)}</div>`).join("")}</div>
      <div class="comp"><span>Ask, or describe something to build</span><i>${I("up", 18, 2.5)}</i></div>`),
    approval: (dark) => sheet(canvas.agent(dark), `<div class="sheet"><div class="prev">${teaTimer(dark, 120)}</div><h3>Install Tea Timer?</h3><p class="sub">It can show notifications and keep the screen on while timing. Self-test passed.</p>
      <div class="row"><div class="kb">Not now</div><div class="kb pri">Install</div></div></div>`),
    plugins: () => phone(`${canvas.top("Canvas")}<div class="main"><div class="tiles">${plugins.map((p) => `<div class="tile" style="--t:${p.tint}"><span>${p.icon}</span><b>${p.name}</b><small>${p.glance}</small></div>`).join("")}</div></div>
      <div class="comp"><span>Ask, or describe something to build</span><i>${I("up", 18, 2.5)}</i></div>`),
  };

  // ─── 5 · Ledger ───────────────────────────────────────────────────────────────────────────────
  const capChips = [["torch", "torch", "on", "agent"], ["bell", "notify", "live", "tea-timer"], ["pin", "location", "off"], ["mic", "mic", "off"], ["camera", "camera", "off"]];
  const led = {
    bar: () => `<div class="hd"><b>kiln</b><span class="mdl">${I("cloud", 12)} deepseek · ${I("bolt", 12)} phone</span></div>
      <div class="caps">${capChips.map(([ic, n, s, who]) => `<span class="c ${s}">${I(ic, 15)}${s !== "off" ? `<small>${who}</small>` : ""}</span>`).join("")}<span class="more">${I("shield", 15)}</span></div>`,
    tool: (x) => `<div class="tool r-${x.risk}"><i>${I(capFor(x.cap === "file" ? "file" : x.cap), 15)}</i><b>${x.name}</b><span>${x.gist}</span><em>${x.risk}</em></div>`,
    turn: (t, dark) => `<div class="u">${t.ask}</div>${t.tools.map(led.tool).join("")}${t.surface ? `<div class="surf"><div class="sh"><b>🍵 Tea Timer</b><span>${I("bell", 12)} notify · ${I("sun", 12)} wake</span></div>${teaTimer(dark, 150)}</div>` : ""}<div class="a">${md(t.reply)}</div><div class="lane">${t.lane.label} · ${t.lane.secs}</div>`,
    shell: (tab, body, comp = true) => phone(`${led.bar()}<div class="main">${body}</div>${comp ? `<div class="comp"><span>Ask, or describe something to build…</span><i>${I("up", 18, 2.5)}</i></div>` : ""}
      <div class="nav">${[["agent", "chat", "Agent"], ["plugins", "grid", "Plugins"], ["activity", "shield", "Access"], ["settings", "gear", "Settings"]].map(([t, ic, l]) => `<span class="${t === tab ? "on" : ""}">${I(ic, 18)}<small>${l}</small></span>`).join("")}</div>`),
    agent: (dark) => led.shell("agent", turns.map((t) => led.turn(t, dark)).join("")),
    approval: (dark) => sheet(led.agent(dark), `<div class="sheet"><div class="who"><span class="av">◆</span><div><b>The agent</b><small>asks to install a plugin it built</small></div><em class="risk">medium</em></div>
      <h3>🍵 Tea Timer <span>v1</span></h3><div class="test">${I("check", 14, 2.5)} Ran headless with mocked access: 6 of 6 checks, no undeclared use</div>
      <div class="grant"><div>${I("bell", 16)}<b>Notifications</b><small>medium · asks again if it's ever used differently</small></div><div>${I("sun", 16)}<b>Keep screen on</b><small>low</small></div><div class="no">${I("globe", 16)}<b>No internet, no data, no contacts</b></div></div>
      <div class="row"><div class="kb">Don't install</div><div class="kb pri">Install</div></div><p class="aud">Logged in Access · you can revoke any of these later</p></div>`),
    plugins: () => led.shell("plugins", `<div class="pls">${plugins.map((p) => `<div class="pc"><span class="e">${p.icon}</span><div><b>${p.name}</b><span class="cl">${p.caps.map((c) => `<i title="${c}">${I(capFor(c.split(":")[0] === "data" ? c : c.split(":")[0] === "net" ? c : c), 13)}</i>`).join("")}</span></div><em>v${p.v}</em></div>`).join("")}</div>`, false),
    activity: () => led.shell("activity", `<div class="sum3"><div><b>${activity.filter((e) => e.outcome.endsWith("allowed")).length}</b><small>allowed today</small></div><div><b>${activity.filter((e) => e.outcome === "asked-denied").length}</b><small>you declined</small></div><div class="bad"><b>${activity.filter((e) => e.outcome === "failed").length}</b><small>failed</small></div></div>
      ${activity.map((e) => `<div class="ev ${e.outcome}"><span class="t">${e.t}</span><i>${I(capFor(e.grant), 15)}</i><div><b>${e.who === "agent" ? "Agent" : plugins.find((p) => p.id === e.who)?.name || e.who}</b> · ${e.action}<small>${e.outcome.replace("asked-", "you ")}</small></div></div>`).join("")}`, false),
  };

  // ─── 6 · Material ─────────────────────────────────────────────────────────────────────────────
  const mat = {
    nav: (tab) => `<div class="nav">${[["agent", "chat", "Agent"], ["plugins", "grid", "Plugins"], ["activity", "pulse", "Activity"], ["settings", "gear", "Settings"]].map(([t, ic, l]) => `<span class="${t === tab ? "on" : ""}"><i>${I(ic, 20)}</i><small>${l}</small></span>`).join("")}</div>`,
    shell: (tab, title, body, comp = true) => phone(`<div class="kbar"><h1>${title}</h1><span class="chip">${I("bolt", 14)} Phone + DeepSeek</span></div><div class="main">${body}</div>
      ${comp ? `<div class="comp"><span>Ask Kiln</span><i>${I("mic", 20)}</i></div>` : ""}${mat.nav(tab)}`),
    turn: (t, dark) => `<div class="u">${t.ask}</div><div class="ag"><div class="chips">${t.tools.map((x) => `<span>${I("check", 14, 2.5)}${x.name}</span>`).join("")}</div>
      ${t.surface ? `<div class="surf">${teaTimer(dark, 160)}<div class="sa"><b>Tea Timer</b><span>Open</span></div></div>` : ""}<p>${md(t.reply)}</p><small>${t.lane.kind === "phone" ? "On this phone" : "DeepSeek"} · ${t.lane.secs}</small></div>`,
    agent: (dark) => mat.shell("agent", "Kiln", turns.map((t) => mat.turn(t, dark)).join("")),
    approval: (dark) => sheet(mat.agent(dark), `<div class="dlg"><i class="hi">${I("shield", 24)}</i><h3>Install Tea Timer?</h3><p>The agent built this plugin. Its self-test passed. It will be able to:</p>
      <ul><li>${I("bell", 18)} Show notifications</li><li>${I("sun", 18)} Keep the screen on</li></ul><div class="acts"><span>Don't install</span><span class="pri">Install</span></div></div>`),
    plugins: () => mat.shell("plugins", "Plugins", `<div class="kgrid">${plugins.map((p) => `<div class="pc"><span class="e" style="--t:${p.tint}">${p.icon}</span><b>${p.name}</b><small>${p.desc}</small></div>`).join("")}</div>`, false),
    settings: (dark) => mat.shell("settings", "Settings", `<div class="list"><h6>Appearance</h6><div class="li"><div><b>Theme</b><small>${dark ? "Dark" : "Light"}</small></div></div><div class="li"><div><b>Dynamic color</b><small>Use your wallpaper's colors</small></div><span class="ksw on"></span></div>
      <h6>On this phone</h6><div class="li"><div><b>Quick actions on the phone's model</b><small>LFM3 Omni 2B · ready</small></div><span class="ksw on"></span></div>
      <h6>Main model</h6><div class="li"><div><b>Provider</b><small>DeepSeek · deepseek-v4-flash</small></div></div><div class="li"><div><b>API key</b><small>Not set</small></div></div></div>`, false),
  };

  // ─── 7 · One hand ─────────────────────────────────────────────────────────────────────────────
  const one = {
    dock: (tab, sugg = true) => `${sugg ? `<div class="sugg"><span>How's my battery?</span><span>Start Tea Timer</span><span>Bus times</span></div>` : ""}
      <div class="comp"><i class="mic">${I("mic", 24)}</i><span>Ask or build…</span><i class="go">${I("up", 18, 2.5)}</i></div>
      <div class="ktabs"><span class="st"><i class="dot"></i>ready · ${I("bolt", 11)}</span>${["agent", "plugins", "activity", "settings"].map((t) => `<span class="${t === tab ? "on" : ""}">${t}</span>`).join("")}</div>`,
    agent: (dark) => phone(`<div class="main"><div class="spacer"></div>${turns.map((t) => `<div class="u">${t.ask}</div>${t.surface ? `<div class="surf">${teaTimer(dark, 160)}</div>` : ""}<div class="a">${md(t.reply)}</div><div class="w">${I("check", 12, 2.5)} ${t.tools.length} step${t.tools.length > 1 ? "s" : ""} · ${t.lane.kind === "phone" ? "on this phone" : "DeepSeek"} · ${t.lane.secs}</div>`).join("")}</div>${one.dock("agent")}`),
    approval: (dark) => sheet(one.agent(dark), `<div class="sheet"><h3>Install Tea Timer?</h3><p>Notifications · screen on while timing · self-test passed</p><div class="big pri">Install</div><div class="big">Not now</div></div>`),
    plugins: () => phone(`<div class="main"><div class="spacer"></div><div class="pl">${plugins.map((p) => `<div class="r"><span>${p.icon}</span><b>${p.name}</b><small>${p.glance}</small></div>`).join("")}</div></div>${one.dock("plugins", false)}`),
  };

  // ─── Round 2 · Home + Canvas: a fixed set of phone widgets, then what the agent made ──────────
  const F = KIT.fixed;
  const fx = {
    // The fixed set: drawn by Kiln itself from on-phone sources, never plugin-written.
    tile: (k) => ({
      event: `<div class="fw" data-k="event"><span>${I("alarm", 13)} Next</span><b>${F.event.title}</b><small>${F.event.when}</small></div>`,
      weather: `<div class="fw" data-k="weather"><span>${I("sun", 13)} ${F.weather.place}</span><b>${F.weather.temp} <em>${F.weather.sky}</em></b><small>${F.weather.next}</small></div>`,
      battery: `<div class="fw" data-k="battery"><span>${I("battery", 13)} Battery</span><b>${F.battery.pct}</b><small>${F.battery.left}</small></div>`,
      messages: `<div class="fw" data-k="messages"><span>${I("chat", 13)} Messages</span><b>${F.messages.count} new</b><small>${F.messages.from}</small></div>`,
    })[k],
    ask: (ph = "Ask or build anything") => `<div class="ask"><span>${I("spark", 18)} ${ph}</span><i>${I("mic", 20)}</i></div>`,
    madeHd: (edit = true) => `<div class="sec"><b>${I("spark", 13)} Made by Kiln</b>${edit ? "<span>Edit</span>" : ""}</div>`,
    // A plugin's glance as the shell draws it natively (manifest glance: value, text, optional rows/progress).
    glance: (p, rich = false) => `<div class="gw" style="--t:${p.tint}"><div class="gh"><span>${p.icon}</span><small>${p.name}</small></div><b>${p.gl.value}</b><small>${p.gl.text}</small>
      ${rich && p.gl.rows ? `<ul>${p.gl.rows.map((r) => `<li>${r}</li>`).join("")}</ul>` : ""}${p.gl.progress != null ? `<div class="pg"><i style="width:${p.gl.progress}%"></i></div>` : ""}</div>`,
    teaLive: (dark, h) => `<div class="hero"><div class="tt ${dark ? "dk" : ""}" style="height:${h}px"><div class="tt-ring run"><b>3:12</b><small>Green · 80°C</small></div><div class="tt-pre"><span>Pause</span><span class="on">+1 min</span></div></div>
      <div class="cap"><b>🍵 Tea Timer</b><span>live · made today</span></div></div>`,
    convo: (dark, base) => base.replace(/<div class="hb"><\/div>$/, "").replace('<div class="main">', '<div class="main dim">') + `<div class="cs"><div class="grab"></div><div class="csh"><b>Conversation</b><span>${I("plus", 14)} New</span></div>
      <div class="u">${turns[0].ask}</div><div class="work">${I("bolt", 12)} On this phone · 2.6 s</div><div class="a">The flashlight is on.</div>
      <div class="u">${turns[1].ask}</div><div class="work">${I("check", 13, 2.5)} Built Tea Timer · 4 steps · DeepSeek 38 s ${I("down", 13)}</div>
      <div class="a">${md(turns[1].reply)}</div><div class="pin">${I("home", 14)} Added to Home</div>${fx.ask("Reply or ask something new")}</div>${homeBar()}`,
    approval: (dark, base) => sheet(base, `<div class="sheet"><div class="prev">${teaTimer(dark, 112)}</div><h3>Add Tea Timer?</h3>
      <div class="caps"><span>${I("bell", 14)} Notifications</span><span>${I("sun", 14)} Screen on</span></div><p class="sub">Built by the agent · self-test passed 6/6</p>
      <div class="opt"><span>${I("home", 15)} Show on Home</span><i class="tg on"></i></div>
      <div class="row"><div class="kb">Not now</div><div class="kb pri">Add</div></div></div>`),
    edit: () => phone(`<div class="eh"><b>Edit Home</b><span>Done</span></div><div class="main">
      <div class="sec"><b>${I("shield", 13)} Your phone</b><small>drawn by Kiln, always on device</small></div>
      ${[["event", "Next event", "Calendar"], ["weather", "Weather", "Location, one request an hour"], ["battery", "Battery", ""], ["messages", "Messages", "Unread texts"], ["alarm", "Next alarm", ""], ["steps", "Steps", "Activity sensor"]].map(([k, n, s], i) => `<div class="er"><span>${n}<small>${s}</small></span><i class="tg ${i < 4 ? "on" : ""}"></i></div>`).join("")}
      <div class="sec"><b>${I("spark", 13)} Made by Kiln</b><small>drag to reorder · newest first</small></div>
      ${plugins.map((p, i) => `<div class="er"><span>${p.icon} ${p.name}<small>${p.gl.value} · ${p.gl.text}</small></span><i class="tg ${i < 5 ? "on" : ""}"></i></div>`).join("")}</div>`),
  };

  // 08 · Home canvas (the owner's combo): clock, the fixed 2×2, then the agent's newest surface large and its glances as tiles.
  const hc = {
    home: (dark) => phone(`<div class="main"><div class="clk"><b>11:38</b><span>Tue, Dec 22 · ${I("alarm", 12)} ${F.alarm}</span></div>
      <div class="fg">${["event", "weather", "battery", "messages"].map(fx.tile).join("")}</div>
      ${fx.madeHd()}${fx.teaLive(dark, 196)}<div class="tg2">${plugins.slice(1).map((p) => fx.glance(p)).join("")}</div></div>${fx.ask()}`),
  };
  // 09 · Strip and stack: the fixed set squeezed into one header, the agent's widgets as a stack of rich live cards.
  const hs = {
    home: (dark) => phone(`<div class="main"><div class="hdr"><div class="clk"><b>11:38</b><span>Tuesday, Dec 22</span></div>
      <ul class="facts"><li>${I("sun", 13)} ${F.weather.temp} ${F.weather.sky} · ${F.weather.next}</li><li>${I("alarm", 13)} ${F.event.title} · ${F.event.when}</li><li>${I("chat", 13)} ${F.messages.count} new · ${F.messages.from}</li><li>${I("battery", 13)} ${F.battery.pct} · ${F.battery.left}</li></ul></div>
      ${fx.madeHd()}<div class="stack">${fx.teaLive(dark, 150)}${[plugins[3], plugins[1], plugins[4]].map((p) => fx.glance(p, true)).join("")}</div></div>${fx.ask()}`),
  };
  // 10 · Carousel: the fixed set as big readable widgets, the agent's things one at a time in a swipeable row, then a dock.
  const hk = {
    home: (dark) => phone(`<div class="main"><div class="clk"><b>11:38</b><span>Tuesday, December 22</span></div>
      <div class="fg big"><div class="fw wide" data-k="event"><span>${I("alarm", 13)} Today</span><b>${F.event.title} <em>${F.event.when}</em></b><small>${F.event.after}</small></div>
      ${["weather", "messages", "battery"].map(fx.tile).join("")}</div>
      ${fx.madeHd()}<div class="car">${fx.teaLive(dark, 170)}${fx.glance(plugins[3], true)}</div><div class="dots"><i class="on"></i><i></i><i></i><i></i><i></i><i></i></div>
      <div class="dock">${plugins.slice(1, 5).map((p) => `<span><i>${p.icon}</i></span>`).join("")}<span><i class="all">${I("grid", 20)}</i></span></div></div>${fx.ask()}`),
  };

  window.REVIEW = {
    key: "2026-12-22-kiln-shell-ui-v1",
    dir: "reports/2026-12-22-kiln-shell-ui",
    repo: "tianhaoz95/hejitech-apps",
    port: 8845,
    project: "projects/kiln",
    context: [
      "projects/kiln/CLAUDE.md",
      "projects/kiln/docs/decisions.md",
      "projects/kiln/apps/android/app/src/main/kotlin/com/hejitech/kiln/ui/AgentScreen.kt",
      "projects/kiln/apps/android/app/src/main/kotlin/com/hejitech/kiln/ui/Components.kt",
      "projects/kiln/apps/android/app/src/main/kotlin/com/hejitech/kiln/ui/Screens.kt",
      "projects/kiln/apps/android/app/src/main/kotlin/com/hejitech/kiln/ui/MainActivity.kt",
      "projects/kiln/apps/android/app/src/main/kotlin/com/hejitech/kiln/ui/Theme.kt",
    ],
    brief: "Owner, 2026-12-22: \"Now let's improve the UI, give me a few proposals.\" Kiln's shell is the phone's home screen: an agent console (conversation, tool calls, approval sheet), plus Plugins, Activity and Settings. Constraints from the project: the shell stays native Compose and is not a browser (plugins and presented views are the only web content); approvals are drawn by Kiln above everything; two lanes (on-phone LFM3 Omni 2B for quick actions, the main model for building) should stay understandable; light and dark both supported (Settings → Appearance).",
    title: "Kiln shell UI",
    subtitle: "Round 2: Home + Canvas · 10 directions + today's shell",
    heading: "How should Kiln's shell look?",
    intro: "<b>Round 2</b> (08–10, marked New): your direction was Home and Canvas combined, a fixed set of phone widgets and then what the agent made. Round 1 stays below with your hearts. Every mock is live HTML at phone size with the same conversation: a quick action on the phone's model, then building a Tea Timer plugin on DeepSeek. Open one to see its other screens (approval sheet, plugins, and more where it changes them). Heart and rate them, write what you'd change in the box under each, crown a winner, then <b>Copy summary</b> and paste it to any agent.",
    legend: ["<b>2</b> turns + 1 running", "<b>6</b> plugins", "<b>7</b> audit entries"],
    round: 2,
    frame: "phone",
    candidates: [
      {
        id: "now", n: 0, name: "Today", baseline: true, prefers: "dark",
        tagline: "Monospace console, tabs on top",
        render: ({ dark }) => now.agent(dark),
        views: [{ name: "Approval", render: ({ dark }) => now.approval(dark) }, { name: "Plugins", render: ({ dark }) => now.plugins(dark) },
          { name: "Activity", render: ({ dark }) => now.activity(dark) }, { name: "Settings", render: ({ dark }) => now.settings(dark) }],
      },
      {
        id: "hc", n: 8, name: "Home canvas", round: 2, mine: true,
        tagline: "Your phone at a glance, then what the agent made",
        concept: "Home (03) and Canvas (04) together, as you asked: a fixed set of phone widgets Kiln draws itself (next event, weather, battery, messages), then a 'Made by Kiln' section where the agent's newest surface runs large and every plugin it built shows its glance as a tile. The conversation is a sheet you pull up from the ask bar.",
        moves: ["Clock with the next alarm, then a fixed 2×2: Next event, Weather, Battery, Messages", "'Made by Kiln': the running or newest plugin large and live (Tea Timer counting down)", "Every other plugin as a glance tile in its own colour, drawn natively", "Ask bar with mic; the conversation is a pull-up sheet that says 'Added to Home'", "Install sheet with a 'Show on Home' switch; Edit Home picks the fixed set and orders the rest"],
        palette: [["Day", "#EFEBE5"], ["Glass", "rgba(255,255,255,.75)"], ["Ember", "#E8743B"], ["Night", "#0D0E10"]],
        facts: { Type: "Inter 56/250 clock, 22/600 values, 12 labels", Effort: "L", Needs: "Fixed widget sources (calendar, battery, SMS, alarm; weather needs a network source Kiln calls), a plugin glance in kiln.json + kiln.glance.set, Home order in settings, speech input for the mic" },
        render: ({ dark }) => hc.home(dark),
        views: [{ name: "Conversation", render: ({ dark }) => fx.convo(dark, hc.home(dark)) }, { name: "Approval", render: ({ dark }) => fx.approval(dark, hc.home(dark)) }, { name: "Edit Home", render: () => fx.edit() }],
        spec: {
          today: ["MainActivity opens on Tab.Agent; nothing on screen shows the phone's own state (time, events, battery, messages)", "A plugin shows nothing until opened; the Plugins tab is a grid of icons"],
          proposed: ["Home is the first screen: a clock, a fixed set of phone widgets Kiln draws itself, then 'Made by Kiln': the agent's newest live surface large and every plugin's glance as a tile", "Fixed widgets (Next event, Weather, Battery, Messages, Next alarm, Steps) are native Compose, read on the phone through the broker as caller 'kiln' and logged like any other use; the person picks which in Edit Home", "Agent-made widgets are plugin glances: manifest glance { value, text, rows?, progress? } the plugin updates with kiln.glance.set(); the shell draws them natively (no WebView on Home), plain text, length-capped, labelled with the plugin", "The newest or running plugin may show its live surface on Home (one WebView at most)", "The install sheet gains 'Show on Home' (on by default); the conversation is a bottom sheet over Home, opened from the ask bar"],
          files: ["projects/kiln/apps/android/app/src/main/kotlin/com/hejitech/kiln/ui/HomeScreen.kt (new)", "projects/kiln/apps/android/app/src/main/kotlin/com/hejitech/kiln/ui/FixedWidgets.kt (new: calendar, battery, SMS, alarm, weather sources)", "projects/kiln/apps/android/app/src/main/kotlin/com/hejitech/kiln/ui/MainActivity.kt (Home first, conversation as a sheet)", "projects/kiln/apps/android/core/src/main/kotlin/com/hejitech/kiln/core/caps/ (manifest glance, validation)", "projects/kiln/apps/android/core/src/main/kotlin/com/hejitech/kiln/core/plugins/PluginStore.kt (glance state, home order)", "projects/kiln/apps/android/app/src/main/assets/kiln.js (kiln.glance.set)", "projects/kiln/apps/android/app/src/main/assets/agents.md (publish a glance when a plugin has a status worth seeing)"],
          risks: ["Weather needs a network source Kiln itself calls (today only plugins reach the network, through net: grants): pick a no-key provider and say so in Settings, or leave Weather off by default", "Plugin-written text on Home: cap length, no markup, always labelled; rate-limit updates", "A live surface on Home costs memory and battery: only one, only while running", "Edit Home choices need storing (Settings)"],
          verify: ["Unit tests: glance validation (length, fields), home ordering", "On the OnePlus: build the tea timer, start it, press Home: the hero counts down; turn Weather off in Edit Home; a declined 'Show on Home' keeps it off Home", "Activity lists Kiln's own reads for the fixed widgets"],
        },
        design: [
          { kind: "flow", title: "What Home draws, and from where",
            today: { nodes: [{ id: "a", label: "Agent tab", sub: "first screen", col: 0, row: 0, type: "ui" }, { id: "g", label: "Plugins grid", sub: "icon + name", col: 1, row: 0, type: "ui" }], edges: [] },
            proposed: { nodes: [{ id: "os", label: "Phone sources", sub: "calendar, battery, SMS, alarm", col: 0, row: 0, type: "store", state: "new" }, { id: "w", label: "Weather", sub: "one request an hour", col: 0, row: 1, state: "new" },
              { id: "k", label: "Broker", sub: "caller: kiln, audited", col: 1, row: 0, state: "changed" }, { id: "p", label: "Plugin", sub: "kiln.glance.set()", col: 0, row: 2, type: "ui", state: "changed" },
              { id: "s", label: "PluginStore", sub: "+ glance, home order", col: 1, row: 2, type: "store", state: "changed" }, { id: "h", label: "Home", sub: "fixed set + Made by Kiln", col: 2, row: 1, type: "ui", state: "new" }],
              edges: [{ from: "os", to: "k", state: "new" }, { from: "w", to: "k", state: "new" }, { from: "k", to: "h", label: "fixed widgets", state: "new" }, { from: "p", to: "s", label: "value, text", state: "new" }, { from: "s", to: "h", label: "glances", state: "new" }] } },
          { kind: "code", title: "kiln.json: the glance a plugin may publish", lang: "json", after: '{\n  "id": "bus-times",\n  "capabilities": ["net:transit.example"],\n  "glance": { "value": "6 min", "text": "Line 14 · Elm St", "rows": ["Line 14 · 18 min", "Line 3 · 9 min"], "progress": null }\n}\n// value ≤ 12 chars, text ≤ 40, rows ≤ 3 × 40, plain text; updated with kiln.glance.set({...}), at most once a minute' },
        ],
      },
      {
        id: "hs", n: 9, name: "Strip and stack", round: 2,
        tagline: "Phone facts in one header, agent widgets as rich cards",
        concept: "The same idea with more room for what the agent made: the fixed set shrinks to four lines beside the clock, and the agent's widgets become full-width cards that can show a few rows (the next buses, what's left to buy) instead of one number. Reads like a personal dashboard the agent keeps adding to.",
        moves: ["Clock left, four fact lines right: weather, next event, messages, battery", "Agent widgets stacked full width, newest or running first", "Cards may show up to three rows and a progress bar (glance rows, progress)", "Same ask bar, conversation sheet and install switch as 08"],
        palette: [["Day", "#EFEBE5"], ["Card", "#FFFFFF"], ["Ember", "#E8743B"], ["Night", "#0D0E10"]],
        facts: { Type: "Inter 48/250 clock, 13 fact lines, 22/600 values", Effort: "L", Needs: "As 08, plus glance rows and progress" },
        render: ({ dark }) => hs.home(dark),
        views: [{ name: "Conversation", render: ({ dark }) => fx.convo(dark, hs.home(dark)) }, { name: "Approval", render: ({ dark }) => fx.approval(dark, hs.home(dark)) }, { name: "Edit Home", render: () => fx.edit() }],
      },
      {
        id: "hk", n: 10, name: "Carousel", round: 2,
        tagline: "Big phone widgets, the agent's things one swipe at a time",
        concept: "Puts the fixed set first and biggest (today's agenda across the top), and shows what the agent made one at a time in a swipeable row with a dock of the rest under it. Calmer: one live thing at a time, but you swipe to see the others.",
        moves: ["A wide 'Today' widget, then Weather, Messages, Battery", "'Made by Kiln' as a horizontal carousel with page dots, running plugin first", "A dock of four plugins and All", "Same ask bar, conversation sheet and install switch as 08"],
        palette: [["Day", "#EFEBE5"], ["Glass", "rgba(255,255,255,.75)"], ["Ember", "#E8743B"], ["Night", "#0D0E10"]],
        facts: { Type: "Inter 56/250 clock, 22/600 values", Effort: "L", Needs: "As 08, plus use counts for the dock" },
        render: ({ dark }) => hk.home(dark),
        views: [{ name: "Conversation", render: ({ dark }) => fx.convo(dark, hk.home(dark)) }, { name: "Approval", render: ({ dark }) => fx.approval(dark, hk.home(dark)) }, { name: "Edit Home", render: () => fx.edit() }],
      },
      {
        id: "con", n: 1, name: "Console", round: 1, prefers: "dark",
        tagline: "Today's terminal soul, done properly",
        concept: "Keep what makes Kiln feel like Claude Code on a phone, and clean it up: tool calls become a quiet tree under each request instead of boxes, the model and lane sit on one line, and the tabs move to the bottom where a thumb reaches them. For people who like seeing exactly what the agent does.",
        moves: ["Tool calls as ⏺ name(args) lines with one ⎿ result line per turn, no boxes", "One header line: state, main model, ⚡ when the phone model is up", "Context use and live capability use in a thin meter under the composer", "Tabs at the bottom as numbered keys", "Approval sheet as a framed terminal prompt with a selected option"],
        palette: [["Ink", "#0C0D0F"], ["Paper", "#F3F1EC"], ["Ember", "#E8743B"], ["Lane green", "#6CC28A"]],
        facts: { Type: "JetBrains Mono for chrome, Inter for prose", Effort: "S", Needs: "Nothing new: a restyle of AgentScreen and the tabs" },
        render: ({ dark }) => con.agent(dark),
        views: [{ name: "Approval", render: ({ dark }) => con.approval(dark) }, { name: "Plugins", render: ({ dark }) => con.plugins(dark) }, { name: "Activity", render: ({ dark }) => con.activity(dark) }],
      },
      {
        id: "task", n: 2, name: "Task cards", round: 1,
        tagline: "Each request is one card with its result",
        concept: "Turns become cards: what you asked, a one-line summary of the steps (tap to expand), the result and which model did it. Building shows a checklist so a long build reads as progress, not a wall of tool calls. Friendlier for people who don't care how the agent works; hides detail one tap down.",
        moves: ["A card per request: question, steps summary, result, lane chip", "Steps collapsed to one line; a build shows its checklist", "Lane as a chip: ⚡ On this phone · 2.6 s or ☁ DeepSeek · 38 s", "Bottom navigation with icons: Ask, Built, Activity, Settings", "Approval as a bottom sheet with the plugin's icon and plain-language access"],
        palette: [["Canvas", "#F4F2EE"], ["Card", "#FFFFFF"], ["Ember", "#D2602A"], ["Night", "#121315"]],
        facts: { Type: "Inter 15/600 questions, 15/400 replies", Effort: "M", Needs: "Group timeline items into turns (a User item starts one) and a friendly label per tool" },
        render: ({ dark }) => task.agent(dark),
        views: [{ name: "Approval", render: ({ dark }) => task.approval(dark) }, { name: "Plugins", render: ({ dark }) => task.plugins(dark) }],
        spec: {
          today: ["AgentScreen renders Timeline.items flat: User, Thought, Tool, Surface, Agent and Notice each as its own row (TimelineItem)"],
          proposed: ["Fold items into turns in core/timeline: Turn(ask, items, lane, durationMs), a User item starting each turn", "Render a TurnCard: steps summary from its Tool items, the last Surface, the Agent text, the lane Notice as a chip", "A friendly verb per tool title (write → Wrote <file>, plugin_install → Installed) in one table"],
          files: ["projects/kiln/apps/android/core/src/main/kotlin/com/hejitech/kiln/core/timeline/ (Turn, fold)", "projects/kiln/apps/android/app/src/main/kotlin/com/hejitech/kiln/ui/AgentScreen.kt", "projects/kiln/apps/android/core/src/test/kotlin/com/hejitech/kiln/core/ (turn folding tests)"],
          risks: ["Streaming: the open card must update in place while tools run", "Long builds with 20+ tool calls need the summary to stay one line"],
          verify: ["Unit tests for folding (quick turn, build turn, hand-off turn)", "On the OnePlus: torch, tea timer build, and a declined approval each read as one card"],
        },
      },
      {
        id: "home", n: 3, name: "Home", round: 1,
        tagline: "A home screen first, the agent one swipe up",
        concept: "Kiln is the phone's launcher, so the first screen could be a home screen: the time, live glances from your plugins (the tea timer counting down, groceries left), the plugins you use most, and an ask bar. The conversation is a sheet you pull up. The biggest change, and the one that makes Kiln feel like a phone rather than an app.",
        moves: ["Home: clock, plugin glances, last exchange, a dock of plugins", "Ask bar with mic at the bottom; the conversation is a pull-up sheet", "Finished builds collapse to one line in the sheet: Built Tea Timer · 4 steps", "Plugins tab becomes All plugins; long-press for access and versions", "Approval as a compact Add / Not now sheet"],
        palette: [["Day", "#EFEBE5"], ["Glass", "rgba(255,255,255,.7)"], ["Ember", "#E8743B"], ["Night", "#0D0E10"]],
        facts: { Type: "Inter Display 64/300 clock, 15 body", Effort: "L", Needs: "A glance from each plugin (a small `glance` entry in kiln.json the shell renders natively, or a tiny surface), use counts for the dock, speech input for the mic" },
        render: ({ dark }) => home.agent(dark),
        views: [{ name: "Conversation", render: ({ dark }) => home.convo(dark) }, { name: "Approval", render: ({ dark }) => home.approval(dark) }, { name: "All plugins", render: ({ dark }) => home.plugins(dark) }],
        spec: {
          today: ["MainActivity shows Tab.Agent first; plugins are a grid in Tab.Plugins; a plugin shows nothing until opened"],
          proposed: ["A Home screen as the start: clock, glances, recent exchange, dock, ask bar", "kiln.json gains an optional glance: { text, value } the plugin updates through the bridge (kiln.glance.set), drawn natively by the shell so no WebView runs on Home", "The conversation becomes a bottom sheet over Home", "The agent's guide (agents.md) tells it to publish a glance for plugins with a status worth seeing"],
          files: ["projects/kiln/apps/android/core/src/main/kotlin/com/hejitech/kiln/core/caps/ (manifest: glance)", "projects/kiln/apps/android/app/src/main/assets/kiln.js (kiln.glance.set)", "projects/kiln/apps/android/app/src/main/kotlin/com/hejitech/kiln/ui/ (HomeScreen.kt new, MainActivity.kt)", "projects/kiln/apps/android/app/src/main/assets/agents.md"],
          risks: ["A plugin's glance is plugin-written text on the home screen: limit length, no markup, and label who wrote it", "The ask bar must still reach the approval sheet and Activity quickly"],
          verify: ["Build the tea timer, start it, go Home: the glance counts down", "Plugin self-test covers glance updates"],
        },
        design: [
          { kind: "flow", title: "Where a glance comes from",
            today: { nodes: [{ id: "p", label: "Plugin", sub: "WebView, only when open", col: 0, row: 0, type: "ui" }, { id: "g", label: "Plugins grid", sub: "icon + name", col: 1, row: 0, type: "ui" }], edges: [] },
            proposed: { nodes: [{ id: "p", label: "Plugin", sub: "kiln.glance.set()", col: 0, row: 0, type: "ui", state: "changed" }, { id: "b", label: "Broker", sub: "plugin-scoped, rate-limited", col: 1, row: 0, state: "changed" },
              { id: "s", label: "PluginStore", sub: "+ glance", col: 2, row: 0, type: "store", state: "changed" }, { id: "h", label: "Home", sub: "native widget", col: 3, row: 0, type: "ui", state: "new" }],
              edges: [{ from: "p", to: "b", label: "text, value", state: "new" }, { from: "b", to: "s", state: "new" }, { from: "s", to: "h", state: "new" }] } },
        ],
      },
      {
        id: "canvas", n: 4, name: "Canvas", round: 1,
        tagline: "What the agent made fills the screen",
        concept: "Kiln's promise is that the agent makes the interface. So the main screen shows what it made: the latest plugin or view large, recent results as tiles, and the conversation as a slim thread under it. The words step back; the full thread is one tap away.",
        moves: ["Canvas / Thread switch at the top", "The newest surface large; recent results as small tiles", "The last exchange as a two-line thread strip above the composer", "Thread view lists turns with step summaries and links to their surfaces", "Install approval previews the plugin itself"],
        palette: [["Canvas", "#ECE8E1"], ["Ink", "#18191B"], ["Ember", "#E8743B"]],
        facts: { Type: "Inter, 13/500 captions", Effort: "M", Needs: "Results as tiles (the torch state, a plugin's glance): the same glance data as Home, or the last Surface per plugin" },
        render: ({ dark }) => canvas.agent(dark),
        views: [{ name: "Thread", render: ({ dark }) => canvas.thread(dark) }, { name: "Approval", render: ({ dark }) => canvas.approval(dark) }, { name: "Plugins", render: ({ dark }) => canvas.plugins(dark) }],
      },
      {
        id: "led", n: 5, name: "Ledger", round: 1,
        tagline: "Trust first: see what is used, by whom",
        concept: "On an OS where an agent and generated plugins touch your hardware, trust is the product. A capability bar under the status line shows torch, notifications, location, mic and camera, lit when something uses them and who. Tool calls carry their risk. The approval sheet says who asks, what was tested and exactly what is and isn't granted, and Activity becomes Access: a readable ledger.",
        moves: ["A capability bar: lit icons for what's in use, with who", "Tool rows show the capability icon and risk (low, medium, high)", "Approval: who asks, test result, each grant with its risk, what it can't do", "Activity becomes Access: day summary, then a ledger by time", "Plugins list shows each plugin's grants as icons"],
        palette: [["Paper", "#F5F3EF"], ["Ink", "#141518"], ["Low", "#2E8B57"], ["Medium", "#B88412"], ["High", "#C8423A"]],
        facts: { Type: "Inter, tabular numbers", Effort: "M", Needs: "Risk is already known per capability (core/caps); the day summary counts AuditLog entries" },
        render: ({ dark }) => led.agent(dark),
        views: [{ name: "Approval", render: ({ dark }) => led.approval(dark) }, { name: "Plugins", render: ({ dark }) => led.plugins(dark) }, { name: "Access", render: ({ dark }) => led.activity(dark) }],
      },
      {
        id: "mat", n: 6, name: "Material", round: 1,
        tagline: "A native Android app, Material 3",
        concept: "Make Kiln look like it belongs on Android: Material 3 top bar, navigation bar, tonal surfaces, chips for tool calls, a standard dialog for approvals, switches in Settings, and optional dynamic color from the wallpaper. Familiar and accessible; less character than the console.",
        moves: ["Top app bar with a lane chip", "Tool calls as assist chips under the reply", "Material dialog for approvals", "Navigation bar with icons and labels", "Settings as M3 list items with switches, plus Dynamic color"],
        palette: [["Surface", "#FFF8F5"], ["Primary", "#9C4A1F"], ["Container", "#FFDBCB"], ["Dark surface", "#1A120E"]],
        facts: { Type: "Roboto (system)", Effort: "M", Needs: "Use Material 3 components (the app already depends on material3); dynamic color is Android 12+" },
        render: ({ dark }) => mat.agent(dark),
        views: [{ name: "Approval", render: ({ dark }) => mat.approval(dark) }, { name: "Plugins", render: ({ dark }) => mat.plugins(dark) }, { name: "Settings", render: ({ dark }) => mat.settings(dark) }],
      },
      {
        id: "one", n: 7, name: "One hand", round: 1, prefers: "dark",
        tagline: "Everything within thumb reach",
        concept: "The OnePlus Open's outer screen is tall and narrow. Put every control in the bottom third: messages grow up from the composer, suggestions sit above it, a big mic button, and the tabs and status in one row under it. Bigger type, fewer words per turn.",
        moves: ["No header: status and tabs in one row at the bottom", "Messages anchored to the bottom, 17 px type", "Suggestion chips above the composer", "Big mic button and big approval buttons", "Plugins as a bottom-anchored list with glances"],
        palette: [["Night", "#0B0B0C"], ["Ember", "#F08045"], ["Day", "#F7F5F2"]],
        facts: { Type: "Inter 17/400", Effort: "S", Needs: "Speech input (Android SpeechRecognizer) for the mic; suggestions from recent requests and plugins" },
        render: ({ dark }) => one.agent(dark),
        views: [{ name: "Approval", render: ({ dark }) => one.approval(dark) }, { name: "Plugins", render: ({ dark }) => one.plugins(dark) }],
      },
    ],
  };
})();

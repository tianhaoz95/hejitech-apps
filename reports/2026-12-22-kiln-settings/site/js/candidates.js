// Kiln Settings redesign: config + candidates. Each candidate's CSS is scoped to `.scr.<id>` in css/candidates.css.
(() => {
  const { icon: I, statusBar, homeBar, S } = KIT;
  const phone = (body) => `${statusBar()}${body}${homeBar()}`;
  const m = S.main, L = m.local, P = S.phone;
  const sw = (on) => `<span class="ksw${on ? " on" : ""}"><i></i></span>`;
  const masked = (k) => (k ? "••••••••" : "");

  // ── 0 · Today: projects/kiln/apps/android/…/ui/Screens.kt SettingsScreen, as on the OnePlus ──
  const now = () => phone(`
    <div class="strip"><div class="r1"><span class="bk">‹</span><b>Settings</b><span class="dot"></span><span class="mono dm">${L.model}</span></div>
      <span class="live mono">● ${S.live}</span></div>
    <div class="main">
      <div class="sec">APPEARANCE</div>
      <div class="chs"><span class="on">System</span><span>Light</span><span>Dark</span></div>
      <div class="sec">ON THIS PHONE</div>
      <div class="pm"><div><div class="t">Quick actions on the phone's own model</div>
        <div class="d">${P.label}, bundled with Kiln. ${P.does}. Building plugins goes to the main model below.</div></div><span class="ch on">On</span></div>
      <div class="mono kst">${P.status}</div>
      <div class="sec">MAIN MODEL</div>
      <div class="chs"><span>DeepSeek</span><span class="on">Local / OpenAI-compatible</span></div>
      <label>Endpoint (…/v1)</label><div class="fld mono">${L.url}</div>
      <label>Model</label><div class="fld mono">${L.model}</div>
      <label>API key (optional)</label><div class="fld mono"></div>
      <span class="kb pri">Save and restart the agent</span>
      <div class="sec">PHONE</div>
      <span class="kb">Make Kiln the home screen</span><br><span class="kb">New conversation</span>
      <div class="sec">RUNTIME</div>
      <div class="mono kst">Kiln ${S.version} · dsh ${S.dsh}</div>
      <span class="kb">Show runtime log</span>
    </div>`);

  // ── 1 · Grouped ──
  const grp = {
    head: () => `<div class="top"><span class="bk">${I("chev", 20)}</span><span class="live">● ${S.live}</span></div><h1>Settings</h1>`,
    row: (ic, t, sub, end, cls = "") => `<div class="krow ${cls}"><span class="ic">${I(ic, 18)}</span><div class="tx"><b>${t}</b>${sub ? `<small>${sub}</small>` : ""}</div>${end}</div>`,
    page() {
      const r = grp.row, chev = `<span class="cv">${I("chev", 16)}</span>`;
      return phone(`<div class="main">${grp.head()}
        <div class="kgl">Models</div>
        <div class="kgrp">${r("bolt", "On-phone model", `${P.label} · ${P.status} · quick actions offline`, sw(P.on))}
          ${r("spark", "Main model", `${L.model} · local endpoint`, chev)}</div>
        <div class="kgl">Appearance</div>
        <div class="kgrp seg3"><span class="on">${I("phone", 16)}System</span><span>${I("sun", 16)}Light</span><span>${I("moon", 16)}Dark</span></div>
        <div class="kgl">Phone</div>
        <div class="kgrp">${r("home", "Home screen", "Kiln is your home screen", `<span class="ok">${I("check", 18)}</span>`)}
          ${r("grid", "Edit Home", "Phone widgets and what Kiln made", chev)}
          ${r("chat", "New conversation", "Start the agent fresh", "")}</div>
        <div class="kgl">About</div>
        <div class="kgrp">${r("info", `Kiln ${S.version}`, `dsh ${S.dsh}`, "")}${r("term", "Runtime log", "What the agent and the phone model printed", chev)}</div>
      </div>`);
    },
    sheet() {
      return grp.page().replace(homeBar(), "") + `<div class="scrim"></div><div class="sheet"><div class="grab"></div>
        <div class="sh"><b>Main model</b><span>${I("x", 18)}</span></div>
        <p class="hint">Builds plugins and takes anything the phone model hands off.</p>
        <div class="seg2"><span>DeepSeek</span><span class="on">Local / OpenAI-compatible</span></div>
        <label>Endpoint</label><div class="fld">${L.url}</div>
        <label>Model</label><div class="fld">${L.model}</div>
        <label>API key <i>optional</i></label><div class="fld ph">${I("lock", 14)} None</div>
        <span class="kb pri">Save and restart the agent</span>
        <p class="hint c">Keys stay on this phone.</p></div>${homeBar()}`;
    },
  };

  // ── 2 · Two lanes ──
  const lanes = {
    page(setUp = true) {
      return phone(`<div class="main">
        <div class="top"><span class="bk">${I("chev", 20)}</span><b>Settings</b><span class="live">● ${S.live}</span></div>
        <div class="kick">How Kiln answers you</div>
        <div class="ask">${I("chat", 16)} You ask <span>→ Kiln picks a lane</span></div>
        <div class="lane q"><div class="lh"><span class="li">${I("phone", 18)}</span><div><b>Quick · on this phone</b><small>${P.label} · offline · 2–5 s</small></div>${sw(P.on)}</div>
          <div class="ex"><span>Torch</span><span>Alarm at 6:30</span><span>Text Sam</span><span>Battery</span></div>
          <div class="kln"><span class="dot"></span>${P.status} · ${P.size} · ${P.ctx}</div></div>
        <div class="hand">${I("down", 16)} hands off what it can't do</div>
        ${setUp ? `<div class="lane b"><div class="lh"><span class="li">${I("spark", 18)}</span><div><b>Build · main model</b><small>${L.model} · ${L.url.replace("http://", "")}</small></div><span class="ed">Edit</span></div>
          <div class="ex"><span>Build a tea timer</span><span>Plan my week</span><span>Long questions</span></div>
          <div class="kln"><span class="dot"></span>${m.status} · context ${m.context}</div></div>`
        : `<div class="lane b off"><div class="lh"><span class="li">${I("spark", 18)}</span><div><b>Build · main model</b><small>Not set up</small></div></div>
          <p>Without it Kiln does quick phone actions only: it can't build plugins or answer long questions.</p>
          <div class="two"><span class="kb pri">Add a DeepSeek key</span><span class="kb">Use a local model</span></div></div>`}
        <div class="rule">${I("route", 14)} Build and change requests, and long ones, go straight to the main model.</div>
        <div class="list">
          <div class="it"><span>Theme</span><span class="kseg"><i class="on">System</i><i>Light</i><i>Dark</i></span></div>
          <div class="it"><span>Home screen</span><small>Kiln ${I("check", 14)}</small></div>
          <div class="it"><span>Edit Home</span><small>${I("chev", 14)}</small></div>
          <div class="it"><span>New conversation</span><small></small></div>
          <div class="it"><span>About and log</span><small>${S.version} ${I("chev", 14)}</small></div>
        </div></div>`);
    },
  };

  // ── 3 · Index ──
  const idx = {
    tile: (ic, c, t, v) => `<div class="krow"><span class="ic" style="--c:${c}">${I(ic, 18)}</span><div class="tx"><b>${t}</b><small>${v}</small></div><span class="cv">${I("chev", 16)}</span></div>`,
    page() {
      const t = idx.tile, on = S.perms.filter((p) => p.on).length;
      return phone(`<div class="main"><div class="top"><span class="bk">${I("chev", 20)}</span><span class="live">● ${S.live}</span></div><h1>Settings</h1>
        <div class="kcard hero"><span class="dot"></span><div><b>Kiln is ready</b><small>Main: ${L.model} · Phone: ${P.label}</small></div></div>
        <div class="kcard">${t("spark", "#E8743B", "Models", `${L.model} · ${P.label} on`)}${t("palette", "#8E6BD8", "Appearance", S.theme)}${t("home", "#3F9B6B", "Home", "Kiln is your home screen")}</div>
        <div class="kcard">${t("shield", "#C9A227", "Permissions", `${on} of ${S.perms.length} allowed`)}${t("pulse", "#4C86D8", "Activity", "Everything Kiln did on the phone")}${t("chat", "#3BA7C9", "Conversation", "Start a new one")}</div>
        <div class="kcard">${t("info", "#8A8F96", "About", `Kiln ${S.version} · runtime log`)}</div></div>`);
    },
    models() {
      return phone(`<div class="main"><div class="top"><span class="bk">${I("chev", 20)}</span><b>Models</b></div>
        <div class="kcap">On this phone</div>
        <div class="kcard pad"><div class="khl"><b>${P.label}</b>${sw(P.on)}</div><small>${P.does}.</small>
          <div class="specs"><span><i>Status</i>${P.status}</span><span><i>Size</i>${P.size}</span><span><i>Context</i>${P.ctx}</span></div></div>
        <div class="kcap">Main model</div>
        <div class="kcard"><div class="rad"><span class="r"></span><div><b>DeepSeek API</b><small>deepseek-v4-flash · needs a key</small></div></div>
          <div class="rad on"><span class="r"></span><div><b>Local or OpenAI-compatible</b><small>Ollama, LM Studio, any …/v1 endpoint</small></div></div>
          <div class="sub"><label>Endpoint</label><div class="fld">${L.url}</div><label>Model</label><div class="fld">${L.model}</div><label>API key · optional</label><div class="fld ph">None</div></div></div>
      </div><div class="kbar"><span>Changes take effect after a restart</span><span class="kb pri">Save and restart</span></div>`);
    },
    perms() {
      return phone(`<div class="main"><div class="top"><span class="bk">${I("chev", 20)}</span><b>Permissions</b></div>
        <p class="knote">Android asks you; Kiln never grants itself anything. Every use is in Activity.</p>
        <div class="kcard">${S.perms.map((p) => `<div class="pr"><div class="tx"><b>${p.name}</b><small>${p.why}</small></div>${p.on ? `<span class="okp">${I("check", 14)} Allowed</span>` : `<span class="kb sm">Allow</span>`}</div>`).join("")}</div></div>`);
    },
  };

  // ── 4 · Config file ──
  const cfg = {
    page() {
      const k = (s) => `<span class="k">${s}</span>`, v = (s) => `<span class="v">${s}</span>`, c = (s) => `<span class="c"># ${s}</span>`;
      const opt = (all, on) => all.map((o) => (o === on ? `<span class="o on">${o}</span>` : `<span class="o">${o}</span>`)).join(" ");
      return phone(`<div class="khd"><span>${I("chev", 18)}</span><b>settings</b><span class="pth">~/kiln</span><span class="live">● ${S.live}</span></div>
        <div class="main">
          <div class="kln">${c("appearance")}</div>
          <div class="kln ed">${k("theme")}${opt(["system", "light", "dark"], "dark")}<span class="chg">~</span></div>
          <div class="kln gap">${c("on this phone · quick actions, offline")}</div>
          <div class="kln">${k("phone_model")}<span class="o on">on</span><span class="kst"><i class="dot"></i>ready</span></div>
          <div class="kln sub">${k("model")}${v(P.label)}<span class="c">${P.size} · ${P.ctx}</span></div>
          <div class="kln gap">${c("main model · builds plugins, takes hand-offs")}</div>
          <div class="kln">${k("provider")}${opt(["local", "deepseek"], "local")}</div>
          <div class="kln">${k("endpoint")}${v(`"${L.url}"`)}</div>
          <div class="kln ed">${k("model")}${v(`"qwen3:14b"`)}<span class="cur"></span><span class="chg">~</span></div>
          <div class="kln">${k("api_key")}<span class="c">none · tap to add</span></div>
          <div class="kln gap">${c("phone")}</div>
          <div class="kln">${k("home_screen")}${v("kiln")}<span class="kst">✓</span></div>
          <div class="kln act"><span>new conversation ↵</span></div>
          <div class="kln gap">${c(`kiln ${S.version} · dsh ${S.dsh}`)}</div>
          <div class="log">${S.log.map((l) => `<div>${l}</div>`).join("")}</div>
        </div>
        <div class="diff"><span><b>2 changes</b> theme, model</span><span class="go">save + restart ↵</span></div>`);
    },
  };

  // ── 5 · Health first ──
  const hl = {
    chk: (ok, t, sub, act = "") => `<div class="ck ${ok === "bad" ? "bad" : ok ? "ok" : "no"}"><span class="m">${I(ok === "bad" ? "x" : ok ? "check" : "info", 15)}</span><div class="tx"><b>${t}</b><small>${sub}</small></div>${act}</div>`,
    page(broken = false) {
      const off = S.perms.filter((p) => !p.on);
      return phone(`<div class="main"><div class="top"><span class="bk">${I("chev", 20)}</span><b>Settings</b><span class="live">● ${S.live}</span></div>
        <div class="hero ${broken ? "bad" : ""}"><span class="big">${I(broken ? "x" : "check", 26, 2.5)}</span><div><b>${broken ? "The agent can't start" : "Kiln is working"}</b><small>${broken ? "Quick actions still work on the phone model" : "Checked 11:38"}</small></div></div>
        <div class="kcard">
          ${broken ? hl.chk("bad", "Main model", `Can't reach ${L.url.replace("http://", "")}`, "") : hl.chk(true, "Main model", `${L.model} · context ${m.context}`)}
          ${hl.chk(true, "Phone model", `${P.label} · ${P.status}`)}
          ${hl.chk(true, "Home screen", "Kiln is your home screen")}
          ${hl.chk(false, "Permissions", `${off.length} not allowed yet`, `<span class="lk">Review</span>`)}
        </div>
        ${broken ? `<div class="fix"><p>Is the Mac with Ollama on? Over USB run <code>adb reverse tcp:11434 tcp:11434</code>.</p><div class="two"><span class="kb pri">Try again</span><span class="kb">Show log</span></div><span class="lk">Switch to DeepSeek instead</span></div>`
        : `<div class="kcap">Needs you</div><div class="kcard">${off.map((p) => `<div class="pr"><div class="tx"><b>${p.name}</b><small>${p.why}</small></div><span class="kb sm">Allow</span></div>`).join("")}</div>`}
        <div class="kcap">Settings</div>
        <div class="kcard">
          <div class="it"><span>${I("spark", 16)} Models</span><small>${L.model} ${I("chev", 14)}</small></div>
          <div class="it"><span>${I("palette", 16)} Theme</span><small>System ${I("chev", 14)}</small></div>
          <div class="it"><span>${I("grid", 16)} Edit Home</span><small>${I("chev", 14)}</small></div>
          <div class="it"><span>${I("chat", 16)} New conversation</span><small></small></div>
          <div class="it"><span>${I("info", 16)} About</span><small>${S.version} ${I("chev", 14)}</small></div>
        </div></div>`);
    },
  };

  // ── 6 · Home glass ──
  const glass = {
    page() {
      const mini = (cls, t, on) => `<div class="th ${on ? "on" : ""}"><div class="mp ${cls}"><i></i><i></i><i></i></div><span>${t}</span></div>`;
      return phone(`<div class="main"><div class="top"><span class="rb">${I("chev", 18)}</span><span class="live">● ${S.live}</span></div>
        <h1>Settings</h1><div class="subh">Kiln ${S.version} on this phone</div>
        <div class="two">
          <div class="mc"><span class="mi">${I("bolt", 18)}</span><small>Quick actions</small><b>${P.label}</b><div class="ft"><span><i class="dot"></i>${P.status}</span>${sw(P.on)}</div></div>
          <div class="mc"><span class="mi">${I("spark", 18)}</span><small>Main model</small><b>${L.model}</b><div class="ft"><span><i class="dot"></i>local</span><span class="ed">Change</span></div></div>
        </div>
        <div class="gc"><div class="gt">Look</div><div class="ths">${mini("sys", "System", true)}${mini("lt", "Light")}${mini("dk", "Dark")}</div></div>
        <div class="gc">
          <div class="it"><span>${I("home", 17)}</span><b>Home screen</b><small>Kiln ✓</small></div>
          <div class="it"><span>${I("grid", 17)}</span><b>Edit Home</b><small>${I("chev", 14)}</small></div>
          <div class="it"><span>${I("chat", 17)}</span><b>New conversation</b><small></small></div>
          <div class="it"><span>${I("term", 17)}</span><b>Runtime log</b><small>${I("chev", 14)}</small></div>
        </div>
        <div class="foot">dsh ${S.dsh}</div></div>`);
    },
    sheet() {
      return glass.page().replace(homeBar(), "") + `<div class="scrim"></div><div class="sheet"><div class="grab"></div><b class="kst">Main model</b>
        <div class="pc"><div class="pv"><span class="r"></span><div><b>DeepSeek</b><small>Fast, cheap, needs a key</small></div></div>
          <div class="pv on"><span class="r"></span><div><b>Your own model</b><small>Ollama or any OpenAI-compatible …/v1</small></div></div></div>
        <div class="fl"><small>Endpoint</small>${L.url}</div><div class="fl"><small>Model</small>${L.model}</div><div class="fl ph"><small>API key · optional</small>None</div>
        <span class="kb pri">Save and restart the agent</span></div>${homeBar()}`;
    },
  };

  // ── 7 · Ask to change ──
  const ask = {
    list: () => `<div class="kgrp">
        <div class="krow"><span>${I("bolt", 17)}</span><div class="tx"><b>On-phone model</b><small>${P.label} · ${P.status}</small></div>${sw(P.on)}</div>
        <div class="krow"><span>${I("spark", 17)}</span><div class="tx"><b>Main model</b><small>${L.model} · local</small></div><i class="cv">${I("chev", 15)}</i></div>
        <div class="krow"><span>${I("palette", 17)}</span><div class="tx"><b>Theme</b><small>System</small></div><i class="cv">${I("chev", 15)}</i></div>
        <div class="krow"><span>${I("home", 17)}</span><div class="tx"><b>Home screen</b><small>Kiln</small></div><i class="cv">${I("chev", 15)}</i></div>
        <div class="krow"><span>${I("info", 17)}</span><div class="tx"><b>About and log</b><small>${S.version}</small></div><i class="cv">${I("chev", 15)}</i></div></div>`,
    page() {
      return phone(`<div class="main"><div class="top"><span class="bk">${I("chev", 20)}</span><b>Settings</b><span class="live">● ${S.live}</span></div>
        <div class="askb">${I("spark", 17)}<span>Change a setting, or ask why…</span>${I("mic", 17)}</div>
        <div class="kchips"><span>Use DeepSeek</span><span>Dark mode</span><span>Why is it slow?</span><span>Turn off the phone model</span></div>
        ${ask.list()}</div>`);
    },
    convo() {
      return phone(`<div class="main"><div class="top"><span class="bk">${I("chev", 20)}</span><b>Settings</b></div>
        <div class="me">Use DeepSeek for building</div>
        <div class="kr"><span class="kl">${I("spark", 14)} Kiln</span>
          <p>I'll switch the main model to <b>DeepSeek</b> (deepseek-v4-flash) and restart the agent. Quick actions stay on the phone.</p>
          <div class="chg"><span>Main model</span><s>${L.model}</s><b>deepseek-v4-flash</b></div>
          <div class="keyf"><div class="kh">${I("lock", 14)} DeepSeek API key</div><div class="kin">sk-••••••••••••</div><small>Typed into Kiln, not the conversation: the agent never sees it.</small></div>
          <div class="two"><span class="kb pri">Switch and restart</span><span class="kb">Cancel</span></div></div>
        ${ask.list()}</div>`);
    },
  };

  window.REVIEW = {
    key: "2026-12-22-kiln-settings-v1",
    dir: "reports/2026-12-22-kiln-settings",
    repo: "tianhaoz95/hejitech-apps",
    port: 8846,
    project: "projects/kiln",
    context: [
      "projects/kiln/CLAUDE.md",
      "projects/kiln/apps/android/app/src/main/kotlin/com/hejitech/kiln/ui/Screens.kt (SettingsScreen)",
      "projects/kiln/apps/android/app/src/main/kotlin/com/hejitech/kiln/runtime/Settings.kt (ModelSettings, theme)",
      "projects/kiln/apps/android/app/src/main/kotlin/com/hejitech/kiln/ui/HomeScreen.kt (the new Home's look)",
      "projects/kiln/apps/android/app/src/main/kotlin/com/hejitech/kiln/ui/Theme.kt (K palette)",
    ],
    brief: "\"The kiln settings page layout and ui style can use a redesign give me some proposals.\" Settings today (one long scroll in SettingsScreen) holds: theme (System/Light/Dark), the on-phone model switch and its status, the main model (DeepSeek key + model, or a local OpenAI-compatible endpoint + model + optional key), Save and restart the agent, Make Kiln the home screen, New conversation, the version and the runtime log. Settings opens from the gear on the new Carousel Home. Keys are typed by the person, never by the agent. Light and dark.",
    title: "Kiln Settings redesign",
    subtitle: "7 directions + today's screen",
    heading: "Pick a direction for Settings",
    intro: "Each mock is live HTML at phone size: open one to scroll inside it and see its other views. Heart the ones you like, rate them, write what you'd change in the box under each, crown a winner, then <b>Copy summary</b> and paste it to any agent.",
    legend: ["Sample state: the OnePlus today (local <b>kiln-qwen3-14b</b>, phone model on)"],
    round: 1,
    frame: "phone",
    candidates: [
      {
        id: "now", n: 0, name: "Today", baseline: true,
        tagline: "One long scroll of caps headings, pills and fields",
        render: now,
      },
      {
        id: "grouped", n: 1, name: "Grouped", round: 1,
        tagline: "Android-style grouped rows, real switches, the model in a sheet",
        concept: "The familiar phone settings shape: a big title, rounded groups of rows with icons, a summary on each row, real switches and a segmented theme control. The main model's fields move into a sheet, so the page stays short and the Save button only appears where something changed. Least surprising; least Kiln-specific.",
        moves: ["Large title, grouped cards: Models, Appearance, Phone, About", "Every row says its current value (model, status, home role)", "On/off is a switch, theme a three-way segmented control", "Main model edits in a bottom sheet with its own Save and restart", "Adds Edit Home to Settings"],
        palette: [["Paper", "#F4F2EE"], ["Card", "#FFFFFF"], ["Ember", "#C9581F"], ["Night", "#0E0F11"]],
        facts: { Type: "Inter 30/700 title, 15/600 rows, 13 summaries", Effort: "S", Needs: "Nothing new" },
        render: grp.page,
        views: [{ name: "Main model sheet", render: grp.sheet }],
      },
      {
        id: "lanes", n: 2, name: "Two lanes", round: 1,
        tagline: "Settings that show how Kiln answers: the phone model, then the main model",
        concept: "Kiln's real decision is which model answers you, so Settings opens on that: two lanes, quick on the phone and build on the main model, each with examples of what goes where, its status and its one control. Teaches the two-model design instead of hiding it; the rest (theme, home, about) shrinks to a short list.",
        moves: ["A 'How Kiln answers you' diagram: You ask → Quick lane → hands off → Build lane", "Example chips per lane (torch, alarm / build a tea timer, plan my week)", "Each lane shows its live status and context use", "An empty Build lane explains what you lose and offers both ways to set it up", "Theme, home, edit Home, about as a compact list"],
        palette: [["Paper", "#F5F1EA"], ["Quick", "#3F9B6B"], ["Build", "#E8743B"], ["Night", "#0E0F11"]],
        facts: { Type: "Inter 15/700 lane titles, 12 chips", Effort: "M", Needs: "Router rules as display text (core/route/Router)" },
        render: () => lanes.page(true),
        views: [{ name: "No main model yet", render: () => lanes.page(false) }],
      },
      {
        id: "idx", n: 3, name: "Index", round: 1,
        tagline: "A short index with live values, each topic on its own page",
        concept: "Settings as a table of contents: one status line, then a handful of coloured topics with their current value, each opening its own page. Room to grow (Permissions, Activity, more models) without the page getting longer; every change is two taps away instead of one scroll.",
        moves: ["'Kiln is ready' line on top", "Topics: Models, Appearance, Home, Permissions, Activity, Conversation, About, each with its value", "Models page: phone model specs, provider as radio cards, fields only for the chosen one, a sticky Save bar", "New Permissions page: what's allowed, Allow for the rest"],
        palette: [["Paper", "#F2F1EF"], ["Card", "#FFFFFF"], ["Ember", "#E8743B"], ["Night", "#0E0F11"]],
        facts: { Type: "Inter 30/700, 15/600 rows, 26px colour tiles", Effort: "M", Needs: "Permission state (checkSelfPermission) for the Permissions page" },
        render: idx.page,
        views: [{ name: "Models", render: idx.models }, { name: "Permissions", render: idx.perms }],
      },
      {
        id: "cfg", n: 4, name: "Config file", round: 1, prefers: "dark",
        tagline: "Settings as an editable config, like the agent tools it comes from",
        concept: "Leans into Kiln's Claude Code and dsh roots: settings read like a commented config file, values are tappable tokens, edits are marked and collected into a diff bar ('2 changes · save + restart'), and the runtime log sits right under it. Dense and honest for people who like terminals; cold for everyone else.",
        moves: ["Monospace key = value lines with # comments per section", "Options shown inline, the chosen one highlighted", "Edited lines marked ~, a diff bar with the count and save + restart", "Status (ready, ✓) inline next to its value", "The log tail at the bottom, always visible"],
        palette: [["Ink", "#0D0F12"], ["Key", "#7FB4E8"], ["Value", "#E8C07D"], ["Ember", "#E8743B"]],
        facts: { Type: "JetBrains Mono 13", Effort: "S", Needs: "Nothing new" },
        render: cfg.page,
      },
      {
        id: "hlth", n: 5, name: "Health first", round: 1,
        tagline: "Is Kiln working? A checklist on top, what needs you next, then settings",
        concept: "Most visits to Settings are 'why isn't this working': so it opens on a health check (main model, phone model, home role, permissions) and a 'Needs you' list with one-tap fixes, and when the agent can't start it says why and how to fix it. Settings themselves move below. Most useful; needs Kiln to know more about its own state.",
        moves: ["A green 'Kiln is working' or red 'The agent can't start' header", "Checklist: Main model, Phone model, Home screen, Permissions, each with detail", "'Needs you': permissions not yet allowed, with Allow", "Failure view: the reason, a fix hint, Try again / Show log / Switch to DeepSeek", "Settings as a short list under it"],
        palette: [["Paper", "#F3F2EF"], ["Good", "#2E8B57"], ["Needs", "#B7791F"], ["Bad", "#C8423A"]],
        facts: { Type: "Inter 19/700 header, 15/600 checks", Effort: "M", Needs: "Permission state, a reachable-endpoint check and a plain-language failure reason from AgentRuntime" },
        render: () => hl.page(false),
        views: [{ name: "Agent can't start", render: () => hl.page(true) }],
        spec: {
          today: ["SettingsScreen shows the phone model's PhoneModelStatus as a line of text; the main model's state only shows as the dot in the header and in the runtime log.", "Kiln asks for Android permissions only when a tool needs one (AndroidPermissions.ensure); nothing lists what's allowed."],
          proposed: ["A `KilnHealth` snapshot: main model (RuntimeStatus + last error, endpoint reachability with a 2 s probe of /v1/models), phone model (PhoneModelStatus), home role (RoleManager.isRoleHeld), permissions (checkSelfPermission for the 7 runtime permissions in the manifest).", "Failure reasons mapped to plain text with one fix each (unreachable endpoint → adb reverse hint; 401 → 'the key was refused'; model missing → 'pull it in Ollama').", "Allow buttons call the existing AndroidPermissions.ensure."],
          files: ["apps/android/app/…/ui/Screens.kt (SettingsScreen)", "apps/android/app/…/home/KilnHealth.kt (new)", "apps/android/app/…/runtime/AgentRuntime.kt (last error)", "apps/android/app/…/runtime/AndroidPermissions.kt"],
          risks: ["The endpoint probe is a network call from Settings: only on open and on Try again, to the configured endpoint only.", "OnePlus refuses pm grant: Allow must go through the runtime prompt, and 'Don't ask again' needs a link to the app's system settings."],
          verify: ["Device test: stop Ollama → the failure view names the endpoint; start it → Try again turns green.", "Revoke Calendar in system settings → it appears under Needs you; Allow → it leaves."],
        },
        design: [
          { kind: "table", title: "What the health check reads", head: ["Check", "Source", "Shown as"], rows: [
            ["Main model", "AgentRuntime status + last error, GET <endpoint>/models (2 s)", "model · context use, or the reason"],
            ["Phone model", "PhoneModel.status", "LFM3 Omni 2B · ready / loading / failed"],
            ["Home screen", "RoleManager.isRoleHeld(ROLE_HOME)", "Kiln is your home screen / Make Kiln home"],
            ["Permissions", "checkSelfPermission × 7 (manifest's runtime permissions)", "n not allowed → Needs you list"],
          ] },
        ],
      },
      {
        id: "glass", n: 6, name: "Home glass", round: 1,
        tagline: "Settings in the new Home's look: warm gradient, glass cards, big type",
        concept: "Carries the Carousel Home's look into Settings so the shell feels like one place: the same warm gradient and frosted cards, the two models as big side-by-side cards, theme picked from three little phone previews. Calm and pretty; less dense, and the look has to hold up on every screen after it.",
        moves: ["Home's gradient background and glass cards", "Big light title, 'Kiln 0.1.0 on this phone' under it", "Two model cards side by side with status and their one control", "Theme as three mini previews", "Main model edits in a glass sheet with provider cards"],
        palette: [["Dawn", "#F1E7DC"], ["Glass", "rgba(255,255,255,.72)"], ["Ember", "#E8743B"], ["Dusk", "#16171B"]],
        facts: { Type: "Inter 36/300 title, 17/600 card values", Effort: "S", Needs: "Nothing new (reuses HomeScreen's homeBrush and glass colour)" },
        render: glass.page,
        views: [{ name: "Main model sheet", render: glass.sheet }],
      },
      {
        id: "ask", n: 7, name: "Ask to change", round: 1,
        tagline: "Say what you want changed; Kiln shows the change and asks first",
        concept: "Agent-native settings: an ask bar on top ('Use DeepSeek', 'Dark mode', 'Why is it slow?') and a short list below for direct edits. Kiln answers with the exact change and a confirm button; secrets are typed into a native field the conversation can't read. Most Kiln-like; needs a settings tool for the agent, and keys must stay outside it.",
        moves: ["Ask bar and suggestion chips above the list", "The agent's answer is a change card: old → new value, Switch and restart / Cancel", "Keys go in a native locked field inside the card, never through the agent", "'Why is it slow?' answers from the runtime log and status", "Direct edits still in the compact list"],
        palette: [["Paper", "#F4F2EE"], ["Card", "#FFFFFF"], ["Ember", "#E8743B"], ["Night", "#0E0F11"]],
        facts: { Type: "Inter 15/600, 14 answers", Effort: "L", Needs: "A settings_get / settings_propose tool for the agent (no secrets), a change card the shell draws, a native key field" },
        render: ask.page,
        views: [{ name: "Use DeepSeek", render: ask.convo }],
        spec: {
          today: ["The agent has no access to Kiln's settings; the person edits ModelSettings and the theme in SettingsScreen only.", "API keys live in Settings (prefs) and are passed to dsh's provider config, never into the conversation."],
          proposed: ["Two new Kiln tools: settings_get (theme, phone model on/off, provider, model names, endpoint; never keys) and settings_propose({changes}) which draws a change card in the shell; nothing changes until the person taps Switch.", "When a change needs a secret (DeepSeek without a key), the card carries a native PasswordVisualTransformation field; its value goes straight to Settings.save and is never returned to the agent or logged.", "settings_propose is LOW risk (it only proposes), applying a change is the person's tap; audited as caller agent, grant settings."],
          files: ["apps/android/app/…/mcp/KilnTools.kt (settings_get, settings_propose)", "apps/android/app/…/ui/Screens.kt (SettingsScreen with ask bar + change card)", "apps/android/app/…/runtime/Settings.kt", "apps/android/app/src/main/assets/agents.md (when to use the tools)"],
          risks: ["A prompt-injected page could propose a change: the card always shows old → new and needs the person's tap; endpoint changes show the full URL.", "The quick lane's small model must not get settings tools that restart its own runtime mid-answer: route settings requests to the main model, or apply after the reply.", "If the agent is down (the usual reason to open Settings), the ask bar can't work: the list must stay fully usable on its own."],
          verify: ["Device test: settings_get returns no key fields; settings_propose shows a card and changes nothing until tapped.", "Ask 'use DeepSeek' with no key → the card has the key field; the transcript and runtime log never contain the key."],
        },
        design: [
          { kind: "flow", title: "Who can change a setting",
            today: { nodes: [{ id: "p", label: "Person", sub: "SettingsScreen", col: 0, row: 0, type: "ui" }, { id: "s", label: "Settings", sub: "prefs: models, keys, theme", col: 1, row: 0, type: "store" }, { id: "r", label: "AgentRuntime", sub: "restart with new config", col: 2, row: 0 }],
              edges: [{ from: "p", to: "s", label: "edit + save" }, { from: "s", to: "r", label: "restart" }] },
            proposed: { nodes: [{ id: "a", label: "Agent", sub: "settings_get / settings_propose", col: 0, row: 0, state: "new" }, { id: "c", label: "Change card", sub: "old → new, key field", col: 1, row: 0, type: "ui", state: "new" },
              { id: "p", label: "Person", sub: "list or card", col: 0, row: 1, type: "ui", state: "changed" }, { id: "s", label: "Settings", sub: "prefs: models, keys, theme", col: 2, row: 0, type: "store" }, { id: "r", label: "AgentRuntime", sub: "restart with new config", col: 2, row: 1 }],
              edges: [{ from: "a", to: "c", label: "propose (no keys)", state: "new" }, { from: "c", to: "s", label: "person taps Switch", state: "new" }, { from: "p", to: "s", label: "edit + save" }, { from: "s", to: "r", label: "restart" }] } },
        ],
      },
    ],
  };
})();

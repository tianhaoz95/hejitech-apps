// Shared building blocks: Kiln's sample state, icons, Android chrome.
// Every field below exists in the app today (projects/kiln/apps/android), unless a candidate's
// facts.Needs says otherwise:
//   timeline   core/timeline Item: User / Agent / Thought / Tool(title, status, input, output) /
//              Surface(title, pluginId) / Notice (the lane line "on this phone · LFM3 Omni 2B · 2.6 s")
//   status     RuntimeStatus + timeline.usedTokens/contextSize + runtime.model + PhoneModelStatus
//   approval   broker Approval(who, title, details[], choices[{label, primary, destructive}])
//   plugins    PluginState: manifest(name, icon emoji, description, capabilities), versions, approved
//   activity   AuditLog entry(at, caller, grant, action, outcome)
window.KIT = window.KIT || {};

(() => {
  const P = {
    check: '<path d="M20 6 9 17l-5-5"/>',
    x: '<path d="M18 6 6 18M6 6l12 12"/>',
    plus: '<path d="M12 5v14M5 12h14"/>',
    up: '<path d="M12 19V5M5 12l7-7 7 7"/>',
    stop: '<rect x="6" y="6" width="12" height="12" rx="2"/>',
    mic: '<rect x="9" y="3" width="6" height="11" rx="3"/><path d="M5 11a7 7 0 0 0 14 0M12 18v3"/>',
    chat: '<path d="M21 12a8 8 0 0 1-11.5 7.2L4 20l1-4.6A8 8 0 1 1 21 12Z"/>',
    grid: '<rect x="4" y="4" width="6" height="6" rx="1.5"/><rect x="14" y="4" width="6" height="6" rx="1.5"/><rect x="4" y="14" width="6" height="6" rx="1.5"/><rect x="14" y="14" width="6" height="6" rx="1.5"/>',
    pulse: '<path d="M3 12h4l3-8 4 16 3-8h4"/>',
    gear: '<circle cx="12" cy="12" r="3"/><path d="M19.4 15a1.7 1.7 0 0 0 .3 1.8l.1.1a2 2 0 1 1-2.8 2.8l-.1-.1a1.7 1.7 0 0 0-1.8-.3 1.7 1.7 0 0 0-1 1.5V21a2 2 0 1 1-4 0v-.1a1.7 1.7 0 0 0-1.1-1.5 1.7 1.7 0 0 0-1.8.3l-.1.1a2 2 0 1 1-2.8-2.8l.1-.1a1.7 1.7 0 0 0 .3-1.8 1.7 1.7 0 0 0-1.5-1H3a2 2 0 1 1 0-4h.1a1.7 1.7 0 0 0 1.5-1.1 1.7 1.7 0 0 0-.3-1.8l-.1-.1a2 2 0 1 1 2.8-2.8l.1.1a1.7 1.7 0 0 0 1.8.3H9a1.7 1.7 0 0 0 1-1.5V3a2 2 0 1 1 4 0v.1a1.7 1.7 0 0 0 1 1.5 1.7 1.7 0 0 0 1.8-.3l.1-.1a2 2 0 1 1 2.8 2.8l-.1.1a1.7 1.7 0 0 0-.3 1.8V9a1.7 1.7 0 0 0 1.5 1H21a2 2 0 1 1 0 4h-.1a1.7 1.7 0 0 0-1.5 1Z"/>',
    bolt: '<path d="M13 2 4 14h7l-1 8 9-12h-7l1-8Z"/>',
    cloud: '<path d="M7 18a5 5 0 1 1 .9-9.9A6 6 0 0 1 19 10a4 4 0 0 1-1 8H7Z"/>',
    chev: '<path d="m9 18 6-6-6-6"/>',
    down: '<path d="m6 9 6 6 6-6"/>',
    torch: '<path d="M8 3h8l-1 6H9L8 3ZM9 9h6v12H9z"/><path d="M12 13v2"/>',
    bell: '<path d="M6 8a6 6 0 1 1 12 0c0 7 3 9 3 9H3s3-2 3-9M10.3 21a1.9 1.9 0 0 0 3.4 0"/>',
    pin: '<path d="M12 22s7-6.2 7-12a7 7 0 1 0-14 0c0 5.8 7 12 7 12Z"/><circle cx="12" cy="10" r="2.5"/>',
    camera: '<path d="M4 7h3l2-3h6l2 3h3v13H4z"/><circle cx="12" cy="13" r="3.5"/>',
    alarm: '<circle cx="12" cy="13" r="8"/><path d="M12 9v4l2 2M5 3 2 6M19 3l3 3"/>',
    globe: '<circle cx="12" cy="12" r="9"/><path d="M3 12h18M12 3a14 14 0 0 1 0 18M12 3a14 14 0 0 0 0 18"/>',
    db: '<ellipse cx="12" cy="5" rx="8" ry="3"/><path d="M4 5v14c0 1.7 3.6 3 8 3s8-1.3 8-3V5M4 12c0 1.7 3.6 3 8 3s8-1.3 8-3"/>',
    file: '<path d="M14 3H6v18h12V7l-4-4Z"/><path d="M14 3v4h4"/>',
    shield: '<path d="M12 3 4 6v6c0 5 3.4 8.5 8 9 4.6-.5 8-4 8-9V6l-8-3Z"/>',
    battery: '<rect x="3" y="7" width="16" height="10" rx="2"/><path d="M21 11v2"/><path d="M6 10h7v4H6z"/>',
    sun: '<circle cx="12" cy="12" r="4"/><path d="M12 2v2M12 20v2M4.9 4.9l1.4 1.4M17.7 17.7l1.4 1.4M2 12h2M20 12h2M4.9 19.1l1.4-1.4M17.7 6.3l1.4-1.4"/>',
    spark: '<path d="M12 3v4M12 17v4M3 12h4M17 12h4M6 6l2.5 2.5M15.5 15.5 18 18M6 18l2.5-2.5M15.5 8.5 18 6"/>',
    more: '<circle cx="5" cy="12" r="1.3"/><circle cx="12" cy="12" r="1.3"/><circle cx="19" cy="12" r="1.3"/>',
    home: '<path d="M3 11 12 4l9 7v9H3z"/>',
  };
  KIT.icon = (name, size = 18, sw = 2) =>
    `<svg width="${size}" height="${size}" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="${sw}" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">${P[name] || ""}</svg>`;

  // Android chrome (the OnePlus Open's outer screen is ~412 dp wide; the frame is 390).
  KIT.statusBar = () => `<div class="sb"><b>11:38</b><span class="sbi">${KIT.icon("bell", 12)} ▾ ◢ <i>80%</i></span></div>`;
  KIT.homeBar = () => `<div class="hb"></div>`;

  KIT.status = { state: "ready", used: "9.4k", size: "128k", model: "deepseek-v4-flash", phone: "LFM3 Omni 2B", live: { grant: "notify", who: "tea-timer" } };

  // One conversation: a quick action on the phone's model, then a build on the main model.
  KIT.turns = [
    {
      ask: "Turn on the flashlight",
      lane: { kind: "phone", label: "on this phone · LFM3 Omni 2B", secs: "2.6 s" },
      tools: [{ name: "phone torch", gist: "on: true", status: "done", cap: "torch", risk: "low" }],
      reply: "The flashlight is on.",
    },
    {
      ask: "Build me a tea timer with a 4 minute preset",
      lane: { kind: "main", label: "main model · deepseek-v4-flash", secs: "38 s" },
      thought: "A timer they'll come back to, so a plugin. It needs notify for the alarm when time is up; no network, no data.",
      tools: [
        { name: "write", gist: "plugins/tea-timer/kiln.json", status: "done", cap: "file", risk: "low" },
        { name: "write", gist: "plugins/tea-timer/index.html", status: "done", cap: "file", risk: "low" },
        { name: "plugin install", gist: "tea-timer · self-test 6/6", status: "done", cap: "shield", risk: "medium" },
        { name: "plugin open", gist: "tea-timer", status: "done", cap: "grid", risk: "low" },
      ],
      surface: { title: "Tea Timer", plugin: "tea-timer" },
      reply: "**Tea Timer** is installed. Tap **4:00** to start; it notifies you when the tea is ready, even with the screen off.",
    },
  ];
  KIT.running = { ask: "What's on my calendar tomorrow?", tool: { name: "phone calendar list", gist: "Dec 23", status: "running", cap: "alarm" } };

  KIT.approval = {
    who: "agent", whoLabel: "Agent", kind: "install",
    title: "Install Tea Timer?",
    plugin: { icon: "🍵", name: "Tea Timer", version: 1, tests: "self-test passed · 6 of 6" },
    details: ["Show notifications", "Keep the screen on while a timer runs"],
    choices: [{ label: "Install and allow", primary: true }, { label: "Don't install", destructive: true }],
  };

  // PluginState: manifest.icon is an emoji the agent picks.
  KIT.plugins = [
    { id: "tea-timer", icon: "🍵", name: "Tea Timer", desc: "Steep timers with presets", v: 1, caps: ["notify", "wake"], used: "now", glance: "3:12 left", tint: "#E8743B" },
    { id: "groceries", icon: "🛒", name: "Groceries", desc: "A list you check off in the shop", v: 3, caps: ["data:groceries"], used: "11:20", glance: "4 to buy", tint: "#5BA36B" },
    { id: "run-log", icon: "🏃", name: "Run log", desc: "Runs with distance and pace", v: 2, caps: ["location", "data:runs"], used: "Sun", glance: "5.2 km Sun", tint: "#4C86D8" },
    { id: "bus-times", icon: "🚌", name: "Bus times", desc: "Next buses from the stop outside", v: 2, caps: ["net:transit.example"], used: "11:02", glance: "Line 14 · 6 min", tint: "#C9A227" },
    { id: "water", icon: "💧", name: "Water", desc: "Glasses today", v: 1, caps: ["data:water"], used: "10:15", glance: "5 of 8", tint: "#3BA7C9" },
    { id: "birthdays", icon: "🎂", name: "Birthdays", desc: "Who to call this month", v: 1, caps: ["contacts", "data:birthdays"], used: "Dec 18", glance: "Mum · Dec 29", tint: "#C95A8D" },
  ];

  // Round 2 · the fixed set of phone widgets (Needs: Kiln reads these itself on the phone, via the broker as caller "kiln";
  // weather needs a network source). Plugin glances (Needs: manifest glance { value, text, rows?, progress? }).
  KIT.fixed = {
    event: { title: "Dentist", when: "3:30 PM · in 4 h", after: "then Dinner with Sam · 7 PM" },
    weather: { place: "Home", temp: "8°", sky: "Cloudy", next: "Rain from 5 PM" },
    battery: { pct: "80%", left: "about 14 h left" },
    messages: { count: 2, from: "Sam, Mum" },
    alarm: "6:30",
  };
  const GL = {
    "tea-timer": { value: "3:12", text: "left · Green tea", progress: 20 },
    groceries: { value: "4 to buy", text: "since Saturday", rows: ["Oat milk", "Lemons", "Rice · Eggs"] },
    "run-log": { value: "5.2 km", text: "Sunday · 5:41 /km" },
    "bus-times": { value: "6 min", text: "Line 14 · Elm St", rows: ["Line 14 · then 18 min", "Line 3 · 9 min"] },
    water: { value: "5 of 8", text: "glasses today", progress: 62 },
    birthdays: { value: "Mum", text: "Dec 29 · in 7 days" },
  };
  KIT.plugins.forEach((p) => { p.gl = GL[p.id]; });

  // AuditLog entries, newest first.
  KIT.activity = [
    { t: "11:38", who: "agent", grant: "torch", action: "phone_torch on", outcome: "allowed", risk: "low" },
    { t: "11:36", who: "tea-timer", grant: "notify", action: "notify “Tea is ready”", outcome: "allowed", risk: "medium" },
    { t: "11:34", who: "agent", grant: "install", action: "plugin_install tea-timer v1", outcome: "asked-allowed", risk: "medium" },
    { t: "11:30", who: "agent", grant: "alarm", action: "set alarm 6:30 AM", outcome: "asked-denied", risk: "medium" },
    { t: "11:20", who: "groceries", grant: "data:groceries", action: "read 4 items", outcome: "allowed", risk: "low" },
    { t: "11:02", who: "bus-times", grant: "net:transit.example", action: "GET /stops/4412", outcome: "allowed", risk: "medium" },
    { t: "10:51", who: "run-log", grant: "location", action: "location (precise)", outcome: "failed", risk: "high" },
  ];

  // Tiny inline markdown: **bold** only (what the samples use).
  KIT.md = (s) => s.replace(/\*\*(.+?)\*\*/g, "<b>$1</b>");

  // The Tea Timer plugin as it renders in its surface (the agent's own design, light or dark).
  KIT.teaTimer = (dark, h = 200) => `<div class="tt ${dark ? "dk" : ""}" style="height:${h}px">
    <div class="tt-ring"><b>4:00</b><small>Green · 80°C</small></div>
    <div class="tt-pre"><span>2:00</span><span class="on">4:00</span><span>5:00</span></div>
  </div>`;

  KIT.capIcon = { torch: "torch", notify: "bell", wake: "sun", location: "pin", contacts: "chat", alarm: "alarm", install: "shield", file: "file", shield: "shield", grid: "grid" };
  KIT.capFor = (g) => KIT.capIcon[g] || (g.startsWith("net:") ? "globe" : g.startsWith("data:") ? "db" : "spark");
})();

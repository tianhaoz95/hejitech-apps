// Shared sample data and pieces for the lock screen candidates.
// Every field comes from something Origami already has:
//   home/PhoneFacts.Facts  → event (Shown: label/value/sub/more), weather, messages, battery, alarm
//   core/plugins/Glance    → value, text, rows, progress, until (live countdown), doneText
//   AgentRuntime           → status ("working"), the last conversation's title
// While locked, private fields (message senders, event titles, glance rows) are hidden unless the
// person allows them in Settings → Lock screen (a new choice every candidate needs).
window.KIT = window.KIT || {};

(() => {
  const P = {
    mic: '<rect x="9" y="3" width="6" height="11" rx="3"/><path d="M5 11a7 7 0 0 0 14 0M12 18v3"/>',
    lock: '<rect x="5" y="11" width="14" height="9" rx="2"/><path d="M8 11V8a4 4 0 0 1 8 0v3"/>',
    unlock: '<rect x="5" y="11" width="14" height="9" rx="2"/><path d="M8 11V8a4 4 0 0 1 7.5-2"/>',
    alarm: '<circle cx="12" cy="13" r="7"/><path d="M12 10v3l2 2M5 4 2 7M19 4l3 3"/>',
    cloud: '<path d="M7 18h10a4 4 0 0 0 .5-8 6 6 0 0 0-11.4 1.5A3.3 3.3 0 0 0 7 18z"/><path d="M9 21l1-2M13 21l1-2"/>',
    cal: '<rect x="4" y="5" width="16" height="15" rx="2"/><path d="M4 10h16M9 3v4M15 3v4"/>',
    msg: '<path d="M4 5h16v11H9l-5 4z"/>',
    flash: '<path d="M13 2 5 14h6l-1 8 8-12h-6z"/>',
    camera: '<rect x="3" y="7" width="18" height="13" rx="2"/><circle cx="12" cy="13.5" r="3.5"/><path d="M9 7l1.5-3h3L15 7"/>',
    bolt: '<path d="M11 3 6 13h5l-1 8 6-11h-5z"/>',
    spark: '<path d="M12 3v4M12 17v4M3 12h4M17 12h4M6 6l2.5 2.5M15.5 15.5 18 18M6 18l2.5-2.5M15.5 8.5 18 6"/>',
    leaf: '<path d="M5 19c0-9 6-14 14-14 0 8-5 14-14 14z"/><path d="M5 19 13 11"/>',
    bus: '<rect x="5" y="3" width="14" height="15" rx="3"/><path d="M5 11h14M8 21v-3M16 21v-3"/>',
    cart: '<path d="M3 4h2l2.5 11h10L20 8H6.5"/><circle cx="9" cy="19" r="1.4"/><circle cx="17" cy="19" r="1.4"/>',
    fold: '<path d="M4 4h16v16H4z"/><path d="M4 4l16 16"/>',
    chevup: '<path d="m6 15 6-6 6 6"/>',
  };
  KIT.icon = (name, size = 18, sw = 2) =>
    `<svg width="${size}" height="${size}" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="${sw}" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">${P[name] || ""}</svg>`;

  // Origami's mark (generic folded square), drawn inline.
  KIT.mark = (size = 18) => `<svg width="${size}" height="${size}" viewBox="0 0 24 24" aria-hidden="true"><path d="M3 3h18L3 21z" fill="currentColor" opacity=".9"/><path d="M21 3v18H3z" fill="currentColor" opacity=".45"/></svg>`;

  // Android status bar (the system draws it on the lock screen too).
  KIT.statusBar = () => `<div class="sb"><span class="car">Mint</span><span class="sbr">${KIT.icon("lock", 12, 2.4)} 5G ▮ 80%</span></div>`;
  KIT.gestureBar = () => `<div class="gb"></div>`;

  // The sample moment: Wednesday morning, before the person has unlocked today.
  KIT.now = { time: "7:42", day: "Wednesday", date: "Wed, Dec 23", dateLong: "Wednesday, December 23" };
  KIT.facts = {
    alarm: "Thu 6:45",                                             // Facts.alarm (next alarm, already past today's)
    weather: { value: "4°", sub: "Rain from 4 PM", more: "High 7° · Low 2°" },
    event: { value: "3:30 PM", title: "Dentist, Dr. Okafor", sub: "in 7 h 48 min", then: "then Pick up Mia · 5:15 PM" },
    messages: { count: 2, from: "Sam, Mom" },                      // senders are private while locked
    battery: "80%",
  };
  KIT.glances = [
    { id: "tea", name: "Tea timer", icon: "leaf", value: "3:12", text: "Assam · 4 min", progress: 20, live: true },
    { id: "bus", name: "Bus 14", icon: "bus", value: "6 min", text: "Elm St stop · then 21 min" },
    { id: "groceries", name: "Groceries", icon: "cart", value: "4 to buy", text: "Shared with Sam", rows: ["Oat milk", "Lemons", "Rye bread"], private: true },
  ];
  // Something the agent is still doing from last night's conversation (AgentRuntime status + title).
  KIT.agent = { title: "Step counter plugin", status: "testing · 3 of 5 checks", note: "Needs your approval to install" };

  // One line the on-phone model could write from the facts above (no private detail in it).
  KIT.summary = "Rain from 4. Dentist at 3:30, then Mia at 5:15. Your bus is 6 minutes out.";
  KIT.summaryLocked = "Rain from 4. Two things on your calendar this afternoon. Your bus is 6 minutes out.";

  // The ask bar every candidate shares, with the promise about privacy.
  KIT.ask = (cls = "", hint = "Ask Origami") =>
    `<div class="ask ${cls}"><span class="am">${KIT.mark(16)}</span><span class="at">${hint}</span><span class="mic">${KIT.icon("mic", 18)}</span></div>`;
  KIT.lockNote = (txt = "Your data stays behind the lock: unlock and Origami carries on.") =>
    `<div class="lnote">${KIT.icon("lock", 12, 2.4)}<span>${txt}</span></div>`;
  KIT.glance = (g, { locked = true, cls = "" } = {}) =>
    `<div class="gl ${cls}${g.live ? " live" : ""}" data-item><div class="gh">${KIT.icon(g.icon, 14)}<span>${g.name}</span></div>
      <b>${g.value}</b><small>${g.text}</small>
      ${g.progress != null ? `<i class="pbar"><i style="width:${g.progress}%"></i></i>` : ""}
      ${g.rows ? (locked && g.private ? `<small class="hid">${g.rows.length} items · unlock to see</small>` : g.rows.map((r) => `<small>${r}</small>`).join("")) : ""}</div>`;
})();

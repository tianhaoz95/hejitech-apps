// Kiln plugin bridge, injected at the top of every page Kiln serves. A plugin reaches the phone
// only through kiln.call(action, args), which the capability broker checks against the plugin's
// approved kiln.json. There is no other network or device access from a surface.
(() => {
  if (window.kiln) return;
  const pending = new Map();
  let seq = 0;
  window.__kilnSettle = (id, ok, json) => {
    const p = pending.get(id);
    if (!p) return;
    pending.delete(id);
    const value = JSON.parse(json);
    ok ? p.resolve(value) : p.reject(new Error(value));
  };
  const call = (action, args) => new Promise((resolve, reject) => {
    const id = ++seq;
    pending.set(id, { resolve, reject });
    KilnNative.call(id, String(action), JSON.stringify(args || {}));
  });
  const info = JSON.parse(KilnNative.info());
  // An install's test run (kilnSelfTest) shares the plugin's origin: its storage is kept in memory and
  // dropped afterwards, so what the test clicks through doesn't show up in the real plugin (#147).
  if (info.test) {
    const mem = () => {
      const m = new Map();
      return {
        getItem: (k) => (m.has(String(k)) ? m.get(String(k)) : null), setItem: (k, v) => { m.set(String(k), String(v)); },
        removeItem: (k) => { m.delete(String(k)); }, clear: () => m.clear(), key: (i) => [...m.keys()][i] ?? null, get length() { return m.size; },
      };
    };
    try { Object.defineProperty(window, 'localStorage', { value: mem() }); Object.defineProperty(window, 'sessionStorage', { value: mem() }); } catch (e) { /* storage stays as it is */ }
  }
  // Origami's theme: <html data-theme="light|dark">, set before the page draws and changed in place
  // when the person switches (no reload). Listen with kiln.onTheme(fn) for canvas or chart colours.
  const themed = new Set();
  window.__kilnTheme = (t) => {
    document.documentElement.dataset.theme = t;
    themed.forEach((fn) => { try { fn(t); } catch (e) { console.error(e); } });
    window.dispatchEvent(new CustomEvent('kiln:theme', { detail: t }));
  };
  const color = (name) => getComputedStyle(document.documentElement).getPropertyValue('--o-' + name).trim();
  window.kiln = Object.freeze({
    info,
    call,
    /** 'light' or 'dark', Origami's theme now. */
    get theme() { return document.documentElement.dataset.theme || 'light'; },
    /** Called with 'light' or 'dark' whenever Origami's theme changes. */
    onTheme: (fn) => { themed.add(fn); return () => themed.delete(fn); },
    /** A kit colour by name, e.g. kiln.color('accent'), for canvas drawing (CSS: var(--o-accent)). */
    color,
    /** Ask the agent to do something; the request appears in the person's conversation. */
    agent: (text) => KilnNative.agent(String(text)),
    close: () => KilnNative.close(),
    // From a card on Home (or an inline view): open this plugin full screen, at #hash if given.
    expand: (hash) => KilnNative.expand(String(hash || '')),
    /**
     * What this plugin shows on the phone's Home while it isn't open: { value, text, rows, progress,
     * until, doneText }, plain text (value ≤ 16, text and each of ≤ 3 rows ≤ 48 characters). `until`
     * (ms, e.g. Date.now() + 240000) makes Home count down by itself. null clears it. At most every 2 s.
     */
    glance: (g) => { const r = KilnNative.glance(JSON.stringify(g === undefined ? null : g)); if (r) throw new Error(r); },
    data: Object.freeze({
      get: (collection, key) => call('data.get', { collection, key }),
      put: (collection, key, value) => call('data.put', { collection, key, value }),
      list: (collection) => call('data.list', { collection }),
      delete: (collection, key) => call('data.delete', { collection, key }),
    }),
    vibrate: (ms) => call('vibrate', { ms }),
    notify: (title, text) => call('notify', { title, text }),
    speak: (text) => call('speak', { text }),
    torch: (on) => call('torch', { on }),
    volume: (args) => call('volume', args || {}),
    brightness: (args) => call('brightness', args || {}),
    wifi: (turn) => call('wifi', { turn: turn === undefined ? 'status' : (turn === true ? 'on' : turn === false ? 'off' : turn) }),
    // kiln.calendar(days) as before; and kiln.calendar.events({from, days}), .calendars(), .add({...}),
    // .change({id, ...}), .remove(id), .setDefault(id): Origami's calendar (decision #96).
    calendar: Object.assign((days) => call('calendar.events', { days: days || 1 }), {
      events: (opts) => call('calendar.events', opts || {}),
      calendars: () => call('calendar.calendars', {}),
      add: (event) => call('calendar.add', event),
      change: (event) => call('calendar.change', event),
      remove: (id) => call('calendar.remove', { id }),
      setDefault: (id) => call('calendar.default', { id }),
    }),
    location: (precise) => call('location.get', { precise: !!precise }),
    photo: (front) => call('camera.photo', { front: !!front }),
    alarm: (label, when) => call('alarm.set', Object.assign({ label }, when)),
    // Origami's alarm clocks and reminders (decision #99): the data is Origami's; any number of views share it.
    // kiln.alarms.list(), .set({time, days, label} | {at|inMinutes|inSeconds, label}), .change({id, time, days, label, enabled}),
    // .remove(id), .stop({snooze}).
    alarms: {
      list: () => call('alarm.list', {}),
      set: (alarm) => call('alarm.set', alarm || {}),
      change: (alarm) => call('alarm.change', alarm),
      remove: (id) => call('alarm.cancel', { id }),
      stop: (opts) => call('alarm.stop', opts || {}),
    },
    // kiln.reminders.list({list, done, days}), .add({title, due, repeat, notes, list, flagged}), .change({id, ...}),
    // .complete(id, done = true), .remove(id), .clearDone(list).
    reminders: {
      list: (opts) => call('reminders.list', opts || {}),
      add: (r) => call('reminders.add', r),
      change: (r) => call('reminders.change', r),
      complete: (id, done) => call('reminders.complete', { id, done: done !== false }),
      remove: (id) => call('reminders.remove', { id }),
      clearDone: (list) => call('reminders.clearDone', list ? { list } : {}),
    },
    fetch: (url, options) => call('net.fetch', Object.assign({ url }, options || {})),
    // Origami's own Terminal and Browser plugins only (#147: capabilities "terminal", "browser.tabs").
    // kiln.terminal.status() → {available, reason}; .run(command, {cwd, timeoutSeconds}) → {exit, output, cwd}.
    // .open({rows, cols, output(bytes), ended()}) attaches to the person's live shell (#148): resolves with
    // the bytes it printed recently, then output(Uint8Array) gets the rest; .write(text) types, .resize(rows, cols).
    terminal: {
      status: () => call('terminal.status', {}),
      open: (opts) => {
        const o = opts || {};
        const bytes = (b64) => { const s = atob(b64); const a = new Uint8Array(s.length); for (let i = 0; i < s.length; i++) a[i] = s.charCodeAt(i); return a; };
        window.__kilnTerm = {
          output: (b64) => { try { o.output && o.output(bytes(b64)); } catch (e) { console.error(e); } },
          ended: () => { try { o.ended && o.ended(); } catch (e) { console.error(e); } },
        };
        return call('terminal.open', { rows: o.rows || 24, cols: o.cols || 80 }).then((r) => bytes((r && r.recent) || ''));
      },
      write: (text) => KilnNative.termWrite(String(text)),
      resize: (rows, cols) => KilnNative.termResize(rows | 0, cols | 0),
      run: (command, opts) => call('terminal.run', Object.assign({ command }, opts || {})),
    },
    // kiln.browser.tabs() → [{tab, url, title, host, current}]; .show({url, newTab} | {tab} | {}); .close(tab).
    browser: {
      tabs: () => call('browser.list', {}),
      show: (opts) => call('browser.show', opts || {}),
      close: (tab) => call('browser.closeTab', { tab }),
    },
  });
  window.addEventListener('error', (e) => KilnNative.log('error', `${e.message} (${e.filename}:${e.lineno})`));
  window.addEventListener('unhandledrejection', (e) => KilnNative.log('error', `unhandled rejection: ${(e.reason && e.reason.message) || e.reason}`));
})();

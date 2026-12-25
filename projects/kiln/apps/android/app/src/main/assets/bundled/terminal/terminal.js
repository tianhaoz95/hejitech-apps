// Origami's Terminal (#147): the person's way into the Linux terminal the agent uses: the same Alpine
// sandbox, /workspace and installed packages. Each command runs on its own (sh -c); the directory it
// ends in is kept, so `cd` works. Programs that take over the screen (vim, top) can't run here.
(() => {
  const onCard = document.documentElement.dataset.surface === 'card';
  const $ = (id) => document.getElementById(id);
  const el = (tag, cls, text) => { const e = document.createElement(tag); if (cls) e.className = cls; if (text != null) e.textContent = text; return e; };
  const KEY = 'origami-terminal';
  const MAX_ENTRIES = 120;
  const MAX_OUT = 20000;   // kept per entry; the terminal itself cuts at 60K
  const STARTS = ['ls -la', 'apk add python3', 'python3 --version', 'df -h /', 'uname -a'];

  // What's kept between opens: the directory, past commands and the recent log.
  let state = { cwd: '/workspace', history: [], log: [] };
  try { Object.assign(state, JSON.parse(localStorage.getItem(KEY) || '{}')); } catch (e) { /* first run, or no storage */ }
  const save = () => { try { localStorage.setItem(KEY, JSON.stringify(state)); } catch (e) { /* full: keep going */ } };

  let back = -1;      // position in history while stepping with ↑ / ↓
  let busy = false;

  const short = (dir) => dir === '/workspace' ? '~' : dir.startsWith('/workspace/') ? '~/' + dir.slice(11) : dir;

  function entryNode(e) {
    const n = el('div', 'entry' + (e.running ? ' running' : ''));
    const c = el('div', 'cmd');
    c.append(`${short(e.cwd)} $ `, el('b', null, e.command));
    n.append(c, el('pre', null, e.output || ''));
    if (e.error) n.append(el('div', 'exit', e.error));
    else if (e.exit) n.append(el('div', 'exit', `exit ${e.exit}`));
    return n;
  }

  function render() {
    $('cwd').textContent = short(state.cwd);
    $('prompt').textContent = `${short(state.cwd)} $`;
    const shown = onCard ? state.log.slice(-1) : state.log;
    $('log').replaceChildren(...shown.map(entryNode));
    if (onCard && shown.length) {
      const pre = $('log').querySelector('pre');
      if (pre) pre.textContent = pre.textContent.split('\n').slice(-6).join('\n');
    }
    $('starts').replaceChildren(...(state.log.length || onCard ? [] : STARTS.map((s) => {
      const b = el('button', 'o-chip', s); b.type = 'button'; b.onclick = () => { $('cmd').value = s; $('cmd').focus(); }; return b;
    })));
    if (onCard && !state.log.length) $('log').replaceChildren(el('div', 'o-sub', 'Nothing run yet. Open it to type a command.'));
    if (!onCard) window.scrollTo(0, document.body.scrollHeight);
  }

  function glance() {
    const last = state.log[state.log.length - 1];
    try {
      if (!last) { kiln.glance({ value: 'Ready', text: short(state.cwd), quiet: true }); return; }
      const tail = (last.output || '').trim().split('\n').filter(Boolean).slice(-3).map((l) => l.slice(0, 48));
      kiln.glance({ value: last.error ? 'Failed' : last.exit ? `exit ${last.exit}` : 'Done', text: `$ ${last.command}`.slice(0, 48), rows: tail, quiet: true });
    } catch (e) { /* glance is a nicety */ }
  }

  async function run(command) {
    if (busy || !command.trim()) return;
    if (command.trim() === 'clear') { state.log = []; save(); render(); glance(); return; }
    busy = true; $('run').disabled = true;
    state.history = state.history.filter((h) => h !== command).concat(command).slice(-100);
    back = -1;
    const entry = { command, cwd: state.cwd, output: '', running: true };
    state.log.push(entry);
    state.log = state.log.slice(-MAX_ENTRIES);
    render();
    try {
      const r = await kiln.terminal.run(command, { cwd: state.cwd });
      entry.output = r.output.length > MAX_OUT ? '…' + r.output.slice(-MAX_OUT) : r.output;
      entry.exit = r.exit;
      state.cwd = r.cwd || state.cwd;
    } catch (e) {
      entry.error = String(e.message || e);
    }
    delete entry.running;
    busy = false; $('run').disabled = false;
    save(); render(); glance();
    $('cmd').focus();
  }

  $('bar').onsubmit = (ev) => { ev.preventDefault(); const c = $('cmd').value; $('cmd').value = ''; run(c); };
  $('clear').onclick = () => { state.log = []; save(); render(); glance(); };
  const step = (d) => {
    const h = state.history;
    if (!h.length) return;
    back = back < 0 ? (d < 0 ? h.length - 1 : -1) : back + d;
    if (back >= h.length) back = -1;
    back = Math.max(-1, back);
    $('cmd').value = back < 0 ? '' : h[back];
  };
  $('up').onclick = () => { step(-1); $('cmd').focus(); };
  $('cmd').addEventListener('keydown', (ev) => {
    if (ev.key === 'ArrowUp') { ev.preventDefault(); step(-1); }
    if (ev.key === 'ArrowDown') { ev.preventDefault(); step(1); }
  });

  (async () => {
    render();
    try {
      const s = await kiln.terminal.status();
      if (!s.available) {
        $('off').textContent = s.reason || 'The terminal isn\'t available.';
        $('off').hidden = false; $('bar').hidden = true; $('starts').hidden = true;
        try { kiln.glance({ value: 'Off', text: (s.reason || '').slice(0, 48), quiet: true }); } catch (e) { /* nicety */ }
        return;
      }
    } catch (e) { /* run() reports it */ }
    glance();
  })();
})();

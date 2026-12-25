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

  // What's kept between opens: the directory, past commands and the recent log.
  let state = { cwd: '/workspace', history: [], log: [] };
  try { Object.assign(state, JSON.parse(localStorage.getItem(KEY) || '{}')); } catch (e) { /* first run, or no storage */ }
  const save = () => { try { localStorage.setItem(KEY, JSON.stringify(state)); } catch (e) { /* full: keep going */ } };

  let back = -1;      // position in history while stepping with ↑ / ↓
  let busy = false;

  const short = (dir) => dir === '/workspace' ? '~' : dir.startsWith('/workspace/') ? '~/' + dir.slice(11) : dir;

  const ps1 = (dir) => {
    const n = el('span', 'ps1');
    n.append(el('span', 'u', 'you@origami'), ':', el('span', 'p', short(dir)), '$ ');
    return n;
  };

  function entryNode(e) {
    const n = el('div', 'entry' + (e.running ? ' running' : ''));
    const head = el('div');
    head.append(ps1(e.cwd), el('span', 'cmdtext', e.command));
    n.append(head, el('pre', null, e.output || ''));
    if (e.error) n.append(el('div', 'err', e.error));
    else if (e.exit) n.append(el('div', 'code', `[exit ${e.exit}]`));
    return n;
  }

  const MOTD = 'Alpine Linux, shared with Origami\'s agent: same /workspace, same packages.\n' +
    'Install with  apk add <package>.  Full-screen programs (vim, top) can\'t run here.';

  function render() {
    $('title').textContent = `you@origami: ${short(state.cwd)}`;
    $('ps1').replaceChildren(ps1(state.cwd));
    $('line').classList.toggle('busy', busy);
    let shown = onCard ? state.log.slice(-1) : state.log;
    const nodes = shown.map(entryNode);
    if (onCard && shown.length) {
      const pre = nodes[0].querySelector('pre');
      if (pre) pre.textContent = pre.textContent.replace(/\n$/, '').split('\n').slice(-6).join('\n');
    }
    if (!onCard) nodes.unshift(el('div', 'motd', MOTD));
    else if (!shown.length) { const n = el('div', 'entry'); n.append(ps1(state.cwd)); nodes.push(n); }
    $('log').replaceChildren(...nodes);
    if (!onCard) $('screen').scrollTop = $('screen').scrollHeight;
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
    busy = true;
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
    busy = false;
    save(); render(); glance();
    $('cmd').focus();
  }

  $('line').onsubmit = (ev) => { ev.preventDefault(); const c = $('cmd').value; $('cmd').value = ''; run(c); };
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
  $('down').onclick = () => { step(1); $('cmd').focus(); };
  // Like a desktop terminal: a tap anywhere on the screen types at the prompt (unless text is being selected).
  $('screen').addEventListener('click', () => { if (!onCard && !busy && !String(getSelection())) $('cmd').focus(); });
  // The window is as tall as the page (no vh in plugin WebViews, #97); the keyboard opening shrinks
  // it, so keep the prompt in sight.
  const fit = () => {
    if (!onCard) document.documentElement.style.setProperty('--h', innerHeight + 'px');
    $('screen').scrollTop = $('screen').scrollHeight;
  };
  window.addEventListener('resize', fit);
  fit();
  $('cmd').addEventListener('keydown', (ev) => {
    if (ev.key === 'ArrowUp') { ev.preventDefault(); step(-1); }
    if (ev.key === 'ArrowDown') { ev.preventDefault(); step(1); }
  });

  (async () => {
    render();
    try {
      const s = await kiln.terminal.status();
      if (!s.available) {
        const n = el('div', 'entry'); n.append(el('div', 'err', s.reason || 'The terminal isn\'t available.'));
        $('log').append(n); $('line').hidden = true;
        try { kiln.glance({ value: 'Off', text: (s.reason || '').slice(0, 48), quiet: true }); } catch (e) { /* nicety */ }
        return;
      }
    } catch (e) { /* run() reports it */ }
    glance();
  })();
})();

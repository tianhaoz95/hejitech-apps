// Origami's Terminal (#147, #148): a real terminal on the Linux the agent uses (the same Alpine sandbox,
// /workspace and packages). The shell runs on a pty in Origami Terminal and lives on when this page
// closes; xterm.js draws it. vim, top, ssh, password prompts and Ctrl-C work.
(() => {
  const onCard = document.documentElement.dataset.surface === 'card';
  const $ = (id) => document.getElementById(id);
  const PEEK = 'origami-terminal-peek';   // what Home's card shows: the last lines, the title

  const setTitle = (t) => { $('title').textContent = t ? `you@origami: ${t.replace(/^\/workspace/, '~')}` : 'you@origami'; };

  if (onCard) {
    // Origami tells the card when the full view closes (a visibilitychange, #110): show what it saw last.
    const show = () => {
      let peek = {};
      try { peek = JSON.parse(localStorage.getItem(PEEK) || '{}'); } catch (e) { /* nothing yet */ }
      setTitle(peek.title);
      $('peek').textContent = (peek.lines || []).join('\n') || 'Open it to start your shell.';
    };
    show();
    document.addEventListener('visibilitychange', show);
    addEventListener('focus', show);
    return;
  }

  // The window is as tall as the page (no vh in plugin WebViews, #97); the keyboard shrinks it.
  const fitPage = () => document.documentElement.style.setProperty('--h', innerHeight + 'px');
  fitPage();

  const note = (text) => { const n = document.createElement('div'); n.className = 'note'; n.textContent = text; $('screen').replaceChildren(n); $('keys').hidden = true; };
  const load = (src) => new Promise((ok, no) => { const s = document.createElement('script'); s.src = src; s.onload = ok; s.onerror = () => no(new Error('could not load ' + src)); document.head.append(s); });

  // xterm.js takes concrete colours: resolve the kit's (they follow the theme) through a canvas.
  const ctx = document.createElement('canvas').getContext('2d');
  const resolve = (cssVar) => {
    const probe = document.createElement('span'); probe.style.color = `var(${cssVar})`; document.body.append(probe);
    const c = getComputedStyle(probe).color; probe.remove();
    ctx.fillStyle = '#000'; ctx.fillStyle = c; ctx.fillRect(0, 0, 1, 1);
    const [r, g, b] = ctx.getImageData(0, 0, 1, 1).data;
    return '#' + [r, g, b].map((v) => v.toString(16).padStart(2, '0')).join('');
  };
  const theme = () => {
    const bg = resolve('--t-bg'), fg = resolve('--t-fg');
    return { background: bg, foreground: fg, cursor: fg, cursorAccent: bg, selectionBackground: resolve('--t-line') };
  };

  (async () => {
    try {
      const s = await kiln.terminal.status();
      if (!s.available) { note(s.reason || 'The terminal isn\'t available.'); try { kiln.glance({ value: 'Off', text: (s.reason || '').slice(0, 48), quiet: true }); } catch (e) { /* nicety */ } return; }
      await load('vendor/xterm.js'); await load('vendor/addon-fit.js');
    } catch (e) { note(String(e.message || e)); return; }

    const term = new Terminal({
      fontFamily: getComputedStyle(document.documentElement).getPropertyValue('--o-mono').trim() || 'monospace',
      fontSize: 13, lineHeight: 1.15, cursorBlink: true, scrollback: 5000, theme: theme(),
      allowProposedApi: false, macOptionIsMeta: true,
    });
    const fit = new FitAddon.FitAddon();
    term.loadAddon(fit);
    term.open($('screen'));
    fit.fit();
    kiln.onTheme(() => { term.options.theme = theme(); });

    // The key bar: esc, tab, sticky ctrl and alt (they apply to the next key typed), arrows.
    const mods = { ctrl: false, alt: false };
    const setMod = (m, on) => { mods[m] = on; document.querySelector(`[data-k=${m}]`).classList.toggle('on', on); };
    const send = (text) => {
      if (ended) { start(); return; }
      if (mods.ctrl && text.length === 1) {
        const c = text.toUpperCase().charCodeAt(0);
        if (c >= 64 && c <= 95) text = String.fromCharCode(c - 64);
        else if (text === ' ') text = '\0';
        else if (text === '?') text = '\x7f';
      }
      if (mods.alt) text = '\x1b' + text;
      if (mods.ctrl || mods.alt) { setMod('ctrl', false); setMod('alt', false); }
      kiln.terminal.write(text);
    };
    const arrow = (k) => (term.modes.applicationCursorKeysMode ? '\x1bO' : '\x1b[') + k;
    const KEYS = { esc: '\x1b', tab: '\t', up: 'A', down: 'B', right: 'C', left: 'D' };
    $('keys').addEventListener('pointerdown', (ev) => ev.preventDefault());   // keep the keyboard up
    $('keys').addEventListener('click', (ev) => {
      const b = ev.target.closest('button'); if (!b) return;
      const k = b.dataset.k;
      if (k === 'ctrl' || k === 'alt') setMod(k, !mods[k]);
      else if ('ABCD'.includes(KEYS[k] || '-') && KEYS[k].length === 1) send(arrow(KEYS[k]));
      else send(KEYS[k] || k);
      term.focus();
    });
    term.onData(send);

    // Android input (#148). Keys that arrive as text, not as key presses (a Bluetooth keyboard, a
    // keyboard's space and punctuation), come as keydown 229 plus an input event, and xterm.js would
    // send them twice (once diffing its hidden text box, once from the event). Send those once here;
    // words being composed (Gboard's suggestions) stay with xterm.js, which sends them when they end.
    const box = $('screen').querySelector('.xterm-helper-textarea');
    let composing = false;
    box.addEventListener('compositionstart', () => { composing = true; }, true);
    box.addEventListener('compositionend', () => { composing = false; }, true);
    box.addEventListener('keydown', (ev) => { if (ev.keyCode === 229 && !composing && !ev.isComposing) ev.stopImmediatePropagation(); }, true);
    box.addEventListener('input', (ev) => {
      if (composing || ev.isComposing) return;
      const t = ev.inputType;
      if (t === 'insertText' && ev.data) send(ev.data.replace(/\n/g, '\r'));
      else if (t === 'deleteContentBackward') send('\x7f');
      else if (t === 'insertLineBreak' || t === 'insertParagraph') send('\r');
      else return;
      ev.stopImmediatePropagation();
      box.value = '';
    }, true);

    // What Home shows while this is closed: the last lines on screen, and a glance.
    // Saved at most once a second (and when the page hides), so closing it right after a command keeps it.
    let peekTimer = 0, peekAt = 0, glanceAt = 0;
    const writePeek = () => {
      peekTimer = 0; peekAt = Date.now();
      const b = term.buffer.active, end = b.baseY + b.cursorY;
      const lines = [];
      for (let y = Math.max(0, end - 7); y <= end; y++) lines.push(b.getLine(y)?.translateToString(true) ?? '');
      while (lines.length && !lines[0].trim()) lines.shift();
      try { localStorage.setItem(PEEK, JSON.stringify({ lines, title })); } catch (e) { /* full */ }
      if (Date.now() - glanceAt > 3000) {
        glanceAt = Date.now();
        try { kiln.glance({ value: ended ? 'Ended' : 'Running', text: (lines[lines.length - 1] || '').trim().slice(0, 48), quiet: true }); } catch (e) { /* at most every 2 s */ }
      }
    };
    const savePeek = () => {
      if (peekTimer) return;
      peekTimer = setTimeout(writePeek, Math.max(0, 1000 - (Date.now() - peekAt)));
    };
    document.addEventListener('visibilitychange', () => { if (document.hidden) { clearTimeout(peekTimer); writePeek(); } });
    addEventListener('pagehide', () => { clearTimeout(peekTimer); writePeek(); });
    let title = '';
    term.onTitleChange((t) => { title = t; setTitle(t); savePeek(); });

    let ended = false;
    let early = null;   // output that arrives before the replay is drawn
    async function start() {
      ended = false; early = [];
      try {
        const recent = await kiln.terminal.open({
          rows: term.rows, cols: term.cols,
          output: (bytes) => { if (early) early.push(bytes); else term.write(bytes); savePeek(); },
          ended: () => { ended = true; term.write('\r\n\x1b[2m[The shell ended. Press any key for a new one.]\x1b[0m\r\n'); savePeek(); },
        });
        term.reset();
        if (recent.length) term.write(recent);
        early.forEach((b) => term.write(b));
        early = null;
      } catch (e) {
        early = null;
        term.write(`\r\n\x1b[31m${String(e.message || e)}\x1b[0m\r\n`);
        ended = true;
      }
      term.focus();
    }
    term.onResize(({ rows, cols }) => kiln.terminal.resize(rows, cols));
    // The keyboard opening (or a rotation) resizes the page: refit, and keep the cursor in sight.
    const refit = () => { fitPage(); requestAnimationFrame(() => { fit.fit(); term.scrollToBottom(); }); };
    addEventListener('resize', refit);
    new ResizeObserver(() => fit.fit()).observe($('screen'));
    $('screen').addEventListener('click', () => term.focus());
    await start();
  })();
})();

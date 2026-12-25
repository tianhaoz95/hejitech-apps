// Origami's reminders view (decision #99): a plugin over the reminders Origami keeps. The reminders
// live in Origami, not here: the agent, notifications and any other view see the same ones.
(() => {
  const onCard = document.documentElement.dataset.surface === 'card';
  const $ = (id) => document.getElementById(id);
  const pad = (n) => String(n).padStart(2, '0');
  const ymd = (d) => `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}`;
  const el = (tag, cls, text) => { const e = document.createElement(tag); if (cls) e.className = cls; if (text != null) e.textContent = text; return e; };
  const today = () => ymd(new Date());
  const BUILT_IN = [
    { id: 'today', name: 'Today' },
    { id: 'scheduled', name: 'Scheduled' },
    { id: 'all', name: 'All' },
    { id: 'flagged', name: 'Flagged' },
  ];

  let view = 'today';   // a built-in view or 'list:<name>'
  let showDone = false;
  let items = [];       // reminders, done ones included
  let lists = [];
  let editing = null;

  async function load() {
    try {
      const r = await kiln.reminders.list({ done: true });
      items = (r && r.reminders) || [];
      lists = (r && r.lists) || ['Reminders'];
    } catch (e) {
      items = []; lists = [];
      $('items').replaceChildren(el('div', 'o-empty', String(e.message || e)));
      return;
    }
    render();
    glance();
  }

  // Due today or before (open ones): what "Today" shows and the glance counts.
  const dueNow = (r) => !r.done && r.due && r.due.slice(0, 10) <= today();
  const inView = (r, v) => {
    if (v === 'today') return dueNow(r) || (r.done && r.due && r.due.slice(0, 10) === today());
    if (v === 'scheduled') return !!r.due;
    if (v === 'flagged') return r.flagged;
    if (v === 'all') return true;
    return r.list === v.slice(5);
  };
  const count = (v) => items.filter((r) => !r.done && inView(r, v)).length;

  function render() {
    const views = BUILT_IN.concat(lists.map((l) => ({ id: `list:${l}`, name: l })));
    if (!views.some((v) => v.id === view)) view = 'today';
    $('views').replaceChildren(...views.map((v) => {
      const b = el('button', 'o-chip');
      b.setAttribute('aria-pressed', String(v.id === view));
      b.append(v.name);
      const n = count(v.id); if (n) b.append(el('span', 'n', ` ${n}`));
      b.onclick = () => { view = v.id; render(); };
      return b;
    }));
    const name = views.find((v) => v.id === view).name;
    $('title').textContent = onCard ? 'Reminders' : name;
    $('showDone').textContent = showDone ? 'Hide done' : 'Show done';
    const shown = items.filter((r) => inView(r, view) && (showDone || !r.done))
      .sort((a, b) => (a.done - b.done) || ((a.due || '~') < (b.due || '~') ? -1 : (a.due || '~') > (b.due || '~') ? 1 : 0) || (a.id - b.id));
    const late = shown.filter((r) => r.overdue).length;
    $('sub').textContent = view === 'today' ? (late ? `${late} overdue` : '') : '';
    if (onCard) {
      // Home's card (#110): today's first few, then "New reminder", which opens the full view.
      const open = shown.filter((r) => !r.done);
      const more = open.length > 3 ? [el('div', 'o-faint more-n', `${open.length - 3} more`)] : [];
      $('items').replaceChildren(...open.slice(0, 3).map((r) => row(r, false)), ...more);
      if (!open.length) $('sub').textContent = view === 'today' ? 'Nothing due today' : 'Nothing here';
      if (!$('cardNew')) {
        const add = el('button', 'o-btn small quiet new', '+ New'); add.id = 'cardNew';
        add.onclick = () => kiln.expand('new');
        document.querySelector('.head').append(add);
      }
    } else if (!shown.length) {
      $('items').replaceChildren(el('div', 'o-item o-faint', view === 'today' ? 'Nothing due today. Add one below, or ask Origami.' : 'Nothing here.'));
    } else if (view === 'scheduled') {
      // Grouped by day.
      const groups = new Map();
      shown.forEach((r) => { const k = r.due.slice(0, 10); if (!groups.has(k)) groups.set(k, []); groups.get(k).push(r); });
      const out = [];
      groups.forEach((rs, k) => { out.push(el('div', 'o-label group', dayName(k))); rs.forEach((r) => out.push(row(r, true))); });
      $('items').replaceChildren(...out);
    } else {
      $('items').replaceChildren(...shown.map((r) => row(r, false)));
    }
    $('clearDone').hidden = !(showDone && shown.some((r) => r.done));
  }

  function dayName(k) {
    const t = new Date(); const d = new Date(+k.slice(0, 4), +k.slice(5, 7) - 1, +k.slice(8, 10));
    const diff = Math.round((d - new Date(t.getFullYear(), t.getMonth(), t.getDate())) / 86400000);
    if (diff === 0) return 'Today';
    if (diff === 1) return 'Tomorrow';
    if (diff === -1) return 'Yesterday';
    return d.toLocaleDateString(undefined, { weekday: 'long', month: 'long', day: 'numeric' });
  }

  function time(due) {
    if (!due || due.length < 16) return '';
    const h = +due.slice(11, 13), m = due.slice(14, 16);
    return `${(h % 12) || 12}:${m} ${h < 12 ? 'AM' : 'PM'}`;
  }

  function row(r, grouped) {
    const li = el('div', 'o-item item' + (r.done ? ' done' : ''));
    const box = el('input', 'o-check'); box.type = 'checkbox'; box.checked = r.done;
    box.setAttribute('aria-label', r.done ? `Bring back ${r.title}` : `Done: ${r.title}`);
    box.onclick = async (e) => {
      e.stopPropagation();
      try { await kiln.reminders.complete(r.id, box.checked); } catch (err) { box.checked = !box.checked; }
      load();
    };
    const what = el('div', 'what o-grow');
    what.append(el('div', '', r.title));
    const meta = el('div', 'meta');
    if (r.due) {
      const when = grouped ? time(r.due) : [dayName(r.due.slice(0, 10)), time(r.due)].filter(Boolean).join(', ');
      if (when) meta.append(el('span', r.overdue ? 'late' : '', when));
    }
    if (r.repeat) meta.append(el('span', '', `↻ ${r.repeat}`));
    if (view !== `list:${r.list}` && lists.length > 1) meta.append(el('span', '', r.list));
    if (r.notes) meta.append(el('span', '', r.notes.split('\n')[0].slice(0, 60)));
    if (meta.children.length) what.append(meta);
    li.append(box, what);
    if (r.flagged) li.append(el('span', 'flag', '⚑'));
    li.onclick = () => (onCard ? kiln.expand('reminder-' + r.id) : openSheet(r));
    return li;
  }

  // Home's glance and the lock screen: how many are due today or late, and the first few.
  function glance() {
    const due = items.filter(dueNow).sort((a, b) => (a.due < b.due ? -1 : 1));
    try {
      if (!due.length) { kiln.glance({ value: 'Clear', text: 'Nothing due today', quiet: true }); return; }
      const late = due.filter((r) => r.overdue).length;
      kiln.glance({
        value: String(due.length),
        text: (late ? `${late} overdue · ` : 'Due today · ') + due[0].title.slice(0, 32),
        rows: due.slice(1, 4).map((r) => r.title.slice(0, 48)),
      });
    } catch (e) { /* a glance is optional */ }
  }

  // ---- The reminder sheet ----
  function openSheet(r) {
    editing = r || null;
    $('sheetTitle').textContent = r ? 'Reminder' : 'New reminder';
    $('fTitle').value = r ? r.title : $('quickTitle').value.trim();
    $('fNotes').value = r ? r.notes || '' : '';
    const due = r ? r.due : (view === 'today' ? today() : null);
    $('fHasDate').checked = !!due;
    $('fDate').value = due ? due.slice(0, 10) : today();
    $('fTime').value = due && due.length >= 16 ? due.slice(11, 16) : '';
    $('fRepeat').value = r && r.repeat ? r.repeat : '';
    const listNow = r ? r.list : (view.startsWith('list:') ? view.slice(5) : 'Reminders');
    $('fList').replaceChildren(...lists.concat(lists.includes(listNow) ? [] : [listNow]).map((l) => { const o = el('option', '', l); o.value = l; o.selected = l === listNow; return o; }),
      Object.assign(el('option', '', 'New list…'), { value: '\u0000new' }));
    $('fNewList').hidden = true; $('fNewList').value = '';
    $('fFlag').checked = !!(r ? r.flagged : view === 'flagged');
    $('fDelete').hidden = !r;
    $('fError').textContent = '';
    dated();
    $('shade').hidden = false;
    if (!r) $('fTitle').focus();
  }
  const close = () => { $('shade').hidden = true; editing = null; };
  const dated = () => { $('fWhen').hidden = !$('fHasDate').checked; $('fRepeatRow').hidden = !$('fHasDate').checked; };

  async function save(ev) {
    ev.preventDefault();
    const title = $('fTitle').value.trim();
    if (!title) { $('fError').textContent = 'Say what to do.'; return; }
    let list = $('fList').value;
    if (list === '\u0000new') list = $('fNewList').value.trim() || 'Reminders';
    const due = $('fHasDate').checked ? ($('fDate').value || today()) + ($('fTime').value ? `T${$('fTime').value}` : '') : '';
    const fields = { title, notes: $('fNotes').value, due, repeat: due ? $('fRepeat').value || 'none' : 'none', list, flagged: $('fFlag').checked };
    try {
      if (editing) await kiln.reminders.change(Object.assign({ id: editing.id }, fields));
      else {
        if (!due) delete fields.due;
        if (fields.repeat === 'none') delete fields.repeat;
        await kiln.reminders.add(fields);
        $('quickTitle').value = '';
      }
      close(); load();
    } catch (e) { $('fError').textContent = String(e.message || e); }
  }

  async function quick(ev) {
    ev.preventDefault();
    const title = $('quickTitle').value.trim();
    if (!title) { openSheet(null); return; }
    const r = { title };
    if (view === 'today') r.due = today();
    if (view === 'flagged') r.flagged = true;
    if (view.startsWith('list:')) r.list = view.slice(5);
    try { await kiln.reminders.add(r); $('quickTitle').value = ''; load(); } catch (e) { $('sub').textContent = String(e.message || e); }
  }

  $('sheet').onsubmit = save;
  $('fCancel').onclick = close;
  $('shade').onclick = (e) => { if (e.target === $('shade')) close(); };
  $('fHasDate').onchange = dated;
  $('fList').onchange = () => { $('fNewList').hidden = $('fList').value !== '\u0000new'; };
  $('fDelete').onclick = async () => {
    if (!editing) return;
    try { await kiln.reminders.remove(editing.id); close(); load(); } catch (e) { $('fError').textContent = String(e.message || e); }
  };
  $('quick').onsubmit = quick;
  $('more').onclick = () => openSheet(null);
  $('showDone').onclick = () => { showDone = !showDone; render(); };
  $('clearDone').onclick = async () => { await kiln.reminders.clearDone(view.startsWith('list:') ? view.slice(5) : undefined); load(); };
  // The agent, a notification or another view may have changed them while this was in the background.
  document.addEventListener('visibilitychange', () => { if (!document.hidden) load(); });
  setInterval(load, 60000);

  // Opened from Home's card: #new adds one, #reminder-<id> opens that reminder.
  async function fromHash() {
    const h = location.hash.slice(1);
    if (!h || onCard) return;
    history.replaceState(null, '', location.pathname + location.search);
    if (h === 'new') openSheet(null);
    else if (h.startsWith('reminder-')) { const r = items.find((x) => String(x.id) === h.slice(9)); if (r) openSheet(r); }
  }

  window.kilnSelfTest = async () => {
    await load();
    if (!$('views').children.length) throw new Error('no views');
  };
  load().then(fromHash);
})();

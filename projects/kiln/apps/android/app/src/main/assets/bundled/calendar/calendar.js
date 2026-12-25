// Origami's calendar view (decision #96): a plugin over the calendar Origami keeps in Android's
// calendar store. The events live there, not here: other plugins, Home and the agent see the same.
(() => {
  const onCard = document.documentElement.dataset.surface === 'card';
  const $ = (id) => document.getElementById(id);
  const MONTHS = ['January', 'February', 'March', 'April', 'May', 'June', 'July', 'August', 'September', 'October', 'November', 'December'];
  const DAYS = ['Sunday', 'Monday', 'Tuesday', 'Wednesday', 'Thursday', 'Friday', 'Saturday'];
  const pad = (n) => String(n).padStart(2, '0');
  const ymd = (d) => `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}`;
  const hm = (d) => `${pad(d.getHours())}:${pad(d.getMinutes())}`;
  const addDays = (d, n) => new Date(d.getFullYear(), d.getMonth(), d.getDate() + n);
  const sameDay = (a, b) => ymd(a) === ymd(b);
  // "2026-12-29T14:30" or "2026-12-29" → a local Date (no time-zone guessing by the browser).
  const parse = (s) => {
    const m = /^(\d{4})-(\d{2})-(\d{2})(?:T(\d{2}):(\d{2}))?/.exec(s || '');
    if (!m) return null;
    return new Date(+m[1], +m[2] - 1, +m[3], +(m[4] || 0), +(m[5] || 0));
  };
  const clock = (d) => {
    const h = d.getHours(), m = d.getMinutes();
    return `${(h % 12) || 12}:${pad(m)} ${h < 12 ? 'AM' : 'PM'}`;
  };
  const el = (tag, cls, text) => { const e = document.createElement(tag); if (cls) e.className = cls; if (text != null) e.textContent = text; return e; };

  let month = new Date(); month = new Date(month.getFullYear(), month.getMonth(), 1);
  let selected = new Date(); selected = new Date(selected.getFullYear(), selected.getMonth(), selected.getDate());
  let events = [];      // { ev, start, end, first, last }
  let calendars = [];
  let editing = null;   // the event being edited, or null for a new one

  const gridStart = () => addDays(month, -month.getDay());

  // The month draws at once (#118); "Nothing planned" waits until the events have loaded.
  let loaded = false;
  async function load() {
    const from = gridStart();
    if (!loaded) render();
    try {
      const [r, c] = await Promise.all([
        kiln.calendar.events({ from: ymd(from), days: 42 }),
        kiln.calendar.calendars(),
      ]);
      calendars = (c && c.calendars) || [];
      events = ((r && r.events) || []).map((ev) => {
        const start = parse(ev.when) || from;
        const end = ev.allDay ? parse(ev.until) || start : parse(ev.until) || start;
        const first = new Date(start.getFullYear(), start.getMonth(), start.getDate());
        let last = ev.allDay ? end : new Date(end.getTime() - 1);
        last = new Date(last.getFullYear(), last.getMonth(), last.getDate());
        if (last < first) last = first;
        return { ev, start, end, first, last };
      });
    } catch (e) {
      events = []; calendars = [];
      $('events').replaceChildren(el('div', 'o-empty', String(e.message || e)));
    }
    loaded = true;
    render();
    glance();
  }

  const on = (d) => events.filter((x) => d >= x.first && d <= x.last)
    .sort((a, b) => (b.ev.allDay - a.ev.allDay) || (a.start - b.start));

  function render() {
    $('month').textContent = MONTHS[month.getMonth()] + (month.getFullYear() !== new Date().getFullYear() ? ` ${month.getFullYear()}` : '');
    $('weekdays').replaceChildren(...DAYS.map((d) => el('span', '', d.slice(0, 3))));
    const today = new Date();
    const cells = [];
    for (let i = 0; i < 42; i++) {
      const d = addDays(gridStart(), i);
      if (i === 35 && d.getMonth() !== month.getMonth()) break; // five weeks are enough
      const list = on(d);
      const c = el('div', 'cell' + (d.getMonth() !== month.getMonth() ? ' out' : '') + (sameDay(d, today) ? ' today' : '') + (sameDay(d, selected) ? ' sel' : ''));
      c.append(el('div', 'n', d.getDate()));
      if (list.length) c.append(el('div', 't', list[0].ev.title));
      const dots = el('div', 'dots');
      list.slice(1, 4).forEach((x) => { const dot = el('span', 'dot'); if (x.ev.color) dot.style.background = x.ev.color; dots.append(dot); });
      c.append(dots);
      c.onclick = () => { selected = d; render(); };
      cells.push(c);
    }
    $('grid').replaceChildren(...cells);
    renderDay();
    renderCalendars();
  }

  function renderDay() {
    const today = new Date();
    const t = sameDay(selected, today) ? 'Today' : sameDay(selected, addDays(today, 1)) ? 'Tomorrow' : sameDay(selected, addDays(today, -1)) ? 'Yesterday' : DAYS[selected.getDay()];
    // On Home's card it names itself like the other cards (#119); the day goes under it.
    $('dayTitle').textContent = onCard ? 'Calendar' : t;
    $('daySub').textContent = onCard ? `${t}, ${MONTHS[selected.getMonth()]} ${selected.getDate()}` : `${MONTHS[selected.getMonth()]} ${selected.getDate()}, ${selected.getFullYear()}`;
    const all = on(selected);
    // Home's card (#110): today's first three and "New event", which opens the full view.
    const list = onCard ? all.slice(0, 3) : all;
    if (onCard && !$('cardNew')) {
      const add = el('button', 'o-btn small quiet new', '+ New'); add.id = 'cardNew';
      add.onclick = () => kiln.expand('new');
      document.querySelector('.day-head').append(add);
    }
    if (!list.length && !loaded) { $('events').replaceChildren(); return; }
    if (!list.length) { $('events').replaceChildren(el('div', 'o-faint', onCard ? 'Nothing planned today.' : 'Nothing planned. Tap + or ask Origami to add something.')); return; }
    $('events').replaceChildren(...list.map((x) => {
      const row = el('div', 'o-card tap ev');
      const time = el('div', 'time');
      if (x.ev.allDay) time.append(el('b', '', 'All day'));
      else {
        time.append(el('b', '', sameDay(x.first, selected) ? clock(x.start) : '…'));
        time.append(el('span', '', sameDay(x.last, selected) ? clock(x.end) : '…'));
      }
      const bar = el('div', 'bar'); if (x.ev.color) bar.style.background = x.ev.color;
      const what = el('div', 'what o-grow');
      what.append(el('b', '', x.ev.title));
      if (x.ev.location) what.append(el('div', 'o-dim', x.ev.location));
      if (calendars.length > 1 && x.ev.calendar) what.append(el('div', 'o-faint', x.ev.calendar));
      row.append(time, bar, what);
      row.onclick = () => (onCard ? kiln.expand('event-' + x.ev.id) : openSheet(x));
      return row;
    }), ...(onCard && all.length > 3 ? [el('div', 'o-faint more-n', `${all.length - 3} more`)] : []));
  }

  function renderCalendars() {
    $('cals').replaceChildren(...calendars.map((c) => {
      const row = el('div', 'o-item cal-row');
      const sw = el('span', 'swatch'); if (c.color) sw.style.background = c.color;
      const g = el('div', 'o-grow');
      g.append(el('div', '', c.name), el('div', 'o-faint', c.account + (c.writable ? '' : ' · read-only')));
      row.append(sw, g);
      if (c.default) row.append(el('span', 'o-badge', 'New events'));
      else if (c.writable) row.onclick = async () => { await kiln.calendar.setDefault(c.id); load(); };
      return row;
    }));
  }

  // The next thing today (or the next days) for Home's glance and the lock screen.
  function glance() {
    const now = new Date();
    const next = events.filter((x) => x.ev.allDay ? x.last >= new Date(now.getFullYear(), now.getMonth(), now.getDate()) : x.end > now)
      .sort((a, b) => a.start - b.start);
    try {
      if (!next.length) { kiln.glance({ value: 'Free', text: 'Nothing coming up', quiet: true }); return; }
      const x = next[0];
      const when = x.ev.allDay ? 'All day' : clock(x.start);
      const day = sameDay(x.first, now) ? '' : sameDay(x.first, addDays(now, 1)) ? 'Tomorrow · ' : `${DAYS[x.first.getDay()].slice(0, 3)} · `;
      kiln.glance({
        value: when.slice(0, 16),
        text: (day + x.ev.title).slice(0, 48),
        rows: next.slice(1, 4).map((y) => `${y.ev.allDay ? 'All day' : clock(y.start)} ${y.ev.title}`.slice(0, 48)),
      });
    } catch (e) { /* a glance is optional */ }
  }

  // ---- The event sheet ----
  function openSheet(x) {
    editing = x ? x.ev : null;
    const start = x ? x.start : new Date(selected.getFullYear(), selected.getMonth(), selected.getDate(),
      sameDay(selected, new Date()) ? Math.min(new Date().getHours() + 1, 23) : 9, 0);
    const end = x && !x.ev.allDay ? x.end : new Date(start.getTime() + 60 * 60000);
    $('sheetTitle').textContent = x ? 'Event' : 'New event';
    $('fTitle').value = x ? x.ev.title : '';
    $('fAllDay').checked = !!(x && x.ev.allDay);
    $('fDate').value = ymd(x ? x.first : selected);
    $('fStart').value = hm(start);
    $('fEnd').value = hm(end);
    $('fWhere').value = x ? x.ev.location || '' : '';
    $('fNotes').value = x ? x.ev.notes || '' : '';
    const writable = calendars.filter((c) => c.writable);
    $('fCal').replaceChildren(...writable.map((c) => { const o = el('option', '', c.name); o.value = c.id; o.selected = !!c.default; return o; }));
    $('fCalRow').hidden = !!x || writable.length < 2;
    $('fDelete').hidden = !x;
    $('fError').textContent = '';
    timed();
    $('shade').hidden = false;
    if (!x) $('fTitle').focus();
  }
  const close = () => { $('shade').hidden = true; editing = null; };
  const timed = () => document.querySelectorAll('.timed').forEach((e) => { e.hidden = $('fAllDay').checked; });

  async function save(ev) {
    ev.preventDefault();
    const date = $('fDate').value;
    if (!date) return;
    const fields = { title: $('fTitle').value.trim() || 'Event', location: $('fWhere').value, notes: $('fNotes').value };
    if ($('fAllDay').checked) fields.start = date;
    else {
      const s = $('fStart').value || '09:00', e = $('fEnd').value || s;
      let minutes = (parse(`${date}T${e}`) - parse(`${date}T${s}`)) / 60000;
      if (minutes <= 0) minutes += 24 * 60;
      fields.start = `${date}T${s}`; fields.minutes = Math.round(minutes);
    }
    try {
      if (editing) await kiln.calendar.change(Object.assign({ id: editing.id }, fields));
      else await kiln.calendar.add(Object.assign(fields, $('fCal').value ? { calendar: +$('fCal').value } : {}));
      selected = parse(date); month = new Date(selected.getFullYear(), selected.getMonth(), 1);
      close(); load();
    } catch (e) { $('fError').textContent = String(e.message || e); }
  }

  $('sheet').onsubmit = save;
  $('fCancel').onclick = close;
  $('shade').onclick = (e) => { if (e.target === $('shade')) close(); };
  $('fAllDay').onchange = timed;
  $('fDelete').onclick = async () => {
    if (!editing) return;
    try { await kiln.calendar.remove(editing.id); close(); load(); } catch (e) { $('fError').textContent = String(e.message || e); }
  };
  $('add').onclick = () => openSheet(null);
  // Opened from Home's card: #new adds an event, #event-<id> opens that one.
  function fromHash() {
    const h = location.hash.slice(1);
    if (!h || onCard) return;
    history.replaceState(null, '', location.pathname + location.search);
    if (h === 'new') openSheet(null);
    else if (h.startsWith('event-')) { const x = on(selected).find((y) => String(y.ev.id) === h.slice(6)); if (x) openSheet(x); }
  }
  $('today').onclick = () => { const t = new Date(); selected = new Date(t.getFullYear(), t.getMonth(), t.getDate()); month = new Date(t.getFullYear(), t.getMonth(), 1); load(); };
  $('prev').onclick = () => { month = new Date(month.getFullYear(), month.getMonth() - 1, 1); load(); };
  $('next').onclick = () => { month = new Date(month.getFullYear(), month.getMonth() + 1, 1); load(); };
  // The agent or another plugin may have changed the calendar while this was in the background.
  document.addEventListener('visibilitychange', () => { if (!document.hidden) load(); });
  setInterval(load, 60000);

  window.kilnSelfTest = async () => {
    await load();
    if (!$('grid').children.length) throw new Error('the month grid is empty');
  };
  load().then(fromHash);
})();

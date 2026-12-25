// Origami's alarms view (decision #99): a plugin over the alarm clocks Origami keeps and rings. The
// alarms live in Origami, not here: the agent, Android's clock intents and any other view see the same.
(() => {
  const $ = (id) => document.getElementById(id);
  const el = (tag, cls, text) => { const e = document.createElement(tag); if (cls) e.className = cls; if (text != null) e.textContent = text; return e; };
  const DAYS = [['mon', 'M'], ['tue', 'T'], ['wed', 'W'], ['thu', 'T'], ['fri', 'F'], ['sat', 'S'], ['sun', 'S']];
  const twelve = () => { try { return new Intl.DateTimeFormat(undefined, { hour: 'numeric' }).resolvedOptions().hour12 !== false; } catch (e) { return true; } };

  const onCard = document.documentElement.dataset.surface === 'card';
  let alarms = [];
  let editing = null;
  let days = new Set();

  // "07:30" → ["7:30", "AM"] (or ["07:30", ""] on a 24-hour phone).
  function face(time) {
    const h = +time.slice(0, 2), m = time.slice(3, 5);
    if (!twelve()) return [time, ''];
    return [`${(h % 12) || 12}:${m}`, h < 12 ? 'AM' : 'PM'];
  }

  function until(next) {
    if (!next) return '';
    const m = /^(\d{4})-(\d{2})-(\d{2})T(\d{2}):(\d{2})/.exec(next);
    const at = new Date(+m[1], +m[2] - 1, +m[3], +m[4], +m[5]);
    let mins = Math.max(1, Math.round((at - new Date()) / 60000));
    // A day or more away reads as the day ("on Monday"), not "in 2 d 23 h" (#136).
    if (mins >= 1440) {
      const today = new Date(); today.setHours(0, 0, 0, 0);
      const days = Math.round((new Date(at.getFullYear(), at.getMonth(), at.getDate()) - today) / 86400000);
      return days === 1 ? 'tomorrow' : days < 7 ? 'on ' + at.toLocaleDateString(undefined, { weekday: 'long' })
        : 'on ' + at.toLocaleDateString(undefined, { weekday: 'short', month: 'short', day: 'numeric' });
    }
    const d = Math.floor(mins / 1440); mins -= d * 1440;
    const h = Math.floor(mins / 60); mins -= h * 60;
    return 'in ' + [d && `${d} d`, h && `${h} h`, (!d && mins) && `${mins} min`].filter(Boolean).join(' ');
  }

  async function load() {
    try { alarms = (await kiln.alarms.list()) || []; } catch (e) {
      alarms = [];
      $('list').replaceChildren(el('div', 'o-empty', String(e.message || e)));
      return;
    }
    render();
    glance();
  }

  const soonest = () => alarms.filter((a) => a.enabled && a.next).sort((a, b) => (a.next < b.next ? -1 : 1))[0];

  function render() {
    const s = soonest();
    $('next').textContent = s ? (onCard ? `Next ${until(s.next)}` + (alarms.length > 2 ? ` · ${alarms.length} alarms` : '') : `Next: ${s.nextSpoken}, ${until(s.next)}`) : (alarms.length ? 'All alarms are off' : '');
    // Home's card (#110): the next few alarms and a small "New alarm" that opens the full view.
    if (onCard && !$('cardNew')) {
      const b = el('button', 'o-btn small quiet new', '+ New'); b.id = 'cardNew'; b.onclick = () => kiln.expand('new');
      document.querySelector('.head').append(b);
    }
    // The usual starts, one tap each (#121); anything else is "+ New".
    const QUICK = [['7:00 on weekdays', '07:00', ['mon', 'tue', 'wed', 'thu', 'fri']], ['8:30 at weekends', '08:30', ['sat', 'sun']]];
    const quick = ([label, time, days]) => {
      const b = el('button', 'o-chip quick', label);
      b.onclick = async () => { b.disabled = true; try { await kiln.alarms.set({ time, days, label: '' }); } catch (e) { b.disabled = false; } load(); };
      return b;
    };
    if (!alarms.length) {
      if (!onCard) { $('list').replaceChildren(el('div', 'o-faint', 'No alarms. Tap + or ask Origami, "wake me at 7 on weekdays".')); return; }
      const row = el('div', 'o-row quick-row');
      row.append(...QUICK.map(quick));
      $('list').replaceChildren(el('div', 'o-faint', 'No alarms yet.'), row);
      return;
    }
    const shown = onCard ? [...alarms].sort((a, b) => (b.enabled - a.enabled) || ((a.next || '~') < (b.next || '~') ? -1 : 1)).slice(0, 2) : alarms;
    $('list').replaceChildren(...shown.map((a) => {
      const card = el('div', 'o-card tap alarm' + (a.enabled ? '' : ' off'));
      const what = el('div', 'what o-grow');
      const [t, ap] = face(a.time);
      const big = el('div', 't', t); if (ap) big.append(el('small', '', ap));
      what.append(big, el('div', 'd', [a.label, a.snoozed ? 'Snoozed' : a.repeat].filter(Boolean).join(' · ')));
      const sw = el('input', 'o-switch'); sw.type = 'checkbox'; sw.checked = a.enabled;
      sw.setAttribute('aria-label', `${a.enabled ? 'Turn off' : 'Turn on'} the ${t} ${ap} alarm`);
      sw.onclick = async (e) => {
        e.stopPropagation();
        try { await kiln.alarms.change({ id: a.id, enabled: sw.checked }); } catch (err) { sw.checked = !sw.checked; }
        load();
      };
      card.append(what, sw);
      card.onclick = () => (onCard ? kiln.expand('alarm-' + a.id) : openSheet(a));
      return card;
    }));
    // A card with one alarm has room: the usual start it doesn't have yet, in one tap (#136).
    if (onCard && alarms.length === 1) {
      const missing = QUICK.filter(([, time]) => !alarms.some((x) => x.time === time));
      if (missing.length) {
        const row = el('div', 'o-row quick-row');
        row.append(...missing.slice(0, 1).map(([label, time, days]) => quick(['+ ' + label, time, days])));
        $('list').append(row);
      }
    }
  }

  // Home's glance and the lock screen: when the next alarm rings.
  function glance() {
    const s = soonest();
    try {
      if (!s) { kiln.glance({ value: 'Off', text: alarms.length ? 'All alarms are off' : 'No alarms', quiet: true }); return; }
      const [t, ap] = face(s.time);
      kiln.glance({ value: `${t}${ap ? ' ' + ap : ''}`, text: [s.label || 'Next alarm', until(s.next).replace(/^on /, '')].join(' · ').slice(0, 48) });
    } catch (e) { /* a glance is optional */ }
  }

  // ---- The alarm sheet ----
  function renderDays() {
    $('fDays').replaceChildren(...DAYS.map(([d, letter]) => {
      const b = el('button', 'o-chip', letter); b.type = 'button';
      b.setAttribute('aria-pressed', String(days.has(d)));
      b.setAttribute('aria-label', d);
      b.onclick = () => { if (days.has(d)) days.delete(d); else days.add(d); renderDays(); };
      return b;
    }));
  }

  function openSheet(a) {
    editing = a || null;
    $('sheetTitle').textContent = a ? 'Alarm' : 'New alarm';
    $('fTime').value = a ? a.time : '07:00';
    days = new Set(a ? a.days : []);
    $('fLabel').value = a ? a.label : '';
    $('fDelete').hidden = !a;
    $('fError').textContent = '';
    renderDays();
    $('shade').hidden = false;
  }
  const close = () => { $('shade').hidden = true; editing = null; };

  async function save(ev) {
    ev.preventDefault();
    const time = $('fTime').value;
    if (!time) { $('fError').textContent = 'Pick a time.'; return; }
    const fields = { time, days: [...days], label: $('fLabel').value.trim() };
    try {
      if (editing) await kiln.alarms.change(Object.assign({ id: editing.id, enabled: true }, fields));
      else await kiln.alarms.set(fields);
      close(); load();
    } catch (e) { $('fError').textContent = String(e.message || e); }
  }

  $('sheet').onsubmit = save;
  $('fCancel').onclick = close;
  $('shade').onclick = (e) => { if (e.target === $('shade')) close(); };
  $('fDelete').onclick = async () => {
    if (!editing) return;
    try { await kiln.alarms.remove(editing.id); close(); load(); } catch (e) { $('fError').textContent = String(e.message || e); }
  };
  $('add').onclick = () => openSheet(null);
  document.addEventListener('visibilitychange', () => { if (!document.hidden) load(); });
  setInterval(load, 30000);

  // Opened from Home's card: #new adds one, #alarm-<id> opens that alarm.
  async function fromHash() {
    const h = location.hash.slice(1);
    if (!h || onCard) return;
    history.replaceState(null, '', location.pathname + location.search);
    if (h === 'new') openSheet(null);
    else if (h.startsWith('alarm-')) { await load(); const a = alarms.find((x) => String(x.id) === h.slice(6)); if (a) openSheet(a); }
  }

  window.kilnSelfTest = async () => {
    await load();
    if (!$('list').children.length) throw new Error('the alarm list is empty');
  };
  load().then(fromHash);
})();

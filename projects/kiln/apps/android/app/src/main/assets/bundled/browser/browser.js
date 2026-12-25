// Origami's Browser (#147): the person's way into the browser the agent uses. The browser itself is
// Origami's own screen; this is where you search, go to an address, and see, switch and close the
// tabs you and the agent share.
(() => {
  const onCard = document.documentElement.dataset.surface === 'card';
  const $ = (id) => document.getElementById(id);
  const el = (tag, cls, text) => { const e = document.createElement(tag); if (cls) e.className = cls; if (text != null) e.textContent = text; return e; };
  let tabs = [];
  let shown = '';

  async function load() {
    try { tabs = await kiln.browser.tabs(); } catch (e) {
      $('tabs').replaceChildren(el('div', 'o-empty', String(e.message || e)));
      return;
    }
    const key = JSON.stringify(tabs);
    if (key === shown) return;
    shown = key;
    render();
    glance();
  }

  function render() {
    const list = onCard ? tabs.slice().sort((a, b) => (b.current ? 1 : 0) - (a.current ? 1 : 0)).slice(0, 3) : tabs;
    $('tabsLabel').textContent = tabs.length ? `${tabs.length} tab${tabs.length === 1 ? '' : 's'}` : 'Tabs';
    if (!tabs.length) {
      $('tabs').replaceChildren(el('div', 'o-empty', 'No tabs open. Search or type an address above.'));
      return;
    }
    $('tabs').replaceChildren(...list.map((t) => {
      const row = el('div', 'o-item tab' + (t.current ? ' current' : ''));
      row.append(el('div', 'dot', (t.host || '?').charAt(0)));
      const what = el('div', 'what');
      what.append(el('div', null, t.title || t.host || t.url), el('div', 'host', t.host + (t.current ? ' · current' : '')));
      row.append(what);
      row.onclick = () => kiln.browser.show({ tab: t.tab }).catch(() => load());
      if (!onCard) {
        const x = el('button', 'o-btn quiet x', '×');
        x.type = 'button'; x.setAttribute('aria-label', `Close ${t.title || t.host}`);
        x.onclick = async (ev) => { ev.stopPropagation(); try { await kiln.browser.close(t.tab); } finally { load(); } };
        row.append(x);
      }
      return row;
    }));
  }

  function glance() {
    try {
      if (!tabs.length) { kiln.glance({ value: 'No tabs', text: 'Search or go to an address', quiet: true }); return; }
      const cur = tabs.find((t) => t.current) || tabs[tabs.length - 1];
      kiln.glance({
        value: `${tabs.length} tab${tabs.length === 1 ? '' : 's'}`,
        text: (cur.title || cur.host).slice(0, 48),
        rows: tabs.filter((t) => t !== cur).slice(0, 3).map((t) => (t.title || t.host).slice(0, 48)),
        quiet: true,
      });
    } catch (e) { /* glance is a nicety */ }
  }

  $('go').onsubmit = async (ev) => {
    ev.preventDefault();
    const w = $('where').value.trim();
    if (!w) return;
    $('goBtn').disabled = true;
    try { await kiln.browser.show({ url: w, newTab: true }); $('where').value = ''; } catch (e) {
      $('where').setCustomValidity(String(e.message || e)); $('where').reportValidity(); $('where').setCustomValidity('');
    } finally { $('goBtn').disabled = false; load(); }
  };
  $('openBrowser').onclick = () => kiln.browser.show({}).finally(load);

  // The agent opens and closes tabs too: look again whenever this view comes back, and now and then while it shows.
  document.addEventListener('visibilitychange', () => { if (!document.hidden) load(); });
  window.addEventListener('focus', load);
  setInterval(() => { if (!document.hidden) load(); }, 4000);
  load();
})();

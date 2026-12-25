// Origami's browser (decision #100): what the agent sees of a page, and how it acts on it. Injected by
// browser/Browser.kt; every function returns JSON. Interactive elements get a ref (data-origami-ref)
// that the agent names to click or type. Nothing here leaves the page.
(() => {
  if (window.__origami) return;
  const SENSITIVE = /pass|card|cvv|cvc|cc-|iban|routing|account.?num|ssn|social|security.?code|otp|one.?time|2fa|pin\b/i;
  const SEL = 'a[href],button,input:not([type=hidden]),select,textarea,summary,[role=button],[role=link],[role=checkbox],' +
    '[role=radio],[role=tab],[role=menuitem],[role=option],[role=switch],[role=combobox],[contenteditable=""],[contenteditable=true]';
  const clean = (s, n) => (s || '').replace(/\s+/g, ' ').trim().slice(0, n);
  const visible = (e) => {
    const r = e.getBoundingClientRect();
    if (r.width < 2 || r.height < 2) return false;
    const st = getComputedStyle(e);
    return st.visibility !== 'hidden' && st.display !== 'none' && +st.opacity !== 0;
  };
  const sensitive = (e) => {
    if (!/^(INPUT|TEXTAREA|SELECT)$/.test(e.tagName) && !e.isContentEditable) return false;
    const t = (e.getAttribute('type') || '').toLowerCase();
    if (t === 'password') return true;
    const ac = (e.getAttribute('autocomplete') || '').toLowerCase();
    if (/cc-|password|one-time-code/.test(ac)) return true;
    return SENSITIVE.test([e.name, e.id, e.getAttribute('aria-label'), e.placeholder].filter(Boolean).join(' '));
  };
  // A form that signs in or pays: sending it is the person's to do.
  const guardedForm = (f) => !!f && [...f.querySelectorAll('input,select,textarea')].some(sensitive);
  const label = (e) => {
    const aria = e.getAttribute('aria-label') || e.getAttribute('title');
    if (aria) return aria;
    if (e.id) { const l = document.querySelector(`label[for="${CSS.escape(e.id)}"]`); if (l) return l.innerText; }
    if (e.closest('label')) return e.closest('label').innerText;
    if (e.tagName === 'INPUT' && /^(submit|button|reset)$/i.test(e.type)) return e.value || e.name || e.type;
    if (e.tagName === 'INPUT' || e.tagName === 'TEXTAREA') return e.placeholder || e.name || '';
    if (e.tagName === 'IMG') return e.alt;
    return e.innerText || e.value || (e.querySelector('img[alt]') || {}).alt || '';
  };
  const role = (e) => {
    const r = e.getAttribute('role'); if (r) return r;
    const t = e.tagName.toLowerCase();
    if (t === 'a') return 'link';
    if (t === 'input') { const ty = (e.getAttribute('type') || 'text').toLowerCase(); return ty === 'submit' || ty === 'button' ? 'button' : ty; }
    if (t === 'select') return 'select';
    if (t === 'textarea') return 'textbox';
    if (e.isContentEditable) return 'textbox';
    return t;
  };
  const byRef = (ref) => {
    const e = document.querySelector(`[data-origami-ref="${ref}"]`);
    if (!e) throw new Error(`no element ${ref} on the page now: read it again`);
    return e;
  };

  function read(maxText) {
    document.querySelectorAll('[data-origami-ref]').forEach((e) => e.removeAttribute('data-origami-ref'));
    const elements = [];
    let n = 0;
    for (const e of document.querySelectorAll(SEL)) {
      if (elements.length >= 250) break;
      if (!visible(e)) continue;
      const ref = `e${++n}`;
      e.setAttribute('data-origami-ref', ref);
      const r = e.getBoundingClientRect();
      const item = { ref, role: role(e), name: clean(label(e), 80) };
      if (e.tagName === 'A') item.href = e.href.slice(0, 200);
      if ('value' in e && e.tagName !== 'BUTTON' && e.type !== 'submit') item.value = sensitive(e) ? (e.value ? '••••' : '') : clean(String(e.value), 80);
      if (e.type === 'checkbox' || e.type === 'radio') item.checked = e.checked;
      if (e.tagName === 'SELECT') item.options = [...e.options].slice(0, 20).map((o) => clean(o.text, 40));
      if (sensitive(e)) item.sensitive = true;
      if (e.disabled) item.disabled = true;
      if (r.bottom < 0 || r.top > innerHeight) item.offscreen = true;
      elements.push(item);
    }
    const main = document.querySelector('main, article, [role=main]') || document.body;
    const text = clean(main ? main.innerText : '', maxText || 12000);
    return {
      url: location.href, title: document.title, text,
      scroll: { y: Math.round(scrollY), height: Math.round(document.documentElement.scrollHeight), view: innerHeight },
      elements,
    };
  }

  function click(ref) {
    const e = byRef(ref);
    const submits = e.type === 'submit' || (e.tagName === 'BUTTON' && (e.getAttribute('type') || 'submit') === 'submit' && e.form);
    if (submits && guardedForm(e.form)) throw new Error('GUARDED: this sends a sign-in or payment form');
    e.scrollIntoView({ block: 'center' });
    e.focus && e.focus();
    e.click();
    return { clicked: ref, name: clean(label(e), 80) };
  }

  function type(ref, text, submit) {
    const e = byRef(ref);
    if (sensitive(e)) throw new Error('GUARDED: a password, card or code field');
    e.scrollIntoView({ block: 'center' });
    e.focus();
    if (e.isContentEditable) {
      document.execCommand('selectAll', false, null);
      document.execCommand('insertText', false, text);
    } else if (e.tagName === 'SELECT') {
      const o = [...e.options].find((o) => o.text.trim().toLowerCase() === text.trim().toLowerCase() || o.value === text);
      if (!o) throw new Error(`no option "${text}"`);
      e.value = o.value;
    } else {
      // The native setter, so pages built with React and the like see the change.
      const proto = e.tagName === 'TEXTAREA' ? HTMLTextAreaElement.prototype : HTMLInputElement.prototype;
      Object.getOwnPropertyDescriptor(proto, 'value').set.call(e, text);
    }
    e.dispatchEvent(new Event('input', { bubbles: true }));
    e.dispatchEvent(new Event('change', { bubbles: true }));
    if (submit) {
      if (guardedForm(e.form)) throw new Error('GUARDED: this sends a sign-in or payment form');
      const opts = { key: 'Enter', code: 'Enter', keyCode: 13, which: 13, bubbles: true };
      // The page's own Enter handling first; a plain form is sent only if nothing took the key.
      const free = e.dispatchEvent(new KeyboardEvent('keydown', opts));
      e.dispatchEvent(new KeyboardEvent('keypress', opts));
      e.dispatchEvent(new KeyboardEvent('keyup', opts));
      if (free && e.form) { e.form.requestSubmit ? e.form.requestSubmit() : e.form.submit(); }
    }
    return { typed: ref, submitted: !!submit };
  }

  function scroll(dir) {
    const h = innerHeight * 0.85;
    if (dir === 'top') scrollTo(0, 0);
    else if (dir === 'bottom') scrollTo(0, document.documentElement.scrollHeight);
    else scrollBy(0, dir === 'up' ? -h : h);
    return { y: Math.round(scrollY), height: Math.round(document.documentElement.scrollHeight) };
  }

  const wrap = (f) => (...a) => { try { return JSON.stringify({ ok: f(...a) }); } catch (err) { return JSON.stringify({ error: String(err.message || err) }); } };
  window.__origami = { read: wrap(read), click: wrap(click), type: wrap(type), scroll: wrap(scroll) };
})();

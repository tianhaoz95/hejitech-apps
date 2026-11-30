// The MCP Apps view (ui://folio/viewer.html) hosts render for show_artifact: a header with the
// artifact's title, version/suggestion switcher, viewport toggle, fullscreen toggle, inline
// suggestion review, and a quick-comment bar, plus the artifact itself in a sandboxed frame loaded
// from Folio's render URL. It speaks the host's postMessage JSON-RPC (ui/initialize ->
// tool-input/tool-result notifications and tools/call) by hand; no SDK, no network access of its
// own beyond that frame.
export const VIEWER_HTML = `<!doctype html>
<html lang="en">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>Folio</title>
<style>
  :root { --bg: #ffffff; --surface: #f7f6f2; --fg: #1d1d1b; --muted: #6b6b66; --line: #e6e4de; --accent: #1e2a78; --ok: #1b7f46; --danger: #b42318; color-scheme: light; }
  :root[data-theme="dark"] { --bg: #171716; --surface: #222220; --fg: #ecebe6; --muted: #a3a29b; --line: #34332f; --accent: #8f9bff; --ok: #5cd68d; --danger: #ff7b72; color-scheme: dark; }
  * { box-sizing: border-box; }
  html, body { margin: 0; background: var(--bg); color: var(--fg); font: 13px/1.4 ui-sans-serif, system-ui, -apple-system, "Segoe UI", sans-serif; }
  header { display: flex; align-items: center; gap: 8px; padding: 8px 12px; border-bottom: 1px solid var(--line); min-height: 42px; flex-wrap: wrap; }
  .mark { width: 18px; height: 18px; flex: none; display: block; }
  .title { font-weight: 600; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; max-width: 240px; }
  .meta { color: var(--muted); white-space: nowrap; overflow: hidden; text-overflow: ellipsis; flex: 1; min-width: 80px; }
  .controls { display: flex; align-items: center; gap: 6px; flex-wrap: wrap; }
  button, select, input { font: inherit; color: var(--fg); background: var(--bg); border: 1px solid var(--line); border-radius: 6px; padding: 4px 8px; }
  button { cursor: pointer; white-space: nowrap; }
  button:hover:not(:disabled) { border-color: var(--accent); color: var(--accent); }
  button:disabled { opacity: 0.5; cursor: default; }
  button.primary { background: var(--accent); color: #fff; border-color: var(--accent); }
  button.primary:hover:not(:disabled) { opacity: 0.9; color: #fff; }
  button.ok { color: var(--ok); border-color: var(--ok); }
  button.danger { color: var(--danger); border-color: var(--danger); }
  button[aria-pressed="true"] { background: var(--surface); border-color: var(--accent); color: var(--accent); }
  select { max-width: 190px; }
  .review-bar { display: flex; align-items: center; gap: 8px; padding: 6px 12px; background: var(--surface); border-bottom: 1px solid var(--line); font-size: 12px; }
  .review-bar[hidden], .comment-bar[hidden] { display: none; }
  .review-bar .grow { flex: 1; color: var(--muted); overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
  .stage { background: var(--surface); display: flex; justify-content: center; }
  iframe { display: block; width: 100%; height: 520px; border: 0; background: #fff; transition: width 150ms ease; }
  .stage[data-size="phone"] iframe { width: 390px; max-width: 100%; border-left: 1px solid var(--line); border-right: 1px solid var(--line); }
  .comment-bar { display: flex; align-items: center; gap: 8px; padding: 8px 12px; border-top: 1px solid var(--line); background: var(--surface); }
  .comment-bar input { flex: 1; min-width: 0; }
  .status { font-size: 12px; color: var(--muted); padding: 4px 12px; border-top: 1px solid var(--line); }
  .status[hidden] { display: none; }
  .empty { padding: 28px 16px; color: var(--muted); text-align: center; width: 100%; }
</style>
</head>
<body>
<header>
  <svg class="mark" viewBox="0 0 64 64" aria-hidden="true"><rect width="64" height="64" rx="14" fill="#f2ede4"/><rect x="17.5" y="13.5" width="11" height="37" rx="1.5" fill="#1e2a78"/><path d="M28.5 29.5v-16a16 16 0 0 1 16 16z" fill="#f25c3b"/><circle cx="35.5" cy="40" r="5.75" fill="#f2b630"/></svg>
  <div class="title" id="title">Folio</div>
  <div class="meta" id="meta"></div>
  <div class="controls">
    <select id="picker" hidden aria-label="Version or suggestion"></select>
    <button id="phone" type="button" aria-pressed="false" title="Toggle phone width" hidden>Phone</button>
    <button id="comment-toggle" type="button" aria-pressed="false" hidden>Comment</button>
    <button id="fullscreen" type="button" hidden>Expand</button>
    <button id="open" type="button" hidden>Open in Folio</button>
  </div>
</header>
<div class="review-bar" id="review-bar" hidden>
  <span class="grow" id="review-label"></span>
  <button id="accept" type="button" class="ok">Accept</button>
  <button id="reject" type="button" class="danger">Reject</button>
</div>
<div class="stage" id="body" data-size="desktop"><div class="empty">Loading artifact…</div></div>
<form class="comment-bar" id="comment-bar" hidden>
  <input id="comment-input" type="text" placeholder="Leave a comment for your agents…" maxlength="2000" required>
  <button id="comment-send" type="submit" class="primary">Send</button>
</form>
<div class="status" id="status" hidden></div>
<script>
(() => {
  let nextId = 1;
  const pending = new Map();
  let state = { slug: null, role: "viewer", head: 1, showing: null, suggestions: [], comments: 0, viewUrl: null, displayMode: "inline", canFullscreen: false };
  const send = (msg) => window.parent.postMessage(msg, "*");
  const request = (method, params) => new Promise((resolve, reject) => {
    const id = nextId++;
    pending.set(id, { resolve, reject });
    send({ jsonrpc: "2.0", id, method, params });
  });
  const notify = (method, params) => send({ jsonrpc: "2.0", method, ...(params ? { params } : {}) });

  const $ = (id) => document.getElementById(id);
  let frame = null;
  let statusTimer = 0;

  function flash(msg) {
    const el = $("status");
    el.textContent = msg;
    el.hidden = !msg;
    clearTimeout(statusTimer);
    if (msg) statusTimer = setTimeout(() => { el.hidden = true; reportSize(); }, 3500);
    reportSize();
  }

  function applyTheme(ctx) {
    if (!ctx) return;
    if (ctx.theme) document.documentElement.dataset.theme = ctx.theme === "dark" ? "dark" : "light";
    if (ctx.displayMode) {
      state.displayMode = ctx.displayMode;
      $("fullscreen").textContent = state.displayMode === "fullscreen" ? "Exit" : "Expand";
    }
    if (Array.isArray(ctx.availableDisplayModes)) {
      state.canFullscreen = ctx.availableDisplayModes.includes("fullscreen");
      $("fullscreen").hidden = !state.canFullscreen || !state.slug;
    }
    const h = ctx.containerDimensions && (ctx.containerDimensions.maxHeight || ctx.containerDimensions.height);
    if (h && frame) frame.style.height = Math.max(320, Math.min(900, h - 84)) + "px";
  }

  function drawPicker() {
    const picker = $("picker");
    if (!state.slug || (!state.suggestions.length && state.head <= 1)) {
      picker.hidden = true;
      return;
    }
    picker.innerHTML = "";
    const headOpt = document.createElement("option");
    headOpt.value = "v:" + state.head;
    headOpt.textContent = "v" + state.head + " (latest)";
    picker.append(headOpt);
    for (const s of state.suggestions) {
      const o = document.createElement("option");
      o.value = "s:" + s.number;
      o.textContent = "Suggestion #" + s.number + ": " + s.title;
      picker.append(o);
    }
    if (state.showing && state.showing.suggestion) {
      picker.value = "s:" + state.showing.suggestion;
    } else if (state.showing && state.showing.version && state.showing.version !== state.head) {
      const oldOpt = document.createElement("option");
      oldOpt.value = "v:" + state.showing.version;
      oldOpt.textContent = "v" + state.showing.version;
      picker.append(oldOpt);
      picker.value = oldOpt.value;
    } else {
      picker.value = "v:" + state.head;
    }
    picker.hidden = false;
  }

  function drawReviewBar() {
    const bar = $("review-bar");
    const sugNum = state.showing && state.showing.suggestion;
    const canReview = state.role === "owner" || state.role === "editor";
    if (!sugNum || !canReview) {
      bar.hidden = true;
      return;
    }
    const s = state.suggestions.find((x) => x.number === sugNum);
    $("review-label").textContent = s ? "Suggestion #" + sugNum + " by " + s.agent + " — " + s.title : "Previewing suggestion #" + sugNum;
    bar.hidden = false;
  }

  function show(result) {
    const s = (result && result.structuredContent) || {};
    const body = $("body");
    if (result && result.isError) {
      body.innerHTML = "";
      const p = document.createElement("div");
      p.className = "empty";
      p.textContent = s.message || "Folio couldn't open this artifact.";
      body.append(p);
      return;
    }
    const a = s.artifact || {};
    state.slug = a.slug || state.slug;
    state.role = s.your_role || state.role;
    state.head = a.head_version || state.head;
    state.showing = s.showing || {};
    if (Array.isArray(s.open_suggestions)) state.suggestions = s.open_suggestions;
    if (typeof s.unresolved_comments === "number") state.comments = s.unresolved_comments;
    state.viewUrl = s.view_url || a.url || state.viewUrl;

    $("title").textContent = a.title || "Untitled";
    $("meta").textContent = state.showing.suggestion
      ? "Suggestion #" + state.showing.suggestion + " (preview)"
      : "v" + (state.showing.version || state.head || "?") + (state.showing.agent ? " · " + state.showing.agent : "") + (state.showing.message ? " · " + state.showing.message : "");
    $("open").hidden = !state.viewUrl;
    $("phone").hidden = !state.slug;
    $("comment-toggle").hidden = !state.slug;
    $("comment-toggle").textContent = state.comments > 0 ? "Comment (" + state.comments + ")" : "Comment";
    $("fullscreen").hidden = !state.canFullscreen || !state.slug;
    drawPicker();
    drawReviewBar();

    if (!s.render_url) return;
    frame = document.createElement("iframe");
    frame.setAttribute("sandbox", "allow-scripts allow-forms allow-popups allow-popups-to-escape-sandbox allow-modals allow-downloads");
    frame.setAttribute("referrerpolicy", "no-referrer");
    frame.setAttribute("title", a.title || "Artifact");
    frame.src = s.render_url;
    body.replaceChildren(frame);
    reportSize();
  }

  function reportSize() {
    notify("ui/notifications/size-changed", { width: document.documentElement.scrollWidth, height: document.documentElement.scrollHeight });
  }

  async function callServerTool(name, args) {
    return await request("tools/call", { name, arguments: args });
  }

  $("picker").addEventListener("change", async (e) => {
    const val = e.target.value;
    if (!state.slug || !val) return;
    const [kind, num] = val.split(":");
    const args = kind === "s" ? { artifact: state.slug, suggestion: Number(num) } : { artifact: state.slug, version: Number(num) };
    flash("Loading…");
    try {
      const res = await callServerTool("show_artifact", args);
      show(res);
      flash("");
    } catch {
      flash("Host doesn't support inline switching — use Open in Folio.");
    }
  });

  async function doReview(decision) {
    const sugNum = state.showing && state.showing.suggestion;
    if (!state.slug || !sugNum) return;
    $("accept").disabled = true;
    $("reject").disabled = true;
    flash(decision === "accept" ? "Accepting suggestion #" + sugNum + "…" : "Rejecting suggestion #" + sugNum + "…");
    try {
      await callServerTool("review_suggestion", { artifact: state.slug, suggestion: sugNum, decision });
      const res = await callServerTool("show_artifact", { artifact: state.slug });
      show(res);
      flash(decision === "accept" ? "Accepted suggestion #" + sugNum : "Rejected suggestion #" + sugNum);
    } catch (err) {
      flash((err && err.message) || "Couldn't review inline — use Open in Folio.");
    } finally {
      $("accept").disabled = false;
      $("reject").disabled = false;
    }
  }
  $("accept").addEventListener("click", () => void doReview("accept"));
  $("reject").addEventListener("click", () => void doReview("reject"));

  $("phone").addEventListener("click", () => {
    const body = $("body");
    const isPhone = body.dataset.size === "phone";
    body.dataset.size = isPhone ? "desktop" : "phone";
    $("phone").setAttribute("aria-pressed", String(!isPhone));
  });

  $("comment-toggle").addEventListener("click", () => {
    const bar = $("comment-bar");
    bar.hidden = !bar.hidden;
    $("comment-toggle").setAttribute("aria-pressed", String(!bar.hidden));
    if (!bar.hidden) $("comment-input").focus();
    reportSize();
  });

  $("comment-bar").addEventListener("submit", async (e) => {
    e.preventDefault();
    const input = $("comment-input");
    const text = input.value.trim();
    if (!text || !state.slug) return;
    $("comment-send").disabled = true;
    try {
      const args = { artifact: state.slug, body: text };
      if (state.showing && state.showing.suggestion) args.suggestion = state.showing.suggestion;
      else if (state.showing && state.showing.version) args.version = state.showing.version;
      await callServerTool("comment", args);
      input.value = "";
      state.comments += 1;
      $("comment-toggle").textContent = "Comment (" + state.comments + ")";
      flash("Comment posted.");
    } catch {
      flash("Host doesn't support inline commenting — use Open in Folio.");
    } finally {
      $("comment-send").disabled = false;
    }
  });

  $("fullscreen").addEventListener("click", () => {
    const next = state.displayMode === "fullscreen" ? "inline" : "fullscreen";
    request("ui/request-display-mode", { mode: next }).catch(() => {});
  });

  $("open").addEventListener("click", () => {
    if (!state.viewUrl) return;
    request("ui/open-link", { url: state.viewUrl }).catch(() => window.open(state.viewUrl, "_blank", "noopener"));
  });

  window.addEventListener("message", (ev) => {
    if (ev.source !== window.parent) return;
    const m = ev.data;
    if (!m || m.jsonrpc !== "2.0") return;
    if (m.id !== undefined && pending.has(m.id) && (m.result !== undefined || m.error !== undefined)) {
      const p = pending.get(m.id);
      pending.delete(m.id);
      m.error ? p.reject(m.error) : p.resolve(m.result);
      return;
    }
    switch (m.method) {
      case "ui/notifications/tool-result": show(m.params); break;
      case "ui/notifications/host-context-changed": applyTheme(m.params); break;
      case "ui/notifications/tool-cancelled": $("body").innerHTML = '<div class="empty">Cancelled.</div>'; break;
      case "ui/resource-teardown": send({ jsonrpc: "2.0", id: m.id, result: {} }); break;
      case "ping": if (m.id !== undefined) send({ jsonrpc: "2.0", id: m.id, result: {} }); break;
    }
  });

  new ResizeObserver(() => reportSize()).observe(document.body);

  request("ui/initialize", {
    protocolVersion: "2026-01-26",
    appInfo: { name: "folio-viewer", version: "0.2.0" },
    appCapabilities: { availableDisplayModes: ["inline", "fullscreen"] },
  }).then((r) => {
    applyTheme(r && r.hostContext);
    notify("ui/notifications/initialized");
  }).catch(() => notify("ui/notifications/initialized"));
})();
</script>
</body>
</html>`;

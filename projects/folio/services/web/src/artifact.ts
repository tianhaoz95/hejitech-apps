// The artifact workspace (/a/<slug>, /a/<slug>/v/<n>, /a/<slug>/s/<n>): the live artifact in a
// sandboxed frame, and beside it activity, suggestions, comments, files and history. Polls the
// activity feed so changes other agents make show up while you watch.
import { agentBadge, agentHue, api, ApiError, copyText, currentSession, download, el, signInView, spinner, timeAgo, toast } from "./common.ts";
import { diffView, type FileDiff } from "./diffview.ts";
import { POLL_MS, pollDelay } from "./poll.ts";
import { filesToEntries } from "./upload.ts";

const root = document.getElementById("app")!;
const m = location.pathname.match(/^\/a\/([^/]+)(?:\/(v|s)\/(\d+))?/);
const slug = m?.[1] ?? "";

type Role = "owner" | "editor" | "viewer";
interface FileInfo {
  path: string;
  type: string;
  size: number;
  text: boolean;
}
interface Data {
  artifact: { id: string; slug: string; title: string; description: string; visibility: "private" | "link"; tags?: string[]; max_versions?: number | null; head_version: number; forked_from: string | null; created_at: string; updated_at: string };
  role: Role;
  signed_in: boolean;
  head: { number: number; message: string; agent: string; model: string | null; kind: string; created_at: string };
  files: FileInfo[];
  open_suggestions: number;
  unresolved_comments: number;
  mcp_url: string;
}
interface Version {
  number: number;
  parent: number | null;
  message: string;
  agent: string;
  model: string | null;
  via: string;
  kind: string;
  restored_from: number | null;
  suggestion?: number | null;
  created_at: string;
  files: number;
}
interface Suggestion {
  number: number;
  base_version: number;
  title: string;
  rationale: string;
  status: "open" | "accepted" | "rejected" | "withdrawn";
  agent: string;
  model: string | null;
  resolved_agent: string | null;
  resolution_note: string | null;
  result_version: number | null;
  created_at: string;
  resolved_at: string | null;
  summary?: string;
}
interface Comment {
  id: string;
  body: string;
  agent: string;
  model: string | null;
  version: number | null;
  path: string | null;
  anchor: { selector?: string; text?: string; line?: number; end_line?: number } | null;
  reply_to: string | null;
  resolved: boolean;
  created_at: string;
  suggestion?: number;
  mine: boolean;
}
interface Ev {
  id: number;
  kind: string;
  version: number | null;
  suggestion_number: number | null;
  agent: string;
  summary: string;
  created_at: string;
}

type Showing = { kind: "version"; n: number } | { kind: "suggestion"; n: number };
type Tab = "activity" | "suggestions" | "comments" | "files" | "history";

const SIDE_HIDDEN_KEY = "folio-side-hidden";
function loadSideHidden(): boolean {
  try {
    return localStorage.getItem(SIDE_HIDDEN_KEY) === "1";
  } catch {
    return false;
  }
}

const state = {
  data: null as Data | null,
  showing: (m?.[2] === "s" ? { kind: "suggestion", n: Number(m[3]) } : m?.[2] === "v" ? { kind: "version", n: Number(m[3]) } : null) as Showing | null,
  tab: (m?.[2] === "s" ? "suggestions" : m?.[2] === "v" ? "history" : "activity") as Tab,
  lastEvent: 0,
  openSuggestion: m?.[2] === "s" ? Number(m[3]) : (null as number | null),
  openVersion: m?.[2] === "v" ? Number(m[3]) : (null as number | null),
  openFile: null as string | null,
  editing: false,
  size: "desktop" as "desktop" | "tablet" | "phone",
  showResolved: false,
  sideHidden: loadSideHidden(),
  /** Side-by-side comparison target (null = single view). */
  compare: null as Showing | null,
  /** A part of the preview picked to comment on, waiting in the Comments tab's composer. */
  pendingAnchor: null as Anchor | null,
};

type Anchor = { text: string; selector?: string; path?: string };

const DATA_FILE = ".folio/data.json";

const canEdit = () => state.data?.role === "owner" || state.data?.role === "editor";
const isOwner = () => state.data?.role === "owner";
const signedIn = () => !!state.data?.signed_in;
const base = () => `/api/artifacts/${encodeURIComponent(slug)}`;
const showingHead = () => !state.showing || (state.showing.kind === "version" && state.showing.n === state.data?.artifact.head_version);

// ---------------------------------------------------------------- layout nodes

const titleEl = el("div", { class: "ws-title" });
const badges = el("div", { class: "row tight" });
const actions = el("div", { class: "row tight" });
const stageInfo = el("div", { class: "row tight", style: "min-width: 0; flex: 1" });
const frame = el("iframe", {
  class: "ws-frame",
  title: "Artifact",
  sandbox: "allow-scripts allow-forms allow-popups allow-popups-to-escape-sandbox allow-modals allow-downloads",
  referrerpolicy: "no-referrer",
});
const compareFrame = el("iframe", {
  class: "ws-frame",
  title: "Comparison",
  sandbox: "allow-scripts allow-forms allow-popups allow-popups-to-escape-sandbox allow-modals allow-downloads",
  referrerpolicy: "no-referrer",
});
const compareHead = el("div", { class: "ws-pane-head" });
const mainHead = el("div", { class: "ws-pane-head", hidden: true });
const comparePane = el("div", { class: "ws-pane", hidden: true }, compareHead, compareFrame);
const mainPane = el("div", { class: "ws-pane", style: "flex: 1; min-width: 0; min-height: 0; align-items: center;" }, mainHead, frame);
// Commenting on a selection: the framed page runs worker/select-helper.ts, which posts what's
// selected; a bar over the preview offers to comment on it.
const selBar = el("div", { class: "ws-selbar", hidden: true });
const frameWrap = el("div", { class: "ws-frame-wrap", "data-size": "desktop" }, comparePane, mainPane, selBar);
let frameSel: Anchor | null = null;
let framePath = "";
let pendingFind: { text: string; selector: string } | null = null;

window.addEventListener("message", (e) => {
  if (e.source !== frame.contentWindow) return;
  const d = e.data as { folio?: boolean; kind?: string; text?: unknown; selector?: unknown; path?: unknown; ok?: unknown } | null;
  if (!d || d.folio !== true) return;
  if (typeof d.path === "string") framePath = d.path;
  if (d.kind === "ready" && pendingFind) {
    frame.contentWindow?.postMessage({ folio: "find", ...pendingFind }, "*");
    pendingFind = null;
  } else if (d.kind === "selection") {
    const text = typeof d.text === "string" ? d.text.slice(0, 500) : "";
    frameSel = text ? { text, selector: typeof d.selector === "string" && d.selector ? d.selector.slice(0, 300) : undefined, path: framePath || undefined } : null;
    drawSelBar();
  } else if (d.kind === "found" && d.ok === false) {
    toast("That part isn't in this version anymore.");
  }
});

function drawSelBar() {
  const s = state.showing;
  const can = signedIn() && !!frameSel && s?.kind !== "suggestion";
  selBar.hidden = !can;
  if (!can) return;
  const quote = frameSel!.text.length > 60 ? `${frameSel!.text.slice(0, 57)}…` : frameSel!.text;
  const b = el("button", { class: "btn primary small", type: "button" }, `Comment on “${quote}”`);
  b.addEventListener("click", () => {
    state.pendingAnchor = frameSel;
    frameSel = null;
    selBar.hidden = true;
    state.tab = "comments";
    setSideHidden(false);
    side.classList.add("open");
    drawTabs();
    void drawSide().then(() => sideBody.querySelector<HTMLTextAreaElement>(".composer.anchored textarea")?.focus());
  });
  selBar.replaceChildren(b);
}

/** Shows a comment's quoted part in the preview (opening its file first when it's another one). */
function showQuote(c: Comment) {
  const q = { text: c.anchor?.text ?? "", selector: c.anchor?.selector ?? "" };
  const base = frame.dataset.url;
  if (c.path && c.path !== framePath && base) {
    pendingFind = q;
    frame.src = `${base}${c.path.split("/").map(encodeURIComponent).join("/")}?folio=select`;
  } else {
    frame.contentWindow?.postMessage({ folio: "find", ...q }, "*");
  }
}
const tabs = el("div", { class: "tabs", role: "tablist" });
const sideBody = el("div", { class: "side-body" });
const side = el("aside", { class: "ws-side", id: "ws-side" });
const mobileToggle = el("button", { class: "ws-mobile-toggle", type: "button", onclick: () => side.classList.toggle("open") }, "Activity, suggestions & comments");
side.append(mobileToggle, tabs, sideBody);

const hideSideIcon = `<svg viewBox="0 0 18 18" fill="none" stroke="currentColor" stroke-width="1.5" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><rect x="2" y="2.5" width="14" height="13" rx="2"/><line x1="11.5" y1="2.5" x2="11.5" y2="15.5"/><polyline points="6 6.75 8.5 9 6 11.25"/></svg>`;
const showSideIcon = `<svg viewBox="0 0 18 18" fill="none" stroke="currentColor" stroke-width="1.5" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><rect x="2" y="2.5" width="14" height="13" rx="2"/><line x1="11.5" y1="2.5" x2="11.5" y2="15.5"/><polyline points="8.5 6.75 6 9 8.5 11.25"/></svg>`;
const sideToggle = el("button", { class: "btn ghost small ws-side-toggle", type: "button", "aria-controls": "ws-side" });
let wsBody: HTMLElement | null = null;

function drawSideToggle() {
  const hidden = state.sideHidden;
  wsBody?.classList.toggle("side-hidden", hidden);
  const label = hidden ? "Show sidebar" : "Hide sidebar";
  sideToggle.title = label;
  sideToggle.setAttribute("aria-label", label);
  sideToggle.setAttribute("aria-expanded", String(!hidden));
  sideToggle.innerHTML = hidden ? showSideIcon : hideSideIcon; // static markup above, no user data
  const count = (state.data?.open_suggestions ?? 0) + (state.data?.unresolved_comments ?? 0);
  if (hidden && count > 0) sideToggle.append(el("span", { class: "count" }, count));
}

function setSideHidden(hidden: boolean) {
  state.sideHidden = hidden;
  try {
    if (hidden) localStorage.setItem(SIDE_HIDDEN_KEY, "1");
    else localStorage.removeItem(SIDE_HIDDEN_KEY);
  } catch {
    /* ignore storage errors */
  }
  drawSideToggle();
}

sideToggle.addEventListener("click", () => setSideHidden(!state.sideHidden));

function setUrl() {
  const s = state.showing;
  const path = !s || (s.kind === "version" && s.n === state.data?.artifact.head_version) ? `/a/${slug}` : s.kind === "version" ? `/a/${slug}/v/${s.n}` : `/a/${slug}/s/${s.n}`;
  if (location.pathname !== path) history.replaceState(null, "", path);
}

// ---------------------------------------------------------------- stage

let frameFor = "";
let compareFor = "";
async function loadFrame(force = false) {
  const d = state.data!;
  const s = state.showing ?? { kind: "version", n: d.artifact.head_version };
  const key = `${s.kind}:${s.n}`;
  if (!force && key === frameFor) {
    await loadCompare(force);
    return;
  }
  frameFor = key;
  const q = s.kind === "version" ? `version=${s.n}` : `suggestion=${s.n}`;
  const { url } = await api<{ url: string }>(`${base()}/render?${q}`);
  frame.src = `${url}?folio=select` + (force ? `#r${Date.now()}` : "");
  framePath = "";
  frameSel = null;
  drawSelBar();
  frame.dataset.url = url;
  await loadCompare(force);
}

async function loadCompare(force = false) {
  const d = state.data!;
  const c = state.compare;
  const active = !!c;
  frameWrap.dataset.compare = active ? "1" : "0";
  comparePane.hidden = !active;
  mainHead.hidden = !active;
  mainPane.style.alignItems = active ? "stretch" : "center";
  if (!active || !c) {
    compareFor = "";
    return;
  }
  const s = state.showing ?? { kind: "version", n: d.artifact.head_version };
  mainHead.replaceChildren(
    el("span", { class: "pill accent" }, s.kind === "suggestion" ? `Suggestion #${s.n}` : `v${s.n}${s.n === d.artifact.head_version ? " · latest" : ""}`),
    el("span", { class: "muted" }, "Right")
  );

  // Populate the left-pane comparison picker with all versions and open suggestions.
  const [versions, suggestions] = await Promise.all([
    api<Version[]>(`${base()}/versions`).catch(() => [] as Version[]),
    api<Suggestion[]>(`${base()}/suggestions?status=open`).catch(() => [] as Suggestion[]),
  ]);
  const picker = el("select", { "aria-label": "Compare against" }) as HTMLSelectElement;
  for (const v of versions) {
    picker.append(el("option", { value: `v:${v.number}`, selected: c.kind === "version" && c.n === v.number }, `v${v.number}${v.number === d.artifact.head_version ? " (latest)" : ""}${v.agent ? ` · ${v.agent}` : ""}`));
  }
  for (const sg of suggestions) {
    picker.append(el("option", { value: `s:${sg.number}`, selected: c.kind === "suggestion" && c.n === sg.number }, `Suggestion #${sg.number} · ${sg.agent}`));
  }
  picker.addEventListener("change", () => {
    const [k, n] = picker.value.split(":");
    state.compare = k === "s" ? { kind: "suggestion", n: Number(n) } : { kind: "version", n: Number(n) };
    void loadCompare(true);
  });
  const closeCmp = el("button", { class: "btn ghost small", type: "button", style: "margin-left: auto", onclick: () => { state.compare = null; drawCompareBtn(); void loadCompare(); } }, "Close");
  compareHead.replaceChildren(el("span", { class: "muted" }, "Compare:"), picker, closeCmp);

  const key = `${c.kind}:${c.n}`;
  if (!force && key === compareFor) return;
  compareFor = key;
  const q = c.kind === "version" ? `version=${c.n}` : `suggestion=${c.n}`;
  const { url } = await api<{ url: string }>(`${base()}/render?${q}`);
  compareFrame.src = url + (force ? `#r${Date.now()}` : "");
}

const compareBtn = el("button", { class: "btn ghost small", type: "button", title: "Compare two versions or suggestions side by side" }, "Compare");
function drawCompareBtn() {
  compareBtn.setAttribute("aria-pressed", String(!!state.compare));
}
compareBtn.addEventListener("click", () => {
  const d = state.data;
  if (!d) return;
  if (state.compare) {
    state.compare = null;
  } else {
    const s = state.showing ?? { kind: "version", n: d.artifact.head_version };
    if (s.kind === "suggestion") state.compare = { kind: "version", n: d.artifact.head_version };
    else if (s.n !== d.artifact.head_version) state.compare = { kind: "version", n: d.artifact.head_version };
    else state.compare = { kind: "version", n: Math.max(1, d.artifact.head_version - 1) };
  }
  drawCompareBtn();
  void loadCompare(true);
});

function drawStageInfo() {
  const d = state.data!;
  const s = state.showing ?? { kind: "version", n: d.artifact.head_version };
  stageInfo.replaceChildren();
  if (s.kind === "suggestion") {
    stageInfo.append(el("span", { class: "pill warn" }, `Preview of suggestion #${s.n}`), el("span", { class: "muted" }, "not applied yet"));
  } else if (s.n === d.artifact.head_version) {
    stageInfo.append(el("span", { class: "pill ok" }, `v${s.n} · latest`), agentBadge(d.head.agent, d.head.model), el("span", { class: "muted", style: "overflow: hidden; text-overflow: ellipsis; white-space: nowrap" }, d.head.message));
  } else {
    stageInfo.append(el("span", { class: "pill" }, `v${s.n} of ${d.artifact.head_version}`), el("span", { class: "muted" }, "an earlier version"));
  }
  if (!showingHead()) {
    stageInfo.append(el("button", { class: "btn ghost small", type: "button", onclick: () => show({ kind: "version", n: state.data!.artifact.head_version }) }, "Back to latest"));
  }
}

function show(s: Showing) {
  state.showing = s;
  setUrl();
  drawStageInfo();
  void loadFrame();
}

function sizeButtons() {
  const group = el("div", { class: "row tight", role: "group", "aria-label": "Preview width" });
  for (const [k, label] of [["desktop", "Full"], ["tablet", "Tablet"], ["phone", "Phone"]] as const) {
    const b = el("button", { class: "btn ghost small", type: "button", "aria-pressed": String(state.size === k) }, label);
    b.addEventListener("click", () => {
      state.size = k;
      frameWrap.dataset.size = k;
      for (const x of group.children) x.setAttribute("aria-pressed", String(x === b));
    });
    group.append(b);
  }
  return group;
}

// ---------------------------------------------------------------- header bar

function drawBar() {
  const d = state.data!;
  titleEl.textContent = d.artifact.title;
  document.title = `${d.artifact.title} · Folio`;
  if (isOwner()) {
    titleEl.contentEditable = "true";
    titleEl.title = "Click to rename";
    titleEl.onkeydown = (e) => {
      if (e.key === "Enter") {
        e.preventDefault();
        titleEl.blur();
      }
    };
    titleEl.onblur = async () => {
      const t = titleEl.textContent?.trim() ?? "";
      if (!t || t === d.artifact.title) return void (titleEl.textContent = d.artifact.title);
      await api(base(), { method: "PATCH", json: { title: t } });
      d.artifact.title = t;
      document.title = `${t} · Folio`;
      toast("Renamed");
    };
  }
  badges.replaceChildren(
    el("span", { class: "pill" }, d.role === "owner" ? "Owner" : d.role === "editor" ? "Editor" : "Viewer"),
    el("span", { class: `pill ${d.artifact.visibility === "link" ? "accent" : ""}` }, d.artifact.visibility === "link" ? "Anyone with the link" : "Private"),
    ...(d.artifact.tags ?? []).map((t) => el("span", { class: "pill" }, `#${t}`))
  );
  const share = el("button", { class: "btn secondary small", type: "button", onclick: () => openShare() }, isOwner() ? "Share" : "Link");
  const fork = el("button", { class: "btn ghost small", type: "button", title: "Copy into a new artifact you own" }, "Fork");
  fork.addEventListener("click", async () => {
    if (!signedIn()) return void (location.href = `/login/?next=${encodeURIComponent(location.pathname)}`);
    fork.disabled = true;
    try {
      const n = state.showing?.kind === "version" ? state.showing.n : undefined;
      const r = await api<{ slug: string }>(`${base()}/fork`, { method: "POST", json: { version: n } });
      location.href = `/a/${r.slug}`;
    } catch (e) {
      toast((e as Error).message, "error");
      fork.disabled = false;
    }
  });
  const dl = el("button", { class: "btn ghost small", type: "button", title: "Download this version as a .zip" }, "Download");
  dl.addEventListener("click", () => {
    const n = state.showing?.kind === "version" ? state.showing.n : d.artifact.head_version;
    download(`${base()}/export.zip?version=${n}`, `${slug}-v${n}.zip`).catch((e) => toast((e as Error).message, "error"));
  });
  const open = el("button", { class: "btn ghost small", type: "button", title: "Open the page on its own" }, "Open ↗");
  open.addEventListener("click", () => frame.dataset.url && window.open(frame.dataset.url, "_blank", "noopener"));
  actions.replaceChildren(open, dl, fork, share);
}

// ---------------------------------------------------------------- tabs

function drawTabs() {
  const d = state.data!;
  const defs: [Tab, string, number][] = [
    ["activity", "Activity", 0],
    ["suggestions", "Suggestions", d.open_suggestions],
    ["comments", "Comments", d.unresolved_comments],
    ["files", "Files", 0],
    ["history", "History", 0],
  ];
  tabs.replaceChildren(
    ...defs.map(([k, label, n]) => {
      const b = el("button", { class: "tab", role: "tab", type: "button", "aria-selected": String(state.tab === k) }, label, n > 0 && el("span", { class: "count" }, n));
      b.addEventListener("click", () => {
        state.tab = k;
        drawTabs();
        void drawSide();
      });
      return b;
    })
  );
  drawSideToggle();
}

let sideToken = 0;
async function drawSide() {
  const token = ++sideToken;
  const nodes = await (async () => {
    switch (state.tab) {
      case "activity":
        return activityTab();
      case "suggestions":
        return state.openSuggestion ? suggestionDetail(state.openSuggestion) : suggestionsTab();
      case "comments":
        return commentsTab();
      case "files":
        return filesTab();
      case "history":
        return historyTab();
    }
  })().catch((e: Error) => [el("p", { class: "error" }, e.message)]);
  if (token !== sideToken) return;
  sideBody.replaceChildren(...nodes);
}

function needSignIn(what: string) {
  return el("p", { class: "muted small" }, el("a", { href: `/login/?next=${encodeURIComponent(location.pathname)}` }, "Sign in"), ` to ${what}.`);
}

// activity
async function activityTab(): Promise<Node[]> {
  const r = await api<{ events: Ev[] }>(`${base()}/events`);
  if (r.events.length) state.lastEvent = Math.max(state.lastEvent, r.events[r.events.length - 1].id);
  const list = el(
    "div",
    { class: "timeline" },
    ...[...r.events].reverse().map((e) => {
      const node = el(
        "div",
        { class: "event", style: `--h: ${agentHue(e.agent)}` },
        el("div", { class: "rail" }),
        el("div", { class: "text" }, el("div", { class: "row tight" }, agentBadge(e.agent), el("span", { class: "faint tiny" }, timeAgo(e.created_at))), el("div", {}, e.summary))
      );
      if (e.version || e.suggestion_number) {
        node.style.cursor = "pointer";
        node.addEventListener("click", () => {
          if (e.suggestion_number && e.kind.startsWith("suggest")) {
            state.tab = "suggestions";
            state.openSuggestion = e.suggestion_number;
          } else if (e.version) {
            state.tab = "history";
            state.openVersion = e.version;
            show({ kind: "version", n: e.version });
          }
          drawTabs();
          void drawSide();
        });
      }
      return node;
    })
  );
  return [
    el(
      "div",
      { class: "side-section" },
      el("p", { class: "muted small", style: "margin-bottom: 12px" }, "Everything you and your agents did here, newest first. Updates live."),
      r.events.length ? list : el("p", { class: "muted" }, "Nothing yet.")
    ),
    agentHint(),
  ];
}

function agentHint(): HTMLElement {
  const url = `${location.origin}/a/${slug}`;
  const prompt = `Open my Folio artifact ${url} and `;
  return el(
    "div",
    { class: "side-section item", style: "background: var(--surface-2)" },
    el("strong", { class: "small" }, "Bring in another agent"),
    el("p", { class: "muted small", style: "margin: 6px 0 8px" }, "Give any connected agent the link and what you want, for example “…suggest clearer copy”."),
    el("div", { class: "row tight" }, el("button", { class: "btn secondary small", type: "button", onclick: () => copyText(prompt, "Prompt copied") }, "Copy prompt"), el("a", { class: "btn ghost small", href: "/connect/" }, "Connect an agent"))
  );
}

// suggestions
async function suggestionsTab(): Promise<Node[]> {
  const all = await api<Suggestion[]>(`${base()}/suggestions?status=all`);
  const open = all.filter((s) => s.status === "open");
  const closed = all.filter((s) => s.status !== "open");
  const card = (s: Suggestion) => {
    const n = el(
      "div",
      { class: "item clickable" },
      el(
        "div",
        { class: "head" },
        el("strong", {}, `#${s.number}`),
        el("span", { style: "flex: 1; min-width: 0" }, s.title),
        el("span", { class: `pill ${s.status === "open" ? "accent" : s.status === "accepted" ? "ok" : ""}` }, s.status)
      ),
      el("div", { class: "row tight", style: "margin-top: 6px" }, agentBadge(s.agent, s.model), el("span", { class: "meta" }, `on v${s.base_version} · ${timeAgo(s.created_at)}`))
    );
    n.addEventListener("click", () => {
      state.openSuggestion = s.number;
      void drawSide();
    });
    return n;
  };
  return [
    el("p", { class: "muted small" }, "Changes agents (or people) proposed instead of editing directly. Preview, then accept or reject."),
    open.length ? el("div", {}, ...open.map(card)) : el("p", { class: "muted" }, "No open suggestions."),
    closed.length ? el("div", { class: "side-section" }, el("h3", { class: "muted" }, "Closed"), ...closed.map(card)) : false,
  ].filter(Boolean) as Node[];
}

async function suggestionDetail(n: number): Promise<Node[]> {
  const r = await api<{ suggestion: Suggestion & { ops: unknown[] }; files: FileDiff[]; applies_to_head: boolean; head_version: number }>(`${base()}/suggestions/${n}`);
  const s = r.suggestion;
  const back = el("button", { class: "btn ghost small", type: "button" }, "← All suggestions");
  back.addEventListener("click", () => {
    state.openSuggestion = null;
    if (state.showing?.kind === "suggestion") show({ kind: "version", n: state.data!.artifact.head_version });
    void drawSide();
  });
  const preview = el("button", { class: "btn secondary small", type: "button" }, state.showing?.kind === "suggestion" && state.showing.n === n ? "Previewing" : "Preview");
  preview.addEventListener("click", () => {
    show({ kind: "suggestion", n });
    preview.textContent = "Previewing";
  });
  const note = el("textarea", { placeholder: "Note for the author (optional)", rows: 2 });
  const decide = (decision: "accept" | "reject" | "withdraw") => async (ev: Event) => {
    const b = ev.currentTarget as HTMLButtonElement;
    b.disabled = true;
    try {
      const res = await api<{ status: string; version: number | null }>(`${base()}/suggestions/${n}/review`, { method: "POST", json: { decision, note: note.value } });
      toast(decision === "accept" ? `Accepted as v${res.version}` : decision === "reject" ? "Rejected" : "Withdrawn");
      await refresh(true);
      if (decision === "accept" && res.version) show({ kind: "version", n: res.version });
      void drawSide();
    } catch (e) {
      b.disabled = false;
      toast((e as Error).message, "error");
    }
  };
  const controls: Node[] = [];
  if (s.status === "open") {
    if (canEdit()) {
      controls.push(
        el("div", { class: "composer" }, note, el("div", { class: "row tight" }, el("button", { class: "btn ok small", type: "button", onclick: decide("accept"), disabled: !r.applies_to_head }, "Accept"), el("button", { class: "btn danger small", type: "button", onclick: decide("reject") }, "Reject")))
      );
      if (!r.applies_to_head) controls.push(el("p", { class: "error small" }, `It no longer applies to v${r.head_version}: someone changed the same text. Ask its author to revise it.`));
    } else controls.push(el("p", { class: "muted small" }, "An editor or the owner can accept or reject it."));
  } else {
    controls.push(
      el(
        "p",
        { class: "muted small" },
        `${s.status[0].toUpperCase()}${s.status.slice(1)}${s.resolved_agent ? ` by ${s.resolved_agent === "Web" ? "you (web)" : s.resolved_agent}` : ""}${s.resolved_at ? ` ${timeAgo(s.resolved_at)}` : ""}${s.result_version ? ` as v${s.result_version}` : ""}.${s.resolution_note ? ` “${s.resolution_note}”` : ""}`
      )
    );
  }
  const comments = await api<Comment[]>(`${base()}/comments?resolved=1&suggestion=${n}`);
  return [
    back,
    el(
      "div",
      { class: "side-section" },
      el("h2", {}, `#${s.number} ${s.title}`),
      el("div", { class: "row tight" }, agentBadge(s.agent, s.model), el("span", { class: "meta faint tiny" }, `suggested on v${s.base_version} · ${timeAgo(s.created_at)}`), el("span", { class: `pill ${s.status === "open" ? "accent" : s.status === "accepted" ? "ok" : ""}` }, s.status)),
      s.rationale ? el("div", { class: "item", style: "margin-top: 10px; white-space: pre-wrap; font-size: 13.5px" }, s.rationale) : el("p", { class: "muted small", style: "margin-top: 10px" }, "No rationale given."),
      el("div", { class: "row tight", style: "margin: 10px 0" }, preview),
      ...controls
    ),
    el("div", { class: "side-section" }, el("h3", {}, "Changes"), diffView(r.files)),
    el("div", { class: "side-section" }, el("h3", {}, "Discussion"), ...threads(comments), composer({ suggestion: n })),
  ];
}

// comments
function threads(all: Comment[]): Node[] {
  const tops = all.filter((c) => !c.reply_to);
  if (!tops.length) return [el("p", { class: "muted small" }, "No comments.")];
  return tops.map((c) => {
    const replies = all.filter((r) => r.reply_to === c.id);
    return el("div", { class: "item" }, commentBody(c), ...replies.map((r) => el("div", { class: "item reply" }, commentBody(r))));
  });
}

function commentBody(c: Comment): DocumentFragment {
  const f = document.createDocumentFragment();
  const where = [c.path, c.anchor?.selector, c.anchor?.line ? `line ${c.anchor.line}${c.anchor.end_line ? `–${c.anchor.end_line}` : ""}` : null, c.suggestion ? `#${c.suggestion}` : null].filter(Boolean).join(" · ");
  const tools = el("span", { class: "row tight", style: "margin-left: auto" });
  if (signedIn()) {
    if (!c.reply_to) {
      const reply = el("button", { class: "btn ghost small", type: "button" }, "Reply");
      reply.addEventListener("click", () => {
        const box = composer({ reply_to: c.id, suggestion: c.suggestion }, true);
        reply.closest(".item")!.append(box);
        reply.remove();
        box.querySelector("textarea")?.focus();
      });
      tools.append(reply);
    }
    if (c.mine || canEdit()) {
      const res = el("button", { class: "btn ghost small", type: "button" }, c.resolved ? "Reopen" : "Resolve");
      res.addEventListener("click", async () => {
        await api(`${base()}/comments/${c.id}/resolve`, { method: "POST", json: { resolved: !c.resolved } });
        await refresh(true);
        void drawSide();
      });
      tools.append(res);
    }
  }
  f.append(
    el("div", { class: "head" }, agentBadge(c.agent, c.model), el("span", { class: "meta" }, timeAgo(c.created_at)), c.resolved && el("span", { class: "pill ok" }, "resolved"), tools),
    where ? el("div", { class: "meta mono", style: "margin-top: 4px" }, where) : "",
    c.anchor?.text || c.anchor?.selector ? quoteButton(c) : "",
    el("div", { class: "body" }, c.body)
  );
  return f;
}

function quoteButton(c: Comment): HTMLElement {
  const b = el("button", { class: "quote-link", type: "button", title: "Show it in the preview" }, c.anchor?.text ? `“${c.anchor.text}”` : c.anchor!.selector!);
  b.addEventListener("click", () => showQuote(c));
  return b;
}

function composer(extra: { suggestion?: number; reply_to?: string; path?: string }, compact = false): HTMLElement {
  if (!signedIn()) return needSignIn("comment");
  const anchor = !extra.reply_to && !extra.suggestion ? state.pendingAnchor : null;
  const text = el("textarea", { placeholder: extra.reply_to ? "Reply…" : "Comment for people and agents…", rows: compact ? 2 : 3 });
  const fileSel = el("select", { "aria-label": "About file" }, el("option", { value: "" }, "Whole artifact"), ...state.data!.files.map((f) => el("option", { value: f.path, selected: extra.path === f.path }, f.path)));
  const send = el("button", { class: "btn primary small", type: "submit" }, extra.reply_to ? "Reply" : "Comment");
  const clear = el("button", { class: "btn ghost small", type: "button", "aria-label": "Don't quote it" }, "×");
  const quote = anchor && el("div", { class: "anchor-quote" }, el("span", {}, anchor.path ? `${anchor.path}: “${anchor.text}”` : `“${anchor.text}”`), clear);
  const form = el("form", { class: `composer${anchor ? " anchored" : ""}` }, quote, text, !extra.reply_to && !extra.suggestion && !anchor && fileSel, el("div", { class: "row tight" }, send));
  clear.addEventListener("click", () => {
    state.pendingAnchor = null;
    void drawSide();
  });
  if (anchor) text.placeholder = "What should change here?";
  form.addEventListener("submit", async (e) => {
    e.preventDefault();
    if (!text.value.trim()) return;
    send.disabled = true;
    try {
      await api(`${base()}/comments`, {
        method: "POST",
        json: {
          body: text.value,
          suggestion: extra.suggestion,
          reply_to: extra.reply_to,
          path: anchor ? anchor.path : extra.path ?? (fileSel.value || undefined),
          anchor: anchor ? { text: anchor.text, selector: anchor.selector } : undefined,
          version: state.showing?.kind === "version" ? state.showing.n : undefined,
        },
      });
      if (anchor) state.pendingAnchor = null;
      await refresh(true);
      void drawSide();
    } catch (err) {
      send.disabled = false;
      toast((err as Error).message, "error");
    }
  });
  return form;
}

async function commentsTab(): Promise<Node[]> {
  const all = await api<Comment[]>(`${base()}/comments?resolved=${state.showResolved ? 1 : 0}`);
  const toggle = el("label", { class: "row tight small muted" }, el("input", { type: "checkbox", checked: state.showResolved, style: "width: auto" }), "Show resolved");
  toggle.querySelector("input")!.addEventListener("change", (e) => {
    state.showResolved = (e.target as HTMLInputElement).checked;
    void drawSide();
  });
  return [el("div", { class: "row", style: "margin-bottom: 10px" }, el("span", { class: "muted small" }, "Notes from people and agents."), el("span", { class: "spacer" }), toggle), ...threads(all), composer({})];
}

// files
async function filesTab(): Promise<Node[]> {
  const d = state.data!;
  const s = state.showing;
  if (s?.kind === "suggestion") return [el("p", { class: "muted" }, "Files of a suggestion are in its diff. "), el("button", { class: "btn secondary small", type: "button", onclick: () => show({ kind: "version", n: d.artifact.head_version }) }, "Back to latest")];
  const n = s?.n ?? d.artifact.head_version;
  const files = n === d.artifact.head_version ? d.files : (await api<{ files: FileInfo[] }>(`${base()}/versions/${n}`)).files;
  const head = n === d.artifact.head_version;
  const list = el(
    "div",
    { class: "files" },
    ...files.map((f) => {
      const row = el("div", { class: `file-row ${state.openFile === f.path ? "current" : ""}` }, el("span", {}, f.path), el("span", { class: "size" }, f.size < 1024 ? `${f.size} B` : `${(f.size / 1024).toFixed(1)} KB`));
      row.addEventListener("click", () => {
        state.openFile = f.path;
        state.editing = false;
        void drawSide();
      });
      return row;
    })
  );
  const uploadInput = el("input", { type: "file", multiple: true, hidden: true }) as HTMLInputElement;
  const doUpload = async (fileList: FileList | File[]) => {
    try {
      const { files: entries } = await filesToEntries(fileList);
      const ops = entries.map((f) => ({ op: "write", ...f }));
      const r = await api<{ version: number; rebased_from: number | null }>(`${base()}/edits`, {
        method: "POST",
        json: {
          base_version: d.artifact.head_version,
          ops,
          message: `Uploaded ${entries.length} file${entries.length === 1 ? "" : "s"}`,
        },
      });
      toast(`Uploaded ${entries.length} file${entries.length === 1 ? "" : "s"} as v${r.version}`);
      await refresh(true);
      show({ kind: "version", n: r.version });
      void drawSide();
    } catch (e) {
      toast((e as Error).message, "error");
    }
  };
  uploadInput.addEventListener("change", () => {
    if (uploadInput.files?.length) void doUpload(uploadInput.files);
  });
  const dropzone =
    head && canEdit()
      ? (() => {
          const dz = el("div", { class: "dropzone" }, "Drop files or a .zip here, or click to upload");
          dz.addEventListener("click", () => {
            uploadInput.value = "";
            uploadInput.click();
          });
          dz.addEventListener("dragover", (e) => {
            e.preventDefault();
            dz.classList.add("over");
          });
          dz.addEventListener("dragleave", () => dz.classList.remove("over"));
          dz.addEventListener("drop", (e) => {
            e.preventDefault();
            dz.classList.remove("over");
            if (e.dataTransfer?.files?.length) void doUpload(e.dataTransfer.files);
          });
          return dz;
        })()
      : null;

  const out: Node[] = [
    el(
      "div",
      { class: "row", style: "margin-bottom: 8px" },
      el("span", { class: "muted small" }, `${files.length} file${files.length === 1 ? "" : "s"} in v${n}`),
      el("span", { class: "spacer" }),
      head && canEdit() && el("button", { class: "btn ghost small", type: "button", onclick: () => { uploadInput.value = ""; uploadInput.click(); } }, "Upload"),
      head && canEdit() && el("button", { class: "btn ghost small", type: "button", onclick: () => newFile() }, "New file")
    ),
    ...(dropzone ? [dropzone, uploadInput] : []),
    list,
  ];
  // Live data (set_data): not part of any version, so it's listed apart from the files.
  const live = await api<{ data: unknown; set: { bytes: number; agent: string; updated_at: string } | null }>(`${base()}/data`).catch(() => null);
  if (live?.set) {
    const row = el(
      "div",
      { class: `file-row ${state.openFile === DATA_FILE ? "current" : ""}`, title: "Live data agents set with set_data; pages read it at .folio/data.json" },
      el("span", {}, DATA_FILE),
      el("span", { class: "size" }, `live · ${live.set.agent} · ${timeAgo(live.set.updated_at)}`)
    );
    row.addEventListener("click", () => {
      state.openFile = DATA_FILE;
      state.editing = false;
      void drawSide();
    });
    out.push(el("div", { class: "muted small", style: "margin: 12px 0 4px" }, "Live data (not part of a version)"), el("div", { class: "files" }, row));
    if (state.openFile === DATA_FILE) {
      const text = JSON.stringify(live.data, null, 2);
      out.push(
        el(
          "div",
          { class: "side-section" },
          el("div", { class: "row", style: "margin-bottom: 6px" }, el("strong", { class: "mono small" }, DATA_FILE), el("span", { class: "spacer" }), el("button", { class: "btn ghost small", type: "button", onclick: () => copyText(text) }, "Copy")),
          el("pre", { class: "source" }, text)
        )
      );
    }
  }
  const f = files.find((x) => x.path === state.openFile);
  if (f) {
    if (!f.text) out.push(el("p", { class: "muted small", style: "margin-top: 12px" }, `${f.path} is ${f.type}; it isn't shown as text.`));
    else {
      const r = await api<{ content: string }>(`${base()}/file?path=${encodeURIComponent(f.path)}&version=${n}`);
      if (state.editing && head && canEdit()) out.push(editor(f.path, r.content));
      else
        out.push(
          el(
            "div",
            { class: "side-section" },
            el("div", { class: "row", style: "margin-bottom: 6px" }, el("strong", { class: "mono small" }, f.path), el("span", { class: "spacer" }), el("button", { class: "btn ghost small", type: "button", onclick: () => copyText(r.content) }, "Copy"), head && canEdit() && el("button", { class: "btn secondary small", type: "button", onclick: () => ((state.editing = true), void drawSide()) }, "Edit")),
            el("pre", { class: "source" }, r.content)
          )
        );
    }
  }
  return out;
}

function editor(path: string, content: string, isNew = false): HTMLElement {
  const area = el("textarea", { class: "code", rows: 22, spellcheck: "false" });
  area.value = content;
  const pathInput = el("input", { value: path, placeholder: "path, e.g. about.html", class: "mono" });
  const msg = el("input", { placeholder: "What changed (optional)" });
  const save = el("button", { class: "btn primary small", type: "button" }, "Save version");
  const cancel = el("button", { class: "btn ghost small", type: "button" }, "Cancel");
  cancel.addEventListener("click", () => {
    state.editing = false;
    void drawSide();
  });
  const baseVersion = state.data!.artifact.head_version;
  save.addEventListener("click", async () => {
    const p = pathInput.value.trim();
    if (!p) return toast("Give the file a path", "error");
    save.disabled = true;
    try {
      const ops = isNew || p === path ? [{ op: "write", path: p, content: area.value }] : [{ op: "rename", path, to: p }, { op: "write", path: p, content: area.value }];
      const r = await api<{ version: number; rebased_from: number | null }>(`${base()}/edits`, { method: "POST", json: { base_version: baseVersion, ops, message: msg.value || (isNew ? `Add ${p}` : `Edit ${p}`) } });
      toast(r.rebased_from ? `Saved as v${r.version} (merged with newer changes)` : `Saved as v${r.version}`);
      state.editing = false;
      state.openFile = p;
      await refresh(true);
      show({ kind: "version", n: r.version });
      void drawSide();
    } catch (e) {
      save.disabled = false;
      const err = e as ApiError;
      toast(err.body?.code === "stale" ? "Someone saved this file meanwhile. Copy your text, reload and try again." : err.message, "error");
    }
  });
  return el("div", { class: "side-section stack" }, isNew || true ? pathInput : "", area, msg, el("div", { class: "row tight" }, save, cancel), el("p", { class: "muted tiny" }, `Editing on v${baseVersion}. Agents see your change as made by “Web”.`));
}

function newFile() {
  state.openFile = null;
  sideBody.replaceChildren(el("h3", {}, "New file"), editor("", "", true));
}

// history
async function historyTab(): Promise<Node[]> {
  const versions = await api<Version[]>(`${base()}/versions`);
  const head = state.data!.artifact.head_version;
  const out: Node[] = [];
  const sel = state.openVersion;
  if (sel) {
    const v = versions.find((x) => x.number === sel);
    const diff = await api<{ files: FileDiff[]; from: number }>(`${base()}/diff?to=${sel}`);
    const restore = el("button", { class: "btn secondary small", type: "button" }, `Restore v${sel}`);
    restore.addEventListener("click", async () => {
      if (!confirm(`Save a new version with the files of v${sel}? Nothing is lost; history keeps every version.`)) return;
      restore.disabled = true;
      try {
        const r = await api<{ version: number }>(`${base()}/restore`, { method: "POST", json: { version: sel } });
        toast(`Restored as v${r.version}`);
        await refresh(true);
        state.openVersion = r.version;
        show({ kind: "version", n: r.version });
        void drawSide();
      } catch (e) {
        restore.disabled = false;
        toast((e as Error).message, "error");
      }
    });
    out.push(
      el("button", { class: "btn ghost small", type: "button", onclick: () => ((state.openVersion = null), void drawSide()) }, "← All versions"),
      el(
        "div",
        { class: "side-section" },
        el("h2", {}, `Version ${sel}`),
        v && el("div", { class: "row tight" }, agentBadge(v.agent, v.model), el("span", { class: "meta faint tiny" }, timeAgo(v.created_at))),
        v && el("p", { style: "margin: 8px 0" }, v.message || "No message"),
        el("div", { class: "row tight" }, sel !== head && canEdit() && restore, el("span", { class: "muted small" }, diff.from ? `Changes since v${diff.from}` : "First version"))
      ),
      el("div", { class: "side-section" }, diffView(diff.files))
    );
    return out;
  }
  out.push(el("p", { class: "muted small" }, "Every version, with the agent that made it. Click one to see it and what changed."));
  for (const v of versions) {
    const kind = v.kind === "suggestion" ? `accepted #${v.suggestion ?? ""}` : v.kind === "restore" ? `restored v${v.restored_from}` : v.kind === "fork" ? "forked" : v.kind === "create" ? "created" : "";
    const cur = state.showing?.kind === "version" ? state.showing.n === v.number : v.number === head;
    const item = el(
      "div",
      { class: `item clickable ${cur ? "current" : ""}` },
      el("div", { class: "head" }, el("strong", {}, `v${v.number}`), agentBadge(v.agent, v.model), kind && el("span", { class: "pill" }, kind), el("span", { class: "meta", style: "margin-left: auto" }, timeAgo(v.created_at))),
      el("div", { class: "body muted" }, v.message || "No message")
    );
    item.addEventListener("click", () => {
      state.openVersion = v.number;
      show({ kind: "version", n: v.number });
      void drawSide();
    });
    out.push(item);
  }
  return out;
}

// ---------------------------------------------------------------- share dialog

async function openShare() {
  const d = state.data!;
  const url = `${location.origin}/a/${slug}`;
  const dlg = el("dialog", {});
  const body = el("div", { class: "dialog-body" });
  const close = el("button", { class: "btn secondary", type: "button", onclick: () => dlg.close() }, "Done");
  dlg.append(body, el("div", { class: "dialog-foot" }, close));
  dlg.addEventListener("close", () => dlg.remove());
  document.body.append(dlg);
  dlg.showModal();

  const draw = async () => {
    body.replaceChildren(spinner());
    const linkRow = el("div", { class: "row", style: "flex-wrap: nowrap" }, el("input", { value: url, readonly: true, class: "mono", onclick: (e: Event) => (e.target as HTMLInputElement).select() }), el("button", { class: "btn secondary", type: "button", onclick: () => copyText(url, "Link copied") }, "Copy"));
    if (!isOwner()) {
      const leave = signedIn() && el("button", { class: "btn danger small", type: "button" }, "Leave this artifact");
      if (leave)
        leave.addEventListener("click", async () => {
          if (!confirm("Leave? You (and your agents) will lose access until invited again.")) return;
          const me = await api<{ id: string }>("/api/me");
          await api(`${base()}/members/${me.id}`, { method: "DELETE" });
          location.href = "/app/";
        });
      body.replaceChildren(el("h2", {}, "Link"), el("p", { class: "muted small" }, d.artifact.visibility === "link" ? "Anyone with this link can view it." : "Only people the owner invited can open this link."), linkRow, el("hr", {}), leave || "");
      return;
    }
    const [s, plan] = await Promise.all([
      api<{ owner: { email: string | null }; members: { user_id: string; role: string; email: string | null }[]; invites: { id: string; role: string; uses: number; expires_at: string | null; created_at: string }[]; visibility: string }>(`${base()}/sharing`),
      api<{ pro: boolean }>("/api/pro").catch(() => ({ pro: true })),
    ]);
    const vis = el("select", {}, el("option", { value: "private", selected: s.visibility === "private" }, "Private: only people invited"), el("option", { value: "link", selected: s.visibility === "link" }, "Anyone with the link can view"));
    vis.addEventListener("change", async () => {
      await api(base(), { method: "PATCH", json: { visibility: vis.value } });
      d.artifact.visibility = vis.value as "private" | "link";
      drawBar();
      frameFor = "";
      void loadFrame();
      toast(vis.value === "link" ? "Anyone with the link can view" : "Private");
    });
    const role = el("select", { style: "width: auto" }, el("option", { value: "editor" }, "Can edit"), el("option", { value: "viewer" }, "Can view, comment and suggest"));
    const made = el("div", {});
    const mk = el("button", { class: "btn secondary", type: "button" }, "Make invite link");
    mk.addEventListener("click", async () => {
      mk.disabled = true;
      const r = await api<{ url: string }>(`${base()}/invites`, { method: "POST", json: { role: role.value, expires_in_days: 30 } });
      made.replaceChildren(el("div", { class: "row", style: "flex-wrap: nowrap; margin-top: 8px" }, el("input", { value: r.url, readonly: true, class: "mono" }), el("button", { class: "btn primary", type: "button", onclick: () => copyText(r.url, "Invite link copied") }, "Copy")), el("p", { class: "muted tiny", style: "margin: 6px 0 0" }, "Works for 30 days for anyone signed in to Folio. Their agents get the same access."));
      mk.disabled = false;
    });
    const members = el(
      "div",
      { class: "list", style: "margin-top: 8px" },
      el("div", { class: "list-row" }, el("span", {}, s.owner.email ?? "You"), el("span", { class: "spacer" }), el("span", { class: "pill" }, "Owner")),
      ...s.members.map((mm) => {
        const sel = el("select", { style: "width: auto" }, el("option", { value: "editor", selected: mm.role === "editor" }, "Editor"), el("option", { value: "viewer", selected: mm.role === "viewer" }, "Viewer"));
        sel.addEventListener("change", async () => {
          await api(`${base()}/members/${mm.user_id}`, { method: "PATCH", json: { role: sel.value } });
          toast("Role changed");
        });
        const rm = el("button", { class: "btn ghost small", type: "button" }, "Remove");
        rm.addEventListener("click", async () => {
          await api(`${base()}/members/${mm.user_id}`, { method: "DELETE" });
          void draw();
        });
        return el("div", { class: "list-row" }, el("span", {}, mm.email ?? "Someone"), el("span", { class: "spacer" }), sel, rm);
      })
    );
    const invites = s.invites.length
      ? el(
          "div",
          { class: "list", style: "margin-top: 8px" },
          ...s.invites.map((i) => {
            const rv = el("button", { class: "btn ghost small", type: "button" }, "Turn off");
            rv.addEventListener("click", async () => {
              await api(`${base()}/invites/${i.id}`, { method: "DELETE" });
              void draw();
            });
            return el("div", { class: "list-row small" }, el("span", {}, `${i.role === "editor" ? "Editor" : "Viewer"} link · used ${i.uses}×`), el("span", { class: "muted" }, i.expires_at ? `until ${new Date(i.expires_at).toLocaleDateString()}` : "no expiry"), el("span", { class: "spacer" }), rv);
          })
        )
      : "";
    const tagsInput = el("input", { value: (d.artifact.tags ?? []).join(", "), placeholder: "e.g. dashboard, q4, design" }) as HTMLInputElement;
    const saveTags = el("button", { class: "btn secondary", type: "button" }, "Save");
    saveTags.addEventListener("click", async () => {
      saveTags.disabled = true;
      try {
        const updated = await api<{ tags?: string[] }>(base(), { method: "PATCH", json: { tags: tagsInput.value } });
        d.artifact.tags = updated.tags ?? [];
        tagsInput.value = d.artifact.tags.join(", ");
        drawBar();
        toast(d.artifact.tags.length ? `Tagged ${d.artifact.tags.map((t) => `#${t}`).join(" ")}` : "Cleared tags");
      } catch (e) {
        toast((e as Error).message, "error");
      } finally {
        saveTags.disabled = false;
      }
    });
    const maxVerInput = el("input", {
      type: "number",
      min: "1",
      max: "10000",
      step: "1",
      value: d.artifact.max_versions != null ? String(d.artifact.max_versions) : "",
      placeholder: plan.pro ? "Account default (unlimited if unset)" : "10 (free plan)",
      disabled: !plan.pro,
    }) as HTMLInputElement;
    const saveMaxVer = el("button", { class: "btn secondary", type: "button" }, "Save");
    // Free plan: every artifact keeps its last 10 versions; only Pro chooses.
    const maxVerAction = plan.pro ? saveMaxVer : el("a", { class: "btn secondary", href: "/pro/" }, "Change with Pro");
    saveMaxVer.addEventListener("click", async () => {
      saveMaxVer.disabled = true;
      try {
        const val = maxVerInput.value.trim() === "" ? null : Number(maxVerInput.value.trim());
        const updated = await api<{ max_versions?: number | null }>(base(), { method: "PATCH", json: { max_versions: val } });
        d.artifact.max_versions = updated.max_versions ?? null;
        maxVerInput.value = d.artifact.max_versions != null ? String(d.artifact.max_versions) : "";
        toast(d.artifact.max_versions != null ? `Keeping last ${d.artifact.max_versions} versions` : "Using account default");
      } catch (e) {
        toast((e as Error).message, "error");
      } finally {
        saveMaxVer.disabled = false;
      }
    });
    const del = el("button", { class: "btn danger small", type: "button" }, "Delete artifact");
    del.addEventListener("click", async () => {
      if (prompt(`Delete "${d.artifact.title}" with every version, suggestion and comment? This can't be undone.\n\nType DELETE to confirm.`) !== "DELETE") return;
      await api(base(), { method: "DELETE" });
      location.href = "/app/";
    });
    body.replaceChildren(
      el("h2", {}, "Share"),
      el("label", { class: "field" }, "Who can view", vis),
      el("div", { style: "margin-top: 10px" }, linkRow),
      el("hr", {}),
      el("h3", {}, "Tags"),
      el("div", { class: "row", style: "flex-wrap: nowrap" }, tagsInput, saveTags),
      el("p", { class: "muted tiny", style: "margin: 6px 0 0" }, "Comma-separated labels for filtering on the home screen and in agents."),
      el("hr", {}),
      el("h3", {}, "Version history limit"),
      el("div", { class: "row", style: "flex-wrap: nowrap" }, maxVerInput, maxVerAction),
      el(
        "p",
        { class: "muted tiny", style: "margin: 6px 0 0" },
        plan.pro
          ? "Keep only the most recent N versions of this artifact to save space. Applies to favorites too."
          : "The free plan keeps the last 10 versions of every artifact. Folio Pro lets you choose."
      ),
      el("hr", {}),
      el("h3", {}, "Invite people"),
      el("div", { class: "row", style: "flex-wrap: nowrap" }, role, mk),
      made,
      invites,
      el("h3", { style: "margin-top: 18px" }, "People"),
      members,
      el("hr", {}),
      el("div", { class: "row" }, el("span", { class: "muted small", style: "flex: 1" }, "Agents act with their person's access."), del)
    );
  };
  await draw();
}

// ---------------------------------------------------------------- data + polling

async function refresh(quiet = false) {
  const prevHead = state.data?.artifact.head_version;
  const d = await api<Data>(base());
  state.data = d;
  drawBar();
  drawTabs();
  if (!state.showing) state.showing = { kind: "version", n: d.artifact.head_version };
  else if (state.showing.kind === "version" && prevHead && state.showing.n === prevHead && d.artifact.head_version !== prevHead) {
    // We were watching the latest; follow it.
    state.showing = { kind: "version", n: d.artifact.head_version };
    if (!quiet) toast(`New version v${d.artifact.head_version} by ${d.head.agent === "Web" ? "you (web)" : d.head.agent}`);
  }
  drawStageInfo();
  void loadFrame();
}

let lastActive = Date.now();
let lastPoll = 0;
let pollTimer: ReturnType<typeof setTimeout> | undefined;

/** Checks for news at the pace poll.ts gives; a hidden tab doesn't check at all. */
function schedulePoll() {
  clearTimeout(pollTimer);
  if (document.hidden) return;
  const wait = Math.max(0, lastPoll + pollDelay(Date.now() - lastActive) - Date.now());
  pollTimer = setTimeout(() => void poll().finally(schedulePoll), wait);
}

/** Someone is using the page: if it had slowed down, check soon and go back to the quick pace. */
function wake() {
  const slow = pollDelay(Date.now() - lastActive) !== POLL_MS.active;
  lastActive = Date.now();
  if (slow) schedulePoll();
}

async function poll() {
  lastPoll = Date.now();
  if (document.hidden || !state.data) return;
  try {
    const r = await api<{ head_version: number; events: Ev[] }>(`${base()}/events?after=${state.lastEvent}`);
    if (!r.events.length) return;
    lastActive = Date.now();
    state.lastEvent = r.events[r.events.length - 1].id;
    await refresh();
    if (!state.editing) void drawSide();
  } catch {
    /* offline or signed out; try again later */
  }
}

async function start() {
  root.replaceChildren(spinner());
  if (!slug) return location.replace("/app/");
  try {
    await refresh(true);
  } catch (e) {
    const err = e as ApiError;
    if (err.status === 404 && !(await currentSession())) {
      root.replaceChildren(el("div", { class: "wrap narrow" }, signInView({ title: "Sign in to open this", message: "This artifact is private. Sign in with an account it's shared with.", redirectTo: location.href, onSignedIn: start })));
      return;
    }
    root.replaceChildren(el("div", { class: "wrap narrow" }, el("div", { class: "panel signin" }, el("h1", {}, "Can't open this artifact"), el("p", { class: "muted" }, err.message), el("a", { class: "btn secondary", href: "/app/" }, "Your artifacts"))));
    return;
  }
  const stagebar = el("div", { class: "ws-stagebar" }, stageInfo, compareBtn, sizeButtons(), el("button", { class: "btn ghost small", type: "button", title: "Reload the page", onclick: () => loadFrame(true) }, "Reload"), sideToggle);
  wsBody = el("div", { class: "ws-body" }, el("section", { class: "ws-stage" }, stagebar, frameWrap), side);
  drawSideToggle();
  root.replaceChildren(
    el("div", { class: "ws-bar" }, el("a", { href: "/app/", class: "btn ghost small", title: "All artifacts" }, "←"), titleEl, badges, el("span", { class: "spacer" }), actions),
    wsBody
  );
  setUrl();
  await drawSide();
  lastPoll = Date.now();
  schedulePoll();
  for (const type of ["pointerdown", "keydown", "scroll"]) document.addEventListener(type, wake, { capture: true, passive: true });
  // Clicks inside the framed page don't reach this document, but they take its focus.
  window.addEventListener("blur", wake);
  window.addEventListener("focus", wake);
  document.addEventListener("visibilitychange", () => {
    if (!document.hidden) {
      lastActive = Date.now();
      lastPoll = 0;
    }
    schedulePoll();
  });
}
void start();

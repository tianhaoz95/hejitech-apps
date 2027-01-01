// The dashboard: your artifacts and the ones shared with you, recent activity, and a blank new one.
import { agentBadge, api, el, longDay, requireSession, spinner, timeAgo, toast } from "./common.ts";
import { filesToEntries } from "./upload.ts";

const root = document.getElementById("app")!;

interface Summary {
  slug: string;
  title: string;
  description: string;
  visibility: "private" | "link";
  role: "owner" | "editor" | "viewer";
  head_version: number;
  open_suggestions: number;
  favorite?: boolean;
  tags?: string[];
  updated_at: string;
}
interface Ev {
  id: number;
  kind: string;
  agent: string;
  summary: string;
  created_at: string;
  artifact: { slug: string; title: string };
}

const STARTER = `<!doctype html>
<html lang="en">
<head>
  <meta charset="utf-8">
  <meta name="viewport" content="width=device-width, initial-scale=1">
  <title>Untitled</title>
  <link rel="stylesheet" href="style.css">
</head>
<body>
  <main>
    <h1>Untitled</h1>
    <p>Ask any connected agent to build this out: “Edit my Folio artifact … into …”.</p>
  </main>
</body>
</html>
`;
const STARTER_CSS = `body { font: 17px/1.6 system-ui, sans-serif; margin: 0; color: #1c1c1a; background: #fff; }
main { max-width: 680px; margin: 64px auto; padding: 0 20px; }
`;

let query = "";
let activeTag: string | null = null;
let openMenuEl: { menu: HTMLElement; anchor: HTMLElement } | null = null;

function closeMenu() {
  if (!openMenuEl) return;
  openMenuEl.menu.remove();
  openMenuEl.anchor.setAttribute("aria-expanded", "false");
  openMenuEl = null;
}
document.addEventListener("click", (e) => {
  if (openMenuEl && !openMenuEl.menu.contains(e.target as Node)) closeMenu();
});
document.addEventListener("keydown", (e) => {
  if (e.key === "Escape" && openMenuEl) {
    const a = openMenuEl.anchor;
    closeMenu();
    a.focus();
  }
});

interface PlanUsage {
  artifacts: number;
  artifacts_limit: number;
  saves: number;
  saves_limit: number | null;
  limits_start: string | null;
}

const NOTICE_KEY = "folio.freeLimitsNotice";

/** Free plan only: the limits before they start (until dismissed), then a heads-up from 80% of the month's saves. */
function planNotice(u: PlanUsage | undefined): HTMLElement | null {
  if (!u || u.saves_limit === null) return null;
  const pro = el("a", { href: "/pro/" }, "Compare plans");
  if (u.limits_start) {
    if (localStorage.getItem(NOTICE_KEY) === u.limits_start) return null;
    const start = u.limits_start;
    const box = el(
      "div",
      { class: "panel flat row", role: "status", style: "margin-bottom: 16px" },
      el("div", {}, el("strong", {}, `The free plan changes on ${longDay(start)}`), el("div", { class: "muted small" }, `It will include ${u.artifacts_limit} artifacts and ${u.saves_limit} saves a month. None of your artifacts will be deleted. `, pro)),
      el("span", { class: "spacer" }),
      el("button", { class: "btn secondary small", type: "button", onclick: () => { localStorage.setItem(NOTICE_KEY, start); box.remove(); } }, "Got it")
    );
    return box;
  }
  if (u.saves < u.saves_limit * 0.8) return null;
  const out = u.saves >= u.saves_limit;
  return el(
    "div",
    { class: "panel flat", role: "status", style: "margin-bottom: 16px" },
    el("strong", {}, out ? "You've used this month's free saves" : `${u.saves} of ${u.saves_limit} free saves used this month`),
    el("div", { class: "muted small" }, out ? "You can still open, share and comment on everything. Saving works again next month, or now with Folio Pro. " : "Live data updates don't count. ", pro)
  );
}

async function render() {
  const s = await requireSession(root, render);
  if (!s) return;
  root.replaceChildren(spinner());
  const [items, events, acct] = await Promise.all([
    api<Summary[]>("/api/artifacts"),
    api<Ev[]>("/api/activity"),
    api<{ usage: PlanUsage }>("/api/settings").catch(() => null),
  ]);

  let items_ = items;
  const tagBar = el("div", { class: "tag-bar", hidden: true });
  const favGrid = el("div", { class: "artifact-grid" });
  const favSection = el("section", { class: "section", style: "margin-bottom: 28px" }, el("h2", { class: "grid-head" }, "Favorites"), favGrid);
  const allHead = el("h2", { class: "grid-head" }, "Artifacts");
  const grid = el("div", { class: "artifact-grid" });

  const card = (a: Summary) =>
    el(
      "a",
      { class: "card", href: `/a/${a.slug}` },
      el("div", { class: "title" }, a.favorite ? el("span", { class: "fav-star", "aria-label": "Favorite" }, "★") : null, a.title),
      moreButton(a),
      a.description ? el("div", { class: "desc" }, a.description) : el("div", { class: "desc faint" }, "No description"),
      el(
        "div",
        { class: "foot" },
        el("span", {}, `v${a.head_version}`),
        el("span", {}, "·"),
        el("span", {}, timeAgo(a.updated_at)),
        a.role !== "owner" && el("span", { class: "pill" }, a.role === "editor" ? "Shared · editor" : "Shared · viewer"),
        a.visibility === "link" && el("span", { class: "pill" }, "Link"),
        a.open_suggestions > 0 && el("span", { class: "pill accent" }, `${a.open_suggestions} suggestion${a.open_suggestions === 1 ? "" : "s"}`),
        ...(a.tags ?? []).slice(0, 3).map((t) => el("span", { class: "pill" }, `#${t}`))
      )
    );

  // The ⋯ menu on a card: favorite, and delete (yours) or leave (shared with you).
  const moreButton = (a: Summary) => {
    const btn = el("button", { class: "card-more", type: "button", "aria-label": `More for ${a.title}`, "aria-haspopup": "menu", title: "More" }, "⋯");
    btn.addEventListener("click", (ev) => {
      ev.preventDefault();
      ev.stopPropagation();
      openMenu(btn, a);
    });
    return btn;
  };

  const openMenu = (anchor: HTMLElement, a: Summary) => {
    closeMenu();
    const item = (label: string, cls: string, run: () => void) => {
      const b = el("button", { type: "button", role: "menuitem", class: cls }, label);
      b.addEventListener("click", (ev) => {
        ev.preventDefault();
        ev.stopPropagation();
        closeMenu();
        run();
      });
      return b;
    };
    const menu = el(
      "div",
      { class: "card-menu", role: "menu" },
      item(a.favorite ? "Remove from favorites" : "Add to favorites", "", () => void toggleFavorite(a)),
      a.role === "owner" ? item("Delete…", "danger", () => void remove(a)) : item("Leave…", "danger", () => void remove(a))
    );
    menu.addEventListener("click", (ev) => ev.preventDefault()); // it sits inside the card's link
    anchor.parentElement!.append(menu);
    anchor.setAttribute("aria-expanded", "true");
    (menu.firstElementChild as HTMLElement).focus();
    openMenuEl = { menu, anchor };
  };

  const toggleFavorite = async (a: Summary) => {
    const on = !a.favorite;
    a.favorite = on;
    draw();
    try {
      await api(`/api/artifacts/${a.slug}/favorite`, { method: on ? "POST" : "DELETE" });
    } catch (e) {
      a.favorite = !on;
      draw();
      toast((e as Error).message, "error");
    }
  };

  const remove = async (a: Summary) => {
    if (a.role === "owner") {
      if (prompt(`Delete "${a.title}" with every version, suggestion and comment? This can't be undone.\n\nType DELETE to confirm.`) !== "DELETE") return;
    } else if (!confirm(`Leave "${a.title}"? You (and your agents) will lose access until invited again.`)) return;
    try {
      if (a.role === "owner") await api(`/api/artifacts/${a.slug}`, { method: "DELETE" });
      else {
        const me = await api<{ id: string }>("/api/me");
        await api(`/api/artifacts/${a.slug}/members/${me.id}`, { method: "DELETE" });
      }
      items_ = items_.filter((x) => x.slug !== a.slug);
      draw();
      toast(a.role === "owner" ? `Deleted "${a.title}"` : `Left "${a.title}"`);
    } catch (e) {
      toast((e as Error).message, "error");
    }
  };

  const drawTags = () => {
    const counts = new Map<string, number>();
    for (const a of items_) for (const t of a.tags ?? []) counts.set(t, (counts.get(t) ?? 0) + 1);
    const sorted = [...counts.entries()].sort((x, y) => y[1] - x[1] || x[0].localeCompare(y[0]));
    if (!sorted.length) {
      activeTag = null;
      tagBar.hidden = true;
      return;
    }
    if (activeTag && !counts.has(activeTag)) activeTag = null;
    tagBar.hidden = false;
    const chip = (label: string, tag: string | null) => {
      const b = el("button", { class: "tag-chip", type: "button", "aria-pressed": String(activeTag === tag) }, label);
      b.addEventListener("click", () => {
        activeTag = activeTag === tag ? null : tag;
        draw();
        searchFiles();
      });
      return b;
    };
    tagBar.replaceChildren(chip("All", null), ...sorted.map(([t, n]) => chip(`#${t} (${n})`, t)));
  };

  const draw = () => {
    drawTags();
    const q = query.trim().toLowerCase();
    const shown = items_.filter((a) => {
      if (activeTag && !(a.tags ?? []).includes(activeTag)) return false;
      if (!q) return true;
      return a.title.toLowerCase().includes(q) || a.description.toLowerCase().includes(q) || (a.tags ?? []).some((t) => t.includes(q.replace(/^#/, "")));
    });
    const favs = shown.filter((a) => a.favorite);
    const rest = shown.filter((a) => !a.favorite);
    favSection.hidden = !favs.length;
    allHead.hidden = !favs.length || !rest.length;
    favGrid.replaceChildren(...favs.map(card));
    grid.replaceChildren(
      ...(rest.length
        ? rest.map(card)
        : favs.length
          ? []
          : [el("div", { class: "empty", style: "grid-column: 1 / -1" }, items_.length ? "No artifacts match this filter." : "No artifacts yet. Ask a connected agent to make one, or start a blank one.")])
    );
  };
  draw();

  // Words inside the artifacts' files: the server searches every current version (search_artifacts).
  const fileHits = el("section", { class: "section", hidden: true });
  const highlight = (text: string, words: string[]) => {
    const out: (string | HTMLElement)[] = [];
    const lower = text.toLowerCase();
    let i = 0;
    while (i < text.length) {
      let at = -1;
      let len = 0;
      for (const w of words) {
        const j = lower.indexOf(w, i);
        if (j >= 0 && (at < 0 || j < at)) { at = j; len = w.length; }
      }
      if (at < 0) { out.push(text.slice(i)); break; }
      out.push(text.slice(i, at), el("mark", {}, text.slice(at, at + len)));
      i = at + len;
    }
    return out;
  };
  let searchTimer = 0;
  let searchSeq = 0;
  const searchFiles = () => {
    clearTimeout(searchTimer);
    const q = query.trim();
    if (q.length < 2) { fileHits.hidden = true; return; }
    searchTimer = window.setTimeout(async () => {
      const seq = ++searchSeq;
      try {
        const tagParam = activeTag ? `&tag=${encodeURIComponent(activeTag)}` : "";
        const hits = await api<{ artifact: Summary; matched_in: string[]; files: { path: string; excerpt: string }[] }[]>(`/api/search?q=${encodeURIComponent(q)}${tagParam}`);
        if (seq !== searchSeq) return;
        const inFiles = hits.filter((h) => h.files.length);
        const words = q.toLowerCase().split(/\s+/).map((w) => w.replace(/"/g, "")).filter(Boolean);
        fileHits.hidden = !inFiles.length;
        fileHits.replaceChildren(
          el("h2", {}, "Found inside artifacts"),
          el(
            "div",
            { class: "search-hits" },
            inFiles.map((h) =>
              el(
                "a",
                { class: "panel flat search-hit", href: `/a/${h.artifact.slug}` },
                el("strong", {}, h.artifact.title),
                h.files.map((f) => el("div", { class: "file" }, el("code", {}, f.path), " · ", ...highlight(f.excerpt, words)))
              )
            )
          )
        );
      } catch {
        fileHits.hidden = true;
      }
    }, 300);
  };

  const search = el("input", { type: "search", placeholder: "Search titles and contents", value: query, style: "max-width: 260px" });
  search.addEventListener("input", () => {
    query = search.value;
    draw();
    searchFiles();
  });

  const importInput = el("input", { type: "file", multiple: true, hidden: true }) as HTMLInputElement;
  const importBtn = el("button", { class: "btn secondary", type: "button", title: "Import a .zip archive or files into a new artifact" }, "Import");
  importBtn.addEventListener("click", () => {
    importInput.value = "";
    importInput.click();
  });
  importInput.addEventListener("change", async () => {
    if (!importInput.files?.length) return;
    importBtn.disabled = true;
    try {
      const { files, titleHint } = await filesToEntries(importInput.files);
      const r = await api<{ slug: string }>("/api/artifacts", {
        method: "POST",
        json: { title: titleHint, files, message: `Imported ${files.length} file${files.length === 1 ? "" : "s"}` },
      });
      location.href = `/a/${r.slug}`;
    } catch (e) {
      toast((e as Error).message, "error");
      importBtn.disabled = false;
    }
  });

  const create = el("button", { class: "btn primary", type: "button" }, "New artifact");
  create.addEventListener("click", async () => {
    create.disabled = true;
    try {
      const r = await api<{ slug: string }>("/api/artifacts", {
        method: "POST",
        json: { title: "Untitled", files: [{ path: "index.html", content: STARTER }, { path: "style.css", content: STARTER_CSS }], message: "Blank page" },
      });
      location.href = `/a/${r.slug}`;
    } finally {
      create.disabled = false;
    }
  });

  const feed = el(
    "div",
    { class: "list feed" },
    events.length
      ? [...events].reverse().slice(0, 12).map((e) =>
          el(
            "a",
            { class: "feed-item", href: `/a/${e.artifact.slug}`, style: "color: inherit" },
            agentBadge(e.agent),
            el("span", { class: "what" }, el("strong", {}, e.artifact.title), " · ", e.summary),
            el("span", { class: "when" }, timeAgo(e.created_at))
          )
        )
      : el("div", { class: "empty" }, "Activity from you and your agents shows up here.")
  );

  const notice = planNotice(acct?.usage);
  root.replaceChildren(
    el(
      "div",
      { class: "page" },
      ...(notice ? [notice] : []),
      el("div", { class: "page-head" }, el("h1", {}, "Artifacts"), el("span", { class: "spacer" }), search, importBtn, importInput, create),
      tagBar,
      favSection,
      allHead,
      grid,
      fileHits,
      el("section", { class: "section", style: "margin-top: 36px" }, el("div", { class: "row" }, el("h2", { style: "margin: 0" }, "Recent activity"), el("span", { class: "spacer" }), el("a", { href: "/connect/", class: "small" }, "Connect another agent")), el("div", { style: "margin-top: 10px" }, feed))
    )
  );
}
render().catch((e) => root.replaceChildren(el("p", { class: "error" }, (e as Error).message)));

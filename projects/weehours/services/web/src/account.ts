// Account: the household at a glance, agent access (tokens and OAuth grants), CSV export and
// deleting the household's data. Everything goes through the same RPCs and RLS as the app.
import { derive, status, statusLine, type LogEvent } from "@weehours/core";
import { mcpURL } from "./config.ts";
import { currentSession, el, signInView, spinner, supabase } from "./supabase.ts";

/** The log page's copies of photos (logphotos.ts, Cache Storage "weehours-photos"), gone on sign-out. */
const forgetPhotos = async () => { try { if ("caches" in globalThis) await caches.delete("weehours-photos"); } catch { /* none kept */ } };

interface Household {
  id: string;
  name: string;
  baby_id: string;
  baby_name: string;
  birth_date: string | null;
  bottle_ml?: number;
  babies?: Child[];
  caregivers: { id: string; name: string; role?: string | null; access?: "owner" | "parent" | "caregiver" }[];
}

interface Child {
  id: string;
  name: string;
  birth_date: string | null;
  bottle_ml?: number;
  archived?: boolean;
}

/** The household's children that aren't archived (servers before several children: the one baby). */
function children(h: Household): Child[] {
  const active = (h.babies ?? []).filter((b) => !b.archived);
  return active.length ? active : [{ id: h.baby_id, name: h.baby_name, birth_date: h.birth_date }];
}

/** What deleting asks you to type: the child's name, or the household's when there are several. */
const confirmWord = (h: Household) => (children(h).length > 1 ? h.name : h.baby_name);

function ageText(birth: string | null) {
  const age = birth ? Math.floor((Date.now() - Date.parse(birth)) / DAY) : null;
  if (age === null || !Number.isFinite(age) || age < 0) return "";
  return age < 14 ? `${age} days old` : age < 120 ? `${Math.floor(age / 7)} weeks old` : `${Math.floor(age / 30)} months old`;
}

interface Token {
  id: string;
  name: string;
  scope: "read" | "write";
  created_at: string;
  last_used_at: string | null;
  revoked_at: string | null;
}

const root = document.getElementById("app")!;
const DAY = 86_400_000;

function show(...nodes: Node[]) {
  root.replaceChildren(...nodes);
}

function fmtDate(iso: string) {
  return new Date(iso).toLocaleDateString(undefined, { month: "short", day: "numeric", year: "numeric" });
}

function relative(iso: string) {
  const mins = Math.round((Date.now() - Date.parse(iso)) / 60_000);
  if (mins < 1) return "just now";
  if (mins < 60) return `${mins} min ago`;
  if (mins < 1440) return `${Math.round(mins / 60)} h ago`;
  return fmtDate(iso);
}

async function rpc<T>(fn: string, args: Record<string, unknown> = {}): Promise<T> {
  const { data, error } = await supabase.rpc(fn, args);
  if (error) throw new Error(error.message);
  return data as T;
}

async function allEvents(householdId: string): Promise<LogEvent[]> {
  const out: LogEvent[] = [];
  for (let from = 0; ; from += 1000) {
    const { data, error } = await supabase.from("events").select("*").eq("household_id", householdId).order("seq").range(from, from + 999);
    if (error) throw new Error(error.message);
    out.push(...(data as LogEvent[]));
    if (data.length < 1000) return out;
  }
}

// ------------------------------------------------------------------ panels

function householdPanel(h: Household, lines: { child: Child; line: string }[]) {
  const one = lines.length === 1;
  const sub = [one ? ageText(lines[0].child.birth_date) : "", h.caregivers.map((c) => (c.role ? `${c.name} (${c.role})` : c.name)).join(", ")].filter(Boolean).join(" · ");
  return el(
    "div",
    { class: "panel" },
    el("div", { class: "head" },
      el("div", {}, el("h2", {}, one ? lines[0].child.name : h.name), el("div", { class: "muted small" }, sub)),
    ),
    ...(one
      ? [el("div", { class: "status-line" }, lines[0].line)]
      : lines.map(({ child, line }) =>
          el("div", { style: "margin-top: 14px" },
            el("div", { class: "small" }, el("b", {}, child.name), el("span", { class: "muted" }, ageText(child.birth_date) ? ` · ${ageText(child.birth_date)}` : "")),
            el("div", { class: "status-line", style: "margin-top: 4px" }, line)))),
    el("p", { class: "muted small", style: "margin: 12px 0 0" }, "Log in the app, or ", el("a", { href: "/log/" }, "on the web"), "."),
  );
}

function mcpServerPanel() {
  return el(
    "div",
    { class: "panel" },
    el("div", { class: "head" },
      el("div", {},
        el("h2", {}, "MCP server"),
        el("p", { class: "muted small", style: "margin: 0" }, "Paste this address into Claude, ChatGPT or any MCP client. ", el("a", { href: "/agents/" }, "Setup guide")),
      ),
    ),
    el("div", { class: "copybox" },
      el("code", { id: "account-mcp-url" }, mcpURL),
      el("button", { class: "btn secondary small", type: "button", "data-copy": "#account-mcp-url" }, "Copy"),
    ),
    el("p", { class: "muted small", style: "margin: 8px 0 0" }, "Agents that support OAuth sign in with the same account. For others, create an access token below."),
  );
}

/** Replaces a list item with an inline rename form until saved or cancelled. */
function openInlineRename(row: HTMLElement, currentName: string, onSave: (name: string) => Promise<void>) {
  const original = [...row.childNodes];
  const input = el("input", { type: "text", value: currentName, "aria-label": "Agent name", maxlength: "60", style: "flex: 1; min-width: 140px" });
  const saveBtn = el("button", { class: "btn primary small", type: "submit" }, "Save");
  const cancelBtn = el("button", { class: "btn secondary small", type: "button" }, "Cancel");
  const cancel = () => row.replaceChildren(...original);
  cancelBtn.addEventListener("click", cancel);
  input.addEventListener("keydown", (ev) => {
    if (ev.key === "Escape") {
      ev.preventDefault();
      cancel();
    }
  });
  const form = el("form", { class: "row", style: "width: 100%; align-items: center; gap: 8px" }, input, saveBtn, cancelBtn);
  form.addEventListener("submit", async (ev) => {
    ev.preventDefault();
    const next = input.value.trim();
    if (!next) {
      input.focus();
      return;
    }
    if (next === currentName) {
      cancel();
      return;
    }
    saveBtn.disabled = true;
    cancelBtn.disabled = true;
    input.disabled = true;
    try {
      await onSave(next);
    } catch (e) {
      alert((e as Error).message);
      saveBtn.disabled = false;
      cancelBtn.disabled = false;
      input.disabled = false;
      input.focus();
    }
  });
  row.replaceChildren(form);
  input.focus();
  input.select();
}

function tokensPanel(tokens: Token[], reload: () => void) {
  const name = el("input", { type: "text", value: "My assistant", "aria-label": "Token name", maxlength: "60" });
  const write = el("input", { type: "checkbox" });
  const result = el("div", { class: "secret", hidden: true });
  const error = el("p", { class: "error", hidden: true });

  const create = el("button", { class: "btn primary", type: "button" }, "Create token");
  create.addEventListener("click", async () => {
    error.hidden = true;
    create.disabled = true;
    try {
      const token = await rpc<string>("create_access_token", { p_name: name.value.trim() || "My assistant", p_scope: write.checked ? "write" : "read" });
      const code = el("code", { id: "new-token" }, token);
      result.replaceChildren(
        el("div", { class: "copybox" }, code, el("button", { class: "btn secondary small", "data-copy": "#new-token" }, "Copy")),
        el("p", { class: "small", style: "color: var(--feed); margin: 8px 0 0" }, "Copy it now. It's shown only once, and we store only a hash."),
      );
      result.hidden = false;
      list.replaceWith((list = tokenList(await loadTokens(), reload)));
    } catch (e) {
      error.textContent = (e as Error).message;
      error.hidden = false;
    } finally {
      create.disabled = false;
    }
  });

  let list = tokenList(tokens, reload);
  return el(
    "div",
    { class: "panel" },
    el("div", { class: "head" },
      el("div", {}, el("h2", {}, "Access tokens"), el("p", { class: "muted small", style: "margin: 0" }, "For assistants that can't sign in. ", el("a", { href: "/agents/" }, "Setup guide"))),
    ),
    el("div", { class: "row" }, el("div", { style: "flex: 1; min-width: 200px" }, name), create),
    el("label", { class: "check", style: "margin-top: 10px" }, write, "Allow logging (write access)"),
    result,
    error,
    el("div", { style: "margin-top: 18px" }, list),
  );
}

/** Paired glasses (`glasses:<label>`) and caregiver passes (`pass:<name>|…`) carry their kind in the name. */
function isAgentToken(name: string): boolean {
  return !name.startsWith("glasses:") && !name.startsWith("pass:");
}

function tokenName(name: string): string {
  if (name.startsWith("glasses:")) return `${name.slice(8)} (Even G2 glasses)`;
  if (name.startsWith("pass:")) return `${name.slice(5).split("|")[0]} (caregiver pass)`;
  return name;
}

function tokenList(tokens: Token[], reload: () => void) {
  if (!tokens.length) return el("p", { class: "muted small" }, "No tokens yet.");
  return el(
    "div",
    { class: "list" },
    ...tokens.map((t) => {
      const meta = `${t.scope === "write" ? "read + write" : "read only"} · created ${fmtDate(t.created_at)} · ${t.last_used_at ? `used ${relative(t.last_used_at)}` : "never used"}`;
      const row = el("div", { class: "item" });
      let action: HTMLElement;
      if (t.revoked_at) {
        const delBtn = el("button", { class: "btn small", type: "button" }, "Delete");
        delBtn.addEventListener("click", async () => {
          delBtn.disabled = true;
          try {
            await rpc("delete_access_token", { p_id: t.id });
            reload();
          } catch (e) {
            alert((e as Error).message);
            delBtn.disabled = false;
          }
        });
        action = el("span", { style: "display: flex; align-items: center; gap: 6px" }, el("span", { class: "pill" }, "revoked"), delBtn);
      } else {
        const revBtn = el("button", { class: "btn danger small", type: "button" }, "Revoke");
        revBtn.addEventListener("click", async () => {
          if (!confirm(`Revoke "${tokenName(t.name)}"? Assistants using it lose access immediately.`)) return;
          revBtn.disabled = true;
          try {
            await rpc("revoke_access_token", { p_id: t.id });
            reload();
          } catch (e) {
            alert((e as Error).message);
            revBtn.disabled = false;
          }
        });
        if (isAgentToken(t.name)) {
          const renBtn = el("button", { class: "btn secondary small", type: "button" }, "Rename");
          renBtn.addEventListener("click", () => {
            openInlineRename(row, t.name, async (next) => {
              await rpc("rename_access_token", { p_id: t.id, p_name: next });
              reload();
            });
          });
          action = el("span", { style: "display: flex; align-items: center; gap: 6px" }, renBtn, revBtn);
        } else {
          action = revBtn;
        }
      }
      row.append(el("div", {}, el("div", {}, tokenName(t.name)), el("div", { class: "muted small" }, meta)), action);
      return row;
    }),
  );
}

interface Grant { id: string; name?: string | null; client_name: string | null; client_uri: string | null; created_at: string }

/** OAuth grants live in this site's Worker (src/worker), not in Supabase: ask it with the session. */
async function grantsApi(method: "GET" | "PATCH" | "DELETE", path = "", body?: unknown): Promise<Response> {
  const session = await currentSession();
  const headers: Record<string, string> = { Authorization: `Bearer ${session?.access_token ?? ""}` };
  if (body !== undefined) headers["Content-Type"] = "application/json";
  return fetch(`/api/grants${path}`, { method, headers, body: body !== undefined ? JSON.stringify(body) : undefined });
}

async function grantsPanel(reload: () => void) {
  const res = await grantsApi("GET");
  if (!res.ok) return null; // e.g. `npm run dev` (Vite only, no Worker)
  const data = (await res.json()) as Grant[];
  if (!data.length) return null;
  return el(
    "div",
    { class: "panel" },
    el("h2", {}, "Connected assistants"),
    el("p", { class: "muted small" }, "Assistants you approved by signing in."),
    el(
      "div",
      { class: "list" },
      ...data.map((g) => {
        const displayName = g.name || g.client_name || "Unnamed client";
        const meta = g.name && g.client_name && g.name !== g.client_name
          ? `${g.client_name} · connected ${fmtDate(g.created_at)}`
          : `connected ${fmtDate(g.created_at)}`;
        const row = el("div", { class: "item" });
        const renBtn = el("button", { class: "btn secondary small", type: "button" }, "Rename");
        renBtn.addEventListener("click", () => {
          openInlineRename(row, displayName, async (next) => {
            const r = await grantsApi("PATCH", `/${encodeURIComponent(g.id)}`, { name: next });
            if (!r.ok) {
              const err = (await r.json().catch(() => ({}))) as { error?: string };
              throw new Error(err.error ?? `Couldn't rename (${r.status})`);
            }
            reload();
          });
        });
        const discBtn = el("button", { class: "btn danger small", type: "button" }, "Disconnect");
        discBtn.addEventListener("click", async () => {
          if (!confirm(`Disconnect ${displayName}?`)) return;
          discBtn.disabled = true;
          try {
            const r = await grantsApi("DELETE", `/${encodeURIComponent(g.id)}`);
            if (!r.ok) {
              alert(`Couldn't disconnect (${r.status})`);
              discBtn.disabled = false;
              return;
            }
            reload();
          } catch (e) {
            alert((e as Error).message);
            discBtn.disabled = false;
          }
        });
        row.append(
          el("div", {}, el("div", {}, displayName), el("div", { class: "muted small" }, meta)),
          el("span", { style: "display: flex; align-items: center; gap: 6px" }, renBtn, discBtn),
        );
        return row;
      }),
    ),
  );
}

function csv(events: LogEvent[], h: Household): string {
  const d = derive(events);
  const names = new Map(h.caregivers.map((c) => [c.id, c.name]));
  const babies = h.babies ?? [{ id: h.baby_id, name: h.baby_name, birth_date: h.birth_date }];
  const child = (id: string) => babies.find((b) => b.id === id);
  const bottleFor = (id: string) => child(id)?.bottle_ml ?? h.bottle_ml ?? 120;
  const esc = (s: string) => (/[",\n]/.test(s) ? `"${s.replaceAll('"', '""')}"` : s);
  const lines = ["occurred_at,child,type,details,ml,logged_by,surface,input,transcript,confidence_tier"];
  for (const e of d.effective) {
    if (d.status.get(e.id) !== "active") continue;
    const f = e.fields;
    const ml = typeof f.consumed_ml === "number" ? f.consumed_ml : typeof f.consumed_fraction === "number" ? Math.round(f.consumed_fraction * bottleFor(e.baby_id)) : null;
    const details = Object.keys(f).sort().map((k) => `${k}=${f[k]}`).join(" ");
    const cols = [new Date(e.occurred_at).toISOString(), child(e.baby_id)?.name ?? h.baby_name, e.type, details, ml === null ? "" : String(Math.trunc(ml)), names.get(e.logged_by) ?? "someone",
      e.provenance.surface, e.provenance.input, e.provenance.raw_transcript ?? "", e.provenance.confidence_tier ?? ""];
    lines.push(cols.map(esc).join(","));
  }
  return lines.join("\n") + "\n";
}

function dataPanel(h: Household) {
  const exportBtn = el("button", { class: "btn secondary", type: "button" }, "Export CSV");
  const exportNote = el("p", { class: "muted small", style: "margin: 8px 0 0" }, "Every active entry, in the same format as the app's export.");
  exportBtn.addEventListener("click", async () => {
    exportBtn.disabled = true;
    try {
      const blob = new Blob([csv(await allEvents(h.id), h)], { type: "text/csv" });
      const a = el("a", { href: URL.createObjectURL(blob), download: `${children(h).length > 1 ? h.name : h.baby_name}-log.csv` });
      a.click();
      setTimeout(() => URL.revokeObjectURL(a.href), 1000);
    } catch (e) {
      alert((e as Error).message);
    } finally {
      exportBtn.disabled = false;
    }
  });

  const word = confirmWord(h);
  const confirmInput = el("input", { type: "text", placeholder: `Type ${word}`, "aria-label": `Type ${word} to confirm`, autocomplete: "off" });
  const del = el("button", { class: "btn danger", type: "button", disabled: true }, "Delete account & data");
  confirmInput.addEventListener("input", () => (del.disabled = confirmInput.value.trim() !== word));
  del.addEventListener("click", async () => {
    del.disabled = true;
    try {
      // Storage only deletes through its API: remove the capture audio and photos first, then the rows.
      // Only the owner deletes the household; anyone else just leaves it (delete_household), its files stay.
      const session0 = await currentSession();
      const owner = (h.caregivers.find((c) => c.id === session0?.user.id)?.access ?? "owner") === "owner";
      const bucket = supabase.storage.from("weehours");
      for (const folder of owner ? [h.id, `${h.id}/photos`] : []) {
        for (let page = 0; page < 100; page++) {
          const { data: files, error: listErr } = await bucket.list(folder, { limit: 1000 });
          if (listErr) throw new Error(listErr.message);
          const names = (files ?? []).filter((f) => f.id).map((f) => `${folder}/${f.name}`);
          if (!names.length) break;
          const { error: rmErr } = await bucket.remove(names);
          if (rmErr) throw new Error(rmErr.message);
        }
      }
      await rpc("delete_household");
      // then the login itself (the Worker holds the key that can delete it)
      const session = await currentSession();
      const res = await fetch("/api/account/delete", { method: "POST", headers: { Authorization: `Bearer ${session?.access_token ?? ""}` }, body: "{}" });
      if (!res.ok) throw new Error(((await res.json().catch(() => ({}))) as { error?: string }).error ?? "Couldn't delete your account.");
      await forgetPhotos();
      await supabase.auth.signOut({ scope: "local" });
      show(el("div", { class: "panel signin" }, el("h1", { style: "font-size: 28px" }, "Deleted"), el("p", { class: "muted" }, "Your Wee Hours account, your household's log, photos, voice captures and access tokens have been deleted from our servers. Entries still on a phone stay there until you delete the app or its data.")));
    } catch (e) {
      alert((e as Error).message);
      del.disabled = false;
    }
  });

  return [
    el("div", { class: "panel" }, el("h2", {}, "Your data"), el("div", { style: "margin-top: 12px" }, exportBtn), exportNote),
    el(
      "div",
      { class: "panel danger-zone" },
      el("h2", {}, "Delete account & data"),
      el("p", { class: "muted small" }, `This permanently deletes ${children(h).length > 1 ? "every child's" : `${h.baby_name}'s`} log, photos, voice captures, invites and access tokens for everyone in the household, and then your Wee Hours account. If you aren't the household's owner, it only takes you out of the household: its log stays with the others. Other HEJI apps you sign in to with the same account aren't affected. It can't be undone. Type `, el("b", {}, word), " to confirm."),
      el("div", { class: "row" }, el("div", { style: "flex: 1; min-width: 200px" }, confirmInput), del),
    ),
  ];
}

// ------------------------------------------------------------------ page

async function loadTokens(): Promise<Token[]> {
  const { data, error } = await supabase.from("access_tokens").select("id, name, scope, created_at, last_used_at, revoked_at").order("created_at", { ascending: false });
  if (error) throw new Error(error.message);
  return data as Token[];
}

async function render() {
  show(spinner());
  const session = await currentSession();
  if (!session) {
    show(signInView({ title: "Your account", message: "Sign in to manage AI assistant access, export your log or delete your data.", redirectTo: location.href, onSignedIn: render }));
    return;
  }

  const signOut = el("button", { class: "btn secondary small", type: "button", onclick: async () => { await forgetPhotos(); await supabase.auth.signOut({ scope: "local" }); render(); } }, "Sign out");
  const header = el("div", { class: "head", style: "display: flex; justify-content: space-between; align-items: center; gap: 12px; flex-wrap: wrap; margin-bottom: 20px" },
    el("div", {}, el("h1", { style: "font-size: 34px; margin: 0" }, "Account"), el("div", { class: "muted small" }, session.user.email ?? "")),
    signOut,
  );

  try {
    const h = await rpc<Household | null>("my_household");
    if (!h) {
      show(header, el("div", { class: "panel" }, el("h2", {}, "No household yet"), el("p", { class: "muted", style: "margin: 0" }, "Create your household in the Wee Hours iPhone app, or join your partner's with an invite code. Then come back here.")));
      return;
    }
    const since = new Date(Date.now() - 3 * DAY).toISOString();
    const [recent, pending, picks, tokens] = await Promise.all([
      supabase.from("events").select("*").eq("household_id", h.id).or(`occurred_at.gte.${since},logged_at.gte.${since}`).order("seq").limit(2000),
      supabase.from("captures").select("id", { count: "exact", head: true }).eq("household_id", h.id).eq("status", "pending"),
      supabase.from("captures").select("id", { count: "exact", head: true }).eq("household_id", h.id).eq("status", "needs_review"),
      loadTokens(),
    ]);
    if (recent.error) throw new Error(recent.error.message);
    if (pending.error) throw new Error(pending.error.message);
    if (picks.error) throw new Error(picks.error.message);
    const kids = children(h);
    const counts = kids.length === 1 ? { pendingCaptures: pending.count ?? 0, pendingPicks: picks.count ?? 0 } : {};
    const lines = kids.map((child) => ({ child, line: statusLine(status(derive((recent.data ?? []) as LogEvent[], child.id), counts), Date.now()) }));
    const grants = await grantsPanel(render).catch(() => null);
    show(header, householdPanel(h, lines), mcpServerPanel(), ...(grants ? [grants] : []), tokensPanel(tokens, render), ...dataPanel(h));
  } catch (e) {
    show(header, el("div", { class: "panel" }, el("p", { class: "error", style: "margin: 0" }, `Couldn't load your account: ${(e as Error).message}`)));
  }
}

supabase.auth.onAuthStateChange((event) => {
  if (event === "SIGNED_IN" && location.search.includes("code=")) history.replaceState(null, "", location.pathname);
});
render();

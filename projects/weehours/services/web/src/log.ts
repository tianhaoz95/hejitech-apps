// Log: Wee Hours on the web, everything the apps do except voice. Three tabs:
//   Now        tap logging for one child or everyone, live sessions (with photos), duty, the shift
//              note, entries that need details and possible duplicates
//   Timeline   entries by day with photos; edit, add photos, undo
//   Household  children, tracking, invites, your name and role, Pro status (loghousehold.ts)
// An account without a household creates one or joins with an invite code first.
// Entries go straight into weehours.events through RLS ("members append events"), as the phones
// write them, and a Realtime `changed` ping on weehours:<household> makes open phones sync at once
// (Presence.swift). The rules are in logmodel.ts.
import { derive, duration, status, statusLine, type Derived, type FieldValue, type LogEvent } from "@weehours/core";
import type { RealtimeChannel } from "@supabase/supabase-js";
import { currentSession, signInView, spinner, supabase } from "./supabase.ts";
import {
  access, bottleMl, children, describe, duty, edit, enabledCategories, entries, extraTypes, isExpected, latestShiftNote, nextSide,
  open, photosByEntry, resolve, shiftNote, stopTimed, switchTo, timeline, tint, undo, undoAll,
  type Child, type Entitlement, type ExtraType, type Household, type Photo, type Units, type Writer,
} from "./logmodel.ts";
import { btn, card, el, inline, localInput, numberInput, sheet, tileBtn, timeText, toast } from "./logui.ts";
import { addPhotos, deleteFile, photoButton, signedUrls, thumbs } from "./logphotos.ts";
import { editSheet } from "./logedit.ts";
import { householdView, setupView } from "./loghousehold.ts";

const root = document.getElementById("app")!;
/** On the landing page's address (index.html): without a session, show the landing page instead. */
const onHome = !!document.getElementById("app-shell");
const standalone = document.documentElement.classList.contains("standalone");
const DAY = 86_400_000;
const CHILD_KEY = "weehours.web.child";
const UNITS_KEY = "weehours.web.units";
const EVERYONE = "everyone";
const TABS = ["now", "timeline", "household"] as const;

type Tab = (typeof TABS)[number];

interface State {
  h: Household;
  w: Writer;
  me: string;
  email: string;
  events: LogEvent[];
  loadedDays: number;
  entitlement: Entitlement | null;
  tab: Tab;
  /** A child's id, or EVERYONE (every born child). */
  target: string;
  /** When the next entry happened; null is now. */
  when: Date | null;
  days: number;
  units: Units;
}

let state: State | null = null;
let channel: RealtimeChannel | null = null;
let staleWhileTyping = false;

function loadUnits(): Units {
  try {
    const u = JSON.parse(localStorage.getItem(UNITS_KEY) ?? "{}");
    return { weight: u.weight === "lb" ? "lb" : "kg", length: u.length === "in" ? "in" : "cm" };
  } catch {
    return { weight: "kg", length: "cm" };
  }
}

async function rpc<T>(fn: string): Promise<T> {
  const { data, error } = await supabase.rpc(fn);
  if (error) throw new Error(error.message);
  return data as T;
}

async function fetchEvents(householdId: string, days: number): Promise<LogEvent[]> {
  const since = new Date(Date.now() - days * DAY).toISOString();
  const out: LogEvent[] = [];
  for (let from = 0; ; from += 1000) {
    const { data, error } = await supabase.from("events").select("*").eq("household_id", householdId)
      .or(`occurred_at.gte.${since},logged_at.gte.${since}`).order("seq").range(from, from + 999);
    if (error) throw new Error(error.message);
    out.push(...(data as LogEvent[]));
    if (data.length < 1000 || out.length >= 50_000) return out;
  }
}

// ------------------------------------------------------------------ who we log for

const kids = (s: State) => children(s.h);
const born = (s: State) => kids(s).filter((c) => !isExpected(c));
const targets = (s: State): Child[] => (s.target === EVERYONE ? born(s) : kids(s).filter((c) => c.id === s.target));
const primary = (s: State): Child => targets(s)[0] ?? kids(s)[0];
const nameOf = (s: State, id: string | null | undefined) =>
  !id ? null : id === s.me ? "you" : s.h.caregivers.find((c) => c.id === id)?.name ?? "someone";

// ------------------------------------------------------------------ writing

/** Append entries, show them, tell the household's phones. */
async function write(rows: LogEvent[], said?: string, undoable = true) {
  const s = state!;
  if (!rows.length) return false;
  const { error } = await supabase.from("events").insert(rows);
  if (error) {
    toast(`Couldn't save: ${error.message}`);
    return false;
  }
  s.events.push(...rows);
  s.when = null;
  channel?.send({ type: "broadcast", event: "changed", payload: { caregiver: s.me } }).catch(() => undefined);
  draw();
  const data = rows.filter((r) => r.type !== "undo");
  const text = said ?? (data.length ? `${describe(data[0], s.units).title} logged${data.length > 1 ? ` for ${data.length}` : ""}` : "Undone");
  toast(text, undoable && data.length ? { label: "Undo", run: () => void write(data.map((r) => undo(s.w, s.h, r)), "Undone", false) } : undefined);
  return true;
}

/** Log one entry for whoever the Log-for bar names, at the chosen time. */
function log(type: string, fields: Record<string, FieldValue> = {}) {
  const s = state!;
  try {
    return write(entries(s.w, s.h, type, fields, targets(s).map((c) => c.id), s.when ?? new Date()));
  } catch (e) {
    toast((e as Error).message);
    return Promise.resolve(false);
  }
}

function requirePro(): boolean {
  if (access(state!.entitlement).pro) return true;
  toast("Photos need Wee Hours Pro. Buy it in the iPhone app for the whole household.");
  return false;
}

/** The button that adds pictures to an entry. */
const addPhoto = (target: LogEvent, label = "Photo", aria?: string) =>
  photoButton(label, "secondary small", requirePro, (files) => void attachPhotos(target, files), aria);

async function attachPhotos(target: LogEvent, files: File[]) {
  const s = state!;
  toast(files.length > 1 ? `Uploading ${files.length} photos…` : "Uploading photo…");
  try {
    const rows = await addPhotos(s.w, s.h, target, files);
    await write(rows, rows.length > 1 ? `${rows.length} photos added` : "Photo added");
  } catch (e) {
    toast((e as Error).message);
  }
}

function openPhoto(p: Photo) {
  const s = state!;
  const img = el("img", { alt: "Photo", class: "photo-full", width: String(p.width || 1024), height: String(p.height || 768) });
  void signedUrls([p.key]).then((m) => { const u = m.get(p.key); if (u) img.src = u; });
  const taken = new Date(p.takenAt).toLocaleString(undefined, { dateStyle: "medium", timeStyle: "short" });
  void sheet("Photo", (close) => [
    img,
    el("p", { class: "muted small" }, taken),
    el("div", { class: "row" },
      btn("Open full size", async () => { const u = (await signedUrls([p.key])).get(p.key); if (u) window.open(u, "_blank", "noopener"); }),
      btn("Remove photo", async () => {
        const e = s.events.find((x) => x.id === p.id);
        if (!e || !confirm("Remove this photo for everyone in the household?")) return;
        if (await write([undo(s.w, s.h, e)], "Photo removed", false)) { await deleteFile(p.key); close(); }
      }, "danger")),
  ]);
}

function editEntry(e: LogEvent) {
  const s = state!;
  void editSheet(e, kids(s), s.units, async (r) => {
    try {
      return await write([edit(s.w, s.h, e, r.fields, r.occurredAt, r.babyId)], "Saved");
    } catch (err) {
      toast((err as Error).message);
      return false;
    }
  });
}

// ------------------------------------------------------------------ top

function since(ms: number | undefined) {
  return ms === undefined ? "" : duration(Date.now() - ms);
}

function whenRow(s: State) {
  const presets: [string, number][] = [["Now", 0], ["10 min ago", 10], ["30 min ago", 30], ["1 h ago", 60]];
  const minutesAgo = s.when ? Math.round((Date.now() - s.when.getTime()) / 60_000) : 0;
  const custom = el("input", { type: "datetime-local", "aria-label": "Exact time", class: "when-input", max: localInput(new Date()) });
  if (s.when && !presets.some(([, m]) => m === minutesAgo)) custom.value = localInput(s.when);
  custom.addEventListener("change", () => {
    const d = custom.value ? new Date(custom.value) : null;
    s.when = d && d.getTime() <= Date.now() ? d : null;
    draw();
  });
  return el("div", { class: "when" },
    el("span", { class: "muted small" }, "When"),
    ...presets.map(([label, m]) => el("button", {
      type: "button", class: "chip", "aria-pressed": String(m === 0 ? !s.when : minutesAgo === m && !!s.when),
      onclick: () => { s.when = m ? new Date(Date.now() - m * 60_000) : null; draw(); },
    }, label)),
    custom);
}

function childRow(s: State) {
  const list = kids(s);
  if (list.length < 2) return null;
  const choose = (id: string) => () => { s.target = id; localStorage.setItem(CHILD_KEY, id); draw(); };
  return el("div", { class: "chips", role: "group", "aria-label": "Log for" },
    el("span", { class: "muted small" }, s.tab === "timeline" ? "Show" : "Log for"),
    ...list.map((c) => el("button", { type: "button", class: "chip", "aria-pressed": String(c.id === s.target), onclick: choose(c.id) }, c.name)),
    born(s).length > 1 && s.tab === "now" ? el("button", { type: "button", class: "chip", "aria-pressed": String(s.target === EVERYONE), onclick: choose(EVERYONE) }, "Everyone") : null);
}

function tabs(s: State) {
  const tab = (id: Tab, label: string) => el("button", {
    type: "button", role: "tab", "aria-selected": String(s.tab === id),
    onclick: () => { s.tab = id; history.replaceState(null, "", `#${id}`); draw(); },
  }, label);
  return el("div", { class: "tabs", role: "tablist" }, tab("now", "Now"), tab("timeline", "Timeline"), tab("household", "Household"));
}

// ------------------------------------------------------------------ Now

/** "Add photo" for an ongoing session or timed activity: the picture goes on the entry that started it. */
function livePhoto(s: State, startId: string | undefined, dAll: Derived) {
  const e = startId ? s.events.find((x) => x.id === startId) : undefined;
  if (!e) return null;
  const n = photosByEntry(dAll)(e).length;
  return addPhoto(e, n ? `Add photo · ${n}` : "Add photo");
}

function feedCard(s: State, d: Derived, dAll: Derived, on: Set<string>) {
  const o = open(d);
  const parts: Node[] = [];
  if (on.has("bottle")) {
    const size = bottleMl(s.h, primary(s));
    if (o.bottle) {
      const ml = numberInput("ml", { "aria-label": "Millilitres drunk" });
      parts.push(el("div", { class: "group" },
        el("div", { class: "sub live" }, el("span", {}, `Bottle going · ${since(o.bottle.start)}`), livePhoto(s, o.bottle.startEvent, dAll)),
        el("div", { class: "row" },
          ...([["All", 1], ["¾", 0.75], ["Half", 0.5], ["¼", 0.25]] as const).map(([label, f]) =>
            btn(label, () => void log("feed.bottle.finish", { consumed_fraction: f }), f === 1 ? "primary" : "secondary"))),
        inline("Finish with ml", [ml], () => ml.valueAsNumber > 0 && log("feed.bottle.finish", { consumed_ml: ml.valueAsNumber }))));
    } else {
      const ml = numberInput(`${size}`, { "aria-label": "Bottle millilitres" });
      parts.push(el("div", { class: "group" },
        el("div", { class: "sub" }, "Bottle"),
        el("div", { class: "row" },
          btn("Start bottle", () => void log("feed.bottle.start", {}), "primary"),
          btn(`Bottle · ${size} ml`, () => void log("feed.bottle.single", { consumed_ml: size }))),
        inline("Log bottle", [ml, el("span", { class: "muted small" }, "ml")], () => log("feed.bottle.single", { consumed_ml: ml.valueAsNumber > 0 ? ml.valueAsNumber : size }))));
    }
  }
  if (on.has("breast")) {
    if (o.breast) {
      const to = switchTo(o.breast);
      parts.push(el("div", { class: "group" },
        el("div", { class: "sub live" }, el("span", {}, `Nursing${o.breast.sides.at(-1) ? ` ${o.breast.sides.at(-1)}` : ""} · ${since(o.breast.start)}`), livePhoto(s, o.breast.startEvent, dAll)),
        el("div", { class: "row" },
          btn(`Switch to ${to}`, () => void log("feed.breast.switch", { side: to })),
          btn("Finish nursing", () => void log("feed.breast.finish", {}), "primary"))));
    } else {
      const next = nextSide(d);
      parts.push(el("div", { class: "group" },
        el("div", { class: "sub" }, `Breastfeeding · ${next} next`),
        el("div", { class: "row" },
          ...(["left", "right"] as const).map((side) => btn(`Start ${side}`, () => void log("feed.breast.start", { side }), side === next ? "primary" : "secondary")))));
    }
  }
  if (on.has("solids")) {
    const food = el("input", { type: "text", placeholder: "What did they eat?", "aria-label": "Food", maxlength: "120" });
    parts.push(el("div", { class: "group" }, el("div", { class: "sub" }, "Solids"),
      inline("Log solids", [food], () => !!food.value.trim() && log("feed.solids", { food: food.value.trim() }))));
  }
  if (on.has("pumping")) {
    const ml = numberInput("ml", { "aria-label": "Pumped millilitres" });
    parts.push(el("div", { class: "group" }, el("div", { class: "sub" }, "Pump"),
      inline("Log pump", [ml, el("span", { class: "muted small" }, "ml")], () => ml.valueAsNumber > 0 && log("pump", { amount_ml: ml.valueAsNumber }))));
  }
  return parts.length ? card("Feeding", "feed", ...parts) : null;
}

function diaperCard(on: Set<string>) {
  if (!on.has("diaper")) return null;
  return card("Diaper", "diaper", el("div", { class: "tiles" },
    tileBtn("Wet", "diaper", () => void log("diaper", { kind: "wet" })),
    tileBtn("Dirty", "diaper", () => void log("diaper", { kind: "dirty" })),
    tileBtn("Both", "diaper", () => void log("diaper", { kind: "both" })),
    tileBtn("Dry", "diaper", () => void log("diaper", { kind: "dry" }))));
}

function sleepCard(s: State, d: Derived, dAll: Derived, on: Set<string>) {
  if (!on.has("sleep")) return null;
  const o = open(d);
  return card("Sleep", "sleep", o.sleep
    ? el("div", {}, el("div", { class: "tiles" }, tileBtn("Woke up", "sleep", () => void log("sleep.end", {}), `asleep ${since(o.sleep.start)}`)),
        el("div", { class: "row", style: "margin-top: 10px" }, livePhoto(s, o.sleep.startEvent, dAll)))
    : el("div", { class: "tiles" }, tileBtn("Fell asleep", "sleep", () => void log("sleep.start", {}))));
}

function growthCard(s: State, on: Set<string>) {
  if (!on.has("growth")) return null;
  const u = s.units;
  const setUnits = (next: Partial<Units>) => { s.units = { ...u, ...next }; localStorage.setItem(UNITS_KEY, JSON.stringify(s.units)); draw(); };
  const unitSelect = (value: string, options: string[], onchange: (v: string) => void, label: string) => {
    const sel = el("select", { "aria-label": label }, ...options.map((o) => el("option", { value: o, selected: o === value }, o)));
    sel.addEventListener("change", () => onchange(sel.value));
    return sel;
  };
  const weight = numberInput(u.weight === "kg" ? "4.2" : "9.3", { "aria-label": "Weight" });
  const height = numberInput(u.length === "cm" ? "55" : "21.5", { "aria-label": "Height" });
  const head = numberInput(u.length === "cm" ? "38" : "15", { "aria-label": "Head size" });
  const cm = (v: number) => (u.length === "in" ? v * 2.54 : v);
  return card("Growth", "other",
    el("div", { class: "group" }, el("div", { class: "sub" }, "Weight"),
      inline("Log weight", [weight, unitSelect(u.weight, ["kg", "lb"], (v) => setUnits({ weight: v as Units["weight"] }), "Weight unit")],
        () => weight.valueAsNumber > 0 && log("weight", { grams: Math.round(u.weight === "lb" ? weight.valueAsNumber * 453.592 : weight.valueAsNumber * 1000) }))),
    el("div", { class: "group" }, el("div", { class: "sub" }, "Height and head size"),
      inline("Log height", [height, unitSelect(u.length, ["cm", "in"], (v) => setUnits({ length: v as Units["length"] }), "Length unit")],
        () => height.valueAsNumber > 0 && log("height", { height_cm: Number(cm(height.valueAsNumber).toFixed(1)) })),
      inline("Log head size", [head, el("span", { class: "muted small" }, u.length)],
        () => head.valueAsNumber > 0 && log("head", { head_cm: Number(cm(head.valueAsNumber).toFixed(1)) }))));
}

/** A care, health or activity type, from its spec fields (CareView.swift's one tap, menu or sheet). */
function extraTile(s: State, t: ExtraType, d: Derived, dAll: Derived): Node {
  const going = open(d).timed.get(t.id);
  if (t.timed) {
    const minutes = t.fields.find((f) => f.key === "minutes");
    return el("div", { class: "extra" },
      el("div", { class: `sub${going ? " live" : ""}` }, el("span", {}, going ? `${t.label} · ${since(Date.parse(going.occurred_at))}` : t.label), going ? livePhoto(s, going.id, dAll) : null),
      going
        ? el("div", { class: "row" }, btn("Stop", () => {
            const rows = targets(s).map((c) => open(derive(s.events, c.id)).timed.get(t.id)).filter((x): x is LogEvent => !!x).map((x) => stopTimed(s.w, s.h, x, new Date()));
            void write(rows);
          }, "primary"))
        : el("div", { class: "row" },
            btn("Start", () => void log(t.id, { ongoing: true }), "primary"),
            ...(minutes?.presets ?? []).map((m) => btn(`${m} min`, () => void log(t.id, { minutes: m })))));
  }
  if (!t.fields.length) return el("div", { class: "extra" }, el("div", { class: "sub" }, t.label), el("div", { class: "row" }, btn(`Log ${t.label.toLowerCase()}`, () => void log(t.id, {}))));
  const single = t.fields.length === 1 && t.fields[0].kind === "choice" ? t.fields[0] : null;
  if (single) {
    return el("div", { class: "extra" }, el("div", { class: "sub" }, t.label),
      el("div", { class: "row" }, ...(single.options ?? []).map((o) => btn(o.label, () => void log(t.id, { [single.key]: o.key })))));
  }
  const inputs = t.fields.map((f) => {
    const label = f.label ?? f.key;
    if (f.kind === "choice") {
      return el("select", { "aria-label": label, "data-key": f.key },
        el("option", { value: "" }, f.required ? label : `${label} (optional)`), ...(f.options ?? []).map((o) => el("option", { value: o.key }, o.label)));
    }
    if (f.kind === "number") {
      const unit = f.unit === "celsius" ? "°C" : f.unit === "minutes" ? "min" : "";
      return numberInput(unit ? `${label} (${unit})` : label, { "aria-label": label, "data-key": f.key, step: f.unit === "celsius" ? "0.1" : "any" });
    }
    return el("input", { type: "text", placeholder: f.required ? label : `${label} (optional)`, "aria-label": label, "data-key": f.key, maxlength: "120" });
  });
  return el("div", { class: "extra" }, el("div", { class: "sub" }, t.label), inline(`Log ${t.label.toLowerCase()}`, inputs, () => {
    const fields: Record<string, FieldValue> = {};
    for (const i of inputs as (HTMLInputElement | HTMLSelectElement)[]) {
      const key = i.dataset.key!;
      if (i instanceof HTMLInputElement && i.type === "number") { if (i.valueAsNumber > 0) fields[key] = i.valueAsNumber; }
      else if (i.value.trim()) fields[key] = i.value.trim();
    }
    return log(t.id, fields);
  }));
}

function extrasCards(s: State, d: Derived, dAll: Derived) {
  const types = extraTypes(s.h);
  const names: Record<string, string> = { care: "Care", health: "Health", activity: "Activities" };
  return [...new Set(types.map((t) => t.group))].map((g) => card(names[g] ?? "More", "other", ...types.filter((t) => t.group === g).map((t) => extraTile(s, t, d, dAll))));
}

function pregnancyCard() {
  const count = numberInput("Movements", { "aria-label": "Movements counted", step: "1" });
  const minutes = numberInput("Minutes", { "aria-label": "Minutes it took", step: "1" });
  return card("Movements", "other",
    el("div", { class: "tiles" }, tileBtn("Baby moved", "other", () => void log("movement", {}))),
    el("div", { class: "group" }, el("div", { class: "sub" }, "Kick count"),
      inline("Log count", [count, minutes], () => {
        if (!(count.valueAsNumber > 0)) return false;
        return log("kick_count", { count: Math.round(count.valueAsNumber), ...(minutes.valueAsNumber > 0 ? { minutes: Math.round(minutes.valueAsNumber) } : {}) });
      })),
    el("p", { class: "muted small", style: "margin: 10px 0 0" }, "If your baby's movements change or slow down, call your midwife or maternity unit straight away."));
}

function noteCard() {
  const text = el("textarea", { rows: "2", placeholder: "A note for the log", "aria-label": "Note", maxlength: "500" });
  const form = el("form", { class: "notebox" }, text, el("button", { class: "btn secondary small", type: "submit" }, "Add note"));
  form.addEventListener("submit", async (ev) => {
    ev.preventDefault();
    if (!text.value.trim()) return;
    const s = state!;
    try {
      if (await write(entries(s.w, s.h, "note", { transcript: text.value.trim() }, [primary(s).id], s.when ?? new Date()))) form.reset();
    } catch (e) {
      toast((e as Error).message);
    }
  });
  return card("Note", "other", form);
}

/** Duty and the shift note: household-wide, like the phone's handoff card. */
function shiftCard(s: State, dAll: Derived) {
  const onDuty = dAll.duty?.caregiver ?? null;
  const others = s.h.caregivers.filter((c) => c.id !== s.me);
  const note = latestShiftNote(dAll);
  const text = el("textarea", { rows: "2", placeholder: "For whoever takes over: how the last hours went, what's next", "aria-label": "Shift note", maxlength: "500" });
  const form = el("form", { class: "notebox" }, text, el("button", { class: "btn secondary small", type: "submit" }, "Leave shift note"));
  form.addEventListener("submit", async (ev) => {
    ev.preventDefault();
    if (text.value.trim() && (await write([shiftNote(s.w, s.h, text.value)], "Shift note saved"))) form.reset();
  });
  return card("Shift", "sleep",
    el("div", { class: "sub" }, onDuty ? `On duty: ${nameOf(s, onDuty)} · since ${timeText(new Date(dAll.duty!.since).toISOString())}` : "Nobody is on duty"),
    el("div", { class: "row" },
      onDuty !== s.me ? btn("I'm on duty", () => void write([duty(s.w, s.h, s.me)], "You're on duty"), "primary") : null,
      ...others.filter((c) => c.id !== onDuty).map((c) => btn(`Hand to ${c.name}`, () => void write([duty(s.w, s.h, c.id)], `${c.name} is on duty`))),
      onDuty ? btn("End duty", () => void write([duty(s.w, s.h, null)], "Duty ended")) : null),
    note ? el("div", { class: "shiftnote" }, el("div", { class: "muted small" }, `Shift note from ${nameOf(s, note.logged_by)} · ${timeText(note.occurred_at)}`), el("div", {}, String(note.fields.transcript ?? ""))) : null,
    el("div", { style: "margin-top: 12px" }, form));
}

/** Entries waiting on something: a tilt-logged entry without its details, possible duplicates. */
function reviewCard(s: State, d: Derived) {
  const needs = d.effective.filter((e) => d.status.get(e.id) === "active" && e.fields.needs_details === true);
  const byId = new Map(d.all.map((e) => [e.id, e]));
  const dups = d.duplicates.map((x) => [byId.get(x.original), byId.get(x.duplicate)] as const).filter((p): p is readonly [LogEvent, LogEvent] => !!p[0] && !!p[1]);
  if (!needs.length && !dups.length) return null;
  const who = (e: LogEvent) => `${timeText(e.occurred_at)} by ${nameOf(s, e.logged_by)}`;
  return card("To review", "feed",
    ...needs.map((e) => el("div", { class: "review" }, el("span", {}, `${describe(e, s.units).title} at ${who(e)} needs details`), btn("Add details", () => editEntry(e), "primary small"))),
    ...dups.map(([a, b]) => el("div", { class: "review" },
      el("span", {}, `${describe(a, s.units).title} logged twice? At ${who(a)}, and at ${who(b)}`),
      el("div", { class: "row" },
        btn("Same one: merge", () => void write([resolve(s.w, s.h, a.id, b.id, true, b.baby_id)], "Merged"), "primary small"),
        btn("Keep both", () => void write([resolve(s.w, s.h, a.id, b.id, false, b.baby_id)], "Kept both"), "secondary small")))));
}

function nowView(s: State, dAll: Derived): (Node | string)[] {
  const child = primary(s);
  const d = derive(s.events, child.id);
  const on = new Set(enabledCategories(s.h));
  const lines = targets(s).map((c) => el("div", { class: "status-line", "data-child": c.id },
    targets(s).length > 1 ? el("span", { class: "muted" }, `${c.name}: `) : null,
    el("span", {}, statusLine(status(derive(s.events, c.id)), Date.now()))));
  const cards = isExpected(child)
    ? [pregnancyCard()]
    : [feedCard(s, d, dAll, on), diaperCard(on), sleepCard(s, d, dAll, on), growthCard(s, on), ...extrasCards(s, d, dAll)];
  return [
    childRow(s) ?? "",
    el("div", { class: "panel statuspanel" }, ...lines, whenRow(s)),
    el("div", { class: "logcards" }, reviewCard(s, d) ?? "", ...cards.filter((c): c is HTMLDivElement => !!c), noteCard(), shiftCard(s, dAll)),
  ];
}

// ------------------------------------------------------------------ Timeline

function timelineView(s: State, dAll: Derived): (Node | string)[] {
  const child = primary(s);
  const d = derive(s.events, child.id);
  const items = timeline(d, Date.now() - s.days * DAY);
  const photos = photosByEntry(dAll);
  const dayKey = (iso: string) => new Date(iso).toDateString();
  const dayLabel = (iso: string) => {
    const k = dayKey(iso);
    if (k === new Date().toDateString()) return "Today";
    if (k === new Date(Date.now() - DAY).toDateString()) return "Yesterday";
    return new Date(iso).toLocaleDateString(undefined, { weekday: "long", month: "short", day: "numeric" });
  };
  const rows: Node[] = [];
  let lastDay = "";
  for (const e of items) {
    if (dayKey(e.occurred_at) !== lastDay) {
      lastDay = dayKey(e.occurred_at);
      rows.push(el("div", { class: "tl-day" }, dayLabel(e.occurred_at)));
    }
    const { title, detail } = describe(e, s.units);
    const by = e.logged_by === s.me ? null : nameOf(s, e.logged_by);
    const dup = d.status.get(e.id) === "duplicate_unresolved";
    rows.push(el("div", { class: `tl ${tint(e.type)}` },
      el("time", { datetime: e.occurred_at }, timeText(e.occurred_at)),
      el("div", { class: "what" },
        el("div", {}, el("b", {}, title), dup ? el("span", { class: "pill", style: "margin-left: 8px" }, "duplicate?") : null,
          e.fields.needs_details === true ? el("span", { class: "pill write", style: "margin-left: 8px" }, "needs details") : null),
        detail || by ? el("div", { class: "muted small" }, [detail, by && `by ${by}`].filter(Boolean).join(" · ")) : null,
        thumbs(photos(e), openPhoto)),
      el("div", { class: "tl-actions" },
        btn("Edit", () => editEntry(e), "secondary small"),
        addPhoto(e, "Photo", `Add a photo to ${title}`),
        btn("Undo", () => void write(undoAll(s.w, s.h, dAll, e), `${title} undone`, false), "secondary small"))));
  }
  const range = el("select", { "aria-label": "How far back" },
    ...([[1, "Last 24 hours"], [3, "3 days"], [7, "7 days"], [30, "30 days"]] as const).map(([v, t]) => el("option", { value: String(v), selected: v === s.days }, t)));
  range.addEventListener("change", async () => {
    s.days = Number(range.value);
    if (s.days > s.loadedDays) {
      root.append(spinner());
      s.events = await fetchEvents(s.h.id, s.days);
      s.loadedDays = s.days;
    }
    draw();
  });
  return [
    childRow(s) ?? "",
    el("div", { class: "panel" },
      el("div", { class: "head" }, el("h2", {}, kids(s).length > 1 ? `${child.name}'s timeline` : "Timeline"), range),
      rows.length ? el("div", { class: "tl-list" }, ...rows) : el("p", { class: "muted", style: "margin: 0" }, "Nothing logged in this time."),
      el("p", { class: "muted small", style: "margin: 14px 0 0" }, "Undo takes an entry back for everyone. Photos stay with an entry when you edit it.")),
  ];
}

// ------------------------------------------------------------------ page

function draw() {
  const s = state;
  if (!s) return;
  staleWhileTyping = false;
  const list = kids(s);
  if (s.target !== EVERYONE && !list.some((c) => c.id === s.target)) s.target = (list.find((c) => !isExpected(c)) ?? list[0]).id;
  if (s.target === EVERYONE && (born(s).length < 2 || s.tab !== "now")) s.target = born(s)[0]?.id ?? list[0].id;
  const dAll = derive(s.events);
  const head = el("div", { class: "loghead" },
    el("div", {}, el("h1", {}, list.length > 1 ? s.h.name : list[0].name), el("div", { class: "muted small" }, s.email)),
    btn("Sign out", async () => { await supabase.auth.signOut({ scope: "local" }); channel?.unsubscribe(); channel = null; state = null; render(); }, "secondary small"));
  const body = s.tab === "now" ? nowView(s, dAll)
    : s.tab === "timeline" ? timelineView(s, dAll)
    : householdView({ h: s.h, me: s.me, entitlement: s.entitlement, reload: () => refresh(true) });
  root.replaceChildren(head, tabs(s), ...body);
}

/** Reload from the server: after someone else wrote (waits while the user types), or a change here (`now`). */
async function refresh(now = false) {
  const s = state;
  if (!s) return;
  try {
    const [h, events, entitlement] = await Promise.all([rpc<Household | null>("my_household"), fetchEvents(s.h.id, s.loadedDays), rpc<Entitlement | null>("my_entitlement")]);
    if (!h || h.id !== s.h.id) return render();
    s.h = h;
    s.events = events;
    s.entitlement = entitlement;
    const a = document.activeElement;
    const typing = (a instanceof HTMLInputElement || a instanceof HTMLTextAreaElement || a instanceof HTMLSelectElement) && !!a.value && a.type !== "checkbox";
    if (now || (!typing && !document.querySelector("dialog[open]"))) draw();
    else staleWhileTyping = true;
  } catch {
    /* offline for a moment: the next ping or tick tries again */
  }
}

async function render() {
  root.replaceChildren(spinner());
  const session = await currentSession();
  if (!session && onHome && !standalone) {
    document.documentElement.classList.remove("app-mode");
    root.replaceChildren();
    return;
  }
  if (!session) {
    root.replaceChildren(signInView({ title: "Wee Hours", message: "Sign in to log from your browser, with the same account as in the app.", redirectTo: location.href, onSignedIn: render }));
    return;
  }
  try {
    const h = await rpc<Household | null>("my_household");
    if (!h) {
      root.replaceChildren(...setupView({ me: session.user.id, email: session.user.email ?? "", reload: render }));
      return;
    }
    const list = children(h);
    const saved = localStorage.getItem(CHILD_KEY);
    const [events, entitlement] = await Promise.all([fetchEvents(h.id, 3), rpc<Entitlement | null>("my_entitlement").catch(() => null)]);
    state = {
      h, me: session.user.id, email: session.user.email ?? "",
      w: { householdId: h.id, userId: session.user.id },
      events, loadedDays: 3, entitlement,
      tab: TABS.find((t) => location.hash === `#${t}`) ?? "now",
      target: saved && (saved === EVERYONE || list.some((c) => c.id === saved)) ? saved : (list.find((c) => !isExpected(c)) ?? list[0]).id,
      when: null, days: 1, units: loadUnits(),
    };
    draw();
    channel?.unsubscribe();
    channel = supabase.channel(`weehours:${h.id.toLowerCase()}`, { config: { broadcast: { self: false } } })
      .on("broadcast", { event: "changed" }, () => void refresh())
      .subscribe();
  } catch (e) {
    root.replaceChildren(el("div", { class: "panel" }, el("p", { class: "error", style: "margin: 0" }, `Couldn't load your log: ${(e as Error).message}`)));
  }
}

// Durations in the status lines move on; a missed ping is caught up every two minutes.
setInterval(() => {
  const s = state;
  if (!s) return;
  for (const line of document.querySelectorAll<HTMLElement>(".status-line[data-child]")) {
    line.lastElementChild!.textContent = statusLine(status(derive(s.events, line.dataset.child!)), Date.now());
  }
}, 30_000);
setInterval(() => void refresh(), 120_000);
document.addEventListener("visibilitychange", () => { if (document.visibilityState === "visible") void refresh(); });
document.addEventListener("focusout", () => {
  if (staleWhileTyping) setTimeout(() => { if (staleWhileTyping && !(document.activeElement instanceof HTMLInputElement) && !document.querySelector("dialog[open]")) draw(); }, 200);
});
window.addEventListener("hashchange", () => {
  const t = TABS.find((x) => location.hash === `#${x}`);
  if (state && t) { state.tab = t; draw(); }
});

supabase.auth.onAuthStateChange((event) => {
  if (event === "SIGNED_IN" && location.search.includes("code=")) history.replaceState(null, "", location.pathname);
});
render();

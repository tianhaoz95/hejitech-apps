// Log: Wee Hours on the web, everything the apps do except voice. Three tabs:
//   Now        tap logging for one child or everyone, live sessions (with photos), duty, the shift
//              note, entries that need details and possible duplicates
//   Timeline   entries by day with photos; edit, add photos, undo
//   Household  children, tracking, invites, your name and role, Pro status (loghousehold.ts)
// An account without a household creates one or joins with an invite code first.
// Entries go straight into weehours.events through RLS ("members append events"), as the phones
// write them, and a Realtime `changed` ping on weehours:<household> makes open phones sync at once
// (Presence.swift). The rules are in logmodel.ts.
import { t, dur, statusText, locale, sideText } from "./logi18n.ts";
import { derive, duration, sideStretches, status, statusLine, type Derived, type Session, type Status, type FieldValue, type LogEvent } from "@weehours/core";
import type { RealtimeChannel } from "@supabase/supabase-js";
import { currentSession, signInView, spinner, supabase } from "./supabase.ts";
import {
  access, bottleMl, can, children, describe, mayChange, duty, edit, enabledCategories, entries, extraTypes, isExpected, latestShiftNote, nextSide,
  open, photosByEntry, resolve, shiftNote, stopTimed, switchTo, timeline, tint, undo, undoAll,
  type Child, type Entitlement, type ExtraType, type Household, type Photo, type Units, type Writer, reviseNursing, type NursingStep } from "./logmodel.ts";
import { action, btn, chipBtn, el, iconBtn, localInput, numberInput, sheet, tile, timeText, toast } from "./logui.ts";
import { categoryIcon, icon, typeIcon } from "./logicons.ts";
import { addPhotos, clearPhotoCache, deleteFile, photoButton, photoUrls, thumbs } from "./logphotos.ts";
import { editSheet, nursingSheet } from "./logedit.ts";
import { teeth, toothAge, toothChart, toothColor, toothStates } from "./logteeth.ts";
import { householdView, setupView } from "./loghousehold.ts";
import { avatarEl } from "./logavatars.ts";
import { checkReminders, expectedFeedInterval, planReminders } from "./logreminders.ts";
import { dayRows, delta, rhythm, rhythmOn, type Mark } from "./logrhythm.ts";
import { leaveSheet, parentHold, simpleOn, usualBottleLength } from "./logsimple.ts";

const root = document.getElementById("app")!;
/** On the landing page's address (index.html): without a session, show the landing page instead. */
const onHome = !!document.getElementById("app-shell");
const standalone = document.documentElement.classList.contains("standalone");
const DAY = 86_400_000;
const CHILD_KEY = "weehours.web.child";
const UNITS_KEY = "weehours.web.units";
const EVERYONE = "everyone";
const TABS = ["now", "timeline", "household"] as const;
/** #settings, the app's name for the tab, opens it too. */
const tabFromHash = (): Tab | undefined => (location.hash === "#settings" ? "household" : TABS.find((t) => location.hash === `#${t}`));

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
  /** Today vs yesterday: how many days back the card is swiped (0 is today). */
  rhythmBack?: number;
  /** Timeline as a list of entries, or as Days: one 24-hour row per day, newest first. */
  tlView?: "list" | "days";
  /** How many rows the Days view shows; "Show more days" adds two weeks. */
  daysShown?: number;
  /** Where the Days box is scrolled, kept across redraws (sync, the clock tick). */
  daysScroll?: number;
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
  !id ? null : id === s.me ? t("you") : s.h.caregivers.find((c) => c.id === id)?.name ?? t("someone");

// ------------------------------------------------------------------ writing

/** A nursing feed's left/right make-up as one line: each stretch in order, as long as it lasted. */
function sidesBar(parts: { side: string; ms: number }[]) {
  const total = parts.reduce((a, p) => a + p.ms, 0);
  if (!total) return null;
  const said = parts.map((p) => `${sideText(p.side)} ${dur(p.ms)}`).join(" → ");
  return el("span", { class: "sidesbar", role: "img", "aria-label": said, title: said },
    ...parts.map((p) => { const b = el("span", { class: `side-${p.side}` }); b.style.flexGrow = String(Math.max(p.ms / total, 0.02)); return b; }));
}

/** Append entries, show them, tell the household's phones. */
async function write(rows: LogEvent[], said?: string, undoable = true) {
  const s = state!;
  if (!rows.length) return false;
  const { error } = await supabase.from("events").insert(rows);
  if (error) {
    toast(t("Couldn't save: {m}", { m: error.message }));
    return false;
  }
  s.events.push(...rows);
  s.when = null;
  channel?.send({ type: "broadcast", event: "changed", payload: { caregiver: s.me } }).catch(() => undefined);
  draw();
  const data = rows.filter((r) => r.type !== "undo");
  const what = data.length ? describe(data[0], s.units).title : "";
  const text = said ?? (!data.length ? t("Undone") : data.length > 1 ? t("{what} logged for {n}", { what, n: data.length }) : t("{what} logged", { what }));
  toast(text, undoable && data.length ? { label: t("Undo"), run: () => void write(data.map((r) => undo(s.w, s.h, r)), t("Undone"), false) } : undefined);
  return true;
}

/** Log one entry for whoever the Log-for bar names, at the chosen time. */
function log(type: string, fields: Record<string, FieldValue> = {}, at?: Date) {
  const s = state!;
  try {
    return write(entries(s.w, s.h, type, fields, targets(s).map((c) => c.id), at ?? s.when ?? new Date()));
  } catch (e) {
    toast((e as Error).message);
    return Promise.resolve(false);
  }
}

function requirePro(): boolean {
  if (!can(state!.h, state!.me, "photos")) { toast(t("The household's owner hasn't allowed you to add photos.")); return false; }
  if (access(state!.entitlement).pro) return true;
  toast(t("Photos need Wee Hours Pro. Buy it in the iPhone app for the whole household."));
  return false;
}

/** The button that adds pictures to an entry. */
const addPhoto = (target: LogEvent, label: string | Node, cls: string, aria?: string) =>
  photoButton(label, cls, requirePro, (files) => void attachPhotos(target, files), aria);

async function attachPhotos(target: LogEvent, files: File[]) {
  const s = state!;
  toast(files.length > 1 ? t("Uploading {n} photos…", { n: files.length }) : t("Uploading photo…"));
  try {
    const rows = await addPhotos(s.w, s.h, target, files);
    await write(rows, rows.length > 1 ? t("{n} photos added", { n: rows.length }) : t("Photo added"));
  } catch (e) {
    toast((e as Error).message);
  }
}

function openPhoto(p: Photo) {
  const s = state!;
  const img = el("img", { alt: "Photo", class: "photo-full", width: String(p.width || 1024), height: String(p.height || 768) });
  void photoUrls([p.key]).then((m) => { const u = m.get(p.key); if (u) img.src = u; });
  const taken = new Date(p.takenAt).toLocaleString(locale(), { dateStyle: "medium", timeStyle: "short" });
  const own = s.events.find((x) => x.id === p.id);
  const removable = !!own && mayChange(s.h, s.me, s.events, own);
  void sheet(t("Photo"), (close) => [
    img,
    el("p", { class: "muted small" }, taken),
    el("div", { class: "row" },
      btn(t("Open full size"), async () => { const u = (await photoUrls([p.key])).get(p.key); if (u) window.open(u, "_blank"); }),
      !removable ? null : btn(t("Remove photo"), async () => {
        const e = s.events.find((x) => x.id === p.id);
        if (!e || !confirm(t("Remove this photo for everyone in the household?"))) return;
        if (await write([undo(s.w, s.h, e)], t("Photo removed"), false)) { await deleteFile(p.key); close(); }
      }, "danger")),
  ]);
}

function editEntry(e: LogEvent) {
  const s = state!;
  // a nursing feed opens whole: its start, switches and finish, from any of its entries
  const feed = e.type.startsWith("feed.breast")
    ? derive(s.events, e.baby_id).sessions.find((x) => x.kind === "breast" && (x.startEvent === e.id || x.endEvent === e.id || x.switchEvents?.includes(e.id)))
    : undefined;
  if (feed?.startEvent && feed.start !== undefined) {
    const byId = new Map(s.events.map((x) => [x.id, x]));
    const step = (id: string): NursingStep | null => { const x = byId.get(id); return x ? { id, side: String(x.fields.side ?? "left"), at: new Date(x.occurred_at) } : null; };
    const steps = [feed.startEvent, ...(feed.switchEvents ?? [])].map(step).filter((x): x is NursingStep => !!x);
    const finish = feed.endEvent && feed.end !== undefined ? { id: feed.endEvent, side: "", at: new Date(feed.end) } : undefined;
    void nursingSheet(e, { steps, finish }, kids(s), s.units, async (r) => {
      try {
        const extra = r.note && r.note !== String(e.fields.note ?? "") ? { [e.id]: { note: r.note } } : {};
        const rows = reviseNursing(s.w, s.h, s.events, r.steps, feed.switchEvents ?? [], r.finish, r.babyId, extra);
        return rows.length ? await write(rows, t("Feed updated"), false) : true;
      } catch (err) {
        toast((err as Error).message);
        return false;
      }
    });
    return;
  }
  void editSheet(e, kids(s), s.units, async (r) => {
    try {
      return await write([edit(s.w, s.h, e, r.fields, r.occurredAt, r.babyId)], "Saved");
    } catch (err) {
      toast((err as Error).message);
      return false;
    }
  });
}

// ------------------------------------------------------------------ chrome

function since(ms: number | undefined) {
  return ms === undefined ? "" : dur(Date.now() - ms);
}

/** "3 weeks" for a born child, "28w 3d" for an expected one (the app's toolbar pill). */
function ageText(c: Child): string | null {
  const day = (iso: string) => new Date(`${iso}T00:00:00`).getTime();
  const today = new Date(new Date().toDateString()).getTime();
  if (isExpected(c) && c.due_date) {
    const g = 280 - Math.round((day(c.due_date) - today) / DAY);
    return g > 0 ? t("{w}w {d}d", { w: Math.floor(g / 7), d: g % 7 }) : null;
  }
  if (!c.birth_date) return null;
  const days = Math.round((today - day(c.birth_date)) / DAY);
  if (days < 0) return null;
  if (days < 14) return days === 1 ? t("1 day") : t("{n} days", { n: days });
  if (days < 56) return t("{n} weeks", { n: Math.floor(days / 7) });
  const months = Math.floor(days / 30.44);
  return months < 24 ? (months === 1 ? t("1 month") : t("{n} months", { n: months })) : t("{n} years", { n: Math.floor(months / 12) });
}

function chooseChild(s: State, id: string) {
  s.target = id;
  s.daysScroll = 0;
  localStorage.setItem(CHILD_KEY, id);
  draw();
}

/** Who Now logs for and whose timeline shows: every child, and Everyone on Now. */
function childPicker(s: State) {
  const list = kids(s);
  void sheet(s.tab === "timeline" ? t("Show the timeline of") : t("Log for"), (close) => [
    el("div", { class: "choices" },
      ...list.map((c) => action(c.name, () => chooseChild(s, c.id), close, {
        cls: c.id === s.target ? "on" : "", ic: c.id === s.target ? "check" : isExpected(c) ? "kick" : "heart", sub: ageText(c) ?? undefined,
      })),
      born(s).length > 1 && s.tab === "now"
        ? action(t("Everyone"), () => chooseChild(s, EVERYONE), close, { cls: s.target === EVERYONE ? "on" : "", ic: s.target === EVERYONE ? "check" : "people", sub: t("One tap logs for every born child") })
        : null),
  ]);
}

/** Now's top buttons: a note for the next shift, and who is on duty ("I've got it" as one tap). */
function headActions(s: State) {
  if (s.tab !== "now") return null;
  const dAll = derive(s.events);
  const onDuty = dAll.duty?.caregiver ?? null;
  const mine = onDuty === s.me;
  const dutyLabel = mine ? t("You're on duty since {time}", { time: timeText(new Date(dAll.duty!.since).toISOString()) })
    : onDuty ? t("{name} is on duty", { name: nameOf(s, onDuty)! }) : t("Nobody on duty");
  return el("div", { class: "headacts" },
    el("button", { type: "button", class: "iconbtn", title: t("Shift note"), "aria-label": t("Leave shift note"), onclick: () => shiftSheet(s, dAll) }, icon("pencil")),
    el("button", {
      type: "button", class: `iconbtn duty${mine ? " on" : onDuty ? " other" : ""}`, title: dutyLabel,
      "aria-label": mine ? `${dutyLabel} · ${t("Hand over")}` : `${dutyLabel} · ${t("I've got it")}`, "aria-pressed": String(mine),
      onclick: () => (mine ? shiftSheet(s, dAll) : void write([duty(s.w, s.h, s.me)], t("You're on duty"))),
    }, icon(mine ? "check" : "people")));
}

function appHead(s: State) {
  const acts = headActions(s);
  const head = appHeadRow(s);
  return acts ? el("div", { class: "headwrap" }, acts, head) : head;
}

function appHeadRow(s: State) {
  const list = kids(s);
  const many = list.length > 1;
  const child = primary(s);
  const title = s.tab === "timeline" ? t("Timeline") : s.tab === "household" ? t("Settings") : s.target === EVERYONE ? t("Everyone") : child.name;
  const age = s.tab === "now" && s.target !== EVERYONE ? ageText(child) : null;
  const chipsNode = childChips(s);
  const chips = !!chipsNode;
  // Now and Timeline: the switcher sits on the title's row (on Now the age moves under the name), so the chevron goes.
  if ((s.tab === "now" || s.tab === "timeline") && chipsNode) {
    chipsNode.classList.add("head-segs");
    return el("header", { class: "apphead inline" },
      el("div", { class: "apphead-title" }, el("h1", {}, title), age ? el("div", { class: "agetext" }, age) : null),
      chipsNode);
  }
  const titleNode = many && s.tab !== "household" && !chips
    ? el("button", { type: "button", class: "titlebtn", onclick: () => childPicker(s), "aria-label": t("{name}: choose a child", { name: title }) },
        el("h1", {}, title), icon("chevron", "ic chev"))
    : el("h1", {}, title);
  const sub = s.tab === "timeline" && many && !chips ? child.name : null;
  return el("header", { class: "apphead" },
    el("div", { class: "apphead-title" }, titleNode, sub ? el("div", { class: "muted small" }, sub) : null),
    age ? el("span", { class: "agepill" }, age) : null);
}

/** Child chips under the title when there are a few: one tap to switch, like the app's Log-for bar. */
function childChips(s: State) {
  const list = kids(s);
  if (list.length < 2 || s.tab === "household") return null;
  const everyone = born(s).length > 1 && s.tab === "now";
  if (list.length + (everyone ? 1 : 0) > 4) return null; // more than that: the title's picker
  const chip = (id: string, label: string) => el("button", { type: "button", class: "seg", "aria-pressed": String(s.target === id), onclick: () => chooseChild(s, id) }, label);
  return el("div", { class: "segs", role: "group", "aria-label": s.tab === "timeline" ? t("Show") : t("Log for") },
    ...list.map((c) => chip(c.id, c.name)), everyone ? chip(EVERYONE, t("Everyone")) : null);
}

function tabBar(s: State) {
  const tab = (id: Tab, label: string, ic: string) => el("button", {
    type: "button", role: "tab", "aria-selected": String(s.tab === id),
    onclick: () => { s.tab = id; history.replaceState(null, "", `#${id}`); draw(); scrollTo({ top: 0 }); },
  }, icon(ic), el("span", {}, label));
  return el("nav", { class: "tabbar", role: "tablist", "aria-label": "Wee Hours" },
    tab("now", t("Now"), "now"), tab("timeline", t("Timeline"), "list"), tab("household", t("Settings"), "gear"));
}

// ------------------------------------------------------------------ Now

/** When the next entry happened: now, or a time picked in the sheet (the app's "earlier" choice). */
function whenChip(s: State) {
  const label = s.when ? `${t("{d} ago", { d: dur(Date.now() - s.when.getTime()) })} · ${timeText(s.when.toISOString())}` : t("Now");
  const pick = () => void sheet(t("When did it happen?"), (close) => {
    const custom = el("input", { type: "datetime-local", "aria-label": t("Exact time"), max: localInput(new Date()) });
    custom.value = localInput(s.when ?? new Date());
    const set = (d: Date | null) => { s.when = d; draw(); };
    return [
      el("div", { class: "choices" },
        ...([["Now", 0], ["5 minutes ago", 5], ["15 minutes ago", 15], ["30 minutes ago", 30], ["1 hour ago", 60], ["2 hours ago", 120]] as const)
          .map(([lbl, m]) => action(t(lbl), () => set(m ? new Date(Date.now() - m * 60_000) : null), close, { ic: "clock" }))),
      el("form", { class: "editform", style: "margin-top: 14px", onsubmit: (ev: Event) => {
        ev.preventDefault();
        const d = custom.value ? new Date(custom.value) : null;
        set(d && d.getTime() <= Date.now() ? d : null);
        close();
      } }, el("label", { class: "field" }, el("span", {}, t("Exact time")), custom), el("button", { class: "btn primary", type: "submit" }, t("Use this time"))),
    ];
  });
  return el("div", { class: `whenchip${s.when ? " set" : ""}` },
    el("button", { type: "button", class: "whenbtn", onclick: pick, "aria-label": t("Logging time: {label}. Change", { label }) }, icon("clock"), el("span", {}, s.when ? label : t("Logging now"))),
    s.when ? el("button", { type: "button", class: "whenx", "aria-label": t("Back to now"), onclick: () => { s.when = null; draw(); } }, icon("close")) : null);
}

/** A camera button for an ongoing session or timed activity: the picture goes on the entry that started it. */
function liveCamera(s: State, startId: string | undefined, dAll: Derived) {
  const e = startId ? s.events.find((x) => x.id === startId) : undefined;
  if (!e) return null;
  const n = photosByEntry(dAll)(e).length;
  return addPhoto(e, el("span", { class: "camwrap" }, icon("camera"), n ? el("b", {}, String(n)) : null), "iconbtn", n ? t("Add a photo ({n} so far)", { n }) : t("Add a photo"));
}

function amountForm(placeholder: string, unit: string, label: string, submit: (v: number) => unknown, close: () => void) {
  const input = numberInput(placeholder, { "aria-label": `${label} (${unit})` });
  return el("form", { class: "amount", onsubmit: async (ev: Event) => {
    ev.preventDefault();
    if (!(input.valueAsNumber > 0)) return input.focus();
    if (await submit(input.valueAsNumber)) close();
  } }, input, el("span", { class: "muted" }, unit), el("button", { class: "btn primary", type: "submit" }, label));
}

/** A time no earlier than `start` (a minute after it) and no later than now, from a datetime-local value. */
function endTime(value: string, start: number | undefined): Date | null {
  const d = value ? new Date(value) : null;
  if (!d || isNaN(d.getTime())) return null;
  return new Date(Math.min(Date.now(), Math.max(d.getTime(), (start ?? 0) + 60_000)));
}

/** Finishing something under way: when it ended (now, a few minutes ago or an exact time, never
 *  before it started). With "Logging at" already set, that time is used straight away. */
function finishAt(title: string, start: number | undefined, run: (at: Date) => unknown) {
  const s = state!;
  if (s.when) return void run(s.when);
  void sheet(t("When did it end?"), (close) => {
    const custom = el("input", { type: "datetime-local", "aria-label": t("Exact time"), max: localInput(new Date()), ...(start ? { min: localInput(new Date(start)) } : {}) });
    custom.value = localInput(new Date());
    const presets = ([["Now", 0], ["5 minutes ago", 5], ["15 minutes ago", 15], ["30 minutes ago", 30]] as const)
      .filter(([, m]) => !m || Date.now() - m * 60_000 > (start ?? 0) + 60_000);
    return [
      el("div", { class: "choices" }, ...presets.map(([lbl, m]) => action(t(lbl), () => run(new Date(Date.now() - m * 60_000)), close, { ic: "clock", cls: m ? "" : "primary" }))),
      el("form", { class: "editform", style: "margin-top: 14px", onsubmit: (ev: Event) => {
        ev.preventDefault();
        const at = endTime(custom.value, start);
        if (!at) return custom.focus();
        void run(at);
        close();
      } }, el("label", { class: "field" }, el("span", {}, t("Exact time")), custom), el("button", { class: "btn primary", type: "submit" }, t("Use this time"))),
    ];
  }, title);
}

function feedTiles(s: State, d: Derived, dAll: Derived, on: Set<string>): Node[] {
  const o = open(d);
  const out: Node[] = [];
  if (on.has("bottle")) {
    const size = bottleMl(s.h, primary(s));
    if (o.bottle) {
      const start = o.bottle.start;
      const finish = () => void sheet(t("Finish bottle"), (close) => {
        // when it ended: now unless changed (or the "Logging at" time already set)
        const ended = el("input", { type: "datetime-local", "aria-label": t("Ended at"), max: localInput(new Date()), ...(start ? { min: localInput(new Date(start)) } : {}) });
        ended.value = localInput(s.when ?? new Date());
        const initial = ended.value;
        const at = () => (ended.value === initial ? undefined : endTime(ended.value, start) ?? undefined);
        // ended now and the whole bottle, prefilled: Log is one tap, anything else is an edit
        const amount = numberInput(String(size), { "aria-label": t("Amount (ml)") });
        amount.value = String(size);
        let fraction = 1;
        const chips = ([["All of it", 1], ["¾", 0.75], ["Half", 0.5], ["¼", 0.25]] as const).map(([lbl, f]) =>
          el("button", { type: "button", class: `btn${f === 1 ? " primary" : ""}`, onclick: (ev: Event) => {
            fraction = f;
            amount.value = String(Math.round(size * f * 10) / 10);
            for (const c of chips) c.classList.toggle("primary", c === ev.currentTarget);
          } }, t(lbl)));
        return [
          el("label", { class: "field" }, el("span", {}, t("Ended at")), ended),
          el("div", { class: "grid4" }, ...chips),
          el("form", { class: "amount", onsubmit: async (ev: Event) => {
            ev.preventDefault();
            const v = amount.valueAsNumber;
            if (!(v > 0)) return amount.focus();
            // the amount a button put there logs as that fraction, as before
            const fields: Record<string, number> = Math.abs(size * fraction - v) < 0.5 ? { consumed_fraction: fraction } : { consumed_ml: v };
            if (await log("feed.bottle.finish", fields, at())) close();
          } }, amount, el("span", { class: "muted" }, "ml"), el("button", { class: "btn primary", type: "submit" }, t("Log"))),
        ];
      }, t("Going {d}", { d: since(o.bottle!.start) }));
      out.push(tile({ kind: "feed", ic: "bottle", title: t("Finish bottle"), sub: t("going {d}", { d: since(o.bottle.start) }), live: true, onclick: finish, corner: liveCamera(s, o.bottle.startEvent, dAll) }));
    } else {
      const whole = () => void sheet(t("Log a whole bottle"), (close) => [
        el("div", { class: "choices" }, action(t("{n} ml bottle", { n: size }), () => log("feed.bottle.single", { consumed_ml: size }), close, { cls: "primary", ic: "bottle", sub: t("The usual size, all of it") })),
        el("div", { class: "sheet-sub" }, t("Another amount")),
        amountForm(String(size), "ml", t("Log"), (v) => log("feed.bottle.single", { consumed_ml: v }), close),
      ], t("Start and finish in one entry"));
      out.push(tile({ kind: "feed", ic: "bottle", title: t("Start bottle"), sub: `${size} ml`, onclick: () => void log("feed.bottle.start", {}), corner: iconBtn("plus", t("Log a whole bottle"), whole) }));
    }
  }
  if (on.has("breast")) {
    if (o.breast) {
      const side = o.breast.sides.at(-1);
      const to = switchTo(o.breast);
      out.push(tile({
        kind: "feed", ic: "heart", title: t("Nursing"), sub: `${side ? `${sideText(side)} · ` : ""}${since(o.breast.start)}`, live: true,
        corner: liveCamera(s, o.breast.startEvent, dAll),
        chips: [chipBtn(t("Switch to {side}", { side: sideText(to) }), () => void log("feed.breast.switch", { side: to })), chipBtn(t("Finish"), () => finishAt(t("Finish nursing"), o.breast!.start, (at) => log("feed.breast.finish", {}, at)), { class: "tchip strong" })],
      }));
    } else {
      const next = nextSide(d);
      const other = next === "left" ? "right" : "left";
      const sides = () => void sheet(t("Start nursing"), (close) => [el("div", { class: "choices" },
        action(t("Start {side}", { side: sideText(next) }), () => log("feed.breast.start", { side: next }), close, { cls: "primary", ic: "heart", sub: t("Next side") }),
        action(t("Start {side}", { side: sideText(other) }), () => log("feed.breast.start", { side: other }), close, { ic: "heart" }))]);
      out.push(tile({ kind: "feed", ic: "heart", title: t("Start nursing"), sub: t("{side} side", { side: sideText(next) }), onclick: () => void log("feed.breast.start", { side: next }), corner: iconBtn("more", t("Choose the side"), sides) }));
    }
  }
  return out;
}

function diaperTile(on: Set<string>) {
  if (!on.has("diaper")) return null;
  return tile({ kind: "diaper", ic: "drop", title: t("Diaper"),
    chips: (["wet", "dirty", "both", "dry"] as const).map((k) => chipBtn(t(k), () => void log("diaper", { kind: k }), { "aria-label": t("Log a {kind} diaper", { kind: t(k) }) })) });
}

function sleepTile(s: State, d: Derived, dAll: Derived, on: Set<string>) {
  if (!on.has("sleep")) return null;
  const o = open(d);
  return o.sleep
    ? tile({ kind: "sleep", ic: "sun", title: t("Woke up"), sub: t("asleep {d}", { d: since(o.sleep.start) }), live: true, onclick: () => void log("sleep.end", {}), corner: liveCamera(s, o.sleep.startEvent, dAll) })
    : tile({ kind: "sleep", ic: "moon", title: t("Fell asleep"), sub: t("start sleep"), onclick: () => void log("sleep.start", {}) });
}

function growthSheet(s: State) {
  void sheet(t("Growth"), (close) => {
    const u = () => s.units;
    const unit = (value: string, options: string[], key: keyof Units, label: string) => {
      const sel = el("select", { "aria-label": label }, ...options.map((o) => el("option", { value: o, selected: o === value }, o)));
      sel.addEventListener("change", () => { s.units = { ...s.units, [key]: sel.value }; localStorage.setItem(UNITS_KEY, JSON.stringify(s.units)); });
      return sel;
    };
    const cm = (v: number) => Number((u().length === "in" ? v * 2.54 : v).toFixed(1));
    const row = (label: string, ph: string, extra: Node, submit: (v: number) => unknown) => {
      const input = numberInput(ph, { "aria-label": label });
      return el("form", { class: "amount", onsubmit: async (ev: Event) => {
        ev.preventDefault();
        if (input.valueAsNumber > 0 && (await submit(input.valueAsNumber))) close();
      } }, el("span", { class: "amount-l" }, label), input, extra, el("button", { class: "btn primary small", type: "submit" }, t("Log")));
    };
    return [
      row(t("Weight"), s.units.weight === "kg" ? "4.2" : "9.3", unit(s.units.weight, ["kg", "lb"], "weight", t("Weight unit")),
        (v) => log("weight", { grams: Math.round(u().weight === "lb" ? v * 453.592 : v * 1000) })),
      row(t("Height"), s.units.length === "cm" ? "55" : "21.5", unit(s.units.length, ["cm", "in"], "length", t("Length unit")), (v) => log("height", { height_cm: cm(v) })),
      row(t("Head"), s.units.length === "cm" ? "38" : "15", el("span", { class: "muted" }, t(t("same unit"))), (v) => log("head", { head_cm: cm(v) })),
    ];
  }, t("Weight, height and head size"));
}

function textSheet(title: string, placeholder: string, label: string, submit: (t: string) => Promise<boolean>, sub?: string) {
  void sheet(title, (close) => {
    const text = el("textarea", { rows: "4", placeholder, "aria-label": title, maxlength: "500" });
    setTimeout(() => text.focus(), 50);
    return [el("form", { class: "editform", onsubmit: async (ev: Event) => {
      ev.preventDefault();
      if (text.value.trim() && (await submit(text.value.trim()))) close();
    } }, text, el("button", { class: "btn primary", type: "submit" }, label))];
  }, sub);
}

function moreTiles(s: State, on: Set<string>): Node[] {
  const out: Node[] = [];
  if (on.has("solids")) out.push(tile({ kind: "feed", ic: "spoon", title: t("Solids"), sub: t("what they ate"), onclick: () => textSheet(t("Solids"), t("Banana, oatmeal…"), t("Log solids"), (t) => log("feed.solids", { food: t })) }));
  if (on.has("pumping")) out.push(tile({ kind: "feed", ic: "pump", title: t("Pump"), sub: t("amount"), onclick: () => void sheet(t("Pump"), (close) => [amountForm("120", "ml", t("Log pump"), (v) => log("pump", { amount_ml: v }), close)]) }));
  if (on.has("growth")) out.push(tile({ kind: "other", ic: "ruler", title: t("Growth"), sub: t("weight, length"), onclick: () => growthSheet(s) }));
  out.push(tile({ kind: "other", ic: "note", title: t("Note"), sub: t("for the log"), onclick: () => textSheet(t("Note"), t("Anything worth remembering"), t("Add note"), async (t) => {
    try { return await write(entries(s.w, s.h, "note", { transcript: t }, [primary(s).id], s.when ?? new Date())); } catch (e) { toast((e as Error).message); return false; }
  }) }));
  return out;
}

/** A care, health or activity type, from its spec fields (CareView.swift's one tap, menu or sheet). */
function extraTile(s: State, x: ExtraType, d: Derived, dAll: Derived): Node {
  const going = open(d).timed.get(x.id);
  if (x.timed) {
    const minutes = x.fields.find((f) => f.key === "minutes");
    if (going) {
      return tile({ kind: "other", ic: "timer", title: t("Stop {what}", { what: t(x.label).toLowerCase() }), sub: since(Date.parse(going.occurred_at)), live: true, corner: liveCamera(s, going.id, dAll), onclick: () => {
        const rows = targets(s).map((c) => open(derive(s.events, c.id)).timed.get(x.id)).filter((x): x is LogEvent => !!x).map((x) => stopTimed(s.w, s.h, x, new Date()));
        void write(rows);
      } });
    }
    const presets = minutes?.presets ?? [];
    const done = () => void sheet(t("Log {what}", { what: t(x.label).toLowerCase() }), (close) => [
      ...(presets.length ? [el("div", { class: "grid4" }, ...presets.map((m) => action(t("{n} min", { n: m }), () => log(x.id, { minutes: m }), close)))] : []),
      el("div", { class: "sheet-sub" }, t("How long it took")),
      amountForm("10", "min", t("Log"), (v) => log(x.id, { minutes: Math.round(v) }), close),
    ], t("Already finished"));
    return tile({ kind: "other", ic: categoryIcon(x.category)[0], title: t(x.label), sub: t("start timer"), onclick: () => void log(x.id, { ongoing: true }), corner: iconBtn("plus", t("Log a finished {what}", { what: t(x.label).toLowerCase() }), done) });
  }
  if (!x.fields.length) return tile({ kind: "other", ic: categoryIcon(x.category)[0], title: t(x.label), sub: t("tap to log"), onclick: () => void log(x.id, {}) });
  if (x.id === "teething") {
    const n = [...toothStates(d.effective).values()].filter((v) => v.stage === "erupted").length;
    const last = d.effective.filter((e) => e.type === "teething").at(-1);
    const sub = n ? `${n === 1 ? t("1 tooth") : t("{n} teeth", { n })}${last ? ` · ${t("{d} ago", { d: since(Date.parse(last.occurred_at)) })}` : ""}` : t("tooth chart");
    return tile({ kind: "other", ic: categoryIcon(x.category)[0], title: t(x.label), sub, onclick: () => teethSheet(s, x) });
  }
  const single = x.fields.length === 1 && x.fields[0].kind === "choice" ? x.fields[0] : null;
  if (single) {
    const opts = single.options ?? [];
    return tile({ kind: "other", ic: categoryIcon(x.category)[0], title: t(x.label), sub: opts.map((o) => t(o.label).toLowerCase()).join(" · "), onclick: () => void sheet(t(x.label), (close) => [
      el("div", { class: "choices" }, ...opts.map((o) => action(t(o.label), () => log(x.id, { [single.key]: o.key }), close))),
    ]) });
  }
  return tile({ kind: "other", ic: categoryIcon(x.category)[0], title: t(x.label), sub: t("add details"), onclick: () => void sheet(t(x.label), (close) => {
    const inputs = x.fields.map((f) => {
      const label = t(f.label ?? f.key);
      let input: HTMLInputElement | HTMLSelectElement;
      if (f.kind === "choice") {
        input = el("select", { "data-key": f.key }, el("option", { value: "" }, f.required ? t("Choose…") : "—"), ...(f.options ?? []).map((o) => el("option", { value: o.key }, t(o.label))));
      } else if (f.kind === "number") {
        input = numberInput(f.unit === "celsius" ? "37.0" : "", { "data-key": f.key, step: f.unit === "celsius" ? "0.1" : "any" });
      } else {
        input = el("input", { type: "text", "data-key": f.key, maxlength: "120" });
      }
      const unit = f.unit === "celsius" ? " (°C)" : f.unit === "minutes" ? " (min)" : "";
      return { input, node: el("label", { class: "field" }, el("span", {}, `${label}${unit}${f.required ? "" : t(" (optional)")}`), input) };
    });
    return [el("form", { class: "editform", onsubmit: async (ev: Event) => {
      ev.preventDefault();
      const fields: Record<string, FieldValue> = {};
      for (const { input: i } of inputs) {
        const key = i.dataset.key!;
        if (i instanceof HTMLInputElement && i.type === "number") { if (i.valueAsNumber > 0) fields[key] = i.valueAsNumber; }
        else if (i.value.trim()) fields[key] = i.value.trim();
      }
      if (await log(x.id, fields)) close();
    } }, ...inputs.map((x) => x.node), el("button", { class: "btn primary", type: "submit" }, t("Log {what}", { what: t(x.label).toLowerCase() })))];
  }) });
}

/** Teething: tap a tooth, say it's coming in or came through (and when); the teeth that came through below. */
function teethSheet(s: State, x: ExtraType) {
  const list = teeth(x.fields.find((f) => f.key === "tooth")?.options ?? []);
  const kids = targets(s).length ? targets(s) : [primary(s)];
  let child = kids[0];
  let selected: string | null = null;
  const box = el("div", { class: "teeth" });
  const dayText = (ms: number) => new Date(ms).toLocaleDateString(locale(), { dateStyle: "medium" });
  const render = () => {
    const events = derive(s.events, child.id).effective.filter((e) => e.type === "teething");
    const states = toothStates(events);
    const erupted = list.filter((tt) => states.get(tt.key)?.stage === "erupted").sort((a, b) => states.get(b.key)!.at - states.get(a.key)!.at);
    const pick = (key: string | null) => { selected = selected === key ? null : key; render(); };
    const sw = (tt: { kind: string }) => el("span", { class: "toothsw", style: `background:${toothColor(tt.kind)}` });
    const note = el("input", { type: "text", maxlength: "120", placeholder: selected ? t("Signs or notes (optional)") : t("Sore gums, drooling, chewing… (optional)"), "aria-label": t("Signs or notes") });
    const add = async (fields: Record<string, FieldValue>, at: Date) => {
      if (note.value.trim()) fields.note = note.value.trim();
      try { return await write(entries(s.w, s.h, "teething", fields, [child.id], at)); } catch (e) { toast((e as Error).message); return false; }
    };
    const tooth = list.find((tt) => tt.key === selected);
    let detail: Node;
    if (tooth) {
      const st = states.get(tooth.key);
      const date = el("input", { type: "date", max: new Date().toLocaleDateString("en-CA"), min: child.birth_date ?? "", value: new Date().toLocaleDateString("en-CA"), "aria-label": t("When") });
      const when = () => {
        const v = date.value;
        if (!v || v === new Date().toLocaleDateString("en-CA")) return new Date();
        return new Date(`${v}T12:00:00`);
      };
      const stage = async (k: string) => { if (await add({ tooth: tooth.key, stage: k }, when())) { selected = null; render(); } };
      const removeAll = async () => {
        const mine = events.filter((e) => e.fields.tooth === tooth.key && mayChange(s.h, s.me, s.events, e));
        if (mine.length && (await write(mine.map((e) => undo(s.w, s.h, e)), t("Removed"), false))) { selected = null; render(); }
      };
      detail = el("div", { class: "card teethcard" },
        el("div", { class: "row" }, sw(tooth), el("strong", { class: "grow" }, t(tooth.label)), iconBtn("close", t("Close"), () => pick(null))),
        st ? el("p", { class: "muted small" }, st.stage === "erupted"
          ? `${t("Came through")} ${dayText(st.at)}${toothAge(st.at, child.birth_date) ? ` · ${toothAge(st.at, child.birth_date)}` : ""}`
          : `${t("Coming in since")} ${dayText(st.at)}`) : "",
        st?.stage === "erupted" ? "" : el("label", { class: "field" }, el("span", {}, t("When")), date),
        st?.stage === "erupted" ? "" : note,
        st?.stage === "erupted" ? "" : el("div", { class: "row" },
          st ? "" : btn(t("Coming in"), () => void stage("coming")),
          btn(t("Came through"), () => void stage("erupted"), "primary")),
        st ? btn(t("Remove this tooth's entries"), () => void removeAll(), "danger") : "");
    } else {
      detail = el("div", { class: "card teethcard" },
        el("strong", {}, t("Teething signs")),
        note,
        btn(t("Log teething now"), async () => { if (await add({}, new Date())) render(); }, "primary"));
    }
    box.replaceChildren(
      kids.length > 1 ? el("div", { class: "row" }, ...kids.map((c) => chipBtn(c.name, () => { child = c; selected = null; render(); }, { "aria-pressed": String(c.id === child.id) }))) : "",
      el("div", { class: "card teethcard" },
        el("div", { class: "row" }, el("strong", { class: "grow" }, t("{n} of 20 teeth", { n: erupted.length })),
          el("span", { class: "muted small" }, el("span", { class: "legend fill" }), ` ${t("Came through")}  `, el("span", { class: "legend" }), ` ${t("Coming")}`)),
        toothChart(list.map((tt) => ({ ...tt, label: t(tt.label) })), states, selected, pick, { upper: t("Upper"), lower: t("Lower") }),
        selected ? "" : el("p", { class: "muted small center" }, t("Tap a tooth to log it."))),
      detail,
      erupted.length ? el("div", { class: "card teethcard" }, el("strong", {}, t("Came through")),
        ...erupted.map((tt) => {
          const at = states.get(tt.key)!.at;
          return el("button", { type: "button", class: "toothrow", onclick: () => pick(tt.key) },
            sw(tt), el("span", { class: "grow" }, t(tt.label), el("small", {}, toothAge(at, child.birth_date) ?? "")), el("small", {}, dayText(at)));
        })) : "");
  };
  render();
  void sheet(t("Teeth"), () => [box], child.name);
}

function kickSheet() {
  void sheet(t("Count kicks"), (close) => {
    let count = 0;
    let first = 0;
    const big = el("div", { class: "kickcount" }, "0");
    const info = el("div", { class: "muted small", style: "text-align: center" }, t("Tap the button each time you feel a movement."));
    const tap = el("button", { type: "button", class: "kicktap", onclick: () => {
      if (!count) first = Date.now();
      count += 1;
      big.textContent = String(count);
      info.textContent = t("{n} min so far", { n: Math.max(1, Math.ceil((Date.now() - first) / 60_000)) }) + (count >= 10 ? t(" · ten counted") : "");
    } }, icon("kick"), t("Movement"));
    return [big, info, tap,
      el("button", { class: "btn primary", type: "button", style: "width: 100%; margin-top: 12px", onclick: async () => {
        if (!count) return;
        if (await log("kick_count", { count, minutes: Math.max(1, Math.ceil((Date.now() - first) / 60_000)) })) close();
      } }, t("Save count")),
      el("p", { class: "muted small", style: "margin: 12px 0 0" }, t("If your baby's movements change or slow down, call your midwife or maternity unit straight away."))];
  });
}

/** Duty and the shift note: household-wide, like the phone's handoff card. */
function shiftSheet(s: State, dAll: Derived) {
  const onDuty = dAll.duty?.caregiver ?? null;
  const others = s.h.caregivers.filter((c) => c.id !== s.me);
  void sheet(t("Shift"), (close) => {
    const text = el("textarea", { rows: "3", placeholder: t("For whoever takes over: how the last hours went, what's next"), "aria-label": t("Shift note"), maxlength: "500" });
    return [
      el("div", { class: "choices" },
        onDuty !== s.me ? action(t("I'm on duty"), () => write([duty(s.w, s.h, s.me)], t("You're on duty")), close, { cls: "primary", ic: "people" }) : null,
        ...others.filter((c) => c.id !== onDuty).map((c) => action(t("Hand to {name}", { name: c.name }), () => write([duty(s.w, s.h, c.id)], t("{name} is on duty", { name: c.name })), close, { ic: "people" })),
        onDuty ? action(t("End duty"), () => write([duty(s.w, s.h, null)], t("Duty ended")), close, { ic: "close", sub: t("Nobody on duty") }) : null),
      el("div", { class: "sheet-sub" }, t("Shift note")),
      el("form", { class: "editform", onsubmit: async (ev: Event) => {
        ev.preventDefault();
        if (text.value.trim() && (await write([shiftNote(s.w, s.h, text.value)], t("Shift note saved")))) close();
      } }, text, el("button", { class: "btn secondary", type: "submit" }, t("Leave shift note"))),
    ];
  }, onDuty ? (onDuty === s.me ? t("You're on duty since {time}", { time: timeText(new Date(dAll.duty!.since).toISOString()) }) : t("{name} is on duty since {time}", { name: nameOf(s, onDuty)!, time: timeText(new Date(dAll.duty!.since).toISOString()) })) : t("Nobody is on duty"));
}

function statusCard(s: State, dAll: Derived) {
  const onDuty = dAll.duty?.caregiver ?? null;
  const many = targets(s).length > 1;
  const one = targets(s)[0];
  const lines = !many && one && !isExpected(one) ? [childStrip(s, one.id)]
    : targets(s).map((c) => el("div", { class: "status-line", "data-child": c.id },
      many ? el("span", { class: "who" }, `${c.name} `) : null,
      el("span", {}, statusText(status(derive(s.events, c.id)), Date.now()))));
  void onDuty;
  const note = latestShiftNote(dAll);
  // Duty and the note are icons at the top (headActions), to leave this card the children's status.
  return el("div", { class: `statuscard${!many && one && !isExpected(one) ? " strip" : ""}` },
    ...lines,
    note ? el("button", { type: "button", class: "shiftnote", onclick: () => shiftSheet(s, dAll) },
      el("span", { class: "muted small" }, `${t("Shift note")} · ${nameOf(s, note.logged_by)} · ${timeText(note.occurred_at)}`),
      el("span", {}, String(note.fields.transcript ?? ""))) : null);
}

/** The strip for a child now, with the gap its next feed is shown against. */
function childStrip(s: State, childId: string): Node {
  const d = derive(s.events, childId);
  const now = Date.now();
  return statStrip(status(d), now, childId, expectedFeedInterval(s.h, d, now));
}

/** One child's status as one compact row of three tiles (the same facts as statusText, which stays the
 *  screen reader's text): last feed with a bar filling toward the next one when `feedEvery` (minutes)
 *  is known, the breast side to start on, and the last diaper. */
function statStrip(st: Status, now: number, childId: string, feedEvery: number | null = null): Node {
  /** "11h53m" as big figures with small units, so the number is what the eye finds first. */
  const figures = (ms: number) => dur(ms).split(/(\d+)/).filter(Boolean).map((p) => (/^\d+$/.test(p) ? p : el("small", { class: "u" }, p)));
  const clock = (at?: number) => (at ? timeText(new Date(at).toISOString()) : "");
  const feeding = st.open_feed_since !== undefined;
  const stat = (kind: string, ic: string | Node, label: string, value: (Node | string)[] | null, sub: string | Node, live = false, bar: number | null = null) =>
    el("div", { class: `stat ${kind}${live ? " live" : ""}${value ? "" : " none"}`, title: label },
      el("div", { class: "stat-v" }, typeof ic === "string" ? el("span", { class: "stat-ic" }, icon(ic)) : ic, el("span", { class: "stat-n" }, ...(value ?? ["–"])), live ? el("span", { class: "dot" }) : null),
      el("div", { class: "stat-s" }, sub || "\u00a0"),
      bar === null ? null : el("div", { class: `stat-bar${bar >= 1 ? " due" : ""}`, role: "presentation" }, el("span", { style: `width: ${Math.max(3, Math.round(bar * 100))}%` })));
  // what's next for a feed: the time it's due, or that it's due now
  const due = !feeding && st.last_feed_at !== undefined && feedEvery ? st.last_feed_at + feedEvery * 60_000 : null;
  const feedSub = (): string | Node => {
    if (due === null) return st.last_feed_at ? t("fed {time}", { time: clock(st.last_feed_at) }) : t("no feed yet");
    if (now < due) return t("next {time}", { time: clock(due) });
    return el("b", { class: "stat-due" }, t("due now"));
  };
  const badge = st.next_side ? el("span", { class: "side-badge", "aria-hidden": "true" }, st.next_side === "left" ? "L" : st.next_side === "right" ? "R" : "•") : "heart";
  return el("div", { class: "stats", "data-child": childId, role: "group", "aria-label": statusText(st, now) },
    feeding
      ? stat("feed", "timer", t("Feeding"), figures(now - st.open_feed_since!), t("feeding {time}", { time: clock(st.open_feed_since!) }), true)
      : stat("feed", "bottle", t("Last feed"), st.last_feed_at ? figures(now - st.last_feed_at) : null, feedSub(), false,
        due === null ? null : Math.min(1, (now - st.last_feed_at!) / (feedEvery! * 60_000))),
    stat("feed", badge, t("Next side"), st.next_side ? [cap(sideText(st.next_side))] : null, t("next side")),
    stat("diaper", "drop", t("Last diaper"), st.last_diaper_at ? figures(now - st.last_diaper_at) : null, st.last_diaper_at ? t("diaper {time}", { time: clock(st.last_diaper_at) }) : t("no diaper yet")));
}
const cap = (x: string) => x.charAt(0).toUpperCase() + x.slice(1);

/** "Today vs yesterday" (RhythmCompare.swift): the chosen child, or every born child for Everyone. Tap a mark to open its entry. */
function rhythmCard(s: State, dAll: Derived): Node | null {
  if (!rhythmOn()) return null;
  const list = targets(s).filter((c) => !isExpected(c));
  if (!list.length) return null;
  const d = s.target === EVERYONE ? dAll : derive(s.events, list[0].id);
  const now = Date.now();
  const back = s.rhythmBack ?? 0;
  const r = rhythm(d, now, (b) => bottleMl(s.h, kids(s).find((c) => c.id === b) ?? list[0]), back);
  const byId = new Map(dAll.all.map((e) => [e.id, e]));
  const pct = (x: number) => `${(x * 100).toFixed(3)}%`;
  const mark = (m: Mark) => {
    const style = m.kind === "sleep" || m.kind === "cluster" ? `left: ${pct(m.from)}; width: max(3px, ${pct(m.to - m.from)})` : `left: ${pct(m.from)}`;
    const e = m.event ? byId.get(m.event) : undefined;
    if (!e) return el("span", { class: `rh-m ${m.kind}`, style }, m.icon ? icon(m.icon) : null);
    const label = `${describe(e, s.units).title} · ${timeText(e.occurred_at)}`;
    return el("button", { type: "button", class: `rh-m ${m.kind}`, style, title: label, "aria-label": label, onclick: () => entrySheet(s, dAll, e) }, m.icon ? icon(m.icon) : null);
  };
  const ribbon = (label: string, marks: Mark[], at: number) => el("div", { class: "rh-row" },
    el("span", { class: "rh-l" }, label),
    el("div", { class: "rh-bar" }, ...marks.map(mark), at > 0 && at < 1 ? el("span", { class: "rh-now", style: `left: ${pct(at)}` }) : null));
  const hour = (h: number) => new Date(2000, 0, 1, h).toLocaleTimeString(locale(), { hour: "numeric" }).replace(/\s?([ap])\.?\s?m\.?/i, (_, x: string) => x.toLowerCase());
  const same = (x: string) => (x === "same" ? t("same") : x);
  const chip = (ic: string, kind: string, text: string, change: string | null) =>
    el("span", { class: `rh-chip ${kind}` }, icon(ic), el("b", {}, text), change ? el("span", { class: "muted" }, same(change)) : null);
  const { t: a, y: b } = r;
  const short = (day: number) => new Date(day).toLocaleDateString(locale(), { weekday: "short" });
  const long = (day: number) => new Date(day).toLocaleDateString(locale(), { weekday: "short", month: "short", day: "numeric" });
  const title = r.live ? t("Today vs yesterday") : t("{a} vs {b}", { a: back === 1 ? t("Yesterday") : long(r.day), b: long(r.prev) });
  const card = el("section", { class: `rhythm${r.live ? "" : " past"}`, "aria-label": title, "aria-roledescription": t("swipe for other days"), tabindex: "0" },
    el("div", { class: "rh-head" }, el("span", { class: "rh-title" }, title),
      el("span", { class: "rh-legend" }, ...([["sleep", "Sleep"], ["feed", "Feed"], ["diaper", "Diaper"]] as const).map(([k, l]) => el("span", { class: k }, el("i", {}), t(l))))),
    ribbon(r.live ? t("Today") : back === 1 ? t("Yest") : short(r.day), r.today, r.live ? r.now : 1),
    ribbon(r.live || back === 0 ? t("Yest") : short(r.prev), r.yesterday, r.live ? r.cutoff : 1),
    el("div", { class: "rh-axis", "aria-hidden": "true" }, ...[0, 6, 12, 18, 0].map((h) => el("span", {}, hour(h)))),
    el("div", { class: "rh-chips" },
      chip("moon", "sleep", t("Sleep {d}", { d: dur(a.sleep) }), delta(a.sleep - b.sleep, (x) => dur(x), 60_000)),
      chip("bottle", "feed", a.feeds === 1 ? t("1 feed") : t("{n} feeds", { n: a.feeds }), delta(a.feeds - b.feeds)),
      a.ml || b.ml ? chip("drop", "feed", `${a.ml} ml`, delta(a.ml - b.ml, (x) => `${Math.round(x)} ml`)) : null,
      chip("drop", "diaper", a.diapers === 1 ? t("1 diaper") : t("{n} diapers", { n: a.diapers }), delta(a.diapers - b.diapers)),
      r.cluster ? chip("heart", "cluster", t("Cluster feeding {from}–{to}", { from: timeText(new Date(r.cluster[0]).toISOString()), to: timeText(new Date(r.cluster[1]).toISOString()) }), null) : null),
    el("div", { class: "rh-foot" },
      el("span", { class: "muted" }, r.live ? t("Compared with yesterday up to {time}", { time: timeText(new Date(now).toISOString()) }) : t("Whole days compared")),
      el("span", { class: "rh-nav" },
        el("button", { type: "button", class: "rh-arrow", "aria-label": t("Previous day"), title: t("Previous day"), disabled: back >= RHYTHM_MAX_BACK, onclick: () => void shiftRhythm(s, 1) }, icon("chevron", "ic chev-l")),
        r.live ? null : el("button", { type: "button", class: "rh-today", onclick: () => void shiftRhythm(s, -back) }, t("Today")),
        el("button", { type: "button", class: "rh-arrow", "aria-label": t("Next day"), title: t("Next day"), disabled: r.live, onclick: () => void shiftRhythm(s, -1) }, icon("chevron", "ic chev-r")))));
  swipeable(card, (dir) => void shiftRhythm(s, dir));
  card.addEventListener("keydown", (ev) => {
    if (ev.target !== card) return;
    if (ev.key === "ArrowLeft") void shiftRhythm(s, 1);
    if (ev.key === "ArrowRight") void shiftRhythm(s, -1);
  });
  return card;
}

const RHYTHM_MAX_BACK = 28;

/** Moves Today vs yesterday `by` days further back (negative: toward today), loading older entries when needed. */
async function shiftRhythm(s: State, by: number) {
  const back = Math.min(RHYTHM_MAX_BACK, Math.max(0, (s.rhythmBack ?? 0) + by));
  if (back === (s.rhythmBack ?? 0)) return;
  s.rhythmBack = back;
  if (back + 2 > s.loadedDays) {
    const days = Math.min(RHYTHM_MAX_BACK + 2, back + 9);
    s.events = await fetchEvents(s.h.id, days);
    s.loadedDays = days;
  }
  const old = document.querySelector<HTMLElement>(".rhythm");
  const next = rhythmCard(s, derive(s.events));
  if (old && next instanceof HTMLElement) {
    next.classList.add(by > 0 ? "from-left" : "from-right");
    old.replaceWith(next);
    if (old.contains(document.activeElement) || document.activeElement === old) next.focus({ preventScroll: true });
  }
}

/**
 * A horizontal swipe on `node` (touch, pen or a mouse drag; a trackpad's sideways scroll too) calls `go`
 * with 1 for a swipe right (back a day) or -1 for left. Vertical scrolling stays the page's, and a drag
 * doesn't also click the mark it started on.
 */
function swipeable(node: HTMLElement, go: (dir: 1 | -1) => void) {
  let x0 = 0, y0 = 0, id: number | null = null, dragged = false;
  node.addEventListener("pointerdown", (e) => { if (e.button) return; id = e.pointerId; x0 = e.clientX; y0 = e.clientY; dragged = false; });
  node.addEventListener("pointermove", (e) => {
    if (e.pointerId !== id) return;
    if (Math.abs(e.clientX - x0) > 10 && Math.abs(e.clientX - x0) > Math.abs(e.clientY - y0)) dragged = true;
  });
  const end = (e: PointerEvent) => {
    if (e.pointerId !== id) return;
    id = null;
    const dx = e.clientX - x0, dy = e.clientY - y0;
    if (Math.abs(dx) > 50 && Math.abs(dx) > Math.abs(dy) * 1.5) go(dx > 0 ? 1 : -1);
  };
  node.addEventListener("pointerup", end);
  node.addEventListener("pointercancel", () => { id = null; });
  node.addEventListener("click", (e) => { if (dragged) { e.stopPropagation(); e.preventDefault(); dragged = false; } }, true);
  let wheel = 0, quietUntil = 0;
  node.addEventListener("wheel", (e) => {
    if (Math.abs(e.deltaX) <= Math.abs(e.deltaY)) return;
    e.preventDefault();
    const now = Date.now();
    if (now < quietUntil) return;
    wheel += e.deltaX;
    if (Math.abs(wheel) > 80) { go(wheel < 0 ? 1 : -1); wheel = 0; quietUntil = now + 600; }
  }, { passive: false });
}

/** Entries waiting on something: a tilt-logged entry without its details, possible duplicates. */
function reviewCards(s: State, d: Derived): Node[] {
  const needs = d.effective.filter((e) => d.status.get(e.id) === "active" && e.fields.needs_details === true);
  const byId = new Map(d.all.map((e) => [e.id, e]));
  const dups = d.duplicates.map((x) => [byId.get(x.original), byId.get(x.duplicate)] as const).filter((p): p is readonly [LogEvent, LogEvent] => !!p[0] && !!p[1]);
  const who = (e: LogEvent) => `${timeText(e.occurred_at)} · ${nameOf(s, e.logged_by)}`;
  const card = (title: string, sub: string, ...buttons: Node[]) => el("div", { class: "reviewcard" }, icon("question"),
    el("div", { class: "rc-body" }, el("div", { class: "rc-t" }, title), el("div", { class: "muted small" }, sub), el("div", { class: "rc-actions" }, ...buttons)));
  return [
    ...needs.map((e) => card(t("{what} needs details", { what: describe(e, s.units).title }), who(e), chipBtn(t("Add details"), () => editEntry(e), { class: "tchip strong" }))),
    ...dups.map(([a, b]) => card(t("{what} logged twice?", { what: describe(a, s.units).title }), t("{a} and {b}", { a: who(a), b: who(b) }),
      chipBtn(t("Same one: merge"), () => void write([resolve(s.w, s.h, a.id, b.id, true, b.baby_id)], t("Merged")), { class: "tchip strong" }),
      chipBtn(t("Keep both"), () => void write([resolve(s.w, s.h, a.id, b.id, false, b.baby_id)], t("Kept both"))))),
  ];
}

function nowView(s: State, dAll: Derived): (Node | string)[] {
  const child = primary(s);
  const d = derive(s.events, child.id);
  const on = new Set(enabledCategories(s.h));
  const tiles = (list: (Node | null)[]) => el("div", { class: "tilegrid" }, ...list.filter((x): x is Node => !!x));
  const groups: Node[] = [];
  if (isExpected(child)) {
    groups.push(tiles([
      tile({ kind: "sleep", ic: "kick", title: t("Baby moved"), sub: t("one tap"), onclick: () => void log("movement", {}) }),
      tile({ kind: "feed", ic: "timer", title: t("Count kicks"), sub: t("tap for each"), onclick: kickSheet }),
    ]));
  } else {
    groups.push(tiles([...feedTiles(s, d, dAll, on), diaperTile(on), sleepTile(s, d, dAll, on)]));
    groups.push(el("h2", { class: "tilehead" }, t("More")), tiles(moreTiles(s, on)));
    const types = extraTypes(s.h);
    const names: Record<string, string> = { care: "Care", health: "Health", activity: "Activities" };
    for (const g of new Set(types.map((x) => x.group))) {
      groups.push(el("h2", { class: "tilehead" }, t(names[g] ?? "More")), tiles(types.filter((x) => x.group === g).map((x) => extraTile(s, x, d, dAll))));
    }
  }
  const [main, ...rest] = groups;
  return [statusCard(s, dAll), rhythmCard(s, dAll) ?? "", ...reviewCards(s, d), el("div", { class: "logbar" }, el("h2", {}, t("Log")), whenChip(s)), main ?? "",
    ...rest.map((g) => (g instanceof HTMLElement && g.classList.contains("tilegrid") ? (g.classList.add("compact"), g) : g))];
}

// ------------------------------------------------------------------ Timeline

function entrySheet(s: State, dAll: Derived, e: LogEvent) {
  const { title, detail } = describe(e, s.units);
  const when = new Date(e.occurred_at).toLocaleString(locale(), { weekday: "short", hour: "numeric", minute: "2-digit" });
  const editable = mayChange(s.h, s.me, s.events, e, "edit"), undoable = mayChange(s.h, s.me, s.events, e);
  const photos = can(s.h, s.me, "photos");
  void sheet(title, (close) => [
    el("div", { class: "choices" },
      editable ? action(t("Edit"), () => editEntry(e), close, { ic: "pencil", sub: t("Time, child and details") }) : null,
      photos ? addPhoto(e, el("span", { class: "choice-in" }, icon("camera"), el("span", { class: "choice-t" }, t("Add photo"), el("small", {}, t("From the camera or your library")))), "choice", t("Add a photo to {what}", { what: title })) : null,
      undoable ? action(t("Undo"), () => write(undoAll(s.w, s.h, dAll, e).filter((u) => { const x = s.events.find((y) => y.id === u.supersedes); return !x || mayChange(s.h, s.me, s.events, x); }), t("{what} undone", { what: title }), false), close, { ic: "undo", cls: "danger", sub: t("Takes it back for everyone") }) : null),
    editable || undoable ? null : el("p", { class: "muted small" }, t("Logged by {name}. The household's owner hasn't allowed you to change other people's entries.", { name: nameOf(s, e.logged_by) ?? t("someone") })),
  ], [detail, when].filter(Boolean).join(" · "));
}

/** An entry's time for the rail's column: the clock, and AM/PM (or 上午/下午) apart so the column lines up. */
function railTime(iso: string): [string, string] {
  const parts = new Intl.DateTimeFormat(locale(), { hour: "numeric", minute: "2-digit" }).formatToParts(new Date(iso));
  const period = parts.filter((p) => p.type === "dayPeriod").map((p) => p.value).join("");
  const clock = parts.filter((p) => p.type !== "dayPeriod").map((p) => p.value).join("").trim();
  return [clock, period];
}

/** One day at a glance under its heading: feeds (and ml), diapers, sleep. */
function daySummary(d: Derived, items: LogEvent[], iso: string): Node | null {
  const from = new Date(iso); from.setHours(0, 0, 0, 0);
  const a = from.getTime(), b = a + DAY, now = Date.now();
  const inDay = (x?: number) => x !== undefined && x >= a && x < b;
  const feeds = d.sessions.filter((x) => x.kind !== "sleep" && !x.abandoned && inDay(x.end ?? x.start));
  const ml = feeds.reduce((n, x) => n + (x.consumedMl ?? 0), 0);
  const diapers = items.filter((e) => e.type === "diaper" && inDay(Date.parse(e.occurred_at))).length;
  const slept = d.sessions.filter((x) => x.kind === "sleep" && x.start !== undefined)
    .reduce((n, x) => n + Math.max(0, Math.min(x.end ?? now, b, now) - Math.max(x.start!, a)), 0);
  const chips = [
    feeds.length ? el("span", { class: "tl-sum feed" }, icon("bottle"), feeds.length === 1 ? t("1 feed") : t("{n} feeds", { n: feeds.length }), ml ? ` · ${ml} ml` : "") : null,
    diapers ? el("span", { class: "tl-sum diaper" }, icon("drop"), diapers === 1 ? t("1 diaper") : t("{n} diapers", { n: diapers })) : null,
    slept >= 60_000 ? el("span", { class: "tl-sum sleep" }, icon("moon"), t("{d} sleep", { d: dur(slept) })) : null,
  ].filter((x): x is HTMLSpanElement => !!x);
  return chips.length ? el("div", { class: "tl-sums" }, ...chips) : null;
}

/** List | Days, with the List's range as a dropdown on the same row (`extra`). */
const viewSwitch = (s: State, extra?: Node) => el("div", { class: "tl-bar" }, el("div", { class: "segs tl-views", role: "group", "aria-label": t("Timeline view") },
  ...([["list", "List"], ["days", "Days"]] as const).map(([v, lbl]) => el("button", {
    type: "button", class: "seg", "aria-pressed": String((s.tlView ?? "list") === v), onclick: async () => {
      s.tlView = v;
      s.daysScroll = 0;
      const need = (s.daysShown ?? 21) + 1;
      if (v === "days" && need > s.loadedDays) {
        root.append(spinner());
        s.events = await fetchEvents(s.h.id, need);
        s.loadedDays = need;
      }
      draw();
    },
  }, t(lbl)))), extra ?? null);

/**
 * Timeline → Days: one 24-hour row per day, newest at the top, aligned by clock time so the days line
 * up (sleep bars, feed ticks, diaper dots, the household's night hours shaded). Click a mark to open it.
 */
function daysView(s: State): (Node | string)[] {
  const child = primary(s);
  const now = Date.now();
  // Scroll back as far as the child's birth (a year when it isn't set), loading more as the end nears.
  const born = child.birth_date ? new Date(`${child.birth_date}T00:00`).getTime() : NaN;
  const limit = Math.max(1, Math.min(3 * 366, Number.isFinite(born) ? Math.floor((now - born) / DAY) + 1 : 366));
  let count = Math.min(limit, s.daysShown ?? 21);
  const hs = s.h as unknown as { night_start?: number; night_end?: number };
  const ns = (hs.night_start ?? 21 * 60) / 1440, ne = (hs.night_end ?? 7 * 60) / 1440;
  const pct = (x: number) => `${(x * 100).toFixed(3)}%`;
  const night = () => ns > ne
    ? [el("span", { class: "dv-night", style: `left: 0; width: ${pct(ne)}` }), el("span", { class: "dv-night", style: `left: ${pct(ns)}; right: 0` })]
    : [el("span", { class: "dv-night", style: `left: ${pct(ns)}; width: ${pct(ne - ns)}` })];
  const hour = (h: number) => new Date(2000, 0, 1, h).toLocaleTimeString(locale(), { hour: "numeric" }).replace(/\s?([ap])\.?\s?m\.?/i, (_, x: string) => x.toLowerCase());
  const today = new Date(now).toDateString();
  const rowsFor = (from: number, to: number) => {
    const all = derive(s.events, child.id);
    const byId = new Map(all.all.map((e) => [e.id, e]));
    const loaded = now - s.loadedDays * DAY;
    const mark = (m: Mark) => {
      const style = m.kind === "sleep" ? `left: ${pct(m.from)}; width: max(3px, ${pct(m.to - m.from)})` : `left: ${pct(m.from)}`;
      const e = m.event ? byId.get(m.event) : undefined;
      if (!e) return el("span", { class: `rh-m ${m.kind}`, style }, m.icon ? icon(m.icon) : null);
      const label = `${describe(e, s.units).title} · ${new Date(e.occurred_at).toLocaleString(locale(), { weekday: "short", hour: "numeric", minute: "2-digit" })}`;
      return el("button", { type: "button", class: `rh-m ${m.kind}`, style, title: label, "aria-label": label, onclick: () => entrySheet(s, derive(s.events), e) }, m.icon ? icon(m.icon) : null);
    };
    return dayRows(all, now, to).slice(from).map((r) => {
      const date = new Date(r.day);
      const isToday = date.toDateString() === today;
      const first = date.getDate() === 1;
      return el("div", { class: `dv-row${isToday ? " today" : ""}${first ? " first" : ""}` },
        el("div", { class: "dv-date" },
          el("small", {}, first ? date.toLocaleDateString(locale(), { month: "short" }) : date.toLocaleDateString(locale(), { weekday: "short" })),
          el("b", {}, String(date.getDate()))),
        el("div", { class: "dv-bar" }, ...night(),
          ...[3, 6, 9, 12, 15, 18, 21].map((h) => el("span", { class: `dv-grid${h % 6 ? "" : " major"}`, style: `left: ${pct(h / 24)}` })),
          ...(r.day < loaded ? [] : r.marks.map(mark)),
          isToday ? el("span", { class: "rh-now", style: `left: ${pct(Math.min(1, (now - r.day) / DAY))}` }) : null));
    });
  };
  // A fixed-height box with its own scroll: opens on today, down for earlier days, up back to today.
  const list = el("div", { class: "dv dv-box", tabindex: "0", "aria-label": t("Days") },
    el("div", { class: "dv-head", "aria-hidden": "true" },
      el("span", { class: "dv-month" }, new Date(now).toLocaleDateString(locale(), { month: "short", year: "numeric" })),
      el("div", { class: "dv-hours" }, ...[0, 3, 6, 9, 12, 15, 18, 21].map((h) => el("span", { style: `left: ${pct(h / 24)}` }, hour(h))))),
    ...rowsFor(0, count));
  const end = el("p", { class: "dv-end muted small" }, count >= limit ? endText() : t("Loading earlier days…"));
  list.append(end);
  function endText() {
    return Number.isFinite(born) && count >= limit
      ? t("Born {date}", { date: new Date(born).toLocaleDateString(locale(), { month: "short", day: "numeric", year: "numeric" }) })
      : t("Since {date}", { date: new Date(now - (count - 1) * DAY).toLocaleDateString(locale(), { month: "short", day: "numeric", year: "numeric" }) });
  }
  let busy = false;
  const more = async () => {
    if (busy || count >= limit || !end.isConnected) return;
    busy = true;
    const next = Math.min(limit, count + 21);
    if (next + 1 > s.loadedDays) {
      const want = Math.min(limit + 1, next + 30);
      s.events = await fetchEvents(s.h.id, want);
      s.loadedDays = want;
    }
    if (!end.isConnected) return;
    end.before(...rowsFor(count, next));
    count = s.daysShown = next;
    end.textContent = count >= limit ? endText() : t("Loading earlier days…");
    busy = false;
    // Still in view (a tall box): keep going.
    if (count < limit && end.getBoundingClientRect().top < list.getBoundingClientRect().bottom + 600) void more();
  };
  new IntersectionObserver((entries, io) => {
    if (!end.isConnected) return io.disconnect();
    if (entries.some((e) => e.isIntersecting)) void more();
  }, { root: list, rootMargin: "0px 0px 600px 0px" }).observe(end);
  // Size the box to the space between the List | Days row and the tab bar.
  const fit = () => {
    if (!list.isConnected) return removeEventListener("resize", fit);
    const bar = document.querySelector<HTMLElement>(".tabbar");
    const bottom = bar ? bar.getBoundingClientRect().top - 12 : innerHeight - 16;
    list.style.height = `${Math.max(280, Math.round(bottom - list.getBoundingClientRect().top))}px`;
  };
  list.addEventListener("scroll", () => { s.daysScroll = list.scrollTop; }, { passive: true });
  requestAnimationFrame(() => { fit(); if (s.daysScroll) list.scrollTop = s.daysScroll; });
  addEventListener("resize", fit);
  return [viewSwitch(s), list];
}

function timelineView(s: State, dAll: Derived): (Node | string)[] {
  if (s.tlView === "days") return daysView(s);
  const child = primary(s);
  const d = derive(s.events, child.id);
  const items = timeline(d, Date.now() - s.days * DAY);
  const photos = photosByEntry(dAll);
  const dayKey = (iso: string) => new Date(iso).toDateString();
  const dayLabel = (iso: string) => {
    const k = dayKey(iso);
    if (k === new Date().toDateString()) return t("Today");
    if (k === new Date(Date.now() - DAY).toDateString()) return t("Yesterday");
    return new Date(iso).toLocaleDateString(locale(), { weekday: "long", month: "long", day: "numeric" });
  };
  // Sessions join their start and finish rows on the rail, and the finish row shows how long it took.
  const byEnd = new Map<string, Session>(), byStart = new Map<string, Session>();
  const byIdAll = new Map(s.events.map((x) => [x.id, x]));
  for (const x of d.sessions) {
    if (x.endEvent) byEnd.set(x.endEvent, x);
    if (x.startEvent && x.endEvent && x.startEvent !== x.endEvent) byStart.set(x.startEvent, x);
  }
  const days: Node[] = [];
  let list: HTMLElement | null = null;
  let lastDay = "";
  let open: Session | null = null; // a session whose finish is above and start is still to come (newest first)
  for (const e of items) {
    if (dayKey(e.occurred_at) !== lastDay) {
      lastDay = dayKey(e.occurred_at);
      list = el("div", { class: "tl-card" });
      open = null;
      days.push(el("div", { class: "tl-dayblock" },
        el("div", { class: "tl-dayhead" }, el("h2", { class: "tl-day" }, dayLabel(e.occurred_at)), daySummary(d, items, e.occurred_at)), list));
    }
    const { title, detail } = describe(e, s.units);
    const who = e.logged_by === s.me ? t("You") : nameOf(s, e.logged_by);
    const dup = d.status.get(e.id) === "duplicate_unresolved";
    const needs = e.fields.needs_details === true;
    const caller = (e.provenance as { caller?: string; surface?: string; input?: string } | undefined);
    const via = caller?.caller === "web" ? "web" : caller?.input === "voice" ? "voice" : caller?.surface === "watch" ? "watch" : caller?.surface === "glasses" ? "glasses" : caller?.input === "agent" ? "agent" : null;
    const ended = byEnd.get(e.id);
    const took = ended?.start !== undefined && ended.end !== undefined && ended.end > ended.start ? dur(ended.end - ended.start) : null;
    // rail: tinted below the finish, through rows in between, and above the start
    const up = open ? tint(open.kind === "sleep" ? "sleep.start" : "feed.x") : null;
    if (!open && ended && byStart.has(ended.startEvent ?? "")) open = ended;
    else if (open && byStart.get(e.id) === open) open = null;
    const down = open ? tint(open.kind === "sleep" ? "sleep.start" : "feed.x") : null;
    const [time, ampm] = railTime(e.occurred_at);
    list!.append(el("div", { class: `tl-row${up ? ` up-${up}` : ""}${down ? ` down-${down}` : ""}` },
      el("button", { type: "button", class: "tl-hit", onclick: () => entrySheet(s, dAll, e), "aria-label": `${title}${detail ? `, ${detail}` : ""}${took ? `, ${took}` : ""}, ${timeText(e.occurred_at)}. ${t("Edit, add a photo or undo")}` },
        el("span", { class: "tl-time" }, time, ampm ? el("small", {}, ampm) : null),
        el("span", { class: "tl-node" }, el("span", { class: `tl-ic ${tint(e.type)}` }, icon(typeIcon(e.type)))),
        el("span", { class: "tl-main" },
          el("span", { class: "tl-t" }, title, detail ? el("span", { class: "tl-d" }, ` · ${detail}`) : null, took ? el("span", { class: `tl-took ${tint(e.type)}` }, took) : null),
          ended?.kind === "breast" ? sidesBar(sideStretches(ended, (id) => byIdAll.get(id))) : null,
          el("span", { class: "tl-m" }, avatarEl(s.h.caregivers.find((x) => x.id === e.logged_by), 16), [who, via && t(via)].filter(Boolean).join(" · "),
            dup ? el("span", { class: "flag" }, t(" · duplicate?")) : null, needs ? el("span", { class: "flag" }, t(" · needs details")) : null))),
      thumbs(photos(e), openPhoto)));
  }
  const ranges = el("select", {
    class: "tl-range", "aria-label": t("How far back"),
    onchange: async (ev: Event) => {
      s.days = Number((ev.target as HTMLSelectElement).value);
      if (s.days > s.loadedDays) {
        root.append(spinner());
        s.events = await fetchEvents(s.h.id, s.days);
        s.loadedDays = s.days;
      }
      draw();
    },
  }, ...([[1, "Day"], [3, "3 days"], [7, "Week"], [30, "Month"]] as const).map(([v, lbl]) =>
    el("option", { value: String(v), selected: v === s.days }, t(lbl))));
  return [
    viewSwitch(s, ranges),
    days.length ? el("div", {}, ...days) : el("div", { class: "empty" }, icon("list"), el("p", {}, t("Nothing logged in this time."))),
    items.length ? el("p", { class: "muted small hint" }, t("Tap an entry to edit it, add a photo or undo it.")) : "",
  ];
}

// ------------------------------------------------------------------ page

async function signOut() {
  await clearPhotoCache();
  await supabase.auth.signOut({ scope: "local" });
  channel?.unsubscribe();
  channel = null;
  state = null;
  void render();
}

function draw() {
  const s = state;
  if (!s) return;
  staleWhileTyping = false;
  const list = kids(s);
  if (s.target !== EVERYONE && !list.some((c) => c.id === s.target)) s.target = (list.find((c) => !isExpected(c)) ?? list[0]).id;
  if (s.target === EVERYONE && (born(s).length < 2 || s.tab !== "now")) s.target = born(s)[0]?.id ?? list[0].id;
  const wasSimple = document.body.classList.contains("simple");
  document.body.classList.toggle("simple", simpleOn());
  if (simpleOn()) {
    if (!wasSimple) scrollTo({ top: 0 });
    // nothing else to open: no tabs, sheets or settings until the parent PIN
    if (s.target === EVERYONE || !born(s).some((c) => c.id === s.target)) s.target = born(s)[0]?.id ?? s.target;
    root.replaceChildren(simpleView(s));
    return;
  }
  const dAll = derive(s.events);
  const body = s.tab === "now" ? nowView(s, dAll)
    : s.tab === "timeline" ? timelineView(s, dAll)
    : householdView({ h: s.h, me: s.me, email: s.email, entitlement: s.entitlement, reload: () => refresh(true), signOut });
  root.replaceChildren(appHead(s), s.tab === "now" || s.tab === "timeline" ? "" : childChips(s) ?? "", el("div", { class: `tabbody ${s.tab}` }, ...body), tabBar(s));
  remind();
}

/** Simple mode's screen: the picked child, when they last fed and had a diaper, four huge buttons. */
function simpleView(s: State): Node {
  const list = born(s);
  const child = primary(s);
  const d = derive(s.events, child.id);
  const now = Date.now();
  const ago = (ms: number) => `${timeText(new Date(ms).toISOString())} (${now - ms < 60_000 ? t("just now") : t("{d} ago", { d: dur(now - ms) })})`;
  const feedEnds = d.sessions.filter((x) => x.kind !== "sleep").map((x) => x.end ?? x.start).filter((x): x is number => x !== undefined);
  const diapers = d.effective.filter((e) => e.type === "diaper" && d.status.get(e.id) === "active").map((e) => Date.parse(e.occurred_at));
  // a large icon over a large word; wet is a blue drop, dirty a brown blob
  const blob = () => el("span", { class: "simple-blob", "aria-hidden": "true" });
  const big = (cls: string, icons: Node[], label: string, run: () => unknown) =>
    el("button", { type: "button", class: `simple-btn ${cls}`, onclick: () => void run() }, el("span", { class: "simple-icons" }, ...icons), el("span", {}, label));
  return el("div", { class: "simple" },
    list.length > 1
      ? el("div", { class: "simple-kids", role: "group", "aria-label": t("Log for") },
          ...list.map((c) => el("button", { type: "button", class: "simple-kid", "aria-pressed": String(c.id === child.id),
            onclick: () => { s.target = c.id; localStorage.setItem(CHILD_KEY, c.id); draw(); } }, c.name)))
      : el("h1", { class: "simple-name" }, child.name),
    el("p", { class: "simple-last muted" },
      ...[feedEnds.length ? t("Last feed {time}", { time: ago(Math.max(...feedEnds)) }) : null,
          diapers.length ? t("Last diaper {time}", { time: ago(Math.max(...diapers)) }) : null]
        .filter((x): x is string => !!x).flatMap((x, i) => (i ? [el("br"), x] : [x]))),
    big("feed bottle", [icon("bottle")], t("Bottle"), () => logEstimatedBottle(s, child.id)),
    el("div", { class: "simple-row" },
      big("diaper", [icon("drop")], t("Wet"), () => log("diaper", { kind: "wet" })),
      big("diaper", [blob()], t("Dirty"), () => log("diaper", { kind: "dirty" }))),
    big("diaper", [icon("drop"), blob()], t("Wet + dirty"), () => log("diaper", { kind: "both" })),
    el("div", { class: "simple-foot" }, parentHold(() => leaveSheet(draw))));
}

/** Simple mode's one-tap bottle: a finished feed ending now, started the usual bottle length ago,
 *  the usual amount. The finish needs details, so Now asks a parent how much went down (and the
 *  times can be fixed on the Timeline). Undo takes back both. */
function logEstimatedBottle(s: State, child: string) {
  const now = Date.now();
  const len = usualBottleLength(derive(s.events, child), now);
  const group = { group: (s.w.newId ?? (() => crypto.randomUUID()))() };
  try {
    return write([
      ...entries(s.w, s.h, "feed.bottle.start", group, [child], new Date(now - len)),
      ...entries(s.w, s.h, "feed.bottle.finish", { ...group, consumed_fraction: 1, needs_details: true }, [child], new Date(now)),
    ], t("Bottle logged"));
  } catch (e) {
    toast((e as Error).message);
    return Promise.resolve(false);
  }
}

/** This browser's reminders (Settings → Reminders): shown while the app is open, checked on every draw and tick. */
function remind() {
  const s = state;
  if (s) void checkReminders(planReminders(s.events, s.h, children(s.h), s.me, Date.now()));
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
    root.replaceChildren(signInView({ title: t("Wee Hours"), message: t("Sign in to log from your browser, with the same account as in the app."), redirectTo: location.href, onSignedIn: render }));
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
      tab: tabFromHash() ?? "now",
      target: saved && (saved === EVERYONE || list.some((c) => c.id === saved)) ? saved : (list.find((c) => !isExpected(c)) ?? list[0]).id,
      when: null, days: 1, units: loadUnits(),
    };
    draw();
    channel?.unsubscribe();
    channel = supabase.channel(`weehours:${h.id.toLowerCase()}`, { config: { broadcast: { self: false } } })
      .on("broadcast", { event: "changed" }, () => void refresh())
      .subscribe();
  } catch (e) {
    root.replaceChildren(el("div", { class: "panel" }, el("p", { class: "error", style: "margin: 0" }, t("Couldn't load your log: {m}", { m: (e as Error).message }))));
  }
}

// Durations in the status lines move on; a missed ping is caught up every two minutes.
setInterval(() => {
  const s = state;
  if (!s) return;
  for (const line of document.querySelectorAll<HTMLElement>(".status-line[data-child]")) {
    line.lastElementChild!.textContent = statusText(status(derive(s.events, line.dataset.child!)), Date.now());
  }
  for (const strip of document.querySelectorAll<HTMLElement>(".stats[data-child]")) strip.replaceWith(childStrip(s, strip.dataset.child!));
  if (s.tab === "now") { const r = document.querySelector(".rhythm"); if (r) r.replaceWith(rhythmCard(s, derive(s.events)) ?? ""); }
  remind();
}, 30_000);
setInterval(() => void refresh(), 120_000);
document.addEventListener("visibilitychange", () => { if (document.visibilityState === "visible") void refresh(); });
document.addEventListener("focusout", () => {
  if (staleWhileTyping) setTimeout(() => { if (staleWhileTyping && !(document.activeElement instanceof HTMLInputElement) && !document.querySelector("dialog[open]")) draw(); }, 200);
});
window.addEventListener("hashchange", () => {
  const t = tabFromHash();
  if (state && t) { state.tab = t; draw(); }
});

supabase.auth.onAuthStateChange((event) => {
  if (event === "SIGNED_IN" && location.search.includes("code=")) history.replaceState(null, "", location.pathname);
});
render();

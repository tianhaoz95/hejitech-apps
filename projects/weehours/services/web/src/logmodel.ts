// The web log's rules, apart from the page so they can be tested: which buttons a child gets, the
// rows a tap appends, and how an entry reads in the timeline. Entries are built the way the Android
// app's LogService and CoreBridge build them (same types, fields and validation, via @weehours/core).
//
// Provenance: the installed iPhone and Android apps only decode the surfaces they know (Model.swift
// fails on an unknown one), so a web entry is `surface: "phone", input: "tap"` with `caller: "web"`.
// A "web" surface can come once every app in use decodes it.
import { sideText, t } from "./logi18n.ts";
import { eventTypes, fieldSpecs, SYSTEM_TYPES, registry, typeSpec, validate, type Derived, type FieldValue, type LogEvent, type Session } from "@weehours/core";

export const WEB_PROVENANCE = { surface: "phone", input: "tap", caller: "web" } as const;

export interface Child {
  id: string;
  name: string;
  birth_date: string | null;
  due_date?: string | null;
  bottle_ml?: number;
  archived?: boolean;
}

export interface Household {
  id: string;
  name: string;
  baby_id: string;
  baby_name: string;
  birth_date: string | null;
  bottle_ml?: number;
  categories?: string[];
  babies?: Child[];
  caregivers: Member[];
}

/**
 * A household member as `my_household` lists them: `role` is the label they chose ("Dad"),
 * `access` what they may do (owner, parent or caregiver, server-side in weehours.can), `perms` a
 * caregiver's switches, `avatar` a premade avatar's key (logavatars.ts).
 */
export interface Member {
  id: string;
  name: string;
  role?: string | null;
  access?: Access;
  perms?: Partial<Record<Perm, boolean>>;
  avatar?: string | null;
}

export type Access = "owner" | "parent" | "caregiver";
/** What a caregiver may do beyond logging, as the owner switched it (defaults: photos only). */
export type Perm = "edit_others" | "photos" | "invite" | "settings";
export const PERMS: Perm[] = ["edit_others", "photos", "invite", "settings"];
export const PERM_DEFAULT: Record<Perm, boolean> = { edit_others: false, photos: true, invite: false, settings: false };

export const accessOf = (h: Household, id: string): Access => h.caregivers.find((c) => c.id === id)?.access ?? "parent";

/** weehours.can: owners and parents may do everything, a caregiver what's switched on. */
export function can(h: Household, me: string, perm: Perm): boolean {
  const m = h.caregivers.find((c) => c.id === me);
  if (!m || (m.access ?? "parent") !== "caregiver") return true;
  return m.perms?.[perm] ?? PERM_DEFAULT[perm];
}

/** Who first logged an entry: the author of its edit chain's root. */
export function authorOf(all: LogEvent[], e: LogEvent): string {
  const byId = new Map(all.map((x) => [x.id, x]));
  let cur = e, hops = 0;
  while (cur.supersedes && byId.has(cur.supersedes) && hops++ < 64) cur = byId.get(cur.supersedes)!;
  return cur.logged_by;
}

/**
 * Whether you may change or undo an entry (the server's events_permitted): your own, or anyone's
 * with edit_others. Finishing a session someone started and filling in "needs details" is always allowed.
 */
export function mayChange(h: Household, me: string, all: LogEvent[], e: LogEvent, how: "edit" | "undo" = "undo"): boolean {
  if (can(h, me, "edit_others") || authorOf(all, e) === me) return true;
  return how === "edit" && (e.fields.ongoing === true || e.fields.needs_details === true);
}

export interface Writer {
  householdId: string;
  userId: string;
  /** For tests; defaults to crypto.randomUUID. */
  newId?: () => string;
}

/** The household's children that aren't archived (servers before several children: the one baby). */
export function children(h: Household): Child[] {
  const active = (h.babies ?? []).filter((b) => !b.archived);
  return active.length ? active : [{ id: h.baby_id, name: h.baby_name, birth_date: h.birth_date }];
}

/** Not born yet: a due date and no birth date (Baby.isExpected). */
export const isExpected = (c: Child) => !c.birth_date && !!c.due_date;

/**
 * The categories this household tracks: its settings, else the spec's defaults, plus movements while
 * a child is expected (the phone turns them on when it saves one: trackMovementsIfExpecting).
 */
export function enabledCategories(h: Household): string[] {
  const set = Array.isArray(h.categories) ? [...h.categories]
    : registry.categories.filter((c) => (c as { defaultEnabled?: boolean }).defaultEnabled).map((c) => c.id);
  if (!set.includes("movement") && children(h).some(isExpected)) set.push("movement");
  return set;
}

export const bottleMl = (h: Household, c: Child) => Number(c.bottle_ml ?? h.bottle_ml ?? 120) || 120;

/** One new entry, checked like the apps check it. Throws with the reason when the entry isn't valid. */
export function entry(
  w: Writer,
  h: Household,
  type: string,
  fields: Record<string, FieldValue>,
  babyId: string,
  occurredAt: Date,
  supersedes?: string,
  sessionId?: string | null,
): LogEvent {
  if (!SYSTEM_TYPES.has(type)) {
    const err = validate(type, fields, enabledCategories(h));
    if (err) throw new Error(err);
  }
  const now = new Date().toISOString();
  return {
    id: (w.newId ?? (() => crypto.randomUUID()))(),
    household_id: w.householdId,
    baby_id: babyId,
    type,
    fields,
    occurred_at: occurredAt.toISOString(),
    logged_at: now,
    logged_by: w.userId,
    provenance: { ...WEB_PROVENANCE } as LogEvent["provenance"],
    supersedes: supersedes ?? null,
    ...(sessionId ? { session_id: sessionId } : {}),
  };
}

/**
 * The same entry for several children at once (the Log-for bar's "everyone"): one entry each,
 * sharing a `group` id so undo takes them back together (LogService.forEach).
 */
export function entries(w: Writer, h: Household, type: string, fields: Record<string, FieldValue>, babyIds: string[], occurredAt: Date): LogEvent[] {
  const group: Record<string, FieldValue> = babyIds.length > 1 ? { group: (w.newId ?? (() => crypto.randomUUID()))() } : {};
  return babyIds.map((b) => entry(w, h, type, { ...fields, ...group }, b, occurredAt));
}

/** An edit: the same type, replacing the entry (LogService.edit). Answering "needs details" is one. */
export function edit(w: Writer, h: Household, old: LogEvent, fields: Record<string, FieldValue>, occurredAt?: Date, babyId?: string): LogEvent {
  const next = { ...fields };
  if (next.needs_details === false) delete next.needs_details;
  return entry(w, h, old.type, next, babyId ?? old.baby_id, occurredAt ?? new Date(old.occurred_at), old.id, old.session_id);
}

/** One step of a nursing feed while it's edited: the start, a switch (no `id` when added) or the finish. */
export interface NursingStep { id?: string; side: string; at: Date }

const sameFields = (a: Record<string, FieldValue>, b: Record<string, FieldValue>) =>
  Object.keys(a).length === Object.keys(b).length && Object.keys(a).every((k) => a[k] === b[k]);

/**
 * Rewrites a nursing feed in one go (LogService.reviseNursing in the apps). `steps` are its start then
 * each switch as edited, `switches` its switch entries before, `finish` its finish entry and time.
 * Entries whose side, time, child or `extra` fields changed are edited, switches left out are undone,
 * new ones are logged. Times are kept in order: the start before the finish, every switch between.
 */
export function reviseNursing(w: Writer, h: Household, all: LogEvent[], steps: NursingStep[], switches: string[],
                              finish: NursingStep | undefined, babyId: string, extra: Record<string, Record<string, FieldValue>> = {}): LogEvent[] {
  const byId = new Map(all.map((e) => [e.id, e]));
  const kept = new Set(steps.map((s) => s.id).filter((x): x is string => !!x));
  const s = steps.map((x) => ({ ...x }));
  const fin = finish?.at.getTime();
  if (fin !== undefined && s.length && s[0].at.getTime() >= fin) s[0].at = new Date(fin - 60_000);
  const start = s[0]?.at.getTime();
  if (start !== undefined) for (let i = 1; i < s.length; i++) {
    let ms = Math.max(s[i].at.getTime(), start + 1000);
    if (fin !== undefined) ms = Math.min(ms, fin - 1000);
    s[i].at = new Date(ms);
  }
  const out: LogEvent[] = [];
  for (const id of switches) if (!kept.has(id)) { const e = byId.get(id); if (e) out.push(undo(w, h, e)); }
  const revise = (old: LogEvent, fields: Record<string, FieldValue>, when: Date) => {
    if (sameFields(fields, old.fields) && Math.abs(Date.parse(old.occurred_at) - when.getTime()) < 1000 && old.baby_id === babyId) return;
    out.push(edit(w, h, old, fields, when, babyId));
  };
  for (const x of s) {
    const old = x.id ? byId.get(x.id) : undefined;
    if (x.id && !old) continue;
    if (old) revise(old, { ...old.fields, side: x.side, ...(extra[old.id] ?? {}) }, x.at);
    else out.push(entry(w, h, "feed.breast.switch", { side: x.side }, babyId, x.at));
  }
  const old = finish?.id ? byId.get(finish.id) : undefined;
  if (finish && old) revise(old, { ...old.fields, ...(extra[old.id] ?? {}) }, finish.at);
  return out;
}

/**
 * Undo an entry and, if it was logged for several children at once, its siblings (LogService.undoGroup).
 * `d` is the household's log (derive without a child).
 */
export function undoAll(w: Writer, h: Household, d: Derived, target: LogEvent): LogEvent[] {
  const group = target.fields.group;
  const targets = typeof group === "string"
    ? d.all.filter((e) => e.fields.group === group && d.status.get(e.id) !== "undone" && d.status.get(e.id) !== "superseded")
    : [target];
  return targets.map((e) => undo(w, h, e));
}

/** Hand duty to a caregiver, or end it (null): a household-wide system entry. */
export const duty = (w: Writer, h: Household, caregiver: string | null) =>
  entry(w, h, "duty", caregiver ? { caregiver } : {}, children(h)[0].id, new Date());

/** The shift note for whoever comes next (a note with `shift_note`). */
export const shiftNote = (w: Writer, h: Household, text: string) =>
  entry(w, h, "note", { transcript: text.trim(), shift_note: true }, children(h)[0].id, new Date());

/** The latest shift note's text, if any. */
export function latestShiftNote(d: Derived): LogEvent | undefined {
  return [...d.all].reverse().find((e) => e.type === "note" && e.fields.shift_note === true && d.status.get(e.id) === "active");
}

/** Settle a possible duplicate: merge (the second goes away) or keep both. */
export const resolve = (w: Writer, h: Household, original: string, duplicate: string, merge: boolean, babyId: string) =>
  entry(w, h, "resolve", { original, duplicate, resolution: merge ? "merge" : "keep_both" }, babyId, new Date());

// ------------------------------------------------------------------ photos

export interface Photo {
  id: string;
  entry: string;
  /** The object's key in the `weehours` bucket. */
  key: string;
  width: number;
  height: number;
  takenAt: string;
}

/** `photos/<id>.jpg` (EntryPhoto.path). */
export const photoPath = (id: string) => `photos/${id.toLowerCase()}.jpg`;

/** The `photo` entry for a picture added to an entry (LogService.attachPhoto); its id names the file. */
export function photoEntry(w: Writer, h: Household, target: LogEvent, size: { width: number; height: number }, takenAt?: Date): LogEvent {
  const id = (w.newId ?? (() => crypto.randomUUID()))();
  const fields: Record<string, FieldValue> = { attached_to: target.id, path: photoPath(id), width: size.width, height: size.height };
  if (takenAt) fields.taken_at = takenAt.toISOString();
  return { ...entry(w, h, "photo", fields, target.baby_id, new Date()), id };
}

/** Each entry's photos, counted against the root of its edit chain so they follow edits (photoCounts). */
export function photosByEntry(d: Derived): (e: LogEvent) => Photo[] {
  const byId = new Map(d.all.map((e) => [e.id, e]));
  const rootOf = (id: string) => {
    let r = id, cur = byId.get(id), hops = 0;
    while (cur?.supersedes && byId.has(cur.supersedes) && hops++ < 64) { r = cur.supersedes; cur = byId.get(r); }
    return r;
  };
  const map = new Map<string, Photo[]>();
  for (const e of d.all) {
    if (e.type !== "photo" || d.status.get(e.id) !== "active") continue;
    const entryId = e.fields.attached_to, path = e.fields.path;
    if (typeof entryId !== "string" || typeof path !== "string" || !path) continue;
    const r = rootOf(entryId);
    const list = map.get(r) ?? [];
    list.push({
      id: e.id, entry: entryId, key: `${e.household_id.toLowerCase()}/${path}`,
      width: Number(e.fields.width ?? 0), height: Number(e.fields.height ?? 0),
      takenAt: typeof e.fields.taken_at === "string" ? e.fields.taken_at : e.occurred_at,
    });
    map.set(r, list);
  }
  return (e) => map.get(rootOf(e.id)) ?? [];
}

// ------------------------------------------------------------------ Pro

export interface Entitlement {
  trial_started_at: string;
  plan?: string | null;
  expires_at?: string | null;
}

export const TRIAL_DAYS = 14;

/** Entitlement.access: lifetime, an unexpired subscription or the household's trial; logging never locks. */
export function access(e: Entitlement | null, now = Date.now()): { pro: boolean; label: string } {
  if (!e) return { pro: false, label: t("No Wee Hours Pro") };
  if (e.plan === "lifetime") return { pro: true, label: t("Wee Hours Pro (lifetime)") };
  if (e.plan && e.expires_at && Date.parse(e.expires_at) > now) return { pro: true, label: t("Wee Hours Pro ({plan})", { plan: t(e.plan) }) };
  const end = Date.parse(e.trial_started_at) + TRIAL_DAYS * 86_400_000;
  if (end > now) {
    const days = Math.ceil((end - now) / 86_400_000);
    return { pro: true, label: days === 1 ? t("Free trial: 1 day left") : t("Free trial: {n} days left", { n: days }) };
  }
  return { pro: false, label: t("Trial ended") };
}

// ------------------------------------------------------------------ settings

/**
 * What `update_household` stores: the household as my_household returns it, minus the children
 * (they have their own rows). Keys this page doesn't know are kept, as the phone's settingsJSON does.
 */
export function settingsPayload(h: Household, change: Record<string, unknown> = {}): Record<string, unknown> {
  const out: Record<string, unknown> = { ...(h as unknown as Record<string, unknown>), ...change };
  for (const k of ["babies", "baby_id", "baby_name", "birth_date"]) delete out[k];
  return out;
}

/** `update_household`'s arguments (it also renames the first child, so pass that child unchanged). */
export function updateHouseholdArgs(h: Household, change: Record<string, unknown> = {}) {
  const first = children(h)[0];
  const settings = settingsPayload(h, change);
  return { p_id: h.id, p_name: String(settings.name ?? h.name), p_baby_name: first.name, p_birth_date: first.birth_date ?? null, p_settings: settings };
}

/** A caregiver's role saved in the household settings (Settings → Household → You). */
export function withRole(h: Household, me: string, name: string, role: string): Household["caregivers"] {
  const list = (h.caregivers ?? []).map((c) => ({ ...c }));
  const mine = list.find((c) => c.id === me);
  const r = role.trim() || null;
  if (mine) { mine.name = name; mine.role = r; } else list.push({ id: me, name, role: r });
  return list;
}

/** A child row for `save_babies` (the app's Baby JSON). */
export function babyRow(c: Child & { position?: number; color?: string; default_feed?: string }) {
  const row: Record<string, unknown> = { id: c.id, name: c.name, birth_date: c.birth_date ?? null, position: c.position ?? 0, archived: !!c.archived };
  if (c.color) row.color = c.color;
  if (c.bottle_ml) row.bottle_ml = c.bottle_ml;
  if (c.default_feed) row.default_feed = c.default_feed;
  if (c.due_date && !c.birth_date) row.due_date = c.due_date;
  return row;
}

/** The new household's settings for `create_household` (Household's defaults). */
export function newHouseholdSettings(id: string, name: string, me: string, myName: string): Record<string, unknown> {
  return {
    id, name, bottle_ml: 120, default_feed: "bottle",
    categories: registry.categories.filter((c) => (c as { defaultEnabled?: boolean }).defaultEnabled).map((c) => c.id),
    caregivers: [{ id: me, name: myName }],
  };
}

/** Undo, as LogService.undo: a system entry pointing at the one it takes back. */
export const undo = (w: Writer, h: Household, target: LogEvent) => entry(w, h, "undo", {}, target.baby_id, new Date(), target.id);

/** Stop a timed activity (tummy time, play, walk): an edit of it with its minutes (LogService.stopTimed). */
export function stopTimed(w: Writer, h: Household, ongoing: LogEvent, at: Date): LogEvent {
  const fields = { ...ongoing.fields };
  delete fields.ongoing;
  fields.minutes = Math.max(1, Math.round((at.getTime() - Date.parse(ongoing.occurred_at)) / 60_000));
  return entry(w, h, ongoing.type, fields, ongoing.baby_id, new Date(ongoing.occurred_at), ongoing.id);
}

// ------------------------------------------------------------------ what's open

const isOpen = (s: Session) => s.start !== undefined && s.end === undefined && !s.abandoned;

export interface Open {
  bottle?: Session;
  breast?: Session;
  sleep?: Session;
  /** Timed activities in progress, by type. */
  timed: Map<string, LogEvent>;
}

export function open(d: Derived): Open {
  const last = (kind: Session["kind"]) => [...d.sessions].reverse().find((s) => s.kind === kind && isOpen(s));
  const timed = new Map<string, LogEvent>();
  for (const e of d.effective) {
    if (d.status.get(e.id) === "active" && e.fields.ongoing === true) timed.set(e.type, e);
  }
  return { bottle: last("bottle"), breast: last("breast"), sleep: last("sleep"), timed };
}

/** The side to offer next: the other side from the last one nursed (status's next_side). */
/** The side the last nursing didn't start on (after left → right, right goes first), as in the core's status. */
export function nextSide(d: Derived): "left" | "right" {
  const last = d.sessions.filter((s) => s.kind === "breast").at(-1)?.sides[0];
  return last === "left" ? "right" : "left";
}

/** The side a switch moves to (LogService.switchSide). */
export const switchTo = (s: Session): "left" | "right" => (s.sides.at(-1) === "left" ? "right" : "left");

// ------------------------------------------------------------------ tiles

export interface ExtraType {
  id: string;
  label: string;
  group: string;
  category: string;
  timed: boolean;
  fields: ReturnType<typeof fieldSpecs>;
}

/** The care, health and activity types the household tracks (spec `fields` types), for born children. */
export function extraTypes(h: Household): ExtraType[] {
  const on = new Set(enabledCategories(h));
  const groupOf = new Map(registry.categories.map((c) => [c.id, (c as { group?: string }).group ?? ""]));
  return eventTypes
    .filter((t) => "fields" in t && on.has(t.category) && t.category !== "movement")
    .map((t) => ({ id: t.id, label: t.label, category: t.category, group: groupOf.get(t.category) ?? "", timed: !!(t as { timed?: boolean }).timed, fields: fieldSpecs(t.id) }));
}

// ------------------------------------------------------------------ timeline

const SIDE = (s: string): string | undefined => (s === "left" || s === "right" || s === "both" ? sideText(s) : undefined);
const CONTENTS = (c: string): string | undefined => (c === "formula" ? t("formula") : c === "breast_milk" ? t("breast milk") : undefined);
const FRACTION = (f: number) => (f >= 0.99 ? t("all") : f >= 0.74 ? "¾" : f >= 0.49 ? t("half") : f >= 0.24 ? "¼" : `${Math.round(f * 100)}%`);
const num = (v: FieldValue | undefined) => (typeof v === "number" ? v : undefined);
const trim = (n: number, digits = 1) => String(Number(n.toFixed(digits)));

export interface Units {
  weight: "kg" | "lb";
  length: "cm" | "in";
}

export function weightText(grams: number, u: Units) {
  return u.weight === "lb" ? `${Math.floor(grams / 453.592)} lb ${trim((grams / 28.3495) % 16)} oz` : `${trim(grams / 1000, 2)} kg`;
}
export const lengthText = (cm: number, u: Units) => (u.length === "in" ? `${trim(cm / 2.54)} in` : `${trim(cm)} cm`);

/** How an entry reads in the timeline: what happened, then its details. */
export function describe(e: LogEvent, units: Units = { weight: "kg", length: "cm" }): { title: string; detail: string } {
  const f = e.fields;
  const bits: string[] = [];
  const ml = num(f.consumed_ml) ?? num(f.amount_ml);
  const add = (s: string | false | undefined) => s && bits.push(s);
  let title = t(typeSpec(e.type)?.label ?? e.type);
  switch (e.type) {
    case "feed.bottle.start":
      title = t("Bottle started");
      add(CONTENTS(String(f.contents)));
      break;
    case "feed.bottle.finish":
    case "feed.bottle.single":
      title = e.type === "feed.bottle.finish" ? t("Bottle finished") : t("Bottle");
      add(ml !== undefined && `${Math.round(ml)} ml`);
      add(num(f.consumed_fraction) !== undefined && t("drank {x}", { x: FRACTION(num(f.consumed_fraction)!) }));
      add(CONTENTS(String(f.contents)));
      break;
    case "feed.breast.start":
      title = t("Nursing started");
      add(SIDE(String(f.side)));
      break;
    case "feed.breast.switch":
      title = t("Switched to {side}", { side: SIDE(String(f.side)) ?? t("the other side") });
      break;
    case "feed.breast.finish":
      title = t("Nursing finished");
      break;
    case "feed.solids":
      add(typeof f.food === "string" && f.food);
      add(typeof f.amount === "string" && t(f.amount));
      add(typeof f.reaction === "string" && f.reaction !== "none" && t("reaction: {r}", { r: t(f.reaction.replace("_", " ")) }));
      break;
    case "diaper":
      title = f.kind === "both" ? t("Diaper · wet and dirty") : typeof f.kind === "string" ? t("Diaper · {kind}", { kind: t(f.kind) }) : t("Diaper");
      add(f.needs_details === true && t("needs details"));
      add(typeof f.stool_color === "string" && t(f.stool_color));
      add(f.rash === "yes" && t("rash"));
      add(f.blowout === "yes" && t("blowout"));
      break;
    case "pump":
      title = t("Pumped");
      add(ml !== undefined && `${Math.round(ml)} ml`);
      add(typeof f.storage === "string" && f.storage !== "fed" && t(f.storage === "freezer" ? "to the freezer" : "to the fridge"));
      break;
    case "weight":
      add(num(f.grams) !== undefined && weightText(num(f.grams)!, units));
      break;
    case "height":
    case "head":
      add(num(f.height_cm ?? f.head_cm) !== undefined && lengthText(num(f.height_cm ?? f.head_cm)!, units));
      break;
    case "note":
      title = f.shift_note === true ? t("Shift note") : t("Note");
      add(typeof f.transcript === "string" && f.transcript);
      break;
    default:
      for (const s of fieldSpecs(e.type)) {
        const v = f[s.key];
        if (v === undefined) continue;
        if (s.kind === "choice") add(t(s.options?.find((o) => o.key === v)?.label ?? String(v)));
        else if (s.kind === "number") add(s.unit === "minutes" ? t("{n} min", { n: String(v) }) : s.unit === "celsius" ? `${v} °C` : String(v));
        else add(String(v));
      }
      add(f.ongoing === true && t("in progress"));
  }
  if (e.type !== "note") add(typeof f.note === "string" && f.note);
  return { title, detail: bits.join(" · ") };
}

/** The colour family of an entry, as the apps tint them. */
export function tint(type: string): "feed" | "diaper" | "sleep" | "other" {
  if (type.startsWith("feed.") || type === "pump") return "feed";
  if (type === "diaper") return "diaper";
  if (type.startsWith("sleep.")) return "sleep";
  return "other";
}

/**
 * The entries a timeline shows since `since`, newest first: the child's data entries and the
 * household's notes, latest version of each edit, without undone or merged ones (possible duplicates
 * stay, as on the phone, until someone resolves them there).
 */
export function timeline(d: Derived, since: number): LogEvent[] {
  const shown = new Set(["active", "duplicate_unresolved"]);
  return d.all
    .filter((e) => (!SYSTEM_TYPES.has(e.type) || e.type === "note") && shown.has(d.status.get(e.id) ?? ""))
    .filter((e) => Date.parse(e.occurred_at) >= since)
    .sort((a, b) => Date.parse(b.occurred_at) - Date.parse(a.occurred_at) || b.logged_at.localeCompare(a.logged_at));
}

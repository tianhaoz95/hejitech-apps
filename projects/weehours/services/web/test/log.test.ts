// The web log's rules (src/logmodel.ts): rows like the apps write them, what's open, undo and the timeline.
import { describe as suite, expect, it } from "vitest";
import { derive, sideStretches, status, statusLine, type LogEvent } from "@weehours/core";
import {
  access, babyRow, children, describe, duty, edit, enabledCategories, entries, entry, extraTypes, isExpected, latestShiftNote, newHouseholdSettings,
  nextSide, open, photoEntry, photosByEntry, resolve, reviseNursing, settingsPayload, shiftNote, stopTimed, switchTo, timeline, undo, undoAll, updateHouseholdArgs,
  WEB_PROVENANCE, withRole, type Household, type Writer,
} from "../src/logmodel.ts";

const HH = "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa";
const MIA = "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb";
const LEO = "cccccccc-cccc-4ccc-8ccc-cccccccccccc";
const ME = "dddddddd-dddd-4ddd-8ddd-dddddddddddd";

let n = 0;
const w: Writer = { householdId: HH, userId: ME, newId: () => `00000000-0000-4000-8000-${String(++n).padStart(12, "0")}` };
const h: Household = {
  id: HH, name: "Home", baby_id: MIA, baby_name: "Mia", birth_date: "2026-12-01", bottle_ml: 90,
  categories: ["bottle", "breast", "diaper", "sleep", "growth", "bath", "tummy_time", "temperature"],
  babies: [
    { id: MIA, name: "Mia", birth_date: "2026-12-01" },
    { id: LEO, name: "Leo", birth_date: null, due_date: "2027-05-01" },
    { id: "eeeeeeee-eeee-4eee-8eee-eeeeeeeeeeee", name: "Old", birth_date: "2020-01-01", archived: true },
  ],
  caregivers: [{ id: ME, name: "Sam" }],
};
const at = (min: number) => new Date(Date.UTC(2026, 11, 24, 10, min));

suite("web log", () => {
  it("writes rows the apps read: phone/tap provenance with caller web, validated", () => {
    const e = entry(w, h, "diaper", { kind: "wet" }, MIA, at(0));
    expect(e).toMatchObject({ household_id: HH, baby_id: MIA, type: "diaper", logged_by: ME, occurred_at: at(0).toISOString(), supersedes: null });
    expect(e.provenance).toEqual(WEB_PROVENANCE);
    expect(["phone", "watch", "glasses", "ring", "mcp", "widget", "siri"]).toContain(e.provenance.surface);
    expect(() => entry(w, h, "diaper", {}, MIA, at(0))).toThrow(/kind/);
    expect(() => entry(w, h, "feed.solids", { food: "pear" }, MIA, at(0))).toThrow(/turned off/);
    expect(() => entry(w, h, "temperature", {}, MIA, at(0))).toThrow(/temp_c/);
  });

  it("lists active children and knows who isn't born yet", () => {
    expect(children(h).map((c) => c.name)).toEqual(["Mia", "Leo"]);
    expect(isExpected(children(h)[1])).toBe(true);
    expect(isExpected(children(h)[0])).toBe(false);
  });

  it("falls back to the spec's default categories", () => {
    const cats = enabledCategories({ ...h, categories: undefined });
    expect(cats).toContain("diaper");
    expect(cats).not.toContain("bath");
    expect(cats).toContain("movement"); // Leo isn't born yet
    expect(enabledCategories({ ...h, categories: undefined, babies: [h.babies![0]] })).not.toContain("movement");
  });

  it("offers the tracked care, health and activity types", () => {
    const ids = extraTypes(h).map((t) => t.id);
    expect(ids).toEqual(expect.arrayContaining(["bath", "tummy_time", "temperature"]));
    expect(ids).not.toContain("potty");
    expect(extraTypes(h).find((t) => t.id === "tummy_time")?.timed).toBe(true);
  });

  it("follows nursing sides and open sessions", () => {
    const start = entry(w, h, "feed.breast.start", { side: "left" }, MIA, at(0));
    let d = derive([start], MIA);
    expect(open(d).breast).toBeDefined();
    expect(switchTo(open(d).breast!)).toBe("right");
    const sw = entry(w, h, "feed.breast.switch", { side: "right" }, MIA, at(10));
    const fin = entry(w, h, "feed.breast.finish", {}, MIA, at(20));
    d = derive([start, sw, fin], MIA);
    expect(open(d).breast).toBeUndefined();
    expect(nextSide(d)).toBe("right");
    expect(statusLine(status(d), at(80).getTime())).toBe("Fed 1h20m ago · right next");
  });

  it("opens and closes bottles and sleep per child", () => {
    const bottle = entry(w, h, "feed.bottle.start", {}, MIA, at(0));
    const sleep = entry(w, h, "sleep.start", {}, MIA, at(5));
    expect(open(derive([bottle, sleep], MIA))).toMatchObject({ bottle: expect.anything(), sleep: expect.anything() });
    expect(open(derive([bottle, sleep], LEO)).bottle).toBeUndefined();
    const done = entry(w, h, "feed.bottle.finish", { consumed_fraction: 0.75 }, MIA, at(15));
    expect(open(derive([bottle, sleep, done], MIA)).bottle).toBeUndefined();
  });

  it("undoes an entry and drops it from the timeline", () => {
    const e = entry(w, h, "diaper", { kind: "dirty" }, MIA, at(0));
    const u = undo(w, h, e);
    expect(u).toMatchObject({ type: "undo", supersedes: e.id, baby_id: MIA, fields: {} });
    expect(timeline(derive([e], MIA), 0).map((x) => x.id)).toEqual([e.id]);
    expect(timeline(derive([e, u], MIA), 0)).toEqual([]);
  });

  it("starts and stops a timed activity as an edit with its minutes", () => {
    const going = entry(w, h, "tummy_time", { ongoing: true }, MIA, at(0));
    expect(open(derive([going], MIA)).timed.get("tummy_time")?.id).toBe(going.id);
    const stopped = stopTimed(w, h, going, at(12));
    expect(stopped).toMatchObject({ type: "tummy_time", fields: { minutes: 12 }, supersedes: going.id, occurred_at: going.occurred_at });
    const d = derive([going, stopped], MIA);
    expect(open(d).timed.size).toBe(0);
    expect(timeline(d, 0).map((x) => x.id)).toEqual([stopped.id]);
  });

  it("shows notes and newest entries first, within the window", () => {
    const old = entry(w, h, "diaper", { kind: "wet" }, MIA, at(0));
    const newer = entry(w, h, "sleep.start", {}, MIA, at(30));
    const note = entry(w, h, "note", { transcript: "Fussy after the bath" }, MIA, at(20));
    const leo = entry(w, h, "movement", {}, LEO, at(25));
    const d = derive([old, newer, note, leo], MIA);
    expect(timeline(d, 0).map((x) => x.type)).toEqual(["sleep.start", "note", "diaper"]);
    expect(timeline(d, at(10).getTime()).map((x) => x.type)).toEqual(["sleep.start", "note"]);
  });

  it("describes entries in words", () => {
    const e = (type: string, fields: Record<string, string | number | boolean>) => entry(w, all, type, fields, MIA, at(0)) as LogEvent;
    const all = { ...h, categories: ["bottle", "diaper", "growth", "temperature", "tummy_time"] };
    expect(describe(e("feed.bottle.single", { consumed_ml: 90 }))).toEqual({ title: "Bottle", detail: "90 ml" });
    expect(describe(e("feed.bottle.finish", { consumed_fraction: 0.75 })).detail).toBe("drank ¾");
    expect(describe(e("diaper", { kind: "both" })).title).toBe("Diaper · wet and dirty");
    expect(describe(e("weight", { grams: 4200 })).detail).toBe("4.2 kg");
    expect(describe(e("weight", { grams: 4200 }), { weight: "lb", length: "cm" }).detail).toBe("9 lb 4.2 oz");
    expect(describe(e("height", { height_cm: 55 }), { weight: "kg", length: "in" }).detail).toBe("21.7 in");
    expect(describe(e("temperature", { temp_c: 37.8 }))).toEqual({ title: "Temperature", detail: "37.8 °C" });
    expect(describe(e("tummy_time", { ongoing: true })).detail).toBe("in progress");
    expect(describe(e("note", { transcript: "hi" }))).toEqual({ title: "Note", detail: "hi" });
  });

  it("logs for everyone as one group that undoes together", () => {
    const born = { ...h, babies: [h.babies![0], { id: LEO, name: "Leo", birth_date: "2026-12-01" }] };
    const rows = entries(w, born, "diaper", { kind: "wet" }, [MIA, LEO], at(0));
    expect(rows.map((r) => r.baby_id)).toEqual([MIA, LEO]);
    expect(rows[0].fields.group).toBeTypeOf("string");
    expect(rows[1].fields.group).toBe(rows[0].fields.group);
    expect(entries(w, born, "diaper", { kind: "wet" }, [MIA], at(0))[0].fields.group).toBeUndefined();
    const undos = undoAll(w, born, derive(rows), rows[0]);
    expect(undos.map((u) => u.supersedes)).toEqual(rows.map((r) => r.id));
    expect(timeline(derive([...rows, ...undos], LEO), 0)).toEqual([]);
  });

  it("edits keep the session, move time and child, and answer needs details", () => {
    const tilt = entry(w, h, "diaper", { needs_details: true }, MIA, at(0));
    const fixed = edit(w, h, tilt, { kind: "dirty", needs_details: false }, at(5));
    expect(fixed).toMatchObject({ type: "diaper", supersedes: tilt.id, fields: { kind: "dirty" }, occurred_at: at(5).toISOString() });
    expect(fixed.fields).not.toHaveProperty("needs_details");
    const d = derive([tilt, fixed], MIA);
    expect(timeline(d, 0).map((x) => x.id)).toEqual([fixed.id]);
    const withSession = { ...entry(w, h, "sleep.start", {}, MIA, at(0)), session_id: "s1" };
    expect(edit(w, h, withSession, {}).session_id).toBe("s1");
    expect(() => edit(w, h, tilt, { kind: "soggy" })).toThrow(/invalid kind/);
  });

  it("adds photos to an entry and keeps them through its edits", () => {
    const start = entry(w, h, "sleep.start", {}, MIA, at(0));
    const photo = photoEntry(w, h, start, { width: 2048, height: 1536 }, at(1));
    expect(photo).toMatchObject({ type: "photo", baby_id: MIA, fields: { attached_to: start.id, path: `photos/${photo.id}.jpg`, width: 2048, height: 1536, taken_at: at(1).toISOString() } });
    const later = edit(w, h, start, {}, at(2));
    const d = derive([start, photo, later]);
    expect(photosByEntry(d)(later).map((p) => p.key)).toEqual([`${HH}/photos/${photo.id}.jpg`]);
    const gone = derive([start, photo, later, undo(w, h, photo)]);
    expect(photosByEntry(gone)(later)).toEqual([]);
  });

  it("hands duty over, keeps the latest shift note and settles duplicates", () => {
    const on = duty(w, h, ME);
    expect(derive([on]).duty?.caregiver).toBe(ME);
    expect(derive([on, { ...duty(w, h, null), logged_at: new Date(Date.parse(on.logged_at) + 1000).toISOString() }]).duty?.caregiver).toBeNull();
    const a = shiftNote(w, h, " Fed at 3, next one left ");
    expect(a.fields).toEqual({ transcript: "Fed at 3, next one left", shift_note: true });
    expect(latestShiftNote(derive([a]))?.id).toBe(a.id);
    expect(resolve(w, h, "o", "d", true, MIA).fields).toEqual({ original: "o", duplicate: "d", resolution: "merge" });
  });

  it("knows the household's Pro access like Entitlement.access", () => {
    const now = Date.UTC(2026, 11, 24);
    expect(access({ trial_started_at: new Date(now - 3 * 86_400_000).toISOString() }, now)).toEqual({ pro: true, label: "Free trial: 11 days left" });
    expect(access({ trial_started_at: new Date(now - 30 * 86_400_000).toISOString() }, now).pro).toBe(false);
    expect(access({ trial_started_at: "2026-01-01T00:00:00Z", plan: "yearly", expires_at: new Date(now + 86_400_000).toISOString() }, now).pro).toBe(true);
    expect(access({ trial_started_at: "2026-01-01T00:00:00Z", plan: "monthly", expires_at: new Date(now - 1).toISOString() }, now).pro).toBe(false);
    expect(access({ trial_started_at: "2026-01-01T00:00:00Z", plan: "lifetime" }, now).pro).toBe(true);
    expect(access(null, now).pro).toBe(false);
  });

  it("saves settings like the phone: the whole household minus its children, unknown keys kept", () => {
    const withExtra = { ...h, reminders: { adaptive: true }, night_start: 1260 } as Household;
    const p = settingsPayload(withExtra, { categories: ["diaper"] });
    expect(p).toMatchObject({ id: HH, name: "Home", categories: ["diaper"], reminders: { adaptive: true }, night_start: 1260 });
    for (const k of ["babies", "baby_id", "baby_name", "birth_date"]) expect(p).not.toHaveProperty(k);
    expect(updateHouseholdArgs(withExtra, { name: "The Lees" })).toMatchObject({ p_id: HH, p_name: "The Lees", p_baby_name: "Mia", p_birth_date: "2026-12-01" });
    expect(withRole(h, ME, "Sam", " Dad ")).toEqual([{ id: ME, name: "Sam", role: "Dad" }]);
    expect(withRole({ ...h, caregivers: [] }, ME, "Sam", "")).toEqual([{ id: ME, name: "Sam", role: null }]);
  });

  it("writes child rows and new households like the app", () => {
    expect(babyRow({ id: LEO, name: "Leo", birth_date: null, due_date: "2027-05-01", position: 1 }))
      .toEqual({ id: LEO, name: "Leo", birth_date: null, position: 1, archived: false, due_date: "2027-05-01" });
    expect(babyRow({ id: MIA, name: "Mia", birth_date: "2026-12-01", due_date: "2026-12-05", bottle_ml: 90 }))
      .toEqual({ id: MIA, name: "Mia", birth_date: "2026-12-01", position: 0, archived: false, bottle_ml: 90 });
    const s = newHouseholdSettings(HH, "Mia's family", ME, "Sam");
    expect(s).toMatchObject({ id: HH, name: "Mia's family", bottle_ml: 120, caregivers: [{ id: ME, name: "Sam" }] });
    expect(s.categories).toEqual(expect.arrayContaining(["bottle", "breast", "diaper", "sleep"]));
  });

  it("rewrites a nursing feed: sides, switches and every time, kept in order", () => {
    const start = entry(w, h, "feed.breast.start", { side: "left" }, MIA, at(0));
    const sw = entry(w, h, "feed.breast.switch", { side: "right" }, MIA, at(10));
    const fin = entry(w, h, "feed.breast.finish", {}, MIA, at(30));
    const events = [start, sw, fin];
    const s0 = derive(events, MIA).sessions[0];
    expect(s0.switchEvents).toEqual([sw.id]);
    // started earlier on the right, the switch dropped, one added (typed before the start: kept inside), finished later
    const rows = reviseNursing(w, h, events, [{ id: start.id, side: "right", at: at(-5) }, { side: "left", at: at(-20) }], [sw.id],
      { id: fin.id, side: "", at: at(40) }, MIA);
    expect(rows.map((r) => r.type)).toEqual(["undo", "feed.breast.start", "feed.breast.switch", "feed.breast.finish"]);
    const s1 = derive([...events, ...rows], MIA).sessions.find((x) => x.kind === "breast")!;
    expect(s1.sides).toEqual(["right", "left"]);
    expect(s1.start).toBe(at(-5).getTime());
    expect(s1.end).toBe(at(40).getTime());
    expect(s1.switchEvents?.length).toBe(1);
    // the composition bar's stretches, in order
    const byId = new Map([...events, ...rows].map((x) => [x.id, x]));
    expect(sideStretches(s1, (id) => byId.get(id)).map((p) => [p.side, Math.round(p.ms / 60_000)])).toEqual([["right", 0], ["left", 45]]);
    // nothing changed: nothing written
    expect(reviseNursing(w, h, [...events, ...rows], [{ id: s1.startEvent, side: "right", at: at(-5) }], [], undefined, MIA)).toEqual([]);
  });
});

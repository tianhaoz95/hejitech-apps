// Editing an entry: its time, its child and its details, written as an edit (same type, replacing
// it). Fields this form doesn't show are kept. Answering "needs details" (a tilt-logged diaper or
// bottle without its amount) is the same edit, without the flag.
import { t } from "./logi18n.ts";
import { fieldSpecs, STOOL_COLORS, type FieldValue, type LogEvent } from "@weehours/core";
import { describe, isExpected, type Child, type NursingStep, type Units } from "./logmodel.ts";
import { el, localInput, numberInput, select, sheet, switchInput, switchRow } from "./logui.ts";

type Input = HTMLInputElement | HTMLSelectElement | HTMLTextAreaElement;

interface Field {
  label: string;
  input: Input;
  /** Writes the input into `f` (or removes the key when empty). */
  read: (f: Record<string, FieldValue>) => void;
}

const opt = (keys: string[], labels: Record<string, string> = {}): [string, string][] => [["", "—"], ...keys.map((k): [string, string] => [k, t(labels[k] ?? k.replace("_", " "))])];

function choice(label: string, key: string, options: [string, string][], f: Record<string, FieldValue>): Field {
  const input = select(label, options, typeof f[key] === "string" ? String(f[key]) : "");
  return { label, input, read: (o) => { if (input.value) o[key] = input.value; else delete o[key]; } };
}

function number(label: string, key: string, f: Record<string, FieldValue>, scale = 1, step = "any"): Field {
  const input = numberInput(label, { step });
  if (typeof f[key] === "number") input.value = String(Number(((f[key] as number) / scale).toFixed(2)));
  return { label, input, read: (o) => { if (input.valueAsNumber > 0) o[key] = Number((input.valueAsNumber * scale).toFixed(2)); else delete o[key]; } };
}

function text(label: string, key: string, f: Record<string, FieldValue>, area = false): Field {
  const input = area ? el("textarea", { rows: "3", maxlength: "500" }) : el("input", { type: "text", maxlength: "200" });
  input.value = typeof f[key] === "string" ? String(f[key]) : "";
  return { label, input, read: (o) => { if (input.value.trim()) o[key] = input.value.trim(); else delete o[key]; } };
}

function yesNo(label: string, key: string, f: Record<string, FieldValue>): Field {
  const input = switchInput(f[key] === "yes");
  return { label, input, read: (o) => { if (input.checked) o[key] = "yes"; else delete o[key]; } };
}

function fieldsFor(e: LogEvent, units: Units): Field[] {
  const f = e.fields;
  const contents = choice(t("Contents"), "contents", opt(["formula", "breast_milk"], { breast_milk: "breast milk" }), f);
  switch (e.type) {
    case "feed.bottle.start":
      return [contents];
    case "feed.bottle.finish":
    case "feed.bottle.single":
      return [number(t("Drank (ml)"), "consumed_ml", f), choice(t("Or how much of the bottle"), "consumed_fraction", [["", "—"], ["1", t("All")], ["0.75", "¾"], ["0.5", t("Half")], ["0.25", "¼"]], { consumed_fraction: f.consumed_fraction !== undefined ? String(f.consumed_fraction) : "" }), contents]
        .map((x, i) => (i === 1 ? { ...x, read: (o: Record<string, FieldValue>) => { if (x.input.value) o.consumed_fraction = Number(x.input.value); else delete o.consumed_fraction; } } : x));
    case "feed.breast.start":
    case "feed.breast.switch":
      return [choice(t("Side"), "side", opt(["left", "right", "both"]), f)];
    case "feed.solids":
      return [text(t("Food"), "food", f), choice(t("Amount"), "amount", opt(["taste", "some", "most", "all"]), f), choice(t("Reaction"), "reaction", opt(["none", "rash", "hives", "vomiting", "diarrhea", "gas", "spit_up"]), f)];
    case "diaper":
      return [choice(t("Kind"), "kind", opt(["wet", "dirty", "both", "dry"], { both: "wet and dirty" }), f), choice(t("Stool colour"), "stool_color", opt(STOOL_COLORS), f), yesNo(t("Rash"), "rash", f), yesNo(t("Blowout"), "blowout", f)];
    case "pump":
      return [number(t("Amount (ml)"), "amount_ml", f), number(t("Minutes"), "minutes", f), choice(t("Storage"), "storage", opt(["fridge", "freezer", "fed"], { fed: "fed straight away" }), f)];
    case "weight":
      return [units.weight === "lb" ? number(t("Weight (lb)"), "grams", f, 453.592) : number(t("Weight (kg)"), "grams", f, 1000)];
    case "height":
      return [number(t("Height ({unit})", { unit: units.length }), "height_cm", f, units.length === "in" ? 2.54 : 1)];
    case "head":
      return [number(t("Head size ({unit})", { unit: units.length }), "head_cm", f, units.length === "in" ? 2.54 : 1)];
    case "note":
      return [text(t("Note"), "transcript", f, true)];
    default:
      return fieldSpecs(e.type).map((s) => {
        const label = t(s.label ?? (s.key === "minutes" ? "Minutes" : s.key));
        if (s.kind === "choice") return choice(label, s.key, [["", "—"], ...(s.options ?? []).map((o): [string, string] => [o.key, t(o.label)])], f);
        if (s.kind === "number") return number(s.unit === "celsius" ? `${label} (°C)` : label, s.key, f);
        return text(label, s.key, f);
      });
  }
}

export interface EditResult {
  fields: Record<string, FieldValue>;
  occurredAt: Date;
  babyId: string;
}

/** The edit sheet; `save` writes the edit and returns whether it worked. */
export function editSheet(e: LogEvent, kids: Child[], units: Units, save: (r: EditResult) => Promise<boolean>) {
  const fields = fieldsFor(e, units);
  const note = e.type !== "note" ? text(t("Note"), "note", e.fields) : null;
  const when = el("input", { type: "datetime-local", max: localInput(new Date()) });
  when.value = localInput(new Date(e.occurred_at));
  const movement = e.type === "movement" || e.type === "kick_count";
  const eligible = kids.filter((c) => isExpected(c) === movement);
  const child = eligible.length > 1 && e.type !== "note" ? select(t("Child"), eligible.map((c) => [c.id, c.name]), e.baby_id) : null;
  const error = el("p", { class: "error", hidden: true });
  const row = (label: string, input: Node) => (input instanceof HTMLInputElement && input.type === "checkbox" ? switchRow(input, label) : el("label", { class: "field" }, el("span", {}, label), input));
  return sheet(t("Edit {what}", { what: describe(e, units).title.toLowerCase() }), (close) => {
    const form = el("form", { class: "editform" },
      row(t("When"), when),
      child ? row(t("Child"), child) : null,
      ...fields.map((f) => row(f.label, f.input)),
      note ? row(note.label, note.input) : null,
      error,
      el("div", { class: "row" }, el("button", { class: "btn primary", type: "submit" }, t("Save")), el("button", { class: "btn secondary", type: "button", onclick: close }, t("Cancel"))));
    form.addEventListener("submit", async (ev) => {
      ev.preventDefault();
      const out: Record<string, FieldValue> = { ...e.fields };
      for (const f of fields) f.read(out);
      note?.read(out);
      if (e.fields.needs_details === true) out.needs_details = false; // answered
      const at = when.value ? new Date(when.value) : new Date(e.occurred_at);
      if (at.getTime() > Date.now() + 60_000) { error.textContent = t("That time is in the future."); error.hidden = false; return; }
      if (await save({ fields: out, occurredAt: at, babyId: child?.value ?? e.baby_id })) close();
    });
    return [form];
  });
}

export interface FeedEdit {
  steps: NursingStep[];
  finish?: NursingStep;
  babyId: string;
  /** This entry's note. */
  note: string;
}

/**
 * Editing a nursing feed from any of its entries: when it started and on which side, each switch
 * (move, remove or add one) and when it finished, all changeable, saved together.
 */
export function nursingSheet(e: LogEvent, feed: { steps: NursingStep[]; finish?: NursingStep }, kids: Child[], units: Units, save: (r: FeedEdit) => Promise<boolean>) {
  type Row = { id?: string; side: string; at: string };
  const rows: Row[] = feed.steps.map((s) => ({ id: s.id, side: s.side, at: localInput(s.at) }));
  const finish = feed.finish ? el("input", { type: "datetime-local", max: localInput(new Date()) }) : null;
  if (finish && feed.finish) finish.value = localInput(feed.finish.at);
  const eligible = kids.filter((c) => !isExpected(c));
  const child = eligible.length > 1 ? select(t("Child"), eligible.map((c) => [c.id, c.name]), e.baby_id) : null;
  const note = text(t("Note"), "note", e.fields);
  const error = el("p", { class: "error", hidden: true });
  const list = el("div", { class: "feedsteps" });
  const field = (label: string, input: Node) => el("label", { class: "field" }, el("span", {}, label), input);
  const draw = () => {
    list.replaceChildren(...rows.map((r, i) => {
      const sides: [string, string][] = [["left", t("left")], ["right", t("right")], ...(r.side === "both" ? [["both", t("both")] as [string, string]] : [])];
      const side = select(i === 0 ? t("Started on") : t("Switched to"), sides, r.side);
      side.addEventListener("change", () => { r.side = side.value; });
      const when = el("input", { type: "datetime-local", max: localInput(new Date()) });
      when.value = r.at;
      when.addEventListener("input", () => { r.at = when.value; });
      return el("div", { class: "feedstep" },
        field(i === 0 ? t("Started on") : t("Switched to"), side),
        field(t("When"), when),
        i === 0 ? null : el("button", { class: "btn secondary", type: "button", onclick: () => { rows.splice(i, 1); draw(); } }, t("Remove this switch")));
    }));
  };
  draw();
  const add = el("button", { class: "btn secondary", type: "button", onclick: () => {
    // halfway through the rest of the feed, like the apps
    const last = rows[rows.length - 1];
    const from = new Date(last.at).getTime();
    const until = finish?.value ? new Date(finish.value).getTime() : Date.now();
    rows.push({ side: last.side === "left" ? "right" : "left", at: localInput(new Date(from + Math.max(0, until - from) / 2)) });
    draw();
  } }, t("Add a switch"));
  return sheet(t("Edit {what}", { what: describe(e, units).title.toLowerCase() }), (close) => {
    const form = el("form", { class: "editform" },
      child ? field(t("Child"), child) : null,
      list, add,
      finish ? field(t("Finished"), finish) : null,
      el("p", { class: "muted small" }, t("When it started and on which side, each switch, and when it finished.")),
      field(note.label, note.input),
      error,
      el("div", { class: "row" }, el("button", { class: "btn primary", type: "submit" }, t("Save")), el("button", { class: "btn secondary", type: "button", onclick: close }, t("Cancel"))));
    form.addEventListener("submit", async (ev) => {
      ev.preventDefault();
      const times = [...rows.map((r) => r.at), ...(finish ? [finish.value] : [])].map((v) => new Date(v));
      if (times.some((d) => isNaN(d.getTime()))) { error.textContent = t("That time is in the future."); error.hidden = false; return; }
      if (times.some((d) => d.getTime() > Date.now() + 60_000)) { error.textContent = t("That time is in the future."); error.hidden = false; return; }
      // an untouched time keeps its seconds
      const keep = (orig: Date | undefined, v: string) => (orig && localInput(orig) === v ? orig : new Date(v));
      const steps = rows.map((r) => ({ id: r.id, side: r.side, at: keep(feed.steps.find((s) => s.id && s.id === r.id)?.at, r.at) }));
      const fin = finish && feed.finish ? { id: feed.finish.id, side: "", at: keep(feed.finish.at, finish.value) } : undefined;
      if (await save({ steps, finish: fin, babyId: child?.value ?? e.baby_id, note: note.input.value.trim() })) close();
    });
    return [form];
  });
}

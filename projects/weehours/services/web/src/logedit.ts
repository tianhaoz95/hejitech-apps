// Editing an entry: its time, its child and its details, written as an edit (same type, replacing
// it). Fields this form doesn't show are kept. Answering "needs details" (a tilt-logged diaper or
// bottle without its amount) is the same edit, without the flag.
import { t } from "./logi18n.ts";
import { fieldSpecs, STOOL_COLORS, type FieldValue, type LogEvent } from "@weehours/core";
import { describe, isExpected, type Child, type Units } from "./logmodel.ts";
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

// Small UI pieces shared by the web log's files (log.ts, logedit.ts, logphotos.ts, loghousehold.ts).
import { el } from "./supabase.ts";
import { icon } from "./logicons.ts";
import { locale, t } from "./logi18n.ts";

export { el };

export const btn = (label: string, onclick: () => void, cls = "secondary", attrs: Record<string, string> = {}) =>
  el("button", { class: `btn ${cls}`, type: "button", onclick, ...attrs }, label);

export function numberInput(placeholder: string, attrs: Record<string, string> = {}) {
  return el("input", { type: "number", inputmode: "decimal", min: "0", step: "any", placeholder, class: "num", ...attrs });
}

export function select(label: string, options: [string, string][], value = "", attrs: Record<string, string> = {}) {
  return el("select", { "aria-label": label, ...attrs }, ...options.map(([v, text]) => el("option", { value: v, selected: v === value }, text)));
}

/** A one-line form: inputs, then a button that reads them; cleared after a good save. */
export function inline(label: string, inputs: HTMLElement[], submit: () => Promise<boolean> | boolean | undefined) {
  const form = el("form", { class: "inline" }, ...inputs, el("button", { class: "btn secondary small", type: "submit" }, label));
  form.addEventListener("submit", async (ev) => {
    ev.preventDefault();
    if (await submit()) form.reset();
  });
  return form;
}

export function toast(text: string, action?: { label: string; run: () => void }) {
  document.querySelector(".toast")?.remove();
  const t = el("div", { class: "toast", role: "status" }, el("span", {}, text));
  if (action) t.append(el("button", { class: "toast-action", type: "button", onclick: () => { t.remove(); action.run(); } }, action.label));
  document.body.append(t);
  setTimeout(() => t.remove(), action ? 9000 : 5000);
}

/**
 * A modal sheet (a bottom sheet on phones, a dialog on wider screens); resolves when it closes.
 * `body` gets a close function.
 */
export function sheet(title: string, body: (close: () => void) => (Node | null)[], sub?: string): Promise<void> {
  return new Promise((done) => {
    const d = el("dialog", { class: "sheet" });
    const close = () => d.close();
    d.append(
      el("div", { class: "sheet-head" },
        el("div", {}, el("h2", {}, title), sub ? el("div", { class: "muted small" }, sub) : null),
        el("button", { class: "iconbtn", type: "button", onclick: close, "aria-label": t("Close") }, icon("close"))),
      ...body(close).filter((n): n is Node => !!n));
    d.addEventListener("close", () => { d.remove(); done(); });
    d.addEventListener("click", (ev) => { if (ev.target === d) close(); });
    document.body.append(d);
    d.showModal();
  });
}

/** A full-width choice in a sheet: runs, then closes it. */
export function action(label: string, run: () => unknown, close: () => void, opts: { cls?: string; ic?: string; sub?: string } = {}) {
  return el("button", { type: "button", class: `choice ${opts.cls ?? ""}`, onclick: async () => { await run(); close(); } },
    opts.ic ? icon(opts.ic) : null, el("span", { class: "choice-t" }, label, opts.sub ? el("small", {}, opts.sub) : null));
}

export interface TileOpts {
  kind: string;
  ic: string;
  title: string;
  sub?: string;
  onclick?: () => void;
  live?: boolean;
  /** A small round button in the top right corner (a photo, more options). */
  corner?: Node | null;
  /** Buttons along the bottom (a diaper's kinds, nursing's switch and finish). */
  chips?: Node[];
  label?: string;
}

/** A Now tile like the app's: tinted, icon on top, a title and a line under it. */
export function tile(o: TileOpts) {
  const inner = [icon(o.ic, "ic tile-ic"), el("span", { class: "tile-txt" }, el("span", { class: "t" }, o.title), o.sub ? el("span", { class: "s" }, o.live ? el("span", { class: "dot" }) : null, o.sub) : null)];
  const hit = o.onclick
    ? el("button", { type: "button", class: "tile-hit", onclick: o.onclick, ...(o.label ? { "aria-label": o.label } : {}) }, ...inner)
    : el("div", { class: "tile-hit static" }, ...inner);
  return el("div", { class: `tile ${o.kind}${o.live ? " live" : ""}${o.chips?.length ? " has-chips" : ""}` },
    hit,
    o.corner ? el("div", { class: "tile-corner" }, o.corner) : null,
    o.chips?.length ? el("div", { class: "tile-chips" }, ...o.chips) : null);
}

export const chipBtn = (label: string, onclick: () => void, attrs: Record<string, string> = {}) =>
  el("button", { type: "button", class: "tchip", onclick, ...attrs }, label);

export const iconBtn = (name: string, label: string, onclick: () => void) =>
  el("button", { type: "button", class: "iconbtn", "aria-label": label, title: label, onclick }, icon(name));

/** An iOS-style on/off switch: a real checkbox (forms, keyboard and screen readers as usual) drawn as a sliding toggle. */
export function switchInput(checked: boolean, attrs: Record<string, string> = {}) {
  const input = el("input", { type: "checkbox", class: "switch", role: "switch", ...attrs });
  input.checked = checked;
  return input;
}

/** A settings row: optional tinted icon, the label (and a hint under it), the switch on the right. */
export function switchRow(input: HTMLInputElement, label: string, o: { ic?: string; kind?: string; sub?: string } = {}) {
  return el("label", { class: "swrow" },
    o.ic ? el("span", { class: `swic ${o.kind ?? "other"}` }, icon(o.ic)) : null,
    el("span", { class: "swtxt" }, el("span", {}, label), o.sub ? el("span", { class: "muted small" }, o.sub) : null),
    input);
}

/** A grouped settings section, as in the app's Settings: a heading and a rounded card. */
export function section(title: string, ...body: (Node | null | false | undefined)[]) {
  return el("section", { class: "gsec" }, el("h3", {}, title), el("div", { class: "gcard" }, ...body.filter((b): b is Node => !!b)));
}

const pad = (n: number) => String(n).padStart(2, "0");
/** A Date as a datetime-local input's value. */
export const localInput = (d: Date) => `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}T${pad(d.getHours())}:${pad(d.getMinutes())}`;
/** A date (YYYY-MM-DD) in local time. */
export const localDay = (d: Date) => `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}`;

export const timeText = (iso: string) => new Date(iso).toLocaleTimeString(locale(), { hour: "numeric", minute: "2-digit" });

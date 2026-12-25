// Small UI pieces shared by the web log's files (log.ts, logedit.ts, logphotos.ts, loghousehold.ts).
import { el } from "./supabase.ts";

export { el };

export const btn = (label: string, onclick: () => void, cls = "secondary", attrs: Record<string, string> = {}) =>
  el("button", { class: `btn ${cls}`, type: "button", onclick, ...attrs }, label);

export const tileBtn = (label: string, kind: string, onclick: () => void, sub?: string) =>
  el("button", { class: `tile ${kind}`, type: "button", onclick }, el("span", { class: "t" }, label), sub ? el("span", { class: "s" }, sub) : null);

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

export function card(title: string, kind: string, ...body: (Node | null | false | undefined)[]) {
  return el("div", { class: `panel logcard ${kind}` }, el("h2", {}, title), ...body.filter((b): b is Node => !!b));
}

export function toast(text: string, action?: { label: string; run: () => void }) {
  document.querySelector(".toast")?.remove();
  const t = el("div", { class: "toast", role: "status" }, el("span", {}, text));
  if (action) t.append(el("button", { class: "btn secondary small", type: "button", onclick: () => { t.remove(); action.run(); } }, action.label));
  document.body.append(t);
  setTimeout(() => t.remove(), action ? 9000 : 5000);
}

/** A modal sheet; resolves when it closes. `body` gets a close function. */
export function sheet(title: string, body: (close: () => void) => Node[]): Promise<void> {
  return new Promise((done) => {
    const d = el("dialog", { class: "sheet" });
    const close = () => d.close();
    d.append(el("div", { class: "sheet-head" }, el("h2", {}, title), el("button", { class: "btn secondary small", type: "button", onclick: close, "aria-label": "Close" }, "Close")), ...body(close));
    d.addEventListener("close", () => { d.remove(); done(); });
    d.addEventListener("click", (ev) => { if (ev.target === d) close(); });
    document.body.append(d);
    d.showModal();
  });
}

const pad = (n: number) => String(n).padStart(2, "0");
/** A Date as a datetime-local input's value. */
export const localInput = (d: Date) => `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}T${pad(d.getHours())}:${pad(d.getMinutes())}`;
/** A date (YYYY-MM-DD) in local time. */
export const localDay = (d: Date) => `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}`;

export const timeText = (iso: string) => new Date(iso).toLocaleTimeString(undefined, { hour: "numeric", minute: "2-digit" });

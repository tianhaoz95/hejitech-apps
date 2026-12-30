// Simple mode: a few huge buttons (Bottle, Wet, Dirty, Wet + dirty) and nothing else to wander
// into, for a grandparent or a sitter. Only someone with the parent PIN can leave it. This browser
// only, like the phones' (SimpleMode.swift / SimpleMode.kt).
import type { Derived } from "@weehours/core";
import { t } from "./logi18n.ts";
import { el, sheet } from "./logui.ts";

const ON_KEY = "weehours.simpleMode";
const PIN_KEY = "weehours.simpleModePIN";

export const simpleOn = () => localStorage.getItem(ON_KEY) === "1";

export function startSimple(pin: string) {
  localStorage.setItem(PIN_KEY, pin);
  localStorage.setItem(ON_KEY, "1");
}

/** Leaves simple mode when `pin` is the one it was started with. */
export function leaveSimple(pin: string): boolean {
  if (pin !== localStorage.getItem(PIN_KEY)) return false;
  localStorage.removeItem(ON_KEY);
  return true;
}

/** How long this child's bottles usually take, in ms: the median of the last 10 finished ones in
 *  two weeks (3–60 min), else 15 min; never reaching back before the last feed ended. */
export function usualBottleLength(d: Derived, now: number): number {
  const lengths = d.sessions
    .filter((s) => s.kind === "bottle" && !s.abandoned && s.start !== undefined && s.end !== undefined && s.end > now - 14 * 86_400_000)
    .map((s) => s.end! - s.start!)
    .filter((ms) => ms >= 180_000 && ms <= 3_600_000)
    .slice(-10)
    .sort((a, b) => a - b);
  let ms = lengths.length ? lengths[Math.floor(lengths.length / 2)] : 900_000;
  const ends = d.sessions.filter((s) => s.kind !== "sleep" && s.end !== undefined && s.end <= now).map((s) => s.end!);
  if (ends.length) ms = Math.min(ms, Math.max(60_000, now - Math.max(...ends) - 60_000));
  return ms;
}

function pinInput(label: string) {
  const input = el("input", { type: "password", inputmode: "numeric", pattern: "[0-9]*", maxlength: "4", autocomplete: "off", "aria-label": label, class: "pin", placeholder: "••••" });
  input.addEventListener("input", () => { input.value = input.value.replace(/\D/g, "").slice(0, 4); });
  return input;
}

/** Settings → Simple mode: what it is, and a PIN (twice) to start it. */
export function setupSheet(onStarted: () => void) {
  void sheet(t("Simple mode"), (close) => {
    const first = pinInput(t("Choose a 4-digit PIN"));
    const second = pinInput(t("The same PIN again"));
    const err = el("p", { class: "small", style: "color: var(--danger, #c0392b); margin: 0", hidden: true }, t("The two PINs don't match."));
    return [
      el("ul", { class: "simple-points" },
        el("li", {}, t("Only big buttons: Bottle, Wet, Dirty, Wet + dirty")),
        el("li", {}, t("A bottle is one tap: a finished feed ending now, its length guessed from recent bottles. It shows under Needs details on Now, on any phone or browser in the full app, so you can say how much went down or fix the times.")),
        el("li", {}, t("No other screens, so nothing can be changed by mistake")),
        el("li", {}, t("To leave: hold “Parent” at the bottom for 2 seconds and enter the PIN"))),
      el("form", { class: "editform", onsubmit: (ev: Event) => {
        ev.preventDefault();
        if (first.value.length !== 4) return first.focus();
        if (second.value !== first.value) { err.hidden = false; second.value = ""; return second.focus(); }
        startSimple(first.value);
        close();
        onStarted();
      } },
        el("label", { class: "field" }, el("span", {}, t("Choose a 4-digit PIN")), first),
        el("label", { class: "field" }, el("span", {}, t("The same PIN again")), second),
        err,
        el("p", { class: "muted small", style: "margin: 0" }, t("If it's forgotten, clearing this site's data in the browser is the only way out. This browser only.")),
        el("button", { class: "btn primary", type: "submit" }, t("Start simple mode"))),
    ];
  });
}

/** The PIN to leave; `left` runs once it's right. */
export function leaveSheet(left: () => void) {
  void sheet(t("Parent PIN"), (close) => {
    const input = pinInput(t("PIN"));
    const err = el("p", { class: "small", style: "color: var(--danger, #c0392b); margin: 0", hidden: true }, t("That's not the PIN."));
    input.addEventListener("input", () => {
      if (input.value.length < 4) return;
      if (leaveSimple(input.value)) { close(); left(); } else { err.hidden = false; input.value = ""; }
    });
    setTimeout(() => input.focus(), 50);
    return [el("p", { class: "muted", style: "margin: 0 0 10px" }, t("Enter the PIN to go back to the full app.")), input, err];
  });
}

/** "Parent", held for 2 seconds: the way out, which a stray tap can't find. */
export function parentHold(onHeld: () => void) {
  let timer: ReturnType<typeof setTimeout> | undefined;
  const stop = () => { if (timer) clearTimeout(timer); timer = undefined; };
  const b = el("button", { type: "button", class: "simple-parent", "aria-label": t("Parent: hold to leave simple mode") }, t("Parent"));
  b.addEventListener("pointerdown", () => { stop(); timer = setTimeout(() => { timer = undefined; onHeld(); }, 2000); });
  for (const ev of ["pointerup", "pointerleave", "pointercancel"]) b.addEventListener(ev, stop);
  b.addEventListener("contextmenu", (e) => e.preventDefault());
  return b;
}

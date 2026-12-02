// Static Caltrain Timetable Planner (Proposal C: Time-Window Planner).
import { defaultServiceDay, staticSchedule, STATIONS, type ServiceDay, type StaticScheduleTrain } from "@headway/core";
import { api, currentSession, el } from "./supabase.ts";

const $ = <T extends HTMLElement>(id: string) => document.getElementById(id) as T;
const fromSel = $<HTMLSelectElement>("tt-from");
const toSel = $<HTMLSelectElement>("tt-to");
const hourSel = $<HTMLSelectElement>("tt-hour");

for (const sel of [fromSel, toSel]) {
  for (const s of STATIONS) sel.append(el("option", { value: s.id }, s.name));
}

for (let h = 5; h <= 24; h++) {
  const lbl = h === 24 ? "12:00 AM" : `${h % 12 || 12}:00 ${h >= 12 ? "PM" : "AM"}`;
  hourSel.append(el("option", { value: String(h) }, lbl));
}

const params = new URLSearchParams(location.search);
let day: ServiceDay = params.get("day") === "weekday" || params.get("day") === "weekend"
  ? (params.get("day") as ServiceDay)
  : defaultServiceDay(Date.now());
let anchor: "dep" | "arr" = params.get("anchor") === "arr" ? "arr" : "dep";
const nowPacificHour = Number(
  new Intl.DateTimeFormat("en-US", { timeZone: "America/Los_Angeles", hour: "numeric", hour12: false }).format(new Date()),
);
let hour = Math.min(24, Math.max(5, Number(params.get("hour")) || nowPacificHour));

const fmtMin = (mins: number) => {
  const m = ((mins % 1440) + 1440) % 1440;
  const h24 = Math.floor(m / 60);
  const mm = String(m % 60).padStart(2, "0");
  return `${h24 % 12 || 12}:${mm}${h24 >= 12 ? "p" : "a"}`;
};
const fmtDur = (d: number) => (d >= 60 ? `${Math.floor(d / 60)}h ${d % 60}m` : `${d}m`);

const KIND_NAMES: Record<StaticScheduleTrain["kind"], string> = {
  LOC: "Local",
  LTD: "Limited",
  EXP: "⚡ Express",
  SCC: "South County",
};

function syncButtons() {
  document.querySelectorAll<HTMLButtonElement>("#day-seg button").forEach((b) =>
    b.classList.toggle("active", b.dataset.day === day));
  document.querySelectorAll<HTMLButtonElement>("#anchor-seg button").forEach((b) =>
    b.classList.toggle("active", b.dataset.anchor === anchor));
  hourSel.value = String(hour);
}

function render() {
  syncButtons();
  const barsEl = $("tt-bars");
  const listEl = $("tt-trains");
  const winLabel = $("tt-window-label");
  const countEl = $("tt-count");

  const sched = staticSchedule(fromSel.value, toSel.value, day);
  if (!sched) {
    barsEl.replaceChildren();
    winLabel.textContent = "";
    countEl.textContent = "";
    listEl.replaceChildren(el("li", { class: "empty-state" }, "Pick two different stations above."));
    return;
  }

  const fmtDate = (d: string) => `${d.slice(0, 4)}-${d.slice(4, 6)}-${d.slice(6, 8)}`;
  $("feed-range").textContent = `Published static schedule · valid ${fmtDate(sched.feed_start)} – ${fmtDate(sched.feed_end)} · Pacific time`;

  const all = sched.trains;
  const buckets: { h: number; list: StaticScheduleTrain[] }[] = Array.from({ length: 20 }, (_, i) => ({ h: i + 5, list: [] }));
  for (const t of all) {
    const ref = anchor === "dep" ? t.dep_min : t.arr_min;
    const h = Math.min(24, Math.max(5, Math.floor(ref / 60)));
    buckets[h - 5].list.push(t);
  }

  barsEl.replaceChildren(...buckets.map((b) => {
    const hTxt = b.h === 24 ? "12a" : `${b.h % 12 || 12}${b.h >= 12 ? "p" : "a"}`;
    const stack = el("span", { class: "planner-bar-stack" },
      ...b.list.slice(0, 6).map((t) => el("span", { class: `planner-seg ${t.kind}` })));
    const showLbl = b.h % 3 === 0 || b.h === hour;
    const btn = el("button", {
      type: "button",
      class: `planner-col ${b.h === hour ? "active" : ""}`,
      title: `${hTxt}: ${b.list.length} train${b.list.length === 1 ? "" : "s"}`,
    }, stack, el("span", { class: "planner-col-lbl" }, showLbl ? hTxt : ""));
    btn.addEventListener("click", () => { hour = b.h; render(); });
    return btn;
  }));

  const targetMin = hour * 60;
  const matches = anchor === "dep"
    ? all.filter((t) => t.dep_min >= targetMin).slice(0, 10)
    : all.filter((t) => t.arr_min <= targetMin).slice(-10).reverse();

  winLabel.textContent = anchor === "dep" ? `Departing after ${fmtMin(targetMin)}` : `Arriving by ${fmtMin(targetMin)}`;
  countEl.textContent = `${matches.length} of ${all.length} trains`;

  if (!matches.length) {
    listEl.replaceChildren(el("li", { class: "empty-state" }, "No trains in this time window. Click another hour bar above."));
    return;
  }

  const maxDur = Math.max(...all.map((t) => t.duration_min), 1);
  const minDur = Math.min(...all.map((t) => t.duration_min));

  listEl.replaceChildren(...matches.map((t) => {
    const fastest = t.duration_min === minDur;
    const pct = Math.round((t.duration_min / maxDur) * 100);
    const stopsText = t.stops_between === 0 ? "Nonstop" : `${t.stops_between} stop${t.stops_between === 1 ? "" : "s"}`;
    return el("li", { class: `train planner-train ${t.kind === "EXP" ? "is-express" : ""}` },
      el("span", { class: "num" },
        `#${t.train}`,
        el("span", { class: `kind-pill ${t.kind}` }, KIND_NAMES[t.kind])),
      el("span", { class: "times" },
        el("span", { class: "time-main" },
          el("b", {}, fmtMin(t.dep_min)),
          el("span", { class: "arr" }, `→ ${fmtMin(t.arr_min)}`)),
        el("span", { class: "meta" },
          stopsText,
          t.overtaken ? el("span", { class: "warn" }, "· Overtaken by faster train") : null),
        el("span", { class: "planner-dur-track" },
          el("span", { class: `planner-dur-fill ${t.kind}`, style: `width:${pct}%` }))),
      el("span", { class: `in ${fastest ? "ok" : ""}` },
        `${fmtDur(t.duration_min)}${fastest ? " · Fastest" : ""}`));
  }));
}

document.querySelectorAll<HTMLButtonElement>("#day-seg button").forEach((b) =>
  b.addEventListener("click", () => { day = b.dataset.day as ServiceDay; render(); }));
document.querySelectorAll<HTMLButtonElement>("#anchor-seg button").forEach((b) =>
  b.addEventListener("click", () => { anchor = b.dataset.anchor as "dep" | "arr"; render(); }));
hourSel.addEventListener("change", () => { hour = Number(hourSel.value); render(); });
fromSel.addEventListener("change", () => render());
toSel.addEventListener("change", () => render());
$("tt-swap").addEventListener("click", () => {
  const prev = fromSel.value;
  fromSel.value = toSel.value;
  toSel.value = prev;
  render();
});

async function start() {
  const qFrom = params.get("from");
  const qTo = params.get("to");
  fromSel.value = qFrom && STATIONS.some((s) => s.id === qFrom) ? qFrom : "san_francisco";
  toSel.value = qTo && STATIONS.some((s) => s.id === qTo) ? qTo : "mountain_view";
  if (!qFrom && !qTo && await currentSession()) {
    const r = await api<{ board: { from: { id: string }; to: { id: string } } | null }>("/api/me/board");
    if (r.ok && r.body.board) {
      fromSel.value = r.body.board.from.id;
      toSel.value = r.body.board.to.id;
    }
  }
  render();
}
void start();

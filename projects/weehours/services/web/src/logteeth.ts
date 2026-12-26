// The teething tooth chart (TeethView.swift / Teeth.kt on the phones): the 20 baby teeth from the
// spec's `teething.tooth` options, each one's state from the child's entries, and the chart as SVG.
import type { LogEvent } from "@weehours/core";

export interface Tooth { key: string; label: string; index: number; upper: boolean; kind: string }
export type ToothState = { stage: "coming" | "erupted"; at: number };

const KINDS = ["central_incisor", "lateral_incisor", "canine", "first_molar", "second_molar"];

/** Options in spec order: the upper arch then the lower, each from the child's right to their left. */
export function teeth(options: { key: string; label: string }[]): Tooth[] {
  return options.map((o, i) => ({ key: o.key, label: o.label, index: i, upper: i < 10, kind: KINDS.find((k) => o.key.endsWith(k)) ?? "canine" }));
}

export const toothColor = (kind: string) =>
  ({ central_incisor: "#ed6b61", lateral_incisor: "#f59e4c", canine: "#e6bf40", first_molar: "#8cc25c" } as Record<string, string>)[kind] ?? "#59adbf";

/** Came through on a tooth's first "erupted" entry (a tooth without a stage counts as came through), else coming in. */
export function toothStates(events: LogEvent[]): Map<string, ToothState> {
  const out = new Map<string, ToothState>();
  for (const e of [...events].filter((x) => x.type === "teething").sort((a, b) => Date.parse(a.occurred_at) - Date.parse(b.occurred_at))) {
    const key = e.fields.tooth;
    if (typeof key !== "string" || out.get(key)?.stage === "erupted") continue;
    out.set(key, { stage: (e.fields.stage ?? "erupted") === "erupted" ? "erupted" : "coming", at: Date.parse(e.occurred_at) });
  }
  return out;
}

/** "1y 2m 30d (week 66)": the child's age on that day. */
export function toothAge(at: number, birthIso: string | null | undefined): string | null {
  if (!birthIso) return null;
  const b = new Date(`${birthIso}T00:00:00`), d = new Date(at);
  if (d < b) return null;
  let y = d.getFullYear() - b.getFullYear(), m = d.getMonth() - b.getMonth(), day = d.getDate() - b.getDate();
  if (day < 0) { m -= 1; day += new Date(d.getFullYear(), d.getMonth(), 0).getDate(); }
  if (m < 0) { y -= 1; m += 12; }
  const days = Math.floor((new Date(d.toDateString()).getTime() - b.getTime()) / 86_400_000);
  const parts = [y > 0 ? `${y}y` : "", m > 0 || y > 0 ? `${m}m` : "", `${day}d`].filter(Boolean);
  return `${parts.join(" ")} (week ${Math.floor(days / 7) + 1})`;
}

const SVG = "http://www.w3.org/2000/svg";
const svg = (tag: string, attrs: Record<string, string | number>) => {
  const n = document.createElementNS(SVG, tag);
  for (const [k, v] of Object.entries(attrs)) n.setAttribute(k, String(v));
  return n;
};

/** The two arches as an oval: came through filled, coming in outlined in the tooth's colour, the rest dashed. */
export function toothChart(list: Tooth[], states: Map<string, ToothState>, selected: string | null, onSelect: (key: string) => void, labels: { upper: string; lower: string }): SVGSVGElement {
  const W = 230, H = 236, margin = 16, a = W / 2 - margin, b = H / 2 - margin, gap = H * 0.05;
  const root = svg("svg", { viewBox: `-10 -10 ${W + 20} ${H + 20}`, class: "toothchart", role: "group" }) as SVGSVGElement;
  for (const [y, text] of [[H / 2 - 6, labels.upper], [H / 2 + 14, labels.lower]] as const) {
    const tx = svg("text", { x: W / 2, y, "text-anchor": "middle", class: "toothchart-l" });
    tx.textContent = text;
    root.append(tx);
  }
  for (const t of list) {
    const i = t.upper ? t.index : t.index - 10;
    const phi = Math.PI * (0.97 - (0.94 * (i + 0.5)) / 10);
    const cx = W / 2 + a * Math.cos(phi);
    const dy = b * Math.sin(phi) + gap;
    const cy = t.upper ? H / 2 - dy : H / 2 + dy;
    const deg = ((t.upper ? -(Math.PI / 2 - phi) : Math.PI / 2 - phi) * 180) / Math.PI;
    const [w, h] = ({ second_molar: [27, 24], first_molar: [24, 21], canine: [18, 19], lateral_incisor: [17, 18] } as Record<string, number[]>)[t.kind] ?? [19, 18];
    const r = Math.min(w, h) * 0.45;
    const g = svg("g", { transform: `rotate(${deg} ${cx} ${cy})`, class: "tooth", tabindex: 0, role: "button", "aria-label": t.label, "aria-pressed": String(selected === t.key) });
    const st = states.get(t.key);
    const color = toothColor(t.kind);
    const rect = (pad: number, extra: Record<string, string | number>) =>
      svg("rect", { x: cx - w / 2 - pad, y: cy - h / 2 - pad, width: w + 2 * pad, height: h + 2 * pad, rx: r + pad, ...extra });
    g.append(rect(6, { fill: "transparent" }));
    if (st?.stage === "erupted") g.append(rect(0, { fill: color }));
    else if (st?.stage === "coming") g.append(rect(-1, { fill: color, "fill-opacity": 0.18, stroke: color, "stroke-width": 2 }));
    else g.append(rect(-0.6, { fill: "none", class: "tooth-none", "stroke-width": 1.2, "stroke-dasharray": "3 2.5" }));
    if (selected === t.key) g.append(rect(4, { fill: "none", class: "tooth-sel", "stroke-width": 2.5 }));
    const pick = () => onSelect(t.key);
    g.addEventListener("click", pick);
    g.addEventListener("keydown", (ev) => { if ((ev as KeyboardEvent).key === "Enter" || (ev as KeyboardEvent).key === " ") { ev.preventDefault(); pick(); } });
    root.append(g);
  }
  return root;
}

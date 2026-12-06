// The Even Hub Dashboard Widget: the latest edition at a glance on the glasses' Dashboard, without the
// plugin open. The Worker's GET /api/widget answers with these strings and apps/glasses/public/widget/
// binds each to a text container (the widget can't compute anything).
// Card (352x288): title, main, note. Expanded (576x288): title, wide, note.
import type { Bundle, CardInput } from "./types.ts";

export interface WidgetView {
  /** "G2 DIGEST · Fri Dec 5" */
  title: string;
  /** Card: the edition's title, its size and the top three headlines. */
  main: string;
  /** Expanded: the same with up to six headlines. */
  wide: string;
  /** The edition's TL;DR, when it has one. */
  note: string;
}

export interface WidgetEdition {
  date: string;
  title: string;
  published_at: string | null;
  bundle: Bundle;
}

const MAX_BYTES = 500;
const MONTHS = ["Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec"];
const DAYS = ["Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat"];

export function clip(text: string, maxBytes = MAX_BYTES): string {
  const enc = new TextEncoder();
  if (enc.encode(text).length <= maxBytes) return text;
  let out = text;
  while (out.length && enc.encode(out + "…").length > maxBytes) out = out.slice(0, -1);
  return out.trimEnd() + "…";
}

export function widgetMessage(main: string, note = ""): WidgetView {
  return { title: "G2 DIGEST", main, wide: main, note };
}

/** "Fri Dec 5" from an edition date (YYYY-MM-DD, the reader's own date). */
function dayName(date: string): string {
  const [y, m, d] = date.split("-").map(Number);
  if (!y || !m || !d) return date;
  return `${DAYS[new Date(Date.UTC(y, m - 1, d)).getUTCDay()]} ${MONTHS[m - 1]} ${d}`;
}

function agoText(iso: string | null, now: number): string {
  const t = iso ? Date.parse(iso) : NaN;
  if (!Number.isFinite(t)) return "";
  const m = Math.max(0, Math.floor((now - t) / 60_000));
  if (m < 1) return "just now";
  if (m < 60) return `${m}m ago`;
  if (m < 48 * 60) return `${Math.floor(m / 60)}h ago`;
  return `${Math.floor(m / 1440)}d ago`;
}

const plural = (n: number, one: string) => `${n} ${one}${n === 1 ? "" : "s"}`;

/** The edition's section cards, alerts first, as headline lines. */
function headlines(cards: CardInput[]): string[] {
  const sections = cards.filter((c) => c.kind === "section" && !c.quiet);
  const ordered = [...sections.filter((c) => c.alert), ...sections.filter((c) => !c.alert)];
  return ordered.map((c) => `${c.alert ? "! " : "- "}${c.title.trim()}`);
}

/** The widget for the newest published edition, or a message when there's none yet. */
export function widgetView(e: WidgetEdition | null, now: number): WidgetView {
  if (!e) return widgetMessage("No edition yet.\nYour agent publishes\nthe first one.");
  const cards = e.bundle?.cards ?? [];
  const sections = cards.filter((c) => c.kind === "section");
  const alerts = sections.filter((c) => c.alert).length;
  const facts = [plural(sections.length, "card"), alerts ? plural(alerts, "alert") : "", agoText(e.published_at, now)].filter(Boolean).join(" · ");
  const lines = headlines(cards);
  const head = [e.title.trim(), facts, ""];
  const tldr = cards.find((c) => c.kind === "tldr")?.body.trim().replace(/\s+/g, " ") ?? "";
  return {
    title: `G2 DIGEST · ${dayName(e.date)}`,
    main: clip([...head, ...lines.slice(0, 3)].join("\n")),
    wide: clip([...head, ...lines.slice(0, 6)].join("\n").replace(`${facts}\n\n`, `${facts}\n`)),
    note: clip(tldr, 240),
  };
}

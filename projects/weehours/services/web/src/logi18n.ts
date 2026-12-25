// The web app's languages: English, Spanish and Chinese (Simplified). Strings are keyed by their
// English text, so `t("Start bottle")` reads as English in the code and falls back to it; the
// translations are in logi18n-dict.ts, and test/i18n.test.ts fails when a `t("…")` in the app has
// none. The choice is per browser (Settings → Language), at first the browser's own language.
// The phones stay English (their status line is fixture-locked), so this is the web's own text.
import { type Status } from "@weehours/core";
import { DICT } from "./logi18n-dict.ts";

export type Lang = "en" | "es" | "zh";
export const LANGS: [Lang, string][] = [["en", "English"], ["es", "Español"], ["zh", "中文"]];
const KEY = "weehours.web.lang";

function detect(): Lang {
  try {
    const saved = localStorage.getItem(KEY);
    if (saved === "en" || saved === "es" || saved === "zh") return saved;
  } catch {
    /* no storage (tests, private mode) */
  }
  const nav = typeof navigator === "undefined" ? "en" : navigator.language.toLowerCase();
  return nav.startsWith("es") ? "es" : nav.startsWith("zh") ? "zh" : "en";
}

let lang: Lang = detect();

export const getLang = () => lang;

export function setLang(l: Lang) {
  lang = l;
  try { localStorage.setItem(KEY, l); } catch { /* ignore */ }
  if (typeof document !== "undefined") document.documentElement.lang = htmlLang();
}

/** For tests. */
export const useLang = (l: Lang) => { lang = l; };

const htmlLang = () => (lang === "zh" ? "zh-Hans" : lang);
if (typeof document !== "undefined") document.documentElement.lang = htmlLang();

/** The BCP 47 locale for dates and numbers: the browser's own when it's the same language. */
export function locale(): string {
  const nav = typeof navigator === "undefined" ? "" : navigator.language;
  if (nav.toLowerCase().startsWith(lang)) return nav;
  return lang === "zh" ? "zh-CN" : lang === "es" ? "es" : "en-US";
}

/** The text in the current language, with `{name}` placeholders filled in. */
export function t(en: string, vars: Record<string, string | number> = {}): string {
  const s = lang === "en" ? en : DICT[lang][en] ?? en;
  return s.replace(/\{(\w+)\}/g, (m: string, k: string) => (k in vars ? String(vars[k]) : m));
}

/** "2h40m", "2小时40分" (core's `duration`, in the current language). */
export function dur(ms: number): string {
  const [d, h, m] = lang === "zh" ? ["天", "小时", "分"] : ["d", "h", "m"];
  if (!Number.isFinite(ms)) return `0${m}`;
  const minutes = Math.max(0, Math.floor(ms / 60_000));
  if (minutes < 60) return `${minutes}${m}`;
  const hours = Math.floor(minutes / 60);
  if (hours < 24) return minutes % 60 === 0 ? `${hours}${h}` : `${hours}${h}${minutes % 60}${m}`;
  const days = Math.floor(hours / 24);
  return hours % 24 === 0 ? `${days}${d}` : `${days}${d}${hours % 24}${h}`;
}

export const agoText = (ms: number) => (ms < 60_000 ? t("just now") : t("{d} ago", { d: dur(ms) }));

/** A side as words: left, right, both sides. */
export const sideText = (side: string) => t(side === "both" ? "both sides" : side);

/** Core's `statusLine` in the current language; English is core's own, word for word. */
export function statusText(s: Status, now: number): string {
  const parts: string[] = [];
  if (s.sleeping_since !== undefined) parts.push(t("Sleeping {d}", { d: dur(now - s.sleeping_since) }));
  else if (s.open_feed_since !== undefined) parts.push(t("Feeding {d}", { d: dur(now - s.open_feed_since) }));
  else if (s.last_feed_at !== undefined) parts.push(t("Fed {ago}", { ago: agoText(now - s.last_feed_at) }));
  else if (s.last_movement_at !== undefined && s.last_diaper_at === undefined && s.last_wake_at === undefined) {
    parts.push(t("Moved {ago}", { ago: agoText(now - s.last_movement_at) }));
    if (s.last_kick_count !== undefined) {
      parts.push(s.last_kick_minutes !== undefined
        ? t("last count {n} in {m}m", { n: s.last_kick_count, m: s.last_kick_minutes })
        : t("last count {n}", { n: s.last_kick_count }));
    }
  } else parts.push(t("No feeds yet"));
  if (s.next_side) parts.push(t("{side} next", { side: sideText(s.next_side) }));
  if (s.last_diaper_at !== undefined) parts.push(t("diaper {ago}", { ago: agoText(now - s.last_diaper_at) }));
  if (s.pending_captures > 0) parts.push(t("{n} pending", { n: s.pending_captures }));
  if (s.to_review > 0) parts.push(t("{n} to review", { n: s.to_review }));
  return parts.join(" · ");
}

// Reminders for the web app, shown by the browser itself while Wee Hours is open (no server push).
// The rules are the phone's ReminderPlanner (LogCore Household.swift): feed and diaper checks from the
// household's reminder settings, with one "(overdue)" follow-up after the overdue margin, and one quiet
// "still going?" nudge when a bottle, nursing, daytime nap or timed activity runs past its norm (spec
// sessionReminders, remindAfterMinutes). Nothing fires while someone else is on duty, or inside this
// caregiver's quiet hours unless someone is on duty.
import { derive, registry, status, typeSpec, type Derived, type LogEvent } from "@weehours/core";
import { dur, sideText, t } from "./logi18n.ts";
import { isExpected, open, type Child, type Household } from "./logmodel.ts";

export interface ReminderSettings {
  feed_every_minutes?: number | null;
  diaper_every_minutes?: number | null;
  overdue_margin_minutes?: number;
  snooze_minutes?: number;
  adaptive?: boolean;
}

/** The household's reminder settings with the app's defaults (ReminderSettings in Swift). */
export function reminderSettings(h: Household): Required<Pick<ReminderSettings, "overdue_margin_minutes">> & ReminderSettings {
  const r = ((h as unknown as Record<string, unknown>).reminders ?? {}) as ReminderSettings;
  return { ...r, overdue_margin_minutes: r.overdue_margin_minutes ?? 20 };
}

export interface Reminder {
  /** Stable for one occasion (kind, child, due time), so it is shown once. */
  key: string;
  fireAt: number;
  title: string;
  body: string;
}

const minutesOfDay = (at: number) => { const d = new Date(at); return d.getHours() * 60 + d.getMinutes(); };
const within = (m: number, start: number, end: number) => (start > end ? m >= start || m < end : m >= start && m < end);

/** The gap Now shows the next feed against (ReminderPlanner.expectedFeedInterval): the household's
 *  "feed every" (the adapted one when that's on and known), else the child's usual gap from the last
 *  3 days; null when neither. */
export function expectedFeedInterval(h: Household, d: Derived, now: number): number | null {
  const r = reminderSettings(h);
  const starts = d.sessions.filter((s) => (s.kind === "bottle" || s.kind === "breast") && s.start).map((s) => s.start!);
  const usual = suggestedFeedInterval(starts, now);
  if (r.feed_every_minutes && r.feed_every_minutes > 0) return r.adaptive ? usual ?? r.feed_every_minutes : r.feed_every_minutes;
  return usual;
}

/** Median gap between feed starts over the last 3 days, rounded to 15 min (ReminderPlanner.suggestedFeedInterval). */
export function suggestedFeedInterval(starts: number[], now: number): number | null {
  const recent = starts.filter((s) => now - s <= 3 * 86_400_000).sort((a, b) => a - b);
  if (recent.length < 4) return null;
  const gaps = recent.slice(1).map((s, i) => (s - recent[i]) / 60_000).filter((g) => g > 20).sort((a, b) => a - b);
  if (!gaps.length) return null;
  return Math.round(gaps[Math.floor(gaps.length / 2)] / 15) * 15;
}

export function planReminders(events: LogEvent[], h: Household, kids: Child[], me: string, now: number): Reminder[] {
  const settings = reminderSettings(h);
  const hs = h as unknown as { night_start?: number; night_end?: number; caregivers: { id: string; quiet_start?: number; quiet_end?: number }[] };
  const nightStart = hs.night_start ?? 21 * 60;
  const nightEnd = hs.night_end ?? 7 * 60;
  const mine = hs.caregivers.find((c) => c.id === me);
  const quiet = (at: number) => mine?.quiet_start != null && mine.quiet_end != null && within(minutesOfDay(at), mine.quiet_start, mine.quiet_end);
  const limits = (registry as unknown as { sessionReminders?: Record<string, number> }).sessionReminders ?? {};
  const born = kids.filter((c) => !isExpected(c));
  const out: Reminder[] = [];

  for (const child of born) {
    const d = derive(events, child.id);
    if (d.duty?.caregiver && d.duty.caregiver !== me) return [];
    const onDuty = !!d.duty?.caregiver;
    const st = status(d);
    const prefix = born.length > 1 ? `${child.name} · ` : "";
    const push = (kind: string, fireAt: number, title: string, body: string) =>
      out.push({ key: `${kind}:${child.id}:${Math.round(fireAt / 60_000)}`, fireAt, title: prefix + title, body });

    const add = (kind: string, due: number, title: string, body: string) => {
      const late = due + settings.overdue_margin_minutes * 60_000;
      const key = (k: string) => `${k}:${child.id}:${Math.round(due / 60_000)}`; // by the due time, so a refresh doesn't make it new
      if (!onDuty && quiet(Math.max(due, now))) return;
      // Already past the overdue margin (the app was closed): only the overdue one, once.
      if (now < late) out.push({ key: key(kind), fireAt: Math.max(due, now), title: prefix + title, body });
      out.push({ key: key(`${kind}-overdue`), fireAt: Math.max(late, now), title: prefix + t("{what} (overdue)", { what: title }), body });
    };
    const capital = (x: string) => x.charAt(0).toUpperCase() + x.slice(1);
    const feedStarts = d.sessions.filter((s) => (s.kind === "bottle" || s.kind === "breast") && s.start).map((s) => s.start!);
    const feedEvery = (settings.adaptive ? suggestedFeedInterval(feedStarts, now) : null) ?? settings.feed_every_minutes ?? null;
    if (feedEvery && st.open_feed_since === undefined && st.last_feed_at) {
      add("feed", st.last_feed_at + feedEvery * 60_000, t("Feed due"),
        st.next_side ? capital(t("{side} next", { side: sideText(st.next_side) })) : t("Last feed {d} ago", { d: dur(now - st.last_feed_at) }));
    }
    if (settings.diaper_every_minutes && st.last_diaper_at) {
      add("diaper", st.last_diaper_at + settings.diaper_every_minutes * 60_000, t("Diaper check due"),
        t("Last diaper {d} ago", { d: dur(Math.max(now - st.last_diaper_at, settings.diaper_every_minutes * 60_000)) }));
    }

    const nudge = (kind: string, since: number, minutes: number, title: string, body: string) => {
      const due = since + minutes * 60_000;
      if (due <= now - 6 * 3_600_000) return; // long forgotten: don't nag
      const first = Math.max(due, now);
      if (!onDuty && quiet(first)) return;
      push(kind, due, title, body);
      out[out.length - 1].fireAt = first;
    };
    const o = open(d);
    const feed = o.bottle ?? o.breast;
    const feedLimit = feed ? limits[feed.kind] : undefined;
    if (feed?.start && feedLimit) {
      nudge("still-feeding", feed.start, feedLimit, feed.kind === "bottle" ? t("Still feeding?") : t("Still nursing?"),
        t("It started {d} ago. Finish it if it's over.", { d: dur(feedLimit * 60_000) }));
    }
    if (o.sleep?.start && limits.sleep && !within(minutesOfDay(o.sleep.start), nightStart, nightEnd)) {
      nudge("still-sleeping", o.sleep.start, limits.sleep, t("Still napping?"),
        t("{d} so far. Log the wake-up if they're up.", { d: dur(limits.sleep * 60_000) }));
    }
    for (const e of o.timed.values()) {
      const m = (typeSpec(e.type) as { remindAfterMinutes?: number; label?: string } | undefined)?.remindAfterMinutes;
      if (!m) continue;
      const label = t((typeSpec(e.type) as { label?: string }).label ?? e.type);
      nudge(`still-${e.type}`, Date.parse(e.occurred_at), m, t("{what} still going?", { what: label }),
        t("It has been going {d}. Stop the timer if it's over.", { d: dur(m * 60_000) }));
    }
  }
  return out.sort((a, b) => a.fireAt - b.fireAt);
}

// ------------------------------------------------------------------ in the browser

const ON_KEY = "weehours.web.reminders";
const SHOWN_KEY = "weehours.web.reminders.shown";

export const notificationsSupported = () => typeof window !== "undefined" && "Notification" in window;
export const remindersOn = () => notificationsSupported() && localStorage.getItem(ON_KEY) === "1" && Notification.permission === "granted";

/** Turns this browser's reminders on (asks the browser's permission first) or off. Returns whether they're on. */
export async function setRemindersOn(on: boolean): Promise<boolean> {
  if (!on) { localStorage.removeItem(ON_KEY); return false; }
  if (!notificationsSupported()) return false;
  const p = Notification.permission === "default" ? await Notification.requestPermission() : Notification.permission;
  if (p !== "granted") { localStorage.removeItem(ON_KEY); return false; }
  localStorage.setItem(ON_KEY, "1");
  await show(t("Reminders are on"), { body: t("They show here while Wee Hours is open."), tag: "reminders-on", icon: "/app-icon-192.png", data: { url: "/" } });
  return true;
}

async function show(title: string, opts: NotificationOptions) {
  const sw = await registration();
  try {
    if (sw) await sw.showNotification(title, opts);
    else new Notification(title, opts);
  } catch { /* the browser refused: nothing else to do */ }
}

let reg: Promise<ServiceWorkerRegistration | null> | null = null;
/** iPhone Home Screen apps and Android Chrome show notifications only through a service worker. */
function registration(): Promise<ServiceWorkerRegistration | null> {
  if (!("serviceWorker" in navigator)) return Promise.resolve(null);
  reg ??= navigator.serviceWorker.register("/sw.js").then(() => navigator.serviceWorker.ready).catch(() => null);
  return reg;
}

function shown(): Record<string, number> {
  try { return JSON.parse(localStorage.getItem(SHOWN_KEY) ?? "{}"); } catch { return {}; }
}

/**
 * Shows the reminders that are due now and haven't been shown in this browser. One that came due while
 * the app was closed is shown if it's at most 15 minutes old; older ones are skipped, as a late banner
 * about an old feed only confuses.
 */
export async function checkReminders(plan: Reminder[], now = Date.now()): Promise<void> {
  if (!remindersOn()) return;
  const seen = shown();
  const due = plan.filter((r) => r.fireAt <= now && r.fireAt > now - 15 * 60_000 && !seen[r.key]);
  for (const k of Object.keys(seen)) if (seen[k] < now - 2 * 86_400_000) delete seen[k];
  if (!due.length) { localStorage.setItem(SHOWN_KEY, JSON.stringify(seen)); return; }
  for (const r of due) seen[r.key] = now;
  localStorage.setItem(SHOWN_KEY, JSON.stringify(seen));
  for (const r of due) await show(r.title, { body: r.body, tag: r.key.split(":").slice(0, 2).join(":"), icon: "/app-icon-192.png", data: { url: "/" } });
}

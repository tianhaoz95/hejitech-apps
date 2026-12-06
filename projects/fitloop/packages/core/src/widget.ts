// The Even Hub Dashboard Widget: today's plan at a glance on the glasses' Dashboard, without the
// plugin open. The Worker's GET /api/widget answers with these strings and apps/glasses/public/widget/
// binds each to a text container (the widget can't compute anything).
// Card (352x288): title, main, note. Expanded (576x288): title, wide, note.
import type { DayState, ExerciseState, WorkoutState } from "./plan.ts";

export interface WidgetView {
  /** "FITLOOP · Push day" */
  title: string;
  /** Card: progress and what's next, a few short lines. */
  main: string;
  /** Expanded: today's workouts and meals, one per line, with what's done. */
  wide: string;
  /** Food so far against the target, or the agent's note for the day. */
  note: string;
}

const MAX_BYTES = 500;

export function clip(text: string, maxBytes = MAX_BYTES): string {
  const enc = new TextEncoder();
  if (enc.encode(text).length <= maxBytes) return text;
  let out = text;
  while (out.length && enc.encode(out + "…").length > maxBytes) out = out.slice(0, -1);
  return out.trimEnd() + "…";
}

export function widgetMessage(main: string, note = ""): WidgetView {
  return { title: "FITLOOP", main, wide: main, note };
}

/** "45s", "2 min", "1 min 30s" */
function seconds(sec: number): string {
  if (sec < 60) return `${sec}s`;
  const m = Math.floor(sec / 60), s = sec % 60;
  return s ? `${m} min ${s}s` : `${m} min`;
}

/** "3x 8-10 · 60 kg", "3x 45s", or "60 min" for a single timed set */
function dose(e: ExerciseState["exercise"]): string {
  if (e.reps === undefined && e.duration_sec && e.sets === 1) return [seconds(e.duration_sec), e.load].filter(Boolean).join(" · ");
  const each = e.reps !== undefined ? String(e.reps) : e.duration_sec ? seconds(e.duration_sec) : "";
  return [`${e.sets}x${each ? ` ${each}` : ""}`, e.load].filter(Boolean).join(" · ");
}

const open = (e: ExerciseState) => e.status === "todo" || e.status === "in_progress";
const mark = (status: string) => (status === "done" ? "[x]" : status === "skipped" ? "[-]" : status === "swapped" ? "[~]" : status === "in_progress" ? "[>]" : "[ ]");

/** The workout and exercise to do next, if any. */
function nextUp(workouts: WorkoutState[]): { w: WorkoutState; e: ExerciseState } | null {
  for (const w of workouts) {
    if (w.status === "done" || w.status === "skipped") continue;
    const e = w.exercises.find(open);
    if (e) return { w, e };
  }
  return null;
}

/** The widget for a day's state (core's dayState with the day's check-ins). */
export function widgetView(state: DayState, planNote: string | null = null): WidgetView {
  const day = state.day;
  if (!day) return { title: "FITLOOP", main: "No plan for today", wide: "No plan for today. Ask your agent for one.", note: "" };
  const title = clip(`FITLOOP · ${day.title}`, 120);
  const pct = Math.round(state.completion * 100);
  const sets = state.workouts.reduce((n, w) => n + w.setsTotal, 0);
  const setsDone = state.workouts.reduce((n, w) => n + w.setsDone, 0);
  const mealsDone = state.meals.filter((m) => m.status !== "todo").length;
  const progress = [sets ? `${setsDone}/${sets} sets` : "", state.meals.length ? `${mealsDone}/${state.meals.length} meals` : "", `${pct}%`].filter(Boolean).join(" · ");

  const lines: string[] = [];
  const next = nextUp(state.workouts);
  if (next) {
    const doneHere = next.e.status === "in_progress" ? ` (set ${next.e.setsDone + 1} of ${next.e.exercise.sets})` : "";
    lines.push(`Next: ${next.e.exercise.name}${doneHere}`, dose(next.e.exercise));
    const after = next.w.exercises.slice(next.w.exercises.indexOf(next.e) + 1).find(open);
    if (after) lines.push(`Then: ${after.exercise.name}`);
  } else if (state.workouts.length) {
    lines.push(state.workouts.every((w) => w.status === "skipped") ? "Workout skipped today" : "Workout done. Nice.");
  } else {
    lines.push("Rest day");
  }
  const meal = state.meals.find((m) => m.status === "todo");
  if (meal) lines.push(`Meal: ${meal.meal.name}${meal.meal.time ? ` at ${meal.meal.time}` : ""}`);
  const main = [progress, "", ...lines].join("\n");

  const wideLines = [progress];
  for (const w of state.workouts) {
    wideLines.push(`${mark(w.status)} ${w.workout.title}${w.workout.time ? ` ${w.workout.time}` : ""} · ${w.setsDone}/${w.setsTotal} sets`);
  }
  if (next) wideLines.push(`    next: ${next.e.exercise.name}, ${dose(next.e.exercise)}`);
  for (const m of state.meals) wideLines.push(`${mark(m.status)} ${m.meal.name}${m.meal.time ? ` ${m.meal.time}` : ""}`);
  const wide = wideLines.slice(0, 7).join("\n");

  return { title, main: clip(main), wide: clip(wide), note: clip(noteLine(state, planNote)) };
}

function noteLine(state: DayState, planNote: string | null): string {
  const { eaten, targets } = state.nutrition;
  const food: string[] = [];
  if (targets.calories) food.push(`${Math.round(eaten.calories ?? 0)}/${Math.round(targets.calories)} kcal`);
  if (targets.protein_g) food.push(`${Math.round(eaten.protein_g ?? 0)}/${Math.round(targets.protein_g)}g protein`);
  const lines = food.length ? [food.join(" · ")] : [];
  const note = state.day?.notes?.trim() || planNote?.trim();
  if (note) lines.push(note);
  return lines.join("\n");
}

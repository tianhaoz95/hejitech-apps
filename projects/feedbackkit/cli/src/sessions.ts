import { execFile } from "node:child_process";
import { createWriteStream } from "node:fs";
import { mkdir, readFile, rm, stat } from "node:fs/promises";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { Readable } from "node:stream";
import { pipeline } from "node:stream/promises";
import type { ReadableStream } from "node:stream/web";
import { promisify } from "node:util";
import type { SupabaseClient } from "@supabase/supabase-js";

/** Tester sessions, as `worker/src/_shared/sessions.ts` stores them. */
export interface SessionEvent {
  t: number;
  type: string;
  screen?: string;
  x?: number;
  y?: number;
  id?: string;
  role?: string;
  ms?: number;
  dir?: string;
  name?: string;
  text?: string;
}

export interface TestSession {
  id: string;
  project_id: string;
  mode: "trace" | "video";
  started_at: string;
  duration_ms: number;
  environment: Record<string, unknown>;
  events: SessionEvent[];
  event_count: number;
  summary: { taps?: number; screens?: unknown[]; targets?: unknown[]; friction?: { kind: string; t: number; screen?: string; detail: string }[] };
  note: string | null;
  video_path: string | null;
  video_state: "none" | "pending" | "ready" | "expired";
  reviewed_at: string | null;
  testers: { name: string } | null;
}

export const CATEGORIES = ["friction", "layout", "speed", "wording", "missing", "bug"] as const;
export const IMPACTS = ["high", "medium", "low"] as const;
export const IMPROVEMENT_STATUSES = ["proposed", "accepted", "rejected", "done"] as const;

export function clock(ms: number): string {
  const seconds = ms / 1000;
  return `${Math.floor(seconds / 60)}:${(seconds % 60).toFixed(1).padStart(4, "0")}`;
}

/** One line per event, so a five-minute session reads quickly and costs few tokens. */
export function describeEvent(e: SessionEvent): string {
  const where = e.x !== undefined && e.y !== undefined ? ` at ${Math.round(e.x * 100)}%,${Math.round(e.y * 100)}%` : "";
  const what = e.id ? ` ${e.id}` : e.role ? ` (${e.role})` : "";
  switch (e.type) {
    case "tap": return `tap${what}${where}`;
    case "long_press": return `long press${what}${where} for ${e.ms} ms`;
    case "scroll":
    case "swipe": return `${e.type} ${e.dir ?? ""}${what}${where}`;
    case "screen": return `→ screen ${e.screen}`;
    case "hang": return `app froze ${e.ms} ms`;
    case "mark": return `★ tester marked this${e.text ? `: "${e.text}"` : ""}`;
    case "voice": return `tester said: "${e.text}"`;
    default: return `${e.type}${e.name ? ` ${e.name}` : ""}`;
  }
}

export function renderTimeline(events: SessionEvent[]): string {
  return events.map((e) => `${clock(e.t)}${e.type !== "screen" && e.screen ? ` [${e.screen}]` : ""} ${describeEvent(e)}`).join("\n");
}

const SESSION_COLUMNS =
  "id, project_id, mode, started_at, duration_ms, environment, events, event_count, summary, note, video_path, video_state, reviewed_at, testers(name)";

export async function fetchSession(client: SupabaseClient, id: string, projectId?: string): Promise<TestSession> {
  let query = client.from("test_sessions").select(SESSION_COLUMNS).eq("id", id);
  if (projectId) query = query.eq("project_id", projectId);
  const { data, error } = await query.maybeSingle();
  if (error) throw new Error(error.message);
  if (!data) throw new Error(`Session ${id} not found${projectId ? ` in project ${projectId}` : ""}, or you don't have access to it.`);
  return data as unknown as TestSession;
}

const run = promisify(execFile);

/** Downloads a session's video once per machine and returns where it is. */
export async function downloadVideo(client: SupabaseClient, session: TestSession): Promise<string> {
  if (session.video_state === "expired") throw new Error("This session's video was deleted after 14 days. Its trace is still there.");
  if (session.video_state !== "ready" || !session.video_path) throw new Error("This session has no video.");
  const folder = join(tmpdir(), "feedbackkit-sessions", session.id);
  const file = join(folder, "session.mp4");
  if (await stat(file).then(() => true, () => false)) return file;
  const { data, error } = await client.storage.from("feedbackkit").createSignedUrl(session.video_path, 600);
  if (error || !data) throw new Error(`Couldn't open the video: ${error?.message ?? "no URL"}`);
  const res = await fetch(data.signedUrl);
  if (!res.ok || !res.body) throw new Error(`Couldn't download the video (HTTP ${res.status}).`);
  await mkdir(folder, { recursive: true, mode: 0o700 });
  try {
    await pipeline(Readable.fromWeb(res.body as ReadableStream), createWriteStream(file, { mode: 0o600 }));
  } catch (err) {
    await rm(file, { force: true });
    throw err;
  }
  return file;
}

/** JPEG frames of a video at the given times (ms). Needs ffmpeg. */
export async function extractFrames(video: string, times: number[]): Promise<{ t: number; data: string }[]> {
  const frames: { t: number; data: string }[] = [];
  for (const t of times) {
    const out = `${video}.${Math.round(t)}.jpg`;
    try {
      await run("ffmpeg", ["-y", "-loglevel", "error", "-ss", String(t / 1000), "-i", video, "-frames:v", "1", "-vf", "scale=540:-2", "-q:v", "4", out]);
      frames.push({ t, data: (await readFile(out)).toString("base64") });
    } catch (err) {
      if ((err as { syscall?: string }).syscall?.startsWith("spawn")) {
        throw new Error(`Reading frames needs ffmpeg (on a Mac: brew install ffmpeg). The video is at ${video}.`);
      }
      throw err;
    } finally {
      await rm(out, { force: true });
    }
  }
  return frames;
}

/** The moments worth looking at first: marks and friction, then what the tester said. */
export function interestingMoments(session: TestSession, limit: number): number[] {
  const friction = (session.summary.friction ?? []).map((f) => f.t);
  const voice = session.events.filter((e) => e.type === "voice").map((e) => e.t);
  const screens = session.events.filter((e) => e.type === "screen").map((e) => e.t + 700);
  const picked: number[] = [];
  for (const t of [...friction, ...voice, ...screens]) {
    if (picked.length >= limit) break;
    if (t <= session.duration_ms && !picked.some((p) => Math.abs(p - t) < 500)) picked.push(t);
  }
  return picked.sort((a, b) => a - b);
}

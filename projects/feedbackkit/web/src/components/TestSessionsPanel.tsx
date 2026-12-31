import { useCallback, useEffect, useRef, useState } from "react";
import { Button } from "@/components/Button";
import { CopyButton } from "@/components/CopyButton";
import { ArrowLeftIcon, EyeIcon, SparkleIcon, UsersIcon } from "@/components/icons";
import { getErrorMessage } from "@/lib/errors";
import { SCREENSHOT_BUCKET, supabase } from "@/lib/supabase";
import {
  clock,
  describeEvent,
  eventIndexAt,
  sortImprovements,
  type Improvement,
  type SessionEvent,
  type Tester,
  type TestSession,
} from "@/lib/testSessions";

const CARD = "rounded-xl border border-neutral-200 bg-white p-5 shadow-sm";
const LIST_COLUMNS =
  "id, mode, started_at, duration_ms, event_count, environment, summary, note, video_state, video_path, reviewed_at, testers(name)";

/**
 * Tester sessions: what invited testers did in the app, the improvements an agent proposed from
 * them (accepted or rejected here, and only here), and who is invited.
 */
export function TestSessionsPanel({ projectId }: { projectId: string }) {
  const [sessions, setSessions] = useState<TestSession[] | null>(null);
  const [improvements, setImprovements] = useState<Improvement[]>([]);
  const [testers, setTesters] = useState<Tester[]>([]);
  const [open, setOpen] = useState<{ id: string; t: number } | null>(null);
  const [error, setError] = useState<string | null>(null);

  const load = useCallback(async () => {
    const [sessionRows, improvementRows, testerRows] = await Promise.all([
      supabase.from("test_sessions").select(LIST_COLUMNS).eq("project_id", projectId).order("started_at", { ascending: false }).limit(100),
      supabase.from("session_improvements").select("*").eq("project_id", projectId).order("created_at", { ascending: false }).limit(200),
      supabase.from("testers").select("id, name, created_at, last_seen_at, revoked_at").eq("project_id", projectId).order("created_at"),
    ]);
    const failed = sessionRows.error ?? improvementRows.error ?? testerRows.error;
    setError(failed ? getErrorMessage(failed, "Couldn't load tester sessions.") : null);
    setSessions((sessionRows.data ?? []) as unknown as TestSession[]);
    setImprovements((improvementRows.data ?? []) as Improvement[]);
    setTesters((testerRows.data ?? []) as Tester[]);
  }, [projectId]);

  useEffect(() => {
    setOpen(null);
    void load();
  }, [load]);

  const selected = open ? sessions?.find((s) => s.id === open.id) : undefined;
  if (open && selected) {
    return <SessionDetail key={selected.id} session={selected} startAt={open.t} onBack={() => setOpen(null)} onChanged={() => void load()} />;
  }

  return (
    <div className="space-y-6">
      {error ? <p className="rounded-lg bg-red-50 px-3 py-2 text-sm text-red-700">{error}</p> : null}
      <ImprovementsCard
        items={sortImprovements(improvements)}
        known={new Set((sessions ?? []).map((s) => s.id))}
        onOpen={(id, t) => setOpen({ id, t })}
        onChanged={() => void load()}
      />
      <section className={CARD}>
        <h2 className="flex items-center gap-2 text-base font-semibold text-neutral-900">
          <EyeIcon className="h-5 w-5" /> Sessions
        </h2>
        {sessions === null ? (
          <p className="mt-3 text-sm text-neutral-500">Loading…</p>
        ) : sessions.length === 0 ? (
          <p className="mt-3 text-sm text-neutral-500">
            No sessions yet. Invite a tester below; their sessions show up here once they turn on a level in the app.
          </p>
        ) : (
          <ul className="mt-3 divide-y divide-neutral-100">
            {sessions.map((s) => (
              <li key={s.id}>
                <button type="button" onClick={() => setOpen({ id: s.id, t: 0 })} className="flex w-full flex-wrap items-center gap-x-3 gap-y-1 py-3 text-left hover:bg-neutral-50">
                  <span className={`rounded px-1.5 py-0.5 text-[11px] font-medium ${s.mode === "video" ? "bg-red-50 text-red-700" : "bg-neutral-100 text-neutral-600"}`}>
                    {s.mode === "video" ? "Video" : "Trace"}
                  </span>
                  <span className="text-sm font-medium text-neutral-900">{s.testers?.name ?? "Former tester"}</span>
                  <span className="text-xs text-neutral-500">
                    {new Date(s.started_at).toLocaleString()} · {clock(s.duration_ms)} · {s.summary.taps ?? 0} taps
                    {s.environment.appVersion ? ` · v${s.environment.appVersion}` : ""}
                  </span>
                  <span className="ml-auto text-xs text-neutral-500">
                    {s.summary.friction?.length ? <span className="text-amber-700">{s.summary.friction.length} to look at</span> : null}
                    {s.reviewed_at ? " · reviewed" : ""}
                  </span>
                </button>
              </li>
            ))}
          </ul>
        )}
      </section>
      <TestersCard projectId={projectId} testers={testers} onChanged={() => void load()} />
    </div>
  );
}

function ImprovementsCard({
  items,
  known,
  onOpen,
  onChanged,
}: {
  items: Improvement[];
  known: Set<string>;
  onOpen: (sessionId: string, t: number) => void;
  onChanged: () => void;
}) {
  const [error, setError] = useState<string | null>(null);
  const [rejecting, setRejecting] = useState<{ id: string; note: string } | null>(null);

  async function decide(id: string, status: "accepted" | "rejected", note?: string) {
    const { error: failed } = await supabase
      .from("session_improvements")
      .update({ status, decision_note: note?.trim() || null, decided_at: new Date().toISOString() })
      .eq("id", id);
    setError(failed ? getErrorMessage(failed, "Couldn't save your decision.") : null);
    setRejecting(null);
    onChanged();
  }

  return (
    <section className={CARD}>
      <h2 className="flex items-center gap-2 text-base font-semibold text-neutral-900">
        <SparkleIcon className="h-5 w-5" /> Proposed improvements
      </h2>
      <p className="mt-1 text-xs text-neutral-500">Agents propose these from sessions. They build only what you accept.</p>
      {error ? <p className="mt-2 text-sm text-red-700">{error}</p> : null}
      {items.length === 0 ? (
        <div className="mt-3 flex items-center gap-2">
          <p className="flex-1 rounded-lg bg-neutral-50 px-3 py-2 text-sm text-neutral-700">
            Review the new FeedbackKit tester sessions and propose UI improvements.
          </p>
          <CopyButton text="Review the new FeedbackKit tester sessions and propose UI improvements." />
        </div>
      ) : (
        <ul className="mt-3 divide-y divide-neutral-100">
          {items.map((item) => (
            <li key={item.id} className="space-y-2 py-4">
              <div className="flex flex-wrap items-center gap-2">
                <span className="text-sm font-semibold text-neutral-900">{item.title}</span>
                <span className="rounded bg-neutral-100 px-1.5 py-0.5 text-[11px] text-neutral-600">{item.impact} impact</span>
                <span className="rounded bg-neutral-100 px-1.5 py-0.5 text-[11px] text-neutral-600">{item.category}</span>
                {item.status !== "proposed" ? <span className="text-xs font-medium text-neutral-500">{item.status}</span> : null}
              </div>
              <p className="whitespace-pre-wrap text-sm text-neutral-600">{item.detail}</p>
              <div className="flex flex-wrap gap-2">
                {item.evidence.filter((e) => known.has(e.session_id)).map((e, i) => (
                  <button
                    key={i}
                    type="button"
                    onClick={() => onOpen(e.session_id, e.t_ms)}
                    className="rounded-full border border-neutral-200 px-2.5 py-1 text-xs text-neutral-700 hover:bg-neutral-50"
                  >
                    {clock(e.t_ms)} {e.note}
                  </button>
                ))}
              </div>
              {item.decision_note ? <p className="text-xs text-neutral-500">Your reason: {item.decision_note}</p> : null}
              {item.result ? <p className="text-xs text-neutral-500">Built: {item.result}</p> : null}
              {item.status === "proposed" ? (
                rejecting?.id === item.id ? (
                  <form
                    className="flex flex-wrap gap-2"
                    onSubmit={(e) => {
                      e.preventDefault();
                      void decide(item.id, "rejected", rejecting.note);
                    }}
                  >
                    <input
                      autoFocus
                      value={rejecting.note}
                      onChange={(e) => setRejecting({ id: item.id, note: e.target.value })}
                      placeholder="Why not? (optional; agents read this)"
                      className="min-w-0 flex-1 rounded-lg border border-neutral-300 px-3 py-1.5 text-sm"
                    />
                    <Button type="submit" variant="secondary">Reject</Button>
                  </form>
                ) : (
                  <div className="flex gap-2">
                    <Button onClick={() => void decide(item.id, "accepted")}>Accept</Button>
                    <Button variant="secondary" onClick={() => setRejecting({ id: item.id, note: "" })}>Reject…</Button>
                  </div>
                )
              ) : null}
            </li>
          ))}
        </ul>
      )}
    </section>
  );
}

function SessionDetail({
  session,
  startAt,
  onBack,
  onChanged,
}: {
  session: TestSession;
  startAt: number;
  onBack: () => void;
  onChanged: () => void;
}) {
  const [events, setEvents] = useState<SessionEvent[]>([]);
  const [videoUrl, setVideoUrl] = useState<string | null>(null);
  const [now, setNow] = useState(startAt);
  const [error, setError] = useState<string | null>(null);
  const video = useRef<HTMLVideoElement>(null);
  const list = useRef<HTMLOListElement>(null);

  useEffect(() => {
    let live = true;
    void (async () => {
      const { data, error: failed } = await supabase.from("test_sessions").select("events").eq("id", session.id).single();
      if (!live) return;
      if (failed) setError(getErrorMessage(failed, "Couldn't load this session."));
      setEvents((data?.events ?? []) as SessionEvent[]);
      if (session.video_state === "ready" && session.video_path) {
        const { data: signed } = await supabase.storage.from(SCREENSHOT_BUCKET).createSignedUrl(session.video_path, 3600);
        if (live) setVideoUrl(signed?.signedUrl ?? null);
      }
    })();
    return () => {
      live = false;
    };
  }, [session]);

  const current = eventIndexAt(events, now);
  useEffect(() => {
    // Scrolls only the list, not the page.
    const row = list.current?.children[current] as HTMLElement | undefined;
    if (row && list.current) list.current.scrollTop = row.offsetTop - list.current.clientHeight / 2;
  }, [current]);

  function seek(t: number) {
    setNow(t);
    if (video.current) video.current.currentTime = t / 1000;
  }

  async function review() {
    const { error: failed } = await supabase.from("test_sessions").update({ reviewed_at: new Date().toISOString() }).eq("id", session.id);
    if (failed) setError(getErrorMessage(failed, "Couldn't mark this session."));
    else onChanged();
  }

  const friction = session.summary.friction ?? [];
  return (
    <div className="space-y-4">
      <div className="flex flex-wrap items-center gap-3">
        <button type="button" onClick={onBack} className="flex items-center gap-1 text-sm text-neutral-600 hover:text-neutral-900">
          <ArrowLeftIcon className="h-4 w-4" /> All sessions
        </button>
        <span className="text-sm text-neutral-500">
          {session.testers?.name ?? "Former tester"} · {new Date(session.started_at).toLocaleString()} · {clock(session.duration_ms)} ·{" "}
          {session.environment.deviceModel} · v{session.environment.appVersion} ({session.environment.appBuild})
        </span>
        <span className="ml-auto">
          {session.reviewed_at ? <span className="text-xs text-neutral-500">Reviewed</span> : <Button variant="secondary" onClick={() => void review()}>Mark reviewed</Button>}
        </span>
      </div>
      {error ? <p className="text-sm text-red-700">{error}</p> : null}
      {session.note ? <p className="rounded-lg bg-amber-50 px-3 py-2 text-sm text-amber-900">{session.note}</p> : null}
      <div className={`grid gap-4 ${session.mode === "video" ? "md:grid-cols-[minmax(0,320px)_minmax(0,1fr)]" : ""}`}>
        {session.mode === "video" ? (
          <div>
            {videoUrl ? (
              <video
                ref={video}
                src={videoUrl}
                controls
                playsInline
                className="max-h-[70vh] w-full rounded-xl bg-black"
                onLoadedMetadata={() => {
                  if (video.current && startAt) video.current.currentTime = startAt / 1000;
                }}
                onTimeUpdate={(e) => setNow(e.currentTarget.currentTime * 1000)}
              />
            ) : (
              <p className="rounded-xl bg-neutral-100 p-6 text-center text-sm text-neutral-500">
                {session.video_state === "expired"
                  ? "The video was deleted after 14 days."
                  : session.video_state === "ready"
                    ? "Loading video…"
                    : "The video hasn't arrived yet."}
              </p>
            )}
          </div>
        ) : null}
        <div className="min-w-0 space-y-4">
          {friction.length ? (
            <section className={CARD}>
              <h3 className="text-sm font-semibold text-neutral-900">Worth a look</h3>
              <ul className="mt-2 space-y-1">
                {friction.map((f, i) => (
                  <li key={i}>
                    <button type="button" onClick={() => seek(f.t)} className="text-left text-sm text-neutral-700 hover:underline">
                      <span className="mr-2 font-mono text-xs text-neutral-400">{clock(f.t)}</span>
                      {f.detail}
                    </button>
                  </li>
                ))}
              </ul>
            </section>
          ) : null}
          <section className={CARD}>
            <h3 className="text-sm font-semibold text-neutral-900">Timeline</h3>
            <ol ref={list} className="relative mt-2 max-h-[55vh] overflow-y-auto">
              {events.map((e, i) => (
                <li key={i}>
                  <button
                    type="button"
                    onClick={() => seek(e.t)}
                    className={`flex w-full gap-3 rounded px-2 py-1 text-left text-sm ${i === current ? "bg-amber-50" : "hover:bg-neutral-50"} ${
                      e.type === "screen" ? "font-medium text-neutral-900" : e.type === "mark" || e.type === "voice" ? "text-amber-800" : "text-neutral-600"
                    }`}
                  >
                    <span className="w-10 shrink-0 font-mono text-xs leading-5 text-neutral-400">{clock(e.t)}</span>
                    <span className="min-w-0 break-words">{describeEvent(e)}</span>
                  </button>
                </li>
              ))}
            </ol>
          </section>
        </div>
      </div>
    </div>
  );
}

function TestersCard({ projectId, testers, onChanged }: { projectId: string; testers: Tester[]; onChanged: () => void }) {
  const [name, setName] = useState("");
  const [created, setCreated] = useState<{ name: string; code: string } | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  async function invite() {
    setBusy(true);
    const { data, error: failed } = await supabase.rpc("create_tester", { p_project_id: projectId, p_name: name.trim() });
    setBusy(false);
    setError(failed ? getErrorMessage(failed, "Couldn't create the code.") : null);
    if (failed) return;
    setCreated({ name: name.trim(), code: data as string });
    setName("");
    onChanged();
  }

  async function revoke(id: string) {
    const { error: failed } = await supabase.from("testers").update({ revoked_at: new Date().toISOString() }).eq("id", id);
    setError(failed ? getErrorMessage(failed, "Couldn't remove this tester.") : null);
    onChanged();
  }

  const active = testers.filter((t) => !t.revoked_at);
  return (
    <section className={`${CARD} space-y-4`}>
      <div>
        <h2 className="flex items-center gap-2 text-base font-semibold text-neutral-900">
          <UsersIcon className="h-5 w-5" /> Testers
        </h2>
        <p className="mt-1 text-xs text-neutral-500">
          Only people with a code can share sessions, only from beta builds, and only after turning it on themselves.
        </p>
      </div>
      {error ? <p className="text-sm text-red-700">{error}</p> : null}
      {created ? (
        <div className="space-y-2 rounded-lg border border-amber-200 bg-amber-50 p-3">
          <p className="text-xs font-medium text-amber-900">Send this code to {created.name}. It won&apos;t be shown again.</p>
          <div className="flex items-center gap-2">
            <code className="flex-1 rounded bg-white px-2 py-1.5 font-mono text-sm text-neutral-900">{created.code}</code>
            <CopyButton text={created.code} />
          </div>
          <button type="button" className="text-[11px] text-amber-900 underline" onClick={() => setCreated(null)}>Done</button>
        </div>
      ) : null}
      {active.length ? (
        <ul className="divide-y divide-neutral-100 rounded-lg border border-neutral-200">
          {active.map((t) => (
            <li key={t.id} className="flex items-center gap-3 px-3 py-2.5 text-sm">
              <span className="flex-1 font-medium text-neutral-800">{t.name}</span>
              <span className="text-xs text-neutral-400">{t.last_seen_at ? `seen ${new Date(t.last_seen_at).toLocaleString()}` : "hasn't joined yet"}</span>
              <button type="button" onClick={() => void revoke(t.id)} className="text-xs text-red-600 hover:text-red-700">Remove</button>
            </li>
          ))}
        </ul>
      ) : null}
      <form
        className="flex gap-2"
        onSubmit={(e) => {
          e.preventDefault();
          void invite();
        }}
      >
        <input
          value={name}
          onChange={(e) => setName(e.target.value)}
          maxLength={80}
          placeholder="Tester's name"
          aria-label="Tester's name"
          className="min-w-0 flex-1 rounded-lg border border-neutral-300 px-3 py-1.5 text-sm"
        />
        <Button type="submit" disabled={busy || !name.trim()}>Create code</Button>
      </form>
    </section>
  );
}

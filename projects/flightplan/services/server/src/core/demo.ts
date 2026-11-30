// A realistic sample day (the review mockups' data) for screenshots, demos and App Review.
// Wipes nothing: it adds records around "now" for one user. Run: `flightplan demo [user] --tz <IANA>`.
import type { Flightplan } from "./service.ts";
import type { Agent, Block, Entry, Landing, Plan, Routine, Run, Task } from "./types.ts";
import { MIN, addDays, iso, localParts, zoned } from "./time.ts";

export async function seedDemo(fp: Flightplan, user: string, tz: string) {
  const s = fp.store;
  const now = fp.now();
  const today = localParts(now, tz).date;
  const at = (day: string, t: string) => iso(zoned(day, t, tz));
  const stamp = iso(now);
  await s.put(user, "settings", { id: "settings", timezone: tz, auto_accept_first_plan: false });

  const agents: Agent[] = [
    { id: "ag_demo_claude", name: "Claude Code · api", created_at: stamp, calibration: { factor: 1.4, samples: 9 } },
    { id: "ag_demo_codex", name: "Codex · web", created_at: stamp, calibration: { factor: 1.1, samples: 4 } },
    { id: "ag_demo_research", name: "Claude · research", created_at: stamp, calibration: { factor: 0.9, samples: 3 } },
  ];
  for (const a of agents) await s.put(user, "agent", a);
  const [A, B, C] = agents as [Agent, Agent, Agent];

  const entry = async (day: string, t0: string, t1: string, title: string, category: Entry["category"], extra: Partial<Entry> = {}) => {
    const e: Entry = { id: `en_demo_${day}_${t0.replace(":", "")}`, title, start: at(day, t0), end: at(day, t1), all_day: false, busy: true, category, created_at: stamp, updated_at: stamp, ...extra };
    await s.put(user, "entry", e, { t0: Date.parse(e.start), t1: Date.parse(e.end) });
  };
  for (let i = -1; i < 7; i++) {
    const d = addDays(today, i);
    const dow = ((new Date(d + "T12:00:00Z").getUTCDay() + 6) % 7) + 1;
    if (dow <= 5) {
      await entry(d, "09:30", "09:45", "Standup", "work");
      if (dow === 1 || dow === 3) await entry(d, "15:00", "15:45", "1:1 with Priya", "work");
      if (dow === 2 || dow === 4) await entry(d, "16:30", "17:15", "School pickup", "life");
      if (dow === 5) await entry(d, "11:00", "12:00", "Design review", "work");
    }
    if (i === 0) await entry(d, "12:00", "13:00", "Lunch with Sam", "life");
    if (i === 2) await entry(d, "13:00", "15:00", "Dentist", "life");
  }
  const allDay: Entry = { id: "en_demo_allday", title: "Mom's birthday", start: at(addDays(today, 3), "00:00"), end: at(addDays(today, 4), "00:00"), all_day: true, busy: false, category: "life", created_at: stamp, updated_at: stamp };
  await s.put(user, "entry", allDay, { t0: Date.parse(allDay.start), t1: Date.parse(allDay.end) });

  const task = async (t: Partial<Task> & Pick<Task, "id" | "title" | "kind" | "status">) => {
    const full: Task = { est: { launch_min: 10, run_min: 90, land_min: 20, likely_interruptions: 1 }, blocks: [], blocked_by: [], open_questions: [], needs: [], agent_may_start: false, priority: 50, created_by: A.id, created_by_name: A.name, created_at: stamp, updated_at: stamp, ...t };
    await s.put(user, "task", full, { status: full.status });
  };
  await task({ id: "tk_demo_retries", title: "Design payment retries", kind: "focus", status: "todo", created_by: "me", created_by_name: "You", est: { launch_min: 0, run_min: 0, land_min: 0, likely_interruptions: 0 }, priority: 10 });
  await task({ id: "tk_demo_migrate", title: "Migrate billing tests to the new fixtures", kind: "delegate", status: "todo", agent_may_start: true, priority: 20, spec_ref: "docs/billing-tests.md" });
  await task({ id: "tk_demo_flaky", title: "Find the flaky checkout test", kind: "supervise", status: "proposed", created_by: B.id, created_by_name: B.name, est: { launch_min: 5, run_min: 120, land_min: 15, likely_interruptions: 2 }, open_questions: ["OK to quarantine it meanwhile?"] });
  await task({ id: "tk_demo_index", title: "Add an index for the search query", kind: "delegate", status: "proposed", est: { launch_min: 5, run_min: 40, land_min: 10, likely_interruptions: 0 } });

  const run = async (r: Partial<Run> & Pick<Run, "id" | "title" | "agent" | "agent_name">, startedAgoMin: number, endsInMin: number) => {
    const full: Run = { lane: "local", started_at: iso(now - startedAgoMin * MIN), expected_end: iso(now + endsInMin * MIN), progress: 0.4, health: "ok", status: "running", cancel_requested: false, last_heartbeat_at: iso(now - 2 * MIN), ...r };
    await s.put(user, "run", full, { status: full.status, t0: Date.parse(full.started_at), t1: Date.parse(full.ended_at ?? full.expected_end) });
  };
  await run({ id: "rn_demo_a", title: "Refactor auth middleware", agent: A.id, agent_name: A.name, progress: 0.62, lane: "local" }, 70, 40);
  await run({ id: "rn_demo_b", title: "Upgrade the web app to React 20", agent: B.id, agent_name: B.name, progress: 0.35, lane: "cloud", health: "waiting", note: "Waiting for you · answer in Codex" }, 50, 95);
  await run({ id: "rn_demo_c", title: "Benchmark GPU inference v3", agent: C.id, agent_name: C.name, progress: 0.8, lane: "cluster" }, 300, 25);
  await run({ id: "rn_demo_d", title: "Cache layer prototypes A and B", agent: A.id, agent_name: A.name, progress: 1, status: "landed", ended_at: iso(now - 7 * 60 * MIN), lane: "cluster" }, 14 * 60, -7 * 60);

  const landing = async (l: Partial<Landing> & Pick<Landing, "id" | "title" | "decision" | "agent" | "agent_name">) => {
    const full: Landing = { options: [], skim: { min: 2, summary: "" }, deep: { min: 15 }, blocks: [], calibrated_min: 15, status: "pending", created_at: iso(now - 7 * 60 * MIN), ...l };
    await s.put(user, "landing", full, { status: full.status, t0: Date.parse(full.created_at), t1: Date.parse(full.decided_at ?? "9999-12-31T00:00:00Z") });
  };
  await landing({
    id: "ln_demo_cache", run_id: "rn_demo_d", title: "Cache layer: A or B?", agent: A.id, agent_name: A.name,
    decision: "Which cache layer should the API ship with?",
    options: [{ id: "a", label: "A · in-process LRU" }, { id: "b", label: "B · Redis with write-through" }], recommendation: "b",
    skim: { min: 3, summary: "B is 38% faster at p95 under the replay load and survives restarts; A is simpler but cold-starts every deploy. B adds Redis to the stack (already in staging)." },
    deep: { min: 30, artifact_ref: "https://github.com/example/api/pull/412" }, calibrated_min: 42,
    blocks: ["tk_demo_migrate", "Rate limiter", "Session store"],
  });
  await landing({
    id: "ln_demo_gpu", title: "GPU benchmark v3 results", agent: C.id, agent_name: C.name,
    decision: "Move inference to the new GPU pool?",
    options: [{ id: "a", label: "Move now" }, { id: "b", label: "Wait for v4 drivers" }], recommendation: "a",
    skim: { min: 2, summary: "1.8× throughput at the same cost per token; two models need re-quantizing." },
    deep: { min: 15, artifact_ref: "reports/gpu-benchmark-v3.md" }, calibrated_min: 14,
    expires_at: iso(zoned(addDays(today, 4), "17:00", tz)), created_at: iso(now - 3 * 60 * MIN),
  });
  await landing({
    id: "ln_demo_daycare", title: "Daycare enrollment form", agent: C.id, agent_name: C.name,
    decision: "Submit the filled-in form for the spring term?",
    options: [{ id: "a", label: "Submit" }, { id: "b", label: "I'll edit it first" }], recommendation: "a",
    skim: { min: 2, summary: "Filled from last year's form; the new allergy question is answered \"none\"." },
    deep: { min: 5 }, calibrated_min: 5, created_at: iso(now - 30 * MIN),
  });

  const plan = async (day: string, status: Plan["status"], blocks: Array<Omit<Block, "id" | "placed_by" | "placed_by_name" | "created_at" | "updated_at" | "plan_id">>) => {
    const p: Plan = {
      id: `pl_demo_${day}`, day, status, based_on: 1, warnings: [], placed_by: A.id, placed_by_name: "Planner (Claude Code)",
      created_at: iso(now - 90 * MIN), decided_at: status === "accepted" ? iso(now - 80 * MIN) : undefined,
      blocks: blocks.map((b, i) => ({ id: `bk_demo_${day}_${i}`, ...b })),
      note: status === "draft" ? "Reviews early, before the GPU decision expires; Thursday stays light." : "Focus first while you're fresh; reviews after lunch.",
    };
    await s.put(user, "plan", p, { status: p.status, t0: zoned(day, 0, tz), t1: zoned(addDays(day, 1), 0, tz) });
    if (status === "accepted") {
      for (const b of p.blocks) {
        const full: Block = { ...b, id: b.id!, placed_by: A.id, placed_by_name: p.placed_by_name, plan_id: p.id, created_at: p.created_at, updated_at: p.created_at };
        await s.put(user, "block", full, { t0: Date.parse(full.start), t1: Date.parse(full.end) });
      }
    }
  };
  const tomorrow = addDays(today, 1);
  await plan(today, "accepted", [
    { kind: "focus", title: "Focus: payment retries design", start: at(today, "10:00"), end: at(today, "11:30"), refs: ["tk_demo_retries"], why: "Your hardest thinking, in your morning window" },
    { kind: "review", title: "Review: cache layer A or B", start: at(today, "13:30"), end: at(today, "14:15"), refs: ["ln_demo_cache"], why: "Unblocks 3 tasks; 42 min calibrated" },
    { kind: "review", title: "Skim: GPU benchmark v3", start: at(today, "14:15"), end: at(today, "14:30"), refs: ["ln_demo_gpu"], why: "Expires Friday" },
    { kind: "launch", title: "Launch overnight runs", start: at(today, "17:30"), end: at(today, "17:45"), refs: ["tk_demo_migrate"], why: "2 runs ready · ~9 agent-hours overnight" },
  ]);
  await plan(tomorrow, "draft", [
    { kind: "focus", title: "Focus: payment retries, part 2", start: at(tomorrow, "10:00"), end: at(tomorrow, "11:30"), refs: ["tk_demo_retries"], why: "Finish the design while it's fresh" },
    { kind: "review", title: "Review: React 20 upgrade", start: at(tomorrow, "13:30"), end: at(tomorrow, "14:00"), refs: [], why: "Codex expects to land tonight" },
    { kind: "launch", title: "Launch: flaky test hunt", start: at(tomorrow, "17:30"), end: at(tomorrow, "17:45"), refs: ["tk_demo_flaky"], why: "Runs overnight on CI" },
  ]);

  const draft: Routine = {
    id: "rt_demo_draft", status: "draft", daily_cap_min: 180, day_start: "08:30", quiet_start: "18:00",
    windows: [
      { kind: "focus", days: [1, 2, 3, 4, 5], start: "09:45", end: "12:00", label: "Deep work" },
      { kind: "review", days: [1, 2, 3, 4, 5], start: "13:30", end: "14:30", label: "Reviews after lunch" },
      { kind: "life", days: [2, 4], start: "16:15", end: "17:30", label: "School pickup" },
      { kind: "launch", days: [1, 2, 3, 4, 5], start: "17:30", end: "18:00", label: "Launch before logging off" },
      { kind: "no_agents", days: [6, 7], start: "08:00", end: "22:00", label: "Weekend" },
    ],
    notes: "Best thinking before lunch. No reviews right after standup. Fridays light. Never book weekends.",
    why: "From our chat: you think best mid-morning, pick up the kids Tue/Thu, and want weekends off.",
    proposed_by: C.id, proposed_by_name: C.name, created_at: iso(now - 20 * MIN),
  };
  await s.put(user, "routine", draft, { status: "draft" });
  await s.put(user, "meta", { id: "version", n: 2 });
  return { today, agents: agents.length };
}

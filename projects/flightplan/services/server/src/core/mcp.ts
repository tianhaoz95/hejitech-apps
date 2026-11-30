// The MCP server agents use (Streamable HTTP, JSON responses, no sessions). Each agent has its own
// bearer token, so everything it writes carries its name; it never sees what your entries are.
import type { Ctx } from "./types.ts";
import { ApiError, type Flightplan } from "./service.ts";

const PROTOCOL_VERSIONS = ["2025-06-18", "2025-03-26", "2024-11-05"];

const S = {
  str: (description: string) => ({ type: "string", description }),
  int: (description: string) => ({ type: "integer", description }),
  num: (description: string) => ({ type: "number", description }),
  strs: (description: string) => ({ type: "array", items: { type: "string" }, description }),
  time: (description: string) => ({ type: "string", format: "date-time", description }),
  enum: (values: string[], description: string) => ({ type: "string", enum: values, description }),
};

const est = {
  type: "object",
  description: "Your estimate of the owner's time and the machine time.",
  properties: {
    launch_min: S.int("Owner minutes to start it (brief, spec, kick-off)."),
    run_min: S.int("Machine minutes it runs unattended."),
    land_min: S.int("Owner minutes to review the result."),
    likely_interruptions: S.int("How often it will probably need the owner mid-run."),
  },
};

const blockSchema = {
  type: "object",
  required: ["kind", "start", "end", "why"],
  properties: {
    id: S.str("An existing block's id to keep it (from get_free_time); omit for a new block."),
    kind: S.enum(["focus", "review", "launch"], "focus = owner's deep work; review = deciding landings; launch = kicking off long runs."),
    title: S.str("Short title shown on the calendar, e.g. \"Review: cache layer A/B\"."),
    start: S.time("ISO 8601 with offset."),
    end: S.time("ISO 8601 with offset."),
    refs: S.strs("Landing or task ids this block is for."),
    why: S.str("One line the owner sees: why this, why now."),
  },
};

const windowSchema = {
  type: "object",
  required: ["kind", "days", "start", "end"],
  properties: {
    kind: S.enum(["focus", "review", "launch", "life", "no_agents"], "focus/review/launch = where agents should place that kind of block; life/no_agents = protected, agents book nothing there."),
    days: { type: "array", items: { type: "integer", minimum: 1, maximum: 7 }, description: "ISO weekdays: 1 = Monday … 7 = Sunday." },
    start: S.str("HH:MM local time."),
    end: S.str("HH:MM local time."),
    label: S.str("e.g. \"School run\", \"Deep work\"."),
  },
};

interface Tool {
  name: string;
  title: string;
  description: string;
  inputSchema: Record<string, unknown>;
  annotations?: Record<string, boolean>;
  run: (fp: Flightplan, ctx: Ctx, args: unknown) => Promise<unknown>;
}

const obj = (properties: Record<string, unknown>, required: string[] = []) => ({ type: "object", properties, required, additionalProperties: false });

export const TOOLS: Tool[] = [
  {
    name: "create_task", title: "Propose a task",
    description: "Propose a follow-up task for the owner. It lands in Proposed; the owner accepts or drops it. kind: focus (needs the owner throughout), supervise (needs occasional check-ins), delegate (runs on its own).",
    inputSchema: obj({
      title: S.str("Imperative, under 80 characters."), kind: S.enum(["focus", "supervise", "delegate"], "How much of the owner it needs."), est,
      blocks: S.strs("Task ids this one unblocks."), blocked_by: S.strs("Task ids that must finish first."),
      spec_ref: S.str("Where the spec lives (path, URL, issue)."), open_questions: S.strs("Questions the owner should answer before it starts."),
      needs: S.strs("Capabilities an agent must have to pull it (e.g. gpu, repo:web)."), priority: S.int("0 (first) … 100 (last); default 50."),
    }, ["title", "kind"]),
    run: (fp, ctx, a) => fp.createTask(ctx, a),
  },
  {
    name: "pull_task", title: "Pull a task to run",
    description: "As an idle agent, ask for the next task the owner marked 'agent may start'. Claims it for 30 minutes; call register_run with its task_id to start.",
    inputSchema: obj({ capabilities: S.strs("What you can do (matched against a task's needs)."), max_run_min: S.int("Longest run you can take on.") }),
    run: (fp, ctx, a) => fp.pullTask(ctx, a),
  },
  {
    name: "register_run", title: "Register a run",
    description: "Call when you start long work so the owner's calendar shows it in an agent lane. Pass session_ref (your Claude Code session id) so hooks can mark it waiting without spending tokens.",
    inputSchema: obj({
      task_id: S.str("The task this runs, if any."), title: S.str("What is running."), lane: S.enum(["local", "ci", "cloud", "cluster"], "Where it runs."),
      expected_end: S.time("When you expect to land."), idempotency_key: S.str("Retry-safe key; the same key returns the same run."),
      session_ref: S.str("Your session id (Claude Code: the session_id hooks receive)."),
    }, ["title", "expected_end"]),
    annotations: { idempotentHint: true },
    run: (fp, ctx, a) => fp.registerRun(ctx, a),
  },
  {
    name: "heartbeat", title: "Report progress",
    description: "While running: progress, ETA and health. health 'waiting' is status only (the owner gets the question from your own app, not Flightplan). Returns cancel_requested if the owner asked you to stop.",
    inputSchema: obj({ run_id: S.str("From register_run."), progress: S.num("0 … 1."), eta: S.time("New expected end."), health: S.enum(["ok", "waiting", "failed"], "failed ends the run."), note: S.str("Optional short status, under 80 characters.") }, ["run_id"]),
    run: (fp, ctx, a) => fp.heartbeat(ctx, a),
  },
  {
    name: "land", title: "Land a result for review",
    description: "You're done and the owner must decide something. Put the decision in one sentence, 2–4 options with a recommendation, a skim summary (≤ 3 min read) and a deep-review artifact with your honest estimate. Returns calibrated_min: your estimate corrected by how long the owner's reviews of your work really take.",
    inputSchema: obj({
      run_id: S.str("The run this ends (optional)."), title: S.str("e.g. \"Cache layer: A or B?\""), decision: S.str("The question, one sentence."),
      options: { type: "array", items: { anyOf: [{ type: "string" }, { type: "object", properties: { id: S.str("Short id"), label: S.str("Label") }, required: ["label"] }] }, description: "2–4 choices." },
      recommendation: S.str("Option id or label you recommend."),
      skim: { type: "object", properties: { min: S.int("Minutes to skim."), summary: S.str("The skim: what changed, the trade-off, your pick and why.") } },
      deep: { type: "object", properties: { min: S.int("Minutes for a careful review."), artifact_ref: S.str("Link or path to the review artifact (PR, report, diff).") } },
      blocks: S.strs("Task ids (or short descriptions) waiting on this decision."), expires_at: S.time("When the decision stops mattering."),
      idempotency_key: S.str("Retry-safe key."),
    }, ["title", "decision"]),
    annotations: { idempotentHint: true },
    run: (fp, ctx, a) => fp.land(ctx, a),
  },
  {
    name: "get_decision", title: "Get the owner's decision",
    description: "After land: returns the chosen option and note, or pending/expired.",
    inputSchema: obj({ landing_id: S.str("From land.") }, ["landing_id"]),
    annotations: { readOnlyHint: true },
    run: (fp, ctx, a) => fp.getDecision(ctx, a),
  },
  {
    name: "get_free_time", title: "Get free time",
    description: "Before planning: per day, the owner's busy time (never what it is), agent blocks already placed, routine windows, free gaps, the daily cap and what is booked, plus the queue (landings awaiting review, tasks that need the owner, running agents). Returns `version` for propose_plan.",
    inputSchema: obj({ from: S.str("YYYY-MM-DD or ISO time; default today."), to: S.str("YYYY-MM-DD (inclusive) or ISO time; default end of from's day.") }),
    annotations: { readOnlyHint: true },
    run: (fp, ctx, a) => fp.getFreeTime(ctx, a),
  },
  {
    name: "propose_plan", title: "Propose a day's plan",
    description: "Place focus, review and launch blocks for ONE day. The blocks you send become the day's complete set of agent blocks (include existing ones by id to keep them). Atomic: rejected if the calendar changed since based_on, if anything overlaps the owner's time or protected windows, falls in quiet hours, or goes over the daily cap. The first plan of the day is a draft the owner accepts with a tap; later re-plans apply at once (undoable).",
    inputSchema: obj({ based_on: S.int("version from get_free_time."), day: S.str("YYYY-MM-DD; needed only to clear a day with blocks: []."), blocks: { type: "array", items: blockSchema }, note: S.str("One line for the owner about the plan.") }, ["based_on", "blocks"]),
    run: (fp, ctx, a) => fp.proposePlan(ctx, a),
  },
  {
    name: "move_block", title: "Move a block",
    description: "Small reshuffle of one agent-placed block (never the owner's own entries). Same rules as propose_plan.",
    inputSchema: obj({ block_id: S.str("Block id."), start: S.time("New start."), end: S.time("New end."), why: S.str("Why it moved."), based_on: S.int("Optional version check.") }, ["block_id", "start", "end", "why"]),
    run: (fp, ctx, a) => fp.moveBlock(ctx, a),
  },
  {
    name: "withdraw", title: "Withdraw",
    description: "Superseded or cancelled: withdraw one run, landing, block or task you proposed. Gives back reserved time.",
    inputSchema: obj({ run_id: S.str(""), landing_id: S.str(""), block_id: S.str(""), task_id: S.str(""), reason: S.str("Shown to the owner.") }),
    annotations: { destructiveHint: true },
    run: (fp, ctx, a) => fp.withdraw(ctx, a),
  },
  {
    name: "get_routine", title: "Get the weekly routine",
    description: "The owner's weekly shape: windows for focus, review and launch, protected life time, the daily cap, when the day starts and quiet hours begin. Also any draft waiting for the owner.",
    inputSchema: obj({}),
    annotations: { readOnlyHint: true },
    run: (fp, ctx) => fp.getRoutine(ctx),
  },
  {
    name: "propose_routine", title: "Propose a weekly routine",
    description: "After talking it through with the owner, propose their weekly routine. It's a draft until they accept it in the app; daily plans then follow it. Send the complete set of windows.",
    inputSchema: obj({
      windows: { type: "array", items: windowSchema }, daily_cap_min: S.int("Most owner minutes agents may book per day (0–720)."),
      day_start: S.str("HH:MM; agents book nothing earlier."), quiet_start: S.str("HH:MM; no focus or review after this (15-minute launch blocks are fine until 23:00)."),
      notes: S.str("Preferences in the owner's words, for future planners (e.g. \"no reviews right after lunch\")."), why: S.str("Summary of the conversation that led here."),
    }, ["windows", "why"]),
    run: (fp, ctx, a) => fp.proposeRoutine(ctx, a),
  },
];

const PROMPTS = [
  {
    name: "plan_day", title: "Plan my day",
    description: "Read the owner's free time and queue, then propose today's focus, review and launch blocks.",
    arguments: [{ name: "day", description: "YYYY-MM-DD (default today)", required: false }],
    text: (a: Record<string, string>) => `Plan ${a.day || "today"} in Flightplan. Call get_free_time for ${a.day || "today"}, then propose_plan with based_on = its version. Rules of thumb: deep focus in the morning focus windows; one review block per landing (calibrated_min, rounded up to 15) before it expires, highest "blocks" first; a short launch block before quiet hours for long runs; leave slack; never exceed remaining_min. Give every block a one-line why. If it's rejected, read the reasons and try again.`,
  },
  {
    name: "weekly_routine", title: "Set my weekly routine",
    description: "Talk with the owner about their week, then propose a routine for them to accept in the app.",
    arguments: [],
    text: () => `Help me set my weekly routine in Flightplan. First call get_routine to see what's there. Then ask me, a few questions at a time: when I do my best thinking, my fixed life commitments (school runs, gym, dinner), when I want to review agent work, when I log off, how many hours a day agents may book me, and anything they should never do. Summarise what you heard, then call propose_routine with the complete windows, cap, day_start, quiet_start and my preferences in notes. Tell me to accept it in the app's Plan tab.`,
  },
];

const INSTRUCTIONS = `Flightplan is the owner's calendar for working with agents. Their own entries are fixed and private (you see them only as busy time). You plan the rest: register long runs (register_run, heartbeat), land results for review (land), and place focus, review and launch blocks into free time (get_free_time → propose_plan) within their weekly routine and daily cap. When you need the owner mid-run, ask in your own app; Flightplan only shows that a run is waiting.`;

type Rpc = { jsonrpc?: string; id?: string | number | null; method?: string; params?: Record<string, unknown> };

const rpcResult = (id: Rpc["id"], result: unknown) => ({ jsonrpc: "2.0", id: id ?? null, result });
const rpcError = (id: Rpc["id"], code: number, message: string) => ({ jsonrpc: "2.0", id: id ?? null, error: { code, message } });

export async function handleRpc(fp: Flightplan, ctx: Ctx, msg: Rpc): Promise<unknown | null> {
  if (!msg || typeof msg !== "object" || typeof msg.method !== "string") return rpcError(msg?.id, -32600, "Invalid request");
  const isNotification = msg.id === undefined;
  const p = msg.params ?? {};
  switch (msg.method) {
    case "initialize": {
      const asked = String(p.protocolVersion ?? "");
      return rpcResult(msg.id, {
        protocolVersion: PROTOCOL_VERSIONS.includes(asked) ? asked : PROTOCOL_VERSIONS[0],
        capabilities: { tools: { listChanged: false }, prompts: { listChanged: false } },
        serverInfo: { name: "flightplan", title: `Flightplan · ${fp.spaceName}`, version: fp.version },
        instructions: INSTRUCTIONS,
      });
    }
    case "ping": return rpcResult(msg.id, {});
    case "tools/list":
      return rpcResult(msg.id, { tools: TOOLS.map(({ name, title, description, inputSchema, annotations }) => ({ name, title, description, inputSchema, ...(annotations ? { annotations } : {}) })) });
    case "tools/call": {
      const tool = TOOLS.find((t) => t.name === p.name);
      if (!tool) return rpcError(msg.id, -32602, `Unknown tool ${String(p.name)}`);
      try {
        const out = await tool.run(fp, ctx, p.arguments ?? {});
        return rpcResult(msg.id, { content: [{ type: "text", text: JSON.stringify(out, null, 1) }], structuredContent: out, isError: false });
      } catch (e) {
        const m = e instanceof ApiError ? e.message : `Internal error: ${(e as Error).message}`;
        if (!(e instanceof ApiError)) console.error(e);
        return rpcResult(msg.id, { content: [{ type: "text", text: m }], isError: true });
      }
    }
    case "prompts/list":
      return rpcResult(msg.id, { prompts: PROMPTS.map(({ name, title, description, arguments: args }) => ({ name, title, description, arguments: args })) });
    case "prompts/get": {
      const pr = PROMPTS.find((x) => x.name === p.name);
      if (!pr) return rpcError(msg.id, -32602, `Unknown prompt ${String(p.name)}`);
      return rpcResult(msg.id, { description: pr.description, messages: [{ role: "user", content: { type: "text", text: pr.text((p.arguments ?? {}) as Record<string, string>) } }] });
    }
    default:
      if (isNotification) return null;
      return rpcError(msg.id, -32601, `Method not found: ${msg.method}`);
  }
}

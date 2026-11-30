// Flightplan's data model (schema v1 + routines). Times on records are ISO strings; the store also
// indexes them as epoch ms. Every per-user record belongs to exactly one user of one backend
// ("space"); the phone is the only place spaces meet.

export type TaskKind = "focus" | "supervise" | "delegate";
export type BlockKind = "focus" | "review" | "launch";
export type Lane = "local" | "ci" | "cloud" | "cluster";
export type Health = "ok" | "waiting" | "failed";
export type DisplayPolicy = "side_by_side" | "busy" | "separate";

export interface User { id: string; name: string; created_at: string }

/** A bearer token (stored by its SHA-256). Devices are the owner's phones; agents call /mcp. */
export interface Token {
  id: string; // sha256 hex of the token
  user: string;
  role: "device" | "agent";
  agent_id?: string;
  name: string;
  created_at: string;
  last_used_at?: string;
}

export interface Pairing { id: string; user: string; expires_at: string }

export interface Agent {
  id: string;
  name: string;
  created_at: string;
  revoked_at?: string;
  last_seen_at?: string;
  /** Multiplies an agent's deep-review estimates; learned from timed reviews. */
  calibration: { factor: number; samples: number };
}

export interface Settings {
  timezone: string;
  /** Accept the first plan of the day without a tap (it can still be undone). */
  auto_accept_first_plan: boolean;
}

/** Yours: meetings, your own work, life. Agents see these only as busy time. */
export interface Entry {
  id: string;
  title: string;
  start: string;
  end: string;
  all_day: boolean;
  busy: boolean;
  category: "work" | "life";
  notes?: string;
  /** Set for entries imported from the phone's calendars. */
  source?: { kind: "ios-calendar" | "android-calendar"; external_id: string; calendar?: string };
  created_at: string;
  updated_at: string;
}

/** Agent-placed time for you: focus, review or launch. Movable. */
export interface Block {
  id: string;
  kind: BlockKind;
  title: string;
  start: string;
  end: string;
  refs: string[]; // landing or task ids
  why: string;
  placed_by: string; // agent id, or "me" if you moved it last
  placed_by_name: string;
  plan_id?: string;
  created_at: string;
  updated_at: string;
}

export interface ProposedBlock { id?: string; kind: BlockKind; title: string; start: string; end: string; refs: string[]; why: string }

export interface Plan {
  id: string;
  day: string;
  status: "draft" | "accepted" | "rejected" | "superseded" | "conflict" | "undone";
  blocks: ProposedBlock[];
  note?: string;
  warnings: string[];
  based_on: number;
  placed_by: string;
  placed_by_name: string;
  created_at: string;
  decided_at?: string;
  /** The day's blocks this plan replaced, so the owner can undo it. */
  replaced?: Block[];
  /** The accepted plan this one replaced (accepted again on undo). */
  replaces_plan?: string;
}

export interface Estimate { launch_min: number; run_min: number; land_min: number; likely_interruptions: number }

export interface Task {
  id: string;
  title: string;
  kind: TaskKind;
  est: Estimate;
  blocks: string[];
  blocked_by: string[];
  spec_ref?: string;
  open_questions: string[];
  needs: string[];
  status: "proposed" | "todo" | "running" | "review" | "done" | "dropped";
  agent_may_start: boolean;
  priority: number; // lower first
  due?: string;
  created_by: string; // agent id or "me"
  created_by_name: string;
  claimed_by?: string;
  claimed_until?: string;
  run_id?: string;
  created_at: string;
  updated_at: string;
}

export interface Run {
  id: string;
  task_id?: string;
  title: string;
  lane: Lane;
  agent: string;
  agent_name: string;
  started_at: string;
  expected_end: string;
  ended_at?: string;
  progress: number; // 0..1
  eta?: string;
  health: Health;
  note?: string;
  status: "running" | "landed" | "failed" | "withdrawn" | "cancelled";
  cancel_requested: boolean;
  session_ref?: string;
  idempotency_key?: string;
  last_heartbeat_at: string;
  dismissed?: boolean;
}

export interface Option { id: string; label: string }

export interface Landing {
  id: string;
  run_id?: string;
  title: string;
  decision: string;
  options: Option[];
  recommendation?: string; // option id
  skim: { min: number; summary: string };
  deep: { min: number; artifact_ref?: string };
  blocks: string[];
  expires_at?: string;
  calibrated_min: number;
  agent: string;
  agent_name: string;
  status: "pending" | "decided" | "withdrawn";
  chosen_option?: string;
  note?: string;
  review_started_at?: string;
  decided_at?: string;
  idempotency_key?: string;
  created_at: string;
}

export interface RoutineWindow {
  kind: "focus" | "review" | "launch" | "life" | "no_agents";
  days: number[]; // 1 = Monday … 7 = Sunday
  start: string; // "09:00"
  end: string;
  label?: string;
}

/** Your weekly shape, agreed with an agent in conversation and accepted in the app. */
export interface Routine {
  id: string;
  status: "active" | "draft" | "rejected" | "superseded";
  windows: RoutineWindow[];
  daily_cap_min: number;
  day_start: string; // agents book nothing before this
  quiet_start: string; // nor focus/review after this (short launch blocks may run until 23:00)
  notes?: string;
  why?: string;
  proposed_by: string;
  proposed_by_name: string;
  based_on?: string; // id of the active routine it changes
  created_at: string;
  decided_at?: string;
}

export interface Ctx { user: string; role: "device" | "agent"; agent?: Agent; tokenId: string }

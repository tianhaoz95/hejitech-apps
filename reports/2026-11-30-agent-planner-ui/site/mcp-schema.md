# Agent planner: MCP schema draft (v1)

Every backend (the hosted personal one, or a company's self-hosted one) exposes the same MCP server.
Agents talk only to their own backend, and only the phone sees more than one backend.

**v1 changes (2026-11-30):**
- Mid-run interruptions are removed. When an agent needs you mid-run, its own app notifies you (for example, the Claude app's push). The planner only learns that a run is *waiting* (as a status) so it can keep the plan accurate.
- Agents now plan your calendar. You enter only what's truly yours (meetings, your own work, life); agents book launch, review and focus blocks into the free time that's left, within a daily cap you set.

## Tools

| # | Tool | Who calls it, when | Key inputs | Returns | Rules |
|---|---|---|---|---|---|
| 1 | `create_task` | An agent proposes a follow-up | `title`, `kind` (focus · supervise · delegate), `est` {`launch_min`, `run_min`, `land_min`, `likely_interruptions`}, `blocks[]`, `blocked_by[]`, `spec_ref`, `open_questions[]` | `task_id`, `status: proposed` | Lands in *Proposed*; you accept it or drop it |
| 2 | `pull_task` | An idle agent asks for work | `capabilities[]`, `max_run_min` | a task + `spec_ref`, or `none` | Only tasks you marked *agent may start* |
| 3 | `register_run` | At launch | `task_id?`, `title`, `lane` (local · ci · cloud · cluster), `expected_end`, `idempotency_key` | `run_id` | Draws the bar in an agent lane |
| 4 | `heartbeat` | While running (or set by a hook) | `run_id`, `progress`, `eta`, `health` (ok · **waiting** · failed) | `ok` / `cancel_requested` | `waiting` is status only: no question text, no notification. Claude Code's Notification/Stop hooks can set it with no agent tokens spent |
| 5 | `land` | Done; a decision is needed | `run_id`, `title`, `decision`, `options[]`, `recommendation`, `skim` {`min`, `summary`}, `deep` {`min`, `artifact_ref`}, `blocks[]`, `expires_at?`, `idempotency_key` | `landing_id`, `calibrated_min` | Goes into the review queue; a plan (#8) places it |
| 6 | `get_decision` | Afterwards | `landing_id` | `chosen_option` + `note`, or `pending` | — |
| 7 | `get_free_time` | Before planning | `from`, `to` | your fixed entries **as busy blocks only**, `daily_cap_min`, `booked_min`, rules (e.g. no review after 18:00), queued landings and tasks needing you | Entries from another space are always busy-only |
| 8 | `propose_plan` | Morning, or when the day changes | `based_on` (version from #7), `blocks[]` {`kind`: focus · review · launch, `start`, `end`, `refs[]`, `why`} | `plan_id`, `status` (draft · accepted · conflict) | **Atomic.** It's rejected if your calendar changed since `based_on`, so two planners can't double-book. Over the cap means rejected. The first plan of the day is a draft you accept with one tap (or it auto-accepts with undo) |
| 9 | `move_block` | Small reshuffles during the day | `block_id`, `start`, `end`, `why` | `ok` / `conflict` | Agent-placed blocks only; your own entries are never moved |
| 10 | `withdraw` | Superseded or cancelled | `run_id` · `landing_id` · `block_id`, `reason` | `ok` | Gives back reserved time |

Removed from v0: `request_attention`, `get_answer` (the agent's own app handles these), `get_queue` (folded into `get_free_time`).

## Objects

| Object | Fields | Shows as |
|---|---|---|
| **Entry** (yours) | id, title, start, end, space | Solid blocks. Agents read them only as busy |
| **Block** (agent-placed) | id, kind (focus · review · launch), start, end, refs, why, placed_by, plan_id | Dashed/soft, movable blocks |
| **Task** | id, title, kind, est, blocks, blocked_by, spec_ref, status | Lists, Proposed, tonight's launches |
| **Run** | id, task_id, lane, started_at, expected_end, progress, eta, health | Agent lanes; *waiting* gets a small marker |
| **Landing** | id, run_id, decision, options, recommendation, skim, deep, blocks, expires_at, calibrated_min | The review queue; a review block refers to it |
| **Plan** | id, day, blocks, status, accepted_at, based_on | The morning draft card |
| **Agent** | id (from the auth token), name, owner, calibration factor | Provenance on every item |

## Cross-cutting rules

- **Provenance comes from auth.** Each agent has its own token.
- **Idempotency** on `register_run` and `land`; **optimistic concurrency** (`based_on`) on `propose_plan` and `move_block`.
- **One space per backend.** The phone merges spaces; the org's policy sets whether work items show side by side, as busy blocks, or separately.
- **Your time is capped.** A daily cap and quiet hours apply to every agent's booking, whichever space it comes from.
- **Push** goes through the hosted relay as encrypted, content-free pings.

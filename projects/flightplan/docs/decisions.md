# Decisions

1. **(2026-11-30) Name: Flightplan.** Launches, runs and landings are the product's own words.
   Folder, tag prefix (`flightplan-v`), bundle id `com.hejitech.flightplan`.
2. **(2026-11-30) Self-hosted first, hosting later.** The owner prefers self-hosting to redacting
   PII, which eventually fails. The server's core (`src/core`) uses only Web APIs behind a `Store`
   port, so Cloudflare Workers + D1 or a Supabase project can host it later without a rewrite.
   `BACKEND=none` in this repo: no shared Supabase.
3. **(2026-11-30) Mobile only.** iPhone first. No web app; it was dropped as harder and not worth it.
4. **(2026-11-30) UI: candidate 11, "Native + Calendar tab".** Plain iOS: Today, Calendar
   (Day / Week / Month), Review, Plan. Solid = yours, dashed = agent-placed, a thin rail = agent
   runs.
5. **(2026-11-30) No mid-run interruptions.** The agent's own app notifies the owner; Flightplan only
   records `health: waiting` (settable by Claude Code hooks for free).
6. **(2026-11-30) Agents plan the owner's time.** The owner enters only their own commitments.
   Agents book focus / review / launch blocks into the free time through `propose_plan`: atomic, with
   optimistic concurrency, under a daily cap and quiet hours. The first plan of the day is a draft.
7. **(2026-11-30) Weekly routine by conversation.** An agent talks it through with the owner (MCP
   prompt `weekly_routine`) and proposes it; the owner accepts it in the app. Life windows and
   `no_agents` windows are protected.
8. **(2026-11-30) Spaces.** One space per server. The phone merges them, and each server's display
   policy (`side_by_side`, `busy`, `separate`) decides how it shows in "All". Face ID can lock a space.
9. **Open: push.** Self-hosted servers can't hold APNs keys. Plan: a hosted relay that forwards
   encrypted, content-free pings, after which the app fetches details. Until then the app uses local
   notifications and background refresh.
10. **Open: Android.** Same API. It comes after the iPhone app is in use (skill `heji-android-app`).

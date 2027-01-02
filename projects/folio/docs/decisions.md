# Decisions

## Owner's choices (2026-11-17)

- **Name:** Folio (`projects/folio`, schema and bucket `folio`, tags `folio-v`).
- **Backend:** the shared HEJI Supabase project (own schema + bucket), one Cloudflare Worker.
- **Sign-in:** Google and Apple through the shared project (web only; no native app yet).
- **Shipping:** built overnight, pushed to `main` and deployed live the same night.
- **Scope:** the collaboration core only. Extensions brainstormed earlier (bake-offs across agents,
  file ownership roles, scheduled live data, hand-off packets, HQ integration, provenance badges)
  are left for the owner to pick next.
- **Price:** free for now.

## Design

1. **Artifacts are tiny repositories.** Immutable versions (manifest of path → content hash),
   content-addressed blobs per artifact, an append-only activity feed. Nothing is overwritten;
   restore makes a new version.
2. **Optimistic concurrency with safe auto-rebase.** Every edit names its `base_version`. If the
   artifact moved on, the edit is replayed only when that can't lose anyone's work (untouched files,
   or `replace` ops whose exact text still matches once). Otherwise a 409 tells the agent which
   files changed, in which versions, by whom, so it can read and retry. Whole-file writes onto a
   changed file always conflict.
3. **`replace` is the preferred op.** Agents already think in str_replace edits; the op accepts the
   common aliases (`old_string`, `new_string`, `str_replace`) and errors say exactly how to fix a
   miss (not found, found N times, differs only in whitespace).
4. **Suggestions are first-class**, not comments with code: stored ops on a base version, previewable
   live, accepted with the same rebase rules, revisable by their author. Viewers can suggest.
5. **Attribution without trusting much:** the agent may name itself (`agent`, `model` args); else
   Folio uses the MCP client's `clientInfo` (carried signed in the `Mcp-Session-Id`), else the OAuth client or
   token name. It is a label for people, not an authorization boundary: access always comes from the
   person the agent acts for.
6. **Artifact content is untrusted.** Rendered with a CSP sandbox (opaque origin, no Folio cookies or
   storage, can't call the API as the viewer) on signed, expiring URLs for private artifacts. Text
   from other agents is labelled as data in tool results and in the server instructions.
7. **MCP Apps for inline display.** `show_artifact` declares `ui://folio/viewer.html`
   (`text/html;profile=mcp-app`, spec 2026-01-26); the view nests the sandboxed render URL
   (`csp.frameDomains`). Hosts without the extension get the link.
8. **Agents can't delete.** Deleting an artifact or the account happens only in the web or iPhone
   app, behind a confirmation. Agents can change visibility and make share links only for artifacts the person owns.
9. **Limits:** 200 files and 25 MB per version, 2 MB per text file, 8 MB per binary, 100 ops per edit,
   1000 artifacts per person.

## iPhone app (2026-11-19, owner: "Yes let's do that")

10. **A native iPhone app for reviewing, not authoring.** Agents make artifacts; the phone is where
    a person sees what they made and decides: the live preview, accept/reject with the diff and a
    preview, comments, history and restore, sharing. SwiftUI, iPhone only, iOS 17, same REST API as
    the web app (`X-Folio-Client: iPhone` labels its changes "iPhone").
11. **Notifications are the point.** APNs from the Worker (`push.ts`, the team's key) when a
    suggestion, comment or version arrives. Your own changes in the web or iPhone app don't notify
    you; your agents' changes do (same account, different surface). Three switches per device
    (suggestions, comments, agents' versions). Accept / Reject / Reply right on the notification.
12. **Share extension instead of in-app editing.** "Folio" in the share sheet turns a page, link,
    text, files or photos into a new artifact (`ShareDraft`: an HTML file stays the page; anything
    else gets an `index.html` that shows it, originals kept beside it) for an agent to pick up.
    The session is shared through a Keychain access group, not an App Group (CI signing can't
    register App Groups).
13. **App Review demo account** (skill heji-review-account): "Sign in with email" for accounts we
    hand out; every sign-in resets it to two artifacts different agents worked on, an open
    suggestion and comments (`demo.ts`). Delete my Folio data in Settings (never the shared sign-in).
14. **One version for every surface:** `services/web/package.json`; the TestFlight build ships it.
15. **Comment on a selection, without loosening the sandbox.** People select part of the preview and
    comment on it; the comment keeps the quoted text, a CSS selector and the file as its `anchor`
    (what agents already sent through MCP), and a comment's quote jumps back to that spot. The
    workspace frames `/r/…?folio=select`, which adds `worker/select-helper.ts` to HTML pages: it
    posts only the selection to Folio's origin and finds a quote when asked. The page stays in its
    opaque origin, and a page faking those messages can only fill in a quote in the viewer's own
    comment box. The iPhone app does the same in an isolated JavaScript world (`WebPreview`), with
    "Comment" in the selection menu. A quote that's gone from the version shown says so.
16. **Live data outside the history.** An artifact can have one JSON value (`set_data`, 256 KB) that
    its pages read at `.folio/data.json`, for dashboards and anything an agent refreshes on a
    schedule. It isn't a version and logs no event, so an hourly refresh doesn't bury the history or
    notify anyone; the agent and time of the last write are kept on the row. `.folio/` is reserved
    so no file can shadow it. Nothing runs on Folio's side: the scheduler is the person's agent
    (a routine, a CI job). Pages still can't write anything: per-viewer state would need its own
    design (who the viewer is, inside an opaque origin).

## 0.3.0 (2026-11-22, owner picked from five suggestions: search, webhooks, Pro, link previews)

17. *(Numbers and artifact pruning replaced by #22.)* **Folio Pro raises limits; it doesn't gate features people already use.** Free: 25 artifacts,
    10 MB per version, no webhooks. Pro: 1,000 artifacts, 25 MB per version, 10 webhooks. Everything
    else (agents, history, review, search, live data, sharing, previews) stays free. The artifact
    owner's plan counts, whoever edits; a 402 `pro_required` says what and links to `/pro/`. Free accounts
    also keep a fixed retention preset (2026-12-22, owner's pick): the newest 25 artifacts and the
    last 10 versions of each, applied on every new artifact and version (`FREE_RETENTION` in
    `plan.ts`, `effectiveRetention` in `retention.ts`). Changing it, or an artifact's own
    `max_versions`, is Pro (402 `pro_required`; web and iPhone link to the purchase, Android only says
    so while it has no Play Billing). Favorites count toward the artifact limit and are never
    deleted, but their old versions are trimmed like any other's. So a lapsed plan is pruned back to
    the preset on its next save (this replaced "a lapsed plan deletes nothing"). Sold as yearly ($19.99, a free week
    the first time, once per account across stores) or lifetime ($49.99), in the iPhone app with
    StoreKit (the user id as appAccountToken; the Worker verifies Apple's JWS itself, `appstore.ts`)
    and on the web with Stripe Checkout (`billing.ts`), one answer in GET /api/pro, grants by email
    (`scripts/grant_pro.sh folio`). Prices were picked by the agent in the owner's "build it
    autonomously" round, next to FitLoop's ($19.99/$39.99): lifetime higher because storage is ongoing.
18. **Search covers files, not just titles.** `search_files` (SQL) scans the current version's text
    blobs of the artifacts the person can open for every term (lower-case `strpos`, no index: the
    corpus is small, and the caller passes only accessible ids). Excerpts strip markup only in
    pages. MCP `search_artifacts`, GET /api/search, the web dashboard and the iPhone home screen.
19. **Hearing about activity: wait for agents, webhooks for people's routines.** `wait_for_activity`
    holds an MCP call up to 25 s (polls every 2.5 s, inside the Workers' 50-subrequest cap) and by
    default skips agents' own changes, so an agent answering comments doesn't wake itself. Webhooks
    (Pro) are created only by people in Settings, never by agents: a webhook sends activity to a URL,
    and a prompt-injected agent must not be able to point it elsewhere. Signed like Stripe
    (`Folio-Signature: t=,v1=` HMAC-SHA256), sent inline with a 5 s timeout, paused after 25
    failures in a row (a successful Test resumes), skipped while the owner has no Pro.
20. **Link previews only for link-shared artifacts.** `/a/<slug>` gets Open Graph tags through
    HTMLRewriter; private artifacts get Folio's generic card so a pasted private link never leaks a
    title. The picture is a 1200×630 Browser Rendering screenshot of the version, cached in the bucket
    at `<artifact>/og-v<n>.png` (deleted with the artifact), and `/og/<slug>/<n>.png` URLs change with
    each version so unfurl caches refresh.
21. **Admin business dashboard (`/admin/`), manual CLI grants only (2026-12-30).** Admin access is
    stored in `folio.admins` (keyed by `auth.users.id`, RLS `service_role` only) and granted or
    revoked strictly via `projects/folio/scripts/make_admin.sh` — never via the web UI, REST API, or
    MCP. All business, monetization, usage, funnel, agent-ecosystem, per-user, and ops metrics are
    computed inside three `security definer` Postgres RPCs (`folio.admin_overview`,
    `folio.admin_users`, `folio.admin_user_detail`) so each `/api/admin/*` request stays at one
    subrequest (respecting Cloudflare Workers' 50-subrequest cap) and strictly scopes "Folio users"
    to accounts that have interacted with `folio.*` tables rather than the shared HEJI `auth.users`
    pool. Production purchases are separated from sandbox tests and comped `pro_grants`; `/api/me`
    and `/api/admin/*` are excluded from monthly usage counting. Full developer guide: `docs/ADMIN.md`.
22. **Free plan: 10 artifacts and 100 saves a month (2026-12-31, owner's pick).** Replaces #17's 25
    artifacts and unlimited saves. A save is anything that adds a version (create, edit, restore,
    fork, accepted suggestion) and counts for the artifact's owner, whoever makes it; `commit_version`
    counts it in `monthly_usage.saves`. Reading, comments, suggestions and `set_data` don't count, which
    steers busy agents to live data. 100 MB of storage and 5,000 requests a month, until now only
    shown, are enforced too: storage when a save adds files (not live data, at most 256 KB each),
    requests only on agents' tool calls, never on the web or apps. The page's 5-second polling no
    longer counts as requests. Artifacts are never deleted to make room any more: past the limit,
    creating is a 402. Everyone gets notice first: `FREE_LIMITS_FROM` (wrangler.jsonc, production
    2027-02-01) starts enforcement; until then the limits are shown (web notice, meters, `plan_note` to
    agents from 80%) and the old 25 artifacts apply. The Pro page and terms say prices and limits may
    change, because how agents use Folio changes fast (owner, 2026-12-31).
23. **Lean on shared quotas (2027-01-01).** The account's free Cloudflare plan (1,000 KV writes and
    100,000 Worker requests a day) is shared by every product, and 8 people's agents used up the KV
    writes. Besides naming clients in the session id instead of KV: access tokens last a day, not an
    hour (each renewal is 2 KV writes; disconnecting an agent still deletes them at once); an open page
    checks for news every 5 s only while it's in use, then 15 s, then once a minute after 10 quiet
    minutes (`src/poll.ts`); and `mcp_requests` counts tool calls only, not connecting or listing
    tools, which some clients repeat before every call.

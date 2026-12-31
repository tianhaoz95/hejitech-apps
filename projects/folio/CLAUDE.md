# Folio

Artifacts every AI agent can share. An artifact is a small website (one or more files) kept with
its full history; any MCP client the person connects (Claude Code, Claude, Gemini CLI, ChatGPT,
Codex, Cursor, …) can create, read, edit, suggest changes to, comment on and review the same
artifacts, and every change is attributed to the agent that made it. Web, MCP and an iPhone app; free, with Folio Pro for higher limits and webhooks.
Live at https://folio.hejitech.workers.dev.

## Layout

- `packages/core/` (`@folio/core`): the model shared by Worker and web: file paths, content types
  and limits (`files.ts`), edit ops `write | replace | delete | rename` with agent-friendly errors
  (`ops.ts`), Myers line diff + unified rendering (`diff.ts`), a stored zip writer (`zip.ts`),
  roles, slugs, artifact references and agent labels (`model.ts`). Vitest in `test/`.
- `services/web/` (`@folio/web`): one Cloudflare Worker.
  - `src/worker/service.ts`: every read and write (roles, optimistic versions with rebase,
    suggestions, comments, events, sharing, fork, deletion). API and MCP both call it.
  - `src/worker/mcp.ts`: Streamable HTTP MCP at `/mcp` (25 tools, `show_artifact` carries the MCP
    Apps UI `ui://folio/viewer.html` from `viewer-app.ts`); `api.ts`: REST for the web app;
    `render.ts`: `/r/<slug>/<version|s<n>>/<key>/<path>` serves artifact files sandboxed;
    `index.ts`: OAuth 2.1 (`@cloudflare/workers-oauth-provider`), `fol_` tokens, routing.
  - Pages (Vite multi-page, partials in `src/partials/`): `/` landing, `/app/` dashboard,
    `/a/<slug>` workspace (`artifact.ts`; the Worker serves `a/index.html` for every `/a/…`),
    `/connect/`, `/settings/`, `/admin/` (admin-only business & usage dashboard, `src/admin.ts`),
    `/login/`, `/oauth/consent/`, `/invite/#fiv_…`, privacy, terms, help.
    `push.ts`: APNs notifications for events (from `logEvent` via `setNotifier`); `review.ts` +
    `demo.ts`: App Review's demo sign-in, reset to demo artifacts on every sign-in.
    Folio Pro: `pro-config.ts`, `billing.ts` (Stripe, `proStatus`), `appstore.ts` (Apple's JWS),
    `plan.ts` (free vs Pro limits, enforced in service.ts); `webhooks.ts` (people's signed webhooks,
    also from `setNotifier`); `og.ts` (link previews: OG tags on `/a/`, `/og/<slug>/<n>.png` via
    Browser Rendering); `admin.ts` (admin auth guard & `/api/admin/*` business analytics); `/pro/` page (`src/pro.ts`). Vitest in `services/web/test/`.
- `apps/ios/` (XcodeGen `project.yml`; `Folio.xcodeproj` is generated and ignored): the iPhone app.
  - `FolioKit/` (Swift package, `swift test`): Supabase sign-in without the SDK (`Auth.swift`, a
    backend file), the session in the Keychain group shared with the extension (`SessionVault`),
    the REST client (`FolioAPI`, sends `X-Folio-Client: iPhone`), models, and `ShareDraft` (shared
    items → an artifact's files).
  - `App/Sources`: `AppModel` (state, sign-in, links, notification actions), `PushRelay` (APNs,
    the Accept/Reject/Reply categories), `Views/` (home, artifact with Preview/Review/Comments/
    History, suggestion with diff + preview, version, sharing, activity, settings, connect).
  - `ShareExtension/`: "Folio" in the share sheet → a new artifact.
  - `Watch/` + `WatchShared/`: watchOS companion app (`com.hejitech.folio.watchkitapp`), synced with
    the iPhone's session via `WatchConnectivity`. Three core screens (Artifacts List → horizontal
    2-page pager: Full Artifact View ⇄ Comments using watchOS system input) plus a Settings tab for
    persisting Reader Mode (`ArtifactReader` in `FolioKit`) vs Full Page (`GET /api/artifacts/:slug/snapshot`).
- `apps/android/` (Gradle 8.11 + Kotlin + Jetpack Compose, JDK 17): Android phone + Wear OS apps (`com.hejitech.folio`).
  - `core/`: Kotlin `@Serializable` models, `FolioApiClient` (`X-Folio-Client: Android` / `Wear OS`, Supabase PKCE + review sign-in), `BackendConfig` (in `backend.env`), `HomeSections`, `ArtifactReader`, and `WatchSyncPayload` (`./gradlew :core:test`).
  - `app/`: Material 3 phone app (Bauhaus theme, Keystore AES-GCM `SessionStore`, Chrome Custom Tabs Google sign-in, Home with stats/search/tags/favorites, Artifact Preview WebView / Review diffs / Comments / History / Sharing, Activity, Settings with usage & retention, `ACTION_SEND` Share into Folio, Wearable Data Layer bridge).
  - `wear/`: Wear Compose companion app (`minSdk 30`, synced session via Wearable Data Layer): Artifacts List → 2-page `HorizontalPager` (Reader Mode or Full Page snapshot ⇄ Comments with `RemoteInput`), plus Settings (Reader Mode vs Full Page, monthly usage, phone sync).
  - Google Play: app "Folio: Agent Artifacts" (`com.hejitech.folio`, Play app ID 4974712200658491770), internal testing
    (phone `internal`, watch `wear:internal`, testers "HEJI owner"), shipped by `folio-play-internal.yml` on each `folio-v` release.
    Upload key in `~/Credentials/folio/` and the `FOLIO_ANDROID_*` secrets; versionName is `services/web/package.json`'s. Skill: `heji-google-play`.
- Database: `supabase/schemas/folio/schema.sql` (schema + bucket `folio`), `billing.sql` (Folio Pro),
  `admin.sql` (`folio.admins` + admin analytics RPCs), seed
  `supabase/seeds/folio.sql` (folio-dev@example.com / `folio-dev`, token `fol_dev_local_token`,
  artifact `seedpage2`).
- `scripts/make_admin.sh`: manual CLI to grant, revoke, or list Folio admins (`--local` for local stack; see `docs/ADMIN.md`).
- `scripts/test-api.mjs`: end-to-end test (two agents, conflicts, suggestions, sharing, render
  security, OAuth). `scripts/browser-check.mjs`: headless Chromium run of the web app with
  screenshots (`SCHEME=dark` for dark mode).

## Commands

```sh
npm run typecheck:folio
npm run test:folio
WEB_ALLOW_LOCAL=1 npm run build:folio
# local stack (repo root: supabase start), then:
echo "SUPABASE_SERVICE_ROLE_KEY=$(supabase status -o json | jq -r .SERVICE_ROLE_KEY)" > projects/folio/services/web/.dev.vars
npm run dev:worker -w @folio/web                # 127.0.0.1:8801, email sign-in for the seed account
node projects/folio/scripts/test-api.mjs
node projects/folio/scripts/browser-check.mjs <slug> <out-dir>
projects/folio/scripts/dev-env.sh               # .dev.vars: local service key + throwaway APNs key
projects/folio/scripts/make_admin.sh <email> [--local] [--revoke] | --list   # grant/revoke/list admins
# iPhone app
(cd projects/folio/apps/ios/FolioKit && swift test)
(cd projects/folio/apps/ios && xcodegen generate)   # then build scheme App; Debug launch args:
#   -local [mac-ip]   the local stack (simulator: 127.0.0.1)    -reviewSignIn   demo account
```

Local demo account: `review@example.com` / `folio-review-dev` (Sign in with email; every sign-in
resets it to the demo artifacts). Locally the Worker sends pushes to `test-api.mjs`'s fake APNs on
127.0.0.1:8851, never to Apple.

## How it works (decided; see docs/decisions.md)

- **Versions are immutable manifests** (`path → {hash, size, type}`); contents are stored once per
  artifact and hash (`folio.blobs.text`, binaries in Storage at `<artifact>/<hash>`).
  `folio.commit_version` is the only writer: it checks `head == base` under a row lock.
- **Edits carry `base_version`.** If the head moved, ops are replayed on the head when no touched
  file changed in between, or the only ops on changed files are `replace`s that still match once;
  otherwise 409 `stale` with the newer versions and conflicting paths. Never silently overwrite.
- **Suggestions** are stored ops against a base; accept = the same rebase rules. Previews render
  live at `/r/<slug>/s<n>/…` without committing.
- **Attribution**: the agent's declared `agent` arg, else the MCP `clientInfo` carried signed
  inside the `Mcp-Session-Id` (`mcp-session.ts`; never a KV write per connection: the account shares
  1,000 a day), else the OAuth client name or token name. Web changes: "Web".
- **Rendering is untrusted content.** Every `/r/` response has `Content-Security-Policy: sandbox …`
  without `allow-same-origin`, so artifact scripts run in an opaque origin even when opened directly
  and can't read Folio's session. Private artifacts need an HMAC key (12 h, hour-aligned) in the
  URL; `link` artifacts use key `p`. Relative links between files work; absolute `/x` don't.
- **Prompt injection**: tool results that contain other agents' text carry a `note` that it is
  data; server `instructions` say the same. Keep that wording when adding tools.
- **Comments on a selection** (decisions #15): the workspace's frame loads `?folio=select`, which
  adds `select-helper.ts` to HTML; the iPhone preview runs the same logic in `WKContentWorld.defaultClient`
  (`PreviewScript` in `WebPreview.swift`). Keep the two in step. `browser-check.mjs` covers the web flow.
- **Live data** (decisions #16): `set_data`/`get_data` keep one JSON value per artifact in
  `folio.artifact_data`, outside the history (no version, no event, no notification). Pages read it at
  `.folio/data.json` (render.ts, same key rules, `no-store`); `.folio/` is reserved in `normalizePath`.
  Forks copy it; the export zip includes it. 256 KB.
- **Pro** (decisions #17, #22): limits, not features. Free 10 artifacts / 100 saves a month / 10 MB per version / no
  webhooks; Pro 1,000 / 25 MB / 10. The owner's plan counts; 402 `pro_required` links to `/pro/`.
  `scripts/grant_pro.sh folio <email>` gives it free. Search (#18), `wait_for_activity` and
  webhooks (#19, people only, never agents), link previews (#20, link artifacts only).
  Free limits start at `FREE_LIMITS_FROM` (wrangler.jsonc; production 2027-02-01, until then 25 artifacts
  and only shown). `commit_version` counts saves; `ownerRoom` (service.ts) and `checkRequests` (mcp.ts) refuse.
- Roles: owner (everything), editor (edit, review), viewer (read, comment, suggest). `link`
  visibility makes anyone a viewer (signed-out visitors read only). Agents can't delete artifacts.
- **Admin dashboard** (decisions #21, full guide in `docs/ADMIN.md`): `/admin/` shows business,
  monetization, usage, agent-ecosystem, per-user, and operational metrics. Access is controlled
  exclusively by `folio.admins` (granted manually via `scripts/make_admin.sh`, never via UI/API/MCP).
  Aggregations run inside `service_role` Postgres RPCs (`supabase/schemas/folio/admin.sql`) scoped to
  users who touched `folio.*` (never all of shared `auth.users`), staying within Workers' 50-subrequest
  limit. `/api/me` returns `is_admin` to toggle the header link, and `/api/me` + `/api/admin/*` are
  excluded from `recordUsage`.

## Pitfalls

- Simulator builds need signing (`CODE_SIGN_IDENTITY=-`, the default): with `CODE_SIGNING_ALLOWED=NO`
  the app has no Keychain at all and forgets the session on every launch.
- No App Group: the app and the Share extension share the session through the Keychain access
  group `$(AppIdentifierPrefix)com.hejitech.folio.shared` (CI can't register App Groups).
- Notifications are sent inline from `logEvent` (awaited, 5 s timeout, never throws). Changes made
  with `via: web` (web and iPhone app) don't notify their author; agents' (`via: mcp`) do.

- The app's built-in browser pane blocks the sandboxed frame's subresources
  (`ERR_BLOCKED_BY_CLIENT`); real Chromium renders fine. Check the UI with `browser-check.mjs`.
- The `/a/…` rewrite strips conditional headers: a 304 from ASSETS rewritten to 200 was a blank page.
- Upsert rows to `blobs` with uniform keys: PostgREST nulls missing columns (`in_storage` is not null).
- Slugs use `23456789abcdefghijkmnpqrstuvwxyz` (no 0/1/l/o): seed or test slugs outside it don't resolve.
- Don't import from `src/worker/*` in browser files (`src/*.ts`): `tsconfig.json` excludes `src/worker` (Worker globals like `KVNamespace`/`Fetcher` fail browser `tsc`). Keep browser API response types local (e.g. `src/admin.ts`, `src/settings.ts`).

## Releasing

`scripts/cut_release.sh folio` bumps `services/web/package.json` (also the MCP `serverInfo.version`)
and tags `folio-v<version>`; the Worker deploys on push (Workers Builds) and the release runs
`folio-testflight.yml`: the iPhone app ships the same version (`scripts/release_testflight.sh`
passes it as MARKETING_VERSION). It refuses until `WhatsNewView.swift` describes the version.

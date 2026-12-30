# Folio Admin Dashboard

The admin dashboard at `/admin/` gives the product owner a single view of Folio as a business:
user growth and stickiness (DAU/WAU/MAU), Folio Pro monetization and conversion, API vs MCP usage,
storage footprint, agent ecosystem mix, upgrade pressure (free accounts nearing limits), per-user
drill-downs, and operational health (failing webhooks, billing webhook events, Pro grants).

## Access control & security model

- **Source of truth:** `folio.admins` (`user_id uuid primary key references auth.users(id) on delete cascade`).
  Row-level security is enabled with **no** `anon` or `authenticated` policies; only `service_role`
  (the Worker and the CLI) can read or write it.
- **Manual CLI only:** Admin privileges can **only** be granted or revoked via
  `projects/folio/scripts/make_admin.sh`. Never add a web UI, REST endpoint, or MCP tool that
  mutates `folio.admins`.
- **Server-side enforcement:** Every `/api/admin/*` route in `services/web/src/worker/api.ts` calls
  `requireAdmin(db, user)` (`src/worker/admin.ts`), which requires a valid Supabase user JWT
  (`supabaseUser()`, rejecting `fol_` agent tokens and OAuth MCP tokens) and checks `folio.admins`.
  Unauthenticated requests receive `401`; non-admin signed-in users receive `403`.
- **Header visibility:** `GET /api/me` returns `{ id, email, is_admin }`. `src/main.ts` toggles the
  `<a href="/admin/" data-admin hidden>Admin</a>` link in `src/partials/header.html` only when
  `is_admin === true`.
- **Usage counter isolation:** `api.ts` skips `recordUsage()` for `/api/me` and `/api/admin/*`, so
  nav checks and admin browsing never inflate monthly usage stats or consume any user's quota.
- **Privacy & secret hygiene:** Admin RPCs return metadata and aggregate counts only — never
  `access_tokens.token_hash`, `webhooks.secret`, `push_devices.apns_token`, or raw artifact file
  contents (`folio.blobs.text`).
- **No MCP exposure:** `src/worker/mcp.ts` exposes zero admin tools.

## Managing admins via CLI

The person must have signed in to Folio (or any HEJI app, since `auth.users` is shared) at least
once so their `auth.users` row exists.

```sh
# Production (uses SUPABASE_SECRET_KEY from env, or ~/Credentials/waypack.env while BACKEND=shared,
# or ~/Credentials/folio.env after graduation)
projects/folio/scripts/make_admin.sh owner@example.com --note "owner"
projects/folio/scripts/make_admin.sh --list
projects/folio/scripts/make_admin.sh owner@example.com --revoke

# Local Supabase stack (`supabase start`)
projects/folio/scripts/make_admin.sh folio-dev@example.com --note "local dev" --local
projects/folio/scripts/make_admin.sh --list --local
projects/folio/scripts/make_admin.sh folio-dev@example.com --revoke --local
```

You can also pass a Supabase user UUID instead of an email address.

## Architecture & file map

| Layer | File | Responsibility |
| --- | --- | --- |
| Declarative schema & RPCs | `supabase/schemas/folio/admin.sql` | `folio.admins` table plus three `security definer` Postgres RPCs (`service_role` only): `folio.admin_overview(p_days)`, `folio.admin_users(p_limit)`, and `folio.admin_user_detail(p_user)`. |
| Migration | `supabase/migrations/20261230194558_folio_admin_dashboard.sql` | Generated via `scripts/db_migration.sh folio admin_dashboard`. |
| Manual CLI | `projects/folio/scripts/make_admin.sh` | Grants, revokes, and lists rows in `folio.admins` for production or `--local`. |
| Worker service | `projects/folio/services/web/src/worker/admin.ts` | `isAdmin`, `requireAdmin`, `getAdminOverview`, `getAdminUsers`, `getAdminUserDetail`, plus pure enrichment helpers (`enrichOverview`, `enrichUsers`). |
| Worker routing | `projects/folio/services/web/src/worker/api.ts` | Adds `is_admin` to `GET /api/me`; mounts `GET /api/admin/overview`, `GET /api/admin/users`, and `GET /api/admin/users/:id`. |
| Web page | `projects/folio/services/web/admin/index.html` & `src/admin.ts` | KPI cards, inline SVG charts (daily trends & 6-month MCP/API requests), activation funnel, monetization table, agent ecosystem, searchable/filterable/sortable user table with CSV export and user detail modal, operational alerts. |
| Navigation & build | `src/partials/header.html`, `src/main.ts`, `vite.config.ts`, `src/style.css` | Admin-only nav link, Vite multi-page entry (`admin`), `.admin-*` styles. |
| Tests | `services/web/test/admin.test.ts`, `scripts/test-api.mjs` | Unit tests for auth guards & KPI/utilization math; integration test for 401/403/200 and RPC responses. |

## Important design constraints (for future agents)

1. **Shared `auth.users` scoping:** `auth.users` is shared by every HEJI product. The SQL RPCs
   explicitly define "Folio users" via the `folio_touches` CTE (the union of user IDs appearing in
   `folio.*` tables) and join `auth.users` only to read `email`, `provider`, `created_at`, and
   `last_sign_in_at`. Never count `select count(*) from auth.users` directly — that would include
   users of other HEJI apps who have never touched Folio.
2. **Cloudflare Workers 50-subrequest limit:** Never loop over users calling
   `db.auth.admin.getUserById()` inside the Worker. Always keep cross-user aggregations and
   `auth.users` email joins inside `security definer` SQL RPCs in `supabase/schemas/folio/admin.sql`
   so each `/api/admin/*` request uses a single Supabase RPC subrequest.
3. **Production vs sandbox purchases:** Monetization KPIs count active `environment = 'production'`
   purchases separately from `sandbox` test purchases so TestFlight/Stripe test runs never inflate
   paid user or revenue counts. Comped `folio.pro_grants` are also tracked separately from paying
   Pro users.
4. **Separate browser & worker TypeScript configs:** `services/web/tsconfig.json` excludes
   `src/worker` (which uses Cloudflare Worker globals like `KVNamespace` and `Fetcher`). Do **not**
   import types or values from `./worker/*` in `src/admin.ts`; keep the frontend response interfaces
   defined in `src/admin.ts` (same pattern as `src/settings.ts`).
5. **SQL isolation rules:** Any new table, index, view, or function in `supabase/schemas/folio/admin.sql`
   must be schema-qualified as `folio.*`, must not touch `public` or other projects' schemas, and
   must not add triggers or DDL to `auth`. Always verify with `node scripts/check_supabase.mjs` and
   `node scripts/check_isolation.mjs`.

## How to add a new metric or section

1. **Database:** Edit `supabase/schemas/folio/admin.sql` to add the field to `folio.admin_overview`,
   `folio.admin_users`, or `folio.admin_user_detail`.
2. **Migration:** Generate a scoped migration (with Docker running):
   ```sh
   scripts/db_migration.sh folio <describe_change>
   ```
   Review the generated file in `supabase/migrations/`, then verify locally with `supabase db reset`.
3. **Worker:** Update the TypeScript interfaces and enrichment logic in
   `projects/folio/services/web/src/worker/admin.ts` and add unit test coverage in
   `projects/folio/services/web/test/admin.test.ts`.
4. **Web UI:** Update the matching client interfaces and renderer in
   `projects/folio/services/web/src/admin.ts` (and styles in `src/style.css` if needed). Keep charts
   as lightweight inline SVG using Folio's CSS theme tokens so light and dark modes work out of the
   box without adding chart dependencies.
5. **Verify:**
   ```sh
   npm run typecheck:folio
   npm run test:folio
   WEB_ALLOW_LOCAL=1 npm run build:folio
   node scripts/check_supabase.mjs
   node scripts/check_isolation.mjs
   ```
6. **Deploy order:** Push the Supabase migration (`supabase db push`) **before** deploying Worker
   changes that depend on new RPC signatures or JSON fields.

## First-time production rollout

```sh
# 1. Apply the migration to the shared Supabase project
supabase db push --dry-run
supabase db push

# 2. Deploy the Worker (or push to main for Workers Builds)

# 3. Grant yourself admin access (must have signed in to Folio / HEJI at least once)
projects/folio/scripts/make_admin.sh <your-email> --note "owner"
```

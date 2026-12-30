# FitLoop Admin Dashboard

FitLoop ships a built-in business and product operations dashboard at **`/admin/`** (live: `https://fitloop.hejitech.workers.dev/admin/`), visible only to signed-in users whose `auth.users.id` is listed in `fitloop.admins`.

## Security & Authorization Invariants

1. **CLI-only admin grants.** Admin privileges live in `fitloop.admins` (`supabase/schemas/fitloop/admin.sql`) and may **only** be granted or revoked via `projects/fitloop/scripts/make_admin.sh` using the Supabase `service_role` key. Never add a web UI action, REST endpoint, or MCP tool to modify `fitloop.admins`.
2. **Session-only access.** `requireAdmin()` in `services/web/src/worker/admin.ts` requires `who.via === "session"` (a Supabase Auth JWT) and rejects paired glasses (`fld_*`) tokens with `401`. Agent (`fla_*`) tokens are already rejected by `supabaseUser()`.
3. **Bypasses the Pro 402 gate.** `/api/admin/*` routes are handled before the web/glasses Pro `402` check in `src/worker/api.ts`, so an admin can always open `/admin/` without needing a Pro subscription or grant.
4. **Database-level isolation.** `fitloop.admins` has RLS enabled with zero `anon`/`authenticated` policies or grants. All three analytics RPCs (`fitloop.admin_overview`, `fitloop.admin_users`, `fitloop.admin_user_detail`) are `SECURITY DEFINER` with `SET search_path = fitloop, pg_catalog`, revoked from `PUBLIC`/`anon`/`authenticated`, and granted `EXECUTE` only to `service_role`.
5. **Scoped strictly to FitLoop users.** Because `auth.users` is shared across HEJI projects, every metric scopes to users who have touched at least one `fitloop.*` table (`touches` CTE) and never reports users from other projects.
6. **No secrets exposed.** Never return `device_tokens.token_hash`, `access_tokens.token_hash`, or `pairing_codes.code_hash` from any admin RPC or endpoint. All `/api/admin/*` responses carry `Cache-Control: no-store`.

## Granting, Revoking, and Listing Admins

The user must have signed in to FitLoop (or another HEJI app on the shared auth project) at least once so they exist in `auth.users`.

```sh
# Production (reads SUPABASE_SECRET_KEY from env or ~/Credentials/waypack.env while BACKEND=shared)
projects/fitloop/scripts/make_admin.sh you@example.com --note "owner"
projects/fitloop/scripts/make_admin.sh --list
projects/fitloop/scripts/make_admin.sh you@example.com --revoke

# Local Supabase stack (`supabase start`)
projects/fitloop/scripts/make_admin.sh athlete@example.com --note "local dev" --local
projects/fitloop/scripts/make_admin.sh --list --local
```

When an admin is signed in, `src/main.ts` calls `GET /api/admin/me` and reveals the **Admin** link in the header (`src/partials/header.html`). Non-admins never see the link and receive `403` on `/api/admin/*`.

## Architecture & File Map

| Layer | Files |
|---|---|
| **Schema & RPCs** | `supabase/schemas/fitloop/admin.sql` (declarative source), `supabase/migrations/*_fitloop_admin_dashboard.sql` |
| **Manual CLI** | `projects/fitloop/scripts/make_admin.sh` (sources `projects/fitloop/backend.env`) |
| **Worker backend** | `projects/fitloop/services/web/src/worker/admin.ts` (`isAdmin`, `requireAdmin`, `enrichOverview`, `getAdminOverview`, `getAdminUsers`, `getAdminUserDetail`), wired in `projects/fitloop/services/web/src/worker/api.ts` |
| **Web UI** | `projects/fitloop/services/web/admin/index.html`, `projects/fitloop/services/web/src/admin.ts`, `src/partials/header.html`, `src/main.ts`, `src/style.css`, `vite.config.ts` |
| **Tests** | `projects/fitloop/services/web/test/admin.test.ts` |

### Endpoints

| Route | Auth | Description |
|---|---|---|
| `GET /admin/` | Public HTML shell (data gated by API) | Admin dashboard UI |
| `GET /api/admin/me` | Signed-in user | Returns `{ is_admin: boolean }` for header link visibility (`false` for device tokens) |
| `GET /api/admin/overview?days=30` | Admin session (`7..365`) | KPIs, multi-store monetization (Stripe, App Store, Play, grants), derived ARR/MRR/lifetime, activation funnel, check-in surface/kind/status breakdowns, feedback response rate, vitals/photos/glasses/tokens, daily series, recent billing events |
| `GET /api/admin/users?limit=500` | Admin session (`1..2000`) | FitLoop user directory with effective plan, plan versions, 30d check-ins, open feedback, vitals, glasses, agent tokens, and last activity |
| `GET /api/admin/users/:id` | Admin session (UUID) | Single-user drill-down (multi-store purchases, plan history, paired glasses labels, agent token names, recent billing events) |

## Pricing & Metric Conventions

- **US list prices (`LIST_PRICES_USD` in `src/worker/admin.ts`):** `$19.99/yr` annual, `$39.99` lifetime (matching `docs/DEPLOY.md` §4). Keep `LIST_PRICES_USD` synchronized if store pricing changes.
- **Revenue estimates exclude sandbox, revoked, and CLI grant rows:** `est_arr_usd` and `est_lifetime_gross_usd` sum active `environment = 'production'` rows across `stripe`, `app_store`, and `play`. `pro_users` counts all active Pro users (paid + grants), while `paying_users` counts only production store buyers.

## How to Extend Safely

1. **Adding a metric:** Edit `supabase/schemas/fitloop/admin.sql`, run `scripts/db_migration.sh fitloop <what>`, update `AdminOverviewRaw` / `enrichOverview()` in `services/web/src/worker/admin.ts`, update `services/web/src/admin.ts`, and add a test case in `services/web/test/admin.test.ts`.
2. **Keeping mobile clean:** Every table must stay inside `.admin-table-wrap` (`overflow-x: auto`), cards keep `min-width: 0; overflow: hidden`, and the Users table stacks into 2-column cards below `700px` using `data-label` on each `<td>`.
3. **Verification before pushing:**
   ```sh
   npm run typecheck:fitloop && npm test -w @fitloop/web && npm run build -w @fitloop/web
   node scripts/check_supabase.mjs && node scripts/check_isolation.mjs
   scripts/graduation_check.sh fitloop
   ```

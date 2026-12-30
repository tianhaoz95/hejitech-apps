# Waypack Admin Dashboard

Waypack ships a built-in business and operations dashboard at **`/admin`** (live: `https://waypack.hejitech.workers.dev/admin`), visible only to signed-in users whose `auth.users.id` is listed in `waypack.admins`.

## Security & Authorization Invariants

1. **CLI-only admin grants.** Admin privileges are stored in `waypack.admins` (`supabase/schemas/waypack/admin.sql`) and may **only** be added or removed via `projects/waypack/scripts/make_admin.sh` using the Supabase `service_role` key. Never add a web UI button, REST endpoint, or MCP tool to grant or revoke admin access.
2. **No API-token access.** `requireAdmin()` in `services/mcp/src/lib/admin.ts` explicitly rejects personal API tokens (`wpk_*`) with `401`, even if the token belongs to an admin user. Only a signed-in browser session cookie (`wp_session`) or Supabase access JWT may call `/api/admin/*`.
3. **Database-level isolation.** `waypack.admins` has RLS enabled with zero `anon`/`authenticated` policies or grants. All three analytics RPCs (`waypack.admin_overview`, `waypack.admin_users`, `waypack.admin_user_detail`) are `SECURITY DEFINER` with `SET search_path = waypack, pg_catalog`, revoked from `PUBLIC`, and granted `EXECUTE` only to `service_role`.
4. **Scoped strictly to Waypack users.** Because `auth.users` is shared across HEJI projects, every metric scopes to users who have touched at least one `waypack.*` table (`waypack_touches` CTE) and never reports users from other projects.
5. **No secrets or raw webhook payloads.** Never return `api_tokens.token_hash`, `trip_invites.code`, `trip_shares.token`, `trip_previews.token`, or raw `billing_events.payload` from any admin RPC or route.
6. **`Cache-Control: no-store`** on every `/api/admin/*` response.

## Granting, Revoking, and Listing Admins

The user must have signed in to Waypack (or another HEJI app on the shared auth project) at least once so they exist in `auth.users`.

```sh
# Production (reads SUPABASE_SECRET_KEY from env or ~/Credentials/waypack.env)
projects/waypack/scripts/make_admin.sh you@example.com --note "owner"
projects/waypack/scripts/make_admin.sh --list
projects/waypack/scripts/make_admin.sh you@example.com --revoke

# Local Supabase stack (`supabase start`)
projects/waypack/scripts/make_admin.sh dev@waypack.test --note "local dev" --local
projects/waypack/scripts/make_admin.sh --list --local
```

When an admin is signed in to `/account`, an **Admin** link appears in the top bar (driven by `is_admin` on `GET /api/me`). Non-admins never see the link and receive `403` on `/api/admin/*` (and an access-denied screen on `/admin`).

## Architecture & File Map

| Layer | Files |
|---|---|
| **Schema & RPCs** | `supabase/schemas/waypack/admin.sql` (declarative source), `supabase/migrations/*_waypack_admin_dashboard.sql` |
| **Manual CLI** | `projects/waypack/scripts/make_admin.sh` (sources `projects/waypack/backend.env`) |
| **Worker backend** | `projects/waypack/services/mcp/src/lib/admin.ts` (`isAdmin`, `requireAdmin`, `enrichOverview`, `getAdminOverview`, `getAdminUsers`, `getAdminUserDetail`), wired in `projects/waypack/services/mcp/src/api.ts` |
| **Web UI** | `projects/waypack/site/admin.html` (standalone scrapbook-themed page, mobile-first), nav link in `projects/waypack/site/account.html` |
| **Tests** | `projects/waypack/services/mcp/test/admin.test.ts` |

### Endpoints

| Route | Auth | Description |
|---|---|---|
| `GET /admin` | Public HTML shell (data gated by API) | Admin dashboard UI (`site/admin.html`); `/admin/` redirects to `/admin` |
| `GET /api/me` | Signed-in user | Includes `is_admin: boolean` (`false` for `wpk_` tokens) |
| `GET /api/admin/overview?days=30` | Admin cookie/JWT (`7..365`) | KPIs, monetization breakdown, derived ARR/MRR/lifetime estimates, activation funnel, daily activity series, gallery & open moderation queue, top templates, recent billing events |
| `GET /api/admin/users?limit=500` | Admin cookie/JWT (`1..2000`) | Waypack user directory with effective plan, trips, versions, storage bytes, shares, templates, active tokens, and last activity |
| `GET /api/admin/users/:id` | Admin cookie/JWT (UUID) | Single-user drill-down (plan sources, trips, gallery templates, App Store purchases, non-secret API token metadata, billing events) |

## Pricing & Metric Conventions

- **US list prices (`LIST_PRICES_USD` in `src/lib/admin.ts`):** `$14.99/yr` annual, `$39.99` lifetime (matching `docs/DEPLOY.md` §4 & §4a). Keep `LIST_PRICES_USD` synchronized if Stripe or App Store pricing changes.
- **Revenue estimates exclude sandbox, revoked, manual, and CLI grant rows:** `est_arr_usd` counts only active Stripe annual subscriptions (`source <> 'manual'`) and active App Store `environment = 'Production'` annual purchases. `pro_users` counts all active Pro users (including manual/CLI grants) while `paying_users` counts only Stripe + App Store production buyers.
- **Moderation queue alert:** Any open `waypack.template_reports` rows trigger a prominent banner at the top of `/admin` with the `moderation.mjs` command (24h review SLA).

## How to Extend Safely

1. **Adding a metric:** Edit `supabase/schemas/waypack/admin.sql`, generate a migration with `scripts/db_migration.sh waypack <what>`, update `AdminOverviewRaw` / `enrichOverview()` in `services/mcp/src/lib/admin.ts`, update `site/admin.html`, and add a test case in `services/mcp/test/admin.test.ts`.
2. **Keeping mobile clean:** Every table in `site/admin.html` must stay wrapped in `.admin-table-wrap` (`overflow-x: auto`), cards must keep `min-width: 0; overflow: hidden`, and the Users table stacks into 2-column cards below `700px` using `data-label` attributes on every `<td>`.
3. **Verification before pushing:**
   ```sh
   npm run typecheck:waypack && npm run test:waypack
   node scripts/check_supabase.mjs && node scripts/check_isolation.mjs
   scripts/graduation_check.sh waypack
   ```

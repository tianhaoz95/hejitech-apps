# Headway Admin Dashboard

The admin dashboard at `/admin/` provides a business and operational overview of Headway:
rider growth and stickiness (DAU/WAU/MAU), Headway Pro monetization across Stripe, App Store,
and Google Play, commute corridors, alert volume, connected surfaces (Even G2 glasses, iOS/Android
push devices, Live Activities, MCP assistants), family groups, per-rider drill-downs, and live
511.org / timetable / NWS weather health.

## Access control & CLI

- **Table:** `headway.admins` (`user_id uuid primary key references auth.users(id) on delete cascade`),
  RLS enabled, `service_role` only.
- **Manual CLI only:** Grant, revoke, or list admins exclusively with
  `projects/headway/scripts/make_admin.sh` — never add a web UI, REST endpoint, or MCP tool to
  mutate `headway.admins`.
- **Worker guards:** `GET /api/me` and `/api/admin/*` run **before** the Pro 402 paywall gate so
  header checks never redirect non-Pro users. Every `/api/admin/*` route calls `requireAdmin()`
  (`401` for unauthenticated/glasses tokens, `403` for non-admin sessions).

```sh
projects/headway/scripts/make_admin.sh <email> --note "owner"        # production
projects/headway/scripts/make_admin.sh --list
projects/headway/scripts/make_admin.sh <email> --revoke
projects/headway/scripts/make_admin.sh rider@example.com --local     # local stack
```

## File map & agent guidelines

- Schema & RPCs: `supabase/schemas/headway/admin.sql` (`headway.admins`, `headway.admin_overview`,
  `headway.admin_users`, `headway.admin_user_detail`). Scopes riders strictly to `headway.*` touches
  (never all of shared `auth.users`) and aggregates in Postgres to stay within Workers' 50-subrequest limit.
- Worker: `projects/headway/services/web/src/worker/admin.ts`, mounted in `src/worker/api.ts`.
- Web UI: `admin/index.html`, `src/admin.ts`, header link `[data-admin]` in `src/partials/header.html`
  + `src/main.ts`, Vite entry `admin` in `vite.config.ts`, styles in `src/style.css`.
- Tests: `projects/headway/services/web/test/admin.test.ts`.
- **Browser TypeScript boundary:** Keep response types local in `src/admin.ts` (never import from
  `./worker/*`, because `tsconfig.json` excludes Cloudflare Worker globals).
- **Adding metrics:** Edit `supabase/schemas/headway/admin.sql` → `scripts/db_migration.sh headway <what>`
  → update `src/worker/admin.ts` + `test/admin.test.ts` → update `src/admin.ts` → verify with
  `npm run typecheck:headway && npm run test:headway && WEB_ALLOW_LOCAL=1 npm run build:headway && node scripts/check_supabase.mjs && node scripts/check_isolation.mjs`.

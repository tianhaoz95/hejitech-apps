# G2 Digest Admin Dashboard

The admin dashboard at `/admin/` provides a business and operational overview of G2 Digest:
user growth and stickiness (DAU/WAU/MAU), G2 Digest Pro monetization across Stripe, App Store,
and Google Play, edition publishing volume, build pipeline pass/error rates, audio storage
footprint, reader engagement signals, connected surfaces (Even G2 glasses, podcast feeds,
iOS/Android push devices, MCP build tokens), per-user drill-downs, and failed-build diagnostics.

## Access control & CLI

- **Table:** `g2digest.admins` (`user_id uuid primary key references auth.users(id) on delete cascade`),
  RLS enabled, `service_role` only.
- **Manual CLI only:** Grant, revoke, or list admins exclusively with
  `projects/g2digest/scripts/make_admin.sh` — never add a web UI, REST endpoint, or MCP tool to
  mutate `g2digest.admins`.
- **Worker guards:** `GET /api/me` and `/api/admin/*` run **before** the Pro 402 paywall gate so
  header checks never trigger the `/pro/` redirect for non-Pro users. Every `/api/admin/*` route
  calls `requireAdmin()` (`401` for unauthenticated/device tokens, `403` for non-admin sessions).

```sh
projects/g2digest/scripts/make_admin.sh <email> --note "owner"       # production
projects/g2digest/scripts/make_admin.sh --list
projects/g2digest/scripts/make_admin.sh <email> --revoke
projects/g2digest/scripts/make_admin.sh reader@example.com --local   # local stack
```

## File map & agent guidelines

- Schema & RPCs: `supabase/schemas/g2digest/admin.sql` (`g2digest.admins`, `g2digest.admin_overview`,
  `g2digest.admin_users`, `g2digest.admin_user_detail`). Scopes users strictly to `g2digest.*` touches
  (never all of shared `auth.users`) and aggregates in Postgres to stay within Workers' 50-subrequest limit.
- Worker: `projects/g2digest/services/web/src/worker/admin.ts`, mounted in `src/worker/api.ts`.
- Web UI: `admin/index.html`, `src/admin.ts`, header link `[data-admin]` in `src/partials/header.html`
  + `src/main.ts`, Vite entry `admin` in `vite.config.ts`, styles in `src/style.css`.
- Tests: `projects/g2digest/services/web/test/admin.test.ts`.
- **Browser TypeScript boundary:** Keep response types local in `src/admin.ts` (never import from
  `./worker/*`, because `tsconfig.json` excludes Cloudflare Worker globals).
- **PRD §13 no-topics check:** Always run `node projects/g2digest/scripts/check-no-topics.mjs`
  after editing admin UI or docs.
- **Adding metrics:** Edit `supabase/schemas/g2digest/admin.sql` → `scripts/db_migration.sh g2digest <what>`
  → update `src/worker/admin.ts` + `test/admin.test.ts` → update `src/admin.ts` → verify with
  `npm run typecheck:g2digest && npm run test:g2digest && WEB_ALLOW_LOCAL=1 npm run build:g2digest && node projects/g2digest/scripts/check-no-topics.mjs && node scripts/check_supabase.mjs && node scripts/check_isolation.mjs`.

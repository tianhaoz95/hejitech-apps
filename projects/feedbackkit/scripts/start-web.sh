#!/usr/bin/env bash
# Starts the shared HEJI local Supabase stack from the monorepo root, points
# the dashboard at it, and starts the dashboard's dev server.
# Run `npx wrangler dev --port 8801` in another terminal to serve `/functions/v1/*` locally.
set -euo pipefail
cd "$(dirname "$0")/.."
REPO_ROOT="$(cd ../.. && pwd)"

command -v supabase >/dev/null || { echo "Supabase CLI not found — run ./scripts/setup.sh first." >&2; exit 1; }

if ! docker info >/dev/null 2>&1; then
  cat >&2 <<'EOF'
Docker isn't installed or isn't running. The local Supabase stack needs it.

Install Docker Desktop: https://www.docker.com/products/docker-desktop/
Then start it and re-run this script.
EOF
  exit 1
fi

echo "==> Starting shared local Supabase stack from $REPO_ROOT"
(cd "$REPO_ROOT" && supabase start)

ENV_FILE="web/.env.local"

echo "==> Writing $ENV_FILE from local Supabase credentials"
RAW_STATUS=$(cd "$REPO_ROOT" && supabase status -o env)
API_URL=$(echo "$RAW_STATUS" | grep -im1 '^API_URL=' | cut -d= -f2- | tr -d '"')
ANON_KEY=$(echo "$RAW_STATUS" | grep -im1 '^ANON_KEY=' | cut -d= -f2- | tr -d '"')

if [ -z "$API_URL" ] || [ -z "$ANON_KEY" ]; then
  echo "    couldn't auto-detect the URL/anon key. Full 'supabase status' output:" >&2
  echo "$RAW_STATUS" >&2
  echo "    Fill in $ENV_FILE manually using web/.env.local.example as a guide." >&2
else
  {
    echo "VITE_SUPABASE_URL=${API_URL}"
    echo "VITE_SUPABASE_ANON_KEY=${ANON_KEY}"
    echo "VITE_FUNCTIONS_URL=http://127.0.0.1:8801"
  } > "$ENV_FILE"
  echo "    wrote $ENV_FILE"
fi

echo "==> Supabase Studio (inspect tables/storage/auth): http://127.0.0.1:55423"
echo "==> Starting the dashboard at http://localhost:3000"
(cd web && npm run dev)

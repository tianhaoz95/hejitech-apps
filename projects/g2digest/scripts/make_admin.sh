#!/usr/bin/env bash
# Grants, revokes, or lists G2 Digest admin privileges (who may open /admin/ when signed in).
# Admin status is stored in g2digest.admins (keyed by auth.users.id) and can ONLY be changed from
# this CLI — never from the web UI, REST API, or MCP. The person must have signed in to G2 Digest
# (or any HEJI app, since auth.users is shared) at least once so their account exists.
#
#   projects/g2digest/scripts/make_admin.sh <email-or-uuid> [--note "owner"]   # grant (production)
#   projects/g2digest/scripts/make_admin.sh <email-or-uuid> --revoke           # revoke (production)
#   projects/g2digest/scripts/make_admin.sh --list                             # list admins (production)
#   add --local to any command to target the local Supabase stack (`supabase start`)
#
# Production uses SUPABASE_SECRET_KEY from the environment, else ~/Credentials/waypack.env when
# BACKEND=shared or ~/Credentials/g2digest.env once graduated (same convention as scripts/grant_pro.sh).
set -euo pipefail
cd "$(dirname "$0")/../../.."

die() { echo "!! $*" >&2; exit 1; }
usage="usage: projects/g2digest/scripts/make_admin.sh <email-or-uuid> [--note TEXT] [--revoke] | --list   [--local]"

TARGET="" NOTE="" REVOKE=false LIST=false LOCAL=false
while [ $# -gt 0 ]; do
  case "$1" in
    --note) NOTE="${2:-}"; shift ;;
    --revoke) REVOKE=true ;;
    --list) LIST=true ;;
    --local) LOCAL=true ;;
    -h|--help) echo "$usage"; exit 0 ;;
    -*) die "unknown option $1" ;;
    *) [ -z "$TARGET" ] || die "$usage"; TARGET="$1" ;;
  esac
  shift
done

$LIST || [ -n "$TARGET" ] || die "$usage"

ENVFILE="projects/g2digest/backend.env"
[ -f "$ENVFILE" ] || die "no $ENVFILE"
# shellcheck source=/dev/null
source "$ENVFILE"
SCHEMA="${SCHEMA:-g2digest}"

if $LOCAL; then
  STATUS="$(supabase status -o env 2>/dev/null)" || die "the local stack isn't running (supabase start)"
  URL="$(echo "$STATUS" | sed -n 's/^API_URL="\(.*\)"$/\1/p')"
  KEY="$(echo "$STATUS" | sed -n 's/^SERVICE_ROLE_KEY="\(.*\)"$/\1/p')"
  WHERE="local stack"
else
  URL="${SUPABASE_URL:?$ENVFILE has no SUPABASE_URL}"
  KEY="${SUPABASE_SECRET_KEY:-}"
  if [ -z "$KEY" ]; then
    CRED="$HOME/Credentials/$([ "${BACKEND:-shared}" = shared ] && echo waypack || echo g2digest).env"
    KEY="$(grep -E '^SUPABASE_SECRET_KEY=' "$CRED" 2>/dev/null | tail -1 | cut -d= -f2- | tr -d '"' || true)"
    [ -n "$KEY" ] || die "no SUPABASE_SECRET_KEY in the environment or $CRED"
  fi
  WHERE="production ($URL)"
fi
[ -n "$URL" ] && [ -n "$KEY" ] || die "couldn't work out the database URL or key"

AUTH_H=(-H "apikey: $KEY" -H "Authorization: Bearer $KEY")
REST_H=("${AUTH_H[@]}" -H "Accept-Profile: $SCHEMA" -H "Content-Profile: $SCHEMA" -H "Content-Type: application/json")

rest() { # rest <method> <path?query> [json body]
  curl -sS -X "$1" "$URL/rest/v1/$2" "${REST_H[@]}" \
    -H "Prefer: return=representation,resolution=merge-duplicates" \
    ${3:+--data "$3"} -w '\n%{http_code}'
}

check() {
  local out="$1" code body
  code="$(echo "$out" | tail -1)"
  body="$(echo "$out" | sed '$d')"
  [[ "$code" =~ ^2 ]] || die "$WHERE answered $code: $body"
  echo "$body"
}

email_of() {
  curl -sS "${AUTH_H[@]}" "$URL/auth/v1/admin/users/$1" | jq -r '.email // "?"'
}

if $LIST; then
  echo "==> G2 Digest admins, $WHERE"
  rows="$(check "$(rest GET "admins?select=user_id,note,granted_at&order=granted_at.asc")")"
  count="$(echo "$rows" | jq length)"
  if [ "$count" -eq 0 ]; then
    echo "  (none)"
    exit 0
  fi
  echo "$rows" | jq -r '.[] | [.user_id, (.granted_at[0:10] // ""), (.note // "")] | @tsv' | while IFS=$'\t' read -r uid dt note; do
    printf "  %-34s  %s  %s  %s\n" "$(email_of "$uid")" "$uid" "$dt" "$note"
  done
  exit 0
fi

TARGET="$(echo "$TARGET" | tr '[:upper:]' '[:lower:]' | xargs)"
UUID_RE='^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$'
if [[ "$TARGET" =~ $UUID_RE ]]; then
  ID="$TARGET"
  EMAIL="$(email_of "$ID")"
  [ "$EMAIL" != "?" ] || die "no auth user found for UUID $ID ($WHERE)"
else
  [[ "$TARGET" =~ ^[^@[:space:]]+@[^@[:space:]]+\.[^@[:space:]]+$ ]] || die "expected an email address or UUID, got: $TARGET"
  EMAIL="$TARGET"
  ID=""
  PAGE=1
  while [ -z "$ID" ]; do
    BATCH="$(curl -sS "${AUTH_H[@]}" "$URL/auth/v1/admin/users?page=$PAGE&per_page=1000")"
    N="$(echo "$BATCH" | jq '.users | length // 0' 2>/dev/null || echo 0)"
    [ "$N" -gt 0 ] || break
    ID="$(echo "$BATCH" | jq -r --arg e "$EMAIL" '.users[] | select((.email // "" | ascii_downcase) == $e) | .id' | head -1)"
    PAGE=$((PAGE + 1))
  done
  [ -n "$ID" ] || die "no account with $EMAIL on $WHERE: sign in to G2 Digest once first"
fi

if $REVOKE; then
  body="$(check "$(rest DELETE "admins?user_id=eq.$ID")")"
  if [ "$(echo "$body" | jq length)" -gt 0 ]; then
    echo "==> G2 Digest: revoked admin from $EMAIL ($ID) on $WHERE"
  else
    echo "==> G2 Digest: $EMAIL ($ID) was not an admin on $WHERE"
  fi
else
  row="$(jq -nc --arg id "$ID" --arg n "$NOTE" '{user_id: $id} + (if $n == "" then {} else {note: $n} end)')"
  check "$(rest POST "admins?on_conflict=user_id" "$row")" >/dev/null
  echo "==> G2 Digest: granted admin to $EMAIL ($ID)$([ -n "$NOTE" ] && echo " — $NOTE") on $WHERE"
fi

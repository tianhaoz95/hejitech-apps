#!/usr/bin/env bash
# End-to-end test of the nolid binary without root: NOLID_FAKE_PMSET swaps `pmset disablesleep`
# for a file and NOLID_FAKE_POWER the battery/lid/heat sensors, so the daemon, the foreground
# helper, the MCP server and the Claude Code hook run for real and never touch this Mac's sleep.
#
#   projects/nolid/scripts/test_cli.sh [path/to/nolid]
set -euo pipefail
cd "$(dirname "$0")/../cli"
BIN="${1:-}"
if [ -z "$BIN" ]; then swift build >/dev/null; BIN="$(swift build --show-bin-path)/nolid"; fi

T="$(mktemp -d /tmp/nolid-test.XXXXXX)"
export NOLID_FAKE_PMSET="$T/pmset" NOLID_FAKE_POWER="$T/power.json" NOLID_SOCKET="$T/nolid.sock" \
  NOLID_STATE_DIR="$T/state" NOLID_USER_DIR="$T/user"
echo 0 > "$NOLID_FAKE_PMSET"
power() { printf '{"batteryPercent":%s,"onBattery":%s,"charging":false,"lidClosed":true,"thermal":"%s"}' "$1" "$2" "$3" > "$NOLID_FAKE_POWER"; }
power 80 true nominal
DAEMON=""
cleanup() { [ -n "$DAEMON" ] && kill "$DAEMON" 2>/dev/null; wait 2>/dev/null; rm -rf "$T"; }
trap cleanup EXIT

pass=0
ok() { pass=$((pass + 1)); echo "  ok  $*"; }
fail() { echo "FAIL  $*" >&2; [ -f "$T/daemon.log" ] && sed 's/^/      daemon: /' "$T/daemon.log" >&2; exit 1; }
sleep_state() { cat "$NOLID_FAKE_PMSET"; }
wait_for() { # wait_for <seconds> <command…>
  local n=$(( $1 * 10 )); shift
  for _ in $(seq "$n"); do "$@" && return 0; sleep 0.1; done; return 1
}
is_state() { [ "$(sleep_state)" = "$1" ]; }

echo "nolid end-to-end ($("$BIN" version))"

# --- foreground without a daemon: the helper holds sleep off while the command runs
out="$("$BIN" -- sh -c 'cat "$NOLID_FAKE_PMSET"' 2>"$T/fg.err")"
[ "$out" = 1 ] || fail "sleep wasn't off while the command ran (saw $out)"
is_state 0 || fail "sleep wasn't given back after the command"
grep -q "until \`sh -c" "$T/fg.err" || fail "no banner: $(cat "$T/fg.err")"
ok "nolid -- cmd (helper): off while running, back after"

set +e; "$BIN" -- sh -c 'exit 7' 2>/dev/null; code=$?; set -e
[ "$code" = 7 ] || fail "exit code not passed through ($code)"
ok "exit code passed through"

"$BIN" 2s 2>/dev/null &
FG=$!
wait_for 5 is_state 1 || fail "nolid 2s didn't turn sleep off"
wait "$FG"
is_state 0 || fail "nolid 2s didn't give sleep back"
ok "nolid 2s"

"$BIN" 30s 2>/dev/null &
FG=$!
wait_for 5 is_state 1 || fail "nolid 30s didn't start"
kill -INT "$FG"; wait "$FG" || true
wait_for 5 is_state 0 || fail "Ctrl-C didn't give sleep back"
ok "Ctrl-C gives sleep back"

"$BIN" 30s 2>/dev/null &
FG=$!
wait_for 5 is_state 1 || fail "nolid 30s didn't start"
kill -9 "$FG"; wait "$FG" 2>/dev/null || true
wait_for 5 is_state 0 || fail "the helper didn't notice its parent was killed"
ok "kill -9 of nolid: the helper still gives sleep back"

echo 1 > "$NOLID_FAKE_PMSET"
"$BIN" -- true 2>/dev/null
is_state 1 || fail "nolid turned off a 'sleep disabled' it didn't set"
echo 0 > "$NOLID_FAKE_PMSET"
ok "leaves sleep disabled when it was disabled before"

# --- the daemon
"$BIN" serve --idle 3s 2>"$T/daemon.log" &
DAEMON=$!
wait_for 5 "$BIN" status >/dev/null 2>&1 || fail "daemon didn't start"
wait_for 5 test -S "$NOLID_SOCKET" || fail "no socket"
"$BIN" status | grep -q "Daemon: running" || fail "status doesn't see the daemon"
ok "nolid serve + status"

id="$("$BIN" job start "build the app" --lease 10m)"
[[ "$id" == j_* ]] || fail "job start printed '$id'"
wait_for 7 is_state 1 || fail "an open job didn't turn sleep off"
"$BIN" job update "$id" --message "tests" --progress 0.5
"$BIN" job list | grep -q "build the app.*tests.*50%" || fail "job list: $("$BIN" job list)"
"$BIN" job finish "$id" --summary "all green"
"$BIN" status | grep -q "Sleeps again after" || fail "no idle grace after the job"
is_state 1 || fail "sleep came back before the idle time"
wait_for 12 is_state 0 || fail "sleep didn't come back after the idle time"
ok "job start/update/finish, then the idle time, then sleep"

"$BIN" -- sh -c 'cat "$NOLID_FAKE_PMSET"' > "$T/through.out" 2>"$T/through.err"
grep -q "the nolid daemon, job j_" "$T/through.err" || fail "foreground didn't go through the daemon: $(cat "$T/through.err")"
[ "$(cat "$T/through.out")" = 1 ] || fail "sleep wasn't off during the command (through the daemon)"
ok "nolid -- cmd goes through the daemon (no password)"

id="$("$BIN" job start "short" --for 2s)"
wait_for 12 bash -c "! '$BIN' job list | grep -q '$id'" || fail "a job's time limit didn't end it"
ok "job time limit"

id="$("$BIN" job start "watched" --pid $$)"
sh -c 'sleep 1' &
"$BIN" job start "watched child" --pid $! >/dev/null
wait_for 12 bash -c "! '$BIN' job list | grep -q 'watched child'" || fail "a job whose process exited stayed open"
"$BIN" job list | grep -q "$id" || fail "the job of a live process was closed"
ok "jobs end with their process"

"$BIN" sleep-now >/dev/null
"$BIN" job list | grep -q "No open jobs" || fail "sleep-now left jobs"
wait_for 7 is_state 0 || fail "sleep-now didn't give sleep back"
ok "sleep-now"

# --- safety: low battery stops jobs and holds sleep on
"$BIN" job start "on battery" >/dev/null
wait_for 7 is_state 1 || fail "job didn't turn sleep off"
power 8 true nominal
wait_for 8 is_state 0 || fail "low battery didn't give sleep back"
"$BIN" status | grep -q "Battery at 8%" || fail "status doesn't say why"
power 80 true nominal
"$BIN" job start "after charging" >/dev/null
wait_for 8 is_state 1 || fail "jobs didn't work again after the battery recovered"
"$BIN" sleep-now >/dev/null
ok "low battery stops jobs, latches, recovers"

# --- the MCP server
mcp_out="$(printf '%s\n' \
  '{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-06-18","capabilities":{},"clientInfo":{"name":"t","version":"1"}}}' \
  '{"jsonrpc":"2.0","method":"notifications/initialized"}' \
  '{"jsonrpc":"2.0","id":2,"method":"tools/list"}' \
  '{"jsonrpc":"2.0","id":3,"method":"tools/call","params":{"name":"start_job","arguments":{"title":"agent run"}}}' \
  '{"jsonrpc":"2.0","id":4,"method":"tools/call","params":{"name":"status","arguments":{}}}' \
  | "$BIN" mcp)"
echo "$mcp_out" | grep -q '"serverInfo"' || fail "MCP initialize: $mcp_out"
echo "$mcp_out" | grep -q '"finish_job"' || fail "MCP tools/list"
echo "$mcp_out" | grep -q '"job_id":"j_' || fail "MCP start_job: $mcp_out"
echo "$mcp_out" | grep -q 'agent run' || fail "MCP status doesn't list the job"
[ "$(echo "$mcp_out" | wc -l | tr -d ' ')" = 4 ] || fail "MCP answered a notification"
wait_for 12 bash -c "! '$BIN' job list | grep -q 'agent run'" || fail "the MCP job outlived the MCP server"
ok "MCP: initialize, tools/list, start_job, status; job ends with the server"

# --- the Claude Code hook
hook() { printf '%s' "$1" | "$BIN" hook; }
out="$(hook '{"hook_event_name":"UserPromptSubmit","session_id":"s1","cwd":"/tmp/myrepo","prompt":"fix the flaky test"}')"
[ -z "$out" ] || fail "the hook printed something (Claude would add it to the prompt): $out"
"$BIN" job list | grep -q "myrepo: fix the flaky test" || fail "UserPromptSubmit didn't open a job: $("$BIN" job list)"
hook '{"hook_event_name":"UserPromptSubmit","session_id":"s1","cwd":"/tmp/myrepo","prompt":"and the other one"}'
[ "$("$BIN" job list | grep -c myrepo)" = 1 ] || fail "a second prompt opened a second job"
hook '{"hook_event_name":"Notification","session_id":"s1","cwd":"/tmp/myrepo","message":"Claude needs your permission"}'
hook '{"hook_event_name":"Stop","session_id":"s1","cwd":"/tmp/myrepo"}'
"$BIN" job list | grep -q "No open jobs" || fail "Stop didn't finish the job"
"$BIN" status | grep -q "Sleeps again after" || fail "no idle time after Claude's turn"
NOLID_SOCKET="$T/nope.sock" hook '{"hook_event_name":"UserPromptSubmit","session_id":"s2","cwd":"/x","prompt":"p"}' || fail "the hook failed without a daemon"
ok "Claude Code hook: prompt → job (one per session), Stop → done + idle time, silent, harmless without a daemon"

# --- setup claude writes hooks without clobbering settings
mkdir -p "$T/claude"; echo '{"model":"opus","hooks":{"Stop":[{"hooks":[{"type":"command","command":"say done"}]}]}}' > "$T/claude/settings.json"
PATH=/usr/bin:/bin "$BIN" setup claude --settings "$T/claude/settings.json" >/dev/null
PATH=/usr/bin:/bin "$BIN" setup claude --settings "$T/claude/settings.json" | grep -q "already" || fail "setup claude isn't idempotent"
python3 - "$T/claude/settings.json" <<'PY' || fail "setup claude broke settings.json"
import json, sys
s = json.load(open(sys.argv[1]))
assert s["model"] == "opus"
assert any(h["command"] == "say done" for g in s["hooks"]["Stop"] for h in g["hooks"])
for e in ["UserPromptSubmit", "Stop", "Notification", "SessionEnd"]:
    assert sum(h["command"].endswith("nolid hook") for g in s["hooks"][e] for h in g["hooks"]) == 1, e
PY
ok "nolid setup claude merges hooks once, keeps the rest"

# --- subscribers get notices (what the phone link forwards)
python3 - "$NOLID_SOCKET" "$BIN" <<'PY' || fail "subscribe stream"
import json, socket, subprocess, sys
s = socket.socket(socket.AF_UNIX); s.connect(sys.argv[1]); s.settimeout(8)
s.sendall(b'{"op":"subscribe"}\n')
f = s.makefile()
assert json.loads(f.readline())["ok"]
assert json.loads(f.readline())["kind"] == "snapshot"
subprocess.run([sys.argv[2], "notify", "Tests are green", "--level", "done"], check=True)
for _ in range(10):
    e = json.loads(f.readline())
    if e["kind"] == "notice":
        assert e["notice"]["title"] == "Tests are green" and e["notice"]["level"] == "done"
        break
else:
    raise SystemExit("no notice")
PY
ok "subscribe: snapshot then notices"

# --- pairing
"$BIN" pair > "$T/pair.out"
grep -q "nolid://pair?v=1" "$T/pair.out" || fail "pair printed no link"
grep -q "█" "$T/pair.out" || fail "pair printed no QR code"
[ "$(stat -f %Lp "$NOLID_USER_DIR/pairing.json")" = 600 ] || fail "pairing.json isn't private"
ok "pair: QR code + link, key stored 0600"

kill "$DAEMON"; wait "$DAEMON" 2>/dev/null || true; DAEMON=""
is_state 0 || fail "stopping the daemon left sleep off"
[ ! -S "$NOLID_SOCKET" ] || fail "the daemon left its socket"
ok "daemon stops cleanly"

echo "all $pass checks passed"

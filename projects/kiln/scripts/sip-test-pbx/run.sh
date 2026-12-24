#!/usr/bin/env bash
# A test PBX for Origami's SIP calls (decision #93): Asterisk from Ubuntu's packages, host networking.
# Account origami / test-only-pass (a local test account, never a real one). Lines: 600 says hello
# then echoes, 601 plays "hello world" only after the keys 1234, 602 rings then is busy.
#   scripts/sip-test-pbx/run.sh [ssh-host]     # e.g. tianhaoz@heji-gx10.local; default: here
# Then: SIP_TEST_SERVER=<that host's IP> ./gradlew :core:test --tests '*SipLiveTest'
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"
run() { docker build -q -t kiln-asterisk "$1" >/dev/null && { docker rm -f kiln-asterisk >/dev/null 2>&1 || true; } \
  && docker run -d --name kiln-asterisk --network host kiln-asterisk >/dev/null && echo "kiln-asterisk running"; }
if [[ $# -gt 0 ]]; then
  rsync -a "$HERE/" "$1:kiln-sip-test-pbx/"
  ssh "$1" "$(declare -f run); run kiln-sip-test-pbx"
else
  run "$HERE"
fi

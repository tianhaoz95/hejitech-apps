#!/bin/bash
# Checks the quick lane (the on-phone model, decisions #84, #86) on the attached device with everyday
# requests: each goes to a new conversation, every approval sheet is declined (nothing rings, no
# Wi-Fi goes off), and the tool rows and reply are checked. Needs a debug build, the on-phone model
# ready and a plugin whose name is in OPEN_PLUGIN (default "Tea Timer", or pass none to skip).
#   ANDROID_SERIAL=HA1EY3WF scripts/test-quick-lane.sh
#   OPEN_PLUGIN="Shopping list" scripts/test-quick-lane.sh
set -u
OPEN_PLUGIN=${OPEN_PLUGIN:-Tea Timer}
PKG=com.hejitech.kiln
pass=0; fail=0

screen() { adb exec-out uiautomator dump /dev/tty 2>/dev/null; }

tap_text() { # tap_text <exact text>: taps the first element showing it
  local b=$(screen | tr '>' '\n' | grep -F "text=\"$1\"" | grep -oE 'bounds="\[[0-9]+,[0-9]+\]\[[0-9]+,[0-9]+\]"' | head -1)
  [ -z "$b" ] && return 1
  read -r x1 y1 x2 y2 <<< "$(echo "$b" | grep -oE '[0-9]+' | tr '\n' ' ')"
  adb shell input tap $(( (x1 + x2) / 2 )) $(( (y1 + y2) / 2 ))
}

# ask <prompt>: prints the screen's text rows after the reply, declining any sheet. Each request
# gets a new conversation (the "New" button: the launch extra only applies when Origami starts).
ask() {
  adb shell am start -n $PKG/.ui.MainActivity --es screen agent >/dev/null 2>&1; sleep 2
  tap_text "New" || tap_text "+ New"; sleep 2
  adb shell am start -n $PKG/.ui.MainActivity --es screen agent \
    --es prompt64 "$(printf '%s' "$1" | base64 | tr -d '\n')" >/dev/null 2>&1
  local x=""
  for _ in $(seq 1 60); do
    x=$(screen)
    # Don't allow (the sheet's last button), by its bounds.
    local b=$(echo "$x" | tr '>' '\n' | grep -E "text=\"Don.t allow\"" | grep -oE 'bounds="\[[0-9]+,[0-9]+\]\[[0-9]+,[0-9]+\]"' | head -1)
    if [ -n "$b" ]; then
      read -r x1 y1 x2 y2 <<< "$(echo "$b" | grep -oE '[0-9]+' | tr '\n' ' ')"
      adb shell input tap $(( (x1 + x2) / 2 )) $(( (y1 + y2) / 2 )); sleep 2; continue
    fi
    echo "$x" | grep -q 'text="on this phone' && echo "$x" | grep -q 'text="ready' && break
    echo "$x" | grep -qE 'text="v[0-9]+ · ' && break   # a plugin opened over the conversation
    sleep 1
  done
  echo "$x" | grep -oE 'text="[^"]*"' | sed 's/^text="//; s/"$//'
}

# check <prompt> <must match (ERE, over the rows after the prompt)> [<must not match>]
check() {
  local out after
  out=$(ask "$1")
  after=$(echo "$out" | awk -v p="$1" 'f; $0 == p { f = 1 }')
  [ -z "$after" ] && after=$out
  if echo "$after" | grep -qE "$2" && { [ -z "${3:-}" ] || ! echo "$after" | grep -qE "$3"; }; then
    pass=$((pass + 1)); echo "ok   $1"
  else
    fail=$((fail + 1)); echo "FAIL $1"; echo "$after" | sed 's/^/       /' | head -8
  fi
}

check "What time is it?"              "[0-9]:[0-5][0-9]"            "[0-9]{4}-[0-9]{2}-[0-9]{2}T"
check "How much battery do I have?"   "phone device status"
check "Turn the volume down"          "phone volume"                "phone vibrate"
check "Make the screen dimmer"        "phone brightness"
check "Is wifi on?"                   "phone wifi"                  "the person did not allow"
check "Set a timer for 10 minutes"    "phone alarm set"
check "What is on my calendar today?" "phone calendar events"
check "What is 3 plus 3?"             "6"                           "phone speak"
check "What is 17 times 23?"          "391"                         "phone speak"
check "Say good morning out loud"     "phone speak"                 "^\\["
check "Said it"                       "\\?"                         "^phone "
# Opening shows the plugin itself: its header row is "v<N> · <capabilities>".
[ "$OPEN_PLUGIN" != none ] && { check "Open the $(echo "$OPEN_PLUGIN" | tr 'A-Z' 'a-z')" "^v[0-9]+ · "; adb shell input keyevent KEYCODE_BACK; sleep 1; }

adb shell input keyevent KEYCODE_BACK >/dev/null 2>&1
echo "$pass passed, $fail failed"
[ "$fail" -eq 0 ]

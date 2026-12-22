#!/usr/bin/env bash
# Phase 2 check without an AOSP build host: boots the stock AOSP arm64 emulator image (test-keys,
# writable system), lays Kiln out exactly as aosp/device/heji/kiln installs it (persistent
# priv-app with its libraries, privapp and default permissions, launcher and stock apps removed),
# reboots and checks the result.
#   scripts/aosp_emulator.sh            # create/boot the AVD, install, verify
#   scripts/aosp_emulator.sh verify     # verify only (already installed and booted)
set -euo pipefail
cd "$(dirname "$0")/.."
SDK="${ANDROID_HOME:-$HOME/Library/Android/sdk}"
IMAGE="system-images;android-36;default;arm64-v8a"
AVD=kiln-aosp
export JAVA_HOME="${JAVA_HOME:-/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home}"
PRE=aosp/device/heji/kiln/prebuilt
EMU="$SDK/emulator/emulator"

# The emulator's serial. While it reboots it can drop out of `adb devices` for a moment: wait.
serial() {
  local s=""
  for _ in $(seq 1 120); do
    s=$(adb devices | awk '/^emulator-/{print $1; exit}')
    [[ -n "$s" ]] && { echo "$s"; return; }
    sleep 1
  done
  echo "!! no emulator in adb devices" >&2; exit 1
}
wait_boot() {
  local s; s=$(serial)
  adb -s "$s" wait-for-device
  until [[ "$(adb -s "$s" shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" == 1 ]]; do sleep 2; done
}

install() {
  [[ -f $PRE/Kiln.apk ]] || scripts/aosp_prebuilt.sh debug
  if ! "$SDK/cmdline-tools/latest/bin/avdmanager" list avd -c | grep -qx $AVD; then
    echo no | "$SDK/cmdline-tools/latest/bin/avdmanager" create avd -n $AVD -k "$IMAGE" -d pixel_7 >/dev/null
  fi
  if [[ -z "$(adb devices | awk '/^emulator-/{print $1; exit}')" ]]; then
    "$EMU" -avd $AVD -writable-system -no-snapshot -no-audio -no-boot-anim -no-window -gpu swiftshader_indirect >/tmp/kiln-emulator.log 2>&1 &
    sleep 5
  fi
  wait_boot
  S=$(serial)
  echo "booted $S; installing Kiln as the system"
  adb -s "$S" root >/dev/null; sleep 2; adb -s "$S" wait-for-device
  if ! adb -s "$S" remount 2>&1 | grep -q "Remount succeeded"; then
    # First time: verity has to be turned off, which needs a reboot.
    adb -s "$S" reboot; sleep 5; wait_boot
    adb -s "$S" root >/dev/null; sleep 2; adb -s "$S" wait-for-device
    adb -s "$S" remount
  fi
  adb -s "$S" uninstall com.hejitech.kiln >/dev/null 2>&1 || true
  # Kiln is persistent: stop the framework so the old APK isn't held open (its space on the small
  # overlay is only freed once nothing maps it). The reboot below starts everything again.
  adb -s "$S" shell stop
  adb -s "$S" shell rm -rf /system/priv-app/Kiln /system/bin/kiln-node /system/bin/kiln-llama-server
  adb -s "$S" shell mkdir -p /system/priv-app/Kiln/lib/arm64
  adb -s "$S" push $PRE/Kiln.apk /system/priv-app/Kiln/Kiln.apk >/dev/null
  for f in $PRE/lib/arm64/*.so; do
    # The on-phone model (1.1 GB) doesn't fit the emulator's ~300 MB overlay; the server does.
    case "$(basename "$f")" in libnode.so|libllama-server.so|libkilnmodel.so) continue ;; esac
    adb -s "$S" push "$f" /system/priv-app/Kiln/lib/arm64/ >/dev/null
  done
  # The kiln-node module: /system/bin/kiln-node, 0755 (Soong installs binaries executable).
  adb -s "$S" push $PRE/lib/arm64/libnode.so /system/bin/kiln-node >/dev/null
  adb -s "$S" shell chmod 755 /system/bin/kiln-node
  adb -s "$S" push $PRE/lib/arm64/libllama-server.so /system/bin/kiln-llama-server >/dev/null
  adb -s "$S" shell chmod 755 /system/bin/kiln-llama-server
  adb -s "$S" push aosp/device/heji/kiln/permissions/privapp-permissions-com.hejitech.kiln.xml /system/etc/permissions/ >/dev/null
  adb -s "$S" shell mkdir -p /system/etc/default-permissions
  adb -s "$S" push aosp/device/heji/kiln/permissions/default-permissions-com.hejitech.kiln.xml /system/etc/default-permissions/ >/dev/null
  adb -s "$S" shell chmod -R a+rX /system/priv-app/Kiln
  # What the Kiln module's `overrides` removes (wherever this image keeps them).
  for app in $(sed -n '/overrides: \[/,/\]/p' aosp/device/heji/kiln/Android.bp | grep -o '"[A-Za-z0-9]*"' | tr -d '"'); do
    for part in system system_ext product; do
      for kind in app priv-app; do adb -s "$S" shell rm -rf "/$part/$kind/$app"; done
    done
  done
  adb -s "$S" reboot; sleep 5; wait_boot
}

verify() {
  S=$(serial); fail=0
  ok() { echo "✓ $*"; }; bad() { echo "✗ $*"; fail=1; }
  sleep 8
  P=$(adb -s "$S" shell dumpsys package com.hejitech.kiln | tr -d '\r')
  grep -q "codePath=/system/priv-app/Kiln" <<<"$P" && ok "installed as /system/priv-app/Kiln" || bad "not a system priv-app"
  grep -q "PRIVILEGED" <<<"$P" && ok "privileged" || bad "not privileged"
  grep -Eq "flags=\[.*PERSISTENT" <<<"$P" && ok "persistent" || bad "not persistent"
  lib=$(grep -o "legacyNativeLibraryDir=[^ ]*" <<<"$P" | head -1 | cut -d= -f2)
  v=$(adb -s "$S" shell "LD_LIBRARY_PATH=$lib/arm64 /system/bin/kiln-node --version" 2>&1 | tr -d '\r')
  [[ "$v" == v* ]] && ok "/system/bin/kiln-node runs ($v) with its libraries from $lib/arm64" || bad "kiln-node doesn't run: $v"
  grep -q "android.permission.START_ACTIVITIES_FROM_BACKGROUND: granted=true" <<<"$P" && ok "START_ACTIVITIES_FROM_BACKGROUND granted (privapp allowlist)" || bad "START_ACTIVITIES_FROM_BACKGROUND not granted"
  # Default permissions are granted when a user's data is first set up (first boot on a real
  # image). This user's data predates the install, so check a user created now.
  adb -s "$S" root >/dev/null 2>&1; sleep 2; adb -s "$S" wait-for-device
  for u in $(adb -s "$S" shell pm list users | tr -d '\r' | grep -o 'UserInfo{[0-9]*:kiln-check' | grep -o '[0-9]*'); do adb -s "$S" shell pm remove-user "$u" >/dev/null; done
  NU=$(adb -s "$S" shell pm create-user kiln-check | tr -d '\r' | grep -o '[0-9]*$')
  sleep 8
  PU=$(adb -s "$S" shell dumpsys package com.hejitech.kiln | tr -d '\r' | awk -v u="User $NU:" 'index($0, u) {f=1} f')
  for perm in POST_NOTIFICATIONS CAMERA ACCESS_FINE_LOCATION READ_CONTACTS SEND_SMS CALL_PHONE; do
    grep -Eq "android.permission.$perm: granted=true, flags=\[ GRANTED_BY_DEFAULT" <<<"$PU" && ok "$perm granted by default (new user $NU)" || bad "$perm not granted by default"
  done
  adb -s "$S" shell pm remove-user "$NU" >/dev/null
  home=$(adb -s "$S" shell cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.HOME | tail -1 | tr -d '\r')
  [[ "$home" == com.hejitech.kiln/* ]] && ok "HOME is $home" || bad "HOME is $home"
  left=$(adb -s "$S" shell pm list packages | tr -d '\r' | grep -E "launcher3|com.android.(calendar|camera2|contacts|deskclock|gallery3d|music|messaging|quicksearchbox)$" || true)
  [[ -z "$left" ]] && ok "no launcher or stock apps" || bad "still installed: $(tr '\n' ' ' <<<"$left")"
  pid=$(adb -s "$S" shell pidof com.hejitech.kiln | tr -d '\r')
  [[ -n "$pid" ]] && ok "running at boot (pid $pid)" || bad "not running after boot"
  adb -s "$S" shell kill -9 "$pid"
  sleep 8
  pid2=$(adb -s "$S" shell pidof com.hejitech.kiln | tr -d '\r')
  [[ -n "$pid2" ]] && ok "restarted by the system after being killed (pid $pid2)" || bad "not restarted"
  return $fail
}

[[ "${1:-}" == verify ]] || install
verify

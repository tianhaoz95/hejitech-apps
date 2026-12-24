#!/usr/bin/env bash
# Puts a system image onto a Treble device's current slot and boots it, from a Linux host with
# fastboot and adb: waits for the device (adb or fastboot; with adb it reboots it into the bootloader
# itself), flashes `system` from fastbootd, flashes vbmeta with verification off, wipes data and
# reboots, then watches for adb (stops gsi_debug.sh's watchdog, saves getprop/dmesg/logcat) or for
# the device coming back to fastboot. Erases the device's data; the bootloader must be unlocked.
#   scripts/flash_gsi.sh <system.img> <vbmeta.img> <serial> [log dir]
set -u
IMG=$1 VBMETA=$2 S=$3 OUT=${4:-./flash-$(date +%Y%m%d-%H%M%S)}
mkdir -p "$OUT"; exec > >(tee -a "$OUT/flash.log") 2>&1
t() { date +%T; }
echo "$(t) waiting for $S"
adb -s "$S" reboot bootloader 2>/dev/null
until fastboot devices | grep -q "^$S"; do sleep 3; done
if ! fastboot -s "$S" getvar is-userspace 2>&1 | grep -q yes; then
  fastboot -s "$S" reboot fastboot
  until fastboot devices | grep -q "^$S"; do sleep 2; done
fi
echo "$(t) flashing system"; fastboot -s "$S" flash system "$IMG" || { echo "FLASH FAILED"; exit 1; }
fastboot -s "$S" reboot bootloader
until fastboot devices | grep -q "^$S"; do sleep 2; done
fastboot -s "$S" --disable-verity --disable-verification flash vbmeta "$VBMETA" || { echo "VBMETA FAILED"; exit 1; }
fastboot -s "$S" -w
echo "$(t) rebooting"; fastboot -s "$S" reboot
end=$(( $(date +%s) + 900 )); state=""
while [ "$(date +%s)" -lt "$end" ]; do
  a=$(adb devices | grep "^$S" | tr '\t\n' '  '); f=$(timeout 3 fastboot devices | grep "^$S" | tr '\t\n' '  ')
  s="adb[$a] fastboot[$f]"; [ "$s" != "$state" ] && echo "$(t) $s"; state=$s
  if [[ "$a" == *device* ]]; then
    adb -s "$S" root >/dev/null; sleep 3; adb -s "$S" wait-for-device
    adb -s "$S" shell touch /dev/origami-nowd && echo "$(t) watchdog stopped"
    adb -s "$S" shell getprop > "$OUT/props.txt"; adb -s "$S" shell dmesg > "$OUT/dmesg.txt" 2>&1
    adb -s "$S" logcat -d -b all > "$OUT/logcat.txt" 2>&1
    echo "$(t) up: $(adb -s "$S" shell getprop ro.build.display.id) boot_completed=$(adb -s "$S" shell getprop sys.boot_completed)"
    exit 0
  fi
  [[ "$f" == *$S* ]] && { echo "$(t) back in fastboot (the watchdog?)"; exit 2; }
  sleep 5
done
echo "$(t) nothing after 15 minutes: hold Power + Volume Down for fastboot"; exit 3

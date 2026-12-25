#!/usr/bin/env bash
# Lays Origami onto a prebuilt Google GSI system image (ext4), the same layout scripts/aosp_emulator.sh
# puts on the emulator and kiln.mk builds: the priv-app with its libraries next to it, kiln-node and
# kiln-llama-server as executables, the privapp and default permissions, and the stock launcher and
# apps (Android.bp `overrides`) removed. For a GSI that is a user build it also adds this host's adb
# key as /adb_keys and turns USB debugging on by default, so adb works after the first-boot wipe.
# Runs on Linux without root (fuse2fs + debugfs from e2fsprogs).
#   scripts/gsi_overlay.sh <gsi system.img> <dir with prebuilt/ permissions/ Android.bp> <out.img> [size, default 4600M: Android 14's GSI is 2.6 GB unshared, Origami 1.4 GB]
set -euo pipefail
SRC=$1 KILN=$2 OUT=$3 SIZE=${4:-4600M}
PRE=$KILN/prebuilt
LABEL='u:object_r:system_file:s0'
MNT=$(mktemp -d)
trap 'fusermount3 -u "$MNT" 2>/dev/null || true; rmdir "$MNT" 2>/dev/null || true' EXIT

cp --sparse=always "$SRC" "$OUT"
e2fsck -fy "$OUT" >/dev/null || true
resize2fs "$OUT" "$SIZE" >/dev/null
# GSIs are built with deduplicated blocks (shared_blocks), which makes the file system read-only.
e2fsck -fy -E unshare_blocks "$OUT" >/dev/null || true
fuse2fs -o fakeroot,rw "$OUT" "$MNT"
S=$MNT/system
[[ -d $S/priv-app ]] || { echo "not a system-as-root GSI image: no /system/priv-app"; exit 1; }

# Origami as a privileged system app; its native libraries next to it (not extracted for system apps).
rm -rf "$S/priv-app/Kiln"
install -d -m 755 "$S/priv-app/Kiln/lib/arm64"
install -m 644 "$PRE/Kiln.apk" "$S/priv-app/Kiln/Kiln.apk"
# Its baseline profile (#145), from a release prebuilt: compiled at first boot (see build.prop below).
[[ -f $PRE/Kiln.dm ]] && install -m 644 "$PRE/Kiln.dm" "$S/priv-app/Kiln/Kiln.dm"
install -m 644 "$PRE"/lib/arm64/*.so "$S/priv-app/Kiln/lib/arm64/"
install -m 755 "$PRE/lib/arm64/libnode.so" "$S/bin/kiln-node"
# Origami's Settings defaults (auto-rotate on, decision #37), a static overlay on the product partition.
# And the taskbar without Android's "All apps" button (decision #47), and Origami as the default
# phone, messages and assistant app (decision #98).
for o in KilnSettingsOverlay KilnLauncherOverlay KilnFrameworkOverlay KilnTelecomOverlay; do
  if [[ -f $PRE/overlay/$o.apk ]]; then
    install -d -m 755 "$S/product/overlay/$o"
    install -m 644 "$PRE/overlay/$o.apk" "$S/product/overlay/$o/$o.apk"
  fi
done
# Quickstep with Origami's patch (aosp/patches/launcher3-home-gesture.patch, decision #50), when built:
# replaces the GSI's own (same test platform key); its stale odex/vdex go with it.
Q=$S/system_ext/priv-app/Launcher3QuickStep
if [[ -f $PRE/Launcher3QuickStep.apk && -d $Q ]]; then
  rm -rf "$Q/oat"; install -m 644 "$PRE/Launcher3QuickStep.apk" "$Q/Launcher3QuickStep.apk"; chown 0:0 "$Q/Launcher3QuickStep.apk"
fi
install -m 755 "$PRE/lib/arm64/libllama-server.so" "$S/bin/kiln-llama-server"
install -m 644 "$KILN/permissions/privapp-permissions-com.hejitech.kiln.xml" "$S/etc/permissions/"
# Credential Manager's feature (decision #104): without it Android never starts the service.
install -m 644 "$KILN/permissions/com.hejitech.kiln.credentials.xml" "$S/etc/permissions/"
install -d -m 755 "$S/etc/default-permissions"
install -m 644 "$KILN/permissions/default-permissions-com.hejitech.kiln.xml" "$S/etc/default-permissions/"

# Origami Terminal (decision #30): /system/app, its libraries next to the APK (not extracted for a
# system app). It targets API 28, so it still runs as an untrusted app that may exec from its data.
T=$S/app/OrigamiTerminal
if [[ -f $PRE/terminal/OrigamiTerminal.apk ]]; then
  rm -rf "$T"; install -d -m 755 "$T/lib/arm64"
  install -m 644 "$PRE/terminal/OrigamiTerminal.apk" "$T/OrigamiTerminal.apk"
  install -m 644 "$PRE"/terminal/lib/arm64/*.so "$T/lib/arm64/"
fi

# What the Kiln module's `overrides` removes, wherever this image keeps it.
removed=()
for app in $(sed -n '/overrides: \[/,/\]/p' "$KILN/Android.bp" | grep -o '"[A-Za-z0-9]*"' | tr -d '"'); do
  for part in "$S" "$S/product" "$S/system_ext"; do
    for kind in app priv-app; do
      [[ -d $part/$kind/$app ]] && { rm -rf "${part:?}/$kind/$app"; removed+=("$app"); }
    done
  done
done

# adb without a tap on the screen: this host's key, and USB debugging on by default.
install -m 644 "$HOME/.android/adbkey.pub" "$MNT/adb_keys"
grep -q '^persist.sys.usb.config=' "$S/build.prop" || printf '\n# Origami test image: USB debugging on by default\npersist.sys.usb.config=adb\n' >> "$S/build.prop"
# First boot compiles system apps from their profiles (Origami's Kiln.dm, #145) instead of only verifying them.
# Google's GSI sets it to verify: replace that value rather than adding a second line.
if grep -q '^pm.dexopt.first-boot=' "$S/build.prop"; then sed -i 's/^pm.dexopt.first-boot=.*/pm.dexopt.first-boot=speed-profile/' "$S/build.prop"
else printf '\n# Origami: compile from profiles at first boot\npm.dexopt.first-boot=speed-profile\n' >> "$S/build.prop"; fi
# Gesture navigation by default (#143): Android turns this overlay on when a user is first set up.
grep -q '^ro.boot.vendor.overlay.theme=' "$S/build.prop" || printf '\n# Origami: gesture navigation by default\nro.boot.vendor.overlay.theme=com.android.internal.systemui.navbar.gestural\n' >> "$S/build.prop"
# Everything belongs to root (fakeroot lets us say so; new files would otherwise be ours).
chown -R 0:0 "$S/priv-app/Kiln" "$S/bin/kiln-node" "$S/bin/kiln-llama-server" "$S/etc/default-permissions" \
  "$S/etc/permissions/privapp-permissions-com.hejitech.kiln.xml" "$S/etc/permissions/com.hejitech.kiln.credentials.xml" "$MNT/adb_keys" "$S/build.prop"
for o in KilnSettingsOverlay KilnLauncherOverlay KilnFrameworkOverlay KilnTelecomOverlay; do [[ -d $S/product/overlay/$o ]] && chown -R 0:0 "$S/product/overlay/$o"; done
[[ -d $T ]] && chown -R 0:0 "$T"
fusermount3 -u "$MNT"

# SELinux labels for everything new (the image's file_contexts gives them system_file / rootfs).
# fuse2fs also stores the modes `install` sets as POSIX ACLs that give "other" nothing: Android then
# can't read the files (system_server: "Failed to parse /system/priv-app/Kiln"), so drop them.
lbl() { printf 'ea_set -f %s %s security.selinux\nea_rm %s system.posix_acl_access system.posix_acl_default\n' "$2" "$1" "$1"; }
printf '%s\0' "$LABEL" > "$MNT.lbl"; printf '%s\0' 'u:object_r:rootfs:s0' > "$MNT.root"
{
  for p in /system/priv-app/Kiln /system/priv-app/Kiln/lib /system/priv-app/Kiln/lib/arm64 /system/priv-app/Kiln/Kiln.apk \
           /system/bin/kiln-node /system/bin/kiln-llama-server /system/etc/default-permissions \
           /system/etc/default-permissions/default-permissions-com.hejitech.kiln.xml \
           /system/etc/permissions/privapp-permissions-com.hejitech.kiln.xml \
           /system/etc/permissions/com.hejitech.kiln.credentials.xml; do lbl "$p" "$MNT.lbl"; done
  for f in "$PRE"/lib/arm64/*.so; do lbl "/system/priv-app/Kiln/lib/arm64/$(basename "$f")" "$MNT.lbl"; done
  [[ -f $PRE/Kiln.dm ]] && lbl /system/priv-app/Kiln/Kiln.dm "$MNT.lbl"
  # Every overlay folder and APK: an unlabeled one is skipped by idmap2 (STATE_NO_IDMAP), silently.
  for o in KilnSettingsOverlay KilnLauncherOverlay KilnFrameworkOverlay KilnTelecomOverlay; do
    if [[ -f $PRE/overlay/$o.apk ]]; then
      for p in /system/product/overlay/$o /system/product/overlay/$o/$o.apk; do lbl "$p" "$MNT.lbl"; done
    fi
  done
  if [[ -f $PRE/terminal/OrigamiTerminal.apk ]]; then
    for p in /system/app/OrigamiTerminal /system/app/OrigamiTerminal/lib /system/app/OrigamiTerminal/lib/arm64 \
             /system/app/OrigamiTerminal/OrigamiTerminal.apk; do lbl "$p" "$MNT.lbl"; done
    for f in "$PRE"/terminal/lib/arm64/*.so; do lbl "/system/app/OrigamiTerminal/lib/arm64/$(basename "$f")" "$MNT.lbl"; done
  fi
  [[ -f $PRE/Launcher3QuickStep.apk ]] && lbl /system/system_ext/priv-app/Launcher3QuickStep/Launcher3QuickStep.apk "$MNT.lbl"
  lbl /adb_keys "$MNT.root"
  printf 'ea_rm /system/build.prop system.posix_acl_access system.posix_acl_default\n'
} | debugfs -w -f - "$OUT" >/dev/null 2>"$MNT.err" || true
rm -f "$MNT.lbl" "$MNT.root"
grep -v '^debugfs' "$MNT.err" | grep -v '^$' && echo "(debugfs messages above)"; rm -f "$MNT.err"
e2fsck -fy "$OUT" >/dev/null || true
resize2fs -M "$OUT" >/dev/null 2>&1 || true

echo "removed: ${removed[*]:-none}"
debugfs -R 'ea_get /system/bin/kiln-node security.selinux' "$OUT" 2>/dev/null
echo "$OUT: $(du -h --apparent-size "$OUT" | cut -f1)"

#!/usr/bin/env bash
# Applies aosp/patches (listed in aosp/patches/series) to a synced android14-gsi tree, builds the
# patched modules (soong only, aosp_arm64-userdebug: the GSI's own product and test platform key) and
# copies their APKs into aosp/device/heji/kiln/prebuilt/, where gsi_overlay.sh picks them up.
# Linux only. Each project must be at the pinned commit; a patch already applied is skipped, one that
# doesn't apply stops the script (rebase it rather than building something else).
#   scripts/aosp_patch.sh <aosp tree> [prebuilt dir, default aosp/device/heji/kiln/prebuilt]
set -euo pipefail
KILN=$(cd "$(dirname "$0")/.." && pwd)
TREE=$(cd "${1:?usage: aosp_patch.sh <aosp tree> [prebuilt dir]}" && pwd)
PRE=${2:-$KILN/aosp/device/heji/kiln/prebuilt}
P=$KILN/aosp/patches
modules=()
while read -r path commit patch module; do
  [[ -z ${path:-} || $path == \#* ]] && continue
  g() { git -C "$TREE/$path" "$@"; }
  head=$(g rev-parse HEAD)
  [[ $head == "$commit"* ]] || { echo "$path is at ${head:0:12}, the patches want $commit"; exit 1; }
  if g apply --check "$P/$patch" 2>/dev/null; then g apply "$P/$patch"; echo "applied $patch"
  elif g apply -R --check "$P/$patch" 2>/dev/null; then echo "$patch already applied"
  else echo "$patch doesn't apply to $path"; exit 1; fi
  modules+=("$module")
done < "$P/series"
cd "$TREE"
set +u; source build/envsetup.sh >/dev/null; lunch aosp_arm64-userdebug >/dev/null; set -u
# --soong-only: these are Soong modules, and aosp_arm64's make config wants a kernel this tree lacks.
m --soong-only "${modules[@]}"
mkdir -p "$PRE"
for mod in "${modules[@]}"; do
  apk=$(find out/soong/.intermediates -path "*/$mod/android_common*" -name "$mod.apk" -newer "$P/series" | head -1)
  [[ -n $apk ]] || apk=$(find out/soong/.intermediates -path "*/$mod/android_common*" -name "$mod.apk" | head -1)
  [[ -n $apk ]] || { echo "no APK for $mod"; exit 1; }
  install -m 644 "$apk" "$PRE/$mod.apk"; echo "$mod.apk <- $apk"
done

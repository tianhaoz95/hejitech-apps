#!/usr/bin/env bash
# Fills aosp/device/heji/kiln/prebuilt/ from a Kiln build: Kiln.apk, its native libraries (which a
# bundled system app needs installed next to the APK, see kiln.mk) and VERSION. The APK is built
# without the on-phone models inside (-PkilnSystem): they are installed next to it, once.
#   scripts/aosp_prebuilt.sh            # release build
#   scripts/aosp_prebuilt.sh debug      # debug build (the device test hooks; for emulator checks)
set -euo pipefail
cd "$(dirname "$0")/.."
VARIANT="${1:-release}"
OUT=aosp/device/heji/kiln/prebuilt
export JAVA_HOME="${JAVA_HOME:-/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home}"
[[ -f apps/android/app/src/main/assets/runtime.zip ]] || runtime/scripts/build_runtime.sh
cap="$(tr '[:lower:]' '[:upper:]' <<<"${VARIANT:0:1}")${VARIANT:1}"
# The os edition (decision #98): the image's privileged permissions are in its manifest.
(cd apps/android && ./gradlew ":app:assembleOs$cap" ":terminal:assemble$cap" -PkilnSystem -q)
APK=$(ls apps/android/app/build/outputs/apk/os/"$VARIANT"/*.apk | head -1)
rm -rf "$OUT/lib" "$OUT/Kiln.apk" "$OUT/Kiln.dm"
mkdir -p "$OUT/lib/arm64"
cp "$APK" "$OUT/Kiln.apk"
# The baseline profile (decision #145) as dex metadata next to the APK: ART compiles the hot code
# from it at first boot (gsi_overlay.sh sets pm.dexopt.first-boot=speed-profile). Release builds only.
# AGP writes one per Android version; the APK's own assets/dexopt copy is in the old (P) format, which
# only profileinstaller can transcode, and first boot ignores it. Take the one for Android 12+ (API 31).
DM=apps/android/app/build/intermediates/dex_metadata_directory/os$cap/compileOs${cap}ArtProfile
if [[ -f $DM/dex-metadata-map.properties ]]; then
  d=$(sed -n 's/^31=//p' "$DM/dex-metadata-map.properties"); [[ -n $d && -f $DM/$d ]] && cp "$DM/$d" "$OUT/Kiln.dm"
fi
unzip -q -o -j "$APK" 'lib/arm64-v8a/*' -d "$OUT/lib/arm64"
# The on-phone model (libkilnmodel.so, 1.1 GB) isn't on the image: Origami downloads it on first use
# (decision #150, ModelDownload), which keeps the image and its updates small.
rm -f "$OUT/lib/arm64/libkilnmodel.so"
# The speech model (libkilnstt-*.so, voice-model.lock) is left out of the system APK the same way.
for f in apps/android/app/src/main/jniLibs/arm64-v8a/libkilnstt-*.so; do cp -c "$f" "$OUT/lib/arm64/" 2>/dev/null || cp "$f" "$OUT/lib/arm64/"; done
# Origami Terminal (decision #30), same variant and key as Origami: Origami uses the signature
# permission it defines. An ordinary system app; its proot libraries go next to the APK, like Kiln's.
TAPK=$(ls apps/android/terminal/build/outputs/apk/"$VARIANT"/*.apk | head -1)
rm -rf "$OUT/terminal"; mkdir -p "$OUT/terminal/lib/arm64"
cp "$TAPK" "$OUT/terminal/OrigamiTerminal.apk"
unzip -q -o -j "$TAPK" 'lib/arm64-v8a/*' -d "$OUT/terminal/lib/arm64"
# Origami's Settings defaults (auto-rotate on, decision #37) as a static overlay APK for the prebuilt
# route; a source build makes the same one from Android.bp (KilnSettingsOverlay).
SDK=${ANDROID_HOME:-$HOME/Library/Android/sdk}
BT=$(ls -d "$SDK"/build-tools/* | sort -V | tail -1)
PLATFORM=$(ls -d "$SDK"/platforms/android-* | sort -V | tail -1)
# Also the launcher overlay: the taskbar without Android's "All apps" button (decision #47).
mkdir -p "$OUT/overlay"
for OVN in settings:KilnSettingsOverlay launcher:KilnLauncherOverlay framework:KilnFrameworkOverlay telecom:KilnTelecomOverlay; do
  OV=aosp/device/heji/kiln/overlay/${OVN%%:*}
  TMPO=$(mktemp -d)
  "$BT/aapt2" compile --dir "$OV/res" -o "$TMPO/res.zip"
  # --no-resource-deduping: a night value equal to the default is what overrides the target's own
  # night value (decision #87); aapt2 would drop it.
  "$BT/aapt2" link --no-resource-deduping -I "$PLATFORM/android.jar" --manifest "$OV/AndroidManifest.xml" -o "$TMPO/unsigned.apk" "$TMPO/res.zip"
  "$BT/zipalign" -f 4 "$TMPO/unsigned.apk" "$TMPO/aligned.apk"
  "$BT/apksigner" sign --v4-signing-enabled false --ks "$HOME/.android/debug.keystore" --ks-pass pass:android --out "$OUT/overlay/${OVN##*:}.apk" "$TMPO/aligned.apk"
  rm -rf "$TMPO"
done
node -p 'require("./package.json").version' > "$OUT/VERSION"
echo "prebuilt: $(du -sh "$OUT" | cut -f1) ($VARIANT, $(cat "$OUT/VERSION"), $(ls "$OUT/lib/arm64" | wc -l | tr -d ' ') libraries)"

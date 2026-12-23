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
(cd apps/android && ./gradlew ":app:assemble$cap" -PkilnSystem -q)
APK=$(ls apps/android/app/build/outputs/apk/"$VARIANT"/*.apk | head -1)
rm -rf "$OUT/lib" "$OUT/Kiln.apk"
mkdir -p "$OUT/lib/arm64"
cp "$APK" "$OUT/Kiln.apk"
unzip -q -o -j "$APK" 'lib/arm64-v8a/*' -d "$OUT/lib/arm64"
MODEL=apps/android/app/src/main/jniLibs/arm64-v8a/libkilnmodel.so
cp -c "$MODEL" "$OUT/lib/arm64/" 2>/dev/null || cp "$MODEL" "$OUT/lib/arm64/"
# The speech model (libkilnstt-*.so, voice-model.lock) is left out of the system APK the same way.
for f in apps/android/app/src/main/jniLibs/arm64-v8a/libkilnstt-*.so; do cp -c "$f" "$OUT/lib/arm64/" 2>/dev/null || cp "$f" "$OUT/lib/arm64/"; done
node -p 'require("./package.json").version' > "$OUT/VERSION"
echo "prebuilt: $(du -sh "$OUT" | cut -f1) ($VARIANT, $(cat "$OUT/VERSION"), $(ls "$OUT/lib/arm64" | wc -l | tr -d ' ') libraries)"

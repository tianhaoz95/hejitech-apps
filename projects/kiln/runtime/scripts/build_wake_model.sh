#!/usr/bin/env bash
# Puts the "hey Ori" detector's models (runtime/wake-model.lock) into the app's assets/wake/.
# Downloads are cached in runtime/.cache and checked by SHA-256. Without runtime/wake/hey_ori.onnx
# (not trained yet) the app builds without the wake word, and Settings says so.
set -euo pipefail
cd "$(dirname "$0")/../.."
OUT=apps/android/app/src/main/assets/wake
CACHE=runtime/.cache/wake
mkdir -p "$OUT" "$CACHE"
while read -r kind name src sha size; do
  [[ -z ${kind:-} || $kind == \#* || $kind == ort ]] && continue
  case $kind in
    file)
      f="$CACHE/$name"
      if [[ ! -f $f ]] || [[ $(shasum -a 256 "$f" | cut -d' ' -f1) != "$sha" ]]; then
        curl -fsSL -o "$f.part" "$src" && mv "$f.part" "$f"
      fi
      got=$(shasum -a 256 "$f" | cut -d' ' -f1)
      [[ $got == "$sha" ]] || { echo "$name: sha256 $got, want $sha" >&2; exit 1; }
      cp "$f" "$OUT/$name" ;;
    local)
      if [[ -f $src ]]; then cp "$src" "$OUT/$name"; else rm -f "$OUT/$name"; echo "note: $src isn't there yet: no wake word in this build"; fi ;;
  esac
done < runtime/wake-model.lock
# ONNX Runtime: Moonshine's library carries its own libonnxruntime.so (same 1.23.2) without the
# NNAPI entry points Microsoft's Java binding links against. The app ships Microsoft's full build as
# its own jniLib, which wins over the dependency's and serves Moonshine too (decision #44).
ORT=1.23.2
AAR="$CACHE/onnxruntime-android-$ORT.aar"
ORT_SHA=$(awk '$1=="ort"{print $2}' runtime/wake-model.lock)
[[ -f $AAR ]] || curl -fsSL -o "$AAR" "https://repo1.maven.org/maven2/com/microsoft/onnxruntime/onnxruntime-android/$ORT/onnxruntime-android-$ORT.aar"
[[ $(shasum -a 256 "$AAR" | cut -d' ' -f1) == "$ORT_SHA" ]] || { echo "onnxruntime aar: sha256 mismatch" >&2; exit 1; }
mkdir -p apps/android/app/src/main/jniLibs/arm64-v8a
unzip -o -q -j "$AAR" jni/arm64-v8a/libonnxruntime.so -d apps/android/app/src/main/jniLibs/arm64-v8a
ls -la "$OUT" apps/android/app/src/main/jniLibs/arm64-v8a/libonnxruntime.so

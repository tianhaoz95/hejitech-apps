#!/usr/bin/env bash
# The bundled speech model (voice-model.lock) → app jniLibs/arm64-v8a/libkilnstt-*.so and
# assets/voice-model/ (its license). Git-ignored output; downloads are cached in runtime/.cache/voice.
# Run by build_runtime.sh; on its own after voice-model.lock changes.
set -euo pipefail
RT=$(cd "$(dirname "$0")/.." && pwd)
APP=$RT/../apps/android/app/src/main
C=$RT/.cache/voice
LIBS=$APP/jniLibs/arm64-v8a
mkdir -p "$C" "$LIBS" "$APP/assets/voice-model"
rm -f "$LIBS"/libkilnstt-*.so
grep -v '^#' "$RT/voice-model.lock" | while read -r kind name url sha size; do
  out=$C/$name
  if [[ ! -f "$out" ]] || ! echo "$sha  $out" | shasum -a 256 -c - >/dev/null 2>&1; then
    echo "   fetching $name"
    curl -sfL --retry 3 -o "$out.part" "$url"
    echo "$sha  $out.part" | shasum -a 256 -c - >/dev/null || { echo "!! checksum mismatch: $name" >&2; rm -f "$out.part"; exit 1; }
    mv "$out.part" "$out"
  fi
  case "$kind" in
    file) dst=$LIBS/libkilnstt-${name//./_}.so; { cp -c "$out" "$dst" 2>/dev/null || cp "$out" "$dst"; } ;;
    license) cp "$out" "$APP/assets/voice-model/MOONSHINE-LICENSE.txt" ;;
  esac
done
echo "== Speech model: $(ls "$LIBS"/libkilnstt-*.so | wc -l | tr -d ' ') files, $(du -ch "$LIBS"/libkilnstt-*.so | tail -1 | cut -f1)"

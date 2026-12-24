#!/usr/bin/env bash
# Origami's voice (tts-model.lock, decision #59) → app jniLibs/arm64-v8a/libkilntts-*.so and
# assets/tts/ (lexicon, vocab, license). Git-ignored output; downloads cached in runtime/.cache/tts.
# Run by build_runtime.sh; on its own after tts-model.lock changes.
set -euo pipefail
RT=$(cd "$(dirname "$0")/.." && pwd)
APP=$RT/../apps/android/app/src/main
C=$RT/.cache/tts
LIBS=$APP/jniLibs/arm64-v8a
mkdir -p "$C" "$LIBS" "$APP/assets/tts"
rm -f "$LIBS"/libkilntts-*.so
grep -v '^#' "$RT/tts-model.lock" | while read -r kind name url sha size; do
  out=$C/$(basename "$url")
  if [[ ! -f "$out" ]] || ! echo "$sha  $out" | shasum -a 256 -c - >/dev/null 2>&1; then
    echo "   fetching $(basename "$url")"
    curl -sfL --retry 3 -o "$out.part" "$url"
    echo "$sha  $out.part" | shasum -a 256 -c - >/dev/null || { echo "!! checksum mismatch: $name" >&2; rm -f "$out.part"; exit 1; }
    mv "$out.part" "$out"
  fi
  case "$kind" in
    model) dst=$LIBS/libkilntts-$name.so; { cp -c "$out" "$dst" 2>/dev/null || cp "$out" "$dst"; } ;;
    license) cp "$out" "$APP/assets/tts/LICENSE-kokoro-misaki.txt" ;;
  esac
done
python3 - "$C" "$APP/assets/tts" <<'PY'
import json, sys
c, out = sys.argv[1], sys.argv[2]
lex = json.load(open(f"{c}/us_silver.json")); lex.update(json.load(open(f"{c}/us_gold.json")))
with open(f"{out}/lexicon.tsv", "w") as f:
    for w, p in sorted(lex.items()):
        p = p.get("DEFAULT") if isinstance(p, dict) else p
        if p and "\t" not in w and "\n" not in w: f.write(f"{w}\t{p}\n")
vocab = json.load(open(f"{c}/tokenizer.json"))["model"]["vocab"]
json.dump({k: v for k, v in vocab.items() if len(k) == 1}, open(f"{out}/vocab.json", "w"), ensure_ascii=False)
PY
echo "== Voice: $(du -ch "$LIBS"/libkilntts-*.so | tail -1 | cut -f1), lexicon $(wc -l < "$APP/assets/tts/lexicon.tsv" | tr -d ' ') words"

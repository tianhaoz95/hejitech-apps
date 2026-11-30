#!/usr/bin/env bash
# Fetches the on-device models into apps/ios/App/Models (git-ignored), which the app bundles so voice
# works right after install, offline, with no download step:
#   Laya-Q8_0.gguf                         decision model (~450 MB)
#   whisper/openai_whisper-base.en/        WhisperKit Core ML speech model (~150 MB)
#   whisper/tokenizer/                     its tokenizer
#   whisper/openai_whisper-small_216MB/    multilingual WhisperKit model for Spanish and Chinese (~210 MB)
#   whisper/tokenizer-multi/               its tokenizer
# Builds without these still work: the app falls back to downloading them.
# LAYA_MODEL=/path/Laya-Q8_0.gguf reuses a local copy instead of downloading.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
OUT="$ROOT/apps/ios/App/Models"
HF="https://huggingface.co"
source "$ROOT/eval/laya.env"   # LAYA_REPO, LAYA_FILE, LAYA_REVISION: the Laya model in use
mkdir -p "$OUT/whisper"

CURL_RETRY=(--retry 4 --retry-delay 2 --retry-all-errors --connect-timeout 15)
cleanup() {
  find "$OUT" -name '*.part' -delete 2>/dev/null || true
}
trap cleanup EXIT

if [[ ! -s "$OUT/Laya-Q8_0.gguf" ]]; then
  if [[ -n "${LAYA_MODEL:-}" ]]; then
    cp "$LAYA_MODEL" "$OUT/Laya-Q8_0.gguf.part"
    mv "$OUT/Laya-Q8_0.gguf.part" "$OUT/Laya-Q8_0.gguf"
  else
    echo "Downloading Laya-Q8_0.gguf…"
    curl -fL "${CURL_RETRY[@]}" --progress-bar -o "$OUT/Laya-Q8_0.gguf.part" "$HF/$LAYA_REPO/resolve/${LAYA_REVISION:-main}/$LAYA_FILE"
    mv "$OUT/Laya-Q8_0.gguf.part" "$OUT/Laya-Q8_0.gguf"
  fi
fi

# WhisperKit Core ML model folder $1 from argmaxinc/whisperkit-coreml, then tokenizer repo $2 into $3
fetch_whisper() {
  local variant="$1" tokenizer_repo="$2" tokenizer_dir="$OUT/whisper/$3"
  if [[ ! -f "$OUT/whisper/$variant/.complete" ]]; then
    echo "Downloading WhisperKit ${variant}…"
    curl -fsSL "${CURL_RETRY[@]}" "$HF/api/models/argmaxinc/whisperkit-coreml/tree/main/$variant?recursive=true" |
      python3 -c 'import json,sys; [print(x["path"]) for x in json.load(sys.stdin) if x["type"] == "file"]' |
      while read -r path; do
        mkdir -p "$OUT/whisper/$(dirname "$path")"
        curl -fsSL "${CURL_RETRY[@]}" -o "$OUT/whisper/$path.part" "$HF/argmaxinc/whisperkit-coreml/resolve/main/$path"
        mv "$OUT/whisper/$path.part" "$OUT/whisper/$path"
      done
    touch "$OUT/whisper/$variant/.complete"
  fi
  mkdir -p "$tokenizer_dir"
  for f in tokenizer.json tokenizer_config.json; do
    if [[ ! -s "$tokenizer_dir/$f" ]]; then
      curl -fsSL "${CURL_RETRY[@]}" -o "$tokenizer_dir/$f.part" "$HF/$tokenizer_repo/resolve/main/$f"
      mv "$tokenizer_dir/$f.part" "$tokenizer_dir/$f"
    fi
  done
}
fetch_whisper openai_whisper-base.en openai/whisper-base.en tokenizer
# Settings → Voice → Language (SpeechModelManager.variant); must match Services.swift
fetch_whisper openai_whisper-small_216MB openai/whisper-small tokenizer-multi

du -sh "$OUT" | sed 's/^/bundled models: /'

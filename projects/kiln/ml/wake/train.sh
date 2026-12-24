#!/usr/bin/env bash
# Trains the "hey Ori" classifier on the DGX Spark (decision #44) and copies it to
# runtime/wake/hey_ori.onnx. Runs from the Mac: syncs this folder to the Spark, then runs each
# stage in NVIDIA's PyTorch container (arm64, CUDA) there. Bulk data (~25 GB) lives in
# /mnt/AIML/heji-remote-dev/kiln-wake, code in ~/heji-remote-dev/kiln-wake (the Spark's rule).
#
#   ml/wake/train.sh [setup|prepare|generate|augment|train|evaluate|fetch|all]   (default: all)
#   ml/wake/train.sh --mac [stage]    the same on this Mac (CPU; ~/.cache/kiln-wake, ~30 GB)
#
# Stages are idempotent; run them again after a failure. Logs: <bulk>/logs/<stage>.log.
set -eEuo pipefail
HOST=${SPARK:-dgx}
BULK=/mnt/AIML/heji-remote-dev/kiln-wake
CODE=heji-remote-dev/kiln-wake   # under the Spark user's home
IMAGE=${IMAGE:-nvcr.io/nvidia/pytorch:25.11-py3}
OWW=v0.6.0                                   # openWakeWord (Apache-2.0)
PIPER_MODEL=https://github.com/rhasspy/piper-sample-generator/releases/download/v2.0.0/en_US-libritts_r-medium.pt
HERE=$(cd "$(dirname "$0")" && pwd)
KILN=$(cd "$HERE/../.." && pwd)
MAC=0
[[ ${1:-} == --mac ]] && { MAC=1; shift; }
stage=${1:-all}

if [[ $MAC == 1 ]]; then
  # On the Mac: a uv venv (Python 3.12; piper-phonemize-cross instead of piper-phonemize, which has
  # no Apple Silicon build; SciPy < 1.15 for `acoustics`), the data in ~/.cache/kiln-wake/data.
  ROOT=${WAKE_ROOT:-$HOME/.cache/kiln-wake}
  DATA=$ROOT/data
  mkdir -p "$DATA/logs"
  sed -e "s#/data/#$DATA/#g" -e "s#/data\b#$DATA#g" "$HERE/hey_ori.yaml" > "$ROOT/hey_ori.yaml"
  BULK=$DATA
fi

run() { # stage name, command inside the container
  ssh "$HOST" "mkdir -p $BULK/logs && docker run --rm --gpus all --ipc=host -e CUDA=1 \
    -v $BULK:/data -v \$HOME/$CODE:/work -v $BULK/pip:/root/.cache/pip -w /work $IMAGE \
    bash -lc 'pip install -q -r /work/requirements.txt 2>&1 | tail -2; $2' 2>&1 | tee $BULK/logs/$1.log"
}

sync() { ssh "$HOST" "mkdir -p $CODE/real $BULK"; rsync -a --delete --exclude real/ --exclude eval.json "$HERE/" "$HOST:$CODE/"; rsync -a "$HERE/real/" "$HOST:$CODE/real/"; }

do_setup() {
  if [[ $MAC == 1 ]]; then
    [[ -d $ROOT/venv ]] || uv venv -q --python 3.12 "$ROOT/venv"
    sed 's/^piper-phonemize$/piper-phonemize-cross/' "$HERE/requirements.txt" > "$ROOT/req-mac.txt"
    ( . "$ROOT/venv/bin/activate" && uv pip install -q "torch==2.5.1" "torchaudio==2.5.1" numpy "scipy<1.15" -r "$ROOT/req-mac.txt" )
    cd "$DATA"
    [ -d piper-sample-generator ] || git clone -q --branch v2.0.0 --depth 1 https://github.com/rhasspy/piper-sample-generator
    mkdir -p piper-sample-generator/models
    [ -f piper-sample-generator/models/en_US-libritts_r-medium.pt ] || curl -fsSL -o piper-sample-generator/models/en_US-libritts_r-medium.pt $PIPER_MODEL
    [ -d openWakeWord ] || git clone -q --branch $OWW --depth 1 https://github.com/dscripka/openWakeWord
    cd "$HERE"; return
  fi
  sync
  ssh "$HOST" "set -e; cd $BULK; docker pull -q $IMAGE >/dev/null
    [ -d piper-sample-generator ] || git clone -q --branch v2.0.0 --depth 1 https://github.com/rhasspy/piper-sample-generator
    mkdir -p piper-sample-generator/models
    [ -f piper-sample-generator/models/en_US-libritts_r-medium.pt ] || curl -fsSL -o piper-sample-generator/models/en_US-libritts_r-medium.pt $PIPER_MODEL
    [ -d openWakeWord ] || git clone -q --branch $OWW --depth 1 https://github.com/dscripka/openWakeWord"
}
if [[ $MAC == 1 ]]; then
  run() {
    ( . "$ROOT/venv/bin/activate" && cd "$HERE" && bash -c "$2" ) 2>&1 | tee "$DATA/logs/$1.log"
    return "${PIPESTATUS[0]}"
  }
  sync() { :; }
  do_prepare() { run prepare "python prepare.py $DATA"; }
  TRAIN="python $DATA/openWakeWord/openwakeword/train.py --training_config $ROOT/hey_ori.yaml"
  do_evaluate() { run evaluate "python evaluate.py $DATA/out/hey_ori.onnx $DATA $HERE/real $DATA/out/eval.json"; }
  do_fetch() { mkdir -p "$KILN/runtime/wake"; cp "$DATA/out/hey_ori.onnx" "$KILN/runtime/wake/"; cp "$DATA/out/eval.json" "$HERE/eval.json"; shasum -a 256 "$KILN/runtime/wake/hey_ori.onnx"; cat "$HERE/eval.json"; }
else
do_prepare() { run prepare "python /work/prepare.py /data"; }
TRAIN="python /data/openWakeWord/openwakeword/train.py --training_config /work/hey_ori.yaml"
fi
# The same on both: openWakeWord's trainer, with the config for where it runs.
do_generate() { run generate "$TRAIN --generate_clips"; }
do_augment() { run augment "$TRAIN --augment_clips"; }
do_train() { run train "$TRAIN --train_model"; }
[[ $MAC == 1 ]] || do_evaluate() { run evaluate "python /work/evaluate.py /data/out/hey_ori.onnx /data /work/real /data/out/eval.json"; }
[[ $MAC == 1 ]] || do_fetch() {
  mkdir -p "$KILN/runtime/wake"
  scp "$HOST:$BULK/out/hey_ori.onnx" "$KILN/runtime/wake/hey_ori.onnx"
  scp "$HOST:$BULK/out/eval.json" "$HERE/eval.json"
  shasum -a 256 "$KILN/runtime/wake/hey_ori.onnx"; cat "$HERE/eval.json"
}

case $stage in
  all) do_setup; do_prepare; do_generate; do_augment; do_train; do_evaluate; do_fetch ;;
  setup|prepare|generate|augment|train|evaluate|fetch) sync; "do_$stage" ;;
  *) echo "usage: $0 [setup|prepare|generate|augment|train|evaluate|fetch|all]" >&2; exit 2 ;;
esac

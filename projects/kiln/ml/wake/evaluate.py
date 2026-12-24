"""Scores a trained "hey Ori" model the way the phone runs it (decision #44), at the three
sensitivities in Settings (0.7 / 0.5 / 0.3; core/wake/WakeStream.kt), and writes eval.json:

- recall on held-out synthetic clips (positive_features_test.npy, voices not trained on);
- recall on real recordings in ml/wake/real/*.wav (16 kHz mono, one "hey Ori …" each), if any;
- false wakes per hour on ~10 h of held-out LibriSpeech (validation_speech.npy), with the phone's
  gate (one wake, then 2 s of rest).

python evaluate.py /data/out/hey_ori.onnx /data /work/real /data/out/eval.json
"""
import sys, glob, json, os
import numpy as np
import onnxruntime as ort
import soundfile as sf
from openwakeword.model import Model
from feature_models import ensure_feature_models

ensure_feature_models()  # a fresh container has none (train.sh evaluate on its own)

model_path, data, real_dir, out = sys.argv[1:5]
sess = ort.InferenceSession(model_path, providers=["CPUExecutionProvider"])
inp = sess.get_inputs()[0].name
THRESHOLDS = {"Low": 0.7, "Normal": 0.5, "High": 0.3}


# openWakeWord exports its classifier for one window at a time (as the phone runs it); a model
# with a free batch dimension takes 4096.
BATCH = 4096 if not isinstance(sess.get_inputs()[0].shape[0], int) else sess.get_inputs()[0].shape[0]


def scores(windows):
    return np.concatenate([sess.run(None, {inp: windows[i : i + BATCH]})[0].reshape(-1) for i in range(0, len(windows), BATCH)])


result = {"model": os.path.basename(model_path)}
pos = np.load(f"{data}/out/hey_ori/positive_features_test.npy")
s = scores(pos.astype(np.float32))
result["synthetic_recall"] = {k: float((s >= t).mean()) for k, t in THRESHOLDS.items()}
result["synthetic_clips"] = int(len(s))

fp = np.load(f"{data}/features/validation_speech.npy").astype(np.float32)
win = np.stack([fp[i : i + 16] for i in range(0, len(fp) - 16)])
s = scores(win)
hours = len(fp) * 0.08 / 3600
result["validation_hours"] = round(hours, 2)
result["false_wakes_per_hour"] = {}
for k, t in THRESHOLDS.items():
    wakes, rest = 0, 0
    for v in s:
        if rest: rest -= 1; continue
        if v >= t: wakes += 1; rest = 25
    result["false_wakes_per_hour"][k] = round(wakes / hours, 3)

real = sorted(glob.glob(f"{real_dir}/*.wav"))
if real:
    m = Model(wakeword_models=[model_path], inference_framework="onnx")
    peaks = []
    for f in real:
        x, sr = sf.read(f, dtype="int16")
        assert sr == 16000, f
        m.reset()
        peaks.append(max(p["hey_ori"] for p in m.predict_clip(x)))
    result["real_recall"] = {k: float(np.mean([p >= t for p in peaks])) for k, t in THRESHOLDS.items()}
    result["real_clips"] = len(real)
json.dump(result, open(out, "w"), indent=2)
print(json.dumps(result, indent=2))

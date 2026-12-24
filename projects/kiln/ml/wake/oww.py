"""Runs openWakeWord's train.py with every word of our phrases in CMUdict (decision #44).

openWakeWord makes its adversarial phrases ("hey Dory", "hey Lorry") from CMUdict phonemes and
asks DeepPhonemizer for words the dictionary lacks; that model's download (an S3 bucket) now serves
an error page. Ours lack two: "hey," (the comma of "hey, ori" stays on the word when the phrase is
split) and "orrie". They get their pronunciations here, so the phonemizer is never needed.
It also reads audio with soundfile (see soundfile_audio). Usage: python oww.py <openWakeWord's train.py> <args…>
"""
import os
import runpy
import sys

import pronouncing

from feature_models import ensure_feature_models

EXTRA = {"hey,": "HH EY1", "orrie": "AO1 R IY0"}

pronouncing.init_cmu()
for word, phones in EXTRA.items():
    if phones not in pronouncing.lookup[word]:
        pronouncing.lookup[word].append(phones)
        pronouncing.pronunciations.append((word, phones))

# Each step on the Spark runs in a new container: the feature models must be there for this one.
ensure_feature_models()


def soundfile_audio():
    """torchaudio 2.9+ loads audio only through TorchCodec (FFmpeg). Every file openWakeWord reads
    here is a WAV or FLAC, so soundfile does: load → (channels, frames) float32, info → frames/rate."""
    import types

    import soundfile
    import torch
    import torchaudio

    def load(path, *args, **kwargs):
        data, rate = soundfile.read(str(path), dtype="float32", always_2d=True)
        return torch.from_numpy(data.T.copy()), rate

    def info(path, *args, **kwargs):
        i = soundfile.info(str(path))
        return types.SimpleNamespace(num_frames=i.frames, sample_rate=i.samplerate, num_channels=i.channels,
                                     bits_per_sample=16, encoding="PCM_S")

    torchaudio.load = load
    torchaudio.info = info

soundfile_audio()

script = sys.argv[1]
sys.argv = sys.argv[1:]
try:
    runpy.run_path(script, run_name="__main__")
except ModuleNotFoundError as e:
    # train.py ends by converting the ONNX model to TFLite (onnx_tf, TensorFlow); Origami runs ONNX.
    if e.name not in ("onnx_tf", "tensorflow", "onnx2tf"):
        raise
    print(f"oww.py: skipped the TFLite conversion ({e.name} isn't installed); the ONNX model is the output")


def inline_weights():
    """torch's ONNX export writes the weights to <model>.onnx.data next to the graph; the app and
    fetch take one file, so the model is saved again with its weights inside."""
    import onnx
    import yaml
    args = sys.argv[1:]
    if "--training_config" not in args:
        return
    config = yaml.safe_load(open(args[args.index("--training_config") + 1]))
    path = os.path.join(config["output_dir"], config["model_name"] + ".onnx")
    if os.path.exists(path + ".data"):
        onnx.save(onnx.load(path), path, save_as_external_data=False)
        os.remove(path + ".data")
        print(f"oww.py: {path} now holds its weights ({os.path.getsize(path)} bytes)")


inline_weights()

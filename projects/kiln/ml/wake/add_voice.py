"""Adds another voice's clips to openWakeWord's training folders (decision #92).

openWakeWord's trainer generates clips with one voice (LibriTTS-R). This adds, in the same folders
and the same way (its phrases, near misses and settings), clips from a voice made by
export_voice.py, then held-out clips from a second export of other speakers for evaluate.py.

    python add_voice.py <config.yaml> <train-voice.pt> <test-voice.pt> <test-dir>
"""
import os, sys, uuid
import yaml
import torch

sys.path.insert(0, "/data/piper-sample-generator")
from generate_samples import generate_samples
import cmu_words  # noqa: F401  (as oww.py: no DeepPhonemizer)
from openwakeword.data import generate_adversarial_texts

config_path, train_voice, test_voice, test_dir = sys.argv[1:5]
config = yaml.safe_load(open(config_path))
base = os.path.join(config["output_dir"], config["model_name"])
TAG = "vctk-"  # file name prefix: how many are there already


def speakers(voice):
    import json
    return json.load(open(voice + ".json"))["num_speakers"]


def add(text, voice, out, n, batch, **kw):
    os.makedirs(out, exist_ok=True)
    have = sum(f.startswith(TAG) for f in os.listdir(out))
    if have >= 0.95 * n:
        print(f"{out}: {have} {TAG}clips already")
        return
    generate_samples(text=text, max_samples=n - have, batch_size=batch, model=voice, output_dir=out,
                     auto_reduce_batch_size=True, file_names=[TAG + uuid.uuid4().hex + ".wav" for _ in range(n)], **kw)
    torch.cuda.empty_cache()


# Every pair of speakers twice (the generator blends two speakers per clip and walks the pairs in order).
n = 2 * speakers(train_voice) ** 2
settings = dict(noise_scales=[0.98], noise_scale_ws=[0.98], length_scales=[0.75, 1.0, 1.25])
add(config["target_phrase"], train_voice, os.path.join(base, "positive_train"), n, config["tts_batch_size"], **settings)
negatives = list(config["custom_negative_phrases"])
for phrase in config["target_phrase"]:
    negatives += generate_adversarial_texts(input_text=phrase, N=n // len(config["target_phrase"]),
                                            include_partial_phrase=1.0, include_input_words=0.2)
add(negatives, train_voice, os.path.join(base, "negative_train"), n, max(1, config["tts_batch_size"] // 7), **settings)
add(config["target_phrase"], test_voice, test_dir, 2 * speakers(test_voice) ** 2, config["tts_batch_size"])

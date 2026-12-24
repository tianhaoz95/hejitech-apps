"""Downloads and prepares the negative data for "hey Ori" (decision #44), all permissively licensed:

- LibriSpeech train-clean-100 (CC BY 4.0): negative speech, as openWakeWord embedding windows.
- LibriSpeech test-clean + dev-clean (CC BY 4.0): ~10 h of continuous speech for false wakes per hour.
- MUSAN noise and music (CC BY 4.0): background for augmentation and negative windows.
- The MIT Acoustical Reverberation Scene Statistics survey (CC BY 4.0): room impulse responses.

openWakeWord's own pretrained models use ACAV100M features of unclear licence (hence their CC BY-NC
models); none of that is used here. Writes /data/{rir,background,features}. Run inside train.sh's
container: python prepare.py /data
"""
import os, sys, tarfile, zipfile, glob, subprocess, random
import numpy as np
import soundfile as sf
import scipy.signal
from openwakeword.utils import AudioFeatures


def ensure_feature_models():
    """openWakeWord's pip package doesn't ship its two feature models: fetch them from the URLs and
    SHA-256s in runtime/wake-model.lock (the same files the app bundles) into its resources folder."""
    import hashlib, urllib.request
    import openwakeword
    dest = os.path.join(os.path.dirname(openwakeword.__file__), "resources", "models")
    os.makedirs(dest, exist_ok=True)
    lock = os.path.join(os.path.dirname(__file__), "..", "..", "runtime", "wake-model.lock")
    for line in open(lock):
        f = line.split()
        if len(f) >= 4 and f[0] == "file":
            path = os.path.join(dest, f[1])
            if not os.path.exists(path) or hashlib.sha256(open(path, "rb").read()).hexdigest() != f[3]:
                urllib.request.urlretrieve(f[2], path)
                got = hashlib.sha256(open(path, "rb").read()).hexdigest()
                if got != f[3]:
                    raise SystemExit(f"{f[1]}: sha256 {got}, expected {f[3]}")

DATA = sys.argv[1] if len(sys.argv) > 1 else "/data"
RAW = os.path.join(DATA, "raw")
os.makedirs(RAW, exist_ok=True)

SOURCES = {
    "train-clean-100.tar.gz": "https://www.openslr.org/resources/12/train-clean-100.tar.gz",
    "test-clean.tar.gz": "https://www.openslr.org/resources/12/test-clean.tar.gz",
    "dev-clean.tar.gz": "https://www.openslr.org/resources/12/dev-clean.tar.gz",
    "musan.tar.gz": "https://www.openslr.org/resources/17/musan.tar.gz",
    "mit_rirs.zip": "https://mcdermottlab.mit.edu/Reverb/IRMAudio/Audio.zip",
}


def fetch():
    for name, url in SOURCES.items():
        out = os.path.join(RAW, name)
        if not os.path.exists(out):
            subprocess.run(["curl", "-fL", "--retry", "5", "-o", out + ".part", url], check=True)
            os.rename(out + ".part", out)
        done = out + ".unpacked"
        if not os.path.exists(done):
            if name.endswith(".zip"):
                zipfile.ZipFile(out).extractall(os.path.join(RAW, "mit_rirs"))
            else:
                tarfile.open(out).extractall(RAW)
            open(done, "w").close()


def to16k(src, dst_dir, limit=None, seconds=None):
    """Writes 16 kHz mono int16 WAVs (what openWakeWord's augmentation reads)."""
    os.makedirs(dst_dir, exist_ok=True)
    files = sorted(src)
    random.Random(0).shuffle(files)
    for i, f in enumerate(files[:limit]):
        out = os.path.join(dst_dir, f"{i:06d}.wav")
        if os.path.exists(out):
            continue
        x, sr = sf.read(f, dtype="float32", always_2d=True)
        x = x.mean(axis=1)
        if sr != 16000:
            x = scipy.signal.resample_poly(x, 16000, sr)
        if seconds:
            x = x[: int(seconds * 16000)]
        sf.write(out, x, 16000, subtype="PCM_16")


def windows(paths, out, n_windows, feats):
    """(N, 16, 96) embedding windows, 1.28 s each, from random places in [paths]."""
    if os.path.exists(out):
        return
    rng = np.random.default_rng(0)
    clip = 16000 * 2
    result = []
    for p in paths:
        x, _ = sf.read(p, dtype="int16")
        for _ in range(max(1, len(x) // (clip * 2))):
            if len(x) < clip:
                x = np.pad(x, (0, clip - len(x)))
            at = rng.integers(0, len(x) - clip + 1)
            result.append(x[at : at + clip])
        if len(result) >= n_windows:
            break
    emb = feats.embed_clips(np.stack(result[:n_windows]), batch_size=256)  # (N, frames, 96)
    np.save(out, emb[:, -16:, :].astype(np.float32))


def continuous(paths, out, feats, hours):
    """(T, 96) embeddings of continuous speech, for false wakes per hour."""
    if os.path.exists(out):
        return
    audio, total = [], 0
    for p in paths:
        x, _ = sf.read(p, dtype="int16")
        audio.append(x); total += len(x)
        if total > hours * 3600 * 16000:
            break
    x = np.concatenate(audio)
    step = 16000 * 600
    parts = [feats._get_embeddings(x[i : i + step]) for i in range(0, len(x), step)]
    np.save(out, np.concatenate(parts).astype(np.float32))


if __name__ == "__main__":
    fetch()
    musan = os.path.join(RAW, "musan")
    to16k(glob.glob(f"{musan}/noise/**/*.wav", recursive=True), f"{DATA}/background/noise")
    to16k(glob.glob(f"{musan}/music/**/*.wav", recursive=True), f"{DATA}/background/music", seconds=60)
    to16k(glob.glob(f"{RAW}/LibriSpeech/train-clean-100/**/*.flac", recursive=True), f"{DATA}/background/speech", limit=3000)
    to16k(glob.glob(f"{RAW}/mit_rirs/**/*.wav", recursive=True), f"{DATA}/rir")
    to16k(glob.glob(f"{RAW}/LibriSpeech/train-clean-100/**/*.flac", recursive=True), f"{DATA}/neg/speech")
    to16k(glob.glob(f"{RAW}/LibriSpeech/test-clean/**/*.flac", recursive=True) + glob.glob(f"{RAW}/LibriSpeech/dev-clean/**/*.flac", recursive=True), f"{DATA}/val/speech")
    os.makedirs(f"{DATA}/features", exist_ok=True)
    ensure_feature_models()
    feats = AudioFeatures(device="gpu" if os.environ.get("CUDA") else "cpu", ncpu=os.cpu_count())
    windows(sorted(glob.glob(f"{DATA}/neg/speech/*.wav")), f"{DATA}/features/negative_speech.npy", 400_000, feats)
    windows(sorted(glob.glob(f"{DATA}/background/noise/*.wav")) + sorted(glob.glob(f"{DATA}/background/music/*.wav")), f"{DATA}/features/negative_noise.npy", 100_000, feats)
    continuous(sorted(glob.glob(f"{DATA}/val/speech/*.wav")), f"{DATA}/features/validation_speech.npy", feats, hours=10)
    print("prepared", DATA)

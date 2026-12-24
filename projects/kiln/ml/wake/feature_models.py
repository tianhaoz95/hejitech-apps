"""openWakeWord's two feature models, fetched and checked (prepare.py and oww.py use it)."""
import os


def ensure_feature_models():
    """openWakeWord's pip package doesn't ship its two feature models: fetch them from the URLs and
    SHA-256s in runtime/wake-model.lock (the same files the app bundles) into its resources folder."""
    import hashlib, urllib.request
    import openwakeword
    dest = os.path.join(os.path.dirname(openwakeword.__file__), "resources", "models")
    os.makedirs(dest, exist_ok=True)
    lock = os.path.join(os.path.dirname(__file__), "..", "..", "runtime", "wake-model.lock")
    if not os.path.exists(lock):  # on the Spark, train.sh copies it next to this file
        lock = os.path.join(os.path.dirname(__file__), "wake-model.lock")
    for line in open(lock):
        f = line.split()
        if len(f) >= 4 and f[0] == "file":
            path = os.path.join(dest, f[1])
            if not os.path.exists(path) or hashlib.sha256(open(path, "rb").read()).hexdigest() != f[3]:
                urllib.request.urlretrieve(f[2], path)
                got = hashlib.sha256(open(path, "rb").read()).hexdigest()
                if got != f[3]:
                    raise SystemExit(f"{f[1]}: sha256 {got}, expected {f[3]}")

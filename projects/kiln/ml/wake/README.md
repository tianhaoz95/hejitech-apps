# "Hey Ori": training the wake word

Decision #44. The phone runs openWakeWord's layout (`apps/android/core/…/wake/WakeStream.kt`): a mel
spectrogram and Google's speech embedding, both shared and downloaded (`runtime/wake-model.lock`),
then a small classifier trained here for "hey Ori". Only the classifier is trained.

```sh
ml/wake/train.sh            # everything, on the DGX Spark (ssh alias `dgx`), ~a few hours
ml/wake/train.sh evaluate   # one stage again: setup | prepare | generate | augment | train | evaluate | fetch
runtime/scripts/build_wake_model.sh   # then: the models into the app's assets, and build
```

- **Positives:** 60k synthetic "hey Ori" clips from piper-sample-generator's LibriTTS-R voices
  (MIT code, CC BY 4.0 data), with room echo (MIT impulse responses) and background noise, music
  and speech (MUSAN, LibriSpeech) mixed in by openWakeWord's augmentation.
- **Negatives:** LibriSpeech speech and MUSAN noise/music as embedding windows (`prepare.py`), and
  near misses in the same voices ("hey Siri", "hey Rory", "sorry", …: `hey_ori.yaml`).
  openWakeWord's own models use ACAV100M features of unclear licence; nothing of that is used.
- **Checks** (`evaluate.py` → `eval.json`): recall on held-out synthetic voices, false wakes per hour
  over ~10 h of held-out audiobook speech, at the three Settings sensitivities, and recall on real
  recordings in `real/` (16 kHz mono WAVs, one "hey Ori, …" each; not committed: they're voices).
  Synthetic-only models can miss real voices: record a few people before trusting the numbers.
- The phone also double-checks every wake with Moonshine (`core/…/wake/WakePhrase.kt`), so the
  classifier can lean towards hearing the phrase.
- Output: `runtime/wake/hey_ori.onnx` (committed, small) and `eval.json`.

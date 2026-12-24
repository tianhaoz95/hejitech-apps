"""Every word of our phrases in CMUdict (decision #44), so openWakeWord never needs DeepPhonemizer.

openWakeWord makes its adversarial phrases ("hey Dory", "hey Lorry") from CMUdict phonemes and asks
DeepPhonemizer for words the dictionary lacks; that model's download (an S3 bucket) now serves an
error page. Ours lack two: "hey," (the comma of "hey, ori" stays on the word when the phrase is
split) and "orrie". Importing this module adds them (oww.py, add_voice.py).
"""
import pronouncing

EXTRA = {"hey,": "HH EY1", "orrie": "AO1 R IY0"}

pronouncing.init_cmu()
for word, phones in EXTRA.items():
    if phones not in pronouncing.lookup[word]:
        pronouncing.lookup[word].append(phones)
        pronouncing.pronunciations.append((word, phones))

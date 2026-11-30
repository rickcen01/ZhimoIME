"""Regenerate the committed offline readings asset with pypinyin==0.55.0."""
import gzip
import re
from pathlib import Path
from pypinyin import __version__
from pypinyin.constants import PINYIN_DICT, PHRASES_DICT
from pypinyin.contrib.tone_convert import to_normal

if __version__ != "0.55.0":
    raise SystemExit("Use pypinyin==0.55.0")
def plain(pinyin):
    return to_normal(pinyin, v_to_u=False)
readings = {}
for char, variants in PINYIN_DICT.items():
    reading = plain(variants.split(",")[0])
    if re.fullmatch("[a-z]+", reading):
        readings[chr(char)] = reading
for word, variants in PHRASES_DICT.items():
    if len(word) > 8 or len(word) != len(variants):
        continue
    syllables = [plain(sounds[0]) for sounds in variants]
    if syllables != [readings.get(c) for c in word] and all(re.fullmatch("[a-z]+", s) for s in syllables):
        readings[word] = "'".join(syllables)
asset = Path(__file__).resolve().parents[1] / "app/src/main/assets/hotword-readings.tsv.gz"
data = "".join(f"{w}\t{r}\n" for w, r in sorted(readings.items())).encode()
asset.write_bytes(gzip.compress(data, mtime=0))
print(len(readings), "readings;", asset.stat().st_size, "bytes")

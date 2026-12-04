"""Synthesize Zhimo's dry key-click sample, without external recordings or dependencies."""
import math
import struct
import wave
from pathlib import Path


def main():
    rate = 48_000
    pcm = bytearray()
    for i in range(864):  # 18 ms including the fade to zero
        t = i / rate
        attack = min(1, t / 0.00032)
        fade = min(1, (863 - i) / 120)
        # A narrow impact followed by two damped, inharmonic keycap resonances.
        impact = 0.31 * math.sin(math.tau * 3240 * t) * math.exp(-t / 0.00088)
        body = 0.42 * math.sin(math.tau * 1440 * t) * math.exp(-t / 0.0025)
        low = 0.25 * math.sin(math.tau * 772 * t) * math.exp(-t / 0.0035)
        pcm.extend(struct.pack("<h", round(32767 * attack * fade * (impact + body + low))))
    raw = Path(__file__).resolve().parents[1] / "app/src/main/res/raw/key_click.wav"
    with wave.open(str(raw), "wb") as output:
        output.setparams((1, 2, rate, 0, "NONE", "not compressed"))
        output.writeframes(pcm)


if __name__ == "__main__":
    main()

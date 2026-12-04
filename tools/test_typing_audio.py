"""Verify guest PCM from real key presses on the dedicated Android 8 AVD.

Launch Zhimo_API26 with audio output, localhost -grpc <port> -grpc-use-token
and install the dependencies listed in test_delete_render.py. Use a matching
instrumentation APK with the optional --baseline for alpha29.
"""
import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import statistics

import numpy as np

from build_config import ROOT
from test_delete_render import RATE, capture_output, guest_clock_offset
from test_sticker_transfer import adb, prepare


def measure(chunks, offset, gesture, down, up):
    # Packet times come from the emulator host. Only the guest's output is recorded.
    end = down + 180 if gesture.startswith("warm") else up + 430
    selected = [(stamp - offset, np.frombuffer(data, dtype="<i2"))
                for stamp, data in chunks if down - 55 < stamp - offset < end]
    assert selected, "No guest audio packets in the gesture window"
    peak = max(int(np.abs(pcm.astype(np.int32)).max()) for _, pcm in selected)
    onsets = []
    last_loud = None
    for stamp, pcm in selected:
        indices = np.flatnonzero(np.abs(pcm.astype(np.int32)) >= max(24, peak * .08))
        if not indices.size:
            continue
        for part in np.split(indices, np.flatnonzero(np.diff(indices) > RATE * .017) + 1):
            start = stamp + 1000 * int(part[0]) / RATE
            if last_loud is None or start - last_loud > 35:
                onsets.append(round(start - down, 1))
            last_loud = stamp + 1000 * int(part[-1]) / RATE
    return dict(gesture=gesture, holdMs=up - down, onsetFromDownMs=onsets, peakPcm16=peak)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--apk", required=True, type=Path)
    parser.add_argument("--out", required=True, type=Path)
    parser.add_argument("--baseline", action="store_true")
    gesture_mode = parser.add_mutually_exclusive_group()
    gesture_mode.add_argument("--warm", action="store_true", help="Eight brief taps after a warmup key, using one unchanged layout.")
    gesture_mode.add_argument("--system-tone", action="store_true", help="Choose Android key sounds using the keyboard settings UI.")
    parser.add_argument("--sdk", type=Path, default=Path(os.environ.get("ANDROID_HOME", "G:/DevData/SGMBuild/sdk")))
    args = parser.parse_args()
    serial = "emulator-5592"
    assert adb(serial, "emu", "avd", "name").decode().splitlines()[0] == "Zhimo_API26"
    previous = adb(serial, "shell", "settings", "get", "secure", "default_input_method").decode().strip()
    sounds = adb(serial, "shell", "settings", "get", "system", "sound_effects_enabled").decode().strip()
    digest = hashlib.sha256(args.apk.read_bytes()).hexdigest()
    try:
        prepare(serial, digest, args.apk)
        adb(serial, "shell", "settings", "put", "system", "sound_effects_enabled", "1")
        mode = "typing-system-pcm" if args.system_tone else "typing-warm-pcm" if args.warm else "typing-pcm"
        chunks, output, offset = capture_output(serial, args.sdk, mode)
        end_offset = guest_clock_offset(serial)
    finally:
        if previous and previous != "null":
            adb(serial, "shell", "ime", "set", previous)
        if sounds == "null":
            adb(serial, "shell", "settings", "delete", "system", "sound_effects_enabled")
        else:
            adb(serial, "shell", "settings", "put", "system", "sound_effects_enabled", sounds)
    assert "PASS rendered typing gestures" in output, output
    matches = re.findall(r"typing-pcm (\w+) downMs=(\d+) upMs=(\d+)", output)
    cases = [measure(chunks, (offset + end_offset) / 2, g, int(d), int(u)) for g, d, u in matches]
    assert len(cases) == (8 if args.warm else 6), matches
    print(json.dumps(cases), flush=True)
    for case in cases:
        gesture = case["gesture"]
        if args.warm:
            # A short sample can span packets whose host timestamps jitter apart.
            # Keep all measured segments in the report and compare the first attack.
            assert case["onsetFromDownMs"], case
            continue
        expected = "muted" if gesture == "appMuted" else (
            "up" if gesture == "pick" or args.baseline and gesture in ("comma", "number") else "down")
        onsets = case["onsetFromDownMs"]
        if expected == "muted":
            assert not onsets, case
        else:
            assert onsets and (onsets[0] < case["holdMs"] - 30) == (expected == "down"), case
    qa_path = adb(serial, "shell", "pm", "path", "dev.zhimo.ime.test").decode().strip().removeprefix("package:")
    qa_sha = hashlib.sha256(adb(serial, "exec-out", "cat", qa_path)).hexdigest()
    report = dict(apk=args.apk.name, apkSha256=digest, instrumentationSha256=qa_sha, avd="Zhimo_API26",
                  tone="system" if args.system_tone or args.baseline else "crisp",
                  capture="EmulatorController.streamAudio, 48 kHz mono PCM16; injection and packet clocks aligned via adb",
                  clockDriftMs=round(end_offset - offset, 1), cases=cases)
    if args.warm:
        report["medianOnsetFromDownMs"] = statistics.median(case["onsetFromDownMs"][0] for case in cases)
    args.out.write_text(json.dumps(report, indent=2) + "\n", encoding="utf8")


if __name__ == "__main__":
    main()

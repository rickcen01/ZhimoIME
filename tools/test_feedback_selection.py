"""Exercise the real sound picker and measure keyboard/preview PCM on the disposable API 26 AVD.

Start Zhimo_API26 with audio and a localhost token-protected gRPC endpoint, as
for test_typing_audio.py. This test clears only the dedicated QA emulator's app
state. By default upgrade an explicitly audible alpha31 keyboard and measure
its silent keys on the current release. --alpha31 replays the earlier alpha30
to alpha31 sound-picker fix.
"""
import argparse
import hashlib
import json
import os
from pathlib import Path
import re

import numpy as np

from build_config import APK_NAME, ROOT, VERSION
from test_delete_render import capture_output, guest_clock_offset
from test_sticker_transfer import adb


SERIAL = 'emulator-5592'
IME = 'dev.zhimo.ime/.ZhimoService'
PACKAGE = 'dev.zhimo.ime'
SDK = Path(os.environ.get('ANDROID_HOME', 'G:/DevData/SGMBuild/sdk'))


def install(apk, fresh=False):
    if fresh:
        packages = adb(SERIAL, 'shell', 'pm', 'list', 'packages', PACKAGE).decode().splitlines()
        if 'package:' + PACKAGE in packages:
            assert b'Success' in adb(SERIAL, 'shell', 'pm', 'uninstall', PACKAGE)
    assert b'Success' in adb(SERIAL, 'install', '-r', apk)
    adb(SERIAL, 'shell', 'ime', 'enable', IME)
    adb(SERIAL, 'shell', 'ime', 'set', IME)
    location = adb(SERIAL, 'shell', 'pm', 'path', PACKAGE).decode().strip().removeprefix('package:')
    digest = hashlib.sha256(adb(SERIAL, 'exec-out', 'cat', location)).hexdigest()
    assert digest == hashlib.sha256(apk.read_bytes()).hexdigest()
    return digest


def probe(mode, expected):
    chunks, output, first = capture_output(SERIAL, SDK, 'feedback-choice-' + mode)
    offset = (first + guest_clock_offset(SERIAL)) / 2
    assert 'INSTRUMENTATION_RESULT: stream=PASS feedback choices' in output, output
    windows = re.findall(r'audio-window (\w+) (\d+) (\d+)', output)
    assert {name for name, _, _ in windows} == expected.keys(), (output, expected)
    cases = {}
    for label, begin, end in windows:
        # Use the emulator's own digital output. Positive control and identical
        # windows on muted keys distinguish silence from a disconnected recorder.
        packets = [np.frombuffer(data, dtype='<i2') for ts, data in chunks
                   if int(begin) - 20 <= ts - offset <= int(end) + 370]
        assert packets, (label, (int(begin), int(end)), len(chunks),
                         [int(t - offset) for t, _ in chunks[::max(1, len(chunks) // 12)]])
        peak = int(np.abs(np.concatenate(packets).astype(np.int32)).max())
        cases[label] = peak
        assert (peak >= 24) == expected[label], (label, peak, cases, output)
    print(mode, cases, flush=True)
    return cases


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    history = parser.add_mutually_exclusive_group()
    history.add_argument('--baseline-only', action='store_true', help='Record the historical alpha30 picker.')
    history.add_argument('--alpha31', action='store_true', help='Run the alpha30 to alpha31 regression.')
    parser.add_argument('--out', type=Path, required=True)
    args = parser.parse_args()
    assert adb(SERIAL, 'emu', 'avd', 'name').decode().splitlines()[0] == 'Zhimo_API26'
    previous_ime = adb(SERIAL, 'shell', 'settings', 'get', 'secure', 'default_input_method').decode().strip()
    previous_effects = adb(SERIAL, 'shell', 'settings', 'get', 'system', 'sound_effects_enabled').decode().strip()
    qa = ROOT / 'dist/zhimo-instrumentation.apk'
    assert b'Success' in adb(SERIAL, 'install', '-r', qa)
    old = ROOT / 'dist/ZhimoIME-0.19.0-alpha30.apk'
    previous = ROOT / 'dist/ZhimoIME-0.19.1-alpha31.apk'
    current = previous if args.alpha31 else ROOT / 'dist' / APK_NAME
    version = '0.19.0-alpha30' if args.baseline_only else '0.19.1-alpha31' if args.alpha31 else VERSION
    report = dict(avd='Zhimo_API26', version=version,
                  capture='Guest output via EmulatorController.streamAudio, mono 48 kHz PCM16 absolute peak; audible threshold 24.',
                  instrumentationSha256=hashlib.sha256(qa.read_bytes()).hexdigest())
    try:
        if not (args.baseline_only or args.alpha31):
            # Leave system sounds ON so native widget clicks cannot masquerade as silence.
            adb(SERIAL, 'shell', 'settings', 'put', 'system', 'sound_effects_enabled', '1')
            report['previousApkSha256'] = install(previous, fresh=True)
            before = probe('vibration-seed', {'previousKey': True})
            report['apkSha256'] = install(current)
            report['systemTouchSoundsEnabled'] = True
            report['peakPcm16'] = {**before, **probe('vibration-upgraded', {
                'letter': False, 'candidate': False, 'symbols': False, 'holdDelete': False,
                'duration': False, 'optedIn': True, 'durationAfterSound': False, 'silentAgain': False
            })}
        else:
            adb(SERIAL, 'shell', 'settings', 'put', 'system', 'sound_effects_enabled', '0')
            fixed = args.alpha31
            report['apkSha256'] = install(current if fixed else old, fresh=True)
            cases = dict(selectCrisp=fixed, selected=fixed, explicitCrispSystemOff=fixed, crispSystemOn=True,
                         systemToneSystemOff=False, appMuted=False)
            if fixed:
                cases['preview'] = True
            report['peakPcm16'] = probe('fixed' if fixed else 'baseline', cases)
        if args.alpha31:
            report['upgrades'] = {}
            for history, enabled in [('tone', True), ('muted', False)]:
                report['previousApkSha256'] = install(old, fresh=True)
                probe('seed-' + history, {'selectCrisp': False})
                adb(SERIAL, 'shell', 'input', 'keyevent', '4')
                assert install(current) == report['apkSha256']
                state = probe('inspect-' + ('on' if enabled else 'off'), {'upgraded': enabled})
                report['upgrades'][history] = {'checked': enabled, 'keyPeakPcm16': state['upgraded']}
    finally:
        if previous_ime not in ('', 'null'):
            adb(SERIAL, 'shell', 'ime', 'set', previous_ime)
        if previous_effects == 'null':
            adb(SERIAL, 'shell', 'settings', 'delete', 'system', 'sound_effects_enabled')
        else:
            adb(SERIAL, 'shell', 'settings', 'put', 'system', 'sound_effects_enabled', previous_effects)
    args.out.write_text(json.dumps(report, indent=2) + '\n', encoding='utf8')


if __name__ == '__main__':
    main()

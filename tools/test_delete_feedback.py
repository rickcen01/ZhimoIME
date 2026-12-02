"""Compare real deletions and Android audio requests on the disposable Android 8 AVD.

Build the keyboard and instrumentation APKs, then run:
    python tools/test_delete_feedback.py --serial emulator-5592 --out delete-sound.json
Pass --apk <alpha21.apk> --baseline to measure the old implementation on that same AVD.
The emulator's ringer should be normal and Zhimo's sound volume above zero. The test
exercises both sound switches and restores their previous values.
"""
import argparse
import hashlib
import json
import re
from pathlib import Path

from build_config import APK_NAME, ROOT
from test_sticker_transfer import adb, prepare


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--serial', choices=['emulator-5592'], required=True)
    parser.add_argument('--apk', type=Path, default=ROOT / 'dist' / APK_NAME)
    parser.add_argument('--baseline', action='store_true', help='Check the original alpha21 behavior.')
    parser.add_argument('--out', type=Path, required=True)
    args = parser.parse_args()
    serial = args.serial
    avd = adb(serial, 'emu', 'avd', 'name').decode().splitlines()[0]
    assert avd == 'Zhimo_API26' and adb(serial, 'shell', 'getprop', 'ro.build.version.sdk').strip() == b'26'
    digest = hashlib.sha256(args.apk.read_bytes()).hexdigest()
    prepare(serial, digest, args.apk)
    qa_path = adb(serial, 'shell', 'pm', 'path', 'dev.zhimo.ime.test').decode().strip().removeprefix('package:')
    qa_digest = hashlib.sha256(adb(serial, 'exec-out', 'cat', qa_path)).hexdigest()
    assert qa_digest == hashlib.sha256((ROOT / 'dist/zhimo-instrumentation.apk').read_bytes()).hexdigest()
    mode = 'delete-feedback-baseline' if args.baseline else 'delete-feedback'
    system_sounds = adb(serial, 'shell', 'settings', 'get', 'system', 'sound_effects_enabled').strip().decode()
    try:
        adb(serial, 'shell', 'settings', 'put', 'system', 'sound_effects_enabled', '1')
        output = adb(serial, 'shell', 'am', 'instrument', '-w', '-r', '-e', 'mode', mode,
                     'dev.zhimo.ime.test/dev.zhimo.ime.UiSmokeInstrumentation').decode()
    finally:
        if system_sounds == 'null':
            adb(serial, 'shell', 'settings', 'delete', 'system', 'sound_effects_enabled')
        else:
            adb(serial, 'shell', 'settings', 'put', 'system', 'sound_effects_enabled', system_sounds)
    print(output.strip())
    assert 'INSTRUMENTATION_CODE: -1' in output and 'INSTRUMENTATION_RESULT: stream=PASS' in output
    result = output.split('INSTRUMENTATION_RESULT: stream=PASS ', 1)[1].splitlines()[0]
    checks = re.findall(r'(tap|release|cancel|slide out|system sounds off|sound off) deleted=(\d+) systemSoundRequests=(\d+)', result)
    assert len(checks) == 6
    report = dict(avd=avd, mode=mode, apkSha256=digest, instrumentationSha256=qa_digest,
                  measurement='Actual editor deletions and calls to AudioManager.playSoundEffect(int, float) '
                              'from the IME main thread, measured using Android Binder tracing.',
                  cases=[dict(gesture=label, deleted=int(count), systemSoundRequests=int(sounds))
                         for label, count, sounds in checks])
    args.out.write_text(json.dumps(report, indent=2) + '\n', encoding='utf8')


if __name__ == '__main__':
    main()

"""Check selection, persistence and literal Enter through the keyboard on the dedicated test AVD."""
import argparse
import hashlib
import json
from pathlib import Path

from build_config import ROOT, VERSION
from test_sticker_transfer import APK, adb, prepare


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--serial', required=True, choices=['emulator-5590'])
    parser.add_argument('--apk', type=Path, default=APK)
    parser.add_argument('--fast-typing', action='store_true',
                        help='Exercise the offline correction switch, fast-typed yiqiam and the exact yiqianming.')
    args = parser.parse_args()
    serial = args.serial
    avd = adb(serial, 'emu', 'avd', 'name').decode().splitlines()[0]
    if avd != 'Zhimo_API35':
        raise SystemExit('A disposable Zhimo_API35 AVD is required.')
    digest = hashlib.sha256(args.apk.read_bytes()).hexdigest()
    # The ambiguity check needs a new synthetic user's first-ever selection.
    assert adb(serial, 'shell', 'pm', 'clear', 'dev.zhimo.ime').decode().strip() == 'Success'
    prepare(serial, digest, args.apk)
    results = []
    stages = [('UiSmokeInstrumentation', 'mode', 'fast-input')] if args.fast_typing else [
        ('UiSmokeInstrumentation', 'mode', 'short-input'), ('ShortInputBenchmark', 'verifyMemory', 'yes')]
    for runner, option, value in stages:
        output = adb(serial, 'shell', 'am', 'instrument', '-w', '-r', '-e', option, value,
                     'dev.zhimo.ime.test/dev.zhimo.ime.' + runner).decode()
        print(output, flush=True)
        assert 'INSTRUMENTATION_CODE: -1' in output and 'INSTRUMENTATION_RESULT: stream=PASS' in output, output
        results.append(output.split('INSTRUMENTATION_RESULT: stream=', 1)[1].splitlines()[0])
    report = dict(version=VERSION, avd=avd, apkSha256=digest, checks=results)
    mode = 'fast-input' if args.fast_typing else 'short-input'
    path = ROOT / 'docs' / f'{mode}-ui-{VERSION}-{serial}.json'
    path.write_text(json.dumps(report, ensure_ascii=False, indent=2) + '\n', encoding='utf8')


if __name__ == '__main__':
    main()

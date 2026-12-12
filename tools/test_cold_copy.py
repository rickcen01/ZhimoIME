"""Check one copy across a service restart, with the user still on the same IME."""
import argparse
import hashlib
import json
import time

from build_config import ROOT, VERSION
from test_sticker_tap import reset_test_editor, seed_stickers
from test_sticker_transfer import adb, instrument, prepare


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--serial', required=True, choices=['emulator-5590', 'emulator-5592'])
    mode = parser.add_mutually_exclusive_group()
    mode.add_argument('--baseline', action='store_true')
    mode.add_argument('--retained', action='store_true', help='Check deletion and opt-out after more restarts.')
    args = parser.parse_args()
    serial = args.serial
    avd = adb(serial, 'emu', 'avd', 'name').decode().splitlines()[0]
    assert avd == {'emulator-5590': 'Zhimo_API35', 'emulator-5592': 'Zhimo_API26'}[serial]
    version = '0.28.0-alpha41' if args.baseline else VERSION
    apk = ROOT / 'dist' / f'ZhimoIME-{version}.apk'
    digest = hashlib.sha256(apk.read_bytes()).hexdigest()
    expected = ('5af8b43e368b9cc5924cb8881cb15c220a90f909c9876aa24055653ab023d85d' if args.baseline
                else json.loads((ROOT / 'docs/apk-audit.json').read_bytes())['sha256'])
    assert digest == expected
    prepare(serial, digest, apk)
    seed_stickers(serial, 'auto-setup' if args.retained else 'auto-setup-clear')
    reset_test_editor(serial)
    package = 'dev.zhimo.ime'

    def pid():
        selected = adb(serial, 'shell', 'settings', 'get', 'secure', 'default_input_method').decode().strip()
        assert selected == package + '/.ZhimoService', selected
        return adb(serial, 'shell', 'pidof', package).strip()

    adb(serial, 'shell', 'cmd', 'appops', 'set', package, 'WRITE_CLIPBOARD', 'allow')
    adb(serial, 'shell', 'cmd', 'appops', 'set', package, 'READ_CLIPBOARD', 'ignore')
    try:
        before = instrument(serial, 'cold-copy-before', 'UiSmokeInstrumentation', save=False)
        old_pid = pid()
        # A same-signature reinstall restarts the process without changing the
        # default keyboard, unlike a force-stop on recent Android versions.
        assert old_pid and b'Success' in adb(serial, 'install', '-r', apk)
        time.sleep(1)
        assert old_pid != pid()
    finally:
        adb(serial, 'shell', 'cmd', 'appops', 'set', package, 'READ_CLIPBOARD', 'allow')
    reset_test_editor(serial)
    stage = 'cold-copy-remove' if args.retained else 'cold-copy-baseline' if args.baseline else 'cold-copy'
    after = instrument(serial, stage, 'UiSmokeInstrumentation', save=False)
    assert pid() and pid() != old_pid
    report = dict(version=version, apkSha256=digest, avd=avd, sameDefaultIme=True,
                  processRestarted=True, copiesRequired=2 if args.baseline else 1, checks=[before, after])
    if args.retained:
        for stage in ('cold-copy-deleted', 'cold-copy-disabled'):
            old_pid = pid()
            assert old_pid and b'Success' in adb(serial, 'install', '-r', apk)
            reset_test_editor(serial)
            report['checks'].append(instrument(serial, stage, 'UiSmokeInstrumentation', save=False))
            assert pid() and pid() != old_pid
    suite = 'cold-copy-retention' if args.retained else 'cold-copy'
    path = ROOT / 'docs' / f'{suite}-{version}-{serial}.json'
    path.write_text(json.dumps(report, indent=2) + '\n', encoding='utf8')


if __name__ == '__main__':
    main()

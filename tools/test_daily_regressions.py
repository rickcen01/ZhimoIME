"""Exercise daily IME edits, encrypted recall, clipboard and GIF previews on disposable test AVDs."""
import argparse
import hashlib
import json

from build_config import ROOT, VERSION
from test_sticker_tap import reset_test_editor, seed_stickers
from test_sticker_transfer import APK, adb, instrument, prepare


def main():
    devices = {'emulator-5590': 'Zhimo_API35', 'emulator-5592': 'Zhimo_API26'}
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--serial', required=True, choices=devices)
    serial = parser.parse_args().serial
    avd = adb(serial, 'emu', 'avd', 'name').decode().splitlines()[0]
    if avd != devices[serial]:
        raise SystemExit('Only run against a dedicated disposable Zhimo AVD.')
    digest = hashlib.sha256(APK.read_bytes()).hexdigest()
    prepare(serial, digest)
    checks = {}
    for seed, mode in [('daily-defaults', 'editor-lifecycle'), ('t9-shortcut-seed', 't9-shortcuts'),
                       ('auto-reset', 'clipboard'),
                       ('sticker-tap-seed', 'sticker-tap-long')]:
        seed_stickers(serial, seed)
        reset_test_editor(serial)
        checks[mode] = instrument(serial, mode, 'UiSmokeInstrumentation', save=False)
    for mode in ('memory-shortcuts', 'clipboard-store', 'clipboard-reopen'):
        checks[mode] = instrument(serial, mode, 'SmokeInstrumentation', save=False)
    report = dict(version=VERSION, apkSha256=digest, avd=avd, checks=checks)
    path = ROOT / 'docs' / f'daily-regressions-{VERSION}-{serial}.json'
    path.write_text(json.dumps(report, ensure_ascii=False, indent=2) + '\n', encoding='utf8')


if __name__ == '__main__':
    main()

"""Exercise sticker management and cross-UID IME tile taps on a named, isolated Zhimo AVD."""
import argparse
import hashlib
import json

from build_config import ROOT, VERSION
from test_sticker_transfer import APK, adb, instrument, prepare


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--serial', required=True, choices=('emulator-5590', 'emulator-5592'))
    serial = parser.parse_args().serial
    avd = adb(serial, 'emu', 'avd', 'name').decode().splitlines()[0]
    if avd != {'emulator-5590': 'Zhimo_API35', 'emulator-5592': 'Zhimo_API26'}[serial]:
        raise SystemExit('The selected emulator is not the isolated Zhimo test AVD.')
    digest = hashlib.sha256(APK.read_bytes()).hexdigest()
    prepare(serial, digest)
    instrument(serial, 'sticker-manage', 'SmokeInstrumentation')
    instrument(serial, 'sticker-tap-seed', 'SmokeInstrumentation')
    modes = ('sticker-tap-gif', 'sticker-tap-png', 'sticker-tap-mismatch',
             'sticker-tap-declined', 'sticker-tap-long', 'sticker-share-capable',
             'sticker-share-fallback', 'sticker-share-image')
    for mode in modes:
        instrument(serial, mode, 'UiSmokeInstrumentation')
    record = dict(version=VERSION, apkSha256=digest, avd=avd, passed=('sticker-manage', *modes))
    path = ROOT / 'docs' / f'sticker-tap-{VERSION}-{serial}.json'
    path.write_text(json.dumps(record, indent=2) + '\n', encoding='utf8')


if __name__ == '__main__':
    main()

"""Run on the two disposable Zhimo test AVDs only. Resets their touch calibration."""
import argparse
import hashlib
from test_sticker_tap import adb, prepare, seed_stickers, reset_test_editor, instrument
from test_sticker_transfer import APK

if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--serial', required=True, choices=('emulator-5590', 'emulator-5592'))
    serial = parser.parse_args().serial
    avd = 'Zhimo_API35' if serial == 'emulator-5590' else 'Zhimo_API26'
    assert adb(serial, 'emu', 'avd', 'name').splitlines()[0].decode() == avd
    digest = hashlib.sha256(APK.read_bytes()).hexdigest()
    prepare(serial, digest, APK)
    print(avd, digest, flush=True)
    seed_stickers(serial, 'english-touch-defaults')
    try:
        reset_test_editor(serial)
        instrument(serial, 'english-touch', 'UiSmokeInstrumentation')
    finally:
        seed_stickers(serial, 'english-touch-defaults')

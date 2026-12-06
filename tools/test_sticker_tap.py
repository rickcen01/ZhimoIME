"""Exercise sticker management and cross-UID IME tile taps on a named, isolated Zhimo AVD."""
import argparse
import hashlib
import json
from pathlib import Path
from tempfile import TemporaryDirectory

import build
from test_sticker_cache_writes import pack_qa_fixture

from build_config import ROOT, VERSION
from test_sticker_transfer import APK, adb, instrument, prepare


def open_test_editor(serial):
    # Clear the previous task, which may still have a gallery or share destination on top.
    adb(serial, 'shell', 'am', 'start', '-W', '-f', '0x10008000', '-n',
        'dev.zhimo.ime.test/dev.zhimo.ime.TestEditorActivity')


def wechat_checks(serial, avd, digest):
    package = 'com.tencent.mm'
    if adb(serial, 'shell', 'pm', 'list', 'packages', package).decode().splitlines().count('package:' + package):
        raise SystemExit('This test requires a dedicated AVD without an installed WeChat package.')
    results = {}
    with TemporaryDirectory(dir=build.WORK.parent) as temp:
        manifest = Path(temp) / 'AndroidManifest.xml'
        manifest.write_bytes((ROOT / 'app/src/androidTest/fixtures/wechat-share.xml').read_bytes())
        fixture = pack_qa_fixture(Path(temp), package, manifest)
        if b'Success' not in adb(serial, 'install', fixture):
            raise RuntimeError('Could not install synthetic target')
        try:
            instrument(serial, 'sticker-tap-seed', 'SmokeInstrumentation', save=False)
            for scenario in ('plain', 'decline', 'inline', 'outside', 'password', 'long-photo', 'gallery-friends', 'gallery-photo', 'missing'):
                adb(serial, 'shell', 'am', 'force-stop', package)
                open_test_editor(serial)
                results[scenario] = instrument(serial, 'wechat-share-' + scenario, 'UiSmokeInstrumentation', save=False)
        finally:
            if b'Success' not in adb(serial, 'uninstall', package):
                raise RuntimeError('Could not remove synthetic target')
    record = dict(version=VERSION, apkSha256=digest, avd=avd, target='isolated synthetic share target', results=results)
    path = ROOT / 'docs' / f'wechat-sticker-{VERSION}-{serial}.json'
    path.write_text(json.dumps(record, indent=2) + '\n', encoding='utf8')


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--serial', required=True, choices=('emulator-5590', 'emulator-5592'))
    parser.add_argument('--wechat', action='store_true', help='test public WeChat routes using an isolated synthetic target')
    args = parser.parse_args()
    serial = args.serial
    avd = adb(serial, 'emu', 'avd', 'name').decode().splitlines()[0]
    if avd != {'emulator-5590': 'Zhimo_API35', 'emulator-5592': 'Zhimo_API26'}[serial]:
        raise SystemExit('The selected emulator is not the isolated Zhimo test AVD.')
    digest = hashlib.sha256(APK.read_bytes()).hexdigest()
    prepare(serial, digest)
    if args.wechat:
        wechat_checks(serial, avd, digest)
        return
    instrument(serial, 'sticker-manage', 'SmokeInstrumentation')
    instrument(serial, 'sticker-tap-seed', 'SmokeInstrumentation')
    modes = ('sticker-tap-gif', 'sticker-tap-png', 'sticker-tap-mismatch',
             'sticker-tap-declined', 'sticker-tap-long', 'sticker-share-capable',
             'sticker-share-fallback', 'sticker-share-image')
    for mode in modes:
        open_test_editor(serial)
        instrument(serial, mode, 'UiSmokeInstrumentation')
    record = dict(version=VERSION, apkSha256=digest, avd=avd, passed=('sticker-manage', *modes))
    path = ROOT / 'docs' / f'sticker-tap-{VERSION}-{serial}.json'
    path.write_text(json.dumps(record, indent=2) + '\n', encoding='utf8')


if __name__ == '__main__':
    main()

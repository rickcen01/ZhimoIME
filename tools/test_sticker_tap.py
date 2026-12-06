"""Exercise sticker management and cross-UID IME tile taps on a named, isolated Zhimo AVD."""
import argparse
import hashlib
import json
from pathlib import Path
from tempfile import TemporaryDirectory
import xml.etree.ElementTree as ET

import build
from test_sticker_cache_writes import pack_qa_fixture

from build_config import ROOT, VERSION
from test_sticker_transfer import APK, adb, instrument, prepare


def reset_test_editor(serial):
    # CLEAR_TASK removes other packages' gallery and share activities from the editor's task as well.
    adb(serial, 'shell', 'am', 'start', '-W', '-f', '0x10008000', '-n',
        'dev.zhimo.ime.test/dev.zhimo.ime.TestEditorActivity')


def seed_stickers(serial, mode, *, save=False):
    instrument(serial, mode, 'SmokeInstrumentation', save=save)
    # Instrumenting the IME package stops its process. Rebind it before the next editor gets focus.
    ime = 'dev.zhimo.ime/.ZhimoService'
    enabled = adb(serial, 'shell', 'ime', 'list', '-s').decode().splitlines()
    alternate = next((item for item in enabled if item != ime), None)
    if alternate:
        adb(serial, 'shell', 'ime', 'set', alternate)
    adb(serial, 'shell', 'ime', 'set', ime)


def wechat_checks(serial, avd, digest, *, current_chat_only=False):
    package = 'com.tencent.mm'
    if adb(serial, 'shell', 'pm', 'list', 'packages', package).decode().splitlines().count('package:' + package):
        raise SystemExit('This test requires a dedicated AVD without an installed WeChat package.')
    results = {}
    def check_scenario(scenario):
        adb(serial, 'shell', 'am', 'force-stop', package)
        reset_test_editor(serial)
        results[scenario] = instrument(serial, 'wechat-share-' + scenario, 'UiSmokeInstrumentation', save=False)

    for single_only in ((False,) if current_chat_only else (False, True)):
        with TemporaryDirectory(dir=build.WORK.parent) as temp:
            source = ROOT / 'app/src/androidTest/fixtures/wechat-share.xml'
            manifest = Path(temp) / 'AndroidManifest.xml'
            tree = ET.parse(source)
            if single_only:
                name = '{http://schemas.android.com/apk/res/android}name'
                friends = next(a for a in tree.iter('activity-alias') if a.get(name) == '.ui.tools.ShareImgUI')
                multiple = next(f for f in friends.findall('intent-filter')
                                if f.find('action').get(name) == 'android.intent.action.SEND_MULTIPLE')
                friends.remove(multiple)
            tree.write(manifest, encoding='utf-8')
            fixture = pack_qa_fixture(Path(temp), package, manifest)
            if b'Success' not in adb(serial, 'install', fixture):
                raise RuntimeError('Could not install synthetic target')
            try:
                seed_stickers(serial, 'sticker-tap-seed')
                if single_only:
                    check_scenario('batch-single-only')
                    continue
                for scenario in ('current-file', 'file-declined', 'image-only', 'png-in-chat', 'inline', 'plain'):
                    check_scenario(scenario)
                if current_chat_only:
                    continue
                for scenario in ('decline', 'outside', 'password', 'long-photo', 'gallery-friends',
                                 'gallery-photo', 'batch-mixed', 'batch-single'):
                    check_scenario(scenario)
                seed_stickers(serial, 'sticker-batch-seed')
                for scenario in ('batch-limit', 'batch-groups'):
                    check_scenario(scenario)
                seed_stickers(serial, 'sticker-tap-seed')
                check_scenario('missing')
            finally:
                if b'Success' not in adb(serial, 'uninstall', package):
                    raise RuntimeError('Could not remove synthetic target')
    record = dict(version=VERSION, apkSha256=digest, avd=avd, target='isolated synthetic share target', results=results)
    suite = 'wechat-current-gif' if current_chat_only else 'wechat-sticker'
    path = ROOT / 'docs' / f'{suite}-{VERSION}-{serial}.json'
    path.write_text(json.dumps(record, indent=2) + '\n', encoding='utf8')


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--serial', required=True, choices=('emulator-5590', 'emulator-5592'))
    suites = parser.add_mutually_exclusive_group()
    suites.add_argument('--wechat', action='store_true', help='test public WeChat routes using an isolated synthetic target')
    suites.add_argument('--current-chat', action='store_true', help='test GIF delivery to the currently focused editor')
    args = parser.parse_args()
    serial = args.serial
    avd = adb(serial, 'emu', 'avd', 'name').decode().splitlines()[0]
    if avd != {'emulator-5590': 'Zhimo_API35', 'emulator-5592': 'Zhimo_API26'}[serial]:
        raise SystemExit('The selected emulator is not the isolated Zhimo test AVD.')
    digest = hashlib.sha256(APK.read_bytes()).hexdigest()
    prepare(serial, digest)
    if args.wechat or args.current_chat:
        wechat_checks(serial, avd, digest, current_chat_only=args.current_chat)
        return
    instrument(serial, 'sticker-manage', 'SmokeInstrumentation')
    seed_stickers(serial, 'sticker-tap-seed', save=True)
    modes = ('sticker-tap-gif', 'sticker-tap-png', 'sticker-tap-mismatch',
             'sticker-tap-declined', 'sticker-tap-long', 'sticker-share-capable',
             'sticker-share-fallback', 'sticker-share-image')
    for mode in modes:
        reset_test_editor(serial)
        instrument(serial, mode, 'UiSmokeInstrumentation')
    record = dict(version=VERSION, apkSha256=digest, avd=avd, passed=('sticker-manage', *modes))
    path = ROOT / 'docs' / f'sticker-tap-{VERSION}-{serial}.json'
    path.write_text(json.dumps(record, indent=2) + '\n', encoding='utf8')


if __name__ == '__main__':
    main()

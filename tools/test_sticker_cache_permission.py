"""Check the cache opt-in and Android photo permission dialog on a disposable API 35 AVD."""
import argparse
import hashlib
import json

from build_config import APK_NAME, ROOT, VERSION
from test_screen_collection import Android, PACKAGE, bounds


def open_options(device):
    device.shell('am', 'start', '-W', '-f', '0x10008000', '-n', PACKAGE + '/.StickerActivity')
    device.tap(device.find(lambda n: n.get('class') == 'android.widget.Button'
                           and '自动收录' in n.get('text', '')))


def cache_switch(device, enabled):
    def matches(node):
        return (node.get('class') == 'android.widget.Switch' and '微信' in node.get('text', '')
                and '抖音' in node.get('text', '') and node.get('checked') == str(enabled).lower())
    for _ in range(3):
        nodes = device.ui()
        switch = next((n for n in nodes if matches(n)), None)
        if switch:
            return switch
        scroll = next((n for n in nodes if n.get('class') == 'android.widget.ScrollView'
                       and n.get('scrollable') == 'true'), None)
        if scroll:
            left, top, right, bottom = bounds(scroll)
            mid = (left + right) // 2
            device.shell('input', 'swipe', mid, bottom - 8, mid, top + 8, 300)
    return device.find(matches)


def permission_action(device, allow):
    ids = {'permission_allow_button', 'permission_allow_all_button'} if allow else {'permission_deny_button'}
    labels = {'allow all', 'allow', '全部允许', '允许'} if allow else {"don’t allow", "don't allow", '不允许'}
    return device.find(lambda n: 'permissioncontroller' in n.get('package', '')
                       and (n.get('resource-id', '').split('/')[-1] in ids
                            or n.get('text', '').lower() in labels))


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--serial', required=True, choices=['emulator-5590'])
    device = Android(parser.parse_args().serial)
    assert device.api == 35 and device.adb('emu', 'avd', 'name').splitlines()[0] == b'Zhimo_API35'
    apk = ROOT / 'dist' / APK_NAME
    digest = hashlib.sha256(apk.read_bytes()).hexdigest()
    installed = device.shell('pm', 'path', PACKAGE).removeprefix('package:')
    assert hashlib.sha256(device.adb('exec-out', 'cat', installed)).hexdigest() == digest
    assert device.shell('pm', 'clear', PACKAGE) == 'Success'
    open_options(device)
    device.tap(cache_switch(device, False))
    device.tap(permission_action(device, False))
    cache_switch(device, False)
    device.tap(cache_switch(device, False))
    device.tap(permission_action(device, True))
    cache_switch(device, True)
    device.shell('input', 'keyevent', 'BACK')
    open_options(device)
    device.tap(cache_switch(device, True))
    cache_switch(device, False)
    result = dict(version=VERSION, apkSha256=digest, avd='Zhimo_API35',
                  initiallyOff=True, deniedStayedOff=True, grantedEnabled=True,
                  enabledOnReopen=True, disabledFromSettings=True)
    output = ROOT / 'docs' / f'sticker-cache-permission-{VERSION}-{device.serial}.json'
    output.write_text(json.dumps(result, indent=2) + '\n', encoding='utf8')
    print('PASS Android permission denial, grant, persistent opt-in and disable', flush=True)


if __name__ == '__main__':
    main()

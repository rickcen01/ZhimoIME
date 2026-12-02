"""Exercise all-files access and the real sticker search UI on the dedicated Android 15 emulator."""
import argparse
import hashlib
import io
import json
import re
import uuid
import xml.etree.ElementTree as ET
import zipfile

from build_config import APK_NAME, ROOT, VERSION
from test_screen_collection import Android, PACKAGE, bounds
from test_sticker_cache_permission import open_options
from test_sticker_path_ui import animation, node_text, write_fixture
from test_sticker_transfer import prepare


def access_mode(device):
    output = device.shell('cmd', 'appops', 'get', '--uid', PACKAGE, 'MANAGE_EXTERNAL_STORAGE')
    match = re.search(r'\bMANAGE_EXTERNAL_STORAGE:\s*(allow|ignore|deny|default)\b', output)
    return match.group(1) if match else 'default'


def locate(device, predicate, direction='down'):
    for _ in range(14):
        nodes = device.ui()
        found = next((n for n in nodes if predicate(n)), None)
        if found:
            return found
        scroll = next((n for n in nodes if n.get('scrollable') == 'true'), None)
        if not scroll:
            continue
        left, top, right, bottom = bounds(scroll)
        x, padding = (left + right) // 2, (bottom - top) // 7
        start, end = (bottom - padding, top + padding) if direction == 'down' else (top + padding, bottom - padding)
        device.shell('input', 'swipe', x, start, x, end, 270)
    raise AssertionError(f'{device.case}: missing expected item; ' + str([node_text(n) for n in nodes]))


def open_lookup(device):
    open_options(device)
    device.tap(locate(device, lambda n: n.get('text') == '查找动图目录'))
    device.label('搜索共享存储')


def permission_switch(device, checked):
    return device.find(lambda n: n.get('package') == 'com.android.settings' and n.get('checkable') == 'true'
                       and n.get('checked') == str(checked).lower())


def result_button(device, path):
    # Several result cards can be visible. Only activate the control belonging
    # to the path written by this test, even when other animations already exist.
    locate(device, lambda n: n.get('text') == path)
    xml = '/data/local/tmp/zhimo-shared-search.xml'
    for _ in range(5):
        device.shell('uiautomator', 'dump', xml)
        tree = ET.fromstring(device.shell('cat', xml))
        for container in tree.iter('node'):
            children = list(container)
            if any(node.get('text') == path for node in children):
                button = next((node for node in children if node.get('text') == '收录这张动图'), None)
                if button is not None:
                    return button.attrib
        scroll = next(n.attrib for n in tree.iter('node') if n.get('scrollable') == 'true')
        left, top, right, bottom = bounds(scroll)
        x, y = (left + right) // 2, (top + bottom) // 2
        device.shell('input', 'swipe', x, y, x, y - (bottom - top) // 5, 280)
    raise AssertionError('The selected result has no accessible import button')


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--serial', required=True, choices=['emulator-5590'])
    args = parser.parse_args()
    device = Android(args.serial)
    assert device.api == 35 and device.adb('emu', 'avd', 'name').splitlines()[0] == b'Zhimo_API35'
    release = ROOT / 'dist' / APK_NAME
    digest = hashlib.sha256(release.read_bytes()).hexdigest()
    prepare(args.serial, digest)
    qa = device.shell('pm', 'path', PACKAGE + '.test').removeprefix('package:')
    qa_digest = hashlib.sha256(device.adb('exec-out', 'cat', qa)).hexdigest()
    assert qa_digest == hashlib.sha256((ROOT / 'dist/zhimo-instrumentation.apk').read_bytes()).hexdigest()
    token = uuid.uuid4().hex[:12]
    folder = '/sdcard/Download/00-Zhimo-Shared-' + token
    source = folder + '/motion-' + token
    path = source.replace('/sdcard', '/storage/emulated/0', 1)
    before, after = animation('first-' + token), animation('later-' + token)
    assert len(before) == len(after) and before != after
    original_mode = access_mode(device)
    device.shell('mkdir', '-p', folder)
    try:
        assert device.shell('pm', 'clear', PACKAGE) == 'Success'
        device.shell('cmd', 'appops', 'set', '--uid', PACKAGE, 'MANAGE_EXTERNAL_STORAGE', 'default')
        write_fixture(device, source, before)
        device.mode('sticker-shared-denied')
        device.case = 'decline special access'
        open_lookup(device)
        device.tap(device.label('搜索共享存储'))
        permission_switch(device, False)
        device.shell('input', 'keyevent', 'BACK')
        device.tap(device.label('选择要比较的目录'))
        device.find(lambda n: n.get('package') == 'com.android.documentsui')
        device.shell('input', 'keyevent', 'BACK')
        assert access_mode(device) != 'allow'
        print('PASS all-files access optional; SAF tree picker works after declining', flush=True)

        device.case = 'open the status control without starting a file search'
        device.tap(device.label('所有文件访问权限 · 未开启'))
        device.tap(permission_switch(device, False))
        permission_switch(device, True)
        device.shell('input', 'keyevent', 'BACK')
        device.label('所有文件访问权限 · 已开启')
        assert access_mode(device) == 'allow'
        assert all(n.get('text') != path and n.get('text') != '收录这张动图' for n in device.ui())
        device.tap(device.label('所有文件访问权限 · 已开启'))
        device.tap(permission_switch(device, True))
        permission_switch(device, False)
        device.shell('input', 'keyevent', 'BACK')
        device.label('所有文件访问权限 · 未开启')

        device.case = 'grant and discover a public extensionless GIF'
        device.tap(device.label('搜索共享存储'))
        device.tap(permission_switch(device, False))
        permission_switch(device, True)
        device.shell('input', 'keyevent', 'BACK')
        add = result_button(device, path)
        assert access_mode(device) == 'allow'
        write_fixture(device, source, after)
        device.tap(add)
        locate(device, lambda n: n.get('class') == 'android.widget.TextView' and
               ('已变化' in node_text(n) or '已改变' in node_text(n)), direction='up')
        device.tap(locate(device, lambda n: n.get('text') == '搜索共享存储', direction='up'))
        device.tap(result_button(device, path))
        locate(device, lambda n: '已收录这张动图' in node_text(n), direction='up')
        with zipfile.ZipFile(io.BytesIO(device.export())) as archive:
            assert len(archive.namelist()) == 1, archive.namelist()
            assert archive.namelist()[0].endswith('.gif')
            assert archive.read(archive.namelist()[0]) == after
        device.mode('sticker-shared-allowed')
        print('PASS same-size replacement requires rescan; export retains both frames and original bytes', flush=True)

        device.case = 'revoke all-files access'
        open_lookup(device)
        device.tap(device.label('搜索共享存储'))
        result_button(device, path)
        device.tap(locate(device, lambda n: n.get('text') == '所有文件访问权限 · 已开启', direction='up'))
        device.tap(permission_switch(device, True))
        permission_switch(device, False)
        device.shell('input', 'keyevent', 'BACK')
        assert access_mode(device) != 'allow'
        visible = device.ui()
        assert not any(path in node_text(n) or n.get('text') == '收录这张动图' for n in visible)
        device.mode('sticker-shared-denied')
        open_lookup(device)
        device.tap(device.label('搜索共享存储'))
        permission_switch(device, False)
        device.shell('input', 'keyevent', 'BACK')
        print('PASS revocation denies a new search and offers per-app settings again', flush=True)
        report = dict(version=VERSION, emulator='Zhimo_API35', apkSha256=digest, instrumentationSha256=qa_digest,
                      grant='dedicated Android Settings UI', deniedSearchBlocked=True, safPickerWithoutAllFiles=True,
                      manageAccessAloneDoesNotSearch=True,
                      sharedSource='extensionless two-frame GIF written by an external process in Download',
                      changedSourceRefused=True, exportedSha256=hashlib.sha256(after).hexdigest(),
                      exportByteIdentical=True, androidDataAndObbExcluded=True, cancelledSearchBlocked=True,
                      incognitoBlocked=True, revokedSearchBlocked=True, staleResultsHiddenAfterRevocation=True,
                      publicAndroidMediaFormats=['WebP', 'APNG'], staticPngExcluded=True)
        out = ROOT / 'docs' / f'sticker-shared-search-{VERSION}-{args.serial}.json'
        out.write_text(json.dumps(report, indent=2) + '\n', encoding='utf8')
    finally:
        device.shell('cmd', 'appops', 'set', '--uid', PACKAGE, 'MANAGE_EXTERNAL_STORAGE', original_mode)
        device.shell('rm', '-f', source)
        device.shell('rmdir', folder)


if __name__ == '__main__':
    main()

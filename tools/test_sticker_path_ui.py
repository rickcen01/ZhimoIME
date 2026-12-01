"""Verify a real SAF grant, a folder change and a byte-identical GIF export on an isolated API 35 AVD."""
import argparse
import hashlib
import io
import json
import re
import subprocess
import time
import uuid

from PIL import Image

from build_config import APK_NAME, ROOT, VERSION
from test_screen_collection import ADB, Android, PACKAGE


def animation(marker):
    original = io.BytesIO()
    frames = [Image.new('RGB', (12, 9), color) for color in ('#dd2211', '#1155dd')]
    frames[0].save(original, format='GIF', save_all=True, append_images=frames[1:],
                   duration=[90, 120], loop=0, comment=marker.encode('ascii'))
    with Image.open(io.BytesIO(original.getvalue())) as decoded:
        assert decoded.format == 'GIF' and decoded.n_frames == 2
    return original.getvalue()


def node_text(node):
    return node.get('text', '') + ' ' + node.get('content-desc', '')


def pick_directory(device, name):
    device.find(lambda n: n.get('package') == 'com.android.documentsui')
    model = device.shell('getprop', 'ro.product.model')
    nodes = device.ui()
    crumbs = [n for n in nodes if n.get('resource-id', '').endswith('/breadcrumb_text')]
    for crumb in crumbs:
        if crumb.get('text') == name:
            if crumb != crumbs[-1]:
                device.tap(crumb)
                device.find(lambda n: 'Files in ' + name in node_text(n) or 'Files on ' + name in node_text(n))
            return
    if not any(n.get('text') == name for n in nodes):
        # The local-only tree picker can have a single root and no drawer.
        drive_names = (model, 'Internal storage', 'Internal shared storage', '内部存储空间')
        drive = next((n for n in nodes if n.get('resource-id', '').endswith('/breadcrumb_text')
                      and n.get('text') in drive_names), None)
        if drive is None:
            device.tap(device.find(lambda n: n.get('content-desc') in ('Show roots', '显示根目录', '显示根位置')
                                   or n.get('resource-id', '').endswith('/action_menu_roots')))
            drive = device.find(lambda n: n.get('text') in drive_names)
        device.tap(drive)
    device.tap(device.label(name))


def write_fixture(device, path, data):
    # The producer writes only into a disposable emulator's public test folder, outside Zhimo.
    subprocess.run([ADB, '-s', device.serial, 'shell', 'cat > ' + path], input=data, check=True, timeout=15)


def confirm_tree(device):
    device.tap(device.find(lambda n: n.get('resource-id', '').endswith('/action_menu_select')
                           or n.get('text', '').casefold() in ('use this folder', '使用此文件夹')))
    device.tap(device.find(lambda n: n.get('resource-id') == 'android:id/button1'
                           or n.get('text', '').casefold() in ('allow', '允许')))


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--serial', required=True)
    serial = parser.parse_args().serial
    if not re.fullmatch(r'emulator-[0-9]+', serial):
        raise SystemExit('Only a dedicated Zhimo emulator is supported')
    reply = subprocess.check_output([ADB, '-s', serial, 'emu', 'avd', 'name'], text=True, timeout=15)
    if reply.splitlines()[0].strip() != 'Zhimo_API35':
        raise SystemExit('Expected Zhimo_API35')
    device = Android(serial)
    assert device.api == 35
    release = (ROOT / 'dist' / APK_NAME).read_bytes()
    digest = hashlib.sha256(release).hexdigest()
    installed = device.shell('pm', 'path', PACKAGE).removeprefix('package:')
    assert installed.startswith('/data/app/') and device.shell('sha256sum', installed).split()[0] == digest
    token = uuid.uuid4().hex[:12]
    folder = '00-Zhimo-Path-' + token
    leaf = 'motion-' + token
    base = '/sdcard/' + folder
    existing = base + '/before-adding'
    source = base + '/chat-like/' + leaf
    exported = base + '/' + leaf + '.gif'
    another = 'next-' + token + '.gif'
    future = base + '/chat-like/' + another
    enrolled = False
    original_auto = False
    data = animation(token)
    device.shell('mkdir', '-p', base + '/chat-like')
    try:
        write_fixture(device, existing, animation('before-' + token))
        device.case = 'open folder comparison from library'
        device.shell('am', 'start', '-W', '-f', '0x10008000', '-n', PACKAGE + '/.StickerActivity')
        auto = device.find(lambda n: n.get('class') == 'android.widget.Button' and '自动收录' in node_text(n))
        original_auto = '· 开' in node_text(auto)
        device.tap(auto)
        device.tap(device.label('查找动图目录'))
        device.tap(device.label('选择要比较的目录'))
        print('Selecting a temporary comparison folder in DocumentsUI', flush=True)
        pick_directory(device, folder)
        confirm_tree(device)
        device.label('查看变化', enabled=True)
        print('Baseline complete, writing a synthetic animated GIF from another process', flush=True)
        device.case = 'compare after external write'
        device.shell('am', 'start', '-W', '-a', 'android.settings.SETTINGS')
        write_fixture(device, source, data)
        device.shell('input', 'keyevent', 'BACK')
        device.tap(device.label('查看变化', enabled=True))
        shown_path = '/storage/emulated/0/' + folder + '/chat-like/' + leaf
        device.find(lambda n: shown_path in node_text(n))
        assert 'before-adding' not in ' '.join(node_text(n) for n in device.ui())
        device.tap(device.label('收录这张动图'))
        device.find(lambda n: '已收录这张动图' in node_text(n))
        device.case = 'explicitly enroll the discovered subfolder'
        device.tap(device.label('长期收录所在目录'))
        device.tap(device.label('选择并启用'))
        device.find(lambda n: n.get('text') == 'chat-like' and n.get('resource-id', '').endswith('/breadcrumb_text'))
        device.label(folder)
        confirm_tree(device)
        device.label('已授权自动收录该目录')
        enrolled = True
        write_fixture(device, future, animation('future-' + token))
        print('Original collected. Checking automatic import and single-file export', flush=True)
        device.case = 'export from sticker library'
        device.tap(device.label('返回表情包'))
        device.label('表情包 ' + another)
        device.tap(device.label('表情包 ' + leaf + '.gif'))
        device.tap(device.label('导出原文件'))
        pick_directory(device, folder)
        device.tap(device.find(lambda n: n.get('resource-id', '').endswith('/button_save')
                               or n.get('text', '').casefold() in ('save', '保存')))
        deadline = time.monotonic() + 15
        while time.monotonic() < deadline and device.shell('test', '-s', exported, '&&', 'echo', 'ready', check=False) != 'ready':
            time.sleep(.2)
        saved = device.adb('exec-out', 'cat', exported)
        assert saved == data, 'Exported bytes differ from the original animation'
        report = {'version': VERSION, 'avd': 'Zhimo_API35', 'apkSha256': digest, 'frames': 2,
                  'sourceFilenameExtension': '', 'sourceAndExportSha256': hashlib.sha256(data).hexdigest(),
                  'fullSharedStoragePathVisible': True, 'unchangedFileExcluded': True,
                  'exportedViaCreateDocument': True, 'selectedExactSubfolderInSystemPicker': True,
                  'laterFileImportedOnLibraryOpen': True, 'producer': 'synthetic external writer'}
        (ROOT / 'docs' / f'sticker-path-ui-{VERSION}-{serial}.json').write_text(
            json.dumps(report, indent=2) + '\n', encoding='utf-8')
        print('PASS external two-frame GIF path, unchanged baseline and byte-identical user export', flush=True)
    finally:
        try:
            if enrolled:
                device.shell('am', 'start', '-W', '-f', '0x10008000', '-n', PACKAGE + '/.StickerActivity')
                device.tap(device.label('自动收录 · 开'))
                device.tap(device.find(lambda n: '移除 · ' in node_text(n) and folder + '/chat-like' in node_text(n)))
                if not original_auto:
                    device.tap(device.find(lambda n: n.get('class') == 'android.widget.Switch' and
                                           '自动收录表情' in node_text(n) and n.get('checked') == 'true'))
                device.tap(device.label('完成'))
        finally:
            device.shell('rm', '-f', existing, source, exported, future, check=False)
            device.shell('rmdir', base + '/chat-like', base, check=False)


if __name__ == '__main__':
    main()

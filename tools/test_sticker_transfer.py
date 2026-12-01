"""Exercise Android consent, rich content, the system chooser and a real ZIP on two isolated AVDs."""
import argparse
import hashlib
import json
import subprocess
import zipfile
from pathlib import Path

from build_config import APK_NAME, ROOT, VERSION


ADB = Path(r'C:\Users\11\AppData\Local\SGMBuild\adb\platform-tools\adb.exe')
WORK = Path(r'C:\Users\11\AppData\Local\BuildTestArchive\Work') / ('zhimo-transfer-' + VERSION)
REMOTE = '/sdcard/Android/data/dev.zhimo.ime.test/files/'
APK = ROOT / 'dist' / APK_NAME
SOURCE = 'emulator-5580'
DESTINATION = 'emulator-5582'


def adb(serial, *args):
    return subprocess.check_output([ADB, '-s', serial, *map(str, args)], timeout=180)


def instrument(serial, mode, name):
    result = adb(serial, 'shell', 'am', 'instrument', '-w', '-r', '-e', 'mode', mode,
                 'dev.zhimo.ime.test/dev.zhimo.ime.' + name)
    output = result.decode('utf8', 'replace').replace('\r', '').strip() + '\n'
    print(mode, output[-600:], flush=True)
    assert 'INSTRUMENTATION_CODE: -1' in output and 'FAIL ' not in output, output
    folder = ROOT / 'docs' / ('verification-' + VERSION + '-' + serial)
    folder.mkdir(exist_ok=True)
    (folder / (mode + '.txt')).write_text(output, encoding='utf8')


def prepare(serial, digest):
    for package in [APK, ROOT / 'dist' / 'zhimo-instrumentation.apk']:
        adb(serial, 'install', '-r', package)
    location = adb(serial, 'shell', 'pm', 'path', 'dev.zhimo.ime').decode().strip().removeprefix('package:')
    assert hashlib.sha256(adb(serial, 'exec-out', 'cat', location)).hexdigest() == digest
    adb(serial, 'shell', 'ime', 'enable', 'dev.zhimo.ime/.ZhimoService')
    adb(serial, 'shell', 'ime', 'set', 'dev.zhimo.ime/.ZhimoService')
    adb(serial, 'shell', 'am', 'start', '-W', '-n', 'dev.zhimo.ime.test/dev.zhimo.ime.TestEditorActivity')


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('--stage', choices=['source', 'destination', 'fallback', 'all'], default='all')
    stage = parser.parse_args().stage
    WORK.mkdir(parents=True, exist_ok=True)
    transfer = WORK / 'stickers.zip'
    receipt = WORK / 'source-receipt.json'
    digest = hashlib.sha256(APK.read_bytes()).hexdigest()
    if stage == 'fallback':
        prepare(SOURCE, digest)
        instrument(SOURCE, 'sticker-share-fallback', 'UiSmokeInstrumentation')
        return
    if stage in ('source', 'all'):
        prepare(SOURCE, digest)
        instrument(SOURCE, 'auto-setup-clear', 'SmokeInstrumentation')
        instrument(SOURCE, 'daily-media', 'UiSmokeInstrumentation')
        instrument(SOURCE, 'sticker-share-fallback', 'UiSmokeInstrumentation')
        instrument(SOURCE, 'sticker-export', 'SmokeInstrumentation')
        adb(SOURCE, 'pull', REMOTE + transfer.name, transfer)
        receipt.write_text(json.dumps({'apk': digest, 'zip': hashlib.sha256(transfer.read_bytes()).hexdigest()}), encoding='utf8')
    if stage in ('destination', 'all'):
        expected = json.loads(receipt.read_bytes())
        assert expected == {'apk': digest, 'zip': hashlib.sha256(transfer.read_bytes()).hexdigest()}
        prepare(DESTINATION, digest)
        adb(DESTINATION, 'shell', 'mkdir', '-p', REMOTE)
        adb(DESTINATION, 'push', transfer, REMOTE + transfer.name)
        instrument(DESTINATION, 'sticker-import', 'SmokeInstrumentation')
        instrument(DESTINATION, 'transferred-media', 'UiSmokeInstrumentation')
        with zipfile.ZipFile(transfer) as archive:
            members = archive.namelist()
            assert len(members) == 1 and members[0].endswith('.gif')
            data = archive.read(members[0])
        gif_digest = hashlib.sha256(data).hexdigest()
        assert gif_digest in members[0] and b'NETSCAPE2.0' in data
        record = dict(apkSha256=digest, source='Android 15', destination='Android 8', animatedGifSha256=gif_digest,
                      androidShareImport=True, byteIdenticalCommit=True, systemChooserDelivery=True,
                      zipTransfer=True, duplicateSkipped=True, encryptedFilePaste=True)
        (ROOT / 'docs' / ('sticker-transfer-' + VERSION + '.json')).write_text(
            json.dumps(record, indent=2) + '\n', encoding='utf8')


if __name__ == '__main__':
    main()

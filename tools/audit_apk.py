"""Check the delivered APK's permissions, packaged models, JNI ABI and test-code exclusion."""
from pathlib import Path
import hashlib
import json
import os
import re
import shutil
import struct
import subprocess
import zipfile
from build_config import APK_NAME, UPDATER_NAME

ROOT = Path(__file__).resolve().parents[1]
WORK = Path(os.environ.get('ZHIMO_WORK', r'C:\Users\11\AppData\Local\BuildTestArchive\Work\zhimo-build'))
SDK = Path(os.environ.get('ANDROID_HOME', r'C:\Users\11\AppData\Local\SGMBuild\sdk'))
APK = ROOT / 'dist' / APK_NAME
copy = WORK / 'audit.apk'; shutil.copy2(APK, copy)
aapt = SDK / 'build-tools/35.0.0/aapt2.exe'
permissions = subprocess.check_output([str(aapt), 'dump', 'permissions', str(copy)], text=True)
assert 'uses-permission:' not in permissions, permissions
def checked_manifest(package):
    tree = subprocess.check_output([str(aapt), 'dump', 'xmltree', str(package), '--file', 'AndroidManifest.xml'], text=True)
    assert tree.count('E: uses-sdk (') == 1, 'Expected one SDK declaration'
    assert tree.index('E: uses-sdk (') < tree.index('E: application ('), 'SDK must precede application to avoid legacy screen limits'
    return tree

manifest = checked_manifest(copy)
assert 'INTERNET' not in manifest and 'SmokeInstrumentation' not in manifest and 'TestEditorActivity' not in manifest
assert 'BIND_INPUT_METHOD' in manifest
assert re.search(r'allowBackup[^\n]*=false', manifest), 'Backup must be disabled'
assert re.search(r'fullBackupContent[^\n]*=false', manifest), 'Legacy backup must be disabled'
checked = []
with zipfile.ZipFile(APK) as bundle:
    assert bundle.getinfo('resources.arsc').compress_type == zipfile.ZIP_STORED
    dex = bundle.read('classes.dex')
    for excluded in [b'SmokeInstrumentation', b'TestEditorActivity', b'DailyChecks', b'UpgradeInstrumentation', b'Evaluation;', b'ClipboardChecks', b'java/net/Socket', b'ZhimoQA',
                     b'setPrimaryClip', b'clearPrimaryClip', b'addPrimaryClipChangedListener', b'coerceToText']:
        assert excluded not in dex, 'Unexpected production dependency: ' + str(excluded)
    assert b'getPrimaryClip' in dex and b'clipboard.zcv' in dex and 'E: provider (' not in manifest
    for line in bundle.read('assets/MANIFEST.sha256').decode().splitlines():
        digest, name = line.split()
        if name in ['emoji.txt', 'sime.ft.dict.txt']: continue
        assert hashlib.sha256(bundle.read('assets/' + name)).hexdigest() == digest, name
        checked.append(name)
    for abi in ['arm64-v8a', 'x86_64']:
        name = 'lib/' + abi + '/libzhimo.so'
        assert bundle.getinfo(name).compress_type == zipfile.ZIP_STORED
        binary = bundle.read(name)
        assert binary[:4] == b'\x7fELF'
        assert binary[4:6] == b'\x02\x01', 'Expected little-endian ELF64'
        phoff = struct.unpack_from('<Q', binary, 32)[0]
        phentsize, phnum = struct.unpack_from('<HH', binary, 54)
        loads = [struct.unpack_from('<IIQQQQQQ', binary, phoff + i * phentsize) for i in range(phnum)]
        loads = [header for header in loads if header[0] == 1]
        assert loads and all(header[7] >= 16384 and header[2] % 16384 == header[3] % 16384 for header in loads), abi
    assert not any(x.startswith('assets/') and ('sentences.txt' in x or 'memory.zmv' in x) for x in bundle.namelist())
subprocess.run([str(SDK / 'build-tools/35.0.0/zipalign.exe'), '-c', '-P', '16', '4', str(copy)], check=True)
report = {'apk': APK.name, 'sha256': hashlib.sha256(APK.read_bytes()).hexdigest(), 'bytes': APK.stat().st_size,
          'requestedPermissions': [], 'backupDisabled': True, 'clipboardSystemWriteOrListenerRefs': [],
          'keyboardContentProviders': [], 'abis': ['arm64-v8a', 'x86_64'],
          'modelSha256Verified': checked, 'testCodeExcluded': True, 'zipAlignment16KB': True,
          'nativeSegmentAlignment16KB': True}
updater = ROOT / 'dist' / UPDATER_NAME
update_copy = WORK / 'audit-updater.apk'
shutil.copy2(updater, update_copy)
checked_manifest(update_copy)
update_permissions = subprocess.check_output([str(aapt), 'dump', 'permissions', str(update_copy)], text=True)
permissions = set(re.findall(r"uses-permission: name='([^']+)'", update_permissions))
assert permissions == {'android.permission.INTERNET', 'android.permission.ACCESS_NETWORK_STATE',
                       'android.permission.RECEIVE_BOOT_COMPLETED', 'android.permission.REQUEST_INSTALL_PACKAGES',
                       'dev.zhimo.ime.permission.PUBLISH_HOTWORDS'}, update_permissions
with zipfile.ZipFile(updater) as archive:
    dex = archive.read('classes.dex')
    assert b'https://solarhell.github.io/hot-search-crawler/latest.json' in dex
    assert b'https://raw.githubusercontent.com/rickcen01/ZhimoIME/main/updates/android.json' in dex
    assert all(blocked not in dex for blocked in [b'MemoryVault', b'PrivateClipboard', b'clipboard.zcv', b'InputConnection', b'ClipboardManager', b'WebView', b'getTextBeforeCursor'])
assert 'dev.zhimo.ime.permission.PUBLISH_HOTWORDS' in manifest
jdk = Path(os.environ.get('JAVA_HOME', r'C:\Users\11\AppData\Local\SGMBuild\jdk\jdk-17.0.21.1+2'))
def signer(path):
    details = subprocess.check_output([str(jdk/'bin/java.exe'), '-jar', str(aapt.parent/'lib/apksigner.jar'),
                                       'verify', '--print-certs', str(path)], text=True)
    return re.search(r'certificate SHA-256 digest: ([a-f0-9]{64})', details)[1]
assert signer(copy) == signer(update_copy)
report.update(sdkBeforeApplicationInBoth=True, signerSha256=signer(copy), updater=updater.name, updaterSha256=hashlib.sha256(updater.read_bytes()).hexdigest(),
              updaterPermissions=sorted(permissions))
(ROOT / 'docs/apk-audit.json').write_text(json.dumps(report, ensure_ascii=False, indent=2), encoding='utf-8')
(ROOT / 'docs/apk-manifest.txt').write_text(manifest, encoding='utf-8')
print(json.dumps(report, ensure_ascii=False, indent=2))

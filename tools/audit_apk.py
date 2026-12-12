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
from build_config import APK_NAME, UPDATER_NAME, VERSION_CODE
from sign_release import keyboard_permissions

ROOT = Path(__file__).resolve().parents[1]
WORK = Path(os.environ.get('ZHIMO_WORK', r'C:\Users\11\AppData\Local\BuildTestArchive\Work\zhimo-build'))
SDK = Path(os.environ.get('ANDROID_HOME', r'C:\Users\11\AppData\Local\SGMBuild\sdk'))
APK = ROOT / 'dist' / APK_NAME
copy = WORK / 'audit.apk'; shutil.copy2(APK, copy)
aapt = SDK / 'build-tools/35.0.0/aapt2.exe'
permissions = subprocess.check_output([str(aapt), 'dump', 'permissions', str(copy)], text=True)
requested = set(re.findall(r"uses-permission: name='([^']+)'", permissions))
assert requested == keyboard_permissions(int(VERSION_CODE)), requested
def checked_manifest(package):
    tree = subprocess.check_output([str(aapt), 'dump', 'xmltree', str(package), '--file', 'AndroidManifest.xml'], text=True)
    assert tree.count('E: uses-sdk (') == 1, 'Expected one SDK declaration'
    assert tree.index('E: uses-sdk (') < tree.index('E: application ('), 'SDK must precede application to avoid legacy screen limits'
    return tree

manifest = checked_manifest(copy)
if int(VERSION_CODE) >= 23:
    activities = [part.split('E:', 1)[0] for part in manifest.split('E: activity (')[1:]]
    lookup = next(part for part in activities if '.StickerPathActivity"' in part)
    assert re.search(r'exported[^\n]*=false', lookup), 'Shared storage search must be launched inside Zhimo'
if int(VERSION_CODE) >= 18:
    declarations = [part.split('E:', 1)[0] for part in manifest.split('E: uses-permission (')[1:]]
    legacy_read = next(p for p in declarations if 'android.permission.READ_EXTERNAL_STORAGE' in p)
    assert re.search(r'maxSdkVersion[^\n]*=32\b', legacy_read), 'Legacy storage access must end at API 32'
assert 'SmokeInstrumentation' not in manifest and 'TestEditorActivity' not in manifest
assert 'BIND_INPUT_METHOD' in manifest
assert 'android.permission.BIND_QUICK_SETTINGS_TILE' in manifest
services = [part.split('E:', 1)[0] for part in manifest.split('E: service (')[1:]]
screen = next(part for part in services if '.CaptureService"' in part)
assert re.search(r'exported[^\n]*=false', screen) and 'foregroundServiceType' in screen
assert 'android.permission.BIND_ACCESSIBILITY_SERVICE' not in manifest
assert re.search(r'allowBackup[^\n]*=false', manifest), 'Backup must be disabled'
assert re.search(r'fullBackupContent[^\n]*=false', manifest), 'Legacy backup must be disabled'
checked = []
with zipfile.ZipFile(APK) as bundle:
    assert bundle.getinfo('resources.arsc').compress_type == zipfile.ZIP_STORED
    sound_samples = {}
    for since, filename, field in [(25, 'delete_tick.wav', 'deleteRepeatSample'), (30, 'key_click.wav', 'keyClickSample')]:
        if int(VERSION_CODE) < since:
            continue
        tone = bundle.getinfo('res/raw/' + filename)
        assert tone.compress_type == zipfile.ZIP_STORED, 'SoundPool requires an uncompressed raw resource'
        packaged_tone = bundle.read(tone)
        assert packaged_tone == (ROOT / 'app/src/main/res/raw' / filename).read_bytes()
        sound_samples[field] = {'file': tone.filename, 'bytes': tone.file_size, 'stored': True,
                                'sha256': hashlib.sha256(packaged_tone).hexdigest()}
    dex = bundle.read('classes.dex')
    community = json.loads(bundle.read('assets/community-lexicon.json'))
    extended = json.loads(bundle.read('assets/extended-lexicon.json'))
    assert extended == json.loads((ROOT / 'updates/extended-lexicon.json').read_bytes())
    assert 0 < extended['uniqueWords'] <= extended['entries'] and len(extended['parts']) > 0
    assert not any(name.startswith('assets/extended-lexicon/') or name.endswith('.sqlite') for name in bundle.namelist())
    assert community == json.loads((ROOT / 'updates/community-lexicon.json').read_bytes())
    english = bundle.read('assets/english.trie.gz')
    assert english == (ROOT / 'app/src/main/assets/english.trie.gz').read_bytes()
    assert hashlib.sha256(english).hexdigest() == 'ca149c4ad6bc5bae736eedca4d18a5d10ec1a874715d471a3b650ccc6338723f'
    community_bytes = bundle.read('assets/community-lexicon.tsv.gz')
    assert len(community_bytes) == community['bytes'] and hashlib.sha256(community_bytes).hexdigest() == community['sha256']
    for excluded in [b'SmokeInstrumentation', b'TestEditorActivity', b'QaMedia;', b'QaShareReceiver;', b'UpdateSourceChecks;', b'UpgradeInstrumentation', b'Evaluation;', b'ClipboardChecks', b'java/net/Socket', b'ZhimoQA',
                     b'coerceToText', b'android/webkit/WebView']:
        assert excluded not in dex, 'Unexpected production dependency: ' + str(excluded)
    assert b'https://solarhell.github.io/hot-search-crawler/latest.json' in dex
    assert b'https://raw.githubusercontent.com/rickcen01/ZhimoIME/main/updates/android-single.json' in dex
    assert b'https://gitlab.com/api/v4/projects/rickcen01%2FZhimoIME/repository/files/' in dex
    assert b'addPrimaryClipChangedListener' in dex and b'clearPrimaryClip' in dex
    assert b'getPrimaryClip' in dex and b'clipboard.zcv' in dex and b'private-clips' in dex
    providers = [part.split('E:', 1)[0] for part in manifest.split('E: provider (')[1:]]
    assert len(providers) == 2
    provider = next(p for p in providers if 'dev.zhimo.ime.media' in p)
    assert re.search(r'exported[^\n]*=false', provider)
    assert re.search(r'grantUriPermissions[^\n]*=true', provider) and b'commitContent' in dex
    picker = next(p for p in providers if 'dev.zhimo.ime.stickers.documents' in p)
    assert 'android.permission.MANAGE_DOCUMENTS' in picker and re.search(r'exported[^\n]*=true', picker)
    assert re.search(r'grantUriPermissions[^\n]*=true', picker) and 'android.content.action.DOCUMENTS_PROVIDER' in manifest
    for line in bundle.read('assets/MANIFEST.sha256').decode().splitlines():
        digest, name = line.split()
        if name in ['emoji.txt', 'sime.ft.dict.txt']: continue
        assert hashlib.sha256(bundle.read('assets/' + name)).hexdigest() == digest, name
        checked.append(name)
    for language, expected in {
            'chi_sim': 'a5fcb6f0db1e1d6d8522f39db4e848f05984669172e584e8d76b6b3141e1f730',
            'eng': '7d4322bd2a7749724879683fc3912cb542f19906c83bcc1a52132556427170b2'}.items():
        name = 'ocr/' + language + '.traineddata'
        assert hashlib.sha256(bundle.read('assets/' + name)).hexdigest() == expected
        checked.append(name)
    libraries = {f'lib/{abi}/{library}.so' for abi in ('arm64-v8a', 'x86_64')
                 for library in ('libzhimo', 'libjpeg', 'libpngx', 'libleptonica', 'libtesseract')}
    assert {name for name in bundle.namelist() if name.endswith('.so')} == libraries
    for name in sorted(libraries):
        assert bundle.getinfo(name).compress_type == zipfile.ZIP_STORED
        binary = bundle.read(name)
        assert binary[:4] == b'\x7fELF'
        assert binary[4:6] == b'\x02\x01', 'Expected little-endian ELF64'
        phoff = struct.unpack_from('<Q', binary, 32)[0]
        phentsize, phnum = struct.unpack_from('<HH', binary, 54)
        loads = [struct.unpack_from('<IIQQQQQQ', binary, phoff + i * phentsize) for i in range(phnum)]
        loads = [header for header in loads if header[0] == 1]
        assert loads and all(header[7] >= 16384 and header[2] % 16384 == header[3] % 16384 for header in loads), name
    assert not any(x.startswith('assets/') and ('sentences.txt' in x or 'memory.zmv' in x) for x in bundle.namelist())
subprocess.run([str(SDK / 'build-tools/35.0.0/zipalign.exe'), '-c', '-P', '16', '4', str(copy)], check=True)
report = {'apk': APK.name, 'sha256': hashlib.sha256(APK.read_bytes()).hexdigest(), 'bytes': APK.stat().st_size,
          'requestedPermissions': sorted(requested), 'backupDisabled': True, 'clipboardAutoCaptureDefault': True, 'clipboardClearAfterSaveDefault': True,
          'clipboardSensitiveCaptureDefault': True,
          'stickerDocumentsProvider': {'authority': 'dev.zhimo.ime.stickers.documents', 'permission': 'android.permission.MANAGE_DOCUMENTS', 'readOnly': True},
          'mediaProvider': {'authority': 'dev.zhimo.ime.media', 'exported': False, 'individualReadGrants': True}, 'abis': ['arm64-v8a', 'x86_64'],
          'modelSha256Verified': checked, 'testCodeExcluded': True, 'zipAlignment16KB': True,
          'nativeSegmentAlignment16KB': True}
report.update(sound_samples)
# Only the public data and release downloaders can open HTTP connections.
network = ROOT / 'app/src/main/java'
preferences = (network/'dev/zhimo/ime/Prefs.java').read_text('utf8')
for setting in ['autoClip', 'clearSystemClip', 'sensitiveClips']:
    assert f'data.getBoolean("{setting}", true)' in preferences, setting
callers = {p.name for p in network.rglob('*.java') if '.openConnection(' in p.read_text('utf8')}
assert callers == {'PublicFeed.java', 'SoftwareRelease.java', 'CommunityFeed.java'}, callers
report['communityLexicon'] = {k: community[k] for k in ['entries', 'sourceCommit', 'sourceDate', 'bytes', 'sha256']}
report['optionalExtendedLexicon'] = {k: extended[k] for k in ['entries','uniqueWords','sourceDate','bytes','expandedBytes','sha256']}
for src in (network/'dev/zhimo/hotwords').glob('*.java'):
    assert all(x not in src.read_text('utf8') for x in ['MemoryVault','PrivateClipboard','InputConnection','ClipboardManager','getTextBeforeCursor','getPrimaryClip','StickerLibrary','ClipCipher','MediaProvider','getOutputStream()','setDoOutput(true)']), src
jdk = Path(os.environ.get('JAVA_HOME', r'C:\Users\11\AppData\Local\SGMBuild\jdk\jdk-17.0.21.1+2'))
def signer(path):
    details = subprocess.check_output([str(jdk/'bin/java.exe'), '-jar', str(aapt.parent/'lib/apksigner.jar'),
                                       'verify', '--print-certs', str(path)], text=True)
    return re.search(r'certificate SHA-256 digest: ([a-f0-9]{64})', details)[1]
report['signerSha256'] = signer(copy)
if int(VERSION_CODE) == 11:
    updater = ROOT / 'dist' / UPDATER_NAME
    update_copy = WORK / 'audit-updater.apk'
    shutil.copy2(updater, update_copy)
    checked_manifest(update_copy)
    update_permissions = subprocess.check_output([str(aapt), 'dump', 'permissions', str(update_copy)], text=True)
    permissions = set(re.findall(r"uses-permission: name='([^']+)'", update_permissions))
    assert not permissions, 'Retired updater must have no permissions'
    with zipfile.ZipFile(updater) as archive:
        dex = archive.read('classes.dex')
        assert b'RetireJobs' in dex and b'ClipboardManager' not in dex and b'HttpsURLConnection' not in dex
    assert report['signerSha256'] == signer(update_copy)
    report.update(updater=updater.name, updaterSha256=hashlib.sha256(updater.read_bytes()).hexdigest(),
                  updaterPermissions=sorted(permissions))
(ROOT / 'docs/apk-audit.json').write_text(json.dumps(report, ensure_ascii=False, indent=2), encoding='utf-8')
(ROOT / 'docs/apk-manifest.txt').write_text(manifest, encoding='utf-8')
print(json.dumps(report, ensure_ascii=False, indent=2))

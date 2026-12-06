"""Exercise real cross-UID cache writes with synthetic producers on the two dedicated QA AVDs."""
import argparse
import hashlib
import json
import os
from pathlib import Path
from tempfile import TemporaryDirectory
from zipfile import ZipFile

import build
from build_config import APK_NAME, ROOT, VERSION
from test_sticker_transfer import adb, prepare

SOURCES = ('com.tencent.mm', 'com.ss.android.ugc.aweme')
KEYBOARD = 'dev.zhimo.ime'


def fixture_apk(folder, package, sdk):
    manifest = folder / 'AndroidManifest.xml'
    manifest.write_text(f'''<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="{package}">
  <uses-sdk android:minSdkVersion="26" android:targetSdkVersion="{sdk}"/>
  <uses-permission android:name="android.permission.READ_EXTERNAL_STORAGE" android:maxSdkVersion="28"/>
  <uses-permission android:name="android.permission.WRITE_EXTERNAL_STORAGE" android:maxSdkVersion="28"/>
  <queries><package android:name="{KEYBOARD}"/></queries>
  <application android:label="Zhimo synthetic cache writer">
    <provider android:name="dev.zhimo.ime.CacheWriteSource" android:authorities="{package}.zhimo_cache_qa"
              android:exported="true"/>
  </application>
</manifest>
''', encoding='utf8')
    return pack_qa_fixture(folder, package, manifest)


def pack_qa_fixture(folder, package, manifest):
    # Reuse QA bytecode. The caller supplies the manifest for this test-only package.
    platform = Path(os.environ.get('ANDROID_HOME', r'C:\Users\11\AppData\Local\SGMBuild\sdk'))
    jdk = Path(os.environ.get('JAVA_HOME', r'C:\Users\11\AppData\Local\SGMBuild\jdk\jdk-17.0.21.1+2'))
    bt = platform / 'build-tools/35.0.0'
    zip_apk, aligned, output = [folder / (package + suffix) for suffix in ('.zip', '-aligned.apk', '.apk')]
    build.run(bt / ('aapt2' + build.EXE), 'link', '--manifest', manifest, '-I',
              platform / 'platforms/android-35/android.jar', '-o', zip_apk)
    with ZipFile(ROOT / 'dist' / 'zhimo-instrumentation.apk') as qa, ZipFile(zip_apk, 'a') as dest:
        for name in qa.namelist():
            if name.startswith('classes') and name.endswith('.dex'):
                build.zip_member(dest, name, qa.read(name))
    build.run(bt / ('zipalign' + build.EXE), '-f', '4', zip_apk, aligned)
    build.run(jdk / 'bin' / ('java' + build.EXE), '-jar', bt / 'lib/apksigner.jar', 'sign',
              '--ks', build.WORK / 'zhimo-development.p12', '--ks-pass', 'pass:android',
              '--ks-key-alias', 'zhimo-dev', '--out', output, aligned)
    return output


def run_checks(serial, suffix):
    mode = 'sticker-cache-write-' + suffix
    reply = adb(serial, 'shell', 'am', 'instrument', '-w', '-r', '-e', 'mode', mode,
                'dev.zhimo.ime.test/dev.zhimo.ime.SmokeInstrumentation').decode('utf8', 'replace')
    if 'INSTRUMENTATION_CODE: -1' not in reply or 'PASS ' not in reply:
        raise RuntimeError(mode + '\n' + reply)
    message = reply.split('INSTRUMENTATION_RESULT: stream=')[-1].split('INSTRUMENTATION_CODE:')[0].strip()
    print(message, flush=True)
    return message


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--serial', required=True, choices=('emulator-5590', 'emulator-5592'))
    serial = parser.parse_args().serial
    avd = adb(serial, 'emu', 'avd', 'name').decode().splitlines()[0].strip()
    if avd != {'emulator-5590': 'Zhimo_API35', 'emulator-5592': 'Zhimo_API26'}[serial]:
        raise SystemExit('Dedicated Zhimo QA AVD required')
    sdk = int(adb(serial, 'shell', 'getprop', 'ro.build.version.sdk'))
    if sdk not in (26, 35):
        raise SystemExit('Unexpected API level')
    for package in SOURCES:
        if ('package:' + package) in adb(serial, 'shell', 'pm', 'list', 'packages', '-u', package).decode().splitlines():
            raise SystemExit('An existing source package is present; refusing to modify it: ' + package)
    digest = hashlib.sha256((ROOT / 'dist' / APK_NAME).read_bytes()).hexdigest()
    prepare(serial, digest)
    qa_location = adb(serial, 'shell', 'pm', 'path', 'dev.zhimo.ime.test').decode().strip().removeprefix('package:')
    qa_digest = hashlib.sha256(adb(serial, 'exec-out', 'cat', qa_location)).hexdigest()
    read = 'android.permission.' + ('READ_MEDIA_IMAGES' if sdk >= 33 else 'READ_EXTERNAL_STORAGE')
    visual = 'android.permission.READ_MEDIA_VISUAL_USER_SELECTED'
    existing = adb(serial, 'shell', 'dumpsys', 'package', KEYBOARD).decode()
    restore = [perm for perm in (read, visual) if perm + ': granted=true' in existing]
    installed = []
    try:
        with TemporaryDirectory(prefix='zhimo-cache-writer-', dir=build.WORK.parent) as temp:
            for package in SOURCES:
                apk = fixture_apk(Path(temp), package, sdk)
                if b'Success' not in adb(serial, 'install', apk):
                    raise RuntimeError('Failed to install synthetic writer')
                installed.append(package)
                if sdk == 26:
                    adb(serial, 'shell', 'pm', 'grant', package, 'android.permission.READ_EXTERNAL_STORAGE')
                    adb(serial, 'shell', 'pm', 'grant', package, 'android.permission.WRITE_EXTERNAL_STORAGE')
            adb(serial, 'shell', 'pm', 'grant', KEYBOARD, read)
            checks = [run_checks(serial, 'run'), run_checks(serial, 'arm')]
            adb(serial, 'shell', 'pm', 'revoke', KEYBOARD, read)
            if sdk >= 34:
                adb(serial, 'shell', 'pm', 'revoke', KEYBOARD, visual)
            checks.append(run_checks(serial, 'revoked'))
            result = {'version': VERSION, 'avd': avd, 'api': sdk, 'apkSha256': digest,
                      'instrumentationSha256': qa_digest,
                      'sources': 'isolated synthetic packages',
                      'checks': checks}
            target = ROOT / 'docs' / f'sticker-cache-writes-{VERSION}-{serial}.json'
            target.write_text(json.dumps(result, ensure_ascii=False, indent=2) + '\n', encoding='utf8', newline='\n')
    finally:
        for package in installed:
            adb(serial, 'uninstall', package)
        for permission in (read, visual) if sdk >= 34 else (read,):
            action = 'grant' if permission in restore else 'revoke'
            adb(serial, 'shell', 'pm', action, KEYBOARD, permission)


if __name__ == '__main__':
    main()

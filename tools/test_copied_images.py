"""Copy or forward synthetic payloads from a separate app and verify the stored bytes on a QA AVD."""
import argparse
import hashlib
import os
from pathlib import Path
import shutil
import subprocess

from build_config import APK_NAME, ROOT


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--serial', required=True, choices=['emulator-5590', 'emulator-5592'])
    parser.add_argument('--suite', choices=['copy','forward'], default='copy')
    args = parser.parse_args()
    serial = args.serial
    prefix = 'forward-' if args.suite == 'forward' else 'copied-images-'
    sdk = os.environ.get('ANDROID_HOME') or os.environ.get('ANDROID_SDK_ROOT')
    executable = Path(sdk) / 'platform-tools' / ('adb.exe' if os.name == 'nt' else 'adb') if sdk else shutil.which('adb')
    if not executable:
        raise SystemExit('Set ANDROID_HOME or put adb on PATH')

    def adb(*args):
        return subprocess.check_output([executable, '-s', serial, *map(str, args)], timeout=180)

    expected = {'emulator-5590': 'Zhimo_API35', 'emulator-5592': 'Zhimo_API26'}[serial]
    assert adb('emu', 'avd', 'name').decode().splitlines()[0] == expected
    for name, package in [(APK_NAME, 'dev.zhimo.ime'), ('zhimo-instrumentation.apk', 'dev.zhimo.ime.test')]:
        path = ROOT / 'dist' / name
        assert b'Success' in adb('install', '-r', path)
        installed = adb('shell', 'pm', 'path', package).decode().strip().removeprefix('package:')
        assert adb('shell', 'toybox', 'sha256sum', installed).split()[0].decode() == hashlib.sha256(path.read_bytes()).hexdigest()
    adb('shell', 'wm', 'dismiss-keyguard')
    adb('shell', 'ime', 'enable', 'dev.zhimo.ime/.ZhimoService')
    adb('shell', 'ime', 'set', 'dev.zhimo.ime/.ZhimoService')
    for mode, runner in [('setup', 'SmokeInstrumentation'), ('write', 'UiSmokeInstrumentation'), ('verify', 'SmokeInstrumentation')]:
        reply = adb('shell', 'am', 'instrument', '-w', '-r', '-e', 'mode', prefix + mode,
                    'dev.zhimo.ime.test/dev.zhimo.ime.' + runner).decode('utf8', 'replace')
        if 'INSTRUMENTATION_RESULT: stream=PASS' not in reply or 'INSTRUMENTATION_CODE: -1' not in reply:
            raise RuntimeError(reply)
        print(expected, mode, reply.split('INSTRUMENTATION_RESULT: stream=')[-1].splitlines()[0], flush=True)


if __name__ == '__main__':
    main()

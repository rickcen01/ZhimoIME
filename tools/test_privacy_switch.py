"""Exercise the manual/global privacy switch and its separate protected-field policy."""
import argparse
import hashlib
import json
from pathlib import Path

from build_config import APK_NAME, ROOT, VERSION
from test_sticker_transfer import adb, prepare


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--serial', required=True, choices=['emulator-5592'])
    parser.add_argument('--out', type=Path, required=True)
    args = parser.parse_args()
    serial = args.serial
    assert adb(serial, 'emu', 'avd', 'name').decode().splitlines()[0] == 'Zhimo_API26'
    apk = ROOT / 'dist' / APK_NAME
    qa = ROOT / 'dist/zhimo-instrumentation.apk'
    digest = hashlib.sha256(apk.read_bytes()).hexdigest()
    prepare(serial, digest, apk)
    # This dedicated fixture needs an empty vault to distinguish the two acceptances.
    assert b'Success' in adb(serial, 'shell', 'pm', 'clear', 'dev.zhimo.ime')
    adb(serial, 'shell', 'ime', 'enable', 'dev.zhimo.ime/.ZhimoService')
    adb(serial, 'shell', 'ime', 'set', 'dev.zhimo.ime/.ZhimoService')

    def run(mode, name):
        output = adb(serial, 'shell', 'am', 'instrument', '-w', '-r', '-e', 'mode', mode,
                     'dev.zhimo.ime.test/dev.zhimo.ime.' + name).decode('utf8', 'replace').replace(chr(13), '')
        assert 'INSTRUMENTATION_CODE: -1' in output and 'FAIL ' not in output, output
        return output

    ui = run('privacy-toggle', 'UiSmokeInstrumentation')
    settings = run('privacy-settings', 'SmokeInstrumentation')
    assert 'PASS global setting refreshes' in settings
    vault = run('inspect', 'SmokeInstrumentation')
    assert '番茄' in vault and '西瓜' not in vault, vault
    checks = [line.split('stream=PASS ', 1)[1] for line in ui.splitlines()
              if line.startswith('INSTRUMENTATION_STATUS: stream=PASS ')]
    assert sum('hides tools and privacy from the first letter' in check for check in checks) == 6, checks
    assert 'nine-key expanded candidates contain no shortcuts' in checks, checks
    assert 'next-word suggestions have no menu or shield' in checks, checks
    report = dict(version=VERSION, apkSha256=digest, instrumentationSha256=hashlib.sha256(qa.read_bytes()).hexdigest(),
                  avd='Zhimo_API26', checks=checks, settingsRefreshVerified=True, normalWordLearned=True, protectedWordAbsent=True)
    args.out.write_text(json.dumps(report, indent=2, ensure_ascii=False) + chr(10), encoding='utf8')
    print('PASS', len(checks), 'real keyboard privacy scenarios and encrypted vault inspection')


if __name__ == '__main__':
    main()

"""Test the previous public APK -> current APK with encrypted memory on an isolated emulator."""
from pathlib import Path
import argparse
import hashlib
import json
import subprocess
from build_config import ROOT, VERSION, APK_NAME

parser = argparse.ArgumentParser()
parser.add_argument('--serial', default='emulator-5580')
args = parser.parse_args()
if not args.serial.startswith('emulator-'):
    raise SystemExit('Destructive QA fixture is restricted to isolated emulators.')
adb_path = r'C:\Users\11\AppData\Local\SGMBuild\adb\platform-tools\adb.exe'
def adb(*command, check=True):
    result = subprocess.run([adb_path, '-s', args.serial, *map(str, command)], capture_output=True, check=check, timeout=120)
    output = result.stdout.decode('utf-8', errors='replace')
    print(output, flush=True)
    return output

previous = '0.8.0-alpha11'
old = ROOT / 'dist' / f'ZhimoIME-{previous}.apk'
new = ROOT / 'dist' / APK_NAME
assert hashlib.sha256(old.read_bytes()).hexdigest() == '5a619e5961dc94d573edaee41dc610bcbe769c3c5064638f442cb5f1a75af78a'
adb('uninstall', 'dev.zhimo.ime', check=False)
adb('install', old)
adb('install', '-r', ROOT / 'dist/zhimo-instrumentation.apk')
seed = adb('shell', 'am', 'instrument', '-w', '-r', '-e', 'mode', 'seed', 'dev.zhimo.ime.test/dev.zhimo.ime.UpgradeInstrumentation')
assert 'PASS actual APK upgrade seed' in seed and 'FAIL ' not in seed
def clipboard(mode):
    log = adb('shell', 'am', 'instrument', '-w', '-r', '-e', 'mode', mode,
              'dev.zhimo.ime.test/dev.zhimo.ime.SmokeInstrumentation')
    assert 'clipboard storage assertions' in log and 'INSTRUMENTATION_CODE: -1' in log
legacy = adb('shell', 'am', 'instrument', '-w', '-r', '-e', 'mode', 'clipboard-seed-legacy', 'dev.zhimo.ime.test/dev.zhimo.ime.SmokeInstrumentation')
assert 'PASS legacy clipboard seed' in legacy
adb('install', '-r', new)
clipboard('clipboard-reopen')
verify = adb('shell', 'am', 'instrument', '-w', '-r', '-e', 'mode', 'verify', 'dev.zhimo.ime.test/dev.zhimo.ime.UpgradeInstrumentation')
assert 'PASS actual APK upgrade verify' in verify and 'FAIL ' not in verify
report = {'serial': args.serial, 'from': previous, 'to': VERSION,
          'apkSha256': hashlib.sha256(new.read_bytes()).hexdigest(), 'passed': True, 'privateClipboardPreserved': True, 'seed': seed, 'verify': verify}
(ROOT / 'docs' / ('upgrade-' + VERSION + '.json')).write_text(json.dumps(report, ensure_ascii=False, indent=2), encoding='utf-8')

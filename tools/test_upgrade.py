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

previous = '0.3.0-alpha03'
old = ROOT.parents[1] / '10_交付' / f'ZhimoIME-{previous}.apk'
new = ROOT / 'dist' / APK_NAME
assert hashlib.sha256(old.read_bytes()).hexdigest() == '19a2be8ebe0ca2fe7c82c9c8c03e01bbfa98df64b34efc4f16992b8c4b181e09'
adb('uninstall', 'dev.zhimo.ime', check=False)
adb('install', old)
adb('install', '-r', ROOT / 'dist/zhimo-instrumentation.apk')
seed = adb('shell', 'am', 'instrument', '-w', '-r', '-e', 'mode', 'seed', 'dev.zhimo.ime.test/dev.zhimo.ime.UpgradeInstrumentation')
assert 'PASS actual APK upgrade seed' in seed and 'FAIL ' not in seed
adb('install', '-r', new)
verify = adb('shell', 'am', 'instrument', '-w', '-r', '-e', 'mode', 'verify', 'dev.zhimo.ime.test/dev.zhimo.ime.UpgradeInstrumentation')
assert 'PASS actual APK upgrade verify' in verify and 'FAIL ' not in verify
report = {'serial': args.serial, 'from': previous, 'to': VERSION,
          'apkSha256': hashlib.sha256(new.read_bytes()).hexdigest(), 'passed': True, 'seed': seed, 'verify': verify}
(ROOT / 'docs' / ('upgrade-' + VERSION + '.json')).write_text(json.dumps(report, ensure_ascii=False, indent=2), encoding='utf-8')

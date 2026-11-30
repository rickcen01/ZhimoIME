"""Paired offline candidate evaluation on an isolated emulator. No user data is queried."""
import argparse, hashlib, json, subprocess
from build_config import ROOT, VERSION, APK_NAME

parser = argparse.ArgumentParser()
parser.add_argument('--serial', default='emulator-5580')
args = parser.parse_args()
if not args.serial.startswith('emulator-'): raise SystemExit('Use an isolated emulator')
ADB = r'C:\Users\11\AppData\Local\SGMBuild\adb\platform-tools\adb.exe'
def adb(*params):
    return subprocess.check_output([ADB, '-s', args.serial, *map(str, params)], timeout=240).decode('utf-8', errors='replace')
tested = hashlib.sha256((ROOT/'dist'/APK_NAME).read_bytes()).hexdigest()
for name in [APK_NAME, 'zhimo-instrumentation.apk']: print(adb('install', '-r', ROOT/'dist'/name), flush=True)
output = adb('shell','am','instrument','-w','-r','-e','mode','benchmark','dev.zhimo.ime.test/dev.zhimo.ime.SmokeInstrumentation')
if 'INSTRUMENTATION_CODE: -1' not in output: raise RuntimeError(output)
report = json.loads(output.split('EVALUATION_JSON',1)[1].split('END_EVALUATION',1)[0])
report['apkSha256'] = hashlib.sha256((ROOT/'dist'/APK_NAME).read_bytes()).hexdigest()
assert report['apkSha256'] == tested, 'Package changed during verification'
report['serial'] = args.serial
report['androidApi'] = int(adb('shell','getprop','ro.build.version.sdk').strip())
path = ROOT/'docs'/f'evaluation-{VERSION}-{args.serial}.json'
path.write_text(json.dumps(report,ensure_ascii=False,indent=2), encoding='utf-8')
print(json.dumps({'path':str(path),'cases':report['cases'],'groups':report['groups']},ensure_ascii=False,indent=2))

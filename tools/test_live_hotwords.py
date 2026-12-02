"""Exercise the single signed APK, real public HTTPS, and candidate commit on an isolated AVD."""
import argparse
import hashlib
import json
import re
import shlex
import subprocess
import time
from build_config import ROOT, APK_NAME, VERSION

parser = argparse.ArgumentParser()
parser.add_argument('--serial', default='emulator-5580')
args = parser.parse_args()
if not re.fullmatch(r'emulator-[0-9]+', args.serial):
    parser.error('Run the live hotword test on an isolated emulator')
adb_path = r'C:\Users\11\AppData\Local\SGMBuild\adb\platform-tools\adb.exe'
def adb(*command):
    return subprocess.check_output([adb_path, '-s', args.serial, *map(str, command)], timeout=180).decode('utf-8', 'replace')
def instrument(name, mode, **extras):
    command = ['am', 'instrument', '-w', '-r', '-e', 'mode', mode]
    for key, value in extras.items():
        command += ['-e', key, value]
    command.append('dev.zhimo.ime.test/dev.zhimo.ime.' + name)
    output = adb('shell', ' '.join(shlex.quote(x) for x in command))
    if 'INSTRUMENTATION_CODE: -1' not in output or 'FAIL' in output:
        raise RuntimeError(output)
    return output
tested = {name: hashlib.sha256((ROOT/'dist'/name).read_bytes()).hexdigest() for name in [APK_NAME]}
for apk in [APK_NAME, 'zhimo-instrumentation.apk']:
    print(adb('install', '-r', ROOT / 'dist' / apk), flush=True)
adb('shell', 'ime', 'enable', 'dev.zhimo.ime/.ZhimoService')
adb('shell', 'ime', 'set', 'dev.zhimo.ime/.ZhimoService')
instrument('SmokeInstrumentation', 'hot-setup')
print(instrument('UiSmokeInstrumentation', 'hot-fetch'), flush=True)
report = json.loads(instrument('SmokeInstrumentation', 'hot-inspect').split('HOT_JSON')[1].split('END_HOT')[0])
original_airplane = adb('shell','settings','get','global','airplane_mode_on').strip()
try:
    adb('shell','cmd','connectivity','airplane-mode','enable')
    assert adb('shell','settings','get','global','airplane_mode_on').strip() == '1'
    committed = instrument('UiSmokeInstrumentation', 'hot-input', code=','.join(report.pop('probes')))
    report.update(json.loads(committed.split('COMMIT_JSON')[1].split('END_COMMIT')[0]))
    print('Verified offline board selection and privacy fields:', report['code'], flush=True)
finally:
    if original_airplane != '1': adb('shell','cmd','connectivity','airplane-mode','disable')
instrument('UiSmokeInstrumentation','hot-enable')
try:
    instrument('SmokeInstrumentation','hot-reset')
    print(adb('shell','cmd','jobscheduler','run','-f','dev.zhimo.ime','31'), flush=True)
    # Starting instrumentation restarts the IME process. Let the downloader finish
    # and its asynchronous receiver go idle before opening the private snapshot.
    started = time.monotonic()
    while time.monotonic() - started < 40:
        state = adb('shell', 'cmd', 'jobscheduler', 'get-job-state', 'dev.zhimo.ime', '31').split()
        if time.monotonic() - started >= 3 and not {'active', 'pending'}.intersection(state):
            break
        time.sleep(.4)
    adb('shell', 'am', 'wait-for-broadcast-idle')
    for attempt in range(12):
        try:
            instrument('SmokeInstrumentation','hot-inspect')
            break
        except RuntimeError:
            if attempt == 11: raise
            time.sleep(1)
finally:
    instrument('UiSmokeInstrumentation','hot-disable')
screenshot = subprocess.check_output([adb_path,'-s',args.serial,'exec-out','cat',
    '/sdcard/Android/data/dev.zhimo.ime.test/files/hotwords-updated.png'], timeout=20)
assert screenshot.startswith(b'\x89PNG')
(ROOT/'docs/screenshots/hotwords-updated.png').write_bytes(screenshot)
report.update(serial=args.serial, actualDownload=True, offlineCommit=True, scheduledRefresh=True, committedInEditor=True)
for name, apk in [('apkSha256', APK_NAME)]:
    assert tested[apk] == hashlib.sha256((ROOT/'dist'/apk).read_bytes()).hexdigest(), 'Package changed during verification'
    report[name] = tested[apk]
path = ROOT/'docs'/f'live-hotwords-{VERSION}.json'
path.write_text(json.dumps(report, ensure_ascii=False, indent=2), encoding='utf-8')
print(json.dumps(report, ensure_ascii=False))

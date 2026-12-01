"""Run Android integration and real IME UI checks on an isolated emulator only."""
from pathlib import Path
import argparse
import hashlib
import json
import re
import subprocess
from build_config import VERSION, APK_NAME

ROOT = Path(__file__).resolve().parents[1]
ADB = r'C:\Users\11\AppData\Local\SGMBuild\adb\platform-tools\adb.exe'
parser = argparse.ArgumentParser()
parser.add_argument('--serial', default='emulator-5580')
parser.add_argument('--engine-only', action='store_true')
args = parser.parse_args()
if not args.serial.startswith('emulator-'):
    raise SystemExit('This QA fixture resets test memory. Only isolated emulators are allowed.')
REPORT = ROOT / 'docs' / ('verification-' + VERSION + '-' + args.serial)
REPORT.mkdir(parents=True, exist_ok=True)
screenshots = ROOT / ('docs/screenshots' if args.serial == 'emulator-5580' else 'docs/screenshots/' + args.serial)
screenshots.mkdir(exist_ok=True)

def adb(*command):
    output = subprocess.check_output([ADB, '-s', args.serial, *map(str, command)], timeout=180)
    return output.decode('utf-8', errors='replace').replace('\r', '').rstrip() + '\n'

tested = hashlib.sha256((ROOT/'dist'/APK_NAME).read_bytes()).hexdigest()
for package in [APK_NAME, 'zhimo-instrumentation.apk']:
    print(adb('install', '-r', ROOT / 'dist' / package), flush=True)
if not args.engine_only:
    reset = adb('shell', 'am', 'instrument', '-w', '-r', '-e', 'mode', 'auto-reset',
                'dev.zhimo.ime.test/dev.zhimo.ime.SmokeInstrumentation')
    assert 'PASS clipboard fixture ready' in reset
engine = adb('shell', 'am', 'instrument', '-w', '-r', 'dev.zhimo.ime.test/dev.zhimo.ime.SmokeInstrumentation')
(REPORT / 'engine-vault.txt').write_text(engine, encoding='utf-8')
print(engine, flush=True)
assert 'INSTRUMENTATION_CODE: -1' in engine and 'PASS ' in engine and 'FAIL ' not in engine
if args.engine_only:
    print('Engine and Keystore checks completed.', flush=True)
    raise SystemExit(0)
adb('shell', 'ime', 'enable', 'dev.zhimo.ime/.ZhimoService')
adb('shell', 'ime', 'set', 'dev.zhimo.ime/.ZhimoService')
ui = adb('shell', 'am', 'instrument', '-w', '-r', 'dev.zhimo.ime.test/dev.zhimo.ime.UiSmokeInstrumentation')
(REPORT / 'ime-ui.txt').write_text(ui, encoding='utf-8')
print(ui, flush=True)
for name in ['keyboard-pinyin', 'keyboard-t9', 'keyboard-t9-locked', 'keyboard-expanded', 'home'] + (['qa-failure'] if 'FAIL ' in ui else []):
    remote = '/sdcard/Android/data/dev.zhimo.ime.test/files/' + name + '.png'
    data = subprocess.run([ADB, '-s', args.serial, 'exec-out', 'cat', remote], capture_output=True, timeout=15)
    if data.returncode == 0 and data.stdout.startswith(b'\x89PNG'):
        (screenshots / (name + '.png')).write_bytes(data.stdout)
assert 'INSTRUMENTATION_CODE: -1' in ui and 'FAIL ' not in ui
audit = adb('shell', 'am', 'instrument', '-w', '-r', '-e', 'mode', 'inspect',
            'dev.zhimo.ime.test/dev.zhimo.ime.SmokeInstrumentation')
(REPORT / 'memory-audit.txt').write_text(audit, encoding='utf-8')
assert '你好' in audit and '中国' in audit and '谢谢' in audit
for secret in ['shurufa', '输入法', 'ceshi', '测试', 'abc', '123', '西安']:
    assert secret not in audit, 'Sensitive/no-learning text reached memory: ' + secret
print('PASS sensitive fields and manual incognito produced no memory records', flush=True)
cursor = adb('shell', 'am', 'instrument', '-w', '-r', '-e', 'mode', 'cursor',
             'dev.zhimo.ime.test/dev.zhimo.ime.UiSmokeInstrumentation')
(REPORT / 'cursor-transitions.txt').write_text(cursor, encoding='utf-8')
assert 'PASS 15 external cursor transitions' in cursor and 'INSTRUMENTATION_CODE: -1' in cursor, cursor
result = {'cursorTransitions': 15, 'serial': args.serial, 'engineAssertions': int(re.search(r'assertions=(\d+)', engine)[1]),
          'uiScenarios': int(re.search(r'PASS (\d+) IME/UI scenarios', ui)[1]),
          'privacyStorageAudit': True, 'apk': APK_NAME,
          'apkSha256': hashlib.sha256((ROOT / 'dist' / APK_NAME).read_bytes()).hexdigest(),
          'androidApi': int(adb('shell', 'getprop', 'ro.build.version.sdk').strip())}
for mode, runner, field, label in [
        ('ergonomics', 'UiSmokeInstrumentation', 'ergonomicsScenarios', 'keyboard ergonomics scenarios'),
        ('touch', 'UiSmokeInstrumentation', 'touchScenarios', 'touch keyboard scenarios'),
        ('details', 'UiSmokeInstrumentation', 'compositionScenarios', 'composition and symbol scenarios'),
        ('profiles', 'UiSmokeInstrumentation', 'profileScenarios', 'live profile scenarios'),
        ('layouts', 'SmokeInstrumentation', 'layoutFileAssertions', 'layout file assertions'),
        ('clipboard-store', 'SmokeInstrumentation', 'clipboardStoreAssertions', 'clipboard storage assertions'),
        ('clipboard-reopen', 'SmokeInstrumentation', 'clipboardRestartAssertions', 'clipboard storage assertions'),
        ('clipboard', 'UiSmokeInstrumentation', 'clipboardScenarios', 'private clipboard scenarios')]:
    if mode == 'clipboard-reopen':
        assert 'Success' in adb('install', '-r', ROOT / 'dist' / APK_NAME)
        result['clipboardOverlayInstall'] = True
    log = adb('shell', 'am', 'instrument', '-w', '-r', '-e', 'mode', mode, 'dev.zhimo.ime.test/dev.zhimo.ime.' + runner)
    (REPORT / (mode + '.txt')).write_text(log, encoding='utf-8')
    count = re.search(r'PASS (\d+) ' + label, log)
    assert count and 'INSTRUMENTATION_CODE: -1' in log and 'FAIL ' not in log, log
    result[field] = int(count[1])
    print(count[0], flush=True)
for setup, mode in [('auto-setup', 'auto-clip'), ('auto-setup-clear', 'auto-clear')]:
    prepared = adb('shell', 'am', 'instrument', '-w', '-r', '-e', 'mode', setup,
                   'dev.zhimo.ime.test/dev.zhimo.ime.SmokeInstrumentation')
    assert 'PASS clipboard fixture ready' in prepared
    log = adb('shell', 'am', 'instrument', '-w', '-r', '-e', 'mode', mode,
              'dev.zhimo.ime.test/dev.zhimo.ime.UiSmokeInstrumentation')
    (REPORT / (mode + '.txt')).write_text(log, encoding='utf-8')
    count = re.search(r'PASS (\d+) automatic clipboard scenarios', log)
    assert count and 'INSTRUMENTATION_CODE: -1' in log and 'FAIL ' not in log, log
    result[mode] = int(count[1]); print(mode, count[0], flush=True)
adb('shell', 'am', 'instrument', '-w', '-r', '-e', 'mode', 'auto-reset',
    'dev.zhimo.ime.test/dev.zhimo.ime.SmokeInstrumentation')
daily = adb('shell','am','instrument','-w','-r','-e','mode','daily-defaults',
            'dev.zhimo.ime.test/dev.zhimo.ime.SmokeInstrumentation')
assert 'PASS defaults ready' in daily
daily = adb('shell','am','instrument','-w','-r','-e','mode','daily-keys',
            'dev.zhimo.ime.test/dev.zhimo.ime.UiSmokeInstrumentation')
(REPORT/'daily-keys.txt').write_text(daily,encoding='utf8')
assert 'PASS 8 daily keyboard scenarios' in daily and 'INSTRUMENTATION_CODE: -1' in daily, daily
result['dailyKeyboardScenarios'] = 8
if args.serial == 'emulator-5580':
    keypad = subprocess.check_output([ADB, '-s', args.serial, 'exec-out', 'cat',
        '/sdcard/Android/data/dev.zhimo.ime.test/files/daily-number-pad.png'], timeout=15)
    assert keypad.startswith(b'\x89PNG')
    (screenshots/'number-pad-alpha12.png').write_bytes(keypad)
    names = ['editor', 'tools', 'settings', 'resize', 'emoji', 'symbols', 'iflytek-composing', 'symbol-library'] + [
        'profile-' + profile for profile in ['zhimo', 'iflytek', 'sogou', 'wetype', 'gboard', 'swiftkey']]
    for name in names:
        filename = 'keyboard-' + name + '.png'
        data = subprocess.check_output([ADB, '-s', args.serial, 'exec-out', 'cat',
                    '/sdcard/Android/data/dev.zhimo.ime.test/files/' + filename], timeout=15)
        assert data.startswith(b'\x89PNG'), filename
        (screenshots / filename).write_bytes(data)
final_digest = hashlib.sha256((ROOT / 'dist' / APK_NAME).read_bytes()).hexdigest()
assert result['apkSha256'] == tested == final_digest, 'Package changed during verification'
(REPORT / 'results.json').write_text(json.dumps(result, ensure_ascii=False, indent=2), encoding='utf-8')

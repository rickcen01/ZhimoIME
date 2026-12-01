"""Check dark, narrow and landscape symbol navigation on the disposable API 35 AVD."""
import hashlib
import json
import re
import struct
import subprocess
import time

from build_config import ROOT, VERSION, APK_NAME

serial = 'emulator-5580'
adb = [r'C:\Users\11\AppData\Local\SGMBuild\adb\platform-tools\adb.exe', '-s', serial]

def run(*args):
    return subprocess.check_output(adb + list(map(str, args)), timeout=150).decode('utf8', 'replace').strip()

def shell(*args):
    return run('shell', *args)

run('install', '-r', ROOT / 'dist' / APK_NAME)
run('install', '-r', ROOT / 'dist/zhimo-instrumentation.apk')
shell('ime', 'enable', 'dev.zhimo.ime/.ZhimoService')
shell('ime', 'set', 'dev.zhimo.ime/.ZhimoService')
size = shell('wm', 'size')
night = shell('cmd', 'uimode', 'night').split()[-1]
rotation = shell('wm', 'user-rotation').split()
report = {'apkSha256': hashlib.sha256((ROOT/'dist'/APK_NAME).read_bytes()).hexdigest(), 'screens': []}
try:
    shell('cmd', 'uimode', 'night', 'yes')
    shell('wm', 'user-rotation', 'lock', '0')
    for name, width, height in [('narrow', 840, 1800), ('landscape', 1800, 840)]:
        shell('wm', 'size', f'{width}x{height}')
        time.sleep(1)
        log = shell('am', 'instrument', '-w', '-r', '-e', 'mode', 'symbol-viewport',
                    'dev.zhimo.ime.test/dev.zhimo.ime.UiSmokeInstrumentation')
        assert 'PASS responsive symbol viewport' in log and f'{width}x{height}' in log and 'FAIL ' not in log, log
        shot = subprocess.check_output(adb + ['exec-out', 'cat',
                '/sdcard/Android/data/dev.zhimo.ime.test/files/keyboard-symbol-viewport.png'])
        assert shot.startswith(b'\x89PNG') and struct.unpack('>II', shot[16:24]) == (width, height)
        (ROOT/'docs/screenshots'/f'keyboard-symbols-{name}.png').write_bytes(shot)
        report['screens'].append(dict(name=name, width=width, height=height, night=True, navigationCleared=True,
                                      densityDpi=int(re.findall(r'\d+', shell('wm', 'density'))[-1])))
        print('PASS symbol grid and navigation', name, flush=True)
finally:
    shell('wm', 'size', size.split('Override size: ')[-1] if 'Override size: ' in size else 'reset')
    shell('cmd', 'uimode', 'night', night)
    shell('wm', 'user-rotation', *rotation)
path = ROOT/'docs'/('verification-'+VERSION+'-'+serial)/'symbol-viewports.json'
path.write_text(json.dumps(report, indent=2)+'\n', encoding='utf8')

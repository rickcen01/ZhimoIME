"""Measure visible gaps in a warm candidate strip during repeated ni / nih edits."""
import argparse
from collections import Counter
import hashlib
import json
import re
import subprocess
import time
import xml.etree.ElementTree as ET
from pathlib import Path

import cv2
import numpy as np
from build_config import ROOT, VERSION

parser = argparse.ArgumentParser()
parser.add_argument('--apk', type=Path, required=True)
parser.add_argument('--output', type=Path, required=True)
parser.add_argument('--after-pick', action='store_true', help='tap 你好 repeatedly and measure the composing/next-word header')
parser.add_argument('--serial', default='emulator-5580', help='dedicated Zhimo QA emulator')
args = parser.parse_args()
adb = [r'C:\Users\11\AppData\Local\SGMBuild\adb\platform-tools\adb.exe', '-s', args.serial]
if not re.fullmatch(r'emulator-\d+', args.serial) or subprocess.check_output(
        adb + ['emu', 'avd', 'name']).decode().splitlines()[0] not in ('Zhimo_API26', 'Zhimo_API35'):
    parser.error('Select a dedicated Zhimo QA emulator')
work = Path(r'C:\Users\11\AppData\Local\BuildTestArchive\Work\zhimo-detail')
work.mkdir(parents=True, exist_ok=True)

def run(*cmd):
    return subprocess.check_output(adb + list(map(str, cmd)), timeout=120).decode('utf8', 'replace')

def nodes():
    xml = '/data/local/tmp/zhimo-candidate-film.xml'
    run('shell', 'uiautomator', 'dump', xml)
    return list(ET.fromstring(run('shell', 'cat', xml)).iter('node'))

def bounds(node):
    return list(map(int, re.findall(r'\d+', node.get('bounds'))))

sha = hashlib.sha256(args.apk.read_bytes()).hexdigest()
subprocess.run(adb + ['uninstall', 'dev.zhimo.ime'], capture_output=True)
run('install', args.apk)
run('install', '-r', ROOT / 'dist/zhimo-instrumentation.apk')
installed = run('shell', 'pm', 'path', 'dev.zhimo.ime').strip().removeprefix('package:')
assert hashlib.sha256(subprocess.check_output(adb + ['exec-out', 'cat', installed])).hexdigest() == sha
run('shell', 'ime', 'enable', 'dev.zhimo.ime/.ZhimoService')
run('shell', 'ime', 'set', 'dev.zhimo.ime/.ZhimoService')
run('shell', 'am', 'start', '-W', '-f', '0x10008000', '-n', 'dev.zhimo.ime.test/dev.zhimo.ime.TestEditorActivity')
field = next(n for n in nodes() if n.get('class') == 'android.widget.EditText')
l, t, r, b = bounds(field)
run('shell', 'input', 'tap', (l + r) // 2, (t + b) // 2)
time.sleep(1)
run('shell', 'input', 'text', 'nihao' if args.after_pick else 'ni')
time.sleep(1)
png = subprocess.check_output(adb + ['exec-out', 'screencap', '-p'])
still = cv2.imdecode(np.frombuffer(png, np.uint8), cv2.IMREAD_COLOR)
height, width = still.shape[:2]
top = height * 4 // 5
while top > 0 and np.array_equal(still[top - 1, 0], still[height * 4 // 5, 0]):
    top -= 1
assert height // 2 < top < height * 3 // 4, 'Expected a visible portrait IME'
density = int(re.findall(r'(\d+)', run('shell', 'wm', 'density'))[-1]) / 160
# Android 8's uiautomator dump includes only the editor window. Locate the
# selected first cell by its light fill in the actual warm keyboard capture.
region = still[top:top + round(62 * density), :width // 2]
colors = Counter(map(tuple, region.reshape(-1, 3)))
surface = tuple(still[top + 1, 0])
fill = next((color for color, _ in colors.most_common()
             if color != surface and 125 < min(color) and max(color) < 250), None)
assert fill is not None, 'Could not identify the highlighted first candidate'
mask = (region == fill).all(axis=2).astype(np.uint8)
_, _, components, _ = cv2.connectedComponentsWithStats(mask)
l, row, w, h, _ = map(int, max(components[1:], key=lambda component: component[cv2.CC_STAT_AREA]))
t, r, b = top + row, l + w, top + row + h
assert w >= 28 * density and h >= 18 * density and row >= 12 * density, (l, row, w, h)
# Middle-right portion of the row. Neither the raw code, loading hint nor the
# right expansion control occupies this region. Both stable inputs fill it.
roi = [width * 43 // 100, t, width * 72 // 100, b]
if args.after_pick:
    x, y = (l + r) // 2, (t + b) // 2
    # The spelling / prediction label starts directly above the first cell.
    roi = [l, top, r, t]
remote = '/data/local/tmp/zhimo-candidate-film.mp4'
local = work / (args.apk.stem + ('-pick-film.mp4' if args.after_pick else '-candidate-film.mp4'))
rec = subprocess.Popen(adb + ['shell', 'screenrecord', '--size', '540x1080', '--bit-rate', '6000000',
                              '--time-limit', '14', remote], stdout=subprocess.PIPE, stderr=subprocess.STDOUT)
try:
    time.sleep(.9)
    if args.after_pick:
        run('shell', f'for i in 1 2 3 4 5 6 7 8 9 10 11 12; do input tap {x} {y}; sleep .25; '
            'if [ "$i" != 12 ]; then input text nihao; sleep .22; fi; done')
    else:
        run('shell', 'for i in 1 2 3 4 5 6 7 8 9 10 11 12; do input keyevent 36; sleep 0.12; input keyevent 67; sleep 0.12; done')
    output = rec.communicate(timeout=30)[0]
    assert rec.returncode == 0, output.decode('utf8', 'replace')
finally:
    if rec.poll() is None:
        rec.kill()
        rec.wait()
run('pull', remote, local)
run('shell', 'rm', '-f', remote)
movie = cv2.VideoCapture(str(local))
frames, counts, longest, streak = 0, [], 0, 0
while True:
    ok, image = movie.read()
    if not ok:
        break
    h, w = image.shape[:2]
    x1, y1, x2, y2 = [roi[0]*w//width, roi[1]*h//height, roi[2]*w//width, roi[3]*h//height]
    ink = int((cv2.cvtColor(image[y1:y2, x1:x2], cv2.COLOR_BGR2GRAY) < 120).sum())
    counts.append(ink)
    streak = streak + 1 if ink < 12 else 0
    longest = max(longest, streak)
    frames += 1
movie.release()
assert frames >= 20 and counts[0] >= 60 and counts[-1] >= 60, 'Unexpected capture or candidate area'
result = dict(apk=args.apk.name, sha256=sha, serial=args.serial, screenPx=[width, height], regionPx=roi,
              sampledFrames=frames, blankFrames=sum(n < 12 for n in counts),
              longestBlankRun=longest, inkThreshold=12)
if args.after_pick:
    assert any(n.get('text') == '你好' * 12 for n in nodes()), 'Twelve real first-candidate taps must reach the editor'
    result.update(candidateTaps=12, confirmedEditorCommits=12)
else:
    result['edits'] = 24
args.output.write_text(json.dumps(result, indent=2) + '\n', encoding='utf8')
print(result)
if args.apk.name == 'ZhimoIME-' + VERSION + '.apk':
    assert result['blankFrames'] == 0, result

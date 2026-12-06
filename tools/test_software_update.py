"""Exercise the real manual update UI and Android installer on a disposable AVD.

Default: use an older client build and a loopback release server to test a corrupt
download, cancellation and the single-package upgrade before publishing. --live uses the selected public source
with the original HTTPS client. Fixture APKs are never placed in dist/.
"""
import argparse
import hashlib
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import json
from pathlib import Path
import re
import shutil
import subprocess
import sys
import threading
import time
import xml.etree.ElementTree as ET

import build
from build_config import ROOT, VERSION, VERSION_CODE, APK_NAME, UPDATER_NAME

parser = argparse.ArgumentParser()
parser.add_argument('--serial', default='emulator-5580')
parser.add_argument('--live', action='store_true')
parser.add_argument('--from-feed-rev', help='for --live, migrate the authentic alpha10 pair, or use an actual later single release')
parser.add_argument('--reuse-fixtures', action='store_true', help='use fixtures already built from this exact source')
parser.add_argument('--build-fixture-only', action='store_true', help='prepare the single-client fixture without changing any AVD')
parser.add_argument('--source', choices=['auto','gitlab','github'], default='auto')
parser.add_argument('--outage', choices=['none','index','apk'], default='none')
args = parser.parse_args()
if args.outage != 'none' and (args.live or args.source != 'auto'):
    parser.error('--outage requires a local automatic-source test')
adb_bin = Path(r'C:\Users\11\AppData\Local\SGMBuild\adb\platform-tools\adb.exe')
if not re.fullmatch(r'emulator-[0-9]+', args.serial):
    parser.error('Select a dedicated Zhimo QA emulator')
name = subprocess.check_output([adb_bin, '-s', args.serial, 'emu', 'avd', 'name']).decode().splitlines()[0].strip()
if name not in ('Zhimo_API26', 'Zhimo_API35'):
    parser.error('Select a dedicated Zhimo QA emulator')
github_only_client = bool(args.from_feed_rev) and int(VERSION_CODE) - 1 < 13
if github_only_client and args.source == 'gitlab':
    parser.error('The previous public client predates GitLab support')
selected = 'github' if github_only_client else args.source
mode = selected if args.live else 'loopback'
report_name = mode if args.live else '-'.join([mode,args.source,args.outage])
project = build.WORK.parent / 'zhimo-software-qa' / VERSION / ('live' if args.live else 'loopback')
fixture_dist = project / 'dist'
legacy = bool(args.from_feed_rev) and int(VERSION_CODE) == 11
pkgs = ['dev.zhimo.ime', 'dev.zhimo.hotwords'] if legacy else ['dev.zhimo.ime']
component = pkgs[0] + '/.MainActivity'
index = (ROOT / 'updates' / ('android.json' if legacy else 'android-single.json')).read_bytes()
published = json.loads(index)
assert published['versionName'] == VERSION
port = 18741

def adb(*command, check=True, timeout=90):
    res = subprocess.run([adb_bin, '-s', args.serial, *map(str, command)], capture_output=True, check=check, timeout=timeout)
    return res.stdout.decode('utf-8', 'replace')

def fixtures():
    for name in ['app/src/main', 'third_party/sime/save', 'third_party/ocr']:
        shutil.copytree(ROOT / name, project / name, dirs_exist_ok=True)
    (project / 'updates').mkdir(exist_ok=True)
    shutil.copy2(ROOT / 'updates/community-lexicon.json', project / 'updates/community-lexicon.json')
    shutil.copy2(ROOT / 'updates/extended-lexicon.json', project / 'updates/extended-lexicon.json')
    if not args.live:
        # Only this unpublished fixture gets a loopback transport. The downloaded
        # APKs are the actual production binaries, checked and installed by Android.
        java = project / 'app/src/main/java/dev/zhimo/hotwords/SoftwareRelease.java'
        scheme = java.read_text(encoding='utf8').replace('javax.net.ssl.HttpsURLConnection', 'java.net.HttpURLConnection')
        java.write_text(scheme.replace('HttpsURLConnection', 'HttpURLConnection'), encoding='utf8')
        routes = java.with_name('UpdateSource.java')
        code = routes.read_text(encoding='utf8')
        for name, address in [('GITLAB_FILES', 'gitlab/'), ('GITHUB_INDEX', 'github/index.json'), ('GITHUB_DOWNLOAD', 'github/')]:
            code, n = re.subn(rf'(String {name} = )"[^"]+"', rf'\1"http://127.0.0.1:{port}/{address}"', code)
            assert n == 1
        start = code.index('        if (!"https".equals(url.getProtocol())')
        end = code.index('\n    }', start)
        routes.write_text(code[:start] + f'        return "http".equals(url.getProtocol()) && "127.0.0.1".equals(url.getHost()) && url.getPort() == {port};' + code[end:], encoding='utf8')
        manifest = project / 'app/src/main/AndroidManifest.xml'
        manifest.write_text(manifest.read_text(encoding='utf-8').replace('usesCleartextTraffic="false"', 'usesCleartextTraffic="true"'), encoding='utf-8')
    build.ROOT = project
    build.VERSION, build.VERSION_CODE = '0.0.0-fixture', str(int(VERSION_CODE) - 1)
    build.APK_NAME, build.UPDATER_NAME = 'qa-keyboard.apk', 'qa-updater.apk'
    sys.argv = ['build.py', '--skip-native']
    build.main()

if args.build_fixture_only:
    fixtures()
    raise SystemExit(0)

class Feed(BaseHTTPRequestHandler):
    corrupt = True
    requests = []

    def log_message(self, *args):
        pass

    def do_GET(self):
        routes = {
            '/gitlab/updates%2Fandroid-single.json/raw?ref=main': ('gitlab', 'index'),
            '/github/index.json': ('github', 'index'),
            f'/gitlab/{APK_NAME}/raw?ref=android-v{VERSION}': ('gitlab', 'apk'),
            f'/github/v{VERSION}/{APK_NAME}': ('github', 'apk'),
        }
        route = routes.get(self.path)
        if not route:
            self.send_error(404)
            return
        provider, kind = route
        Feed.requests.append((provider, kind))
        if provider == 'gitlab' and args.outage == kind:
            self.send_error(503)
            return
        data = index if kind == 'index' else (ROOT / 'dist' / APK_NAME).read_bytes()
        if kind == 'apk' and Feed.corrupt:
            data = bytes([data[0] ^ 1]) + data[1:]
        self.send_response(200)
        self.send_header('Content-Length', str(len(data)))
        self.end_headers()
        self.wfile.write(data)

def version(pkg):
    m = re.search(r'versionCode=(\d+)', adb('shell', 'dumpsys', 'package', pkg))
    return int(m[1]) if m else 0

def view():
    tmp = '/data/local/tmp/zhimo-software-window.xml'
    try:
        output = adb('shell', 'uiautomator', 'dump', tmp, check=False, timeout=25)
        if 'dumped to' not in output.lower():
            return []
        return list(ET.fromstring(adb('shell', 'cat', tmp, check=False)).iter('node'))
    except (ET.ParseError, subprocess.TimeoutExpired):
        # A window transition may temporarily leave the system with no readable hierarchy.
        return []

def find_node(predicate, timeout=75, scroll=None):
    end = time.monotonic() + timeout
    visible = []
    while time.monotonic() < end:
        nodes = view()
        for n in nodes:
            if predicate(n): return n
        visible = [n.get('text') for n in nodes if n.get('text')]
        if scroll:
            page = next((n for n in nodes if n.get('scrollable') == 'true'
                         and n.get('package') in pkgs), None)
            if page is not None:
                left, top, right, bottom = map(int, re.findall(r'\d+', page.get('bounds')))
                x, height = (left + right) // 2, bottom - top
                hi, lo = top + height * 4 // 5, top + height // 3
                start, end_y = (hi, lo) if scroll == 'down' else (lo, hi)
                adb('shell', 'input', 'swipe', x, start, x, end_y, 330)
        time.sleep(.3)
    raise AssertionError('Expected control missing. Visible: ' + repr(visible)[:600])

def label(text):
    direction = 'down' if text == '一键更新' else 'up'
    return find_node(lambda n: text in n.get('text', ''), scroll=direction)

def auto_switch():
    return find_node(lambda n: n.get('class') == 'android.widget.Switch' and n.get('text', '').startswith('每天自动检查新版本'), scroll='down')

def tap(node):
    x1, y1, x2, y2 = map(int, re.findall(r'\d+', node.get('bounds')))
    # Edge-to-edge activities can expose a view's full bounds underneath a system bar.
    bars = adb('shell', 'dumpsys', 'window', 'displays')
    pattern = r'type=(statusBars|navigationBars) frame=\[(\d+),(\d+)\]\[(\d+),(\d+)\] visible=true'
    for kind, left, top, right, bottom in re.findall(pattern, bars):
        if int(left) <= x1 and x2 <= int(right):
            if kind == 'navigationBars' and y1 < int(top) < y2:
                y2 = int(top)
            if kind == 'statusBars' and y1 < int(bottom) < y2:
                y1 = int(bottom)
    adb('shell', 'input', 'tap', str((x1+x2)//2), str((y1+y2)//2))

def open_home_update(text, timeout=75):
    tap(find_node(lambda n: n.get('package') == pkgs[0] and n.get('class') == 'android.widget.Button'
                  and n.get('text', '').startswith(text), timeout=timeout, scroll='down'))

def select_source():
    if github_only_client or args.source == 'auto':
        return
    name = 'GitLab' if args.source == 'gitlab' else 'GitHub'
    # The initial check inserts the release notes above the source button and moves it.
    find_node(lambda n: n.get('text') in ('一键更新', '重新检查') and n.get('enabled') == 'true', scroll='down')
    tap(find_node(lambda n: n.get('text', '').startswith('更新来源 ·'), scroll='down'))
    tap(find_node(lambda n: n.get('text') == name))
    label('发现新版')
    find_node(lambda n: n.get('text') == '更新来源 · ' + name, scroll='down')

def installer_button(positive):
    rid = 'button1' if positive else 'button2'
    labels = {'update','install','更新','安装'} if positive else {'cancel','取消'}
    return find_node(lambda n: ('packageinstaller' in n.get('package','').lower() or 'permissioncontroller' in n.get('package','').lower())
                     and (n.get('resource-id','').endswith('/'+rid) or n.get('text','').lower() in labels))

def latest():
    end = time.monotonic()+55
    while time.monotonic()<end:
        if all(version(pkg)==int(VERSION_CODE) for pkg in pkgs): return
        time.sleep(.5)
    raise AssertionError('Expected production package version was not installed.')

if args.from_feed_rev:
    assert args.live and re.fullmatch(r'[a-fA-F0-9]{7,40}', args.from_feed_rev)
    old = json.loads(subprocess.check_output(['git', 'show', args.from_feed_rev + (':updates/android.json' if legacy else ':updates/android-single.json')], cwd=ROOT))
    assert old['versionCode'] == int(VERSION_CODE) - 1
    previous_packages = []
    for component_key, prefix in ([('keyboard','ZhimoIME'), ('updater','ZhimoHotwords')] if legacy else [('keyboard','ZhimoIME')]):
        apk = ROOT / 'dist' / (prefix + '-' + old['versionName'] + '.apk')
        assert apk.stat().st_size == old[component_key]['size']
        assert hashlib.sha256(apk.read_bytes()).hexdigest() == old[component_key]['sha256']
        previous_packages.append(apk)
else:
    if not args.reuse_fixtures: fixtures()
    previous_packages = [fixture_dist / 'qa-keyboard.apk']
server = None
try:
    if not args.live:
        server = ThreadingHTTPServer(('127.0.0.1', 0), Feed)
        threading.Thread(target=server.serve_forever, daemon=True).start()
        adb('reverse', f'tcp:{port}', f'tcp:{server.server_port}')
    for pkg in ['dev.zhimo.ime', 'dev.zhimo.hotwords']:
        adb('uninstall', pkg, check=False)
    for apk in previous_packages:
        assert 'Success' in adb('install', apk)
    assert all(version(p) == int(VERSION_CODE)-1 for p in pkgs)
    adb('shell', 'am', 'start', '-W', '-n', component)
    open_home_update('软件更新')
    select_source()
    label('发现新版')
    Feed.requests.clear()
    auto = auto_switch()
    assert auto.get('checked') == 'false'
    tap(auto)
    assert auto_switch().get('checked') == 'true'
    assert 'Running job' in adb('shell', 'cmd', 'jobscheduler', 'run', '-f', pkgs[-1], '32')
    adb('shell', 'input', 'keyevent', '4')
    adb('shell', 'am', 'start', '-W', '-n', component)
    open_home_update('软件更新 · 发现新版')
    label('发现新版')
    tap(auto_switch())
    assert auto_switch().get('checked') == 'false'
    print('PASS optional scheduled check and homepage update badge', flush=True)
    tap(label('一键更新'))
    source = find_node(lambda n: n.get('checkable') == 'true' and n.get('package') == 'com.android.settings')
    if source.get('checked') != 'true': tap(source)
    adb('shell','input','keyevent','4')
    if not args.live:
        label('SHA-256 校验失败')
        assert all(version(p) < int(VERSION_CODE) for p in pkgs)
        print('PASS corrupted download rejected', flush=True)
        Feed.corrupt = False
        tap(label('一键更新'))
    tap(installer_button(False))
    label('一键更新')
    assert version(pkgs[0]) < int(VERSION_CODE)
    print('PASS system cancellation recovered', flush=True)
    tap(label('一键更新'))
    tap(installer_button(True))
    end = time.monotonic()+50
    while time.monotonic()<end and version(pkgs[0]) != int(VERSION_CODE): time.sleep(.3)
    assert version(pkgs[0]) == int(VERSION_CODE)
    if legacy: tap(installer_button(True))
    latest()
    if not legacy:
        paths = adb('shell', 'pm', 'path', 'dev.zhimo.hotwords', check=False).splitlines()
        assert not any(path.startswith('package:') for path in paths), 'Unexpected companion package'
    print('PASS Android install confirmations', len(pkgs), flush=True)
    report = {'version':VERSION,'serial':args.serial,'transport':mode,'sourceConsent':True,'scheduledCheckAndBadge':True,
              'cancelAndRetry':True,'keyboardUpdated':True,'singlePackage':not legacy,'installConfirmations':len(pkgs),
              'sha256':{name:hashlib.sha256((ROOT/'dist'/name).read_bytes()).hexdigest() for name in ([APK_NAME,UPDATER_NAME] if legacy else [APK_NAME])}}
    if args.live:
        # PackageManager can report the new version just before Android finishes removing the old activity task.
        for attempt in range(3):
            adb('shell', 'am', 'start', '-W', '-f', '0x10008000', '-n', component)
            try:
                open_home_update('软件更新', timeout=25)
                break
            except AssertionError:
                if attempt == 2:
                    raise
        label('已是最新版本')
        find_node(lambda node: node.get('text', '').startswith('当前版本') and VERSION in node.get('text', ''))
        report['latestVersionDisplayed'] = True
        print('PASS current version and latest status shown after upgrade', flush=True)
    if not args.live:
        report['corruptDownloadRejected'] = True
        report['requests'] = [' '.join(pair) for pair in Feed.requests]
        if args.source != 'auto':
            assert set(Feed.requests) == {(args.source, 'index'), (args.source, 'apk')}, Feed.requests
        elif args.outage == 'index':
            assert ('gitlab', 'index') in Feed.requests and ('github', 'index') in Feed.requests and ('github', 'apk') in Feed.requests
        elif args.outage == 'apk':
            assert all(pair in Feed.requests for pair in [('gitlab','index'),('gitlab','apk'),('github','apk')])
        report['simulatedGitLabOutage'] = args.outage
    installed = adb('shell', 'pm', 'path', pkgs[0]).strip().removeprefix('package:')
    data = subprocess.check_output([adb_bin, '-s', args.serial, 'exec-out', 'cat', installed], timeout=90)
    assert hashlib.sha256(data).hexdigest() == published['keyboard']['sha256']
    report['installedApkDigestVerified'] = True
    report['selectedSource'] = selected
    if args.from_feed_rev: report['previousPublicRelease'] = old['versionName']
    (ROOT/'docs'/f'software-update-{VERSION}-{args.serial}-{report_name}.json').write_text(json.dumps(report,ensure_ascii=False,indent=2)+'\n',encoding='utf-8')
finally:
    if server:
        server.shutdown()
        server.server_close()
        adb('reverse','--remove',f'tcp:{port}',check=False)

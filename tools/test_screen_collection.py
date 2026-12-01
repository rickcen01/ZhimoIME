"""Exercise the real Android consent, Quick Settings, capture, crop and offline OCR on disposable AVDs."""
import argparse
import hashlib
import io
import json
import re
import subprocess
import time
import xml.etree.ElementTree as ET
import zipfile
from pathlib import Path

from PIL import Image

from build_config import ROOT, APK_NAME, VERSION

ADB = Path(r'C:\Users\11\AppData\Local\SGMBuild\adb\platform-tools\adb.exe')
PACKAGE = 'dev.zhimo.ime'
QA = PACKAGE + '.test/'
FIXTURE = QA + PACKAGE + '.CaptureFixtureActivity'
TILE = 'custom(dev.zhimo.ime/.CaptureTile)'
WORK = Path(r'C:\Users\11\AppData\Local\BuildTestArchive\Work') / ('zhimo-screen-' + VERSION)
REMOTE_ZIP = '/sdcard/Android/data/dev.zhimo.ime.test/files/stickers.zip'


class Android:
    def __init__(self, serial):
        self.serial = serial
        self.api = int(self.shell('getprop', 'ro.build.version.sdk'))
        self.result = {}
        self.case = ''

    def adb(self, *command, timeout=120, check=True):
        return subprocess.run([ADB, '-s', self.serial, *map(str, command)],
                              check=check, capture_output=True, timeout=timeout).stdout

    def shell(self, *command, **options):
        return self.adb('shell', *command, **options).decode('utf-8', 'replace').strip()

    def mode(self, name):
        output = self.shell('am', 'instrument', '-w', '-r', '-e', 'mode', name,
                            QA + PACKAGE + '.SmokeInstrumentation')
        assert 'INSTRUMENTATION_CODE: -1' in output and 'FAIL' not in output, output

    def fixture(self, flag=None):
        args = ['am', 'start', '-W', '-f', '0x10008000', '-n', FIXTURE]
        if flag:
            args.extend(['--ez', flag, 'true'])
        self.shell(*args)

    def ui(self):
        path = '/data/local/tmp/zhimo-screen-qa.xml'
        try:
            dumped = self.shell('uiautomator', 'dump', path, check=False, timeout=30)
            if 'dumped to' in dumped.lower():
                return [n.attrib for n in ET.fromstring(self.shell('cat', path, check=False)).iter('node')]
        except (ET.ParseError, subprocess.TimeoutExpired):
            pass
        return []

    def find(self, fn, timeout=75):
        deadline = time.monotonic() + timeout
        nodes = []
        while time.monotonic() < deadline:
            nodes = self.ui()
            # Slow headless AVDs may surface an unrelated launcher ANR over the test activity.
            if any("quickstep isn't responding" in n.get('text','').lower() for n in nodes):
                close = next((n for n in nodes if n.get('resource-id')=='android:id/aerr_close'), None)
                if close:
                    self.tap(close)
                    continue
            for n in nodes:
                if fn(n):
                    return n
            time.sleep(.15)
        raise AssertionError(f'{self.case}: missing control in ' + str([
            (n.get('text'), n.get('content-desc'), n.get('resource-id'))
            for n in nodes if n.get('text') or n.get('content-desc')])[:1600])

    def label(self, text, enabled=False):
        return self.find(lambda n: text in (n.get('text'), n.get('content-desc'))
                         and (not enabled or n['enabled'] == 'true'))

    def tap(self, n):
        a,b,c,d = bounds(n)
        self.shell('input', 'tap', (a+c)//2, (b+d)//2)

    def tile(self):
        self.shell('cmd', 'statusbar', 'expand-settings')
        self.tap(self.find(lambda n: n.get('package')=='com.android.systemui'
                          and '知墨屏幕收录' in (n.get('text','')+' '+n.get('content-desc',''))))

    def consent(self, cancel=False, app_only=False):
        # Both Android releases require their own projection consent. API 35 additionally offers app-only sharing.
        self.find(lambda n:n.get('package')=='com.android.systemui' and
                  ('media_projection' in n.get('resource-id','') or n.get('resource-id')=='android:id/button1'))
        if cancel:
            self.shell('input', 'keyevent', 'BACK')
            return
        if self.api >= 34:
            dropdown = self.find(lambda n:n.get('class')=='android.widget.Spinner'
                                 or 'screen_share_mode' in n.get('resource-id',''))
            self.tap(dropdown)
            modes = {'a single app','single app','an app','单个应用'} if app_only else {
                'entire screen','share entire screen','your entire screen','整个屏幕','共享整个屏幕'}
            self.tap(self.find(lambda n:n.get('text','').lower() in modes))
        self.tap(self.find(lambda n:n.get('resource-id')=='android:id/button1' and n.get('enabled')=='true'))
        if app_only:
            # Our fixture is a running recent task in a separate QA package.
            self.tap(self.find(lambda n: 'zhimo qa' in (n.get('text','')+' '+n.get('content-desc','')).lower()))

    def capture(self, button, title, secure=False, app_only=False):
        self.fixture('secure' if secure else None)
        if app_only:
            with Image.open(io.BytesIO(self.adb('exec-out','screencap','-p'))) as screen:
                self.reference_size = screen.size
                self.reference_status = status_pixels(screen)
        self.tile()
        self.tap(self.label(button))
        self.consent(app_only=app_only)
        # Do not reopen Quick Settings while the projection is collecting the source window.
        time.sleep(7)
        stop_by = time.monotonic() + 25
        while 'dev.zhimo.ime/.CaptureService' in self.shell('dumpsys', 'activity', 'services', PACKAGE):
            assert time.monotonic() < stop_by, 'capture did not stop'
            time.sleep(.4)
        self.tile()
        self.label(title)
        if app_only:
            self.tap(self.label('全图'))
            return
        preview = self.label('预览，拖动框选要收录的区域')
        x0,y0,x1,y1 = bounds(preview)
        # Inside the fit-centered portrait image: include the color swatch and both text lines.
        self.shell('input','swipe',round(x0+(x1-x0)*.17),round(y0+(y1-y0)*.23),
                   round(x0+(x1-x0)*.83),round(y0+(y1-y0)*.72),460)

    def export(self):
        self.mode('sticker-export')
        # QA content provider / .zip contains only synthetic capture fixtures.
        return self.adb('exec-out','cat',REMOTE_ZIP)

    def inspect_file(self, kind, secure=False, app_only=False):
        with zipfile.ZipFile(io.BytesIO(self.export())) as archive:
            assert len(archive.namelist()) == 1, archive.namelist()
            payload = archive.read(archive.namelist()[0])
        frames = []
        with Image.open(io.BytesIO(payload)) as image:
            assert image.format == kind
            assert image.n_frames == (12 if kind=='GIF' else 1)
            size = image.size
            if app_only:
                selected_status = status_pixels(image)
            for i in range(image.n_frames):
                image.seek(i)
                thumbnail = image.convert('RGB').resize((80,80))
                colors = thumbnail.getcolors(80*80)
                red = sum(count for count,(r,g,b) in colors if r>135 and r>g*2 and r>b*2)
                blue = sum(count for count,(r,g,b) in colors if b>110 and b>g*1.6 and b>r*2)
                black = sum(count for count,(r,g,b) in colors if max(r,g,b)<35)
                frames.append((red, blue, black))
        if secure:
            assert max(r+b for r,b,_ in frames)<40 and min(k for _,_,k in frames)>6000, frames
        elif kind=='GIF':
            assert max(r for r,_,_ in frames)>250 and max(b for _,b,_ in frames)>250, frames
        else:
            assert max(r+b for r,b,_ in frames)>250, frames
        record = dict(format=kind, frames=len(frames), size=size, sha256=hashlib.sha256(payload).hexdigest(),
                      protectedPixelsHidden=secure)
        if app_only:
            record.update(screenSize=self.reference_size, physicalStatusStripDarkPixels=self.reference_status,
                          capturedTopStripDarkPixels=selected_status)
        return record

    def run(self, case):
        self.case = case
        print(f'{self.serial} {case}',flush=True)
        if case=='consent':
            self.mode('auto-reset')  # Also clears any in-memory capture left by an interrupted fixture run.
            self.fixture()
            self.tile()
            self.tap(self.label('截取一张图片'))
            self.consent(cancel=True)
            self.label('截取一张图片')
            assert 'CaptureService' not in self.shell('dumpsys','activity','services',PACKAGE)
            self.result[case] = 'system denial left capture stopped'
        elif case=='ocr':
            self.mode('auto-reset')
            self.fixture('seed')
            time.sleep(1)
            self.capture('识别屏幕文字','框选要识别的文字')
            self.tap(self.label('识别文字',enabled=True))
            self.tap(self.label('存入私人剪贴板',enabled=True))
            time.sleep(1)
            self.mode('screen-saved-text')
            self.fixture('verify')
            self.label('PASS clipboard unchanged')
            self.result[case] = 'recognized fixture saved to masked encrypted entry; shared clipboard text and timestamp unchanged'
        else:
            self.mode('sticker-reset')
            animated = case=='gif'
            self.capture('录制两秒动图' if animated else '截取一张图片',
                         '裁剪录制的动图' if animated else '裁剪表情',secure=case=='secure',app_only=case=='app-window')
            self.tap(self.label('保存 GIF' if animated else '保存表情',enabled=True))
            time.sleep(2)
            self.result[case]=self.inspect_file('GIF' if animated else 'PNG',secure=case=='secure',app_only=case=='app-window')
        print('PASS',case,flush=True)


def bounds(n):
    return tuple(map(int,re.findall(r'-?\d+',n['bounds'])))


def status_pixels(image):
    # Count dark pixels in the physical clock's corner. The corresponding fixture region is plain white.
    w,h=image.size
    strip=image.crop((0,0,w//3,max(1,h//36))).convert('RGB')
    return sum(count for count,color in strip.getcolors(strip.width*strip.height) if max(color)<100)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--serial',choices=['emulator-5590','emulator-5592'],required=True)
    parser.add_argument('--case',choices=['consent','png','gif','ocr','secure','app-window','all'],default='all')
    parser.add_argument('--resume',action='store_true',help='Reuse passed cases for this exact product and instrumentation APK pair')
    args=parser.parse_args()
    d=Android(args.serial)
    avd=d.adb('emu','avd','name').decode('utf8','replace').splitlines()[0].strip()
    assert avd == 'Zhimo_API'+str(d.api) and d.api in (26,35), 'Use a disposable Zhimo QA AVD'
    if args.case=='app-window' and d.api<34:
        parser.error('Single-app capture needs Android 14 or later')
    apk=ROOT/'dist'/APK_NAME
    digest=hashlib.sha256(apk.read_bytes()).hexdigest()
    location=d.shell('pm','path',PACKAGE).removeprefix('package:')
    assert location and d.shell('sha256sum',location).split()[0]==digest, 'Install matching production APK first'
    qa=d.shell('pm','path',PACKAGE+'.test').removeprefix('package:')
    test_digest=d.shell('sha256sum',qa).split()[0]
    assert test_digest==hashlib.sha256((ROOT/'dist'/'zhimo-instrumentation.apk').read_bytes()).hexdigest()
    WORK.mkdir(parents=True,exist_ok=True)
    suite='-app' if args.case=='app-window' else ''
    receipt=WORK/f'{d.serial}{suite}-{digest[:16]}-{test_digest[:16]}.json'
    if args.resume and receipt.exists():
        d.result=json.loads(receipt.read_bytes())
    d.shell('am','start','-W','-n',QA + PACKAGE + '.TestEditorActivity')
    original=d.shell('settings','get','secure','sysui_qs_tiles')
    try:
        # Let SystemUI bind the tile and insert it in the first page.
        if TILE not in original:
            d.shell('cmd','statusbar','add-tile',PACKAGE+'/.CaptureTile')
        time.sleep(1)
        cases=['consent','png','gif','ocr','secure']
        for case in (cases if args.case=='all' else [args.case]):
            if args.resume and case in d.result:
                continue
            d.run(case)
            receipt.write_text(json.dumps(d.result),encoding='utf8')
        report=ROOT/'docs'/f'screen-collection-{VERSION}-{args.serial}.json'
        if all(case in d.result for case in cases):
            report.write_text(json.dumps(dict(api=d.api,apkSha256=digest,tests=d.result),indent=2)+'\n',encoding='utf8')
        elif args.case=='app-window':
            report=report.with_name(report.stem+'-app-window.json')
            report.write_text(json.dumps(dict(api=d.api,apkSha256=digest,tests=d.result),indent=2)+'\n',encoding='utf8')
    finally:
        if TILE not in original:
            d.shell('cmd','statusbar','remove-tile',PACKAGE+'/.CaptureTile')
        if original=='null':
            d.shell('settings','delete','secure','sysui_qs_tiles')
        else:
            d.shell('settings','put','secure','sysui_qs_tiles',"'"+original+"'")
        d.shell('cmd','statusbar','collapse',check=False)


if __name__=='__main__':
    main()

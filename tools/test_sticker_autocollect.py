"""Run the original-file sticker paths on a dedicated Zhimo test emulator."""
import argparse
import hashlib
import json
import subprocess

from build_config import ROOT, APK_NAME, VERSION
from test_sticker_transfer import ADB, prepare


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('--serial', required=True)
    serial = parser.parse_args().serial
    if not serial.startswith('emulator-'):
        raise SystemExit('A dedicated Zhimo QA emulator is required')
    avd = subprocess.check_output([ADB, '-s', serial, 'emu', 'avd', 'name'], text=True).splitlines()[0].strip()
    if avd not in {'Zhimo_API26', 'Zhimo_API35'}:
        raise SystemExit('Unexpected test device: ' + avd)
    digest = hashlib.sha256((ROOT / 'dist' / APK_NAME).read_bytes()).hexdigest()
    prepare(serial, digest)
    results = {}
    modes = ['sticker-path', 'sticker-folder', 'sticker-copy', 'sticker-reset', 'auto-setup-clear', 'sticker-auto-ui',
             'sticker-auto-verify', 'sticker-drag']
    for mode in modes:
        runner = 'UiSmokeInstrumentation' if mode == 'sticker-auto-ui' else 'SmokeInstrumentation'
        if mode == 'sticker-drag':
            runner = 'StickerDragCheck'
        reply = subprocess.check_output([ADB, '-s', serial, 'shell', 'am', 'instrument', '-w', '-r', '-e', 'mode',
                                         mode, 'dev.zhimo.ime.test/dev.zhimo.ime.' + runner], timeout=180).decode('utf8', 'replace')
        if 'INSTRUMENTATION_CODE: -1' not in reply or 'PASS' not in reply:
            raise RuntimeError(mode + '\n' + reply)
        results[mode] = reply.rsplit('INSTRUMENTATION_RESULT: stream=', 1)[-1].split('INSTRUMENTATION_CODE')[0].strip()
        print(mode, results[mode], flush=True)
    report = {'version': VERSION, 'avd': avd, 'apkSha256': digest, 'checks': results}
    (ROOT / 'docs' / f'sticker-autocollect-{VERSION}-{serial}.json').write_text(
        json.dumps(report, ensure_ascii=False, indent=2) + '\n', encoding='utf8')


if __name__ == '__main__':
    main()

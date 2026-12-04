"""Compare real deletions and Android audio requests on the disposable Android 8 AVD.

Build the keyboard and instrumentation APKs, then run:
    python tools/test_delete_feedback.py --serial emulator-5592 --out delete-sound.json
Use --apk <alpha24.apk> --system-only for the previous system-effect implementation,
or --apk <alpha21.apk> --baseline for the original single sound per hold.
The fixture starts with normal ringer and nonzero Zhimo sound volume. It restores the
sound controls after measuring tap/hold/cancel, composing text and muted cases.
"""
import argparse
import hashlib
import json
import re
from pathlib import Path

from build_config import APK_NAME, ROOT
from test_sticker_transfer import adb, prepare


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--serial', choices=['emulator-5592'], required=True)
    parser.add_argument('--apk', type=Path, default=ROOT / 'dist' / APK_NAME)
    parser.add_argument('--baseline', action='store_true', help='Check the original alpha21 behavior.')
    parser.add_argument('--system-only', action='store_true', help='Check original alpha22 through alpha24 system effects.')
    parser.add_argument('--legacy-local', action='store_true', help='Check the alpha25 through alpha30 delete routing.')
    parser.add_argument('--check-tone-switch', action='store_true', help='Trace canceled presses after selecting each current key sound in Settings.')
    parser.add_argument('--out', type=Path, required=True)
    args = parser.parse_args()
    serial = args.serial
    avd = adb(serial, 'emu', 'avd', 'name').decode().splitlines()[0]
    assert avd == 'Zhimo_API26' and adb(serial, 'shell', 'getprop', 'ro.build.version.sdk').strip() == b'26'
    digest = hashlib.sha256(args.apk.read_bytes()).hexdigest()
    prepare(serial, digest, args.apk)
    qa_path = adb(serial, 'shell', 'pm', 'path', 'dev.zhimo.ime.test').decode().strip().removeprefix('package:')
    qa_digest = hashlib.sha256(adb(serial, 'exec-out', 'cat', qa_path)).hexdigest()
    assert qa_digest == hashlib.sha256((ROOT / 'dist/zhimo-instrumentation.apk').read_bytes()).hexdigest()
    mode = ('delete-feedback-baseline' if args.baseline else 'delete-feedback' if args.system_only else
            'delete-feedback-local' if args.legacy_local else 'delete-feedback-crisp')
    local = mode in ('delete-feedback-local', 'delete-feedback-crisp')
    def run(mode_name, activity):
        output = adb(serial, 'shell', 'am', 'instrument', '-w', '-r', '-e', 'mode', mode_name,
                     'dev.zhimo.ime.test/dev.zhimo.ime.' + activity).decode()
        print(output.strip(), flush=True)
        assert 'INSTRUMENTATION_CODE: -1' in output and 'INSTRUMENTATION_RESULT: stream=PASS' in output, output
        return output.split('INSTRUMENTATION_RESULT: stream=PASS ', 1)[1].splitlines()[0]

    system_sounds = adb(serial, 'shell', 'settings', 'get', 'system', 'sound_effects_enabled').strip().decode()
    # Android 8 ties silent ringer to Do Not Disturb. Allow this emulator's shell to
    # restore normal ringer after the test and put the original approval list back.
    policy_key = 'enabled_notification_policy_access_packages'
    policies = adb(serial, 'shell', 'settings', 'get', 'secure', policy_key).strip().decode()
    grant = local and 'com.android.shell' not in policies.split(':')
    try:
        if grant:
            allowed = [] if policies in ('null', '') else policies.split(':')
            adb(serial, 'shell', 'settings', 'put', 'secure', policy_key, ':'.join(allowed + ['com.android.shell']))
        adb(serial, 'shell', 'settings', 'put', 'system', 'sound_effects_enabled', '1')
        result = run(mode, 'UiSmokeInstrumentation')
        routes = run('typing-tone-routing', 'UiSmokeInstrumentation') if args.check_tone_switch else ''
        if local:
            assert 'unloaded sample used one system playback request' in run('delete-audio-unloaded', 'SmokeInstrumentation')
            try:
                run('delete-audio-zero', 'SmokeInstrumentation')
                result += ' / ' + run('delete-feedback-zero', 'UiSmokeInstrumentation')
            finally:
                run('delete-audio-restore', 'SmokeInstrumentation')
    finally:
        if grant:
            if policies == 'null':
                adb(serial, 'shell', 'settings', 'delete', 'secure', policy_key)
            else:
                adb(serial, 'shell', 'settings', 'put', 'secure', policy_key, policies)
        if system_sounds == 'null':
            adb(serial, 'shell', 'settings', 'delete', 'system', 'sound_effects_enabled')
        else:
            adb(serial, 'shell', 'settings', 'put', 'system', 'sound_effects_enabled', system_sounds)
    checks = re.findall(r'(tap|release|cancel|slide out|composing|zero volume|silent ringer|system sounds off|sound off) deleted=(\d+) systemSoundRequests=(\d+) localTrackStarts=(\d+)', result)
    assert len(checks) == (9 if local else 6)
    report = dict(avd=avd, mode=mode, apkSha256=digest, instrumentationSha256=qa_digest,
                  measurement='Actual editor deletions and calls to AudioManager.playSoundEffect(int, float) '
                              'and IAudioTrack starts to audioserver from the IME process, measured using Android 8 Binder tracing.',
                  cases=[dict(gesture=label, deleted=int(count), systemSoundRequests=int(sounds), localTrackStarts=int(starts))
                         for label, count, sounds, starts in checks])
    if local: report['unloadedSystemToneRepeatFallsBackToSystemSound'] = True
    if args.check_tone_switch:
        cases = re.findall(r'(system|crisp) (\S+) down system=(\d+) local=(\d+)', routes)
        assert len(cases) == 8
        report['toneRoutingOnDown'] = [dict(tone=tone, key=key, systemRequests=int(system), localTrackStarts=int(local))
                                       for tone, key, system, local in cases]
    args.out.write_text(json.dumps(report, indent=2) + '\n', encoding='utf8')


if __name__ == '__main__':
    main()

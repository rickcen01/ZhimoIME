"""Capture the disposable API 35 emulator's own PCM output during real delete touches.

Launch Zhimo_API35 with audio output and localhost -grpc <port> -grpc-use-token.
Install grpcio, grpcio-tools and numpy for the test interpreter. The protobuf
schema is supplied by the installed Android emulator. Only synthetic guest
output is sampled. No microphone or desktop mix is opened.
"""
import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import subprocess
import sys
import tempfile
import threading
import time
import wave

import grpc
import grpc_tools
from grpc_tools import protoc
import numpy as np

from build_config import ROOT
from test_sticker_transfer import adb, prepare

RATE = 48000


def connect(serial, sdk, directory):
    discovery = Path(os.environ['LOCALAPPDATA']) / 'Temp/avd/running'
    for file in discovery.glob('pid_*.ini'):
        values = dict(line.split('=', 1) for line in file.read_text().splitlines() if '=' in line)
        if values.get('port.serial') == serial.removeprefix('emulator-') and values.get('avd.id') in ('Zhimo_API26', 'Zhimo_API35'):
            break
    else:
        raise RuntimeError('Cannot locate the dedicated emulator discovery file')
    lib = sdk / 'emulator/lib'
    assert protoc.main(['protoc', '-I' + str(lib), '-I' + str(Path(grpc_tools.__file__).parent / '_proto'),
                        '--python_out=' + directory, str(lib / 'emulator_controller.proto')]) == 0
    sys.path.insert(0, directory)
    import emulator_controller_pb2 as proto
    channel = grpc.insecure_channel('127.0.0.1:' + values['grpc.port'])
    grpc.channel_ready_future(channel).result(timeout=10)
    method = channel.unary_stream('/android.emulation.control.EmulatorController/streamAudio',
                                  request_serializer=proto.AudioFormat.SerializeToString,
                                  response_deserializer=proto.AudioPacket.FromString)
    stream = method(proto.AudioFormat(samplingRate=RATE, format=proto.AudioFormat.AUD_FMT_S16,
                                      channels=proto.AudioFormat.Mono),
                    metadata=(('authorization', 'Bearer ' + values['grpc.token']),))
    return channel, stream


def guest_clock_offset(serial):
    measurements = []
    # Android 8 toybox date has no sub-second format. Logcat supplies the guest's
    # millisecond wall clock for a synthetic calibration marker on that image.
    legacy = not adb(serial, 'shell', 'date', '+%s%3N').strip().isdigit()
    for _ in range(5):
        before = time.time_ns() / 1e6
        if legacy:
            output = adb(serial, 'shell', 'log -t ZhimoPcmClock sync; logcat -b main -v epoch -d -t 128 -s ZhimoPcmClock:I')
            stamps = re.findall(rb'([0-9]+\.[0-9]+)\s+[^\n]*ZhimoPcmClock: sync', output)
            guest = float(stamps[-1]) * 1000
        else:
            guest = int(adb(serial, 'shell', 'date', '+%s%3N'))
        after = time.time_ns() / 1e6
        measurements.append((after - before, (before + after) / 2 - guest))
    return min(measurements)[1]


def capture_output(serial, sdk, mode):
    offset = guest_clock_offset(serial)
    chunks = []
    errors = []
    with tempfile.TemporaryDirectory(prefix='zhimo-emulator-pcm-') as directory:
        channel, stream = connect(serial, sdk, directory)

        def receive():
            try:
                for packet in stream:
                    if packet.audio:
                        chunks.append((packet.timestamp / 1000, packet.audio))
            except grpc.RpcError as ex:
                if ex.code() != grpc.StatusCode.CANCELLED:
                    errors.append(ex)

        reader = threading.Thread(target=receive)
        reader.start()
        try:
            output = adb(serial, 'shell', 'am', 'instrument', '-w', '-r', '-e', 'mode', mode,
                         'dev.zhimo.ime.test/dev.zhimo.ime.UiSmokeInstrumentation').decode('utf8', 'replace')
            time.sleep(.35)
        finally:
            stream.cancel()
            reader.join(timeout=5)
            channel.close()
    if errors:
        raise errors[0]
    return chunks, output, offset


def capture(serial, sdk):
    chunks, output, offset = capture_output(serial, sdk, 'delete-pcm')
    assert 'PASS rendered delete gestures' in output, output
    matches = re.findall(r'pcm (tap|hold|appMuted) deleted=(\d+) startMs=(\d+) endMs=(\d+)', output)
    assert len(matches) == 3 and chunks, (matches, len(chunks))
    return chunks, matches, offset


def samples_in(chunks, start_ms, stop_ms):
    packets = [np.frombuffer(data, dtype='<i2') for stamp, data in chunks if start_ms <= stamp < stop_ms]
    return np.concatenate(packets) if packets else np.array([], dtype=np.int16)


def audible_onsets(data):
    # Ignore low-level output dithering. A local delete sample is 32 ms long.
    if not data.size:
        return [], 0
    absolute = np.abs(data.astype(np.int32))
    peak = int(absolute.max())
    loud = np.flatnonzero(absolute >= max(24, .08 * peak))
    if not loud.size:
        return [], peak
    groups = np.split(loud, np.flatnonzero(np.diff(loud) > RATE * .017) + 1)
    return [int(group[0]) for group in groups], peak


def matched_onsets(data, reference, onsets):
    # Check each independent attack against the complete 32 ms reference. Restrict
    # the search to that attack so a ringing tail cannot merge neighbouring ticks.
    result = []
    for onset in onsets:
        left = max(0, onset - RATE // 100)
        signal = data[left:onset + RATE // 100 + reference.size].astype('float32')
        if signal.size < reference.size:
            continue
        corr = np.correlate(signal, reference, mode='valid')
        power = np.concatenate(([0.], np.cumsum(signal.astype('float64') ** 2)))
        norm = np.sqrt(power[reference.size:] - power[:-reference.size])
        score = corr / np.maximum(norm, 1.)
        at = int(np.argmax(score))
        if score[at] > .62 and norm[at] > 180:
            result.append(left + at)
    return result


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--apk', required=True, type=Path)
    parser.add_argument('--out', required=True, type=Path)
    parser.add_argument('--repeat-preview', type=Path, help='Write guest PCM from the first matched repeat to the last, at its captured level.')
    parser.add_argument('--baseline', action='store_true', help='Measure system clicks without requiring the bundled sample.')
    parser.add_argument('--sdk', type=Path, default=Path(os.environ.get('ANDROID_HOME', r'C:\Users\11\AppData\Local\SGMBuild\sdk')))
    args = parser.parse_args()
    serial = 'emulator-5590'
    assert adb(serial, 'emu', 'avd', 'name').decode().splitlines()[0] == 'Zhimo_API35'
    digest = hashlib.sha256(args.apk.read_bytes()).hexdigest()
    prepare(serial, digest, args.apk)
    original = adb(serial, 'shell', 'settings', 'get', 'system', 'sound_effects_enabled').decode().strip()
    try:
        adb(serial, 'shell', 'settings', 'put', 'system', 'sound_effects_enabled', '1')
        chunks, matches, offset = capture(serial, args.sdk)
    finally:
        if original == 'null':
            adb(serial, 'shell', 'settings', 'delete', 'system', 'sound_effects_enabled')
        else:
            adb(serial, 'shell', 'settings', 'put', 'system', 'sound_effects_enabled', original)
    with wave.open(str(ROOT / 'app/src/main/res/raw/delete_tick.wav'), 'rb') as sample:
        assert sample.getframerate() == RATE and sample.getsampwidth() == 2 and sample.getnchannels() == 1
        reference = np.frombuffer(sample.readframes(sample.getnframes()), dtype='<i2').astype('float32')
    reference /= np.linalg.norm(reference)
    cases = []
    preview = None
    for gesture, removed, start, stop in matches:
        pcm = samples_in(chunks, int(start) + offset - 160, int(stop) + offset + 470)
        audible, peak = audible_onsets(pcm)
        pulses = len(audible)
        onsets = matched_onsets(pcm, reference, audible)
        ticks = len(onsets)
        if gesture == 'hold' and ticks:
            preview = pcm[max(0, onsets[0] - RATE // 200):onsets[-1] + reference.size + RATE // 200]
        cases.append(dict(gesture=gesture, deleted=int(removed), audiblePulses=pulses,
                          matchedRepeatSamples=ticks, peakPcm16=peak))
    print(json.dumps(cases), flush=True)
    # A crisp initial press uses the same sample as repeats. System tone and
    # older releases use a distinct first click, measured by the isolated tap.
    first_matches = next(case['matchedRepeatSamples'] for case in cases if case['gesture'] == 'tap')
    assert first_matches in (0, 1), cases
    for case in cases:
        if case['gesture'] == 'tap':
            assert case['audiblePulses'] == 1, case
        if case['gesture'] == 'appMuted':
            assert case['audiblePulses'] == 0 and case['matchedRepeatSamples'] == 0, case
        if not args.baseline and case['gesture'] == 'hold':
            assert case['audiblePulses'] == case['deleted'], case
            assert case['matchedRepeatSamples'] == case['deleted'] - 1 + first_matches, case
    if args.repeat_preview:
        assert not args.baseline and preview is not None
        args.repeat_preview.parent.mkdir(parents=True, exist_ok=True)
        with wave.open(str(args.repeat_preview), 'wb') as audio:
            audio.setparams((1, 2, RATE, 0, 'NONE', 'not compressed'))
            audio.writeframes(preview.tobytes())
    qa = adb(serial, 'shell', 'pm', 'path', 'dev.zhimo.ime.test').decode().strip().removeprefix('package:')
    qa_sha = hashlib.sha256(adb(serial, 'exec-out', 'cat', qa)).hexdigest()
    report = dict(apk=args.apk.name, apkSha256=digest, instrumentationSha256=qa_sha, avd='Zhimo_API35', capture='EmulatorController.streamAudio',
                  format='48000 Hz mono PCM16', cases=cases)
    args.out.write_text(json.dumps(report, indent=2) + '\n', encoding='utf8')


if __name__ == '__main__':
    main()

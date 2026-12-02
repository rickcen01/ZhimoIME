"""Measure a fixed set of offline conversions against an actual, signed product APK."""
import argparse
import base64
import hashlib
import json
import math
import re
import statistics
import subprocess
from pathlib import Path

from build_config import ROOT
from test_sticker_transfer import ADB


def sha256(data):
    return hashlib.sha256(data).hexdigest()


def summarize(rows):
    elapsed = sorted(value for row in rows for value in row['queryUs'])
    return {
        'cases': len(rows),
        **{f'top{k}': sum(0 < row['rank'] <= k for row in rows) for k in (1, 5, 9)},
        'queryMedianMs': round(statistics.median(elapsed) / 1000, 3),
        'queryP95Ms': round(elapsed[math.ceil(len(elapsed) * .95) - 1] / 1000, 3)
    }


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--apk', type=Path, required=True)
    parser.add_argument('--serial', choices=['emulator-5590', 'emulator-5592'], required=True)
    parser.add_argument('--out', type=Path, required=True)
    parser.add_argument('--fixtures', type=Path, default=ROOT / 'tools/fixtures/pinyin-short-input.tsv')
    parser.add_argument('--candidate-order', action='store_true',
                        help='After timing, compare repair positions and all ordinary candidates against correction disabled.')
    args = parser.parse_args()

    def adb(*command):
        return subprocess.check_output([ADB, '-s', args.serial, *map(str, command)], timeout=300)

    avd = adb('emu', 'avd', 'name').decode().splitlines()[0]
    assert avd == {'emulator-5590': 'Zhimo_API35', 'emulator-5592': 'Zhimo_API26'}[args.serial]
    apk_digest = sha256(args.apk.read_bytes())
    qa_apk = ROOT / 'dist' / 'zhimo-instrumentation.apk'
    qa_digest = sha256(qa_apk.read_bytes())
    for path, package, digest in ((args.apk, 'dev.zhimo.ime', apk_digest),
                                  (qa_apk, 'dev.zhimo.ime.test', qa_digest)):
        assert 'Success' in adb('install', '-r', path).decode()
        installed = adb('shell', 'pm', 'path', package).decode().strip().removeprefix('package:')
        assert sha256(adb('exec-out', 'cat', installed)) == digest
    raw = args.fixtures.read_text(encoding='utf8')
    cases = [line for line in raw.splitlines() if line and not line.startswith('#')]
    assert all(re.fullmatch(r"[a-z0-9-]+\t[a-z2-9']+\t[^\t]+(\t[a-z']+)?", case) for case in cases)
    errata = []
    if args.fixtures.name == 'pinyin-short-input.tsv':
        for line in (args.fixtures.parent / 'pinyin-short-errata.tsv').read_text(encoding='utf8').splitlines():
            if line.startswith('#') or not line:
                continue
            old, new, expected = line.split('\t')
            index = next(i for i, case in enumerate(cases) if case.split('\t')[1:3] == [old, expected])
            errata.append((index, cases[index].replace('\t' + old + '\t', '\t' + new + '\t')))
    measured = cases + [case for _, case in errata]
    code = base64.b64encode('\n'.join(measured).encode()).decode('ascii')
    output = adb('shell', 'am', 'instrument', '-w', '-r', '-e', 'cases', code,
                 '-e', 'candidateOrder', 'yes' if args.candidate_order else 'no',
                 'dev.zhimo.ime.test/dev.zhimo.ime.ShortInputBenchmark').decode()
    if 'INSTRUMENTATION_CODE: -1' not in output:
        raise RuntimeError(output)
    report = json.loads(output.split('RANKS_JSON', 1)[1].split('END_RANKS', 1)[0])
    assert len(report['rows']) == len(measured)
    if args.candidate_order and any('regularOrderPreserved' not in row for row in report['rows']):
        raise RuntimeError('The installed instrumentation APK lacks candidate-order checks. Rebuild the test APK.')
    if errata:
        corrections = report['rows'][len(cases):]
        report['rows'] = report['rows'][:len(cases)]
        fixed = report['rows'].copy()
        report['errata'] = []
        for (index, _), new in zip(errata, corrections):
            report['errata'].append({'originalInput': fixed[index]['input'], 'correctedCase': new})
            fixed[index] = new
        report['correctedTotal'] = summarize(fixed)
    groups = {}
    for row in report['rows']:
        groups.setdefault(row['group'], []).append(row)
    report.update(
        kind='Predefined synthetic single-intent cases. Rank zero means absent.',
        measurement='Empty LM context, offline, correction enabled, no hotwords or personal history. '
                    'Three warm engine queries per case; excludes rendering and debounce.',
        avd=avd, apkSha256=apk_digest, instrumentationSha256=qa_digest,
        fixtureSha256=sha256(raw.encode()),
        total=summarize(report['rows']), groups={name: summarize(rows) for name, rows in groups.items()})
    args.out.write_text(json.dumps(report, indent=2, ensure_ascii=False) + '\n', encoding='utf8')
    print(json.dumps(report['groups'], indent=2), flush=True)


if __name__ == '__main__':
    main()

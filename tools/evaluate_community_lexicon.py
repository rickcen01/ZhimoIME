"""Compare native decoding with and without the installed community dictionary on an isolated AVD."""
import argparse
import base64
import gzip
import hashlib
import json
import random
import sqlite3
import subprocess
from pathlib import Path

from build_config import APK_NAME, ROOT
from make_community_lexicon import ASSET, native_vocabulary
from test_sticker_transfer import ADB

SEED = 20261202


def fixtures(database=None):
    known = native_vocabulary()
    candidates = []
    for line in gzip.decompress(ASSET.read_bytes()).decode().splitlines():
        text, reading, _ = line.split('\t')
        if text not in known:
            candidates.append((text, reading))
    seed = random.Random(SEED)
    if database:
        known.update(text for text, _ in candidates)
        unique = {}
        with sqlite3.connect(database.resolve().as_uri() + '?mode=ro', uri=True) as db:
            population = db.execute('SELECT max(id) FROM words').fetchone()[0]
            while len(unique) < 48:
                key = seed.randint(1, population)
                text, reading = db.execute('SELECT term,py FROM words WHERE id=?', (key,)).fetchone()
                if text not in known:
                    unique[key] = (text, reading)
        sample = unique.values()
    else:
        population = len(candidates)
        sample = seed.sample(candidates, 48)
    rows = []
    for text, reading in sample:
        parts = reading.split("'")
        code = ''.join(parts)
        mixed = parts[0] + ''.join(s[0] for s in parts[1:])
        at = len(code) // 2
        # One adjacent swap near the centre. Pick the next unequal pair if necessary.
        swap = min((i for i in range(len(code) - 1) if code[i] != code[i + 1]), key=lambda i: abs(i - at), default=None)
        codes = {'full': code, 'mixed': mixed, 'omission': code[:at] + code[at + 1:]}
        if swap is not None:
            codes['transpose'] = code[:swap] + code[swap:swap + 2][::-1] + code[swap + 2:]
        rows.extend(f'{group}\t{key}\t{text}' for group, key in codes.items())
        if database:
            digits = code.translate(str.maketrans('abcdefghijklmnopqrstuvwxyz', '22233344455566677778889999'))
            rows.append(f"t9\t{digits}\t{text}\t{parts[0]}'")
    return population, '\n'.join(rows)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--serial', choices=['emulator-5590', 'emulator-5592'], required=True)
    parser.add_argument('--out', type=Path, required=True)
    parser.add_argument('--extended-db', type=Path, help='Benchmark the installed disk index against the native + small dictionary baseline.')
    args = parser.parse_args()

    def adb(*cmd):
        return subprocess.check_output([ADB, '-s', args.serial, *cmd], timeout=240)

    avd = adb('emu', 'avd', 'name').decode().splitlines()[0]
    assert avd == {'emulator-5590': 'Zhimo_API35', 'emulator-5592': 'Zhimo_API26'}[args.serial]
    hashes = {}
    for package, apk in [('dev.zhimo.ime', APK_NAME), ('dev.zhimo.ime.test', 'zhimo-instrumentation.apk')]:
        installed = adb('shell', 'pm', 'path', package).decode().strip().removeprefix('package:')
        digest = hashlib.sha256(adb('exec-out', 'cat', installed)).hexdigest()
        assert digest == hashlib.sha256((ROOT / 'dist' / apk).read_bytes()).hexdigest(), 'Install the matching ' + apk
        hashes[package] = digest
    population, raw = fixtures(args.extended_db)
    encoded = base64.b64encode(raw.encode()).decode()
    mode = 'large-ranking' if args.extended_db else 'community-ranking'
    out = adb('shell', 'am', 'instrument', '-w', '-r', '-e', 'mode', mode, '-e', 'cases', encoded,
              'dev.zhimo.ime.test/dev.zhimo.ime.SmokeInstrumentation').decode()
    if 'INSTRUMENTATION_CODE: -1' not in out:
        raise RuntimeError(out)
    report = json.loads(out.split('COMMUNITY_JSON', 1)[1].split('END_COMMUNITY', 1)[0])
    groups = {}
    for group in ('control', 'full', 'mixed', 'omission', 'transpose', 't9'):
        rows = [row for row in report['rows'] if row['group'] == group]
        if not rows:
            continue
        before = {i for i, r in enumerate(rows) if 0 < r['before'] <= 5}
        after = {i for i, r in enumerate(rows) if 0 < r['after'] <= 5}
        groups[group] = dict(cases=len(rows), beforeTop5=len(before), afterTop5=len(after),
                             gainedTop5=len(after - before), lostTop5=len(before - after))
    report.update(avd=avd, installedSha256=hashes, seed=SEED, sampledReadings=48, sourceReadings=population,
                  fixtureSha256=hashlib.sha256(raw.encode()).hexdigest(), groups=groups,
                  measurement='Uniform sample of bundled community readings whose words are absent as individual native tokens. '
                              'Zero means absent. Empty context, no history, no hotwords. Lookup timings exclude native decoding and UI.')
    if args.extended_db:
        report['measurement'] = ('Uniform seeded random IDs, excluding terms already in the bundled native token and small community vocabularies. '
                                 'Before uses native and small vocabularies; after adds the disk index. T9 locks the first syllable. '
                                 'Rank zero denotes missing; latency measures both supplemental dictionaries and excludes JNI decoding and UI.')
    args.out.write_text(json.dumps(report, ensure_ascii=False, indent=2) + '\n', encoding='utf8')
    print(json.dumps(groups))


if __name__ == '__main__':
    main()

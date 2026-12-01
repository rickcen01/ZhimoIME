"""Generate the public Android update feed from the audited, signed release APKs."""
import hashlib
import json
from build_config import ROOT, VERSION, VERSION_CODE, APK_NAME, UPDATER_NAME

audit = json.loads((ROOT / 'docs/apk-audit.json').read_text(encoding='utf-8'))

def artifact(filename, expected):
    path = ROOT / 'dist' / filename
    sha = hashlib.sha256(path.read_bytes()).hexdigest()
    if sha != expected:
        raise SystemExit(f'{filename} differs from the audited APK')
    return {'size': path.stat().st_size, 'sha256': sha}

changelog = (ROOT / 'CHANGELOG.md').read_text(encoding='utf-8')
heading = next(line for line in changelog.splitlines() if line.startswith('## '))
if heading.split()[1] != VERSION or audit['apk'] != APK_NAME:
    raise SystemExit('The changelog, audit and build versions must agree')
notes = changelog.split(heading, 1)[1].split('\n## ', 1)[0].strip()
if not notes or len(notes) > 4000:
    raise SystemExit('Release notes must contain 1 to 4000 characters')
single = {'schema': 2, 'versionCode': int(VERSION_CODE), 'versionName': VERSION, 'notes': notes,
          'keyboard': artifact(APK_NAME, audit['sha256'])}
def write(name, body):
    path = ROOT / 'updates' / name
    path.parent.mkdir(exist_ok=True)
    path.write_text(json.dumps(body, indent=2, ensure_ascii=False) + '\n', encoding='utf8')
    print(f'Generated {name} for v{VERSION}')
write('android-single.json', single)
# Alpha10 expects two items. Freeze its last migration offer when later single releases ship.
if int(VERSION_CODE) == 11:
    write('android.json', dict(single, schema=1, updater=artifact(UPDATER_NAME, audit['updaterSha256'])))

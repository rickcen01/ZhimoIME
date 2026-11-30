from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
VALUES = dict(line.split('=', 1) for line in (ROOT / 'version.properties').read_text().splitlines() if '=' in line)
VERSION = VALUES['versionName']
VERSION_CODE = VALUES['versionCode']
APK_NAME = f'ZhimoIME-{VERSION}.apk'
UPDATER_NAME = f'ZhimoHotwords-{VERSION}.apk'

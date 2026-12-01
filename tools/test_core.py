from pathlib import Path
import os
import subprocess
from build_config import VERSION

ROOT = Path(__file__).resolve().parents[1]
WORK = Path(os.environ.get('ZHIMO_WORK', r'C:\Users\11\AppData\Local\BuildTestArchive\Work\zhimo-build'))
JDK = Path(os.environ.get('JAVA_HOME', r'C:\Users\11\AppData\Local\SGMBuild\jdk\jdk-17.0.21.1+2'))
EXE = '.exe' if os.name == 'nt' else ''
out = WORK / 'core-tests'
out.mkdir(parents=True, exist_ok=True)
files = list((ROOT / 'app/src/main/java/dev/zhimo/ime/core').glob('*.java'))
files.append(ROOT / 'app/src/main/java/dev/zhimo/ime/StickerGif.java')
files += list((ROOT / 'app/src/test/java').rglob('*.java'))
subprocess.run([str(JDK / 'bin' / ('javac' + EXE)), '-encoding', 'UTF-8', '--release', '17', '-d', str(out), *map(str, files)], check=True)
result = subprocess.run([str(JDK / 'bin' / ('java' + EXE)), '-cp', str(out), 'dev.zhimo.ime.core.CoreTests'], check=True, capture_output=True, text=True)
print(result.stdout, end='')
(ROOT / 'docs' / ('core-tests-' + VERSION + '.txt')).write_text(result.stdout, encoding='utf-8')

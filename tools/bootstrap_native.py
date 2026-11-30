"""Fetch the pinned Android NDK into the user's designated build cache."""
from pathlib import Path
import hashlib
import os
import urllib.request
import zipfile

ROOT = Path(os.environ.get('ZHIMO_TOOLCHAIN', r'C:\Users\11\AppData\Local\BuildTestArchive\Work\zhimo-toolchain'))
URL = 'https://dl.google.com/android/repository/android-ndk-r30-windows.zip'
SHA1 = '9bf167a1985fa7d4a036186b78f702eab9179408'

def main():
    ROOT.mkdir(parents=True, exist_ok=True)
    archive = ROOT / 'android-ndk-r30-windows.zip'
    if not archive.exists():
        part = archive.with_suffix('.part')
        print('Downloading the official Android NDK r30...', flush=True)
        with urllib.request.urlopen(URL, timeout=60) as response, part.open('wb') as output:
            while chunk := response.read(4 * 1024 * 1024):
                output.write(chunk)
        part.replace(archive)
    with archive.open('rb') as stream:
        actual = hashlib.file_digest(stream, 'sha1').hexdigest()
    if actual != SHA1:
        raise SystemExit(f'NDK checksum mismatch: {actual}')
    destination = ROOT / 'android-ndk-r30'
    if not (destination / '.zhimo-extracted').exists():
        print('Verified official checksum; extracting NDK...', flush=True)
        with zipfile.ZipFile(archive) as bundle:
            for entry in bundle.infolist():
                target = (ROOT / entry.filename).resolve()
                if not target.is_relative_to(ROOT.resolve()):
                    raise ValueError('Unsafe archive member')
            bundle.extractall(ROOT)
        (destination / '.zhimo-extracted').write_text(actual)
    print(destination, flush=True)

if __name__ == '__main__':
    main()

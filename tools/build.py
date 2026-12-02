"""Dependency-free Android build using official SDK/JDK/NDK tools.

Run through build_test_paths.py on this Windows workstation. Tool paths can be
overridden; source, assets and third-party inputs live entirely in this project.
"""
from pathlib import Path
import argparse
import hashlib
import json
import os
import shutil
import subprocess
import sys
import zipfile
import xml.etree.ElementTree as ET
from build_config import VERSION, VERSION_CODE, APK_NAME, UPDATER_NAME

ROOT = Path(__file__).resolve().parents[1]
WORK = Path(os.environ.get('ZHIMO_WORK', r'C:\Users\11\AppData\Local\BuildTestArchive\Work\zhimo-build'))
CHAIN = Path(os.environ.get('ZHIMO_TOOLCHAIN', r'C:\Users\11\AppData\Local\BuildTestArchive\Work\zhimo-toolchain'))
EXE = '.exe' if os.name == 'nt' else ''

def run(*args, **kwargs):
    subprocess.run([str(x) for x in args], check=True, **kwargs)

def need(path):
    path = Path(path)
    if not path.is_file(): raise SystemExit(f'Missing build tool/input: {path}')
    return path

def zip_member(archive, name, data, compress=zipfile.ZIP_DEFLATED):
    info = zipfile.ZipInfo(name, date_time=(1980, 1, 1, 0, 0, 0))
    info.compress_type = compress
    info.external_attr = 0o644 << 16
    archive.writestr(info, data)

def record_digest(output):
    digest = hashlib.sha256(output.read_bytes()).hexdigest()
    (output.with_suffix('.apk.sha256')).write_text(digest + '  ' + output.name + '\n', encoding='utf-8')
    print(json.dumps({'apk': str(output), 'bytes': output.stat().st_size, 'sha256': digest}, ensure_ascii=False), flush=True)

def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('--sdk', type=Path, default=os.environ.get('ANDROID_HOME', r'C:\Users\11\AppData\Local\SGMBuild\sdk'))
    parser.add_argument('--jdk', type=Path, default=os.environ.get('JAVA_HOME', r'C:\Users\11\AppData\Local\SGMBuild\jdk\jdk-17.0.21.1+2'))
    parser.add_argument('--ndk', type=Path, default=os.environ.get('ANDROID_NDK_HOME', str(CHAIN / 'android-ndk-r30')))
    parser.add_argument('--abi', nargs='+', default=['arm64-v8a', 'x86_64'], choices=['arm64-v8a', 'x86_64'])
    parser.add_argument('--skip-native', action='store_true')
    parser.add_argument('--native-only', action='store_true')
    parser.add_argument('--test-apk', action='store_true')
    parser.add_argument('--updater', action='store_true', help='Build the final migration APK for the old two-package client')
    parser.add_argument('--release-signing-dir', type=Path, help='Directory containing the authorized Harness signing bundle')
    args = parser.parse_args()
    if args.updater and (args.test_apk or args.native_only): parser.error('Select a single APK')
    if args.test_apk and args.release_signing_dir:
        parser.error('The release key is reserved for the keyboard and updater')
    WORK.mkdir(parents=True, exist_ok=True)
    os.environ.update({key: str(WORK.parent) for key in ['TEMP', 'TMP', 'TMPDIR']})
    java = need(args.jdk / 'bin' / ('java' + EXE))
    javac = need(args.jdk / 'bin' / ('javac' + EXE))
    android_jar = need(args.sdk / 'platforms/android-35/android.jar')
    bt = args.sdk / 'build-tools/35.0.0'
    cmake = Path(os.environ.get('CMAKE', str(CHAIN / 'python/cmake/data/bin' / ('cmake' + EXE))))
    ninja = Path(os.environ.get('NINJA', str(CHAIN / 'python/ninja/data/bin' / ('ninja' + EXE))))
    # pip's ninja distribution keeps its native executable alongside the module.
    if not ninja.exists(): ninja = CHAIN / 'python/ninja' / ('ninja' + EXE)
    if not ninja.exists(): ninja = CHAIN / 'python/bin' / ('ninja' + EXE)
    env = os.environ.copy()
    env['PYTHONPATH'] = str(CHAIN / 'python') + os.pathsep + env.get('PYTHONPATH', '')
    for abi in ([] if args.updater else args.abi):
        native = WORK / 'native' / abi
        if not args.skip_native:
            print(f'Building native engine: {abi}', flush=True)
            run(need(cmake), '-S', ROOT / 'app/src/main/cpp', '-B', native, '-G', 'Ninja',
                '-DCMAKE_MAKE_PROGRAM=' + str(need(ninja)),
                '-DCMAKE_TOOLCHAIN_FILE=' + str(need(args.ndk / 'build/cmake/android.toolchain.cmake')),
                '-DANDROID_ABI=' + abi, '-DANDROID_PLATFORM=android-26', '-DANDROID_STL=c++_static',
                '-DCMAKE_BUILD_TYPE=Release', env=env)
            run(cmake, '--build', native, '--target', 'zhimo', '-j', str(min(os.cpu_count() or 4, 8)), env=env)
        need(native / 'libzhimo.so')
    if args.native_only: return
    stage = WORK / ('updater-package' if args.updater else 'test-package' if args.test_apk else 'package')
    stage.mkdir(parents=True, exist_ok=True)
    # Remove only generated class/dex/resource directories, never source or external workspaces.
    for name in ['classes', 'generated', 'dex']:
        target = (stage / name).resolve()
        if not target.is_relative_to(WORK.resolve()): raise ValueError('Unsafe build output')
        if target.exists(): shutil.rmtree(target)
        target.mkdir(parents=True)
    classes, generated, dex = [stage / x for x in ['classes', 'generated', 'dex']]
    source_root = ROOT / ('updater/src/main' if args.updater else 'app/src/androidTest' if args.test_apk else 'app/src/main')
    source_manifest = source_root / 'AndroidManifest.xml'
    # Windows aapt2 uses narrow path APIs. Stage resource inputs in the ASCII work path.
    manifest = stage / 'AndroidManifest.xml'
    ns = 'http://schemas.android.com/apk/res/android'
    ET.register_namespace('android', ns)
    definition = ET.parse(source_manifest)
    definition.getroot().set('package', 'dev.zhimo.hotwords' if args.updater else 'dev.zhimo.ime.test' if args.test_apk else 'dev.zhimo.ime')
    definition.getroot().set('{' + ns + '}versionCode', VERSION_CODE)
    definition.getroot().set('{' + ns + '}versionName', VERSION)
    # Android derives activity compatibility defaults when it parses <application>.
    # A later <uses-sdk> gives the package the right target but leaves legacy window limits.
    sdk_element = ET.Element('uses-sdk', {'{' + ns + '}minSdkVersion': '26', '{' + ns + '}targetSdkVersion': '35'})
    definition.getroot().insert(0, sdk_element)
    definition.write(manifest, encoding='utf-8', xml_declaration=True)
    resources = stage / 'res'
    if resources.exists(): shutil.rmtree(resources)
    shutil.copytree(ROOT / 'app/src/main/res', resources)
    compiled = stage / 'resources.zip'
    linked = stage / 'linked.apk'
    aapt = need(bt / ('aapt2' + EXE))
    if not args.updater: run(aapt, 'compile', '--dir', resources, '-o', compiled)
    run(aapt, 'link', '--manifest', manifest, '-I', android_jar, '--java', generated,
        '-o', linked, *([] if args.updater else [compiled]), '--auto-add-overlay')
    sources = list((source_root / 'java').rglob('*.java'))
    sources += list(generated.rglob('*.java'))
    classpath = str(android_jar)
    if args.test_apk: classpath += os.pathsep + str(WORK / 'package/classes')
    ocr_jar = None
    if not args.test_apk and not args.updater:
        ocr_aar = need(ROOT / 'third_party/ocr/tesseract4android-4.9.0.aar')
        if hashlib.sha256(ocr_aar.read_bytes()).hexdigest() != 'bce5d6413a1a5ae3d7240033fbbc851ba3217d0a08d9769400e17a077f42cb2a':
            raise ValueError('OCR Android library differs from the pinned release')
        ocr_jar = stage / 'ocr-classes.jar'
        with zipfile.ZipFile(ocr_aar) as library:
            ocr_jar.write_bytes(library.read('classes.jar'))
        classpath += os.pathsep + str(ocr_jar)
    argfile = stage / 'javac.args'
    argfile.write_text('\n'.join('"' + str(p).replace('\\', '/') + '"' for p in sources), encoding='utf-8')
    run(javac, '-J-Dfile.encoding=UTF-8', '-encoding', 'UTF-8', '--release', '17', '-cp', classpath, '-d', classes, '@' + str(argfile))
    jar = stage / 'classes.jar'
    with zipfile.ZipFile(jar, 'w') as output:
        for file in sorted(classes.rglob('*.class')): zip_member(output, file.relative_to(classes).as_posix(), file.read_bytes())
    run(java, '-cp', bt / 'lib/d8.jar', 'com.android.tools.r8.D8', '--release', '--min-api', '26',
        '--lib', android_jar, '--output', dex, jar, *([ocr_jar] if ocr_jar else []))
    unsigned = stage / 'unsigned.apk'
    with zipfile.ZipFile(linked) as base, zipfile.ZipFile(unsigned, 'w') as output:
        # Keep aapt2's storage choice so resources opened by file descriptor remain seekable.
        for entry in base.infolist():
            zip_member(output, entry.filename, base.read(entry), entry.compress_type)
        for file in dex.glob('*.dex'): zip_member(output, file.name, file.read_bytes())
        if not args.test_apk and not args.updater:
            for abi in args.abi:
                binary = stage / ('libzhimo-' + abi + '.so')
                shutil.copy2(WORK / 'native' / abi / 'libzhimo.so', binary)
                host = 'windows-x86_64' if os.name == 'nt' else 'linux-x86_64'
                strip = need(args.ndk / 'toolchains/llvm/prebuilt' / host / 'bin' / ('llvm-strip' + EXE))
                run(strip, '--strip-unneeded', binary)
                zip_member(output, f'lib/{abi}/libzhimo.so', binary.read_bytes(), zipfile.ZIP_STORED)
                with zipfile.ZipFile(ocr_aar) as library:
                    for soname in ('libjpeg.so', 'libpngx.so', 'libleptonica.so', 'libtesseract.so'):
                        data = library.read(f'jni/{abi}/{soname}')
                        zip_member(output, f'lib/{abi}/{soname}', data, zipfile.ZIP_STORED)
            for file in sorted((ROOT / 'third_party/sime/save').iterdir()):
                if file.name in ['emoji.txt', 'sime.ft.dict.txt']: continue
                if file.is_file(): zip_member(output, 'assets/' + file.name, file.read_bytes())
            for file in (ROOT / 'app/src/main/assets').rglob('*'):
                if file.is_file(): zip_member(output, 'assets/' + file.relative_to(ROOT / 'app/src/main/assets').as_posix(), file.read_bytes())
            zip_member(output, 'assets/community-lexicon.json', (ROOT / 'updates/community-lexicon.json').read_bytes())
            zip_member(output, 'assets/extended-lexicon.json', (ROOT / 'updates/extended-lexicon.json').read_bytes())
    aligned = stage / 'aligned.apk'
    run(need(bt / ('zipalign' + EXE)), '-f', '-P', '16', '4', unsigned, aligned)
    dist = ROOT / 'dist'; dist.mkdir(exist_ok=True)
    output = dist / (UPDATER_NAME if args.updater else 'zhimo-instrumentation.apk' if args.test_apk else APK_NAME)
    if args.release_signing_dir:
        from sign_release import sign_aligned
        sign_aligned(java, bt, args.release_signing_dir, aligned, output)
        record_digest(output)
        return
    # Development signing key is local to this task, excluded from the repository.
    key = WORK / 'zhimo-development.p12'
    if not key.exists():
        run(args.jdk / 'bin' / ('keytool' + EXE), '-genkeypair', '-keystore', key,
            '-storepass', 'android', '-keypass', 'android', '-alias', 'zhimo-dev',
            '-dname', 'CN=Zhimo Development', '-keyalg', 'RSA', '-keysize', '2048', '-validity', '3650')
    run(java, '-jar', bt / 'lib/apksigner.jar', 'sign', '--ks', key, '--ks-pass', 'pass:android',
        '--key-pass', 'pass:android', '--ks-key-alias', 'zhimo-dev', '--out', output, aligned)
    run(java, '-jar', bt / 'lib/apksigner.jar', 'verify', '--verbose', output)
    run(bt / ('zipalign' + EXE), '-c', '-P', '16', '4', output)
    record_digest(output)


if __name__ == '__main__': main()

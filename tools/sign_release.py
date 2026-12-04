"""Sign a Zhimo release APK, with support for the historic two-package releases."""

import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
import sys
import tempfile
import zipfile


CERT_SHA256 = "7255659277844f8204003c4c479f2d4c1131c969f97191eff61d61445c43dc31"
PACKAGES = {"dev.zhimo.ime": "ZhimoIME", "dev.zhimo.hotwords": "ZhimoHotwords"}
EXE = ".exe" if os.name == "nt" else ""


def run(args, env=None):
    result = subprocess.run(args, stdin=subprocess.DEVNULL, capture_output=True, env=env)
    if result.returncode:
        message = (result.stderr or result.stdout).decode("utf-8", errors="replace").strip()
        raise ValueError(f"{Path(args[0]).name} failed\n{message}")
    return result.stdout


def sha256(path):
    with path.open("rb") as stream:
        return hashlib.file_digest(stream, "sha256").hexdigest()


def sign_aligned(java, build_tools, signing_dir, aligned, output):
    """Sign an aligned APK, verify its identity and alignment, then install the finished file."""
    config = json.loads((signing_dir / "zhimo-signing.json").read_text(encoding="utf-8"))
    keystore = signing_dir / "zhimo-release.p12"
    env = dict(os.environ, ZHIMO_STORE_PASSWORD=config["storePassword"],
               ZHIMO_KEY_PASSWORD=config["keyPassword"])
    cert = run([java.with_name("keytool" + EXE), "-exportcert", "-storetype", "PKCS12",
                "-keystore", keystore, "-alias", config["alias"], "-storepass:env", "ZHIMO_STORE_PASSWORD"], env)
    if hashlib.sha256(cert).hexdigest() != CERT_SHA256:
        raise ValueError("Signing bundle does not match the published Zhimo certificate")
    signer = [java, "-jar", build_tools / "lib/apksigner.jar"]
    output.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(prefix="zhimo-apksign-") as folder:
        signed = Path(folder) / "signed.apk"
        run([*signer, "sign", "--ks", keystore, "--ks-key-alias", config["alias"],
             "--ks-pass", "env:ZHIMO_STORE_PASSWORD", "--key-pass", "env:ZHIMO_KEY_PASSWORD",
             "--v4-signing-enabled", "false", "--out", signed, aligned], env)
        report = run([*signer, "verify", "--verbose", "--print-certs", signed]).decode("utf-8")
        signers = re.findall(r"(?im)^Signer #\d+ certificate SHA-256 digest: ([a-f0-9]{64})\s*$", report)
        if signers != [CERT_SHA256]:
            raise ValueError("APK signature differs from the published Zhimo certificate")
        run([build_tools / ("zipalign" + EXE), "-c", "-P", "16", "4", signed])
        atomic_copy(signed, output)


def atomic_copy(source, destination):
    # The final rename stays on the destination filesystem, including on Windows.
    with tempfile.NamedTemporaryFile(dir=destination.parent, prefix=".zhimo-", suffix=".part", delete=False) as out:
        partial = Path(out.name)
    try:
        shutil.copyfile(source, partial)
        os.replace(partial, destination)
    finally:
        partial.unlink(missing_ok=True)


def keyboard_permissions(code):
    permissions = set()
    if code >= 11:
        permissions.update(("INTERNET", "ACCESS_NETWORK_STATE", "RECEIVE_BOOT_COMPLETED", "REQUEST_INSTALL_PACKAGES"))
    if code >= 15:
        permissions.update(("FOREGROUND_SERVICE", "FOREGROUND_SERVICE_MEDIA_PROJECTION", "POST_NOTIFICATIONS"))
    if code >= 18:
        permissions.update(("READ_EXTERNAL_STORAGE", "READ_MEDIA_IMAGES", "READ_MEDIA_VISUAL_USER_SELECTED"))
    if code >= 23:
        permissions.add("MANAGE_EXTERNAL_STORAGE")
    if code >= 30:
        permissions.add("VIBRATE")
    return {"android.permission." + name for name in permissions}


def identity(aapt, apk):
    badging = run([aapt, "dump", "badging", apk]).decode("utf-8", errors="replace")
    found = re.search(r"(?m)^package: name='([^']+)' versionCode='(\d+)' versionName='([^']+)'", badging)
    if not found or found[1] not in PACKAGES:
        raise ValueError("Unrecognized Zhimo package")
    package, code, version = found.groups()
    if not re.fullmatch(r"[0-9][A-Za-z0-9._-]*", version):
        raise ValueError("Unexpected release version name")
    permissions = set(re.findall(r"(?m)^uses-permission[^:]*:\s*name='([^']+)'", badging))
    if package == "dev.zhimo.ime":
        if permissions != keyboard_permissions(int(code)):
            raise ValueError("The keyboard permissions differ from its release profile")
    elif int(code) >= 11 and permissions:
        raise ValueError("The legacy migration APK must have no requested permissions")
    return package, int(code), version


def sign_release(inputs, java, build_tools, signing_dir, output_dir):
    with tempfile.TemporaryDirectory(prefix="zhimo-release-") as folder:
        stage = Path(folder)
        aapt = build_tools / ("aapt2" + EXE)
        packages = {}
        versions = set()
        for i, source in enumerate(inputs):
            local = stage / f"input-{i}.apk"
            shutil.copyfile(source, local)
            package, code, version = identity(aapt, local)
            if package in packages:
                raise ValueError("Duplicate APK package")
            packages[package] = local
            versions.add((code, version))
        if "dev.zhimo.ime" not in packages or len(versions) != 1:
            raise ValueError("Select a keyboard and, for a legacy release, its matching updater")
        code, version = versions.pop()
        if len(packages) == 2 and code > 11:
            raise ValueError("This release uses the single keyboard APK")
        archive = stage / "signed.zip"
        hashes = {}
        with zipfile.ZipFile(archive, "x") as bundle:
            for package, apk in packages.items():
                name = PACKAGES[package]
                aligned = stage / f"{name}-aligned.apk"
                run([build_tools / ("zipalign" + EXE), "-f", "-P", "16", "4", apk, aligned])
                signed = stage / f"{name}-{version}.apk"
                sign_aligned(java, build_tools, signing_dir, aligned, signed)
                if identity(aapt, signed) != (package, code, version):
                    raise ValueError("Signed APK identity changed")
                hashes[signed.name] = sha256(signed)
                with signed.open("rb") as source, bundle.open(zipfile.ZipInfo(signed.name), "w") as out:
                    shutil.copyfileobj(source, out)
        output_dir.mkdir(parents=True, exist_ok=True)
        destination = output_dir / f"ZhimoIME-{version}-signed.zip"
        atomic_copy(archive, destination)
    print(json.dumps({"file": str(destination.resolve()), "versionCode": code, "versionName": version,
                      "certificateSha256": CERT_SHA256, "apkSha256": hashes}, ensure_ascii=False, indent=2))


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("apks", nargs="+", type=Path)
    parser.add_argument("--signing-dir", type=Path, default=Path(__file__).resolve().parent)
    parser.add_argument("--sdk", type=Path, default=os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT"))
    parser.add_argument("--jdk", type=Path, default=os.environ.get("JAVA_HOME"))
    parser.add_argument("--out-dir", type=Path, default=Path.cwd())
    args = parser.parse_args()
    java = args.jdk / "bin" / ("java" + EXE) if args.jdk else shutil.which("java")
    if not args.sdk or not java:
        parser.error("Set ANDROID_HOME and JAVA_HOME or pass --sdk and --jdk")
    sign_release(args.apks, Path(java), args.sdk / "build-tools/35.0.0", args.signing_dir, args.out_dir)


if __name__ == "__main__":
    try:
        main()
    except (OSError, ValueError, KeyError, zipfile.BadZipFile) as error:
        sys.exit(str(error))

"""Upgrade a full alpha34 memory vault and exercise normal writes on a named QA AVD."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import subprocess

from build_config import APK_NAME, ROOT, VERSION

parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument("--serial", required=True)
args = parser.parse_args()
sdk = Path(os.environ["ANDROID_HOME"])
adb_bin = sdk / "platform-tools" / ("adb.exe" if os.name == "nt" else "adb")


def adb(*parts, check=True, timeout=180):
    result = subprocess.run([adb_bin, "-s", args.serial, *map(str, parts)], capture_output=True,
                            check=check, timeout=timeout, encoding="utf-8", errors="replace")
    return result.stdout.strip()


if not args.serial.startswith("emulator-"):
    raise SystemExit("Requires a dedicated Zhimo QA AVD")
name = adb("emu", "avd", "name").splitlines()[0].strip()
if name not in {"Zhimo_API26", "Zhimo_API35"}:
    raise SystemExit(f"Unexpected AVD {name}")
previous = "0.22.0-alpha34"
old_manifest = json.loads(subprocess.check_output(
    ["git", "show", f"v{previous}:updates/android-single.json"], cwd=ROOT))
old = ROOT / "dist" / f"ZhimoIME-{previous}.apk"
new = ROOT / "dist" / APK_NAME


def digest(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()


if digest(old) != old_manifest["keyboard"]["sha256"]:
    raise SystemExit("Previous APK differs from its published digest")
new_digest = digest(new)
target = "dev.zhimo.ime"
runner = f"{target}.test/{target}.UpgradeInstrumentation"


def install(path, replace=False):
    output = adb("install", *(["-r"] if replace else []), path)
    if "Success" not in output:
        raise RuntimeError(output)


def stage(mode):
    adb("shell", "am", "force-stop", target)
    output = adb("shell", "am", "instrument", "-w", "-r", "-e", "mode", "capacity-" + mode, runner, timeout=1500)
    print(mode, output, flush=True)
    if "PASS " not in output or "INSTRUMENTATION_CODE: -1" not in output:
        raise RuntimeError(f"Failed capacity {mode} on {name}")
    return next(line.split("PASS ", 1)[1] for line in output.splitlines() if "PASS " in line)


adb("uninstall", target, check=False)
install(old)
install(ROOT / "dist" / "zhimo-instrumentation.apk", replace=True)
results = {"seed": stage("seed")}
install(new, replace=True)
installed = adb("shell", "pm", "path", target).removeprefix("package:")
if adb("shell", "sha256sum", installed).split()[0] != new_digest:
    raise RuntimeError("Unexpected installed APK")
for mode in ("grow", "ui", "verify", "recovery"):
    results[mode] = stage(mode)
report = {"from": previous, "to": VERSION, "avd": name, "apkSha256": new_digest, "passed": True, "checks": results}
path = ROOT / "docs" / f"memory-capacity-{VERSION}-api{name.split('API')[1]}.json"
path.write_text(json.dumps(report, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")

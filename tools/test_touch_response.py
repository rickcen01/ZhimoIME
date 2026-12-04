"""Measure touch hits, haptic request phase and release-to-editor timing on the API 35 QA AVD."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import shutil
import statistics
import subprocess

from build_config import APK_NAME, ROOT, VERSION


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--baseline", action="store_true", help="exercise the published alpha29 before the fix")
    args = parser.parse_args()
    serial = "emulator-5590"
    adb_exe = Path(os.environ.get("ANDROID_HOME", "G:/DevData/SGMBuild/sdk")) / "platform-tools" / "adb.exe"

    def adb(*opts):
        return subprocess.check_output([shutil.which("adb") or str(adb_exe), "-s", serial, *opts], timeout=180).decode("utf8")

    assert adb("emu", "avd", "name").splitlines()[0] == "Zhimo_API35"
    version = "0.18.2-alpha29" if args.baseline else VERSION
    hashes = {}
    apk = f"ZhimoIME-{version}.apk" if args.baseline else APK_NAME
    for pkg, name in (("dev.zhimo.ime", apk), ("dev.zhimo.ime.test", "zhimo-instrumentation.apk")):
        location = adb("shell", "pm", "path", pkg).strip().removeprefix("package:")
        hashes[pkg] = adb("shell", "toybox", "sha256sum", location).split()[0]
        assert hashes[pkg] == hashlib.sha256((ROOT / "dist" / name).read_bytes()).hexdigest()

    def run(mode, receiver):
        result = adb("shell", "am", "instrument", "-w", "-r", "-e", "mode", mode, "dev.zhimo.ime.test/dev.zhimo.ime." + receiver)
        print(result, flush=True)
        assert "INSTRUMENTATION_CODE: -1" in result and "INSTRUMENTATION_RESULT: stream=PASS" in result, result
        return result

    ime = "dev.zhimo.ime/.ZhimoService"
    original = adb("shell", "settings", "get", "secure", "default_input_method").strip()
    enabled = adb("shell", "ime", "list", "-s").splitlines()
    try:
        run("touch-response-setup", "SmokeInstrumentation")
        adb("shell", "ime", "enable", ime)
        adb("shell", "ime", "set", ime)
        output = run("touch-response-baseline" if args.baseline else "touch-response", "UiSmokeInstrumentation")
    finally:
        if original and original not in ("null", ime):
            adb("shell", "ime", "set", original)
        if ime not in enabled:
            adb("shell", "ime", "disable", ime)
        run("touch-response-restore", "SmokeInstrumentation")
    metrics = json.loads(next(line.split("metrics=", 1)[1] for line in output.splitlines()
                              if line.startswith("INSTRUMENTATION_RESULT: metrics=")))
    measurements = metrics["releaseToEditorMs"]
    assert len(measurements) == 32
    metrics["releaseToEditorP50Ms"] = statistics.median(measurements)
    metrics["releaseToEditorP95Ms"] = sorted(measurements)[30]
    checks = [line.split("stream=PASS ", 1)[1] for line in output.splitlines() if line.startswith("INSTRUMENTATION_STATUS: stream=PASS ")]
    record = dict(version=version, avd="Zhimo_API35", installedSha256=hashes,
                  measurement="A real editor observes injected MotionEvent UP to TextWatcher callback (uptime ms). "
                              "Haptic phase comes from the Android vibrator service while the finger is held. "
                              "These measure software dispatch on an emulator, not acoustic or physical vibration onset.",
                  metrics=metrics, checks=checks)
    path = ROOT / "docs" / f"touch-response-{version}-api35.json"
    path.write_text(json.dumps(record, indent=2, ensure_ascii=False) + "\n", encoding="utf8")


if __name__ == "__main__":
    main()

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
    parser.add_argument("--baseline", action="store_true", help="exercise alpha30 for haptics or alpha29 for touch response")
    parser.add_argument("--haptics", action="store_true", help="measure style selection, real keys, candidates and the system switch")
    parser.add_argument("--long-vibration", action="store_true", help="with --baseline, seed alpha31's settings before upgrading in place; then run again on the updated APK")
    parser.add_argument("--light-tap", action="store_true", help="with --baseline, select Standard and 40 ms on alpha32; then upgrade in place and run again")
    parser.add_argument("--qa-apk", type=Path, default=ROOT / "dist/zhimo-instrumentation.apk")
    args = parser.parse_args()
    serial = "emulator-5590"
    adb_exe = Path(os.environ.get("ANDROID_HOME", "G:/DevData/SGMBuild/sdk")) / "platform-tools" / "adb.exe"

    def adb(*opts):
        return subprocess.check_output([shutil.which("adb") or str(adb_exe), "-s", serial, *opts], timeout=180).decode("utf8")

    assert adb("emu", "avd", "name").splitlines()[0] == "Zhimo_API35"
    baseline_version = "0.19.0-alpha30" if args.haptics else "0.18.2-alpha29"
    if args.long_vibration:
        baseline_version = "0.19.1-alpha31"
    if args.light_tap:
        baseline_version = "0.20.0-alpha32"
    version = baseline_version if args.baseline else VERSION
    hashes = {}
    apk = f"ZhimoIME-{version}.apk" if args.baseline else APK_NAME
    for pkg, path in (("dev.zhimo.ime", ROOT / "dist" / apk), ("dev.zhimo.ime.test", args.qa_apk)):
        location = adb("shell", "pm", "path", pkg).strip().removeprefix("package:")
        hashes[pkg] = adb("shell", "toybox", "sha256sum", location).split()[0]
        assert hashes[pkg] == hashlib.sha256(path.read_bytes()).hexdigest()

    def run(mode, receiver):
        result = adb("shell", "am", "instrument", "-w", "-r", "-e", "mode", mode, "dev.zhimo.ime.test/dev.zhimo.ime." + receiver)
        print(result, flush=True)
        assert "INSTRUMENTATION_CODE: -1" in result and "INSTRUMENTATION_RESULT: stream=PASS" in result, result
        return result

    ime = "dev.zhimo.ime/.ZhimoService"
    original = adb("shell", "settings", "get", "secure", "default_input_method").strip()
    enabled = adb("shell", "ime", "list", "-s").splitlines()
    system_options = {}
    try:
        upgrade = args.long_vibration or args.light_tap
        if args.haptics or upgrade:
            for key in ("haptic_feedback_enabled", "keyboard_vibration_enabled"):
                system_options[key] = adb("shell", "settings", "get", "system", key).strip()
                adb("shell", "settings", "put", "system", key, "1")
        if not upgrade or args.baseline:
            run("touch-response-setup", "SmokeInstrumentation")
        adb("shell", "ime", "enable", ime)
        adb("shell", "ime", "set", ime)
        scenario = "haptic-choices" if args.haptics else "touch-response"
        if args.light_tap:
            scenario = "light-tap-seed" if args.baseline else "light-tap"
            if not args.baseline:
                run("light-tap-preferences", "SmokeInstrumentation")
        elif args.long_vibration:
            scenario = "long-vibration-seed" if args.baseline else "long-vibration"
        elif args.baseline:
            scenario += "-baseline"
        output = run(scenario, "UiSmokeInstrumentation")
    finally:
        for key, value in system_options.items():
            if value == "null": adb("shell", "settings", "delete", "system", key)
            else: adb("shell", "settings", "put", "system", key, value)
        if original and original not in ("null", ime):
            adb("shell", "ime", "set", original)
        if ime not in enabled:
            adb("shell", "ime", "disable", ime)
        if not (upgrade and args.baseline):
            run("touch-response-restore", "SmokeInstrumentation")
    metrics = json.loads(next(line.split("metrics=", 1)[1] for line in output.splitlines()
                              if line.startswith("INSTRUMENTATION_RESULT: metrics=")))
    if args.long_vibration or args.light_tap:
        record = dict(version=version, avd="Zhimo_API35", installedSha256=hashes,
                      measurement="Android vibrator service played effects for dev.zhimo.ime; durations are software requests, not measured physical motor motion.",
                      effects=metrics)
        feature = "light-tap" if args.light_tap else "long-vibration"
        path = ROOT / "docs" / f"{feature}-{version}-api35.json"
        path.write_text(json.dumps(record, indent=2, ensure_ascii=False) + "\n", encoding="utf8")
        return
    if args.haptics:
        record = dict(version=version, avd="Zhimo_API35", installedSha256=hashes,
                      measurement="Effects in Android vibrator_manager history attributed to dev.zhimo.ime. "
                                  "Each observed effect was one request. Physical motor strength is not measured.",
                      effects=metrics)
        path = ROOT / "docs" / f"haptic-settings-{version}-api35.json"
        path.write_text(json.dumps(record, indent=2, ensure_ascii=False) + "\n", encoding="utf8")
        return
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

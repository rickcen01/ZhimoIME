"""Check clipboard delivery after a temporarily suppressed Android notification on a dedicated AVD."""
import argparse
import hashlib
import json
from pathlib import Path

from build_config import APK_NAME, ROOT, VERSION
from test_sticker_transfer import adb


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--serial", choices=["emulator-5590", "emulator-5592"], default="emulator-5590")
    parser.add_argument("--baseline", action="store_true", help="expect the original alpha28 to miss the first copy")
    parser.add_argument("--out", type=Path)
    args = parser.parse_args()
    serial = args.serial
    avd = adb(serial, "emu", "avd", "name").decode().splitlines()[0]
    assert avd == {"emulator-5590": "Zhimo_API35", "emulator-5592": "Zhimo_API26"}[serial], avd
    version = "0.18.1-alpha28" if args.baseline else VERSION
    apk = f"ZhimoIME-{version}.apk" if args.baseline else APK_NAME
    sha = {}
    for pkg, file in (("dev.zhimo.ime", apk), ("dev.zhimo.ime.test", "zhimo-instrumentation.apk")):
        location = adb(serial, "shell", "pm", "path", pkg).decode().strip().removeprefix("package:")
        digest = adb(serial, "shell", "toybox", "sha256sum", location).split()[0].decode()
        assert digest == hashlib.sha256((ROOT / "dist" / file).read_bytes()).hexdigest(), "Install the matching " + file
        sha[pkg] = digest

    def run(mode, receiver):
        output = adb(serial, "shell", "am", "instrument", "-w", "-r", "-e", "mode", mode,
                     "dev.zhimo.ime.test/dev.zhimo.ime." + receiver).decode().replace("\r", "")
        print(output, flush=True)
        return output

    ime = "dev.zhimo.ime/.ZhimoService"
    previous = adb(serial, "shell", "settings", "get", "secure", "default_input_method").decode().strip()
    enabled = adb(serial, "shell", "ime", "list", "-s").decode().splitlines()
    suites = {}
    try:
        adb(serial, "shell", "ime", "enable", ime)
        adb(serial, "shell", "ime", "set", ime)
        cases = [("auto-setup", "copy-once")] if args.baseline else [
            ("auto-setup", "copy-once"), ("auto-setup-clear", "copy-once-clear"),
            ("auto-setup-clear", "copy-once-password"),
            ("auto-setup", "auto-clip"), ("auto-setup-clear", "auto-clear")]
        for fixture, mode in cases:
            prepared = run(fixture, "SmokeInstrumentation")
            assert "PASS clipboard fixture ready" in prepared and "INSTRUMENTATION_CODE: -1" in prepared
            # An Android 8 process restart can forget that a default-allow app-op has been used.
            if avd == "Zhimo_API26" and adb(serial, "shell", "cmd", "appops", "get",
                                            "dev.zhimo.ime", "READ_CLIPBOARD").decode().strip() == "No operations.":
                adb(serial, "shell", "cmd", "appops", "set", "dev.zhimo.ime", "READ_CLIPBOARD", "allow")
            result = run(mode, "UiSmokeInstrumentation")
            checks = [line.split("stream=PASS ", 1)[1] for line in result.splitlines()
                      if line.startswith("INSTRUMENTATION_STATUS: stream=PASS ")]
            if args.baseline:
                assert checks == ["switched to Android Settings immediately after one editor copy"], result
                assert "Missing UI: 已存 1 条" in result and "INSTRUMENTATION_RESULT: stream=FAIL" in result, result
                suites[mode] = {"checks": checks, "observed": "The private list stayed empty after the first copy."}
            else:
                assert checks and "INSTRUMENTATION_RESULT: stream=PASS" in result and "INSTRUMENTATION_CODE: -1" in result, result
                if mode == "copy-once-password":
                    verified = run("verify-missed-password", "SmokeInstrumentation")
                    assert "PASS recovered password is stored once with a masked preview" in verified and "INSTRUMENTATION_CODE: -1" in verified
                    checks.append("Vault contains one original password fixture and masks its preview.")
                suites[mode] = {"checks": checks}
    finally:
        if previous and previous != "null" and previous != ime:
            adb(serial, "shell", "ime", "set", previous)
        if ime not in enabled:
            adb(serial, "shell", "ime", "disable", ime)
    name = "baseline-" if args.baseline else ""
    path = args.out or ROOT / "docs" / f"first-copy-{name}{version}-api{avd.removeprefix('Zhimo_API')}.json"
    path.write_text(json.dumps(dict(version=version, avd=avd, installedSha256=sha, suites=suites),
                               indent=2, ensure_ascii=False) + "\n", encoding="utf8")


if __name__ == "__main__":
    main()

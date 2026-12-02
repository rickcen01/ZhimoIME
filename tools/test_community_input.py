"""Exercise the installed IME and QA editor on the dedicated Android 8 test AVD."""
import argparse
import json
from pathlib import Path

from test_sticker_transfer import adb


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--serial", required=True, choices=["emulator-5592"])
    parser.add_argument("--out", type=Path)
    args = parser.parse_args()
    serial = args.serial
    avd = adb(serial, "emu", "avd", "name").decode().splitlines()[0]
    assert avd == "Zhimo_API26", avd
    component = "dev.zhimo.ime/.ZhimoService"
    previous = adb(serial, "shell", "settings", "get", "secure", "default_input_method").decode().strip()
    enabled = adb(serial, "shell", "ime", "list", "-s").decode().splitlines()
    try:
        adb(serial, "shell", "ime", "enable", component)
        adb(serial, "shell", "ime", "set", component)
        raw = adb(serial, "shell", "am", "instrument", "-w", "-r", "-e", "mode", "community-input",
                  "dev.zhimo.ime.test/dev.zhimo.ime.UiSmokeInstrumentation")
        log = raw.decode("utf-8", "replace").replace("\r", "")
        print(log, flush=True)
        assert "INSTRUMENTATION_CODE: -1" in log and "INSTRUMENTATION_RESULT: stream=PASS" in log, log
        checks = [line.split("stream=PASS ", 1)[1] for line in log.splitlines()
                  if line.startswith("INSTRUMENTATION_STATUS: stream=PASS ")]
        assert len(checks) == 2 and any("成像算法" in line for line in checks)
        location = adb(serial, "shell", "pm", "path", "dev.zhimo.ime").decode().strip().removeprefix("package:")
        digest = adb(serial, "shell", "toybox", "sha256sum", location).split()[0].decode()
        if args.out:
            report = {"avd": avd, "apkSha256": digest, "code": "chengxsf", "text": "成像算法", "checks": checks}
            args.out.write_bytes((json.dumps(report, ensure_ascii=False, indent=2) + "\n").encode())
    finally:
        if previous and previous != "null" and previous != component:
            adb(serial, "shell", "ime", "set", previous)
        if component not in enabled:
            adb(serial, "shell", "ime", "disable", component)


if __name__ == "__main__":
    main()

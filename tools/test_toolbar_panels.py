"""Exercise real panel shortcuts, emoji tabs and clipboard security on the dedicated API 35 AVD."""
import argparse
import base64
import hashlib
import json
from pathlib import Path

from build_config import APK_NAME, ROOT, VERSION
from test_sticker_transfer import adb


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--out", type=Path, default=ROOT / "docs" / f"toolbar-panels-{VERSION}-api35.json")
    args = parser.parse_args()
    serial = "emulator-5590"
    avd = adb(serial, "emu", "avd", "name").decode().splitlines()[0]
    assert avd == "Zhimo_API35", avd
    hashes = {}
    for package, file in (("dev.zhimo.ime", APK_NAME), ("dev.zhimo.ime.test", "zhimo-instrumentation.apk")):
        location = adb(serial, "shell", "pm", "path", package).decode().strip().removeprefix("package:")
        digest = adb(serial, "shell", "toybox", "sha256sum", location).split()[0].decode()
        assert digest == hashlib.sha256((ROOT / "dist" / file).read_bytes()).hexdigest(), "Install the matching " + file
        hashes[package] = digest
    ime = "dev.zhimo.ime/.ZhimoService"
    previous = adb(serial, "shell", "settings", "get", "secure", "default_input_method").decode().strip()
    enabled = adb(serial, "shell", "ime", "list", "-s").decode().splitlines()
    navbar = next(line.split()[-1] for line in adb(serial, "shell", "cmd", "overlay", "list").decode().splitlines()
                  if line.startswith("[x] com.android.internal.systemui.navbar."))
    gestures = "com.android.internal.systemui.navbar.gestural"
    try:
        # Three-button navigation consumes the reference footer on this viewport.
        if navbar != gestures:
            adb(serial, "shell", "cmd", "overlay", "enable-exclusive", "--category", gestures)
        setup = adb(serial, "shell", "am", "instrument", "-w", "-r", "-e", "mode", "toolbar-setup",
                    "dev.zhimo.ime.test/dev.zhimo.ime.SmokeInstrumentation").decode()
        assert "INSTRUMENTATION_CODE: -1" in setup and "stream=PASS toolbar-fixture " in setup, setup
        tile = setup.split("stream=PASS toolbar-fixture ", 1)[1].splitlines()[0]
        adb(serial, "shell", "ime", "enable", ime)
        adb(serial, "shell", "ime", "set", ime)
        log = adb(serial, "shell", "am", "instrument", "-w", "-r", "-e", "mode", "toolbar-panels",
                  "-e", "code", base64.b64encode(tile.encode()).decode(),
                  "dev.zhimo.ime.test/dev.zhimo.ime.UiSmokeInstrumentation").decode().replace("\r", "")
        print(log, flush=True)
        assert "INSTRUMENTATION_CODE: -1" in log and "INSTRUMENTATION_RESULT: stream=PASS" in log, log
        checks = [line.removeprefix("INSTRUMENTATION_STATUS: stream=PASS ") for line in log.splitlines()
                  if line.startswith("INSTRUMENTATION_STATUS: stream=PASS ")]
        assert len(checks) >= 19, checks
        result = dict(version=VERSION, avd=avd, installedSha256=hashes, checks=checks)
        args.out.write_bytes((json.dumps(result, ensure_ascii=False, indent=2) + "\n").encode("utf8"))
    finally:
        if previous and previous != "null" and previous != ime:
            adb(serial, "shell", "ime", "set", previous)
        if ime not in enabled:
            adb(serial, "shell", "ime", "disable", ime)
        if navbar != gestures:
            adb(serial, "shell", "cmd", "overlay", "enable-exclusive", "--category", navbar)
        restore = adb(serial, "shell", "am", "instrument", "-w", "-r", "-e", "mode", "toolbar-restore",
                      "dev.zhimo.ime.test/dev.zhimo.ime.SmokeInstrumentation").decode()
        assert "stream=PASS restored toolbar fixture" in restore, restore


if __name__ == "__main__":
    main()

"""Exercise real mirror downloads and process restarts on the dedicated, empty API 26 AVD."""
import argparse
import json
import subprocess
from pathlib import Path

from test_sticker_transfer import ADB, adb


PHASES = ("pause", "resume", "restore", "remove")


def record(serial, phase):
    # Each invocation lets Android tear down the old product process. Nothing is copied into its storage.
    args = [ADB, "-s", serial, "shell", "am", "instrument", "-w", "-r", "-e", "mode", "extended-" + phase,
            "dev.zhimo.ime.test/dev.zhimo.ime.SmokeInstrumentation"]
    result = subprocess.check_output(args, timeout=1200).decode("utf-8", "replace")
    print(result, flush=True)
    assert "INSTRUMENTATION_CODE: -1" in result, result
    return json.loads(result.split("LARGE_TRANSFER_JSON", 1)[1].split("END_LARGE_TRANSFER", 1)[0])


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--serial", required=True, choices=["emulator-5592"])
    parser.add_argument("--out", required=True, type=Path)
    args = parser.parse_args()
    avd = adb(args.serial, "emu", "avd", "name").decode().splitlines()[0]
    assert avd == "Zhimo_API26", avd
    location = adb(args.serial, "shell", "pm", "path", "dev.zhimo.ime").decode().strip().removeprefix("package:")
    digest = adb(args.serial, "shell", "toybox", "sha256sum", location).split()[0].decode()
    report = {"avd": avd, "apkSha256": digest, "checks": [record(args.serial, stage) for stage in PHASES]}
    args.out.write_bytes((json.dumps(report, ensure_ascii=False, indent=2) + "\n").encode())


if __name__ == "__main__":
    main()

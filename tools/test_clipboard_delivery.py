"""Time real, single editor copies with the keyboard hidden on dedicated QA emulators."""
import argparse
import hashlib
import json

from build_config import ROOT, VERSION
from test_sticker_transfer import adb, prepare


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--serial", choices=["emulator-5590", "emulator-5592"], required=True)
    parser.add_argument("--baseline", action="store_true", help="exercise the released alpha38 APK")
    args = parser.parse_args()
    serial = args.serial
    avd = adb(serial, "emu", "avd", "name").decode().splitlines()[0]
    assert avd == {"emulator-5590": "Zhimo_API35", "emulator-5592": "Zhimo_API26"}[serial], avd
    version = "0.26.0-alpha38" if args.baseline else VERSION
    apk = ROOT / "dist" / f"ZhimoIME-{version}.apk"
    digest = hashlib.sha256(apk.read_bytes()).hexdigest()
    expected = ("644aab7af480db11bebc73327bb84e0eb751a25e5f25fe9dc8f7311d88091ca6" if args.baseline
                else json.loads((ROOT / "docs/apk-audit.json").read_bytes())["sha256"])
    assert digest == expected, "Use the audited, signed APK"
    prepare(serial, digest, apk)

    def suite(mode, receiver):
        result = adb(serial, "shell", "am", "instrument", "-w", "-r", "-e", "mode", mode,
                     "dev.zhimo.ime.test/dev.zhimo.ime." + receiver).decode().replace("\r", "")
        print(result, flush=True)
        assert "INSTRUMENTATION_RESULT: stream=PASS" in result and "INSTRUMENTATION_CODE: -1" in result
        return result

    suite("auto-setup-clear", "SmokeInstrumentation")
    adb(serial, "shell", "cmd", "appops", "set", "dev.zhimo.ime", "READ_CLIPBOARD", "allow")
    adb(serial, "shell", "cmd", "appops", "set", "dev.zhimo.ime", "WRITE_CLIPBOARD", "allow")
    suffix = "-baseline" if args.baseline else ""
    result = suite("clipboard-delivery" + suffix, "UiSmokeInstrumentation")
    metrics = json.loads(next(line.split("=", 1)[1] for line in result.splitlines()
                              if line.startswith("INSTRUMENTATION_RESULT: metrics=")))
    suite("verify-clipboard-delivery" + suffix, "SmokeInstrumentation")
    record = dict(version=version, avd=avd, apkSha256=digest, exactOriginalsVerified=True, **metrics)
    if not args.baseline:
        suite("auto-reset", "SmokeInstrumentation")
        suite("verify-clipboard-clear-race", "SmokeInstrumentation")
        record["replacementAndRevokedConsentVerified"] = True
    path = ROOT / "docs" / f"clipboard-delivery-{version}-api{avd.removeprefix('Zhimo_API')}.json"
    path.write_text(json.dumps(record, indent=2) + "\n", encoding="utf8")


if __name__ == "__main__":
    main()

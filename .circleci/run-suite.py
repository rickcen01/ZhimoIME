"""Run the existing CI test entry points and produce file-level JUnit reports."""
import argparse
from pathlib import Path
import subprocess
import sys
import time
import xml.etree.ElementTree as ET


TEST_FILES = {"tools/test_core.py", "tools/test_extended_publish.py"}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--junit", type=Path, required=True)
    args = parser.parse_args()
    files = [line.strip().replace(chr(92), "/") for line in sys.stdin if line.strip()]
    if not files or any(file not in TEST_FILES for file in files):
        parser.error("expected tracked test file paths on stdin")
    suite = ET.Element("testsuite", name="ZhimoIME")
    failures = 0
    for filename in files:
        started = time.monotonic()
        result = subprocess.run(
            [sys.executable, filename], stdout=subprocess.PIPE,
            stderr=subprocess.STDOUT, encoding="utf-8", errors="replace",
        )
        print(result.stdout, end="", flush=True)
        case = ET.SubElement(
            suite, "testcase", classname="zhimo.ci", name=filename,
            file=filename, time=f"{time.monotonic() - started:.3f}",
        )
        ET.SubElement(case, "system-out").text = result.stdout
        if result.returncode:
            failures += 1
            ET.SubElement(case, "failure", message=f"Exit code {result.returncode}").text = result.stdout
    suite.set("tests", str(len(files)))
    suite.set("failures", str(failures))
    args.junit.parent.mkdir(parents=True, exist_ok=True)
    ET.ElementTree(suite).write(args.junit, encoding="utf-8", xml_declaration=True)
    return int(failures > 0)


if __name__ == "__main__":
    sys.exit(main())

"""Measure the portrait iFly layout on the dedicated Android 15 QA emulator.

Target rectangles were measured from the supplied 1200 x 2670 reference.
Only aggregate measurements and the synthetic editor's keyboard are retained.
"""
import argparse
import hashlib
import io
import json
import subprocess
import time
from pathlib import Path

import cv2
import numpy as np
from PIL import Image

from build_config import APK_NAME, ROOT, VERSION


ROWS = [
    (1784, 155, [(17, 103), (137, 101), (255, 101), (372, 101), (490, 101),
                 (608, 101), (726, 101), (844, 100), (961, 101), (1079, 103)]),
    (1965, 156, [(78, 101), (196, 101), (314, 100), (431, 101), (549, 101),
                 (667, 101), (785, 101), (902, 101), (1020, 101)]),
    (2146, 156, [(17, 145), (196, 101), (314, 100), (431, 101), (549, 101),
                 (667, 101), (785, 101), (902, 101), (1037, 145)]),
    (2327, 156, [(17, 162), (196, 120), (332, 104), (452, 295), (764, 103),
                 (884, 119), (1020, 162)]),
]


def measure(image):
    pixels = np.asarray(image.convert("RGB")).astype(np.int16)
    assert image.size == (1200, 2670), image.size
    background = pixels[1900, 0]
    distance = np.abs(pixels - background).max(axis=2)
    foreground = (distance > 10).astype(np.uint8)
    foreground[:1570] = 0
    _, _, stats, _ = cv2.connectedComponentsWithStats(foreground)
    caps = [[int(v) for v in box[:4]] for box in stats[1:]
            if 80 < box[3] < 210 and 75 < box[2] < 650 and box[4] > 4500]
    rows = []
    for rect in sorted(caps, key=lambda r: r[1]):
        if not rows or abs(rows[-1][0][1] - rect[1]) > 15:
            rows.append([])
        rows[-1].append(rect)
    for row in rows:
        row.sort(key=lambda r: r[0])
    assert [len(row) for row in rows] == [10, 9, 9, 7], rows
    first = rows[0][0]
    top = first[1]
    while top > 0 and distance[top - 1, 0] <= 10:
        top -= 1
    differences = []
    for actual, (y, height, widths) in zip(rows, ROWS):
        for cap, (x, width) in zip(actual, widths):
            differences.append([abs(v - ref) for v, ref in zip(cap, [x, y, width, height])])
    x, y, w, h = first
    glyph = pixels[y + 42:y + h - 8, x + 10:x + w - 10].max(axis=2) < 110
    gy, gx = np.nonzero(glyph)
    assert gx.size, "Q glyph not visible"
    glyph_box = [int(gx.min() + 10), int(gy.min() + 42), int(np.ptp(gx) + 1), int(np.ptp(gy) + 1)]
    # The top hint '1' is light grey, centred and physically separate from the Q.
    hint = pixels[y + 5:y + 45, x + w // 4:x + 3 * w // 4].mean(axis=2) < 232
    hy, hx = np.nonzero(hint)
    assert hx.size, "Q number hint not visible"
    hint_x = int(round((hx.min() + hx.max()) / 2 + w // 4))
    return dict(screen=list(image.size), surfaceRgb=background.tolist(), keyboardTop=top, caps=rows,
                maxErrorPx=np.max(differences, axis=0).tolist(), qGlyph=glyph_box, qHintCenterX=hint_x)


def measure_other(image, reference):
    pixels = np.asarray(image.convert("RGB")).astype(np.int16)
    surface = pixels[image.height * 4 // 5, 0]
    ink = (np.abs(pixels - surface).max(axis=2) > 10).astype(np.uint8)
    ink[:image.height // 2] = 0
    _, _, stats, _ = cv2.connectedComponentsWithStats(ink)
    caps = [tuple(map(int, box[:4])) for box in stats[1:]
            if 70 < box[3] < 250 and 55 < box[2] < 680 and box[4] > 3500]
    rows = []
    for cap in sorted(caps, key=lambda r: r[1]):
        if not rows or cap[1] - rows[-1][0][1] > 12:
            rows.append([])
        rows[-1].append(cap)
    for row in rows:
        row.sort()
    first = next(i for i, row in enumerate(rows) if len(row) == 10)
    letters, home, _, bottom = rows[first:first + 4]
    pitch = (letters[-1][0] - letters[0][0]) / 9
    vertical = float(np.median([r[1] for r in home]) - np.median([r[1] for r in letters]))
    width, height = (float(np.median([r[i] for r in letters])) for i in (2, 3))
    source_pitch, source_vertical, source_width, source_height, weights = reference
    ratios = [vertical / pitch, width / pitch, height / pitch]
    source = [v / source_pitch for v in (source_vertical, source_width, source_height)]
    # Public product photos are scaled; compare ratios on this viewport.
    assert max(abs(a - b) for a, b in zip(ratios, source)) < .10, (ratios, source)
    assert len(bottom) == len(weights), bottom
    inset = pitch - width
    shares = np.array([r[2] + inset for r in bottom])
    assert np.max(np.abs(shares / shares.sum() - np.array(weights) / sum(weights))) <= .025, bottom
    return dict(xPitch=round(pitch, 2), yPitch=vertical, keycap=[width, height],
                bottomWidths=[r[2] for r in bottom], sourceRatios=[round(v, 3) for v in source])


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--serial", choices=["emulator-5590"], default="emulator-5590")
    parser.add_argument("--out", type=Path, required=True)
    parser.add_argument("--keyboard-image", type=Path)
    args = parser.parse_args()
    adb = [r"C:\Users\11\AppData\Local\SGMBuild\adb\platform-tools\adb.exe", "-s", args.serial]

    def run(*parts):
        return subprocess.check_output(adb + list(map(str, parts)), timeout=200)

    def shell(*parts):
        return run("shell", *parts).decode("utf8", "replace").strip()

    assert run("emu", "avd", "name").decode().splitlines()[0] == "Zhimo_API35"
    attrs = {key: shell("wm", key) for key in ("size", "density")}
    rotation = shell("wm", "user-rotation").split()
    night = shell("cmd", "uimode", "night").split()[-1]
    font_scale = shell("settings", "get", "system", "font_scale")
    navbar = next((line.split()[-1] for line in shell("cmd", "overlay", "list").splitlines()
                   if line.startswith("[x] com.android.internal.systemui.navbar.")), None)
    apk = ROOT / "dist" / APK_NAME
    qa = ROOT / "dist/zhimo-instrumentation.apk"
    for package, path in [("dev.zhimo.ime", apk), ("dev.zhimo.ime.test", qa)]:
        assert b"Success" in run("install", "-r", path)
        installed = shell("pm", "path", package).removeprefix("package:")
        assert hashlib.sha256(run("exec-out", "cat", installed)).digest() == hashlib.sha256(path.read_bytes()).digest()
    shell("ime", "enable", "dev.zhimo.ime/.ZhimoService")
    shell("ime", "set", "dev.zhimo.ime/.ZhimoService")
    report = dict(version=VERSION, apkSha256=hashlib.sha256(apk.read_bytes()).hexdigest(),
                  instrumentationSha256=hashlib.sha256(qa.read_bytes()).hexdigest(), viewports=[])
    try:
        shell("cmd", "overlay", "enable-exclusive", "--category", "com.android.internal.systemui.navbar.gestural")
        shell("cmd", "uimode", "night", "no")
        shell("settings", "put", "system", "font_scale", "1.0")
        shell("wm", "user-rotation", "lock", "0")
        for size, dpi, mode in [("1200x2670", 520, "reference"), ("720x1500", 320, "viewport"),
                                ("1800x840", 320, "viewport")]:
            shell("wm", "size", size)
            shell("wm", "density", dpi)
            time.sleep(1)
            output = shell("am", "instrument", "-w", "-r", "-e", "mode", "profile-geometry",
                           "-e", "code", mode, "dev.zhimo.ime.test/dev.zhimo.ime.UiSmokeInstrumentation")
            assert "INSTRUMENTATION_CODE: -1" in output and "captured idle QWERTY" in output, output
            report["viewports"].append(dict(size=size, density=dpi, touchPassed=True))
            if mode == "reference":
                png = run("exec-out", "cat", "/sdcard/Android/data/dev.zhimo.ime.test/files/profile-geometry.png")
                image = Image.open(io.BytesIO(png))
                data = measure(image)
                print(json.dumps(data, ensure_ascii=False), flush=True)
                assert max(data["maxErrorPx"]) <= 6 and abs(data["keyboardTop"] - 1641) <= 6, data
                assert max(abs(a - b) for a, b in zip(data["qGlyph"], [30, 55, 42, 53])) <= 7, data
                assert abs(data["qHintCenterX"] - data["caps"][0][0][2] // 2) <= 3, data
                report["geometry"] = data
                if args.keyboard_image:
                    image.crop((0, data["keyboardTop"], image.width, image.height)).save(args.keyboard_image)
                output = shell("am", "instrument", "-w", "-r", "-e", "mode", "profiles",
                               "dev.zhimo.ime.test/dev.zhimo.ime.UiSmokeInstrumentation")
                assert "live profile scenarios" in output and "INSTRUMENTATION_CODE: -1" in output, output
                report["otherProfiles"] = {}
                references = {
                    "sogou": (69.6, 101.3, 57, 77, [1.35, 1.18, 1, 3.13, 1.18, 2.16]),
                    "wetype": (85.7, 128, 70, 97, [2, 1, 3.67, 1.33, 2]),
                    "gboard": (44.6, 66, 37, 52, [1.45, 1, 1, 4.1, 1, 1.45]),
                    "swiftkey": (22, 35.3, 18, 31, [1, 1, 1, 4.5, 1, 1.5]),
                }
                for name, reference in references.items():
                    path = "/sdcard/Android/data/dev.zhimo.ime.test/files/keyboard-profile-" + name + ".png"
                    capture = Image.open(io.BytesIO(run("exec-out", "cat", path)))
                    report["otherProfiles"][name] = measure_other(capture, reference)
                output = shell("am", "instrument", "-w", "-r", "-e", "mode", "window-geometry",
                               "dev.zhimo.ime.test/dev.zhimo.ime.SmokeInstrumentation")
                assert "PASS measured IME window widths" in output and "INSTRUMENTATION_CODE: -1" in output, output
                report["resizedWindowDp"] = [400, 320, 280, 400]
    finally:
        for key, previous in attrs.items():
            shell("wm", key, previous.split("Override " + key + ": ")[-1] if "Override " in previous else "reset")
        shell("wm", "user-rotation", *rotation)
        shell("cmd", "uimode", "night", night)
        if font_scale == "null":
            shell("settings", "delete", "system", "font_scale")
        else:
            shell("settings", "put", "system", "font_scale", font_scale)
        if navbar:
            shell("cmd", "overlay", "enable-exclusive", "--category", navbar)
        else:
            shell("cmd", "overlay", "disable", "com.android.internal.systemui.navbar.gestural")
    args.out.write_text(json.dumps(report, ensure_ascii=False, indent=2) + "\n", encoding="utf8")


if __name__ == "__main__":
    main()

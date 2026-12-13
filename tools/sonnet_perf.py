#!/usr/bin/env python3
"""Repeatable ADB launch and scroll timing on an authorized dedicated Android test device."""
import argparse
import csv
import json
from math import ceil
from pathlib import Path
import re
import statistics as stats
import subprocess
import sys
import time
from uuid import uuid4
import xml.etree.ElementTree as ET

DEFAULT_PACKAGE = "app.spotless.music"
# Explicit list only: never send commands to an arbitrary installed package.
PKGS = {DEFAULT_PACKAGE, "app.spotless.music.beta", "app.spotless.music.beta.dev",
        "app.spotless.music.dev", "app.myspoti.stable", "app.myspoti.stable.dev", "app.myspoti.dev"}


def fields(output):
    return {k: v for k, v in re.findall(r"(?m)^\s*(\w+):\s*([^\n]+)", output)}


def percent(values, frac):
    return sorted(values)[ceil(frac * len(values)) - 1] if values else None


def frames(raw):
    """Preserve valid unique HWUI durations and optional Android frame deadlines."""
    rows, header, enabled = {}, None, False
    for line in raw.splitlines():
        if line.strip() == "---PROFILEDATA---":
            enabled = not enabled
            header = None
            continue
        if not enabled:
            continue
        cols = next(csv.reader([line]))
        if cols and cols[0] == "Flags":
            header = cols
        if not header or not cols or cols[0] != "0":
            continue
        data = dict(zip(header, cols))
        try:
            begin = int(data["IntendedVsync"])
            end = int(data["FrameCompleted"])
            deadline = int(data.get("FrameDeadline", "0"))
        except (ValueError, KeyError):
            continue
        if begin <= 0 or not 0 < end - begin <= 60_000_000_000:
            continue
        rows[(begin, end)] = [round((end - begin) / 1e6, 3),
                              end > deadline if 0 < deadline - begin <= 1_000_000_000 else None]
    return list(rows.values())


def compare(paths):
    a, b = [json.loads(path.read_text(encoding="utf-8")) for path in paths]
    keys = ("device", "package", "protocol", "fixture")
    changed = [x for x in keys if a.get(x) != b.get(x)]
    if changed:
        raise ValueError("unmatched report fields: " + ", ".join(changed))
    return {label: {"condition": run["condition"], "apk_version": run["version"],
                    "first_display_ms_p50": stats.median([x["launch_total_ms"] for x in run["runs"]]),
                    "scroll_frames": sum(len(x["frames_ms_and_missed_deadline"]) for x in run["runs"]),
                    "scroll_frame_p95_ms_median_of_runs": stats.median([
                        percent([f[0] for f in x["frames_ms_and_missed_deadline"]], .95) for x in run["runs"]]),
                    "deadline_miss_percent_median_of_runs": stats.median([x["deadline_miss_percent"] for x in run["runs"]])
                    if all(x["deadline_miss_percent"] is not None for x in run["runs"]) else None}
            for label, run in zip(("baseline", "candidate"), (a, b))}


def capture(a):
    if a.package not in PKGS or a.iterations < 3 or a.iterations > 30:
        raise ValueError("use a supported Spotless package and 3–30 iterations")
    if not a.dedicated_test_device:
        raise ValueError("confirm a dedicated, unlocked test phone via --dedicated-test-device")
    x, start, end = a.swipe
    if not (0 < x < 1 and 0 < end < start < 1):
        raise ValueError("--swipe needs X, START_Y, END_Y as ascending-screen fractions")
    if not a.out.parent.is_dir() or a.out.exists():
        raise ValueError("report parent must exist and output must be a new path")
    if len(a.home_marker.strip()) < 2 or not a.device_label or not a.apk_sha256:
        raise ValueError("record Home marker, pseudonymous device label, and APK hash")
    if not re.fullmatch("[0-9a-fA-F]{64}", a.apk_sha256):
        raise ValueError("APK SHA-256 must be exactly 64 hex digits")

    def adb(*args):
        r = subprocess.run([a.adb, "-s", a.serial, *args], capture_output=True, text=True, timeout=30)
        if r.returncode:
            raise RuntimeError("ADB command failed: " + " ".join(args[:3]))
        return r.stdout

    pkg = adb("shell", "dumpsys", "package", a.package)
    version = re.search(r"\bversionName=(\S+)", pkg)
    code = re.search(r"\bversionCode=(\d+)", pkg)
    ready = adb("get-state").strip() == "device" and version and code
    if not ready:
        raise RuntimeError("selected device or installed package is unavailable")
    wm = adb("shell", "wm", "size")
    sizes = re.findall(r"(\d+)x(\d+)", wm)
    if not sizes:
        raise RuntimeError("cannot calibrate screen size")
    w, h = map(int, sizes[-1])
    if w >= h:
        raise RuntimeError("use unlocked portrait orientation")
    activity = adb("shell", "cmd", "package", "resolve-activity", "--brief", "-a", "android.intent.action.MAIN",
                   "-c", "android.intent.category.LAUNCHER", a.package).splitlines()[-1].strip()
    if not re.fullmatch(re.escape(a.package) + r"/[.\w$]+", activity):
        raise RuntimeError("Sonnet launcher activity not resolved")
    path = "/data/local/tmp/sonnet-perf-" + uuid4().hex + ".xml"

    def home():
        adb("shell", "uiautomator", "dump", path)
        dump = adb("shell", "cat", path)
        nodes = [n.attrib for n in ET.fromstring(dump).iter("node") if n.get("package") == a.package]
        marker = any(a.home_marker in (n.get("text"), n.get("content-desc"), n.get("resource-id")) for n in nodes)
        identity = tuple((n.get("resource-id"), n.get("text"), n.get("content-desc"), n.get("bounds")) for n in nodes)
        return marker, identity

    seen = []
    try:
        for attempt in range(a.iterations + 1):
            adb("shell", "am", "force-stop", a.package)
            launch = fields(adb("shell", "am", "start", "-W", "-n", activity))
            if launch.get("Status") != "ok" or launch.get("LaunchState", "COLD") != "COLD" or not launch.get("TotalTime", "").isdigit():
                raise RuntimeError("cold launch timing unavailable")
            time.sleep(2)
            marker, before = home()
            if not marker:
                raise RuntimeError("test Home marker not found, report not usable")
            adb("shell", "dumpsys", "gfxinfo", a.package, "reset")
            adb("shell", "input", "swipe", str(int(w * x)), str(int(h * start)), str(int(w * x)), str(int(h * end)), "650")
            time.sleep(.35)
            sample = frames(adb("shell", "dumpsys", "gfxinfo", a.package, "framestats"))
            _, after = home()
            if len(sample) < 10 or not after or before == after:
                raise RuntimeError("insufficient HWUI frames or no observable scroll movement")
            deadlines = [v for _, v in sample if v is not None]
            if attempt:
                seen.append({"launch_total_ms": int(launch["TotalTime"]), "launch_state": launch.get("LaunchState"),
                             "frames_ms_and_missed_deadline": sample, "deadline_miss_percent":
                             round(100 * sum(deadlines) / len(deadlines), 3) if deadlines else None})
    finally:
        try:
            adb("shell", "rm", "-f", path)
        except RuntimeError:
            print("Could not clean up temporary UI dump; delete it from the dedicated device.", file=sys.stderr)

    report = {"format": 1, "condition": a.condition, "apk_sha256": a.apk_sha256, "fixture": a.fixture,
              "version": {"name": version[1], "code": int(code[1])}, "package": a.package,
              "device": {"label": a.device_label, "model": adb("shell", "getprop", "ro.product.model").strip(),
                         "api": adb("shell", "getprop", "ro.build.version.sdk").strip(), "window": [w, h]},
              "protocol": {"iterations": a.iterations, "swipe": a.swipe, "launch_settle_s": 2, "swipe_ms": 650},
              "runs": seen}
    with a.out.open("x", encoding="utf-8") as out:
        json.dump(report, out, indent=2)
        out.write("\n")
    print(f"Saved {len(seen)} iterations to {a.out}")


def main():
    p = argparse.ArgumentParser(description=__doc__)
    sub = p.add_subparsers(dest="cmd", required=True)
    c = sub.add_parser("capture")
    c.add_argument("--adb", default="adb")
    c.add_argument("--package", default=DEFAULT_PACKAGE)
    c.add_argument("--serial", required=True)
    c.add_argument("--device-label", required=True, help="anonymous label for one specific physical test phone")
    c.add_argument("--condition", required=True)
    c.add_argument("--fixture", required=True, help="numbered nonpersonal local fixture identifier")
    c.add_argument("--home-marker", required=True, help="exact unique accessible test Home text, description or id")
    c.add_argument("--apk-sha256", required=True)
    c.add_argument("--swipe", nargs=3, type=float, default=[.55, .74, .35])
    c.add_argument("--iterations", type=int, default=10)
    c.add_argument("--out", required=True, type=Path)
    c.add_argument("--dedicated-test-device", action="store_true")
    s = sub.add_parser("compare")
    s.add_argument("reports", nargs=2, type=Path)
    a = p.parse_args()
    try:
        if a.cmd == "capture":
            capture(a)
        else:
            print(json.dumps(compare(a.reports), indent=2))
        return 0
    except (RuntimeError, OSError, ValueError, KeyError, ET.ParseError, subprocess.TimeoutExpired) as e:
        print(e, file=sys.stderr)
        return 1


if __name__ == "__main__":
    raise SystemExit(main())

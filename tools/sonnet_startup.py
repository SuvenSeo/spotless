#!/usr/bin/env python3
"""Record first display and Sonnet's process-local usable-Home marker on a dedicated device."""
import argparse
from decimal import Decimal
import json
from pathlib import Path
import re
import statistics
import subprocess
import sys
import time

from sonnet_perf import DEFAULT_PACKAGE, PKGS, fields, percent

MARKER = re.compile(
    r"^\s*(\d+\.\d+)\s+\d+\s+\d+\s+[VDIWEF]\s+SonnetStartup\s*:"
    r"\s*home_usable_ms=(\d+)\s*$",
    re.MULTILINE,
)


def find_marker(output, device_epoch):
    """Return first fresh numeric marker; ignore other text without persisting logs."""
    candidates = [(Decimal(timestamp), int(delta)) for timestamp, delta in MARKER.findall(output)
                  if Decimal(timestamp) >= device_epoch and int(delta) > 0]
    return min(candidates)[1] if candidates else None


def summarize(runs):
    found = [run["usable_home_ms"] for run in runs if run["usable_home_ms"] is not None]
    first_display = [run["first_display_ms"] for run in runs]
    return {
        "launch_count": len(runs),
        "first_display_ms_median": statistics.median(first_display),
        "usable_home_samples": len(found),
        "usable_home_missing_or_timed_out": len(runs) - len(found),
        "usable_home_ms_median": statistics.median(found) if found else None,
        "usable_home_ms_p90": percent(found, .90),
        "usable_home_ms_max": max(found) if found else None,
    }


def capture(a):
    if not a.dedicated_test_device or a.package not in PKGS:
        raise ValueError("choose a supported package and confirm the dedicated test device")
    if not 3 <= a.iterations <= 30 or not 5 <= a.ready_timeout <= 120:
        raise ValueError("require 3–30 iterations and a 5–120 second marker timeout")
    if not re.fullmatch(r"[a-fA-F0-9]{64}", a.apk_sha256) or a.out.exists():
        raise ValueError("require APK SHA-256 and a new report path")

    def adb(*args, allow_no_pid=False):
        proc = subprocess.run([a.adb, "-s", a.serial, *args], capture_output=True, text=True, timeout=30)
        if proc.returncode and not (allow_no_pid and proc.returncode == 1 and not proc.stdout.strip()):
            raise RuntimeError("ADB command failed: " + " ".join(args[:3]))
        return proc.stdout

    if adb("get-state").strip() != "device":
        raise RuntimeError("selected device is not available")
    pkg = adb("shell", "dumpsys", "package", a.package)
    installed = re.search(r"\bversionName=(\S+)", pkg)
    code = re.search(r"\bversionCode=(\d+)", pkg)
    if not installed or not code:
        raise RuntimeError("Sonnet package not installed")
    lines = adb("shell", "cmd", "package", "resolve-activity", "--brief", "-a",
                "android.intent.action.MAIN", "-c", "android.intent.category.LAUNCHER", a.package).splitlines()
    activity = lines[-1].strip() if lines else ""
    if not re.fullmatch(re.escape(a.package) + r"/[.\w$]+", activity):
        raise RuntimeError("Sonnet launcher activity not resolved")

    runs = []
    for attempt in range(a.iterations + 1):
        adb("shell", "am", "force-stop", a.package)
        device_epoch = int(adb("shell", "date", "+%s").strip())
        start = time.monotonic()
        out = fields(adb("shell", "am", "start", "-W", "-n", activity))
        if (out.get("Status") != "ok" or out.get("LaunchState", "COLD") != "COLD"
                or not out.get("TotalTime", "").isdigit()):
            raise RuntimeError("cold launch timing unavailable")
        deadline = start + a.ready_timeout
        delta = None
        while True:
            pids = adb("shell", "pidof", a.package, allow_no_pid=True).split()
            if len(pids) == 1 and pids[0].isdigit():
                log = adb("logcat", "-d", "-v", "threadtime", "-v", "epoch", "--pid", pids[0], "-s", "SonnetStartup:I", "*:S")
                delta = find_marker(log, device_epoch)
                if delta is not None and delta > 1000 * a.ready_timeout:
                    delta = None
                if delta is not None:
                    break
            if time.monotonic() >= deadline:
                break
            time.sleep(.25)
        if attempt:
            runs.append({"first_display_ms": int(out["TotalTime"]), "usable_home_ms": delta})
    report = {
        "format": 1, "device_label": a.device_label, "fixture": a.fixture,
        "package": a.package, "version": installed[1], "version_code": int(code[1]),
        "condition": a.condition, "apk_sha256": a.apk_sha256, "ready_timeout_s": a.ready_timeout,
        "active_hz": a.active_hz, "runs": runs, "summary": summarize(runs),
    }
    with a.out.open("x", encoding="utf-8") as f:
        json.dump(report, f, indent=2)
        f.write("\n")
    print(json.dumps(report["summary"], indent=2))
    return 0 if report["summary"]["usable_home_missing_or_timed_out"] == 0 else 2


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("--adb", default="adb")
    p.add_argument("--serial", required=True)
    p.add_argument("--device-label", required=True)
    p.add_argument("--package", default=DEFAULT_PACKAGE)
    p.add_argument("--apk-sha256", required=True)
    p.add_argument("--fixture", required=True)
    p.add_argument("--condition", required=True, help="nonpersonal cache/network condition label")
    p.add_argument("--active-hz", type=int, choices=(60, 90, 120, 144))
    p.add_argument("--ready-timeout", type=int, default=15)
    p.add_argument("--iterations", type=int, default=10)
    p.add_argument("--dedicated-test-device", action="store_true")
    p.add_argument("--out", type=Path, required=True)
    a = p.parse_args()
    try:
        return capture(a)
    except (RuntimeError, OSError, ValueError, subprocess.TimeoutExpired) as error:
        print(error, file=sys.stderr)
        return 1


if __name__ == "__main__":
    raise SystemExit(main())

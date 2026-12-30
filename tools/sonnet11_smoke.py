#!/usr/bin/env python3
"""Passive ADB smoke sample for Sonnet 11; use --help for the release protocol."""
import argparse
import json
import re
import subprocess
import sys
import time
from pathlib import Path

from sonnet_perf import DEFAULT_PACKAGE, PKGS


def session_state(dump, package):
    """Pick one active playing/buffering/paused session owned by this package."""
    sections = re.split(r"(?m)^\s*package=", dump)
    for section in sections[1:]:
        if section.splitlines()[0].strip() != package:
            continue
        active = re.search(r"(?m)^\s*active=(true|false)\s*$", section)
        if not active or active[1] != "true":
            continue
        line = re.search(r"(?m)^\s*state=PlaybackState\s*\{(.+)$", section)
        if not line:
            continue
        code = re.search(r"\bstate=(\d+)", line[1])
        pos = re.search(r"\bposition=(-?\d+)", line[1])
        update = re.search(r"\bupdated=(\d+)", line[1])
        playing = {"3": "playing", "2": "paused", "6": "buffering", "8": "connecting"}.get(
            code[1] if code else "", "other"
        )
        # Metadata is deliberately not persisted. Equality is used only in-process
        # to avoid counting a new title's reset position as a playback stall.
        identity = re.search(r"(?m)^\s*metadata:.*\bdescription=(.+)$", section)
        return playing, int(pos[1]) if pos else None, int(update[1]) if update else None, (
            identity[1] if identity else None
        )
    return "missing", None, None, None


def display_state(dump):
    match = re.search(r"(?m)^\s*Display Power: state=(ON|OFF|DOZE(?:_SUSPEND)?)\s*$", dump)
    if match:
        return match[1].lower()
    return "unknown"


def app_pss_kb(dump):
    match = re.search(r"\bTOTAL PSS:\s*([\d,]+)", dump)
    if not match:
        match = re.search(r"(?m)^\s*TOTAL\s+([\d,]+)", dump)
    return int(match[1].replace(",", "")) if match else None


def diagnostics(args, adb):
    apk = adb("shell", "dumpsys", "package", args.package)
    version = re.search(r"\bversionName=(\S+)", apk)
    vc = re.search(r"\bversionCode=(\d+)", apk)
    if not version or not vc:
        raise RuntimeError("Sonnet package not installed or version metadata unavailable")
    fw = adb("shell", "getprop", "ro.build.version.sdk").strip()
    abi = adb("shell", "getprop", "ro.product.cpu.abi").strip()
    model = adb("shell", "getprop", "ro.product.model").strip()
    return {"version": version[1], "version_code": int(vc[1]), "api": fw, "abi": abi, "model": model}


def summary(samples, expected, require_screen_off):
    reasons = []
    if not samples or len(samples) < 3:
        reasons.append("insufficient samples")
    if require_screen_off and any(s["display"] not in {"off", "doze", "doze_suspend"} for s in samples):
        reasons.append("screen was on or screen-off status could not be verified")
    if expected == "playing" and any(s["session"] != "playing" for s in samples):
        reasons.append("non-playing or missing session during steady test")
    if expected == "paused" and any(s["session"] != "paused" for s in samples):
        reasons.append("non-paused or missing session during paused test")
    advances = sum(s["advanced"] for s in samples)
    if expected == "playing" and not advances:
        reasons.append("no observed progress; Android may expose cached MediaSession fields")
    return {"result": "pass" if not reasons else "review", "reasons": reasons,
            "observed_advances": advances, "samples": len(samples)}


def run(args):
    if args.seconds < args.period * 2 or args.period < 1 or args.seconds > 1800:
        raise ValueError("use a period >=1 and duration >=2 periods, capped at 1800 seconds")
    if args.package not in PKGS:
        raise ValueError("pass a supported package ID")
    cmd = [args.adb, "-s", args.serial]

    def adb(*parts):
        r = subprocess.run([*cmd, *parts], capture_output=True, text=True, timeout=15)
        if r.returncode != 0:
            raise RuntimeError(f"ADB failed: {' '.join(parts[:3])}: {r.stderr.strip()}")
        return r.stdout

    if not args.out.parent.is_dir() or args.out.exists():
        raise ValueError("report parent must exist and report must be a new path")
    if adb("get-state").strip() != "device":
        raise RuntimeError("selected ADB device is not ready")
    report = {"format": 1, "scenario": args.label, "expected": args.expect,
              "period_seconds": args.period, "device": diagnostics(args, adb), "samples": []}
    start = time.monotonic()
    previous = (None, None, None)
    for index in range(args.seconds // args.period + 1):
        time.sleep(max(0, start + index * args.period - time.monotonic()))
        session, pos, update, identity = session_state(
            adb("shell", "dumpsys", "media_session"), args.package)
        display = display_state(adb("shell", "dumpsys", "power"))
        same = identity is not None and previous[2] == identity
        advanced = (session == "playing" and same and pos is not None and
                    previous[0] is not None and pos > previous[0])
        previous = (pos, update, identity)
        sample = {"t": round(time.monotonic()-start, 2), "session": session, "display": display,
                  "position_known": pos is not None and pos >= 0, "advanced": advanced}
        if index in {0, args.seconds // args.period}:
            sample["app_pss_kb"] = app_pss_kb(adb("shell", "dumpsys", "meminfo", args.package))
        report["samples"].append(sample)
    report["summary"] = summary(report["samples"], args.expect, args.screen_off)
    with args.out.open("x", encoding="utf-8") as out:
        json.dump(report, out, indent=2)
        out.write("\n")
    print(json.dumps(report["summary"]))
    return 0 if report["summary"]["result"] == "pass" else 2


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--serial", required=True, help="ADB serial for the selected device")
    parser.add_argument("--adb", default="adb", help="path to platform-tools adb")
    parser.add_argument("--package", default=DEFAULT_PACKAGE)
    parser.add_argument("--seconds", type=int, default=60)
    parser.add_argument("--period", type=int, default=5)
    parser.add_argument("--label", required=True, help="fixture name only; never put credentials here")
    parser.add_argument("--expect", choices=("playing", "paused", "observe"), default="playing")
    parser.add_argument("--screen-off", action="store_true", help="require passive evidence screen stayed off")
    parser.add_argument("--out", type=Path, required=True)
    args = parser.parse_args()
    try:
        return run(args)
    except (ValueError, RuntimeError, OSError, subprocess.TimeoutExpired) as error:
        print(error, file=sys.stderr)
        return 1


if __name__ == "__main__":
    raise SystemExit(main())

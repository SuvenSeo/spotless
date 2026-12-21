#!/usr/bin/env python3
"""Matched first-display QA on one dedicated, account-free API 30 emulator."""
import argparse
import hashlib
import json
from pathlib import Path
import re
import statistics
import subprocess
import time
import xml.etree.ElementTree as ET

SERIAL = "emulator-5554"
PACKAGE = "app.spotless.music.dev"
BASELINE = "e631c34c44d1847f003d9783421df7f9e2350769"
LAUNCHER = ("-a", "android.intent.action.MAIN", "-c", "android.intent.category.LAUNCHER")
WELCOME = "Continue with Spotify"
ABOUT = "What is Spotless?"


def adb(*args, timeout=40):
    result = subprocess.run(("adb", "-s", SERIAL, *args), check=True, timeout=timeout,
                            stdout=subprocess.PIPE, stderr=subprocess.PIPE, text=True)
    return result.stdout.replace("\r", "")


def wait_label(wanted):
    deadline = time.monotonic() + 30
    for _ in range(6):
        try:
            adb("shell", "uiautomator", "dump", "/sdcard/spotless-startup-qa.xml", timeout=10)
            raw = adb("exec-out", "cat", "/sdcard/spotless-startup-qa.xml")
            for node in ET.fromstring(raw).iter("node"):
                if wanted in (node.get("text"), node.get("content-desc")):
                    coords = [int(n) for n in re.findall(r"\d+", node.get("bounds", ""))]
                    if len(coords) == 4:
                        l, t, r, b = coords
                        return (l + r) // 2, (t + b) // 2
        except (subprocess.SubprocessError, ET.ParseError):
            pass
        if time.monotonic() >= deadline:
            break
        time.sleep(.3)
    raise RuntimeError(f"Required anonymized fixture control missing: {wanted}")


def cold_start(component):
    adb("shell", "am", "force-stop", PACKAGE)
    out = adb("shell", "am", "start", "-W", *LAUNCHER, "-n", component)
    fields = dict(re.findall(r"^([A-Za-z]+):\s*(\S+)\s*$", out, re.M))
    if (fields.get("Status") != "ok" or fields.get("LaunchState", "COLD") != "COLD"
            or not fields.get("TotalTime", "").isdigit() or int(fields["TotalTime"]) <= 0):
        raise RuntimeError("No valid cold-launch TotalTime")
    return int(fields["TotalTime"])


def verify_interaction():
    wait_label(WELCOME)
    adb("shell", "input", "tap", *(str(n) for n in wait_label(ABOUT)))
    adb("shell", "input", "tap", *(str(n) for n in wait_label("Done")))
    wait_label(WELCOME)


def test_build(apk, check_interaction):
    if "Success" not in adb("install", "-r", str(apk), timeout=100):
        raise RuntimeError("Isolated debug install failed")
    if "Success" not in adb("shell", "pm", "clear", PACKAGE):
        raise RuntimeError("Could not reset disposable anonymous fixture")
    if "Success" not in adb("shell", "cmd", "package", "compile", "-m", "verify", "-f", PACKAGE):
        raise RuntimeError("Could not standardize ART compilation")
    component = adb("shell", "cmd", "package", "resolve-activity", "--brief", *LAUNCHER,
                    "-p", PACKAGE).strip().splitlines()[-1]
    if not re.fullmatch(re.escape(PACKAGE) + r"/[.\w$]+", component):
        raise RuntimeError("Unexpected debug app component")
    # This cold start is deliberately not measured: prime the anonymous fixture identically.
    cold_start(component)
    if check_interaction:
        verify_interaction()
    else:
        wait_label(WELCOME)
    # Ensure delayed housekeeping/entrance settles before the paired force-stop.
    time.sleep(2.3)
    result = cold_start(component)
    wait_label(WELCOME)
    return result


def main():
    p = argparse.ArgumentParser()
    p.add_argument("--before", required=True, type=Path)
    p.add_argument("--after", required=True, type=Path)
    p.add_argument("--out", required=True, type=Path)
    p.add_argument("--head", required=True)
    a = p.parse_args()
    if (adb("shell", "getprop", "ro.kernel.qemu").strip() != "1"
            or adb("shell", "getprop", "ro.build.version.sdk").strip() != "30"
            or "arm64-v8a" not in adb("shell", "getprop", "ro.product.cpu.abilist")):
        raise RuntimeError("Not the intended dedicated ARM-translating API 30 emulator")
    if not re.fullmatch(r"[a-f0-9]{40}", a.head):
        raise RuntimeError("Invalid exact candidate commit")
    fixtures = {"before": a.before, "after": a.after}
    if any(not f.is_file() for f in fixtures.values()):
        raise RuntimeError("Missing matched debug build")
    digest = {key: hashlib.file_digest(path.open("rb"), "sha256").hexdigest() for key, path in fixtures.items()}
    if digest["before"] == digest["after"]:
        raise RuntimeError("The two debug builds were identical")
    pairs = []
    for i in range(6):
        order = ["before", "after"] if i % 2 == 0 else ["after", "before"]
        pair = {}
        for key in order:
            pair[key] = test_build(fixtures[key], i == 0)
        pairs.append({"order": order, "first_display_ms": pair})
        print(f"completed matched pair {i + 1}/6", flush=True)

    before = [p["first_display_ms"]["before"] for p in pairs]
    after = [p["first_display_ms"]["after"] for p in pairs]
    output = {
        "baseline": BASELINE, "candidate": a.head,
        "device": "Android API 30 x86_64 AVD with ARM translation; no audio output",
        "build": "identically configured signed-with-debug-key debug builds (not release APKs)",
        "profile": "verify-only ART, freshly primed anonymous Welcome, no login",
        "metric": "am start -W TotalTime to initial display; neither TTFD nor first tap latency",
        "native_functional_checks": "Each build: Welcome, About, Done, Welcome; no account or media",
        "apk_sha256": digest, "pairs": pairs,
        "median_before_ms": statistics.median(before),
        "median_after_ms": statistics.median(after),
        "median_paired_after_minus_before_ms": statistics.median([b - a for a, b in zip(before, after)]),
        "production_home_ms": None,
    }
    a.out.write_text(json.dumps(output, indent=2) + "\n", encoding="utf-8")
    print(json.dumps(output, indent=2))


if __name__ == "__main__":
    main()

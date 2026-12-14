#!/usr/bin/env python3
"""Offline native player stress smoke on an isolated, unlocked Android emulator."""
from pathlib import Path
import os
import re
import subprocess as sp
import sys
import time
import xml.etree.ElementTree as ET

OUT = Path("motion-artifacts")
PKG = "app.spotless.music.dev"
ACTIVITY = PKG + "/com.music.spotui.ui.immersive.player.FluidPlayerStressActivity"
XML = "/sdcard/fluid-player-stress.xml"
KEYS = ("animator_duration_scale", "transition_animation_scale", "window_animation_scale")

def adb(*args, timeout=18, check=True):
    return sp.run(("adb", *args), capture_output=True, check=check, timeout=timeout).stdout

def shell(*args):
    return adb("shell", *map(str, args))

def snap(stage, predicate, count=4):
    last = None
    for _ in range(count):
        try:
            shell("rm", "-f", XML)
            shell("uiautomator", "dump", XML)
            data = adb("exec-out", "cat", XML)
            if data:
                (OUT / (stage + ".xml")).write_bytes(data)
            last = ET.fromstring(data)
            if predicate(list(last.iter("node"))):
                return list(last.iter("node"))
        except (sp.SubprocessError, ET.ParseError):
            pass
        time.sleep(.2)
    raise AssertionError("Did not reach " + stage)

def tag(nodes, key):
    return [n for n in nodes if n.get("resource-id", "").split("/")[-1] == key]

def desc(nodes, key):
    return [n for n in nodes if n.get("content-desc") == key]

def center(node):
    x, y, r, b = map(int, re.findall(r"-?\d+", node.get("bounds", "")))
    assert r > x and b > y, node.attrib
    return (x + r) // 2, (y + b) // 2

def coords(nodes, key):
    return center(desc(nodes, key)[0])

def closed(nodes):
    return len(tag(nodes, "spotless_mini_player")) == 1 and not tag(nodes, "spotless_player")

def opened(nodes):
    return len(tag(nodes, "spotless_player")) == 1 and bool(desc(nodes, "Close player"))

def touch(point):
    return f"input tap {point[0]} {point[1]}"

def inputs(*commands):
    # A single shell dispatch reduces host latency; postconditions still use native UI dumps.
    shell("sh", "-c", "'" + "; ".join(commands) + "'")

def mode_run(name, scale, enabled):
    print("MODE", name, "scale", scale, "fluid toggle", enabled, flush=True)
    for key in KEYS:
        shell("settings", "put", "global", key, scale)
        assert float(shell("settings", "get", "global", key)) == int(scale)
    shell("am", "force-stop", PKG)
    shell("am", "start", "-W", "-n", ACTIVITY, "--ez", "fluid", str(enabled).lower())
    mini = snap(name + "-initial", closed)
    x, y, r, b = map(int, re.findall(r"-?\d+", tag(mini, "spotless_mini_player")[0].get("bounds", "")))
    mini_p = (x + (r-x)//3, (y+b)//2)
    # Interruption in both directions, followed by verification of the restored input surface.
    for n in range(2):
        inputs(touch(mini_p), "sleep 0.10", "input keyevent 4")
        snap(f"{name}-interrupt-{n}", closed)
        inputs(touch(mini_p))
        player = snap(f"{name}-reopen-{n}", opened)
        if n == 0:
            lx, ly = coords(player, "Lyrics")
            qx, qy = coords(player, "Up next")
            hx, hy = coords(player, "Close player")
            inputs(f"input swipe {hx} {hy} {hx} {hy+45} 560")
            snap(name + "-canceled-pull", opened)
            inputs(touch((lx,ly)))
            lyrics = snap(name + "-lyrics", lambda nodes: bool(desc(nodes, "Close the lyrics")))
            qx, qy = coords(lyrics, "Up next")
            inputs(touch((qx,qy)))
            queue = snap(name + "-queue", lambda nodes: bool(desc(nodes, "Close the queue")) and not desc(nodes, "Close the lyrics"))
            inputs(touch(coords(queue, "Back to player")))
            player = snap(name + "-queue-return", opened)
            inputs(touch(coords(player, "Lyrics")), "sleep 0.10", touch(coords(player, "Up next")), "sleep 0.10", "input keyevent 4")
            snap(name + "-rapid-back", opened)
            inputs("input keyevent 4")
        else:
            inputs(touch(coords(player,"Close player")))
        snap(f"{name}-redock-{n}", closed)
    print("PASS", name, flush=True)

errors = []
try:
    for name, scale, enabled in (("off-1x", "1", False), ("on-1x", "1", True), ("reduced", "0", True)):
        try:
            mode_run(name, scale, enabled)
        except (AssertionError, IndexError, ValueError, sp.SubprocessError) as e:
            errors.append(f"{name}: {e}")
            print("FAIL", errors[-1], flush=True)
            (OUT / (name+"-failure.png")).write_bytes(adb("exec-out", "screencap", "-p", check=False))
    (OUT / "player-stress-result.txt").write_text("\n".join(errors) if errors else "PASS off-1x,on-1x,reduced\n")
finally:
    for key in KEYS:
        shell("settings", "put", "global", key, "1")
sys.exit(bool(errors))

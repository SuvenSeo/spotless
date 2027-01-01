#!/usr/bin/env bash
# Records an ART baseline profile from a walk through an optimised, unobfuscated build: a cold start,
# Home, Search, Library, Settings, and songs of our own through the mini player, player and queue.
# Usage: profile.sh <benchmark-apk> <out-dir>. Needs the rooted measuring emulator.
set -uo pipefail
apk=$1
out=$2
pkg=app.spotless.music.dev
activity=$pkg/app.myspoti.MainActivity
mkdir -p "$out"

adb root > /dev/null; adb wait-for-device; sleep 3
adb uninstall $pkg > /dev/null 2>&1 || true
adb install -g "$apk" > /dev/null
bash "$(dirname "$0")/onboarded.sh" $pkg

# Songs of our own, so the players have something to play offline.
work=$(mktemp -d)
python3 - "$work" <<'PY'
import math, struct, sys, wave
for n, name in enumerate(["Paper Lanterns", "Harbour Lights", "Slow Orange"]):
    with wave.open(f"{sys.argv[1]}/{name}.wav", "wb") as f:
        f.setnchannels(2); f.setsampwidth(2); f.setframerate(44100)
        f.writeframes(b"".join(struct.pack("<hh", v, v) for v in
            (int(3000 * math.sin(2 * math.pi * (220 + 55 * n) * i / 44100)) for i in range(44100 * 60))))
PY
adb shell mkdir -p /sdcard/Music
for f in "$work"/*.wav; do
  name=$(basename "$f")
  adb push "$f" "/sdcard/Music/$name" > /dev/null
  adb shell "content call --uri content://media --method scan_file --arg '/storage/emulated/0/Music/$name'" > /dev/null
done
adb shell cmd package compile --reset $pkg > /dev/null

shot() { adb exec-out screencap -p > "$out/$1.png"; }
up() { adb shell input swipe 540 1700 540 700 350; sleep 1; }
down() { adb shell input swipe 540 800 540 1800 350; sleep 1; }
start() { adb shell am start -n $activity > /dev/null; }
route() { adb shell am start -a app.myspoti.action.SHORTCUT --es route "$1" -n $activity > /dev/null; sleep 4; }
tap() { # <attribute> <value>: the centre of the first node that has it; fails when none does
  adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1
  local at
  at=$(adb exec-out cat /sdcard/ui.xml | python3 -c '
import re, sys
attr, value = sys.argv[1], sys.argv[2]
for node in re.findall(r"<node [^>]*>", sys.stdin.read()):
    found = re.search(attr + r"=\"([^\"]*)\"", node)
    if found and (found.group(1) == value or (attr == "resource-id" and found.group(1).endswith(value))):
        x1, y1, x2, y2 = map(int, re.search(r"bounds=\"\[(\d+),(\d+)\]\[(\d+),(\d+)\]\"", node).groups())
        print((x1 + x2) // 2, (y1 + y2) // 2); break
' "$1" "$2")
  if [[ -z "$at" ]]; then echo "no node with $1=$2" | tee -a "$out/journey.txt"; return 1; fi
  adb shell input tap $at
}

walk() { # <pass>
  adb shell am force-stop $pkg
  start; sleep 10; shot "$1-home"
  up; up; down; down
  route search; shot "$1-search"; up; down
  route library; shot "$1-library"; up; down
  route settings; shot "$1-settings"; up; up; down
  route localfiles; shot "$1-localfiles"
  tap text "Paper Lanterns" || tap text "Paper Lanterns.wav"; sleep 4; shot "$1-playing"
  tap resource-id spotless_mini_player || adb shell input tap 420 2040
  sleep 5; shot "$1-player"
  tap content-desc "Queue" && { sleep 3; shot "$1-queue"; adb shell input keyevent 4; sleep 2; }
  tap content-desc "Lyrics" && { sleep 3; shot "$1-lyrics"; adb shell input keyevent 4; sleep 2; }
  adb shell input keyevent 4; sleep 2
  route home; up; down
  adb shell input keyevent 3; sleep 2; start; sleep 3
  adb shell am broadcast -a androidx.profileinstaller.action.SAVE_PROFILE -n $pkg/androidx.profileinstaller.ProfileInstallReceiver > /dev/null
  sleep 5
}

walk first
walk second
adb shell pm dump-profiles --dump-classes-and-methods $pkg | tee -a "$out/journey.txt"
adb exec-out cat /data/misc/profman/$pkg-primary.prof.txt > "$out/journey-prof.txt"
adb shell am force-stop $pkg
echo "rules: $(wc -l < "$out/journey-prof.txt"), the app's own: $(grep -cE 'L(com/music|app/myspoti)/' "$out/journey-prof.txt")" | tee -a "$out/journey.txt"

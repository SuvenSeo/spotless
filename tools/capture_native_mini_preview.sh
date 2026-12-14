#!/usr/bin/env bash
set -euo pipefail
pkg=app.spotless.music.dev
out=motion-artifacts
printf 'Android 11 emulator, system Back key, animation scales 1x\n' | tee "$out/capture-mode.txt"
dump() {
  adb shell rm -f /sdcard/preview-screen.xml
  adb shell uiautomator dump /sdcard/preview-screen.xml >/dev/null || return 1
  adb exec-out cat /sdcard/preview-screen.xml > "$1"
}
wait_state() {
  local expected="$1"
  local file="$2"
  for attempt in {1..4}; do
    if ! dump "$file"; then sleep .4; continue; fi
    if [ "$expected" = open ] && grep -Eq 'resource-id="([^"]+:id/)?spotless_player"' "$file"; then return; fi
    if [ "$expected" = closed ] &&
      grep -Eq 'resource-id="([^"]+:id/)?spotless_mini_player"' "$file" &&
      ! grep -Eq 'resource-id="([^"]+:id/)?spotless_player"' "$file"; then return; fi
    sleep .4
  done
  printf 'Timed out waiting for %s: %s\n' "$expected" "$file" >&2
  cat "$file" || true
  return 1
}
for variant in 1 2; do
  adb shell am force-stop "$pkg"
  adb shell am start -W -n "$pkg/com.music.spotui.ui.immersive.player.MiniDockPreviewActivity" --ei variant "$variant"
  wait_state closed "$out/variant-$variant-mini.xml"
  read -r mini_x mini_y < <(python3 - "$out/variant-$variant-mini.xml" <<'PY'
import sys,re
from xml.etree import ElementTree as E
n=next(n for n in E.parse(sys.argv[1]).iter('node') if n.get('resource-id','').split('/')[-1]=='spotless_mini_player')
x,y,r,b=map(int,re.findall(r'\d+',n.get('bounds')))
print(x+(r-x)//3,(y+b)//2)
PY
)
  # First warm the native sleeve cache, assert both endpoints, then record a fair A/B.
  adb shell input tap "$mini_x" "$mini_y"
  wait_state open "$out/variant-$variant-open.xml"
  read -r drag_x drag_y drag_end_y < <(python3 - "$out/variant-$variant-open.xml" <<'PY'
import re,sys
from xml.etree import ElementTree as E
tree=E.parse(sys.argv[1])
handle=next(n for n in tree.iter('node') if n.get('content-desc')=='Close player')
x,y,r,b=map(int,re.findall(r'\d+',handle.get('bounds')))
print((x+r)//2,y+(b-y)//2,y+(b-y)//2+max(24,(b-y)//2))
PY
)
  adb shell input keyevent 4
  wait_state closed "$out/variant-$variant-docked.xml"
  clip="/sdcard/spotless-variant-$variant.mp4"
  adb shell rm -f "$clip"
  adb shell screenrecord --bit-rate 6500000 --time-limit 30 "$clip" &
  record_pid=$!
  sleep 1.2
  adb shell input tap "$mini_x" "$mini_y"
  sleep 1.3
  # Pull a short, slow distance then let go; it must remain open.
  adb shell input swipe "$drag_x" "$drag_y" "$drag_x" "$drag_end_y" 620
  sleep .6
  wait_state open "$out/variant-$variant-after-canceled-pull.xml"
  adb shell input keyevent 4
  sleep 1.0
  wait_state closed "$out/variant-$variant-after-back.xml"
  adb shell input tap "$mini_x" "$mini_y"
  sleep .95
  adb shell input keyevent 4
  wait_state closed "$out/variant-$variant-after-reopen.xml"
  wait "$record_pid"
  adb pull "$clip" "$out/spotless-native-variant-$variant.mp4"
  ffprobe -v error -show_entries stream=codec_name,width,height,r_frame_rate -of default=nw=1 "$out/spotless-native-variant-$variant.mp4"
done

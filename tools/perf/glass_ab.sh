#!/usr/bin/env bash
# Runs the screen probe for three builds on one emulator, taking turns, screen by screen.
# Usage: glass_ab.sh <dir-with-old/glass/new-apks> <out-file>
set -uo pipefail
apks=$1
out=$2
runner=app.spotless.music.beta.dev.test/androidx.test.runner.AndroidJUnitRunner
for round in 1 2; do
  if [[ $round == 1 ]]; then order="old glass new"; else order="new glass old"; fi
  for screen in home playlist search player settings; do
    for which in $order; do
      adb uninstall app.spotless.music.beta.dev.test > /dev/null 2>&1
      adb uninstall app.spotless.music.beta.dev > /dev/null 2>&1
      adb install -g -t "$apks/$which.apk" > /dev/null
      adb install -g -t "$apks/$which-test.apk" > /dev/null
      adb logcat -c
      timeout 420 adb shell am instrument -w -e class 'com.music.spotui.ui.immersive.shell.LiquidGlassCaptureTest#probeScreens' -e screens "$screen" "$runner" > /tmp/instrument.txt 2>&1
      grep -q '^OK (' /tmp/instrument.txt || echo "round $round $which $screen: probe failed" >> "$out"
      adb logcat -d -v raw -s PerfProbe:I | grep '|' | sed "s/^/round $round $which | /" >> "$out"
      mkdir -p "$(dirname "$out")/shots-$which"
      adb pull /data/local/tmp/spotless-shots/probe-$screen.png "$(dirname "$out")/shots-$which/" > /dev/null 2>&1
      if [[ "$(timeout 20 adb get-state 2>/dev/null)" != device ]]; then bash "$(dirname "$0")/boot.sh"; fi
    done
  done
done
cat "$out"

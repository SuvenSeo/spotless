#!/usr/bin/env bash
# Runs the slow-frame probe for every built variant on one emulator, taking turns.
# Usage: run.sh <dir-with-apks> <out-file> <rounds>
set -uo pipefail
apks=$1
out=$2
rounds=$3
runner=app.spotless.music.beta.dev.test/androidx.test.runner.AndroidJUnitRunner
names=$(grep -v '^#' "$(dirname "$0")/variants.txt" | awk '{print $1}')
for ((round = 1; round <= rounds; round++)); do
  if ((round % 2)); then order=$names; else order=$(printf '%s\n' $names | tac); fi
  for which in $order; do
    adb uninstall app.spotless.music.beta.dev.test > /dev/null 2>&1
    adb uninstall app.spotless.music.beta.dev > /dev/null 2>&1
    adb install -g -t "$apks/$which.apk" > /dev/null
    adb install -g -t "$apks/$which-test.apk" > /dev/null
    for screen in home playlist search settings; do
      adb logcat -c
      timeout 420 adb shell am instrument -w -e class 'com.music.spotui.ui.immersive.shell.LiquidGlassCaptureTest#probeSlow' -e screens "$screen" "$runner" > /tmp/instrument.txt 2>&1
      grep -q '^OK (' /tmp/instrument.txt || { echo "round $round $which $screen: probe failed" >> "$out"; tail -20 /tmp/instrument.txt; }
      adb logcat -d -v raw -s SlowProbe:I | grep -v '^---' | sed "s/^/round $round $which | /" >> "$out"
      if [[ "$(timeout 20 adb get-state 2>/dev/null)" != device ]]; then bash "$(dirname "$0")/../boot.sh"; fi
    done
  done
done
grep -E 'frames|failed' "$out"

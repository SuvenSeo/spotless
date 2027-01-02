#!/usr/bin/env bash
# Runs the slow-frame probe for every built variant on one emulator, taking turns.
# Usage: run.sh <dir-with-apks> <out-file> <rounds> <variants-file> <test> <screen>...
set -uo pipefail
apks=$1
out=$2
rounds=$3
variants=$4
method=$5
shift 5
screens=("$@")
runner=app.spotless.music.beta.dev.test/androidx.test.runner.AndroidJUnitRunner
names=$(grep -v '^#' "$variants" | awk '{print $1}')
for ((round = 1; round <= rounds; round++)); do
  if ((round % 2)); then order=$names; else order=$(printf '%s\n' $names | tac); fi
  for which in $order; do
    adb uninstall app.spotless.music.beta.dev.test > /dev/null 2>&1
    adb uninstall app.spotless.music.beta.dev > /dev/null 2>&1
    adb install -g -t "$apks/$which.apk" > /dev/null
    adb install -g -t "$apks/$which-test.apk" > /dev/null
    for screen in "${screens[@]}"; do
      adb logcat -c
      timeout 420 adb shell am instrument -w -e class 'com.music.spotui.ui.immersive.shell.LiquidGlassCaptureTest#'"$method" -e screens "$screen" "$runner" > /tmp/instrument.txt 2>&1
      grep -q '^OK (' /tmp/instrument.txt || { echo "round $round $which $screen: probe failed" >> "$out"; tail -20 /tmp/instrument.txt; }
      adb logcat -d -v raw -s SlowProbe:I PlayerProbe:I | grep -v '^---' | sed "s/^/round $round $which | /" >> "$out"
      mkdir -p "$(dirname "$out")/shots-$which"
      for shot in $(adb shell ls /data/local/tmp/spotless-shots 2>/dev/null | tr -d '\r' | grep '^player-'); do
        adb pull "/data/local/tmp/spotless-shots/$shot" "$(dirname "$out")/shots-$which/" > /dev/null 2>&1
      done
      if [[ "$(timeout 20 adb get-state 2>/dev/null)" != device ]]; then bash "$(dirname "$0")/../boot.sh"; fi
    done
  done
done
grep -E 'frames|failed|still art|moving art' "$out"

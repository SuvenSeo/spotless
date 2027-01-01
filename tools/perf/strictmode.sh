#!/usr/bin/env bash
# The disk and network work a debug build does on the main thread while it starts, by the app's line.
# Usage: strictmode.sh <debug-apk> <out-file>
set -uo pipefail
pkg=app.spotless.music.beta.dev
adb uninstall $pkg > /dev/null 2>&1 || true
adb install -g "$1" > /dev/null
adb root > /dev/null; adb wait-for-device; sleep 3
bash "$(dirname "$0")/onboarded.sh" $pkg
adb logcat -c
adb shell am start -W -n $pkg/app.myspoti.MainActivity > /dev/null
sleep 20
adb logcat -d -v brief -s StrictMode:D > "$2.raw"
adb shell am force-stop $pkg
awk '
  /StrictMode policy violation/ { if (kind != "") { count[kind " @ " at]++ } kind=$0; sub(/.*violation: /, "", kind); sub(/:.*/, "", kind); sub(/.*os\.strictmode\./, "", kind); at="(no app frame)"; next }
  /at (com\.music\.spotui|app\.myspoti)/ && at == "(no app frame)" { at=$0; sub(/.*\tat /, "", at); sub(/.*: +at /, "", at) }
  END { if (kind != "") count[kind " @ " at]++; for (k in count) print count[k] "x " k }
' "$2.raw" | sort -rn > "$2"
cat "$2"

#!/usr/bin/env bash
# The disk and network work a debug build does on the main thread while it starts, by the app's line.
# Usage: strictmode.sh <debug-apk> <out-file>
set -uo pipefail
pkg=app.spotless.music.beta.dev
adb uninstall $pkg > /dev/null 2>&1 || true
adb install -g "$1" > /dev/null
adb root > /dev/null; adb wait-for-device; sleep 3
prefs=/data/data/$pkg/shared_prefs
uid=$(adb shell stat -c %u /data/data/$pkg | tr -d '\r')
adb shell mkdir -p $prefs
printf '%s\n' "<?xml version='1.0' encoding='utf-8' standalone='yes' ?>" '<map><boolean name="LoggedIn" value="true" /><boolean name="SetupDone" value="true" /><boolean name="SetupExtensionsSeen" value="true" /></map>' > /tmp/myspoti_prefs.xml
printf '%s\n' "<?xml version='1.0' encoding='utf-8' standalone='yes' ?>" '<map><string name="look">IMMERSIVE</string><boolean name="look_chosen" value="true" /><boolean name="look_offered" value="true" /><int name="look_decided" value="2" /><boolean name="quality_chosen" value="true" /></map>' > /tmp/settings_prefs.xml
adb push /tmp/myspoti_prefs.xml $prefs/ > /dev/null
adb push /tmp/settings_prefs.xml $prefs/ > /dev/null
adb shell chown -R "$uid:$uid" $prefs
adb shell restorecon -R $prefs > /dev/null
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

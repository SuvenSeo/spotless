#!/usr/bin/env bash
# Start-up, memory, idle drawing and background work of an optimised build on a rooted emulator.
# Usage: release.sh <apk> <out-file>. The app is put past onboarding with made-up flags, offline.
set -uo pipefail
apk=$1
out=$2
pkg=app.spotless.music.dev
activity=$pkg/app.myspoti.MainActivity

say() { printf '%s\n' "$*" | tee -a "$out"; }
sh_() { adb shell "$@" | tr -d '\r'; }

adb root > /dev/null; adb wait-for-device; sleep 3
adb uninstall $pkg > /dev/null 2>&1 || true
adb install -g "$apk" > /dev/null
say "apk bytes: $(stat -c %s "$apk")"
say "dex bytes: $(unzip -l "$apk" | awk '$4 ~ /^classes[0-9]*\.dex$/ {s+=$1} END {print s}')"
say "profile bytes: $(unzip -l "$apk" | awk '$4 == "assets/dexopt/baseline.prof" {print $1}')"

prefs=/data/data/$pkg/shared_prefs
work=$(mktemp -d)
cat > "$work/myspoti_prefs.xml" <<'XML'
<?xml version='1.0' encoding='utf-8' standalone='yes' ?>
<map>
    <boolean name="LoggedIn" value="true" />
    <boolean name="SetupDone" value="true" />
    <boolean name="SetupExtensionsSeen" value="true" />
</map>
XML
cat > "$work/settings_prefs.xml" <<'XML'
<?xml version='1.0' encoding='utf-8' standalone='yes' ?>
<map>
    <string name="look">IMMERSIVE</string>
    <boolean name="look_chosen" value="true" />
    <boolean name="look_offered" value="true" />
    <int name="look_decided" value="2" />
    <boolean name="quality_chosen" value="true" />
</map>
XML
uid=$(sh_ stat -c %u /data/data/$pkg)
sh_ mkdir -p $prefs
adb push "$work/myspoti_prefs.xml" $prefs/ > /dev/null
adb push "$work/settings_prefs.xml" $prefs/ > /dev/null
sh_ chown -R "$uid:$uid" $prefs
sh_ restorecon -R $prefs > /dev/null

launch() { sh_ am start -W -n $activity | awk '/TotalTime/ {print $2}'; }

startup() { # <label>
  local times=() t
  sh_ am force-stop $pkg; launch > /dev/null; sleep 6   # the first start after a compile is not counted
  for _ in $(seq 1 12); do
    sh_ am force-stop $pkg; sleep 2
    t=$(launch); times+=("$t"); sleep 4
  done
  say "cold start ms ($1): median $(printf '%s\n' "${times[@]}" | sort -n | awk '{a[NR]=$1} END {print (NR%2 ? a[(NR+1)/2] : int((a[NR/2]+a[NR/2+1])/2))}') of ${times[*]}"
}

sh_ cmd package compile --reset $pkg > /dev/null
sh_ cmd package compile -m verify -f $pkg > /dev/null
startup "just installed"

sh_ am force-stop $pkg; launch > /dev/null; sleep 5
sh_ am broadcast -a androidx.profileinstaller.action.INSTALL_PROFILE -n $pkg/androidx.profileinstaller.ProfileInstallReceiver | tee -a "$out"
sleep 3; sh_ am force-stop $pkg
sh_ cmd package compile -m speed-profile -f $pkg > /dev/null
say "compiled with: $(sh_ dumpsys package dexopt | grep -A3 "\[$pkg\]" | grep -o 'status=[a-z-]*' | head -1)"
startup "after Android compiles the shipped profile"

sh_ am force-stop $pkg; launch > /dev/null; sleep 20
shoot_dir=$(dirname "$out")
adb exec-out screencap -p > "$shoot_dir/release-home.png"
say "memory on Home: $(sh_ dumpsys meminfo $pkg | grep -m1 -E 'TOTAL PSS:|TOTAL:' | tr -s ' ')"
sh_ dumpsys gfxinfo $pkg reset > /dev/null; sleep 10
say "frames drawn in 10 s on an untouched Home: $(sh_ dumpsys gfxinfo $pkg | awk -F': ' '/Total frames rendered/ {print $2; exit}')"

sh_ input keyevent HOME; sleep 30
cpu() { # user+system ticks of every process of the app, its WebView renderer included
  local total=0 pid
  for pid in $(sh_ ps -A -o PID,NAME | awk -v p=$pkg '$2 ~ p || $2 ~ /sandboxed_process/ {print $1}'); do
    total=$((total + $(sh_ cat /proc/$pid/stat | sed 's/.*) //' | awk '{print $12+$13}')))
  done
  echo $total
}
before=$(cpu); sleep 60; after=$(cpu)
say "CPU seconds in 60 s in the background, nothing playing: $(awk -v a="$after" -v b="$before" 'BEGIN {printf "%.2f", (a-b)/100}')"
say "sensor connections held by the app in the background: $(sh_ dumpsys sensorservice | sed -n '/active connections/,/Previous Registrations/p' | grep -c "$pkg")"
say "wake locks held by the app in the background: $(sh_ dumpsys power | sed -n '/^Wake Locks/,/^Suspend Blockers/p' | grep -c "uid=$uid")"
sh_ am force-stop $pkg

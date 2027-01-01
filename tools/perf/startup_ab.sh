#!/usr/bin/env bash
# Cold starts of two optimised builds on the same emulator, taking turns, each compiled with the
# profile it ships, as Android does overnight. Usage: startup_ab.sh <old.apk> <new.apk> <out-file>
set -uo pipefail
out=$3
pkg=app.spotless.music.dev
activity=$pkg/app.myspoti.MainActivity
sh_() { adb shell "$@" | tr -d '\r'; }
launch() { sh_ am start -W -n $activity | awk '/TotalTime/ {print $2}'; }
median() { printf '%s\n' "$@" | sort -n | awk '{a[NR]=$1} END {print (NR%2 ? a[(NR+1)/2] : int((a[NR/2]+a[NR/2+1])/2))}'; }
adb root > /dev/null; adb wait-for-device; sleep 3
old=(); new=()
for round in 1 2 3; do
  for which in old new; do
    apk=$1; [[ $which == new ]] && apk=$2
    adb uninstall $pkg > /dev/null 2>&1
    adb install -g "$apk" > /dev/null
    bash "$(dirname "$0")/onboarded.sh" $pkg
    sh_ am force-stop $pkg; launch > /dev/null; sleep 6
    sh_ am broadcast -a androidx.profileinstaller.action.INSTALL_PROFILE -n $pkg/androidx.profileinstaller.ProfileInstallReceiver > /dev/null
    sleep 3; sh_ am force-stop $pkg
    sh_ cmd package compile -m speed-profile -f $pkg > /dev/null
    launch > /dev/null; sleep 6
    times=()
    for _ in $(seq 1 10); do sh_ am force-stop $pkg; sleep 2; times+=("$(launch)"); sleep 4; done
    echo "round $round $which: median $(median "${times[@]}") of ${times[*]}" | tee -a "$out"
    if [[ $which == new ]]; then new+=("${times[@]}"); else old+=("${times[@]}"); fi
  done
done
echo "all rounds, 17.5.1's profile: median $(median "${old[@]}") ms; with the recorded profile: median $(median "${new[@]}") ms" | tee -a "$out"

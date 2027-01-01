#!/usr/bin/env bash
# Boots (or reboots) the measuring emulator "spotless-perf": offline, awake, animations at full speed.
# EMU_GPU picks the graphics (swangle_indirect by default: SwiftShader's own GL has crashed).
set -euo pipefail
timeout 20 adb emu kill > /dev/null 2>&1 || true
pkill -9 -f 'qemu-system|emulator.*spotless-perf' || true
sleep 5
sudo setfacl -m "u:$(id -un):rw" /dev/kvm
nohup "$ANDROID_HOME/emulator/emulator" -avd spotless-perf -no-window -no-snapshot -no-audio -no-boot-anim -gpu "${EMU_GPU:-swangle_indirect}" >> "$RUNNER_TEMP/perf-emulator.log" 2>&1 &
timeout 480 bash -c 'adb wait-for-device; until [[ "$(adb shell getprop sys.boot_completed | tr -d "\r")" == 1 ]]; do sleep 3; done' || { tail -40 "$RUNNER_TEMP/perf-emulator.log"; exit 1; }
adb shell cmd connectivity airplane-mode enable
adb shell svc wifi disable
adb shell svc data disable
adb shell settings put global window_animation_scale 1.0
adb shell settings put global transition_animation_scale 1.0
adb shell settings put global animator_duration_scale 1.0
adb shell settings put global hide_error_dialogs 1
adb shell svc power stayon true
adb shell input keyevent 82
sleep 45

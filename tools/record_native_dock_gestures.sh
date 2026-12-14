#!/usr/bin/env bash
set -euo pipefail
out=${1:-motion-artifacts}; mkdir -p "$out"
pkg=${PKG:-app.spotless.music.dev}
runner=${RUNNER:-$pkg.test/androidx.test.runner.AndroidJUnitRunner}
token="n$(date +%s)_${RANDOM}"
remote="/sdcard/spotless-dock-$token.mp4"
gate="/data/local/tmp/spotless-motion-$token"
for k in animator_duration_scale transition_animation_scale window_animation_scale; do
  adb shell settings put global "$k" 1
  test "$(adb shell settings get global "$k" | tr -d '\r')" = 1
done
api=$(adb shell getprop ro.build.version.sdk | tr -d '\r'); edge=0
adb shell cmd overlay list > "$out/nav-overlays.txt"
if [[ "$api" -ge 34 ]] && grep -Eq '\[x\].*navbar\.gestural' "$out/nav-overlays.txt"; then edge=1; fi
printf 'api=%s edge=%s variant=%s\n' "$api" "$edge" "${VARIANT:-3}" > "$out/capture-mode.txt"
params=(-w -e class com.music.spotui.ui.immersive.player.NativeDockChoreographyTest
  -e token "$token" -e edge "$edge" -e variant "${VARIANT:-3}" -e cold "${CAPTURE_COLD:-0}"
  -e previewActivity "${PREVIEW_ACTIVITY:-com.music.spotui.ui.immersive.player.MiniDockPreviewActivity}")
if [[ "${CAPTURE_COLD:-0}" = 1 ]]; then
  adb shell pm clear "$pkg" | grep -Fx Success
else
  adb logcat -c
  adb shell am instrument "${params[@]}" -e capture 0 "$runner" | tee "$out/gesture-no-record.log" || true
  adb logcat -d -s SpotlessMotionCapture:I '*:S' > "$out/gesture-no-record-trace.txt"
  for name in down-close-held down-close-failure; do
    adb exec-out run-as "$pkg" cat "files/motion-evidence/$name.png" > "$out/$name.png" || true
    if ! file "$out/$name.png" | grep -q 'PNG image'; then rm -f "$out/$name.png"; fi
  done
  grep -q 'OK (1 test)' "$out/gesture-no-record.log"
  for name in open closed down-held up-held; do
    adb exec-out run-as "$pkg" cat "files/motion-evidence/$name.png" > "$out/$name.png"
    test -s "$out/$name.png"
  done
fi
adb shell am force-stop "$pkg"
adb logcat -c
adb shell am instrument "${params[@]}" -e capture 1 "$runner" > "$out/gesture-test.log" 2>&1 &
testpid=$!
ready=0
for _ in {1..160}; do
  kill -0 "$testpid" 2>/dev/null || break
  if adb logcat -d -s SpotlessMotionCapture:I '*:S' | grep -E "$token .* READY" > /dev/null; then ready=1; break; fi
  sleep .25
done
[[ "$ready" = 1 ]] || { cat "$out/gesture-test.log"; exit 1; }
[[ -z "$(adb shell pidof screenrecord | tr -d '\r')" ]]
adb shell screenrecord --bit-rate 12000000 --time-limit 25 "$remote" > "$out/screenrecord.log" 2>&1 &
recpid=$!
sleep .55
adb shell "printf yes > '$gate'"
adb shell "cat '$gate'" | grep -Fx yes
status=0; wait "$testpid" || status=$?
remote_rec=$(adb shell pidof screenrecord | tr -d '\r' || true)
if [[ "$remote_rec" =~ ^[0-9]+$ ]]; then adb shell kill -2 "$remote_rec" || true; fi
wait "$recpid" || true
adb logcat -d -s SpotlessMotionCapture:I '*:S' | grep "$token" > "$out/gesture-timestamps.txt"
adb pull "$remote" "$out/spotless-native-dock.mp4"
test -s "$out/spotless-native-dock.mp4"
adb shell rm -f "$gate" "$remote"
cat "$out/gesture-test.log"
test "$status" = 0 && grep -q 'OK (1 test)' "$out/gesture-test.log"
